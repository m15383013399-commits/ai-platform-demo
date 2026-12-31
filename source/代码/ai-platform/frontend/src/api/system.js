import http from './http'

// ---- 组织 ----
export const getOrgTree = () => http.get('/system/org-tree')
export const createOrg = (data) => http.post('/system/orgs', data)
export const updateOrg = (id, data) => http.put(`/system/orgs/${id}`, data)
export const deleteOrg = (id) => http.delete(`/system/orgs/${id}`)

// ---- 用户 ----
export const getUsers = (params) => http.get('/system/users', { params })
// 用户表单的角色下拉（需 system:user，不要求 system:role）
export const getUserRoleOptions = () => http.get('/system/users/role-options')
export const createUser = (data) => http.post('/system/users', data)
export const updateUser = (id, data) => http.put(`/system/users/${id}`, data)
export const deleteUser = (id) => http.delete(`/system/users/${id}`)
export const resetUserPassword = (id, password) => http.put(`/system/users/${id}/password`, { password })

// ---- 角色 / 权限 ----
export const getRoles = () => http.get('/system/roles')
export const createRole = (data) => http.post('/system/roles', data)
export const updateRole = (id, data) => http.put(`/system/roles/${id}`, data)
export const deleteRole = (id) => http.delete(`/system/roles/${id}`)
export const getPermissions = () => http.get('/system/permissions')
