import http from './http'

// ---- 对话模型配置（系统管理 → 模型配置） ----
export const getAiModels = () => http.get('/ai/models')
export const createAiModel = (data) => http.post('/ai/models', data)
export const updateAiModel = (id, data) => http.put(`/ai/models/${id}`, data)
export const deleteAiModel = (id) => http.delete(`/ai/models/${id}`)
export const setDefaultAiModel = (id) => http.post(`/ai/models/${id}/default`)
// 测试连接：可传未保存的表单；编辑已有配置时 apiKey 留空沿用库里的 key
export const testAiModel = (data) => http.post('/ai/models/test', data, { timeout: 60000 })
