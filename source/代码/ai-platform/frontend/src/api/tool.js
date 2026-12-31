import http from './http'

// ---- 工具管理（M3） ----
export const listTools = () => http.get('/tools')
export const createTool = (data) => http.post('/tools', data)
export const updateTool = (id, data) => http.put(`/tools/${id}`, data)
export const deleteTool = (id) => http.delete(`/tools/${id}`)
// 测试调用：按参数定义传 args；结果同时写入调用日志
export const testTool = (id, args) => http.post(`/tools/${id}/test`, { args }, { timeout: 30000 })
export const listToolLogs = (params) => http.get('/tools/logs', { params })
