import http from './http'

// ---- P4 提示词管理与 Skill 打包 ----
export const listPrompts = (params) => http.get('/prompts', { params })
export const getPrompt = (id) => http.get(`/prompts/${id}`)
export const createPrompt = (data) => http.post('/prompts', data)
export const updatePrompt = (id, data) => http.put(`/prompts/${id}`, data)
export const deletePrompt = (id) => http.delete(`/prompts/${id}`)
export const listPromptVersions = (id) => http.get(`/prompts/${id}/versions`)
export const rollbackPrompt = (id, version) => http.post(`/prompts/${id}/versions/${version}/rollback`)
export const renderPrompt = (data) => http.post('/prompts/render', data)
/** 导出 Skill 包（zip：skill.json + SKILL.md），blob 下载；错误由调用方解析 */
export const exportPromptSkill = (id) =>
  http.get(`/prompts/${id}/export`, { responseType: 'blob', timeout: 30000, _silent: true })
/** 导入 Skill 包：.skill.zip / skill.json / SKILL.md */
export const importPromptSkill = (file) => {
  const fd = new FormData()
  fd.append('file', file)
  return http.post('/prompts/import', fd, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000,
  })
}
