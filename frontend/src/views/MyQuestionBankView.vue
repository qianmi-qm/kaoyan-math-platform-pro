<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import api from '../api'
import { parseOptions } from '../api/normalize'
import { renderMath } from '../utils/math'
import { diffColor } from '../utils/ui'

const TYPE_LABEL = { 1: '单选', 2: '填空', 3: '大题' }
const DIFFICULTY_LABEL = { 1: '易', 2: '中', 3: '难' }
const PAGE_SIZE = 6

const cameraInput = ref(null)
const galleryInput = ref(null)
const sourceFile = ref(null)
const preview = ref('')
const extracting = ref(false)
const dragging = ref(false)
const error = ref('')
const tip = ref('')
const quota = ref(null)

const kpList = ref([])
const kpError = ref('')

const formVisible = ref(false)
const editingId = ref(null)
const saving = ref(false)
const formError = ref('')
const form = reactive({
  type: 1,
  content: '',
  options: ['', ''],
  answer: '',
  analysis: '',
  difficulty: 2,
  kpIds: [],
})

const list = ref([])
const page = ref(1)
const total = ref(0)
const listLoading = ref(false)
const listError = ref('')
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / PAGE_SIZE)))

const photoEmpty = computed(() => {
  if (!quota.value) return false
  return (quota.value.photoRemaining || 0) <= 0
})

// 编辑框里显示的是 LaTeX 源码，光看源码容易误以为"乱码"，这里给一个实时渲染预览
const contentPreview = computed(() => {
  const text = (form.content || '').trim()
  if (!text || (!text.includes('$') && !text.includes('\\(') && !text.includes('\\['))) return ''
  return renderMath(text)
})

// 题型切回单选时补齐两个空选项，避免用户看到"只有一个输入框"却不知道要自己加
watch(() => form.type, (type) => {
  if (type === 1 && form.options.length < 2) {
    form.options = ['', '']
  }
})

async function loadQuota() {
  try {
    quota.value = await api.aiQuota()
  } catch {
    quota.value = null
  }
}

async function loadKps() {
  kpError.value = ''
  try {
    kpList.value = await api.listKnowledgePoints()
  } catch (e) {
    kpError.value = e.message
  }
}

async function loadMine(resetPage = false) {
  if (resetPage) page.value = 1
  listLoading.value = true
  listError.value = ''
  try {
    const data = await api.myQuestions({ page: page.value, size: PAGE_SIZE })
    list.value = data.list || []
    total.value = data.total || 0
  } catch (e) {
    listError.value = e.message
    list.value = []
    total.value = 0
  } finally {
    listLoading.value = false
  }
}

function chooseCamera() {
  cameraInput.value?.click()
}

function chooseGallery() {
  galleryInput.value?.click()
}

function setFile(file) {
  if (!file) return
  error.value = ''
  tip.value = ''
  sourceFile.value = file
  if (preview.value) URL.revokeObjectURL(preview.value)
  preview.value = URL.createObjectURL(file)
}

function onFile(event) {
  setFile(event.target.files?.[0])
  event.target.value = ''
}

function onDrop(event) {
  dragging.value = false
  setFile(event.dataTransfer?.files?.[0])
}

async function compressImage(file) {
  if (!file.type.startsWith('image/')) throw new Error('请选择图片文件')
  const bitmap = await createImageBitmap(file)
  const maxSide = 1600
  const scale = Math.min(1, maxSide / Math.max(bitmap.width, bitmap.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(bitmap.width * scale))
  canvas.height = Math.max(1, Math.round(bitmap.height * scale))
  const ctx = canvas.getContext('2d')
  ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  bitmap.close?.()
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => {
      if (blob) resolve(new File([blob], 'question.jpg', { type: 'image/jpeg' }))
      else reject(new Error('图片压缩失败'))
    }, 'image/jpeg', 0.86)
  })
}

async function extract() {
  error.value = ''
  tip.value = ''
  if (!sourceFile.value) {
    error.value = '请先拍照或选择题目图片'
    return
  }
  extracting.value = true
  try {
    const compressed = await compressImage(sourceFile.value)
    const draft = await api.extractQuestionDraft(compressed)
    fillForm(draft)
    editingId.value = null
    formVisible.value = true
    await loadQuota()
  } catch (e) {
    error.value = e.message || '识别失败'
  } finally {
    extracting.value = false
  }
}

