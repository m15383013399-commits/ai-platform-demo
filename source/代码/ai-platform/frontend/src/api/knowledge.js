import http from './http'
import { postSse } from './stream'

// ---- 知识库 ----
export const getBases = () => http.get('/knowledge/bases')
export const createBase = (data) => http.post('/knowledge/bases', data)
export const updateBase = (id, data) => http.put(`/knowledge/bases/${id}`, data)
export const deleteBase = (id) => http.delete(`/knowledge/bases/${id}`)

// ---- 文档 ----
export const getDocuments = (kbId) => http.get(`/knowledge/bases/${kbId}/documents`)
export const uploadDocument = (kbId, file) => {
  const fd = new FormData()
  fd.append('file', file)
  return http.post(`/knowledge/bases/${kbId}/documents`, fd, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 60000,
  })
}
export const deleteDocument = (docId) => http.delete(`/knowledge/documents/${docId}`)
export const getChunks = (docId) => http.get(`/knowledge/documents/${docId}/chunks`)
/** 下载源文件（MinIO 原始字节，blob）；错误由调用方解析后端 JSON 提示 */
export const downloadDocument = (docId) =>
  http.get(`/knowledge/documents/${docId}/download`, {
    responseType: 'blob',
    timeout: 60000,
    _silent: true,
  })

// ---- 检索（BM25 + 向量混合检索，向量不可用时服务端自动回退 BM25） ----
export const searchKnowledge = (data) => http.post('/knowledge/search', data)
/** 检索调试面板默认值（全局权重 / 候选上限 / 各开关状态） */
export const getSearchConfig = () => http.get('/knowledge/search/config')
/** 为知识库全部切片重建向量 */
export const rebuildVectors = (kbId) => http.post(`/knowledge/bases/${kbId}/vectors/rebuild`, {}, { timeout: 120000 })
/** 向量索引状态（启用/模型/待补齐切片数） */
export const getVectorStatus = () => http.get('/knowledge/vectors/status')

// ---- RAG 问答（混合召回 + 对话模型，模型可在 系统管理 → 模型配置 里配，问答时可选） ----
export const getQaModels = () => http.get('/knowledge/qa-models')
export const qaKnowledge = (data) => http.post('/knowledge/qa', data, { timeout: 120000 })
/** 流式 RAG 问答（SSE）：handlers 支持 refs / delta / done */
export const qaKnowledgeStream = (data, handlers, opts) =>
  postSse('/api/knowledge/qa/stream', data, handlers, { timeoutMs: 180000, ...(opts || {}) })
