<script setup>
import { ref, computed, onUnmounted, onMounted } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import api, { refreshAccessToken } from '../api'
import { authHeaders, authState, clearAuth, isMockMode } from '../auth'
import { renderAnswer, renderMath } from '../utils/math'
import { diffColor } from '../utils/ui'

const route = useRoute()

// 阶段: setup | practicing | result
const phase = ref('setup')
const mode = ref('kp') // kp | random | wrong
const selectedKp = ref('')
const count = ref(5)
const kpList = ref([])

const questions = ref([])
const currentIdx = ref(0)
const answers = ref({}) // recordId -> answer
const results = ref({}) // recordId -> { correct, correctAnswer, analysis, durationSec }
const error = ref('')
const submitting = ref(false)

const timer = ref(0)
let timerHandle = null
const aiText = ref('')
const aiError = ref('')
const aiLoading = ref(false)
const aiQuota = ref(null)
let aiAbort = null

const currentQ = computed(() => questions.value[currentIdx.value] || null)
const progress = computed(() => ((currentIdx.value + 1) / questions.value.length) * 100)

const allSubmitted = computed(() => {
  return questions.value.every(q => results.value[q.recordId] && results.value[q.recordId].isCorrect !== null)
})

const correctCount = computed(() => {
  return Object.values(results.value).filter(r => r.correct).length
})

async function loadKps() {
  try {
    kpList.value = await api.listKnowledgePoints()
    const leaf = kpList.value.find(k => !(k.children && k.children.length)) || kpList.value[0]
    if (leaf) selectedKp.value = leaf.id
  } catch (e) {
    error.value = e.message
  }
}

async function startPractice(questionId = null) {
  error.value = ''
  submitting.value = true
  try {
    const payload = questionId
      ? { mode: 'QUESTION', questionId, count: 1 }
      : { mode: mode.value, count: count.value }
    if (!questionId && mode.value === 'kp') payload.kpId = selectedKp.value
    questions.value = await api.startSession(payload)
    currentIdx.value = 0
    answers.value = {}
    results.value = {}
    timer.value = 0
    resetAi()
    phase.value = 'practicing'
    startTimer()
  } catch (e) {
    error.value = e.message
  } finally {
    submitting.value = false
  }
}

function startTimer() {
  timerHandle = setInterval(() => { timer.value++ }, 1000)
}
function stopTimer() {
  if (timerHandle) { clearInterval(timerHandle); timerHandle = null }
}

function formatTime(s) {
  const m = Math.floor(s / 60)
  const sec = s % 60
  return `${m.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}`
}

function selectOption(optionKey) {
  answers.value[currentQ.value.recordId] = optionKey
}

async function submitCurrent() {
  const q = currentQ.value
  const answer = answers.value[q.recordId] || ''
  error.value = ''
  submitting.value = true
  try {
    const res = await api.submitAnswer(q.recordId, { answer })
    results.value[q.recordId] = res
  } catch (e) {
    error.value = e.message
  } finally {
    submitting.value = false
  }
}

async function selfEvaluate(recordId, correct) {
  error.value = ''
  submitting.value = true
  try {
    results.value[recordId] = await api.selfEvaluate(recordId, correct)
  } catch (e) {
    error.value = e.message
  } finally {
    submitting.value = false
  }
}

function nextQuestion() {
  if (currentIdx.value < questions.value.length - 1) {
    currentIdx.value++
    resetAi()
  }
}
function prevQuestion() {
  if (currentIdx.value > 0) {
    currentIdx.value--
    resetAi()
  }
}

/**
 * 切题 / 重新请求前彻底清空上一轮 AI 讲解的全部中间状态。
 *
 * 三个都必须清，少一个就会串台：
 * - aiText/pendingAiText：否则上一题的半截讲解会接着写进新题的框里；
 * - aiFlushTimer：定时器还活着，会在新题目下把旧缓冲再刷一次；
 * - aiAbort.abort()：不中断旧连接，旧流的 chunk 会继续 append 到新的 aiText 上
 *   （fetch 流不会因为你换了 state 就自动停）。
 */
function resetAi() {
  aiText.value = ''
  aiError.value = ''
  aiLoading.value = false
  pendingAiText = ''
  if (aiFlushTimer) {
    clearTimeout(aiFlushTimer)
    aiFlushTimer = null
  }
  if (aiAbort) {
    aiAbort.abort()
    aiAbort = null
  }
}

