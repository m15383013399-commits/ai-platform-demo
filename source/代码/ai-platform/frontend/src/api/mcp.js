import http from './http'

// ---- MCP 服务（P0 MCP 客户端） ----
export const listMcpServers = () => http.get('/mcp/servers')
export const createMcpServer = (data) => http.post('/mcp/servers', data)
export const updateMcpServer = (id, data) => http.put(`/mcp/servers/${id}`, data)
export const deleteMcpServer = (id) => http.delete(`/mcp/servers/${id}`)
// 测试草稿配置（不落库）；带 id 时复用已保存的认证信息
export const testMcpServerDraft = (data) => http.post('/mcp/servers/test', data, { timeout: 45000 })
// 测试已保存的服务
export const testMcpServer = (id) => http.post(`/mcp/servers/${id}/test`, null, { timeout: 45000 })
// 同步工具：tools/list → tool_def（type=MCP）
export const syncMcpServer = (id) => http.post(`/mcp/servers/${id}/sync`, null, { timeout: 60000 })
