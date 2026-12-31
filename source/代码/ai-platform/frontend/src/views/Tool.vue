<script setup>
defineOptions({ name: 'Tool' })
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listTools, createTool, updateTool, deleteTool, testTool, listToolLogs,
} from '../api/tool'
import {
  listMcpServers, createMcpServer, updateMcpServer, deleteMcpServer,
  testMcpServer, testMcpServerDraft, syncMcpServer,
} from '../api/mcp'
import { Plus, Refresh, Tickets, Search } from '@element-plus/icons-vue'
import { getOrgTree } from '../api/system'
import { listAgents } from '../api/agent'
import { authState, hasPerm } from '../store/auth'

const canEdit = computed(() => hasPerm('tool:edit'))
const canMcp = computed(() => hasPerm('tool:mcp'))

const list = ref([])
const loading = ref(false)
const keyword = ref('')
const orgTree = ref([])
let orgLoaded = false
const agentOptions = ref([])

const filteredList = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return list.value
  return list.value.filter(
    (t) => (t.name || '').toLowerCase().includes(k) || (t.code || '').toLowerCase().includes(k),
  )
})

const builtinCount = computed(() => list.value.filter((t) => t.builtin).length)
const mcpTools = computed(() => list.value.filter((t) => t.type === 'MCP'))
const agentTools = computed(() => list.value.filter((t) => t.type === 'AGENT'))
const httpCount = computed(() => list.value.filter((t) => !t.builtin && t.type !== 'MCP' && t.type !== 'AGENT').length)
const enabledCount = computed(() => list.value.filter((t) => t.status === 1).length)

const activeTab = ref('tools')
const route = useRoute()
watch(
  () => [route.path, route.query.tab],
  ([path, tab]) => {
    if (path !== '/tool') return
    activeTab.value = tab === 'mcp' ? 'mcp' : 'tools'
  },
  { immediate: true },
)
const servers = ref([])
const serversLoading = ref(false)
const rowTesting = ref(null)
const rowSyncing = ref(null)

const methods = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE']
const paramTypes = [
  { value: 'string', label: '文本 string' },
  { value: 'integer', label: '整数 integer' },
  { value: 'number', label: '小数 number' },
  { value: 'boolean', label: '布尔 boolean' },
]

function emptyForm() {
  return {
    orgId: authState.user?.orgId || null,
    code: '',
    name: '',
    description: '',
    type: 'HTTP',
    agentId: null,
    url: '',
    method: 'GET',
    headers: [],
    params: [],
    status: 1,
  }
}

const dlg = reactive({
  visible: false,
  saving: false,
  editingId: null,
  editingBuiltin: false,
  editingMcp: false,
  form: emptyForm(),
})

function emptyServerForm() {
  return {
    orgId: authState.user?.orgId || null,
    name: '',
    endpoint: '',
    authType: 'NONE',
    token: '',
    headers: [],
    status: 1,
    hasToken: false,
  }
}

const svr = reactive({
  visible: false,
  saving: false,
  testing: false,
  editingId: null,
  form: emptyServerForm(),
  testResult: null,
})

const testDlg = reactive({
  visible: false,
  tool: null,
  args: {},
  running: false,
  result: null,
})

const logsDlg = reactive({
  visible: false,
  loading: false,
  rows: [],
  toolId: null,
})

const detailDlg = reactive({
  visible: false,
  row: null,
})

function formatTime(t) {
  if (!t) return '—'
  return String(t).replace('T', ' ').slice(0, 19)
}

function pretty(json) {
  if (json == null || json === '') return '（无）'
  try {
    return JSON.stringify(typeof json === 'string' ? JSON.parse(json) : json, null, 2)
  } catch (e) {
    return String(json)
  }
}

function typeLabel(type) {
  if (type === 'BUILTIN') return '内置'
  if (type === 'MCP') return 'MCP'
  if (type === 'AGENT') return '智能体'
  return 'HTTP'
}

function authLabel(row) {
  if (row.authType === 'BEARER') return 'Bearer'
  if (row.authType === 'HEADER') return '自定义请求头'
  return '无认证'
}

function sourceText(row) {
  if (row.triggerSource === 'WORKFLOW') return '工作流调用'
  const trig = row.triggerSource === 'MANUAL'
    ? '人工引用'
    : row.triggerSource === 'AUTO'
      ? '模型自动'
      : row.triggerSource === 'TEST'
        ? '页面测试'
        : ''
  if (row.agentId) {
    const base = row.agentName ? `智能体 · ${row.agentName}` : `智能体 #${row.agentId}`
    return trig ? `${base}（${trig}）` : base
  }
  return '接口测试'
}

async function ensureOrgs() {
  if (orgLoaded) return
  try {
    orgTree.value = (await getOrgTree()) || []
    orgLoaded = true
  } catch (e) {
    // 拦截器已提示
  }
}

async function load() {
  loading.value = true
  try {
    list.value = (await listTools()) || []
  } finally {
    loading.value = false
  }
}

let agentsLoaded = false
async function ensureAgents() {
  if (agentsLoaded) return
  try {
    const res = await listAgents()
    // http 拦截器已剥壳返回 body.data（数组），兼容完整响应 {code,msg,data}
    agentOptions.value = Array.isArray(res) ? res : ((res && res.data) || [])
    agentsLoaded = true
  } catch (e) { /* 拦截器已提示 */ }
}

function openCreate() {
  ensureOrgs()
  ensureAgents()
  dlg.editingId = null
  dlg.editingBuiltin = false
  dlg.editingMcp = false
  dlg.form = emptyForm()
  dlg.visible = true
}

