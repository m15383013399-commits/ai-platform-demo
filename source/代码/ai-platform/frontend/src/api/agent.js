import http from './http'
import { postSse } from './stream'

// ---- 智能体配置 ----
export const listAgents = () => http.get('/agents')
export const getAgentOptions = () => http.get('/agents/options')
export const createAgent = (data) => http.post('/agents', data)
export const updateAgent = (id, data) => http.put(`/agents/${id}`, data)
export const deleteAgent = (id) => http.delete(`/agents/${id}`)

// ---- 对话与历史会话 ----
export const agentChat = (data) => http.post('/agents/chat', data, { timeout: 120000 })
/** 流式对话（SSE）：handlers 支持 meta / status / delta / done，失败抛 Error */
export const agentChatStream = (data, handlers, opts) =>
  postSse('/api/agents/chat/stream', data, handlers, { timeoutMs: 180000, ...(opts || {}) })
export const listConversations = (agentId) => http.get(`/agents/${agentId}/conversations`)
export const listConversationMessages = (conversationId) => http.get(`/agents/conversations/${conversationId}/messages`)
export const deleteConversation = (conversationId) => http.delete(`/agents/conversations/${conversationId}`)
