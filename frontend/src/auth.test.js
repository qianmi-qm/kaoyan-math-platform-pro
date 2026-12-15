import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 登录态是"内存 + localStorage 双写"，出错方式很隐蔽：
 * 刷新 token 时用整条响应替换 user，就会把 email 冲掉，页面突然显示"未绑定邮箱"。
 * 这里锁住的就是这一类"部分更新"语义。
 */
describe('auth 登录态', () => {
  beforeEach(() => {
    localStorage.clear()
    // 每个用例都重新加载模块，才能验证"从 localStorage 恢复"的初始化逻辑
    vi.resetModules()
  })

  const load = () => import('./auth.js')

  it('登录后 token 与 user 同时写入内存和 localStorage', async () => {
    const { authState, setAuth } = await load()
    setAuth({ token: 't1', refreshToken: 'r1', userId: 1, username: 'u', role: 'USER' })

    expect(authState.token).toBe('t1')
    expect(localStorage.getItem('kaoyan_token')).toBe('t1')
    expect(JSON.parse(localStorage.getItem('kaoyan_user')).username).toBe('u')
  })

  it('刷新 token 时保留 email 等不在响应里的字段', async () => {
    const { authState, setAuth, updateUser } = await load()
    setAuth({ token: 't1', userId: 1, username: 'u', role: 'USER' })
    // email 来自 /auth/me 之类的接口，不在登录响应里
    updateUser({ email: 'a@b.com' })
    // refresh 接口只回 token + 基础信息，没有 email
    setAuth({ token: 't2', userId: 1, username: 'u', role: 'USER' })

    expect(authState.user.email).toBe('a@b.com')
    expect(authState.token).toBe('t2')
  })

  it('响应缺 role 时沿用旧角色，不把管理员降级', async () => {
    const { authState, setAuth } = await load()
    setAuth({ token: 't1', userId: 1, username: 'admin', role: 'ADMIN' })
    setAuth({ token: 't2', userId: 1, username: 'admin' })

    expect(authState.user.role).toBe('ADMIN')
  })

  it('首次登录且响应无 role 时兜底为 USER，不会兜成 ADMIN', async () => {
    const { authState, setAuth } = await load()
    setAuth({ token: 't1', userId: 1, username: 'u' })

    expect(authState.user.role).toBe('USER')
  })

  it('refreshToken 缺失时写空字符串，保持字段类型稳定', async () => {
    const { authState, setAuth } = await load()
    setAuth({ token: 't1', userId: 1, username: 'u' })

    expect(authState.refreshToken).toBe('')
  })

  it('登出后内存与 localStorage 都清空', async () => {
    const { authState, setAuth, clearAuth } = await load()
    setAuth({ token: 't1', refreshToken: 'r1', userId: 1, username: 'u' })
    clearAuth()

    expect(authState.token).toBe('')
    expect(authState.user).toBeNull()
    expect(localStorage.getItem('kaoyan_token')).toBeNull()
    expect(localStorage.getItem('kaoyan_user')).toBeNull()
  })

  it('updateUser 是合并不是替换，不会冲掉 username', async () => {
    const { authState, setAuth, updateUser } = await load()
    setAuth({ token: 't1', userId: 1, username: 'u', role: 'USER' })
    updateUser({ email: 'x@y.com' })

    expect(authState.user.email).toBe('x@y.com')
    expect(authState.user.username).toBe('u')
    expect(authState.user.role).toBe('USER')
  })

  it('localStorage 里的 user 是坏 JSON 时不白屏', async () => {
    localStorage.setItem('kaoyan_user', '{not json')
    const { authState } = await load()

    expect(authState.user).toBeNull()
  })

  it('未登录时鉴权头为空，登录后为 Bearer', async () => {
    const { setAuth, authHeaders } = await load()
    expect(authHeaders()).toEqual({})

    setAuth({ token: 'abc', userId: 1, username: 'u' })
    expect(authHeaders()).toEqual({ Authorization: 'Bearer abc' })
  })

  it('isAdmin 只认 ADMIN', async () => {
    const { setAuth, isAdmin } = await load()
    setAuth({ token: 't1', userId: 1, username: 'u', role: 'USER' })
    expect(isAdmin()).toBe(false)

    setAuth({ token: 't2', userId: 2, username: 'a', role: 'ADMIN' })
    expect(isAdmin()).toBe(true)
  })
})