function openEdit(row) {
  ensureOrgs()
  ensureAgents()
  dlg.editingId = row.id
  dlg.editingBuiltin = !!row.builtin
  dlg.editingMcp = row.type === 'MCP'
  dlg.form = {
    orgId: row.orgId || authState.user?.orgId || null,
    code: row.code || '',
    name: row.name || '',
    description: row.description || '',
    type: row.type || 'HTTP',
    agentId: row.agentId || null,
    url: row.url || '',
    method: row.method || 'GET',
    headers: (row.headers || []).map((h) => ({ ...h })),
    params: (row.params || []).map((p) => ({ ...p })),
    status: row.status ?? 1,
  }
  dlg.visible = true
}

function addHeader() {
  if (dlg.form.headers.length >= 20) {
    ElMessage.warning('请求头不能超过 20 个')
    return
  }
  dlg.form.headers.push({ name: '', value: '' })
}

function removeHeader(i) {
  dlg.form.headers.splice(i, 1)
}

function addParam() {
  if (dlg.form.params.length >= 20) {
    ElMessage.warning('参数不能超过 20 个')
    return
  }
  dlg.form.params.push({ name: '', type: 'string', description: '', required: false })
}

function removeParam(i) {
  dlg.form.params.splice(i, 1)
}

function validateForm() {
  const f = dlg.form
  if (!f.name || !f.name.trim()) {
    ElMessage.warning('请填写工具名称')
    return false
  }
  if (!f.description || !f.description.trim()) {
    ElMessage.warning('请填写工具说明（模型据此判断何时调用）')
    return false
  }
  if (dlg.editingBuiltin) return true
  if (dlg.editingMcp) return true
  if (!/^[a-zA-Z][a-zA-Z0-9_]{1,39}$/.test((f.code || '').trim())) {
    ElMessage.warning('工具编码需以字母开头，仅含字母、数字、下划线，长度 2~40')
    return false
  }
  if (!f.orgId) {
    ElMessage.warning('请选择所属组织')
    return false
  }
  if (f.type === 'AGENT') {
    if (!f.agentId) {
      ElMessage.warning('请选择要作为工具调用的智能体')
      return false
    }
  } else if (!/^https?:\/\//.test((f.url || '').trim())) {
    ElMessage.warning('请求地址需以 http:// 或 https:// 开头')
    return false
  }
  const names = new Set()
  for (const p of f.params) {
    const pn = (p.name || '').trim()
    if (!pn) continue
    if (!/^[a-zA-Z_][a-zA-Z0-9_]{0,39}$/.test(pn)) {
      ElMessage.warning(`参数名不合法：${pn}`)
      return false
    }
    if (names.has(pn)) {
      ElMessage.warning(`参数名重复：${pn}`)
      return false
    }
    names.add(pn)
  }
  return true
}