// 流式分片先攒在缓冲里，按帧批量提交。
// 若每收到一片就写 aiText，模板会重算整段 KaTeX + DOMPurify，
// 长讲解时总耗时是 O(n²)，肉眼可见卡顿。
//
// 量化一下：一段 3000 字的讲解，模型可能分 300 片返回。逐片渲染 = 每片都把
// 0..n 的全文重新过一遍 KaTeX（最贵的是 parse + DOM 重建）+ DOMPurify，
// 总工作量 ≈ 300 * 平均长度 ≈ 平方级；按 80ms 批量后只剩 30 次左右渲染，近似线性。
// 80ms 略大于一帧（16.7ms）且低于人眼可察觉的"卡住"阈值，是在跟手感和开销之间取的折中。
let pendingAiText = ''
let aiFlushTimer = null

/**
 * 收到一个文本分片：先入缓冲，只在没有待执行定时器时才启动一个新的。
 * 定时器存在就直接 return —— 这保证了 80ms 窗口内的 N 个分片只触发一次渲染，
 * 而不是每个分片都 setTimeout（那等于把节流写成了延迟）。
 */
function appendAiText(chunk) {
  pendingAiText += chunk
  if (aiFlushTimer) return
  aiFlushTimer = setTimeout(() => {
    aiFlushTimer = null
    if (pendingAiText) {
      aiText.value += pendingAiText
      pendingAiText = ''
    }
  }, 80)
}

/**
 * 强制把缓冲立即写入。流结束时必须调用：
 * 最后一批分片可能刚进缓冲、定时器还没到点，不 flush 就会少显示结尾几十个字，
 * 表现为"讲解末尾被吞了"。组件卸载/切题时也用它兜底。
 */
function flushPendingAiText() {
  if (aiFlushTimer) {
    clearTimeout(aiFlushTimer)
    aiFlushTimer = null
  }
  if (pendingAiText) {
    aiText.value += pendingAiText
    pendingAiText = ''
  }
}

function renderAiText(text) {
  return renderMath(text, { markdown: true })
}

async function loadQuota() {
  try {
    aiQuota.value = await api.aiQuota()
  } catch {
    aiQuota.value = null
  }
}

/**
 * SSE 走裸 fetch（axios 不支持流式），拿不到拦截器的自动刷新，
 * 所以这里手动补一次：401 时刷新 token 再重试，避免用户正在看讲解被弹回登录页。
 *
 * 几个关键点：
 * - headers 用 authHeaders() 手拼：裸 fetch 不经过 axios 的 request 拦截器，
 *   不手动带就是匿名请求，必然 401。
 * - signal 复用 aiAbort：切题/离开页面时 abort 能同时中断"正在等待响应"和"正在读流"两个阶段。
 * - 只重试一次：refresh 本身也失败就原样返回 401，交给调用方统一登出，
 *   不做递归重试（refresh 已经会 bump tokenVersion，多刷只会把新 token 也作废）。
 * - refreshAccessToken 是单飞实现，即使同时还有别的请求在 401，也只会真正刷新一次。
 */
async function openExplainStream(recordId) {
  const send = () => fetch(`/api/ai/explain/${recordId}`, {
    method: 'POST',
    headers: authHeaders(),
    signal: aiAbort.signal,
  })
  const first = await send()
  // 不是 401（含 200/500）或没有 refreshToken 时直接返回：
  // 没有 refresh 的情况下重试毫无意义，只会白白多打一次接口。
  if (first.status !== 401 || !authState.refreshToken) {
    return first
  }
  try {
    await refreshAccessToken()
  } catch {
    return first
  }
  // 重新构造请求而不是复用 first：fetch 的 Response body 已被消费过一次就不能再读，
  // 且旧请求带的是失效 token，必须用新 headers 重发。
  return send()
}

/**
 * 发起 AI 讲解并按 SSE 协议消费流式响应，边收边追加到 aiText。
 *
 * 为什么不用 EventSource：SSE 规范里的 EventSource 只支持 GET，且不能自定义
 * Authorization 头；后端这里是 POST + Bearer 鉴权，所以只能 fetch + 手动解析文本流。
 *
 * 输入 recordId → 输出写进 aiText/aiError/aiLoading 三个 ref（模板直接渲染）。
 * 整个方法是"读流循环"，任何一步都可能被 abort（切题/离开页面），
 * 所以错误分支必须放过 AbortError，否则用户正常切题也会看到红色报错。
 */
