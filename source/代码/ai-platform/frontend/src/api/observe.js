import http from './http'

export const listTraces = (params) => http.get('/observe/traces', { params })
export const getTraceDetail = (traceId) => http.get(`/observe/traces/${traceId}`)
export const getObserveStats = () => http.get('/observe/stats')
export const cleanupTraces = (days = 30) => http.delete('/observe/traces', { params: { days } })
