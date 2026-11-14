import { defineConfig, devices } from '@playwright/test'

/**
 * 端到端只覆盖"三条主干流程"，不追求覆盖率：
 * 登录页渲染、忘记密码提交、注册后进入复习页。
 *
 * 为什么不测 AI 讲解和拍照搜题：它们要调真实第三方接口，
 * 有费用、有耗时、返回还不确定，放进 CI 会变成"随机失败"的噪音。
 * 这两条链路的验证方式是人工验收 + 后端单元测试。
 *
 * 地址用环境变量传：本地跑默认 localhost，
 * 在容器里跑时传 http://host.docker.internal:5173。
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  fullyParallel: false,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: process.env.E2E_BASE_URL || 'http://localhost:5173',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