async function explainWithAi(recordId) {
  resetAi()
  aiLoading.value = true
  // 每次请求一个独立的 controller：abort 只影响这一次流，
  // 用它替换掉 resetAi 里置空的旧 controller。
  aiAbort = new AbortController()
  try {
    const response = await openExplainStream(recordId)
    if (response.status === 401) {
      clearAuth()
      window.location.assign('/login')
      return
    }
    if (!response.ok || !response.body) {
      throw new Error(`讲解请求失败：${response.status}`)
    }
    // 读二进制流：reader 每次给到的 value 是 Uint8Array，长度和切分位置由 TCP/代理决定，
    // 可能是半个汉字、半个 JSON，甚至一行被劈成两段 —— 所以必须自己缓冲、按行拼。
    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    // buffer 存"还没遇到换行符的残行"；dataLines 存一个事件内累计的 data 行；
    // eventName 对应 SSE 的 event: 字段（后端用 event: error 区分业务错误）。
    let buffer = ''
    let dataLines = []
    let eventName = ''

    // SSE 以"空行"作为一个事件的结束符。同一事件里可以有多行 data:，
    // 按规范要用换行把它们拼起来（这里 AI 分片一般只有一行，但协议必须照做）。
    // 返回值 true 表示收到结束哨兵 [DONE]，调用方据此直接退出整个读流循环。
    const flushEvent = () => {
      const text = dataLines.join('\n')
      dataLines = []
      if (!text) {
        eventName = ''
        return false
      }
      if (eventName === 'error') {
        // 后端用 event: error 推业务错误（如额度用尽），与网络错误区分开：
        // 这类错误是"服务端说得清的原因"，直接展示原文，不要包装成"网络异常"。
        aiError.value = text
      } else if (text !== '[DONE]') {
        // [DONE] 是约定的结束哨兵，不是讲解内容，不能 append 进正文。
        appendAiText(text)
      }
      eventName = ''
      return text === '[DONE]'
    }

    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      // { stream: true } 是这里最容易漏的一行：
      // 它告诉解码器"后面还有数据，别把当前末尾不完整的多字节字符当成非法字符"。
      // 不加的话，一个汉字/emoji 被 TCP 劈成两个 chunk 时会解出乱码（经典 �）。
      buffer += decoder.decode(value, { stream: true })
      let newline = buffer.indexOf('\n')
      // 只处理"完整的行"：最后没有换行符的残段留在 buffer 里，等下一片数据拼上再解析。
      // 这就是流式解析必须自己维护 buffer 的原因，不能对每个 chunk 直接 split('\n')。
      while (newline >= 0) {
        // 兼容 CRLF：按 \n 切完还要去掉行尾的 \r，否则 data 内容会多一个回车。
        const line = buffer.slice(0, newline).replace(/\r$/, '')
        buffer = buffer.slice(newline + 1)
        if (line === '') {
          // 空行 = 事件结束，交给 flushEvent 统一处理；
          // 遇到 [DONE] 直接 return（finally 里还会把缓冲刷完）。
          if (flushEvent()) return
        } else if (line.startsWith('event:')) {
          // 事件名是纯 ASCII 标识符（message / error 等），用 trim 去掉冒号后的空格是安全的；
          // 不要对 data 行做同样的事，那边多出来的空白属于 Markdown 结构。
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          // 只去掉一个前导空格，不要 trim：AI 输出的缩进/换行本身有语义，
          // 过度 trim 会把 Markdown 结构弄坏。
          dataLines.push(line.slice(5).replace(/^ /, ''))
        }
        newline = buffer.indexOf('\n')
      }
    }
    // 流正常结束但最后一个事件后面没有空行（服务端没补 \n\n）时，这里兜底处理掉残余 data。
    if (dataLines.length) flushEvent()
    flushPendingAiText()
  } catch (e) {
    // AbortError 是"用户切题/离开页面"主动中断，属于正常流程，
    // 若也显示成错误，用户每次切题都会看到一次红字。
    if (e.name !== 'AbortError') {
      aiError.value = e.message
    }
  } finally {
    // finally 里再兜一次：无论成功、报错还是 abort，缓冲里剩下的字都不能丢。
    flushPendingAiText()
    aiLoading.value = false
    // 讲解成功/失败都可能消耗额度，结束时报最新剩余次数，避免页面显示过期数字。
    loadQuota()
  }
}

