import http from './http'

export const listDatasets = () => http.get('/eval/datasets')
export const getEvalOptions = () => http.get('/eval/options')
export const createDataset = (data) => http.post('/eval/datasets', data)
export const updateDataset = (id, data) => http.put(`/eval/datasets/${id}`, data)
export const deleteDataset = (id) => http.delete(`/eval/datasets/${id}`)
export const listCases = (datasetId) => http.get(`/eval/datasets/${datasetId}/cases`)
/** 期望切片解析：ids 逗号分隔 → 文档名 / 序号 / 内容（不存在的 ID 不返回） */
export const resolveChunks = (ids) => http.get('/eval/chunks/resolve', { params: { ids } })
/** 知识库切片候选（选择期望切片用，keyword 可按文档名 / 章节 / 内容搜索） */
export const getChunks = (params) => http.get('/eval/chunks', { params })

/** 启动评测（异步）：返回 RUNNING 记录，轮询 getRunDetail(id) */
export const startEvalRun = (datasetId) => http.post(`/eval/datasets/${datasetId}/run`, {})
export const listRuns = () => http.get('/eval/runs')
export const getRunDetail = (id) => http.get(`/eval/runs/${id}`)
export const deleteRun = (id) => http.delete(`/eval/runs/${id}`)
/** 人工标注单条评测结果：humanScore 1 赞 / 0 中 / -1 踩，null 清除 */
export const annotateResult = (id, data) => http.put(`/eval/results/${id}/annotate`, data)
