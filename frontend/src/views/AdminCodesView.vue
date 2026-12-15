<script setup>
import { computed, onMounted, ref } from 'vue'
import api from '../api'

const codes = ref([])
const count = ref(1)
const times = ref(10)
const status = ref('')
const error = ref('')
const notice = ref('')
const loading = ref(false)
const generating = ref(false)

const unusedCount = computed(() => codes.value.filter((c) => c.status === 0).length)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const params = { limit: 100 }
    if (status.value !== '') params.status = status.value
    codes.value = await api.adminListCodes(params)
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

async function generate() {
  if (generating.value) return
  generating.value = true
  error.value = ''
  notice.value = ''
  try {
    const created = await api.adminGenerateCodes({ count: Number(count.value), times: Number(times.value) })
    notice.value = `已生成 ${created.length} 张，每张 ${times.value} 次`
    // 生成完立刻把码放出来，管理员可以直接复制发人
    await copyText(created.join('\n'))
    await load()
  } catch (e) {
    error.value = e.message
  } finally {
    generating.value = false
  }
}

async function copyText(text) {
  try {
    await navigator.clipboard.writeText(text)
    notice.value += '（已复制到剪贴板）'
  } catch {
    // 非 HTTPS 或浏览器拒绝时静默失败：码在列表里仍然可见可手抄
  }
}

async function copyCode(code) {
  notice.value = ''
  await copyText(code)
  if (!notice.value) notice.value = '已复制'
}

function fmt(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

onMounted(load)
</script>

<template>
  <div class="space-y-5">
    <header class="flex flex-wrap items-end justify-between gap-3">
      <div>
        <div class="eyebrow">Admin</div>
        <h1 class="mt-2 text-2xl font-semibold tracking-tight text-slate-900">卡密管理</h1>
        <p class="mt-1 text-sm text-slate-500">
          个人学习演示项目，卡密仅作功能测试，不涉及任何收费。当前列表未使用 {{ unusedCount }} 张。
        </p>
      </div>
      <button class="btn-secondary" :disabled="loading" @click="load">刷新</button>
    </header>

    <section class="app-card p-5">
      <div class="grid gap-3 sm:grid-cols-[110px_110px_1fr_auto] sm:items-end">
        <label class="block text-xs text-slate-500">
          生成数量
          <input v-model="count" type="number" min="1" max="100" class="input-field mt-1 w-full" />
        </label>
        <label class="block text-xs text-slate-500">
          每张次数
          <input v-model="times" type="number" min="1" max="1000" class="input-field mt-1 w-full" />
        </label>
        <label class="block text-xs text-slate-500">
          列表筛选
          <select v-model="status" class="input-field mt-1 w-full" @change="load">
            <option value="">全部</option>
            <option value="0">未使用</option>
            <option value="1">已使用</option>
          </select>
        </label>
        <button class="btn-primary" :disabled="generating" @click="generate">
          {{ generating ? '生成中…' : '生成卡密' }}
        </button>
      </div>
      <p v-if="error" class="mt-3 text-xs text-rose-600">{{ error }}</p>
      <p v-if="notice" class="mt-3 text-xs text-emerald-600">{{ notice }}</p>
      <p class="mt-3 text-xs leading-5 text-slate-400">
        默认 10 次 = 1 元档。生成后会自动尝试复制到剪贴板，失败也不影响列表里的码。
      </p>
    </section>

    <section class="app-card overflow-hidden">
      <div v-if="loading" class="p-6 text-sm text-slate-400">加载中…</div>
      <div v-else-if="!codes.length" class="p-6 text-sm text-slate-400">还没有卡密，先生成一批。</div>
      <div v-else class="overflow-x-auto">
        <table class="w-full text-left text-sm">
          <thead class="bg-slate-50 text-xs text-slate-500">
            <tr>
              <th class="px-4 py-3 font-medium">卡密</th>
              <th class="px-4 py-3 font-medium">次数</th>
              <th class="px-4 py-3 font-medium">状态</th>
              <th class="px-4 py-3 font-medium">兑换人</th>
              <th class="px-4 py-3 font-medium">兑换时间</th>
              <th class="px-4 py-3 font-medium">生成时间</th>
              <th class="px-4 py-3"></th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="row in codes" :key="row.code" class="hover:bg-slate-50/60">
              <td class="px-4 py-3 font-mono text-[13px] text-slate-800">{{ row.code }}</td>
              <td class="px-4 py-3 text-slate-600">{{ row.times }}</td>
              <td class="px-4 py-3">
                <span
                  class="chip"
                  :class="row.status === 0 ? 'bg-emerald-50 text-emerald-700' : 'bg-slate-100 text-slate-500'"
                >
                  {{ row.status === 0 ? '未使用' : '已使用' }}
                </span>
              </td>
              <td class="px-4 py-3 text-slate-600">{{ row.redeemedBy || '—' }}</td>
              <td class="px-4 py-3 text-slate-500">{{ fmt(row.redeemedAt) }}</td>
              <td class="px-4 py-3 text-slate-500">{{ fmt(row.createdAt) }}</td>
              <td class="px-4 py-3 text-right">
                <button v-if="row.status === 0" class="text-xs text-indigo-600 hover:text-indigo-700" @click="copyCode(row.code)">
                  复制
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