async function submit() {
  if (!validateForm()) return
  const f = dlg.form
  const payload = (dlg.editingBuiltin || dlg.editingMcp)
    ? {
        name: f.name.trim(),
        description: f.description.trim(),
        status: f.status,
      }
    : (f.type === 'AGENT'
        ? {
            orgId: f.orgId,
            code: f.code.trim(),
            name: f.name.trim(),
            description: f.description.trim(),
            type: 'AGENT',
            agentId: f.agentId,
            params: f.params
              .filter((p) => (p.name || '').trim())
              .map((p) => ({
                name: p.name.trim(),
                type: p.type || 'string',
                description: (p.description || '').trim(),
                required: !!p.required,
              })),
            status: f.status,
          }
        : {
            orgId: f.orgId,
            code: f.code.trim(),
            name: f.name.trim(),
            description: f.description.trim(),
            type: 'HTTP',
            url: f.url.trim(),
            method: f.method,
            headers: f.headers
              .filter((h) => (h.name || '').trim() || (h.value || '').trim())
              .map((h) => ({ name: (h.name || '').trim(), value: h.value || '' })),
            params: f.params
              .filter((p) => (p.name || '').trim())
              .map((p) => ({
                name: p.name.trim(),
                type: p.type || 'string',
                description: (p.description || '').trim(),
                required: !!p.required,
              })),
            status: f.status,
          })
  dlg.saving = true
  try {
    if (dlg.editingId) {
      await updateTool(dlg.editingId, payload)
      ElMessage.success('工具已更新')
    } else {
      await createTool(payload)
      ElMessage.success('工具已创建')
    }
    dlg.visible = false
    await load()
  } finally {
    dlg.saving = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除工具「${row.name}」？已绑定的智能体会自动解除该工具，历史调用日志保留。`,
      '删除确认',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  await deleteTool(row.id)
  ElMessage.success('已删除')
  await load()
}

// ---------- 测试调用 ----------
function openTest(row) {
  const args = {}
  for (const p of row.params || []) {
    if (p.type === 'boolean') args[p.name] = false
    else if (p.type === 'integer' || p.type === 'number') args[p.name] = null
    else args[p.name] = ''
  }
  testDlg.tool = row
  testDlg.args = args
  testDlg.result = null
  testDlg.running = false
  testDlg.visible = true
}

function buildTestArgs(tool) {
  const out = {}
  for (const p of tool.params || []) {
    const v = testDlg.args[p.name]
    if (v === null || v === undefined || v === '') continue
    out[p.name] = v
  }
  return out
}

async function runTest() {
  const tool = testDlg.tool
  if (!tool) return
  for (const p of tool.params || []) {
    const v = testDlg.args[p.name]
    const empty = v === null || v === undefined || (typeof v === 'string' && v.trim() === '')
    if (p.required && empty) {
      ElMessage.warning(`请填写必填参数「${p.name}」`)
      return
    }
  }
  testDlg.running = true
  testDlg.result = null
  try {
    testDlg.result = await testTool(tool.id, buildTestArgs(tool))
  } catch (e) {
    testDlg.result = { status: 'ERROR', errorMsg: e?.message || '测试请求失败' }
  } finally {
    testDlg.running = false
  }
}

// ---------- 调用日志 ----------
async function openLogs(toolId) {
  await ensureOrgs()
  logsDlg.toolId = toolId || null
  logsDlg.visible = true
  await loadLogs()
}

async function loadLogs() {
  logsDlg.loading = true
  try {
    const params = { limit: 100 }
    if (logsDlg.toolId) params.toolId = logsDlg.toolId
    logsDlg.rows = (await listToolLogs(params)) || []
  } catch (e) {
    logsDlg.rows = []
  } finally {
    logsDlg.loading = false
  }
}

function openLogDetail(row) {
  detailDlg.row = row
  detailDlg.visible = true
}

// ---------- MCP 服务 ----------
async function loadServers() {
  serversLoading.value = true
  try {
    servers.value = (await listMcpServers()) || []
  } catch (e) {
    servers.value = []
  } finally {
    serversLoading.value = false
  }
}

function openServerCreate() {
  ensureOrgs()
  svr.editingId = null
  svr.form = emptyServerForm()
  svr.testResult = null
  svr.visible = true
}

function openServerEdit(row) {
  ensureOrgs()
  svr.editingId = row.id
  svr.form = {
    orgId: row.orgId || authState.user?.orgId || null,
    name: row.name || '',
    endpoint: row.endpoint || '',
    authType: row.authType || 'NONE',
    token: '',
    headers: (row.headers || []).map((h) => ({ ...h, value: '' })),
    status: row.status ?? 1,
    hasToken: !!row.hasToken,
  }
  svr.testResult = null
  svr.visible = true
}

function addSvrHeader() {
  if (svr.form.headers.length >= 20) {
    ElMessage.warning('请求头不能超过 20 个')
    return
  }
  svr.form.headers.push({ name: '', value: '' })
}

function removeSvrHeader(i) {
  svr.form.headers.splice(i, 1)
}

function serverPayload() {
  const f = svr.form
  const payload = {
    name: (f.name || '').trim(),
    orgId: f.orgId,
    endpoint: (f.endpoint || '').trim(),
    authType: f.authType,
    status: f.status,
  }
  if (f.authType === 'BEARER') payload.token = f.token || ''
  if (f.authType === 'HEADER') {
    payload.headers = f.headers
      .filter((h) => (h.name || '').trim() || (h.value || '').trim())
      .map((h) => ({ name: (h.name || '').trim(), value: h.value || '' }))
  }
  return payload
}

function validateServerForm() {
  const f = svr.form
  if (!f.name || !f.name.trim()) {
    ElMessage.warning('请填写服务名称')
    return false
  }
  if (!f.orgId) {
    ElMessage.warning('请选择所属组织')
    return false
  }
  if (!/^https?:\/\//.test((f.endpoint || '').trim())) {
    ElMessage.warning('端点地址需以 http:// 或 https:// 开头')
    return false
  }
  if (f.authType === 'BEARER' && !f.hasToken && !(f.token || '').trim()) {
    ElMessage.warning('请填写 Bearer 令牌')
    return false
  }
  if (f.authType === 'HEADER' && !f.headers.some((h) => (h.name || '').trim())) {
    ElMessage.warning('请至少填写一个请求头')
    return false
  }
  return true
}

async function testServerDraft() {
  if (!validateServerForm()) return
  svr.testing = true
  svr.testResult = null
  const payload = serverPayload()
  if (svr.editingId) payload.id = svr.editingId
  try {
    svr.testResult = await testMcpServerDraft(payload)
  } catch (e) {
    svr.testResult = { ok: false, message: e?.message || '测试请求失败' }
  } finally {
    svr.testing = false
  }
}

async function saveServer() {
  if (!validateServerForm()) return
  svr.saving = true
  try {
    if (svr.editingId) {
      await updateMcpServer(svr.editingId, serverPayload())
      ElMessage.success('MCP 服务已更新')
    } else {
      await createMcpServer(serverPayload())
      ElMessage.success('MCP 服务已创建，可点「测试连接」或「同步工具」')
    }
    svr.visible = false
    await Promise.all([loadServers(), load()])
  } finally {
    svr.saving = false
  }
}

async function removeServer(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 MCP 服务「${row.name}」？已同步的 ${row.toolCount || 0} 个工具会一并删除，已绑定这些工具的智能体会自动解除绑定。`,
      '删除确认',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  await deleteMcpServer(row.id)
  ElMessage.success('已删除')
  await Promise.all([loadServers(), load()])
}

async function testServerRow(row) {
  rowTesting.value = row.id
  try {
    const r = await testMcpServer(row.id)
    if (r && r.ok) {
      ElMessage.success(r.message || '连接成功')
    } else {
      ElMessage.warning((r && r.message) || '连接失败')
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    rowTesting.value = null
  }
}

async function syncServer(row) {
  rowSyncing.value = row.id
  try {
    const r = await syncMcpServer(row.id)
    const parts = []
    if (r.created) parts.push(`新增 ${r.created}`)
    if (r.updated) parts.push(`更新 ${r.updated}`)
    if (r.disabled) parts.push(`停用 ${r.disabled}`)
    ElMessage.success(`同步完成：共 ${r.total} 个工具${parts.length ? '（' + parts.join('、') + '）' : ''}`)
    await Promise.all([loadServers(), load()])
  } catch (e) {
    await loadServers()
  } finally {
    rowSyncing.value = null
  }
}

onMounted(async () => {
  ensureOrgs()
  loadServers()
  try {
    await load()
  } catch (e) {
    // 拦截器已提示
  }
})
</script>

<template>
  <div class="tool-page">
    <section class="page-hero rose">
      <span class="page-hero-icon"><el-icon><Tools /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">工具</div>
        <div class="page-hero-sub">
          把外部能力封装成工具供智能体在对话中按需调用：内置工具开箱可用，HTTP 工具请求外部接口，智能体工具把另一个智能体封装为可调用工具（防递归），MCP 服务可同步远程 MCP Server 的工具（仅 http/https，默认拦截内网 / 回环地址，认证信息加密存储，超时与结果均截断）。
        </div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ list.length }}</b> 个工具</span>
          <span class="page-chip"><b>{{ builtinCount }}</b> 内置</span>
          <span class="page-chip"><b>{{ httpCount }}</b> HTTP</span>
          <span class="page-chip"><b>{{ agentTools.length }}</b> 智能体工具</span>
          <span class="page-chip"><b>{{ mcpTools.length }}</b> MCP 工具</span>
          <span class="page-chip"><b>{{ servers.length }}</b> MCP 服务</span>
          <span class="page-chip green"><b>{{ enabledCount }}</b> 启用</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Tickets" @click="openLogs(null)">调用日志</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button v-if="canEdit" type="primary" :icon="Plus" @click="openCreate">新建工具</el-button>
      </div>
    </section>

    <div class="card tool-card">
      <el-tabs v-model="activeTab" class="tool-tabs">
        <el-tab-pane label="工具" name="tools">
      <div class="tool-card-head">
        <div>
          <div class="card-title" style="margin-bottom: 0">工具列表</div>
          <div class="tool-card-sub">内置工具由系统提供（仅可改名称 / 说明 / 状态）；HTTP 工具可配置地址、方法、请求头与参数定义；智能体工具把另一个智能体封装成工具；MCP 工具由「MCP 服务」同步生成</div>
        </div>
        <el-input v-model="keyword" placeholder="搜索工具名称 / 编码" clearable :prefix-icon="Search" style="width: 220px" />
      </div>

      <el-table v-loading="loading" :data="filteredList" empty-text="还没有工具">
        <el-table-column label="工具" min-width="190">
          <template #default="{ row }">
            <div class="tool-name-line">
              <span class="tool-name">{{ row.name }}</span>
              <span class="tool-tag" :class="row.builtin ? 'builtin' : row.type === 'MCP' ? 'mcp' : row.type === 'AGENT' ? 'agent' : 'http'">{{ typeLabel(row.type) }}</span>
              <span class="tool-tag" :class="row.status === 1 ? 'on' : 'off'">{{ row.status === 1 ? '启用' : '停用' }}</span>
            </div>
            <div class="tool-code">{{ row.code }}</div>
          </template>
        </el-table-column>
        <el-table-column label="所属组织" width="108">
          <template #default="{ row }">{{ row.orgName || '—' }}</template>
        </el-table-column>
        <el-table-column label="说明" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description }}</template>
        </el-table-column>
        <el-table-column v-if="true" label="配置" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.builtin" class="tool-muted">系统内置 · {{ (row.params || []).length }} 个参数</span>
            <div v-else-if="row.type === 'MCP'" class="tool-http-cfg">
              <span class="tool-method m-mcp">MCP</span>
              <span class="tool-url" :title="`${row.serverName || 'MCP 服务'} · ${row.remoteName || ''}`">{{ row.serverName || 'MCP 服务' }} · {{ row.remoteName }}</span>
            </div>
            <div v-else-if="row.type === 'AGENT'" class="tool-http-cfg">
              <span class="tool-method m-agent">智能体</span>
              <span class="tool-url" :title="`调用智能体：${row.agentName || ''}`">{{ row.agentName || ('智能体#' + row.agentId) }}</span>
            </div>
            <div v-else class="tool-http-cfg">
              <span class="tool-method" :class="'m-' + String(row.method || '').toLowerCase()">{{ row.method }}</span>
              <span class="tool-url" :title="row.url">{{ row.url }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="参数" width="56" align="center">
          <template #default="{ row }">{{ (row.params || []).length }}</template>
        </el-table-column>
        <el-table-column label="操作" :width="canEdit ? 196 : 86" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openLogs(row.id)">日志</el-button>
            <el-button v-if="canEdit" link type="primary" size="small" @click="openTest(row)">测试</el-button>
            <el-button v-if="canEdit" link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canEdit && !row.builtin" link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
        </el-tab-pane>

        <el-tab-pane name="mcp">
          <template #label>
            <span class="tool-tab-label">MCP 服务<b v-if="servers.length">{{ servers.length }}</b></span>
          </template>
          <div class="tool-card-head">
            <div>
              <div class="card-title" style="margin-bottom: 0">MCP 服务</div>
              <div class="tool-card-sub">接入外部 MCP Server（Streamable HTTP，协议 2025+）：先「测试连接」→「同步工具」，同步出的工具会出现在「工具」页签，可直接绑定到智能体与工作流</div>
            </div>
            <el-button v-if="canMcp" type="primary" :icon="Plus" @click="openServerCreate">新建 MCP 服务</el-button>
          </div>
          <el-table v-loading="serversLoading" :data="servers" empty-text="还没有 MCP 服务">
            <el-table-column label="服务" min-width="180">
              <template #default="{ row }">
                <div class="tool-name-line">
                  <span class="tool-name">{{ row.name }}</span>
                  <span class="tool-tag" :class="row.status === 1 ? 'on' : 'off'">{{ row.status === 1 ? '启用' : '停用' }}</span>
                </div>
                <div class="tool-code">{{ row.orgName || '—' }} · {{ row.transport || 'HTTP' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="端点" min-width="230" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="tool-url">{{ row.endpoint }}</span>
              </template>
            </el-table-column>
            <el-table-column label="认证" width="112">
              <template #default="{ row }">
                <span class="tool-tag" :class="row.authType === 'NONE' ? 'off' : 'on'">{{ authLabel(row) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="工具" width="60" align="center">
              <template #default="{ row }">{{ row.toolCount ?? 0 }}</template>
            </el-table-column>
            <el-table-column label="最近同步" min-width="160">
              <template #default="{ row }">
                <div>{{ formatTime(row.lastSyncAt) }}</div>
                <div v-if="row.lastError" class="tool-sync-err" :title="row.lastError">{{ row.lastError }}</div>
              </template>
            </el-table-column>
            <el-table-column label="操作" :width="canMcp ? 264 : 100" fixed="right">
              <template #default="{ row }">
                <el-button v-if="canMcp" link type="primary" size="small" :loading="rowTesting === row.id" @click="testServerRow(row)">测试连接</el-button>
                <el-button v-if="canMcp" link type="primary" size="small" :loading="rowSyncing === row.id" @click="syncServer(row)">同步工具</el-button>
                <el-button v-if="canMcp" link type="primary" size="small" @click="openServerEdit(row)">编辑</el-button>
                <el-button v-if="canMcp" link type="danger" size="small" @click="removeServer(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </div>

    <!-- 新建 / 编辑 -->
    <el-dialog
      v-model="dlg.visible"
      :title="dlg.editingId ? (dlg.editingBuiltin ? '编辑内置工具' : dlg.editingMcp ? '编辑 MCP 工具' : '编辑工具') : '新建工具'"
      width="760px"
      destroy-on-close
    >
      <el-form label-width="104px">
        <el-form-item v-if="!dlg.editingId" label="工具类型" required>
          <el-radio-group v-model="dlg.form.type">
            <el-radio-button value="HTTP">HTTP 接口</el-radio-button>
            <el-radio-button value="AGENT">智能体</el-radio-button>
          </el-radio-group>
          <div class="tool-form-hint">HTTP 工具请求外部接口；智能体工具把另一个智能体封装成可被模型调用的工具（防递归，最多 3 层）</div>
        </el-form-item>
        <el-form-item label="工具名称" required>
          <el-input v-model="dlg.form.name" maxlength="64" placeholder="如：员工信息查询" />
        </el-form-item>
        <el-form-item v-if="!dlg.editingBuiltin && !dlg.editingMcp" label="所属组织" required>
          <el-tree-select
            v-model="dlg.form.orgId"
            :data="orgTree"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            placeholder="选择所属组织"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="工具编码" :required="!dlg.editingBuiltin && !dlg.editingMcp">
          <el-input
            v-model="dlg.form.code"
            :disabled="dlg.editingBuiltin || dlg.editingMcp"
            maxlength="40"
            placeholder="字母开头，仅字母数字下划线，如 employee_query"
          />
          <div class="tool-form-hint">
            {{ dlg.editingBuiltin ? '内置工具编码固定；内置工具由系统提供，仅可修改名称、说明与状态' : dlg.editingMcp ? 'MCP 工具由同步生成，编码与参数不可改；仅可修改名称、说明与状态，重新同步会刷新名称 / 说明 / 参数' : '模型调用工具时使用的函数名（全局唯一），创建后也可修改' }}
          </div>
        </el-form-item>
        <el-form-item label="工具说明" required>
          <el-input
            v-model="dlg.form.description"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            placeholder="说明工具能做什么、返回什么、什么时候该调用；模型据此决定是否调用"
          />
        </el-form-item>

        <template v-if="!dlg.editingBuiltin && !dlg.editingMcp && dlg.form.type === 'AGENT'">
          <el-form-item label="目标智能体" required>
            <el-select v-model="dlg.form.agentId" placeholder="选择要作为工具调用的智能体" style="width: 100%" filterable>
              <el-option v-for="a in agentOptions" :key="a.id" :label="a.name" :value="a.id" />
            </el-select>
            <div class="tool-form-hint">模型调用此工具时，会把 question 参数作为提问发给该智能体，并把它的回答作为工具结果；已在调用链中的智能体会被拒绝以防递归</div>
          </el-form-item>
        </template>

        <template v-if="!dlg.editingBuiltin && !dlg.editingMcp && dlg.form.type !== 'AGENT'">
          <el-form-item label="请求地址" required>
            <el-input v-model="dlg.form.url" :placeholder="`https://example.com/api/query/{{param}}`" />
            <div class="tool-form-hint">地址与请求头中可用 <code v-text="'{{参数名}}'"></code> 占位（自动替换并编码）；GET / DELETE 的其余参数自动拼到查询串，POST / PUT / PATCH 作为 JSON 请求体。禁止解析到内网 / 回环地址（如需访问内网接口，由管理员配置 <code>app.tool.http.allowed-hosts</code> 白名单）</div>
          </el-form-item>
          <el-form-item label="请求方法" required>
            <el-select v-model="dlg.form.method" style="width: 180px">
              <el-option v-for="m in methods" :key="m" :label="m" :value="m" />
            </el-select>
          </el-form-item>
          <el-form-item label="请求头">
            <div class="rows-box">
              <div v-for="(h, hi) in dlg.form.headers" :key="hi" class="row-item">
                <el-input v-model="h.name" size="small" placeholder="如 Authorization" style="width: 190px" />
                <el-input
                  v-model="h.value"
                  size="small"
                  :placeholder="h.hasValue ? '已加密存储（留空保持原值，重新填写则覆盖）' : '如 Bearer 令牌（值中可用 {{参数名}} 占位）'"
                />
                <span v-if="h.hasValue" class="tool-tag on header-enc">已加密</span>
                <el-button link type="danger" size="small" @click="removeHeader(hi)">移除</el-button>
              </div>
              <el-button size="small" @click="addHeader">添加请求头</el-button>
              <div class="tool-form-hint">
                请求头值使用 AES-256-GCM 加密后存储，列表与编辑页不会回显明文；编辑时值留空表示保持原值，删除该行或重新填写可变更
              </div>
            </div>
          </el-form-item>
        </template>

        <el-form-item label="参数定义">
          <div class="rows-box">
            <div v-if="!dlg.form.params.length" class="tool-muted">暂无参数（模型调用时无需传参）</div>
            <div v-for="(p, pi) in dlg.form.params" :key="pi" class="param-row">
              <el-input v-model="p.name" size="small" placeholder="参数名" :disabled="dlg.editingBuiltin || dlg.editingMcp" style="width: 128px" />
              <el-select v-model="p.type" size="small" :disabled="dlg.editingBuiltin || dlg.editingMcp" style="width: 120px">
                <el-option v-for="t in paramTypes" :key="t.value" :label="t.label" :value="t.value" />
              </el-select>
              <el-input v-model="p.description" size="small" placeholder="参数说明（给模型看）" :disabled="dlg.editingBuiltin || dlg.editingMcp" />
              <el-checkbox v-model="p.required" size="small" :disabled="dlg.editingBuiltin || dlg.editingMcp">必填</el-checkbox>
              <el-button v-if="!dlg.editingBuiltin && !dlg.editingMcp" link type="danger" size="small" @click="removeParam(pi)">移除</el-button>
            </div>
            <el-button v-if="!dlg.editingBuiltin && !dlg.editingMcp" size="small" @click="addParam">添加参数</el-button>
            <div v-if="dlg.editingMcp" class="tool-form-hint">参数来自 MCP 服务端 tools/list 的 inputSchema，重新同步时自动更新；模型调用时直接使用服务端原始 JSON Schema</div>
          </div>
        </el-form-item>

        <el-form-item label="状态">
          <el-switch v-model="dlg.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- MCP 服务 新建 / 编辑 -->
    <el-dialog v-model="svr.visible" :title="svr.editingId ? '编辑 MCP 服务' : '新建 MCP 服务'" width="720px" destroy-on-close>
      <el-form label-width="104px">
        <el-form-item label="服务名称" required>
          <el-input v-model="svr.form.name" maxlength="64" placeholder="如：时间服务" />
        </el-form-item>
        <el-form-item label="所属组织" required>
          <el-tree-select
            v-model="svr.form.orgId"
            :data="orgTree"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            placeholder="选择所属组织"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="端点地址" required>
          <el-input v-model="svr.form.endpoint" placeholder="https://host/mcp" />
          <div class="tool-form-hint">
            仅支持 Streamable HTTP 端点（MCP 2025+，通常以 <code>/mcp</code> 结尾）；禁止解析到内网 / 回环地址，本机或内网 MCP 服务需把主机加入 <code>app.tool.http.allowed-hosts</code> 白名单（环境变量 <code>TOOL_HTTP_ALLOWED_HOSTS</code>）
          </div>
        </el-form-item>
        <el-form-item label="认证方式">
          <el-radio-group v-model="svr.form.authType">
            <el-radio-button value="NONE">无</el-radio-button>
            <el-radio-button value="BEARER">Bearer 令牌</el-radio-button>
            <el-radio-button value="HEADER">自定义请求头</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="svr.form.authType === 'BEARER'" label="令牌" :required="!svr.form.hasToken">
          <el-input
            v-model="svr.form.token"
            type="password"
            show-password
            :placeholder="svr.form.hasToken ? '已加密存储（留空保持原值，重新填写则覆盖）' : 'Bearer 令牌（不含 Bearer 前缀）'"
          />
          <div class="tool-form-hint">令牌使用 AES-256-GCM 加密存储，列表与编辑页不回显明文</div>
        </el-form-item>
        <el-form-item v-if="svr.form.authType === 'HEADER'" label="请求头">
          <div class="rows-box">
            <div v-for="(h, hi) in svr.form.headers" :key="hi" class="row-item">
              <el-input v-model="h.name" size="small" placeholder="如 X-API-Key" style="width: 190px" />
              <el-input
                v-model="h.value"
                size="small"
                :placeholder="h.hasValue ? '已加密存储（留空保持原值，重新填写则覆盖）' : '请求头值'"
              />
              <span v-if="h.hasValue" class="tool-tag on header-enc">已加密</span>
              <el-button link type="danger" size="small" @click="removeSvrHeader(hi)">移除</el-button>
            </div>
            <el-button size="small" @click="addSvrHeader">添加请求头</el-button>
            <div class="tool-form-hint">整组请求头一起加密存储；Content-Type / Accept / Mcp-Session-Id 等由系统保留，不能自定义</div>
          </div>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="svr.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <div v-if="svr.testResult" class="test-result" :class="svr.testResult.ok ? 'ok' : 'fail'">
        <div class="test-result-head">
          <span>{{ svr.testResult.ok ? '连接成功' : '连接失败' }}</span>
          <span v-if="svr.testResult.durationMs != null">耗时 {{ svr.testResult.durationMs }} ms</span>
          <span v-if="svr.testResult.ok && svr.testResult.toolCount != null">发现 {{ svr.testResult.toolCount }} 个工具</span>
        </div>
        <pre class="test-result-body">{{ svr.testResult.message }}</pre>
      </div>
      <template #footer>
        <el-button :loading="svr.testing" @click="testServerDraft">测试连接</el-button>
        <el-button @click="svr.visible = false">取消</el-button>
        <el-button type="primary" :loading="svr.saving" @click="saveServer">保存</el-button>
      </template>
    </el-dialog>

    <!-- 测试调用 -->
    <el-dialog v-model="testDlg.visible" :title="`测试调用 · ${testDlg.tool?.name || ''}`" width="640px" destroy-on-close>
      <template v-if="testDlg.tool">
        <div class="test-desc">{{ testDlg.tool.description }}</div>
        <div v-if="testDlg.tool.builtin" class="test-hint">
          内置工具按当前登录用户的数据范围执行；本体检索未绑定智能体时请在参数里填写 domainId（如 1）。
        </div>
        <div v-else-if="testDlg.tool.type === 'MCP'" class="test-hint">
          MCP 工具 · 服务「{{ testDlg.tool.serverName || '—' }}」· 远程名 <code>{{ testDlg.tool.remoteName }}</code>；调用将转发到 MCP 服务端 tools/call。
        </div>
        <div v-else class="tool-http-cfg test-cfg">
          <span class="tool-method" :class="'m-' + String(testDlg.tool.method || '').toLowerCase()">{{ testDlg.tool.method }}</span>
          <span class="tool-url">{{ testDlg.tool.url }}</span>
        </div>
        <el-form label-width="120px" style="margin-top: 12px">
          <el-form-item v-if="!(testDlg.tool.params || []).length" label="参数">
            <span class="tool-muted">该工具没有参数</span>
          </el-form-item>
          <el-form-item
            v-for="p in testDlg.tool.params || []"
            :key="p.name"
            :label="`${p.name}${p.required ? ' *' : ''}`"
          >
            <el-switch v-if="p.type === 'boolean'" v-model="testDlg.args[p.name]" />
            <el-input-number
              v-else-if="p.type === 'integer'"
              v-model="testDlg.args[p.name]"
              :precision="0"
              controls-position="right"
              style="width: 180px"
            />
            <el-input-number
              v-else-if="p.type === 'number'"
              v-model="testDlg.args[p.name]"
              controls-position="right"
              style="width: 180px"
            />
            <el-input v-else v-model="testDlg.args[p.name]" :placeholder="p.description || `请输入 ${p.name}`" />
            <div v-if="p.description" class="tool-form-hint">{{ p.description }}</div>
          </el-form-item>
        </el-form>
        <div v-if="testDlg.result" class="test-result" :class="testDlg.result.status === 'SUCCESS' ? 'ok' : 'fail'">
          <div class="test-result-head">
            <span>{{ testDlg.result.status === 'SUCCESS' ? '调用成功' : '调用失败' }}</span>
            <span v-if="testDlg.result.durationMs != null">耗时 {{ testDlg.result.durationMs }} ms</span>
            <span v-if="testDlg.result.toolCode">已写入调用日志</span>
          </div>
          <pre class="test-result-body">{{ testDlg.result.status === 'SUCCESS' ? testDlg.result.result : testDlg.result.errorMsg }}</pre>
        </div>
      </template>
      <template #footer>
        <el-button @click="testDlg.visible = false">关闭</el-button>
        <el-button type="primary" :loading="testDlg.running" @click="runTest">执行调用</el-button>
      </template>
    </el-dialog>

    <!-- 调用日志 -->
    <el-drawer v-model="logsDlg.visible" title="工具调用日志" size="820px" destroy-on-close>
      <div class="toolbar" style="margin-bottom: 10px">
        <el-select v-model="logsDlg.toolId" clearable placeholder="全部工具" size="small" style="width: 200px" @change="loadLogs">
          <el-option v-for="t in list" :key="t.id" :label="t.name" :value="t.id" />
        </el-select>
        <span class="tool-hint" style="margin-left: 4px">最近 100 条（含接口测试与智能体对话调用）</span>
        <span class="spacer"></span>
        <el-button size="small" @click="loadLogs">刷新</el-button>
      </div>
      <el-table v-loading="logsDlg.loading" :data="logsDlg.rows" size="small" height="calc(100vh - 150px)" empty-text="暂无调用日志">
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="工具" min-width="150">
          <template #default="{ row }">
            <div class="tool-name">{{ row.toolName }}</div>
            <div class="tool-code">{{ row.toolCode }}</div>
          </template>
        </el-table-column>
        <el-table-column label="来源" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ sourceText(row) }}</template>
        </el-table-column>
        <el-table-column label="调用人" width="84">
          <template #default="{ row }">{{ row.userName || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="76">
          <template #default="{ row }">
            <span class="tool-tag" :class="row.status === 'SUCCESS' ? 'on' : 'err'">{{ row.status === 'SUCCESS' ? '成功' : '失败' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="76" align="right">
          <template #default="{ row }">{{ row.durationMs != null ? row.durationMs + ' ms' : '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="68" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openLogDetail(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-dialog v-model="detailDlg.visible" title="调用详情" width="680px" destroy-on-close>
      <template v-if="detailDlg.row">
        <div class="detail-meta">
          <span>工具：{{ detailDlg.row.toolName }}（{{ detailDlg.row.toolCode }}）</span>
          <span>来源：{{ sourceText(detailDlg.row) }}</span>
          <span>调用人：{{ detailDlg.row.userName || '—' }}</span>
          <span>时间：{{ formatTime(detailDlg.row.createdAt) }}</span>
          <span>耗时：{{ detailDlg.row.durationMs != null ? detailDlg.row.durationMs + ' ms' : '—' }}</span>
        </div>
        <div class="detail-label">入参</div>
        <pre class="detail-pre">{{ pretty(detailDlg.row.argsJson) }}</pre>
        <div class="detail-label">{{ detailDlg.row.status === 'SUCCESS' ? '返回结果' : '错误信息' }}</div>
        <pre class="detail-pre" :class="{ fail: detailDlg.row.status !== 'SUCCESS' }">{{
          detailDlg.row.status === 'SUCCESS' ? (detailDlg.row.resultText || '（空）') : (detailDlg.row.errorMsg || '（无）')
        }}</pre>
      </template>
      <template #footer>
        <el-button @click="detailDlg.visible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.tool-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.tool-card {
  padding: 16px 18px 16px;
}

.tool-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding-bottom: 14px;
  margin-bottom: 12px;
  border-bottom: 1px dashed #e9eef7;
}

.tool-card-sub {
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
}

.tool-hint {
  font-size: 12px;
  color: #94a3b8;
  margin-left: 4px;
  line-height: 1.6;
}

.tool-name-line {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.tool-name {
  font-weight: 600;
  color: #0f172a;
}

.tool-code {
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  color: #64748b;
  margin-top: 2px;
}

.tool-tag {
  display: inline-block;
  font-size: 11px;
  line-height: 18px;
  padding: 0 6px;
  border-radius: 4px;
}

.tool-tag.builtin {
  background: #ede9fe;
  color: #6d28d9;
}

.tool-tag.http {
  background: #e0f2fe;
  color: #0369a1;
}

.tool-tag.mcp {
  background: #ccfbf1;
  color: #0f766e;
}

.tool-tag.agent {
  background: #ede9fe;
  color: #6d28d9;
}

.tool-method.m-mcp {
  background: #ccfbf1;
  color: #0f766e;
}

.tool-method.m-agent {
  background: #ede9fe;
  color: #6d28d9;
}

.tool-tabs :deep(.el-tabs__header) {
  margin-bottom: 6px;
}

.tool-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.tool-tab-label b {
  font-size: 11px;
  line-height: 16px;
  padding: 0 5px;
  border-radius: 8px;
  background: #ccfbf1;
  color: #0f766e;
}

.tool-sync-err {
  font-size: 11px;
  color: #b91c1c;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tool-tag.on {
  background: #dcfce7;
  color: #15803d;
}

.tool-tag.off {
  background: #f1f5f9;
  color: #64748b;
}

.tool-tag.err {
  background: #fee2e2;
  color: #b91c1c;
}

.tool-method {
  display: inline-block;
  flex-shrink: 0;
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  font-weight: 700;
  line-height: 16px;
  padding: 0 5px;
  border-radius: 4px;
  background: #e0f2fe;
  color: #0369a1;
}
.tool-method.m-post { background: #dcfce7; color: #15803d; }
.tool-method.m-put { background: #fef3c7; color: #b45309; }
.tool-method.m-patch { background: #ede9fe; color: #6d28d9; }
.tool-method.m-delete { background: #fee2e2; color: #b91c1c; }

.tool-http-cfg {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.tool-url {
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  color: #475569;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tool-muted {
  font-size: 12px;
  color: #94a3b8;
}

.tool-form-hint {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.6;
  margin-top: 4px;
}

.tool-form-hint code {
  background: #f1f5f9;
  padding: 0 4px;
  border-radius: 3px;
  color: #475569;
}

.rows-box {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.row-item,
.param-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.row-item .el-input:nth-of-type(2) {
  flex: 1;
  min-width: 0;
}

.header-enc {
  flex-shrink: 0;
}

.param-row .el-input:last-of-type {
  flex: 1;
}

.test-desc {
  font-size: 13px;
  color: #334155;
  line-height: 1.7;
}

.test-hint {
  margin-top: 6px;
  font-size: 12px;
  color: #94a3b8;
  word-break: break-all;
}

.test-result {
  margin-top: 6px;
  padding: 10px 12px;
  border-radius: 8px;
  font-size: 12px;
  line-height: 1.7;
}

.test-result.ok {
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  color: #15803d;
}

.test-result.fail {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
}

.test-result-head {
  display: flex;
  gap: 14px;
  font-weight: 600;
  margin-bottom: 6px;
}

.test-result-body {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: Consolas, Menlo, monospace;
  font-size: 12px;
  max-height: 260px;
  overflow: auto;
  color: #1e293b;
}

.detail-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
  font-size: 12px;
  color: #475569;
  margin-bottom: 10px;
}

.detail-label {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  margin: 10px 0 4px;
}

.detail-pre {
  margin: 0;
  padding: 10px 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  font-family: Consolas, Menlo, monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 260px;
  overflow: auto;
  color: #1e293b;
}

.detail-pre.fail {
  background: #fef2f2;
  border-color: #fecaca;
  color: #b91c1c;
}
</style>