async function finishSession() {
  stopTimer()
  phase.value = 'result'
}

function reset() {
  phase.value = 'setup'
  stopTimer()
  timer.value = 0
  resetAi()
}

onMounted(async () => {
  await loadKps()
  loadQuota()
  const questionId = Number(route.query.questionId)
  if (Number.isFinite(questionId) && questionId > 0) {
    await startPractice(questionId)
    return
  }
  const kpId = Number(route.query.kpId)
  if (Number.isFinite(kpId) && kpId > 0) {
    mode.value = 'kp'
    selectedKp.value = kpId
  }
})

onBeforeRouteLeave(() => {
  if (phase.value !== 'practicing' || allSubmitted.value) return true
  return window.confirm('本组练习还没完成，确定离开？已提交的记录会保留。')
})
onUnmounted(() => {
  stopTimer()
  if (aiAbort) aiAbort.abort()
})
</script>

<template>
  <div class="space-y-6">
    <header v-if="phase === 'setup'">
      <div class="eyebrow">Practice</div>
      <h1 class="mt-2 text-2xl font-bold tracking-tight text-slate-900 sm:text-3xl">开始练习</h1>
      <p class="mt-2 text-sm text-slate-500">选一个模式，给自己一组专注的题。</p>
    </header>

    <div v-if="error" class="p-3 bg-rose-50 border border-rose-200 text-rose-700 rounded-lg text-sm">
      {{ error }}
    </div>
    <!-- 选题阶段 -->
    <section v-if="phase === 'setup'" class="app-card p-5 sm:p-7">
      <h2 class="mb-5 text-base font-semibold text-slate-800">练习设置</h2>

      <div class="space-y-5">
        <div>
          <label class="text-sm font-medium text-slate-700 block mb-2">练习模式</label>
          <div class="flex gap-3">
            <button
              v-for="m in [
                { v: 'kp', label: '按知识点', desc: '指定知识点抽题' },
                { v: 'random', label: '随机抽题', desc: '全题库随机' },
                { v: 'wrong', label: '错题重练', desc: '只练最近答错的题' },
              ]"
              :key="m.v"
              @click="mode = m.v"
              :class="[
                'flex-1 p-4 border-2 rounded-xl text-left transition',
                mode === m.v ? 'border-indigo-500 bg-indigo-50' : 'border-slate-200 hover:border-slate-300'
              ]"
            >
              <div class="font-medium text-slate-800">{{ m.label }}</div>
              <div class="text-xs text-slate-500 mt-1">{{ m.desc }}</div>
            </button>
          </div>
        </div>

        <div v-if="mode === 'kp'">
          <label class="text-sm font-medium text-slate-700 block mb-2">选择知识点</label>
          <select
            v-model="selectedKp"
            class="w-full md:w-80 px-3 py-2 border border-slate-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
          >
            <option v-for="kp in kpList.filter(k => !(k.children && k.children.length))" :key="kp.id" :value="kp.id">
              {{ kp.name }}
            </option>
          </select>
        </div>

        <div>
          <label class="text-sm font-medium text-slate-700 block mb-2">题目数量：{{ count }} 题</label>
          <input
            type="range"
            v-model.number="count"
            min="3" max="15" step="1"
            class="w-full md:w-80 accent-indigo-600"
          >
        </div>

        <button
          @click="startPractice()"
          class="px-6 py-2.5 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg font-medium transition"
        >开始练习</button>
      </div>
    </section>

    <!-- 答题阶段 -->
    <section v-else-if="phase === 'practicing' && currentQ" class="space-y-4">
      <!-- 进度 + 计时 -->
      <div class="bg-white rounded-xl border border-slate-200 p-4 flex items-center justify-between">
        <div class="flex items-center gap-4">
          <div class="text-sm text-slate-600">
            第 <strong class="text-indigo-600">{{ currentIdx + 1 }}</strong> / {{ questions.length }} 题
          </div>
          <div class="w-48 h-2 bg-slate-100 rounded-full overflow-hidden">
            <div class="h-full bg-indigo-500 transition-all" :style="{ width: progress + '%' }"></div>
          </div>
        </div>
        <div class="text-lg font-mono text-slate-700 tabular-nums">
          ⏱ {{ formatTime(timer) }}
        </div>
      </div>

      <!-- 题目卡 -->
      <article class="bg-white rounded-xl border border-slate-200 p-6">
        <div class="flex items-center gap-2 mb-4 flex-wrap">
          <span :class="['text-xs px-2 py-0.5 rounded-full font-medium', diffColor(currentQ.difficulty)]">
            {{ currentQ.difficultyLabel }}
          </span>
          <span class="text-xs px-2 py-0.5 rounded-full bg-slate-100 text-slate-600">
            {{ currentQ.typeLabel }}
          </span>
          <span v-for="name in currentQ.kpNames" :key="name" class="text-xs text-slate-500">
            #{{ name }}
          </span>
        </div>

        <div class="text-slate-800 text-lg leading-relaxed mb-6" v-html="renderMath(currentQ.content)"></div>

        <!-- 单选题 -->
        <div v-if="currentQ.type === 'SINGLE' && !results[currentQ.recordId]" class="space-y-2">
          <button
            v-for="opt in currentQ.options"
            :key="opt"
            @click="selectOption(opt.charAt(0))"
            :class="[
              'w-full text-left px-4 py-3 border rounded-lg transition',
              answers[currentQ.recordId] === opt.charAt(0)
                ? 'border-indigo-500 bg-indigo-50'
                : 'border-slate-200 hover:border-slate-300'
            ]"
            v-html="renderMath(opt)"
          ></button>
        </div>

        <!-- 填空题 -->
        <div v-else-if="currentQ.type === 'FILL' && !results[currentQ.recordId]" class="space-y-3">
          <label class="text-sm text-slate-600">你的答案（可输入 LaTeX）</label>
          <input
            v-model="answers[currentQ.recordId]"
            type="text"
            placeholder="如：\\frac{1}{2}"
            class="w-full px-4 py-3 border border-slate-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-indigo-500/30 font-mono"
          >
        </div>

        <!-- 大题：先提交占位答案，再对照答案自评 -->
        <div v-else-if="currentQ.type === 'SUBJECTIVE' && !results[currentQ.recordId]" class="space-y-3">
          <label class="text-sm text-slate-600">你的解答（可输入 LaTeX）</label>
          <textarea
            v-model="answers[currentQ.recordId]"
            rows="5"
            placeholder="写出你的推导过程或最终答案"
            class="w-full px-4 py-3 border border-slate-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-indigo-500/30 font-mono"
          ></textarea>
          <p class="text-xs text-slate-500">提交后对照答案自评，答错会自动进入复习队列。</p>
        </div>

        <!-- 结果展示 -->
        <div v-else class="mt-4 space-y-3">
          <div
            v-if="results[currentQ.recordId].isCorrect !== null"
            :class="[
              'p-4 rounded-lg border',
              results[currentQ.recordId].isCorrect
                ? 'bg-emerald-50 border-emerald-200'
                : 'bg-rose-50 border-rose-200'
            ]"
          >
            <div class="font-semibold mb-1" :class="results[currentQ.recordId].isCorrect ? 'text-emerald-700' : 'text-rose-700'">
              {{ results[currentQ.recordId].isCorrect ? '✓ 回答正确' : '✗ 回答错误' }}
            </div>
            <div class="text-sm text-slate-700">
              正确答案：<span class="font-mono" v-html="renderAnswer(results[currentQ.recordId].correctAnswer)"></span>
            </div>
            <div class="text-sm text-slate-600 mt-1">用时 {{ results[currentQ.recordId].durationSec }} 秒</div>
          </div>

          <div v-else class="p-4 rounded-lg border border-indigo-200 bg-indigo-50">
            <div class="font-semibold text-indigo-700 mb-1">已提交，请对照答案自评</div>
            <div class="flex gap-3 mt-3">
              <button
                @click="selfEvaluate(currentQ.recordId, false)"
                :disabled="submitting"
                class="flex-1 px-4 py-2 bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 rounded-lg text-sm font-medium disabled:opacity-40"
              >我答错了</button>
              <button
                @click="selfEvaluate(currentQ.recordId, true)"
                :disabled="submitting"
                class="flex-1 px-4 py-2 bg-emerald-50 hover:bg-emerald-100 text-emerald-700 border border-emerald-200 rounded-lg text-sm font-medium disabled:opacity-40"
              >我答对了</button>
            </div>
          </div>

          <div class="p-4 bg-slate-50 rounded-lg border border-slate-200">
            <div class="text-sm font-medium text-slate-700 mb-1">解析</div>
            <div class="text-sm text-slate-600 leading-relaxed" v-html="renderMath(results[currentQ.recordId].analysis)"></div>
          </div>

          <div v-if="results[currentQ.recordId].isCorrect === false && !isMockMode()" class="flex items-center justify-end gap-3">
            <span v-if="aiQuota" class="mr-auto text-xs text-slate-400">
              本周免费剩余 {{ aiQuota.remaining }} 次<template v-if="aiQuota.bonusRemaining > 0"> · 新增 {{ aiQuota.bonusRemaining }} 次</template>
            </span>
            <button
              @click="explainWithAi(currentQ.recordId)"
              :disabled="aiLoading"
              class="px-4 py-2 bg-violet-50 hover:bg-violet-100 text-violet-700 border border-violet-200 rounded-lg text-sm font-medium transition disabled:opacity-40"
            >{{ aiLoading ? 'AI 讲解生成中…' : 'AI 讲解' }}</button>
          </div>

          <div v-if="aiLoading || aiText || aiError" class="p-4 bg-violet-50/60 rounded-lg border border-violet-200">
            <div class="text-sm font-medium text-violet-700 mb-2">AI 讲解</div>
            <div v-if="aiError" class="text-sm text-rose-600">{{ aiError }}</div>
            <div v-if="aiText" class="text-sm text-slate-700 leading-relaxed" v-html="renderAiText(aiText)"></div>
            <div v-else-if="aiLoading" class="text-sm text-slate-500">正在生成…</div>
          </div>
        </div>
      </article>

      <!-- 底部操作 -->
      <div class="flex items-center justify-between">
        <button
          @click="prevQuestion"
          :disabled="currentIdx === 0"
          class="px-4 py-2 border border-slate-300 rounded-lg text-sm disabled:opacity-40 hover:bg-slate-50"
        >上一题</button>

        <div class="flex gap-2">
          <button
            v-if="!results[currentQ.recordId]"
            @click="submitCurrent"
            :disabled="!answers[currentQ.recordId]"
            class="px-5 py-2 bg-indigo-600 hover:bg-indigo-700 disabled:bg-slate-300 text-white rounded-lg text-sm font-medium transition"
          >提交答案</button>
          <button
            v-else-if="currentIdx < questions.length - 1"
            @click="nextQuestion"
            class="px-5 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg text-sm font-medium transition"
          >下一题</button>
        </div>

        <button
          @click="finishSession"
          :disabled="!allSubmitted"
          class="px-4 py-2 border border-slate-300 rounded-lg text-sm disabled:opacity-40 hover:bg-slate-50"
        >结束练习</button>
      </div>
    </section>

    <!-- 结果阶段 -->
    <section v-else-if="phase === 'result'" class="space-y-6">
      <div class="bg-white rounded-xl border border-slate-200 p-6 text-center">
        <div class="text-sm text-slate-500 mb-2">本次练习成绩</div>
        <div class="text-5xl font-bold text-indigo-600 mb-4">
          {{ Math.round(correctCount / questions.length * 100) }}<span class="text-2xl">%</span>
        </div>
        <div class="flex justify-center gap-8 text-sm text-slate-600">
          <div>答对 <strong class="text-emerald-600">{{ correctCount }}</strong> 题</div>
          <div>答错 <strong class="text-rose-600">{{ questions.length - correctCount }}</strong> 题</div>
          <div>用时 <strong>{{ formatTime(timer) }}</strong></div>
        </div>
        <button
          @click="reset"
          class="mt-6 px-6 py-2 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg font-medium transition"
        >再来一组</button>
      </div>

      <!-- 逐题回顾 -->
      <div class="space-y-3">
        <h3 class="font-medium text-slate-700">逐题回顾</h3>
        <article
          v-for="(q, i) in questions"
          :key="q.recordId"
          :class="[
            'bg-white rounded-xl border p-4',
            results[q.recordId]?.correct ? 'border-emerald-200' : 'border-rose-200'
          ]"
        >
          <div class="flex items-center gap-2 mb-2">
            <span class="text-sm font-medium text-slate-500">第 {{ i + 1 }} 题</span>
            <span
              :class="[
                'text-xs px-2 py-0.5 rounded-full font-medium',
                results[q.recordId]?.correct ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-700'
              ]"
            >{{ results[q.recordId]?.correct ? '正确' : '错误' }}</span>
          </div>
          <div class="text-slate-700 text-sm" v-html="renderMath(q.content)"></div>
        </article>
      </div>
    </section>
  </div>
</template>
