import axios from 'axios'
import { authState, clearAuth, setAuth, syncFromStorage } from '../auth'
import {
  flattenKnowledgePoints,
  normalizeImportResult,
  normalizePracticeRecord,
  normalizeQuestionPage,
  normalizeReport,
  normalizeReportRange,
  normalizeReviewStats,
  normalizeReviewTask,
} from './normalize'

/**
 * 全局唯一的 axios 实例。
 *
 * - baseURL '/api'：开发环境由 vite proxy 转发到后端，生产由同域反向代理转发；
 *   写死绝对地址会让本地/测试/生产三套环境各改一次代码，也更容易踩跨域。
 * - timeout 15s：普通接口够用；AI 讲解、图片搜题这类长任务单独放大超时（见文件末尾），
 *   而不是把全局超时调到 2 分钟 —— 那会让真正卡死的普通请求也拖 2 分钟才报错。
 *
 * 所有页面都 import 这个实例，而不是各自 axios.get：拦截器只挂在实例上，
 * 绕过实例的请求（例如 fetch）就享受不到统一剥壳、自动带 token、401 刷新。
 */
export const http = axios.create({ baseURL: '/api', timeout: 15000 })

// 只存在于内存、不落 localStorage 的"正在刷新"标记。
// 落盘没有意义：刷新是同一时刻的并发协调，跨标签页要靠 storage 事件同步 token，不是同步 Promise。
let refreshPromise = null

// 跳登录页的一次性标记：并发 401 时只允许触发一次 location.assign。
// 页面卸载后模块会重新初始化，所以不需要手动复位。
let redirectingToLogin = false

/**
 * 单飞（single flight）刷新：并发调用只会真正发出一次 /auth/refresh，
 * 其余调用等待同一个 Promise，拿到同一个新 token。
 *
 * 为什么必须单飞：后端 refresh 是"轮换 + 递增 tokenVersion"的（见 AuthService.refresh）。
 * 假设 5 个请求同时 401 各自去刷新：
 *   第 1 个刷新成功 → 服务端 version 从 3 变 4，签发 T4；
 *   第 2 个带着旧 refresh 再来 → version 已是 4，直接判定失效 → 前端被登出。
 * 于是出现"明明刚刷新成功却被踢下线"。单飞把并发压成一个请求，从根上避免互相作废。
 *
 * 用 .finally 清空而不是 .then：刷新失败也必须复位，否则 refreshPromise 永久停在
 * rejected 状态，之后每次 401 都复用这个失败的 Promise，永远刷不回来。
 */
export function refreshAccessToken() {
  if (!refreshPromise) {
    refreshPromise = axios
      .post('/api/auth/refresh', { refreshToken: authState.refreshToken })
      .then((resp) => {
        if (resp.data.code !== 0) throw new Error(resp.data.message || '刷新失败')
        setAuth(resp.data.data)
        return resp.data.data.token
      })
      .finally(() => {
        refreshPromise = null
      })
  }
  return refreshPromise
}

/**
 * 请求拦截器：在"请求真正发出的那一刻"读取最新 token。
 *
 * 注意不能在 axios.create 时用 default headers 写死 token：
 * 那样实例创建后就固定了，登录/刷新后仍然是旧值。
 * 也不能在调用处手动塞 Authorization：几十个接口方法，总有一处会漏，
 * 而且刷新后旧页面闭包里拿到的仍是旧 token。
 */
http.interceptors.request.use((config) => {
  // 这里读的是 reactive 的 authState，每次发请求都取当前值 —— 这也是重放旧请求
  // 时能自动用上新 token 的原因（下面的 http(original) 会重新走这个拦截器）。
  if (authState.token) {
    config.headers.Authorization = `Bearer ${authState.token}`
  }
  return config
})

