import { afterEach, describe, expect, it } from 'vitest'
import { authState, clearAuth, setAuth } from '../auth.js'
import { http } from './index.js'

/**
 * 页面按"业务码"分支（例如 4291 额度用完 → 自动展开兑换面板），
 * 所以两条响应路径都必须把 body.code 挂到 Error 上：
 * - 成功分支：HTTP 200 + code !== 0
 * - 错误分支：HTTP 4xx/5xx + Result 体（后端的业务异常走这里）
 */
describe('api 响应拦截器', () => {
  const originalAdapter = http.defaults.adapter

  afterEach(() => {
    http.defaults.adapter = originalAdapter
    clearAuth()
  })

  it('HTTP 200 但业务码非 0：Error 上带 code', async () => {
    http.defaults.adapter = async (config) => ({
      data: { code: 4001, message: '参数错误' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    })

    await expect(http.get('/any')).rejects.toMatchObject({
      code: 4001,
      message: '参数错误',
    })
  })

  it('HTTP 429 + QUOTA_EXHAUSTED：Error 上带 4291，页面才能展开兑换面板', async () => {
    http.defaults.adapter = async (config) => {
      const error = new Error('Request failed with status code 429')
      error.config = config
      error.response = {
        status: 429,
        data: { code: 4291, message: '本周免费次数已用完' },
        headers: {},
      }
      throw error
    }

    await expect(http.get('/ai/photo-search')).rejects.toMatchObject({
      code: 4291,
      message: '本周免费次数已用完',
    })
  })

  it('修改密码输错原密码返回 401：原样报错，不清空当前登录态', async () => {
    setAuth({ token: 'tok-live', refreshToken: 'ref-live', userId: 1, username: 'u', role: 'USER' })
    http.defaults.adapter = async (config) => {
      const error = new Error('Request failed with status code 401')
      error.config = config
      error.response = {
        status: 401,
        data: { code: 4010, message: '原密码错误' },
        headers: {},
      }
      throw error
    }

    await expect(http.post('/auth/password', { oldPassword: 'bad', newPassword: 'new' }))
      .rejects.toMatchObject({ code: 4010, message: '原密码错误' })
    expect(authState.token).toBe('tok-live')
  })
})
