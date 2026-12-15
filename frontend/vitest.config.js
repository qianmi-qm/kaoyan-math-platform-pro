import { defineConfig } from 'vitest/config'

// 前端单测只覆盖纯逻辑（接口适配、登录态、公式渲染），
// 不加载 Vue 组件，所以这里不引入 @vitejs/plugin-vue。
// 用 jsdom 是因为 DOMPurify 需要 window/document 才能工作。
export default defineConfig({
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.js'],
  },
})
