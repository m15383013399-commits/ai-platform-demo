import axios from 'axios'
import { ElMessage } from 'element-plus'

const TOKEN_KEY = 'ap_token'
const REFRESH_KEY = 'ap_refresh'
// 子路径部署前缀（vite base，始终以 / 结尾），如 /ai-platform/
const BASE = import.meta.env.BASE_URL || '/'

const http = axios.create({
  baseURL: `${BASE}api`,
  timeout: 15000,
})

// 单飞刷新：多个请求同时 401 时只调用一次 /auth/refresh，其余等待同一个 Promise
let refreshPromise = null
let redirecting = false

function clearTokens() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(REFRESH_KEY)
}

async function refreshAccessToken() {
  if (!refreshPromise) {
    const refreshToken = localStorage.getItem(REFRESH_KEY)
    if (!refreshToken) {
      return Promise.reject(new Error('no refresh token'))
    }
    refreshPromise = axios
      .post(`${BASE}api/auth/refresh`, { refreshToken }, { timeout: 15000 })
      .then((res) => {
        const body = res.data
        if (!body || body.code !== 0 || !body.data || !body.data.token) {
          throw new Error((body && body.msg) || '刷新登录态失败')
        }
        localStorage.setItem(TOKEN_KEY, body.data.token)
        if (body.data.refreshToken) {
          localStorage.setItem(REFRESH_KEY, body.data.refreshToken)
        }
        return body.data.token
      })
      .finally(() => {
        refreshPromise = null
      })
  }
  return refreshPromise
}

function redirectToLogin(msg) {
  if (redirecting) return
  redirecting = true
  clearTokens()
  if (!window.location.pathname.startsWith(`${BASE}login`)) {
    if (msg) ElMessage.warning(msg)
    window.location.href = `${BASE}login`
  }
}

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (res) => {
    const body = res.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code !== 0) {
        ElMessage.error(body.msg || '请求失败')
        return Promise.reject(new Error(body.msg || '请求失败'))
      }
      return body.data
    }
    return body
  },
  async (err) => {
    const status = err?.response?.status
    const original = err?.config
    const url = original?.url || ''
    const isAuthEndpoint = url.includes('/auth/login') || url.includes('/auth/refresh')

    // 访问令牌过期：用 refresh token 静默换新并重放原请求（只重试一次）
    if (status === 401 && original && !original._retry && !isAuthEndpoint) {
      if (localStorage.getItem(REFRESH_KEY)) {
        original._retry = true
        try {
          await refreshAccessToken()
          const token = localStorage.getItem(TOKEN_KEY)
          original.headers = original.headers || {}
          if (token) original.headers.Authorization = `Bearer ${token}`
          return http(original)
        } catch (e) {
          // 刷新失败，走下面的清理与跳转
        }
      }
      redirectToLogin(err?.response?.data?.msg || '登录已过期，请重新登录')
      return Promise.reject(err)
    }

    const msg = err?.response?.data?.msg || err?.message || '网络错误'
    if (!original?._silent && !(isAuthEndpoint && status === 401)) {
      ElMessage.error(msg)
    }
    return Promise.reject(err)
  },
)

export default http
