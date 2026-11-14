import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import { http } from './api'
import './style.css'
import 'katex/dist/katex.min.css'

// 启用 mock 数据：URL 加 ?mock=1 或 localStorage.mock='1'（仅开发环境）。
// 必须用动态 import：静态引入会把 mock/data.js 一起打进生产包（约 11KB 的死代码），
// 且生产环境 initMock 完全不会被调用。
async function bootstrap() {
  if (import.meta.env.DEV) {
    const { initMock } = await import('./mock')
    initMock(http)
  }
  createApp(App).use(router).mount('#app')
}

bootstrap()
