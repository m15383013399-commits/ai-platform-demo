import { reactive } from 'vue'
import * as authApi from '../api/auth'

const TOKEN_KEY = 'ap_token'
const REFRESH_KEY = 'ap_refresh'

export const authState = reactive({
  token: localStorage.getItem(TOKEN_KEY) || '',
  user: null,
})

export function setToken(token) {
  authState.token = token || ''
  if (token) {
    localStorage.setItem(TOKEN_KEY, token)
  } else {
    localStorage.removeItem(TOKEN_KEY)
  }
}

export function setRefreshToken(token) {
  if (token) {
    localStorage.setItem(REFRESH_KEY, token)
  } else {
    localStorage.removeItem(REFRESH_KEY)
  }
}

export function clearAuth() {
  setToken('')
  setRefreshToken('')
  authState.user = null
}

export async function fetchMe() {
  authState.user = await authApi.getMe()
  return authState.user
}

export async function doLogin(form) {
  const res = await authApi.login(form)
  setToken(res.token)
  setRefreshToken(res.refreshToken)
  authState.user = res.user
  return res.user
}

export async function doLogout() {
  try {
    const refreshToken = localStorage.getItem(REFRESH_KEY)
    await authApi.logout({ refreshToken })
  } catch (e) {
    // token 已失效也允许退出
  }
  clearAuth()
}

export function hasPerm(code) {
  if (!code) return true
  const u = authState.user
  if (!u) return false
  return !!u.admin || (u.permissions || []).includes(code)
}
