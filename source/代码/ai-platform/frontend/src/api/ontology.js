import http from './http'

// ---- 系统 ----
export const getStats = () => http.get('/system/stats')
export const getHealth = () => http.get('/system/health')

// ---- 域 ----
export const getDomains = () => http.get('/ontology/domains')
export const createDomain = (data) => http.post('/ontology/domains', data)
export const updateDomain = (id, data) => http.put(`/ontology/domains/${id}`, data)
export const deleteDomain = (id) => http.delete(`/ontology/domains/${id}`)

// ---- 本体版本 ----
export const getVersions = (domainId) => http.get('/ontology/versions', { params: { domainId } })
export const getVersionDetail = (id) => http.get(`/ontology/versions/${id}`)
export const publishVersion = (data) => http.post('/ontology/versions/publish', data)
export const rollbackVersion = (id) => http.post(`/ontology/versions/${id}/rollback`)
export const archiveVersion = (id) => http.post(`/ontology/versions/${id}/archive`)

// ---- 变更与发布工作流 ----
export const getOntChangePreview = (domainId) => http.get('/ontology/changes/preview', { params: { domainId } })
export const getOntChanges = (domainId, status) =>
  http.get('/ontology/changes', { params: { domainId: domainId || undefined, status: status || undefined } })
export const getOntChangeRoles = () => http.get('/ontology/changes/roles')
export const submitOntChange = (data) => http.post('/ontology/changes', data)
export const decideOntChange = (id, data) => http.post(`/ontology/changes/${id}/decide`, data)
export const cancelOntChange = (id) => http.post(`/ontology/changes/${id}/cancel`)
// ---- 数据修复草稿（异常 → 采纳智能体建议） ----
export const adoptOntFixDraft = (data) => http.post('/ontology/changes/fix-draft', data)
export const updateOntFixDraft = (id, data) => http.put(`/ontology/changes/${id}/draft`, data)
export const submitOntFixDraft = (id, data) => http.post(`/ontology/changes/${id}/submit`, data)
export const discardOntFixDraft = (id) => http.delete(`/ontology/changes/${id}`)
export const resubmitOntFixDraft = (id) => http.post(`/ontology/changes/${id}/resubmit`)

// ---- 对象类型 ----
export const getObjectTypes = (domainId, versionId) =>
  http.get('/ontology/object-types', { params: { domainId, versionId: versionId || undefined } })
export const createObjectType = (data) => http.post('/ontology/object-types', data)
export const updateObjectType = (id, data) => http.put(`/ontology/object-types/${id}`, data)
export const deleteObjectType = (id, domainId) => http.delete(`/ontology/object-types/${id}`, { params: { domainId } })

const propertiesUrl = (id) => `/ontology/object-types/${id}/properties`
export const createProperty = (domainId, id, data) => http.post(propertiesUrl(id), data, { params: { domainId } })
export const updateProperty = (domainId, id, data) =>
  http.put(`${propertiesUrl(id)}/${encodeURIComponent(data.code)}`, data, { params: { domainId } })
export const deleteProperty = (domainId, id, code) =>
  http.delete(`${propertiesUrl(id)}/${encodeURIComponent(code)}`, { params: { domainId } })

// ---- 关系类型 ----
export const getRelationTypes = (domainId, versionId) =>
  http.get('/ontology/relation-types', { params: { domainId, versionId: versionId || undefined } })
export const createRelationType = (data) => http.post('/ontology/relation-types', data)
export const updateRelationType = (id, data) => http.put(`/ontology/relation-types/${id}`, data)
export const deleteRelationType = (id, domainId, confirmedEdges = 0) =>
  http.delete(`/ontology/relation-types/${id}`, { params: { domainId, confirmedEdges } })

// ---- 实例 ----
export const getInstances = (domainId, typeId) =>
  http.get('/ontology/instances', { params: { domainId, typeId: typeId || undefined } })
export const createInstance = (data) => http.post('/ontology/instances', data)
export const updateInstance = (id, data) => http.put(`/ontology/instances/${id}`, data)
export const deleteInstance = (id) => http.delete(`/ontology/instances/${id}`)

// ---- 边 ----
export const getEdges = (domainId) => http.get('/ontology/edges', { params: { domainId } })
export const createEdge = (data) => http.post('/ontology/edges', data)
export const deleteEdge = (id) => http.delete(`/ontology/edges/${id}`)

// ---- 图 ----
export const getGraph = (domainId) => http.get('/ontology/graph', { params: { domainId } })
export const reindexGraph = (domainId) => http.post('/ontology/graph/reindex', null, { params: { domainId } })

// ---- 数据源 ----
export const getDatasources = () => http.get('/ontology/datasources')
export const createDatasource = (data) => http.post('/ontology/datasources', data)
export const updateDatasource = (id, data) => http.put(`/ontology/datasources/${id}`, data)
export const deleteDatasource = (id) => http.delete(`/ontology/datasources/${id}`)
export const testDatasource = (data) => http.post('/ontology/datasources/test', data)

// ---- 映射 ----
export const getMappings = (domainId) => http.get('/ontology/mappings', { params: { domainId } })
export const createMapping = (data) => http.post('/ontology/mappings', data)
export const updateMapping = (id, data) => http.put(`/ontology/mappings/${id}`, data)
export const deleteMapping = (id) => http.delete(`/ontology/mappings/${id}`)
export const syncMapping = (id) => http.post(`/ontology/mappings/${id}/sync`)
export const getMappingLogs = (id, limit = 20) => http.get(`/ontology/mappings/${id}/logs`, { params: { limit } })

// ---- 指标规则 ----
export const getReviewRules = (domainId) => http.get('/ontology/review-rules', { params: { domainId } })
export const createReviewRule = (data) => http.post('/ontology/review-rules', data)
export const updateReviewRule = (id, data) => http.put(`/ontology/review-rules/${id}`, data)
export const deleteReviewRule = (id) => http.delete(`/ontology/review-rules/${id}`)
export const runReviewRule = (id) => http.post(`/ontology/review-rules/${id}/run`)
export const runReviewRules = (domainId) => http.post('/ontology/review-rules/run', null, { params: { domainId } })
export const getReviewRuleFields = (domainId, objectTypeId) =>
  http.get('/ontology/review-rules/fields', { params: { domainId, objectTypeId } })
