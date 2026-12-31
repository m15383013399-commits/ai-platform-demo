import http from './http'

// ---- 工作流编排 ----
export const listWorkflows = () => http.get('/workflows')
export const getWorkflowOptions = () => http.get('/workflows/options')
export const getWorkflow = (id) => http.get(`/workflows/${id}`)
export const createWorkflow = (data) => http.post('/workflows', data)
export const updateWorkflow = (id, data) => http.put(`/workflows/${id}`, data)
export const deleteWorkflow = (id) => http.delete(`/workflows/${id}`)

// 试运行 / 运行记录（模型调用可能较慢，超时放宽到 180s）
export const runWorkflow = (id, data) => http.post(`/workflows/${id}/run`, data, { timeout: 180000 })
export const listWorkflowRuns = (id, limit = 30) => http.get(`/workflows/${id}/runs`, { params: { limit } })
export const getWorkflowRun = (runId) => http.get(`/workflows/runs/${runId}`)

// 发布 / 取消发布 / 重置 API Key
export const publishWorkflow = (id) => http.post(`/workflows/${id}/publish`)
export const unpublishWorkflow = (id) => http.post(`/workflows/${id}/unpublish`)
export const resetWorkflowKey = (id) => http.post(`/workflows/${id}/reset-key`)

// 人工审批（HITL）
export const listApprovalTodo = (status) => http.get('/workflows/approvals/todo', { params: status ? { status } : {} })
export const listApprovals = (status) => http.get('/workflows/approvals', { params: status ? { status } : {} })
export const decideApproval = (id, data) => http.post(`/workflows/approvals/${id}/decide`, data)
