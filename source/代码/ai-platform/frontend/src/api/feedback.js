import http from './http'

/** 提交/修改反馈（按 bizType+refId+用户 唯一，可改） */
export const submitFeedback = (data) => http.post('/feedback', data)

/** 某条回答的反馈详情：我的选择 + 赞踩数 + 好评率 */
export const getFeedbackDetail = (bizType, refId) =>
  http.get('/feedback/detail', { params: { bizType, refId }, _silent: true })

/** 全局好评率统计；bizType 可选 */
export const getFeedbackStats = (bizType) =>
  http.get('/feedback/stats', { params: bizType ? { bizType } : {}, _silent: true })

/** 反馈明细列表：bizType / score（1 赞 / -1 踩）/ limit 可选 */
export const listFeedback = (params) => http.get('/feedback/list', { params: params || {}, _silent: true })