/**
 * 响应拦截器（成功分支）：统一剥壳。
 * 统一剥壳：后端 Result{code,message,data} → 直接返回 data；非 0 或 HTTP 错误统一抛 Error
 *
 * 后端返回体统一是 Result{code,message,data}，HTTP 状态码可能仍是 200（部分业务校验走 code）。
 * 在这里一次性剥成 data，页面里就只写 const rows = await api.todayReviews()，
 * 不用每个调用点重复判 code —— 一处遗漏就会出现"接口失败但页面当成空数组渲染"。
 *
 * 注意成功分支只处理 code !== 0，真正的 HTTP 4xx/5xx 会走下面的错误分支，
 * 两条路径最终都 reject 一个 Error，页面的 try/catch 只需要一种处理方式。
 */
http.interceptors.response.use(
  (resp) => {
    const body = resp.data
    if (body.code !== 0) {
      // 把业务码挂在 Error 上：页面需要按码分支（例如 4291 额度用完 → 弹兑换）
      // 而不是去 match 中文 message —— 文案一改页面就失效。
      const err = new Error(body.message || `错误码 ${body.code}`)
      err.code = body.code
      return Promise.reject(err)
    }
    return body.data
  },
  async (error) => {
    const body = error.response?.data
    // config 是 axios 挂在 error 上的原始请求配置，重放请求全靠它：
    // 里面有 url/method/params/data/headers，改完 Authorization 就能原样再发一次。
    const original = error.config
    const url = original?.url || ''
    // 哪些 401 值得"刷新后重试"，逐条都有原因：
    // - 有 refreshToken：没有就只能直接登出；
    // - !_retry：每个请求只允许重试一次，否则 token 永远刷不新时会无限循环打接口；
    // - 排除 login/register：这两个接口的 401 是"账号或密码错"，刷新 token 无意义，
    //   若也去刷新，用户输错密码时会先触发一次无谓的 token 轮换；
    // - 排除 refresh 本身：刷新接口自己 401 说明 refresh 也废了，再递归刷新就是死循环。
    // 业务类 401（非登录态过期）：输错原密码、邮件一次性链接失效、登录/注册失败，
    // 这些响应绝不能触发 refresh 轮换，也不能清空当前用户的登录态并踢回登录页。
    const isUnauthEndpoint = url.includes('/auth/login')
      || url.includes('/auth/register')
      || url.includes('/auth/reset-password')
      || url.includes('/auth/verify-email')
    const isWrongOldPassword = url.includes('/auth/password') && body?.message === '原密码错误'
    const isBusiness401 = isUnauthEndpoint || isWrongOldPassword

    const shouldRefresh = error.response?.status === 401
      && authState.refreshToken
      && !original?._retry
      && !isBusiness401
      && !url.includes('/auth/refresh')

    if (shouldRefresh) {
      // previousToken 是"现在"内存里的 token；sentAuth 是"当初发这个请求时"带的 token。
      // 两者不同，说明这个请求在飞行途中 token 已经被别的请求刷新过了，
      // 它是拿着一枚旧 token 才 401 的 —— 直接用当前新 token 重放即可。
      const previousToken = authState.token
      const sentAuth = original?.headers?.Authorization
      // 请求发出之后 token 已经被别的请求刷新过了：直接换新 token 重试。
      // 若这里仍去 refresh，会把刚发出去的新 token 再次挤掉，形成"刷新->失效->再刷新"的死循环。
      // 根因还是后端 refresh 会递增 tokenVersion：每多刷一次，就把上一枚刚签发的 token 作废一次。
      if (sentAuth && previousToken && sentAuth !== `Bearer ${previousToken}`) {
        original._retry = true
        // 显式改写 Authorization 只是让 config 自洽；真正的值会在 request 拦截器里
        // 用 authState.token 再覆盖一次（所以哪怕这里写的是旧值也不会错）。
        original.headers = { ...original.headers, Authorization: `Bearer ${previousToken}` }
        return http(original)
      }
      // 打标记要在发请求之前：万一重放又 401，shouldRefresh 里的 !_retry 会拦住它，
      // 避免"重试失败 → 再刷新 → 再重试"的雪崩。
      original._retry = true
      try {
        // 并发场景下多个请求会同时走到这里，但 refreshAccessToken 内部单飞，
        // 实际只发一次 HTTP，其余都 await 同一个 Promise，拿到同一个新 token。
        const token = await refreshAccessToken()
        original.headers = original.headers || {}
        original.headers.Authorization = `Bearer ${token}`
        // 重放原请求（而不是让页面自己再调一次）：调用方完全无感，
        // 依然是"一次 await 拿到数据"，业务代码里不需要写任何 401 处理逻辑。
        return http(original)
      } catch {
        // 当前标签页刷新失败，但另一个标签页可能刚刷新成功并把新 token 写进了 localStorage。
        // storage 事件有延迟，这里主动读一次，能救回"多标签页同时操作"的常见场景。
        // 另一个标签页可能已经刷新成功；同步它的新 token 后重试一次
        syncFromStorage()
        if (authState.token && authState.token !== previousToken) {
          original.headers = original.headers || {}
          original.headers.Authorization = `Bearer ${authState.token}`
          try {
            return await http(original)
          } catch {
            // fall through to clear + login
          }
        }
      }
    }

    // 走到这里说明：要么没有 refreshToken，要么刷新也失败了 —— 登录态确实过期。
    // 先清本地（token/user/localStorage 一起清，避免残留半套状态），再整页跳登录。
    // 用 location.assign 而不是 router.push：需要丢掉内存里的旧 store/旧组件状态，
    // 否则残留的页面数据可能带着过期身份继续渲染。
    // 判断 pathname 是为了防止在登录页反复 assign 造成刷新循环。
    if (error.response?.status === 401 && !isBusiness401) {
      clearAuth()
      const { pathname, search } = window.location
      // 带上当前路由，登录成功后由登录页按 ?redirect= 回跳（router 守卫本来就写的是这个参数名）。
      // redirectingToLogin 保证并发 401 只跳一次，避免后到的响应把用户刚打开的登录页再刷一遍。
      if (pathname !== '/login' && !redirectingToLogin) {
        redirectingToLogin = true
        window.location.assign(`/login?redirect=${encodeURIComponent(pathname + search)}`)
      }
    }
    const message = body?.message
      || (error.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '网络异常，请稍后重试')
    // HTTP 4xx/5xx 也会带 Result 体：业务码同样要挂在 Error 上，
    // 否则 429（额度用完 4291）这类走 HTTP 错误分支的响应，页面拿不到 code。
    const err = new Error(message)
    err.code = body?.code
    return Promise.reject(err)
  },
)

