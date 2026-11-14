/**
 * 登录态管理：内存里的响应式状态 + localStorage 持久化 + 跨标签页同步。
 *
 * 为什么是"内存 reactive + localStorage 双写"：
 * - 用 reactive 而不是普通对象：模板、computed 依赖 authState.xxx 时会自动重渲染，
 *   登录/登出不需要手动通知组件刷新；
 * - 仍然写 localStorage：刷新页面后内存状态丢失，必须能恢复；同时也让多个标签页共享同一份登录态。
 *
 * 安全性说明（知道边界比盲目自信更重要）：token 存在 localStorage 意味着一旦出现 XSS，
 * 攻击者可以直接读走 token。更稳的方案是 httpOnly + SameSite Cookie，
 * 但那样后端要处理 CSRF、跨域携带凭证，与当前"SPA 直接带 Authorization"的架构不兼容，
 * 属于权衡后的选择；真正的防线是严格的 XSS 防护（本项目对 AI 输出做了 DOMPurify）。
 */
import { reactive } from 'vue'

// key 带前缀，避免和同域下其他本地调试页面冲突（localStorage 按域名共享，不分路径）。
const TOKEN_KEY = 'kaoyan_token'
const REFRESH_KEY = 'kaoyan_refresh_token'
const USER_KEY = 'kaoyan_user'

function readUser() {
  // 必须 try/catch：localStorage 是用户可编辑的纯文本，
  // 手改坏或旧版本格式残留都会让 JSON.parse 抛错，不兜住会导致整个应用白屏。
  try {
    return JSON.parse(localStorage.getItem(USER_KEY) || 'null')
  } catch {
    return null
  }
}

/**
 * 全局唯一的登录态。组件和拦截器都读这一份，保证"谁都不会拿到过期的副本"。
 * 初始值直接从 localStorage 恢复，所以刷新页面后不会闪一下未登录再跳回来。
 */
export const authState = reactive({
  token: localStorage.getItem(TOKEN_KEY) || '',
  refreshToken: localStorage.getItem(REFRESH_KEY) || '',
  user: readUser(),
})

/**
 * 登录成功 / 刷新成功后写入登录态，同时更新内存与 localStorage。
 *
 * 输入是后端 AuthResponse：{ token, refreshToken, userId, username, role, expiresIn }。
 * 注意它不包含 email、emailVerified 等完整用户资料 —— 这也是下面必须合并旧 user 的原因。
 */
export function setAuth(data) {
  authState.token = data.token
  // refreshToken 可能为空（例如某些老接口只返回 access），用 '' 而不是 undefined，
  // 保证 authState 的字段类型稳定，判断时不用区分 null/undefined。
  authState.refreshToken = data.refreshToken || ''
  // refresh 接口不返回 email，这里必须合并旧 user，
  // 否则每 2 小时刷新一次就会把"已绑定邮箱"重置成未绑定
  //
  // 先展开旧 user 再覆盖已知字段，属于"部分更新"语义：
  // 用 {...data} 整体替换会丢掉 email 等字段，导致刷新后页面突然显示"未绑定邮箱"。
  authState.user = {
    ...authState.user,
    id: data.userId,
    username: data.username,
    // role 三级兜底：新值 → 旧值 → USER。后端若某次没带 role，不能把管理员降级成普通用户，
    // 更不能兜成 ADMIN（提权）。
    role: data.role || authState.user?.role || 'USER',
  }
  // 三个 key 分开写，没有事务性：极端情况下（写第二个时标签页崩溃）可能不一致，
  // 下次启动会表现为"有 token 但 user 为空"，页面按未登录的默认值渲染，不会崩。
  localStorage.setItem(TOKEN_KEY, data.token)
  localStorage.setItem(REFRESH_KEY, authState.refreshToken)
  localStorage.setItem(USER_KEY, JSON.stringify(authState.user))
}

/**
 * 清空登录态。只清本地，不等同于"服务端撤销"。
 *
 * 真正让 token 失效必须调用 POST /auth/logout（后端递增 tokenVersion）。
 * 如果只调 clearAuth，被盗走的那枚 token 在过期前依然能调接口 ——
 * 所以正常登出流程是"先调 logout 接口，再 clearAuth"，两者缺一不可。
 */
export function clearAuth() {
  authState.token = ''
  authState.refreshToken = ''
  authState.user = null
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(REFRESH_KEY)
  localStorage.removeItem(USER_KEY)
}

/**
 * 局部更新用户资料（改邮箱、/auth/me 拉最新资料后调用）。
 * 合并而不是替换，避免只传一个 email 就把 username/role 冲掉。
 */
export function updateUser(user) {
  if (!user) return
  authState.user = { ...authState.user, ...user }
  localStorage.setItem(USER_KEY, JSON.stringify(authState.user))
}

/**
 * 其他标签页刷新/登出后，从 localStorage 同步最新 token/角色。
 *
 * 为什么需要它：axios 拦截器的单飞只在一个标签页内有效，
 * A 标签页刷新 token 后，B 标签页内存里还是旧 token（且旧 token 已被轮换作废）。
 * 收到 storage 事件或刷新失败时主动读一次，就能跟上，而不是被直接踢下线。
 */
export function syncFromStorage() {
  authState.token = localStorage.getItem(TOKEN_KEY) || ''
  authState.refreshToken = localStorage.getItem(REFRESH_KEY) || ''
  authState.user = readUser()
}

if (typeof window !== 'undefined') {
  // storage 事件只在"其他标签页"修改时才触发，当前标签页自己写不会触发（规范如此），
  // 所以不存在 setAuth 与 syncFromStorage 互相覆盖的回环。
  // event.key 为 null 表示 localStorage.clear()，这种也要同步（等价于全端登出）。
  window.addEventListener('storage', (event) => {
    if (!event.key || [TOKEN_KEY, REFRESH_KEY, USER_KEY].includes(event.key)) {
      syncFromStorage()
    }
  })
}

/**
 * 演示模式开关：没有后端时用 mock 数据跑通界面，只在本地手动开启。
 * 非开发构建一律返回 false：线上的 ?mock=1 不能变成"任何访客都能绕过登录"的后门。
 */
export function isMockMode() {
  if (!import.meta.env.DEV) return false
  return typeof localStorage !== 'undefined' && localStorage.getItem('mock') === '1'
}

/**
 * 是否"看起来已登录"。注意它不解析 exp：
 * access token 可能已过期但 refresh 仍有效，这时页面应先按已登录渲染，
 * 让请求自然触发 401 → 自动刷新，而不是一启动就把用户弹回登录页。
 */
export function isLoggedIn() {
  return Boolean(authState.token) || isMockMode()
}

/**
 * 给原生 fetch 用的鉴权头（主要服务 SSE 流式接口）。
 * 裸 fetch 不经过 axios 拦截器，拿不到自动附加的 Authorization，只能手动拼。
 */
export function authHeaders() {
  return authState.token ? { Authorization: `Bearer ${authState.token}` } : {}
}

export function isAdmin() {
  return authState.user?.role === 'ADMIN'
}
