import { ElMessage } from 'element-plus'

const TOKEN_KEY = 'ap_token'
const REFRESH_KEY = 'ap_refresh'
// 子路径部署前缀（vite base，始终以 / 结尾），如 /ai-platform/
const BASE = import.meta.env.BASE_URL || '/'

/** 接口地址补前缀：调用方传 /api/...，自动拼成 ${BASE}api/... */
export function withBase(url) {
  if (/^https?:\/\//i.test(url)) return url
  return BASE + String(url || '').replace(/^\//, '')
}

async function tryRefreshToken() {
  const refreshToken = localStorage.getItem(REFRESH_KEY)
  if (!refreshToken) return null
  try {
    const res = await fetch(`${BASE}api/auth/refresh`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
    })
    const body = await res.json().catch(() => null)
    if (body && body.code === 0 && body.data && body.data.token) {
      localStorage.setItem(TOKEN_KEY, body.data.token)
      if (body.data.refreshToken) localStorage.setItem(REFRESH_KEY, body.data.refreshToken)
      return body.data.token
    }
  } catch (e) {
    // ignore
  }
  return null
}

function toLogin(msg) {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(REFRESH_KEY)
  if (msg) ElMessage.warning(msg)
  if (!window.location.pathname.startsWith(`${BASE}login`)) window.location.href = `${BASE}login`
}

/**
 * POST + SSE 流式读取（fetch + ReadableStream，支持 Authorization 头）。
 * 服务端事件格式：event: <name>\ndata: <json>\n\n
 * @param {string} url 接口地址（/api/...）
 * @param {object} body 请求体
 * @param {object} handlers 事件处理：meta/status/delta/refs/done 对应同名函数，参数为解析后的 JSON
 * @param {object} opts { timeoutMs, signal }
 * @returns {Promise<void>} 正常收到 done 事件后 resolve；error 事件、HTTP 错误或连接中断 reject(Error)
 */
export async function postSse(url, body, handlers = {}, opts = {}) {
  const controller = new AbortController()
  const timeoutMs = opts.timeoutMs || 180000
  let timer = null
  const resetTimer = () => {
    if (timer) clearTimeout(timer)
    timer = setTimeout(() => controller.abort(), timeoutMs)
  }
  if (opts.signal) {
    if (opts.signal.aborted) controller.abort()
    else opts.signal.addEventListener('abort', () => controller.abort(), { once: true })
  }

  const doFetch = async (token) => {
    resetTimer()
    return fetch(withBase(url), {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(body || {}),
      signal: controller.signal,
    })
  }

  let res
  try {
    res = await doFetch(localStorage.getItem(TOKEN_KEY))
    if (res.status === 401) {
      const fresh = await tryRefreshToken()
      if (!fresh) {
        toLogin('登录已过期，请重新登录')
        throw new Error('登录已过期，请重新登录')
      }
      res = await doFetch(fresh)
    }
  } catch (e) {
    if (timer) clearTimeout(timer)
    if (e?.name === 'AbortError') {
      throw new Error('生成超时，请稍后重试')
    }
    throw e instanceof Error ? e : new Error('网络错误，请稍后重试')
  }

  if (!res.ok) {
    if (timer) clearTimeout(timer)
    let msg = `请求失败（HTTP ${res.status}）`
    try {
      const j = await res.json()
      msg = j?.msg || msg
    } catch (e) {
      // ignore
    }
    if (res.status === 403) msg = msg || '无权限访问'
    throw new Error(msg)
  }
  const ct = res.headers.get('content-type') || ''
  if (!ct.includes('text/event-stream')) {
    if (timer) clearTimeout(timer)
    let msg = '服务端未返回流式响应'
    try {
      const j = await res.json()
      msg = j?.msg || msg
    } catch (e) {
      // ignore
    }
    throw new Error(msg)
  }

  const reader = res.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let finished = false

  const dispatch = (rawEvent) => {
    const lines = rawEvent.split(/\r?\n/)
    let event = 'message'
    const dataLines = []
    for (const line of lines) {
      if (line.startsWith('event:')) event = line.slice(6).trim()
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).trimStart())
    }
    if (!dataLines.length) return
    const raw = dataLines.join('\n')
    let data = raw
    try {
      data = raw ? JSON.parse(raw) : null
    } catch (e) {
      // 保留原始字符串
    }
    if (event === 'error') {
      throw new Error(data?.msg || '生成失败，请稍后重试')
    }
    const fn = handlers[event]
    if (typeof fn === 'function') fn(data)
    if (event === 'done') finished = true
  }

  try {
    for (;;) {
      const { value, done } = await reader.read()
      if (done) break
      resetTimer()
      buffer += decoder.decode(value, { stream: true })
      let sep = buffer.search(/\r?\n\r?\n/)
      while (sep >= 0) {
        const rawEvent = buffer.slice(0, sep)
        buffer = buffer.slice(sep).replace(/^\r?\n\r?\n/, '')
        if (rawEvent.trim()) dispatch(rawEvent)
        if (finished) break
        sep = buffer.search(/\r?\n\r?\n/)
      }
      if (finished) break
    }
  } catch (e) {
    if (timer) clearTimeout(timer)
    try {
      await reader.cancel()
    } catch (err) {
      // ignore
    }
    if (e?.name === 'AbortError') throw new Error('生成超时或已取消')
    throw e instanceof Error ? e : new Error('连接中断')
  }
  if (timer) clearTimeout(timer)
  if (!finished) {
    try {
      await reader.cancel()
    } catch (e) {
      // ignore
    }
    throw new Error('连接中断，未收到完整回答，请重试')
  }
}