/**
 * 页面直接调用的接口清单，按后端模块分组。
 * 这里只做"URL + 方法"的映射，不写业务判断：字段归一化统一交给 ./normalize，
 * 这样 mock 与真实后端的字段差异只在一处适配，页面永远不用猜字段名。
 */
export default {  // v3 认证
  login: (payload) => http.post('/auth/login', payload),
  register: (payload) => http.post('/auth/register', payload),
  me: () => http.get('/auth/me'),
  logout: () => http.post('/auth/logout'),
  changePassword: (payload) => http.post('/auth/password', payload),
  forgotPassword: (payload) => http.post('/auth/forgot-password', payload),
  resetPassword: (payload) => http.post('/auth/reset-password', payload),
  verifyEmail: (payload) => http.post('/auth/verify-email', payload),
  updateEmail: (payload) => http.post('/auth/email', payload),
  resendVerification: () => http.post('/auth/email/resend'),
  aiQuota: () => http.get('/ai/quota'),
  aiRedeem: (code) => http.post('/ai/redeem', { code }),
  photoSearch: (file) => {
    // 用 FormData 而不是 base64 JSON：图片体积大，base64 会膨胀约 1/3 且占内存，
    // 同时让后端可以直接按 multipart 流式落盘。
    const form = new FormData()
    form.append('file', file)
    // 单独放大超时：大模型识图通常 10s 以上，用全局 15s 会稳定超时失败。
    return http.post('/ai/photo-search', form, { timeout: 120000 })
  },
  photoHistory: (params) => http.get('/ai/photo-history', { params }),
  savePhotoHistory: (payload) => http.post('/ai/photo-history', payload),
  photoHistoryDetail: (id) => http.get(`/ai/photo-history/${id}`),
  photoFavorite: (id, favorite) => http.patch(`/ai/photo-history/${id}/favorite`, { favorite }),
  photoHistoryDelete: (id) => http.delete(`/ai/photo-history/${id}`),
  photoSimilar: (id, limit = 4) => http.get(`/ai/photo-history/${id}/similar`, { params: { limit } }),
  adminUsers: (params) => http.get('/admin/users', { params }),
  updateUserRole: (id, role) => http.patch(`/admin/users/${id}/role`, { role }),
  adminGenerateCodes: (payload) => http.post('/admin/redemption-codes', payload),
  adminListCodes: (params) => http.get('/admin/redemption-codes', { params }),
  questionDetail: (id) => http.get(`/questions/${id}`),
  createQuestion: (payload) => http.post('/questions', payload),
  updateQuestion: (id, payload) => http.put(`/questions/${id}`, payload),

  // 我的题库（私有，只返回当前用户自己的题）
  extractQuestionDraft: (file) => {
    // 与拍照搜题同一条链路：multipart 字段名固定 file，长任务单独放大超时
    const form = new FormData()
    form.append('file', file)
    return http.post('/question-bank/extract', form, { timeout: 120000 })
  },
  createOwnQuestion: (payload) => http.post('/question-bank', payload),
  myQuestions: (params) => http.get('/question-bank/mine', { params }),
  updateOwnQuestion: (id, payload) => http.put(`/question-bank/${id}`, payload),
  deleteOwnQuestion: (id) => http.delete(`/question-bank/${id}`),
  importMyQuestions: (formData) =>
    http.post('/question-bank/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    }).then(normalizeImportResult),

  // L2 题库
  listQuestions: (params) => http.get('/questions', { params }).then(normalizeQuestionPage),
  importExcel: (formData) =>
    http.post('/questions/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    }).then(normalizeImportResult),
  listKnowledgePoints: () => http.get('/knowledge-points').then(flattenKnowledgePoints),

  // L3 练习
  startSession: (payload) =>
    http.post('/practice/sessions', payload).then((rows) => rows.map(normalizePracticeRecord)),
  submitAnswer: (recordId, payload) =>
    http.post(`/practice/records/${recordId}/submit`, payload).then(normalizePracticeRecord),
  selfEvaluate: (recordId, correct) =>
    http.post(`/practice/records/${recordId}/self-eval`, { correct }).then(normalizePracticeRecord),
  listByDate: (date) =>
    http.get('/practice/records', { params: { date } }).then((rows) => rows.map(normalizePracticeRecord)),

  // L4 报告
  dailyReport: (date) =>
    http.get('/reports/daily', { params: { date } }).then(normalizeReport),
  reportRange: (from, to) =>
    http.get('/reports/daily/range', { params: { from, to } }).then(normalizeReportRange),
  learningOverview: (days = 30) =>
    http.get('/reports/overview', { params: { days } }),

  // L5 复习
  todayReviews: () =>
    http.get('/reviews/today').then((rows) => rows.map(normalizeReviewTask)),
  submitReview: (reviewId, remembered) =>
    // 第二参数必须是 null：axios 的签名是 post(url, data, config)，
    // 这里没有请求体（remembered 走后端 @RequestParam 的 query），
    // 不占位的话配置对象会被当成 data 塞进请求体，参数就到不了后端。
    http.post(`/reviews/${reviewId}/result`, null, { params: { remembered } })
      .then(normalizeReviewTask),
  reviewStats: () => http.get('/reviews/stats').then(normalizeReviewStats),
}