function fillForm(draft) {
  formError.value = ''
  form.type = draft.type === 2 || draft.type === 3 ? draft.type : 1
  form.content = draft.content || ''
  form.options = draft.type === 1 && draft.options?.length >= 2
    ? [...draft.options]
    : ['', '']
  form.answer = draft.answer || ''
  form.analysis = draft.analysis || ''
  form.difficulty = draft.difficulty || 2
  form.kpIds = Array.isArray(draft.kpIds) ? [...draft.kpIds] : []
}

function fillFormFromItem(item) {
  formError.value = ''
  editingId.value = item.id
  formVisible.value = true
  form.type = item.type
  form.content = item.content || ''
  form.options = item.type === 1 ? (parseOptions(item.options) || ['', '']).slice() : ['', '']
  if (form.type === 1 && form.options.length < 2) form.options = ['', '']
  form.answer = item.answer || ''
  form.analysis = item.analysis || ''
  form.difficulty = item.difficulty || 2
  form.kpIds = Array.isArray(item.kpIds) ? [...item.kpIds] : []
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function addOption() {
  form.options.push('')
}

function removeOption(index) {
  // 单选至少保留两个输入框，提交时后端也会再校验一次
  if (form.options.length <= 2) return
  form.options.splice(index, 1)
}

function resetForm() {
  editingId.value = null
  formVisible.value = false
  formError.value = ''
  form.type = 1
  form.content = ''
  form.options = ['', '']
  form.answer = ''
  form.analysis = ''
  form.difficulty = 2
  form.kpIds = []
}

function resetUpload() {
  sourceFile.value = null
  if (preview.value) URL.revokeObjectURL(preview.value)
  preview.value = ''
  if (cameraInput.value) cameraInput.value.value = ''
  if (galleryInput.value) galleryInput.value.value = ''
}

function validate() {
  if (!form.content.trim()) return '题干不能为空'
  if (!form.answer.trim()) return '答案不能为空'
  if (form.type === 1) {
    const options = form.options.filter((opt) => opt && opt.trim())
    if (options.length < 2) return '单选题至少需要 2 个选项'
  }
  return ''
}

async function save() {
  if (saving.value) return
  formError.value = ''
  const message = validate()
  if (message) {
    formError.value = message
    return
  }
  const payload = {
    type: form.type,
    content: form.content.trim(),
    options: form.type === 1
      ? form.options.map((opt) => opt.trim()).filter(Boolean)
      : [],
    answer: form.answer.trim(),
    analysis: form.analysis.trim() || null,
    difficulty: form.difficulty,
    kpIds: form.kpIds,
  }
  saving.value = true
  try {
    if (editingId.value) {
      await api.updateOwnQuestion(editingId.value, payload)
      tip.value = '已保存修改'
    } else {
      await api.createOwnQuestion(payload)
      tip.value = '已保存到我的题库'
    }
    resetForm()
    resetUpload()
    await loadMine(true)
  } catch (e) {
    formError.value = e.message || '保存失败'
  } finally {
    saving.value = false
  }
}

async function remove(item) {
  if (!window.confirm('删除后无法恢复，确定删除这道题吗？')) return
  error.value = ''
  try {
    await api.deleteOwnQuestion(item.id)
    tip.value = '已删除'
    if (editingId.value === item.id) resetForm()
    if (list.value.length === 1 && page.value > 1) page.value--
    await loadMine()
  } catch (e) {
    error.value = e.message || '删除失败'
  }
}

function prevPage() {
  if (page.value > 1) {
    page.value--
    loadMine()
  }
}

function nextPage() {
  if (page.value < totalPages.value) {
    page.value++
    loadMine()
  }
}

function formatTime(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 16)
}

onMounted(() => {
  loadQuota()
  loadKps()
  loadMine()
})

onBeforeUnmount(() => {
  if (preview.value) URL.revokeObjectURL(preview.value)
})
</script>

