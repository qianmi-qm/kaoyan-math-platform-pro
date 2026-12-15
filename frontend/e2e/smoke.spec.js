import { expect, test } from '@playwright/test'

/**
 * 冒烟级 e2e：验证"页面能开、关键按钮能点、关键接口能通"。
 * 断言尽量用文案正则而不是精确 className，避免改样式就挂。
 */

test('登录页展示品牌，并能切到注册表单', async ({ page }) => {
  const pageErrors = []
  page.on('pageerror', (error) => pageErrors.push(error.message))

  await page.goto('/login')
  await expect(page.getByText('千米考研').first()).toBeVisible()

  await page.getByRole('button', { name: '注册' }).click()
  await expect(page.getByPlaceholder('you@example.com')).toBeVisible()
  await expect(page.getByPlaceholder('再输入一次')).toBeVisible()

  // 页面报错（不是接口报错）通常意味着模板或脚本崩了
  expect(pageErrors).toEqual([])
})

test('忘记密码提交后给出统一提示，不暴露邮箱是否注册过', async ({ page }) => {
  await page.goto('/forgot-password')
  await page.getByPlaceholder('you@example.com').fill('nobody-e2e@example.com')
  await page.getByRole('button', { name: /发送重置链接/ }).click()

  // 无论邮箱存在与否，文案都必须是这一句，否则就成了账号探测器
  await expect(page.getByText(/重置链接已发送|已发送/)).toBeVisible({ timeout: 20_000 })
})

test('注册新账号后可进入复习页', async ({ page }) => {
  const suffix = Date.now().toString().slice(-8)
  const username = `e2e${suffix}`
  const password = 'E2ePass2026'

  await page.goto('/login')
  await page.getByRole('button', { name: '注册' }).click()

  await page.getByPlaceholder('3~50 位字母、数字或下划线').fill(username)
  await page.getByPlaceholder('至少 6 位').fill(password)
  await page.getByPlaceholder('you@example.com').fill(`${username}@example.com`)
  await page.getByPlaceholder('再输入一次').fill(password)
  await page.locator('button[type="submit"]').click()

  // 注册成功后直接登录并跳转，不应停留在登录页
  await expect(page).not.toHaveURL(/\/login/, { timeout: 30_000 })

  await page.goto('/review')
  await expect(page.getByText(/今日复习/).first()).toBeVisible({ timeout: 20_000 })
})