<template>
  <div class="mx-auto max-w-4xl space-y-6">
    <header class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <div class="eyebrow">My Question Bank</div>
        <h1 class="mt-2 text-2xl font-bold tracking-tight text-slate-900 sm:text-3xl">我的题库</h1>
        <p class="mt-2 max-w-xl text-sm leading-6 text-slate-500">
          拍照识别后保存为自己的私有题，只有你能看到；练习、判分、错题本与公共题共用同一套记录。
        </p>
      </div>
      <div class="flex flex-wrap items-center gap-2">
        <div v-if="quota" class="chip bg-white text-slate-500 ring-1 ring-slate-200">
          <span class="mr-1 h-1.5 w-1.5 rounded-full" :class="photoEmpty ? 'bg-rose-500' : 'bg-emerald-500'"></span>
          今日识图 {{ quota.photoRemaining }}/{{ quota.photoLimit }} 次
        </div>
        <span class="chip bg-white text-slate-500 ring-1 ring-slate-200">共 {{ total }} 题</span>
      </div>
    </header>

    <div v-if="error" class="flex items-start gap-2 rounded-xl border border-rose-100 bg-rose-50 px-4 py-3 text-sm text-rose-600">
      <span class="mt-0.5">!</span><span>{{ error }}</span>
    </div>
    <div v-if="tip" class="flex items-start gap-2 rounded-xl border border-emerald-100 bg-emerald-50 px-4 py-3 text-sm text-emerald-700">
      <span class="mt-0.5">✓</span><span>{{ tip }}</span>
    </div>
    <div v-if="kpError" class="flex items-start gap-2 rounded-xl border border-amber-100 bg-amber-50 px-4 py-3 text-sm text-amber-700">
      <span class="mt-0.5">!</span><span>知识点加载失败：{{ kpError }}</span>
    </div>

    <section
      class="app-card relative overflow-hidden p-5 sm:p-7"
      :class="dragging ? 'border-indigo-400 ring-4 ring-indigo-500/10' : ''"
      @dragover.prevent="dragging = true"
      @dragleave.prevent="dragging = false"
      @drop.prevent="onDrop"
    >
      <input ref="cameraInput" type="file" accept="image/*" capture="environment" class="hidden" @change="onFile" />
      <input ref="galleryInput" type="file" accept="image/*" class="hidden" @change="onFile" />

      <div v-if="!preview" class="relative rounded-2xl border border-dashed border-slate-200 bg-slate-50/60 px-5 py-10 text-center sm:py-12">
        <div class="mx-auto grid h-14 w-14 place-items-center rounded-2xl bg-white text-2xl shadow-sm ring-1 ring-slate-100">✚</div>
        <h2 class="mt-4 text-base font-semibold text-slate-800">拍一道题，收进自己的题库</h2>
        <p class="mx-auto mt-1.5 max-w-sm text-xs leading-5 text-slate-400">
          AI 识别题干、选项与解析，你可以先改再保存。图片只用于本次识别，不会保存。
        </p>
        <div class="mt-5 flex flex-wrap justify-center gap-2">
          <button class="btn-primary" @click="chooseCamera"><span>📷</span>拍照录入</button>
          <button class="btn-secondary" @click="chooseGallery">从相册选择</button>
        </div>
        <p class="mt-3 text-[10px] text-slate-400">也可以直接把图片拖进来</p>
      </div>

      <div v-else class="space-y-4">
        <div class="relative overflow-hidden rounded-2xl bg-slate-900">
          <img :src="preview" alt="题目预览" class="mx-auto max-h-[360px] w-auto object-contain opacity-95" />
          <div v-if="extracting" class="absolute inset-0 bg-slate-950/30">
            <div class="scan-line absolute inset-x-0 top-0 h-1 bg-gradient-to-r from-transparent via-indigo-300 to-transparent shadow-[0_0_24px_rgba(129,140,248,.9)]"></div>
          </div>
          <div v-if="extracting" class="absolute inset-x-0 bottom-0 bg-gradient-to-t from-slate-950/80 to-transparent p-4 text-center">
            <div class="inline-flex items-center gap-2 rounded-full bg-white/10 px-3 py-1.5 text-xs text-white backdrop-blur">
              <span class="h-1.5 w-1.5 animate-pulse rounded-full bg-emerald-300"></span>
              正在识别题目…
            </div>
          </div>
        </div>
        <div class="flex flex-wrap justify-center gap-2">
          <button class="btn-secondary" :disabled="extracting" @click="chooseCamera">重拍</button>
          <button class="btn-secondary" :disabled="extracting" @click="chooseGallery">换一张</button>
          <button class="btn-primary min-w-32" :disabled="extracting" @click="extract">
            {{ extracting ? '识别中…' : '识别并填写' }}
          </button>
          <button class="btn-secondary" :disabled="extracting" @click="resetUpload">取消</button>
        </div>
      </div>
    </section>

    <section v-if="formVisible" class="app-card space-y-5 p-5 sm:p-7 fade-up">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 class="text-sm font-semibold text-slate-900">{{ editingId ? '编辑题目' : '确认识别结果' }}</h2>
          <p class="mt-1 text-xs text-slate-400">保存后只有你自己能看到，也可以随时回来修改。</p>
        </div>
        <button class="text-xs text-slate-400 hover:text-slate-600" @click="resetForm">收起</button>
      </div>

      <div class="grid gap-4 sm:grid-cols-2">
        <label class="block">
          <span class="mb-1.5 block text-xs font-medium text-slate-500">题型</span>
          <select v-model.number="form.type" class="input-field">
            <option :value="1">单选题</option>
            <option :value="2">填空题</option>
            <option :value="3">大题</option>
          </select>
        </label>
        <label class="block">
          <span class="mb-1.5 block text-xs font-medium text-slate-500">难度</span>
          <select v-model.number="form.difficulty" class="input-field">
            <option :value="1">易</option>
            <option :value="2">中</option>
            <option :value="3">难</option>
          </select>
        </label>
      </div>

      <label class="block">
        <span class="mb-1.5 block text-xs font-medium text-slate-500">题干</span>
        <textarea v-model="form.content" rows="4" class="input-field resize-y" placeholder="支持 LaTeX，例如 $\\lim_{x\\to 0}\\frac{\\sin x}{x}$"></textarea>
      </label>
      <div v-if="contentPreview" class="rounded-xl border border-slate-200 bg-slate-50/60 px-3 py-2">
        <div class="mb-1 text-[10px] text-slate-400">公式预览（保存后按此显示）</div>
        <div class="text-sm leading-6 text-slate-800" v-html="contentPreview"></div>
      </div>

      <div v-if="form.type === 1" class="space-y-2">
        <div class="flex items-center justify-between">
          <span class="text-xs font-medium text-slate-500">选项（至少 2 个）</span>
          <button class="text-xs text-indigo-600 hover:underline" @click="addOption">添加选项</button>
        </div>
        <div v-for="(_, index) in form.options" :key="index" class="flex items-center gap-2">
          <span class="w-5 shrink-0 text-center text-xs font-semibold text-slate-400">{{ String.fromCharCode(65 + index) }}</span>
          <input v-model="form.options[index]" class="input-field flex-1" :placeholder="`选项 ${String.fromCharCode(65 + index)}`" />
          <button class="shrink-0 text-xs text-slate-400 hover:text-rose-500 disabled:opacity-40" :disabled="form.options.length <= 2" @click="removeOption(index)">移除</button>
        </div>
      </div>

      <label class="block">
        <span class="mb-1.5 block text-xs font-medium text-slate-500">答案</span>
        <input v-model="form.answer" class="input-field" placeholder="单选题填选项字母，例如 A" />
      </label>

      <label class="block">
        <span class="mb-1.5 block text-xs font-medium text-slate-500">解析（可选）</span>
        <textarea v-model="form.analysis" rows="4" class="input-field resize-y" placeholder="分步解析，一行一步"></textarea>
      </label>

      <div>
        <span class="mb-1.5 block text-xs font-medium text-slate-500">知识点（可选）</span>
        <div v-if="kpList.length" class="max-h-44 overflow-y-auto rounded-xl border border-slate-100 bg-slate-50/60 p-3">
          <div class="grid gap-2 sm:grid-cols-2">
            <label v-for="kp in kpList" :key="kp.id" class="flex items-center gap-2 text-xs text-slate-600">
              <input v-model="form.kpIds" type="checkbox" :value="kp.id" class="h-3.5 w-3.5 rounded border-slate-300 text-indigo-600 focus:ring-indigo-500" />
              <span>{{ kp.level === 1 ? kp.name : '　' + kp.name }}</span>
            </label>
          </div>
        </div>
        <p v-else class="text-xs text-slate-400">暂无知识点数据，可以先不选。</p>
      </div>

      <p v-if="formError" class="text-xs text-rose-600">{{ formError }}</p>

      <div class="flex flex-wrap gap-2">
        <button class="btn-primary min-w-32" :disabled="saving" @click="save">
          {{ saving ? '保存中…' : (editingId ? '保存修改' : '保存到我的题库') }}
        </button>
        <button class="btn-secondary" :disabled="saving" @click="resetForm">取消</button>
      </div>
    </section>

    <section class="space-y-3">
      <div class="flex items-center justify-between">
        <h2 class="text-sm font-semibold text-slate-800">我创建的题</h2>
        <button class="text-xs text-slate-400 hover:text-slate-600" :disabled="listLoading" @click="loadMine()">刷新</button>
      </div>

      <div v-if="listError" class="flex items-start gap-2 rounded-xl border border-rose-100 bg-rose-50 px-4 py-3 text-sm text-rose-600">
        <span class="mt-0.5">!</span><span>{{ listError }}</span>
      </div>

      <div v-if="listLoading" class="app-card flex items-center justify-center gap-2 py-14 text-sm text-slate-400">
        <span class="h-2 w-2 animate-pulse rounded-full bg-indigo-400"></span>加载中…
      </div>
      <div v-else-if="!list.length" class="app-card py-14 text-center">
        <div class="text-3xl opacity-30">∅</div>
        <p class="mt-2 text-sm text-slate-400">还没有自建题，拍一张试试吧</p>
      </div>

      <article v-for="item in list" :key="item.id" class="app-card p-5 sm:p-6">
        <div class="mb-3 flex flex-wrap items-start justify-between gap-3">
          <div class="flex flex-wrap items-center gap-2">
            <span :class="['chip', diffColor(item.difficulty)]">{{ DIFFICULTY_LABEL[item.difficulty] || item.difficulty }}</span>
            <span class="chip bg-slate-100 text-slate-600">{{ TYPE_LABEL[item.type] || item.type }}</span>
            <span v-for="name in item.kpNames" :key="name" class="text-[11px] text-slate-400">#{{ name }}</span>
          </div>
          <span class="text-[11px] text-slate-400">{{ formatTime(item.createdAt) }}</span>
        </div>
        <div class="text-[15px] leading-8 text-slate-800" v-html="renderMath(item.content)"></div>
        <div v-if="parseOptions(item.options)?.length" class="mt-3 grid gap-2 sm:grid-cols-2">
          <div v-for="(opt, index) in parseOptions(item.options)" :key="index" class="rounded-xl border border-slate-100 bg-slate-50/70 px-3.5 py-2 text-sm text-slate-600" v-html="renderMath(opt)"></div>
        </div>
        <div class="mt-4 flex flex-wrap items-center gap-2 border-t border-slate-100 pt-3">
          <RouterLink :to="{ path: '/practice', query: { questionId: item.id } }" class="rounded-lg bg-indigo-50 px-3 py-1.5 text-xs font-medium text-indigo-600 transition hover:bg-indigo-100">练这道</RouterLink>
          <button class="btn-secondary !px-3 !py-1.5 !text-xs" @click="fillFormFromItem(item)">编辑</button>
          <button class="rounded-lg px-3 py-1.5 text-xs font-medium text-rose-600 transition hover:bg-rose-50" @click="remove(item)">删除</button>
          <span class="ml-auto font-mono text-[11px] text-slate-300">#{{ item.id }}</span>
        </div>
      </article>

      <div v-if="total > PAGE_SIZE" class="flex items-center justify-center gap-3 pt-2 text-sm">
        <button :disabled="page <= 1" class="btn-secondary !px-3 !py-1.5" @click="prevPage">上一页</button>
        <span class="text-xs text-slate-400">第 {{ page }} / {{ totalPages }} 页</span>
        <button :disabled="page >= totalPages" class="btn-secondary !px-3 !py-1.5" @click="nextPage">下一页</button>
      </div>
    </section>
  </div>
</template>
