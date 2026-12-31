<script setup>
defineOptions({ name: 'Ontology' })
import { inject, ref, reactive, computed, watch, onMounted, onBeforeUnmount, onActivated, onDeactivated, nextTick } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Plus, Refresh, RefreshRight, Coin, Connection, Share, Delete, Close, Edit,
  Search, Compass, ArrowRight, Right, Link, Box, Odometer, Files, Clock,
  FullScreen, Grid, Aim, CircleCheck, CircleClose, Warning, RefreshLeft, Promotion, ChatDotRound,
} from '@element-plus/icons-vue'
import * as ontologyApi from '../api/ontology'
const poc = inject('ontologyPoc', null)
const {
  getDomains, createDomain, updateDomain, deleteDomain,
  getObjectTypes, deleteObjectType, deleteProperty,
  getRelationTypes, deleteRelationType,
  getInstances, createInstance, updateInstance, deleteInstance,
  getEdges, createEdge, deleteEdge,
  getGraph, reindexGraph,
  getVersions, getVersionDetail, rollbackVersion, archiveVersion,
  getOntChanges, getOntChangePreview, getOntChangeRoles, submitOntChange, decideOntChange, cancelOntChange,
  discardOntFixDraft, resubmitOntFixDraft,
} = poc?.api || ontologyApi
import { hasPerm } from '../store/auth'
import { listAgents } from '../api/agent'
import DatasourceDrawer from '../components/DatasourceDrawer.vue'
import MappingDrawer from '../components/MappingDrawer.vue'
import ReviewRuleDrawer from '../components/ReviewRuleDrawer.vue'
import OntologyGraph3D from '../components/OntologyGraph3D.vue'
import OntologyDefinitionPanel from '../components/OntologyDefinitionPanel.vue'
import OntologyDefinitionDialog from '../components/OntologyDefinitionDialog.vue'
import { displayRows, extraRows, instanceValues } from '../components/ontologyProperties'
import OntologyDiff from '../components/OntologyDiff.vue'
import OntologyFixDiff from '../components/OntologyFixDiff.vue'
import OntologyFixAdoptDialog from '../components/OntologyFixAdoptDialog.vue'
import OntologyAgentDrawer from '../components/OntologyAgentDrawer.vue'

// ==================== 状态 ====================

const domains = ref([])
const domainId = ref(null)
const objectTypes = ref([])
const relationTypes = ref([])
const instances = ref([])
const edges = ref([])
const graphData = ref({ nodes: [], edges: [] })
const loading = ref(false)
const reindexing = ref(false)
// 类型和实例的数字 ID 可以相同。仅保留选择种类与 ID，刷新后从最新数据解析详情。
const selection = ref(null)
const definitionDialog = ref(null)
function picked(kind, list) {
  const current = selection.value
  return current?.kind === kind ? list.find(row => String(row.id) === current.id) : null
}
const selectedObject = computed(() => picked('object', objectTypes.value))
const selectedRelation = computed(() => picked('relation', relationTypes.value))
const selectedNode = computed(() => picked('node', graphData.value.nodes))
const selectedEdge = computed(() => picked('edge', graphData.value.edges))
const selectedDefinition = computed(() => selectedObject.value || selectedRelation.value)
const nodeRows = computed(() => selectedNode.value ? displayRows(
  objectTypes.value.find(t => t.id === selectedNode.value.typeId), parsedProps(selectedNode.value.props),
) : [])
const typeGraph = computed(() => ({
  nodes: objectTypes.value.map(t => ({
    id: t.id, typeId: t.id, name: t.name, typeName: '对象类型', color: t.color, propertyCount: t.properties?.length || 0,
  })),
  edges: relationTypes.value.map(r => ({ id: r.id, source: r.srcTypeId, target: r.dstTypeId, relationName: r.name })),
}))
const dsDrawerVisible = ref(false)
const mapDrawerVisible = ref(false)
const ruleDrawerVisible = ref(false)
const versionDrawerVisible = ref(false)

// ==================== 命名空间树 ====================

/** 扁平域列表 -> 树结构（父子由 parentId 关联） */
const domainTree = computed(() => {
  const map = new Map()
  const roots = []
  for (const d of domains.value) {
    map.set(d.id, { ...d, children: [] })
  }
  for (const d of domains.value) {
    const node = map.get(d.id)
    const parent = d.parentId != null ? map.get(d.parentId) : null
    if (parent) parent.children.push(node)
    else roots.push(node)
  }
  const sortFn = (arr) => {
    arr.sort((a, b) => (a.sortNo || 0) - (b.sortNo || 0) || a.id - b.id)
    arr.forEach((n) => sortFn(n.children))
  }
  sortFn(roots)
  return roots
})

const NS_LABEL = { ROOT: '命名空间根', SHARED: '共享语义', DOMAIN: '业务域' }
const NS_TAG = { ROOT: 'root', SHARED: 'shared', DOMAIN: 'domain' }

function nsLabel(t) {
  return NS_LABEL[t] || t || '业务域'
}
function nsTag(t) {
  return NS_TAG[t] || 'domain'
}

const nsTreeRef = ref(null)

/** 点击树节点切换当前本体域 */
function onTreeNodeClick(data) {
  if (data && data.id !== domainId.value) {
    domainId.value = data.id
  }
}


// 从概览页卡片跳转过来时的定位高亮：?focus=domains|types|relations|instances|edges
const route = useRoute()
const focusKey = ref('')
let focusTimer = null

function applyFocus() {
  const f = String(route.query.focus || '')
  if (!f) return
  focusKey.value = f
  nextTick(() => {
    if (f === 'types' || f === 'relations') {
      const sel = f === 'types' ? '.sec-types' : '.sec-relations'
      document.querySelector(sel)?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
    }
  })
  clearTimeout(focusTimer)
  focusTimer = setTimeout(() => {
    focusKey.value = ''
  }, 2600)
}

const currentDomain = computed(() => domains.value.find((d) => d.id === domainId.value))
const canEdit = computed(() => hasPerm('ontology:edit'))

/** 当前域的祖先链（面包屑用） */
const domainAncestors = computed(() => {
  if (!currentDomain.value) return []
  const byId = new Map(domains.value.map((d) => [d.id, d]))
  const chain = []
  let cur = currentDomain.value
  const guard = new Set()
  while (cur && !guard.has(cur.id)) {
    guard.add(cur.id)
    chain.unshift(cur)
    cur = cur.parentId != null ? byId.get(cur.parentId) : null
  }
  return chain
})

/** 当前域的子域（本体召回会连带子域） */
const childDomains = computed(() => {
  if (!currentDomain.value) return []
  return domains.value.filter((d) => d.parentId === currentDomain.value.id)
})

// ==================== 版本 ====================

const versions = ref([])
const versionsLoading = ref(false)
/** 正在查看的历史版本 id；null 表示看草稿 */
const viewingVersionId = ref(null)
const canModel = computed(() => canEdit.value && !viewingVersionId.value)
const versionTag = computed(() => viewingVersionId.value
  ? versions.value.find(v => v.id === viewingVersionId.value)?.versionTag || '历史版本' : '')
const versionDetailDlg = reactive({ visible: false, data: null })

const publishedVersion = computed(() => versions.value.find((v) => v.status === 'PUBLISHED') || null)

// 每个对象类型下的实例数
const typeCounts = computed(() => {
  const m = {}
  for (const i of instances.value) {
    m[i.objectTypeId] = (m[i.objectTypeId] || 0) + 1
  }
  return m
})

const showRightPanel = computed(() => !!(selectedDefinition.value || selectedNode.value || selectedEdge.value))

// 选中节点的关联关系
const nodeEdges = computed(() => {
  if (!selectedNode.value) return []
  const sid = String(selectedNode.value.id)
  return graphData.value.edges.filter((e) => String(e.source) === sid || String(e.target) === sid)
})

function isOut(edge, selfId) {
  return String(edge.source) === String(selfId)
}

function otherNode(edge, selfId) {
  const oid = isOut(edge, selfId) ? edge.target : edge.source
  return nodeName(oid)
}

const PALETTE = ['#4E7FFF', '#F56C6C', '#67C23A', '#E6A23C', '#8B5CF6', '#06B6D4', '#EC4899', '#14B8A6']

// ==================== 视图切换 + 专注模式 ====================

/** 画布视图：graph 3D 图谱 / instances 实例表 / edges 关系表 */
const viewMode = ref('graph')
const isSchema = computed(() => viewMode.value === 'schema')
const isLinks = computed(() => viewMode.value === 'links')
const isTable = computed(() => !isSchema.value && !isLinks.value && viewMode.value !== 'graph')
const tableType = ref(null)
/** 专注模式：隐藏工具栏与两侧面板，画布全屏；Esc 退出 */
const focusMode = ref(false)
/** 表格视图搜索关键字 */
const tableKeyword = ref('')
/** 实例表勾选的异常（批量聚合解读） */
const selectedAnomalyRows = ref([])
const batchExplainSeeds = ref([])

const NAME_VIEWS = [
  { key: 'schema', label: '类型图', icon: Box },
  ...(poc ? [{ key: 'links', label: '关联图', icon: Link }] : []),
  { key: 'graph', label: '实例图', icon: Share },
  { key: 'instances', label: '实例表', icon: Grid },
  { key: 'edges', label: '关系表', icon: Connection },
]

const filteredInstances = computed(() => {
  const kw = tableKeyword.value.trim().toLowerCase()
  return instances.value.filter((i) => {
    if (tableType.value && i.objectTypeId !== tableType.value.id) return false
    if (!kw) return true
    const t = instanceType(i)
    return [i.id, i.name, t?.name, t?.code, nodeProps(i)]
      .some((s) => String(s ?? '').toLowerCase().includes(kw))
  })
})

const filteredEdges = computed(() => {
  const kw = tableKeyword.value.trim().toLowerCase()
  return edges.value.filter((e) =>
    (!tableType.value || e.relationTypeId === tableType.value.id) &&
    [e.id, e.relationName, relationName(e.relationTypeId), instanceName(e.srcInstanceId), instanceName(e.dstInstanceId)]
      .some((s) => String(s ?? '').toLowerCase().includes(kw)),
  )
})

function toggleFocus() {
  focusMode.value = !focusMode.value
}

function onFocusKeydown(e) {
  if (e.key !== 'Escape' || !focusMode.value) return
  // 有弹窗/抽屉打开时让它们先处理 Esc
  const overlayOpen = Array.from(document.querySelectorAll('.el-overlay')).some(
    (el) => getComputedStyle(el).display !== 'none',
  )
  if (overlayOpen) return
  focusMode.value = false
}

function showLinks(id) {
  if (!poc || !id) return
  viewMode.value = 'links'
  selection.value = {kind:'object',id:String(id)}
}
function onViewChange(key) {
  if (key === 'links') {
    const tableOwner = viewMode.value === 'instances' ? tableType.value?.id : null
    return showLinks(selectedObject.value?.id || selectedNode.value?.typeId || tableOwner || objectTypes.value[0]?.id)
  }
  if (key === 'schema' && isLinks.value) {
    viewMode.value = key
    return
  }
  if (viewingVersionId.value && key !== 'schema') return
  if (viewMode.value !== key) clearSelection()
  viewMode.value = key
  tableKeyword.value = ''
  tableType.value = null
  selectedAnomalyRows.value = []
}

function showInstances() {
  const type = selectedDefinition.value
  onViewChange(selectedObject.value ? 'instances' : 'edges')
  tableType.value = type
}

function selectDefinition(kind, id) {
  if (!isSchema.value) onViewChange('schema')
  selection.value = { kind, id: String(id) }
}

function selectNode(id) {
  selection.value = { kind: 'node', id: String(id) }
}

function selectEdge(id) {
  selection.value = { kind: 'edge', id: String(id) }
}

function clearSelection() {
  selection.value = null
}

// ==================== 数据加载 ====================

let requestNo = 0
let chooseInitialView = true
let initialType = route.query.type || (poc ? 'PURCHASE_CONTRACT' : null)

function resetWorkspace() {
  requestNo++
  objectTypes.value = []
  relationTypes.value = []
  instances.value = []
  edges.value = []
  graphData.value = { nodes: [], edges: [] }
  clearSelection()
  onViewChange('schema')
  chooseInitialView = true
}

async function loadAll() {
  const did = domainId.value
  if (!did) return
  const serial = ++requestNo
  const vid = viewingVersionId.value || undefined
  loading.value = true
  try {
    const [types, rels, insts, es] = await Promise.all([
      getObjectTypes(did, vid), getRelationTypes(did, vid),
      vid ? [] : getInstances(did), vid ? [] : getEdges(did),
    ])
    if (serial !== requestNo) return
    objectTypes.value = types
    relationTypes.value = rels
    instances.value = insts
    edges.value = es
    if (chooseInitialView) {
      chooseInitialView = false
      const linked = types.find(t => t.code === initialType) || (poc && types[0])
      initialType = null
      if (linked && poc && route.query.view === 'links') showLinks(linked.id)
      else if (linked) selectDefinition('object', linked.id)
      else onViewChange(vid || !insts.length ? 'schema' : 'graph')
    }
    // 历史版本只展示冻结定义，绝不混入当前的实例和边。
    const graph = vid || !insts.length ? { nodes: [], edges: [] } : await getGraph(did)
    if (serial !== requestNo) return
    graphData.value = graph
    if (isLinks.value && !selectedObject.value) {
      if (types.length) showLinks(types[0].id)
      else onViewChange('schema')
    }
    if (!showRightPanel.value) clearSelection()
    await loadChangeData()
    return serial === requestNo
  } catch {
    // http 拦截器已提示
    return false
  } finally {
    if (serial === requestNo) loading.value = false
  }
}

async function loadVersions() {
  const did = domainId.value
  if (!did) return
  versionsLoading.value = true
  try {
    const list = await getVersions(did)
    if (did === domainId.value) versions.value = list
  } catch {
    if (did === domainId.value) versions.value = []
  } finally {
    if (did === domainId.value) versionsLoading.value = false
  }
}

// ==================== 版本操作 ====================

/** 切换查看：草稿 or 某个已发布版本 */
async function switchVersion(vid) {
  viewingVersionId.value = vid || null
  resetWorkspace()
  versionDrawerVisible.value = false
  await loadAll()
}

async function doRollback(v) {
  try {
    await ElMessageBox.confirm(
      `将 ${v.versionTag} 的定义覆盖回当前草稿？当前草稿中未发布的改动会丢失。`,
      '回滚到该版本',
      { type: 'warning', confirmButtonText: '确认回滚', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  try {
    await rollbackVersion(v.id)
    ElMessage.success(`已回滚到 ${v.versionTag}`)
    viewingVersionId.value = null
    resetWorkspace()
    await loadVersions()
    await loadAll()
  } catch (e) {
    // 拦截器已提示
  }
}

async function doArchive(v) {
  try {
    await ElMessageBox.confirm(`归档 ${v.versionTag}？归档后不再作为当前发布版本。`, '归档版本', {
      type: 'warning',
    })
  } catch (e) {
    return
  }
  try {
    await archiveVersion(v.id)
    ElMessage.success('已归档')
    await loadVersions()
  } catch (e) {
    // 拦截器已提示
  }
}

// ==================== 变更与发布工作流 ====================

const drawerTab = ref('changes')
const changes = ref([])
const changePreview = ref(null)
const changeRoles = ref([])
const changeFilter = ref('ALL')
const expandedChangeIds = ref([])
const changeSubmitting = ref(false)
const changeDeciding = ref(false)
const changeForm = reactive({ versionLabel: '', changeNote: '', roleCode: '' })
const changeDecideDlg = reactive({ visible: false, id: null, decision: 'APPROVE', comment: '', item: null })

const CHANGE_STATUS = {
  DRAFT: { label: '草稿', type: 'primary' },
  PENDING: { label: '待审批', type: 'warning' },
  APPROVED: { label: '已通过', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' },
  CANCELED: { label: '已撤回', type: 'info' },
}
const ROLE_FALLBACK = { ADMIN: '超级管理员', MODELER: '本体建模师', ORG_ADMIN: '组织管理员' }

function isFixChange(c) {
  return c?.changeType === 'DATA_FIX'
}
function changeStatusLabel(s) {
  return CHANGE_STATUS[s]?.label || s || '—'
}
function changeStatusType(s) {
  return CHANGE_STATUS[s]?.type || 'info'
}
function roleName(code) {
  return changeRoles.value.find((r) => r.code === code)?.name || ROLE_FALLBACK[code] || code || '—'
}

const pendingChanges = computed(() => changes.value.filter((c) => c.status === 'PENDING'))
/** 模型变更待审批（草稿 schema 发布流程：同一域仅允许一笔，互不阻塞数据修复单） */
const pendingSchemaChanges = computed(() => pendingChanges.value.filter((c) => !isFixChange(c)))
const pendingChange = computed(() => pendingSchemaChanges.value[0] || null)
/** 待审批的数据修复单 */
const pendingFixChanges = computed(() => changes.value.filter((c) => isFixChange(c) && c.status === 'PENDING'))
/** 数据修复草稿 */
const draftFixChanges = computed(() => changes.value.filter((c) => isFixChange(c) && c.status === 'DRAFT'))
const govOpenCount = computed(() => pendingChanges.value.length + draftFixChanges.value.length)
const pendingMine = computed(() => pendingChanges.value.filter((c) => c.canApprove))
const filteredChanges = computed(() =>
  changeFilter.value === 'ALL' ? changes.value : changes.value.filter((c) => c.status === changeFilter.value),
)
const canSubmitChange = computed(
  () =>
    canEdit.value &&
    viewingVersionId.value == null &&
    !pendingChange.value &&
    !!changePreview.value?.hasChanges &&
    !changeSubmitting.value,
)

async function loadChangeData() {
  if (!domainId.value) {
    changes.value = []
    changePreview.value = null
    return
  }
  try {
    const did = domainId.value
    const serial = requestNo
    const [list, prev] = await Promise.all([getOntChanges(did), getOntChangePreview(did)])
    if (serial !== requestNo || domainId.value !== did) return
    changes.value = list || []
    changePreview.value = prev || null
  } catch (e) {
    // 拦截器已提示
  }
}

async function loadChangeRoles() {
  if (changeRoles.value.length) return
  try {
    changeRoles.value = (await getOntChangeRoles()) || []
  } catch (e) {
    changeRoles.value = []
  }
  if (!changeForm.roleCode || !changeRoles.value.some((r) => r.code === changeForm.roleCode)) {
    const admin = changeRoles.value.find((r) => r.code === 'ADMIN')
    changeForm.roleCode = admin?.code || changeRoles.value[0]?.code || ''
  }
}

function syncSuggestedLabel() {
  changeForm.versionLabel = changePreview.value?.nextVersionLabel || ''
}

async function openGovernanceDrawer() {
  versionDrawerVisible.value = true
  drawerTab.value = 'changes'
  changeFilter.value = 'ALL'
  await Promise.all([loadVersions(), loadChangeData(), loadChangeRoles()])
  syncSuggestedLabel()
}

async function refreshGovernance() {
  await Promise.all([loadVersions(), loadChangeData(), loadChangeRoles()])
  syncSuggestedLabel()
}

async function submitChangeRequest() {
  if (!canSubmitChange.value) return
  if (!changeForm.roleCode) return ElMessage.warning('请选择审批角色')
  changeSubmitting.value = true
  try {
    const c = await submitOntChange({
      domainId: domainId.value,
      versionLabel: changeForm.versionLabel.trim(),
      changeNote: changeForm.changeNote.trim(),
      roleCode: changeForm.roleCode,
    })
    ElMessage.success(`变更申请已提交（${c.versionLabel}），等待「${roleName(c.roleCode)}」审批`)
    changeForm.changeNote = ''
    await loadChangeData()
    drawerTab.value = 'records'
  } catch (e) {
    // 拦截器已提示
  } finally {
    changeSubmitting.value = false
  }
}

function openChangeDecide(c, decision) {
  changeDecideDlg.id = c.id
  changeDecideDlg.decision = decision
  changeDecideDlg.comment = ''
  changeDecideDlg.item = c
  changeDecideDlg.visible = true
}

async function submitChangeDecision() {
  const dlg = changeDecideDlg
  if (dlg.decision === 'REJECT' && !dlg.comment.trim()) {
    return ElMessage.warning('驳回时请填写审批意见')
  }
  changeDeciding.value = true
  try {
    const res = await decideOntChange(dlg.id, { decision: dlg.decision, comment: dlg.comment.trim() })
    const fix = isFixChange(dlg.item)
    if (dlg.decision === 'APPROVE') {
      ElMessage.success(
        fix ? `已通过数据修复单 #${res.id}，修复已应用并重跑审查规则` : `已通过并发布 ${res.versionTag}（变更单 #${res.id}）`,
      )
      dlg.visible = false
      await loadVersions()
      await loadChangeData()
      await loadAll()
      syncSuggestedLabel()
    } else {
      ElMessage.success(fix ? '数据修复申请已驳回' : '变更申请已驳回，草稿保留')
      dlg.visible = false
      await loadChangeData()
      syncSuggestedLabel()
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    changeDeciding.value = false
  }
}

async function cancelChangeRequest(c) {
  const fix = isFixChange(c)
  try {
    await ElMessageBox.confirm(
      fix
        ? `撤回数据修复申请 #${c.id}？撤回后该修复不会生效，异常保持不变。`
        : `撤回变更申请「${c.versionLabel}」？撤回后草稿保持不变，可修改后重新提交。`,
      fix ? '撤回数据修复申请' : '撤回变更申请',
      { type: 'warning', confirmButtonText: '撤回', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  try {
    await cancelOntChange(c.id)
    ElMessage.success(fix ? '已撤回数据修复申请' : '已撤回变更申请')
    await loadChangeData()
    syncSuggestedLabel()
  } catch (e) {
    // 拦截器已提示
  }
}

// ==================== 采纳为修复建议 · 变更草稿 ====================

const fixAdopt = reactive({
  visible: false,
  draft: null,
  seed: null,
  answer: '',
  agent: null,
  conversationId: null,
})

/** 解读抽屉点「采纳为修复建议」：打开对话框，由对话框调用接口生成/刷新草稿 */
function onAdoptFromDrawer(payload) {
  if (!canEdit.value) return ElMessage.warning('当前账号没有本体编辑权限，无法采纳修复建议')
  fixAdopt.draft = null
  fixAdopt.seed = payload.seed || explainSeed.value
  fixAdopt.answer = payload.answer || ''
  fixAdopt.agent = payload.agent || explainAgent.value
  fixAdopt.conversationId = payload.conversationId || null
  loadChangeRoles()
  fixAdopt.visible = true
}

/** 从变更与发布列表编辑已有修复草稿 */
function onEditFixDraft(c) {
  fixAdopt.draft = c
  fixAdopt.seed = null
  fixAdopt.answer = ''
  fixAdopt.agent = null
  fixAdopt.conversationId = null
  loadChangeRoles()
  fixAdopt.visible = true
}

async function refreshGovChanges() {
  if (!domainId.value) return
  try {
    changes.value = (await getOntChanges(domainId.value)) || []
  } catch (e) {
    // 拦截器已提示
  }
}

async function onFixCreated() {
  await refreshGovChanges()
}

async function onFixSaved() {
  await refreshGovChanges()
}

async function onFixDiscarded() {
  await refreshGovChanges()
}

async function onFixSubmitted() {
  explainOpen.value = false
  await openGovernanceDrawer()
  drawerTab.value = 'records'
  changeFilter.value = 'ALL'
}

async function discardFixDraft(c) {
  try {
    await ElMessageBox.confirm(
      `丢弃修复草稿 #${c.id}？丢弃后不会进入审批，之后可重新采纳生成。`,
      '丢弃修复草稿',
      { type: 'warning', confirmButtonText: '丢弃', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  try {
    await discardOntFixDraft(c.id)
    ElMessage.success('修复草稿已丢弃')
    await refreshGovChanges()
  } catch (e) {
    // 拦截器已提示
  }
}

/** 一键重提已驳回 / 已撤回的修复单：克隆冻结修复内容并直接进入审批 */
async function resubmitFix(c) {
  try {
    await ElMessageBox.confirm(
      `一键重提修复单 #${c.id}？将按原冻结修复内容生成新申请并直接提交「${roleName(c.roleCode)}」审批；当前实例值会重新核对，不生效前数据不变。`,
      '一键重提数据修复',
      { type: 'warning', confirmButtonText: '重提并提交', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  try {
    const res = await resubmitOntFixDraft(c.id)
    ElMessage.success(`已重提修复单 #${res.id}，等待「${roleName(res.roleCode)}」审批`)
    await loadChangeData()
    drawerTab.value = 'records'
    changeFilter.value = 'ALL'
  } catch (e) {
    // 拦截器已提示
  }
}

function toggleChangeExpand(id) {
  const i = expandedChangeIds.value.indexOf(id)
  if (i >= 0) expandedChangeIds.value.splice(i, 1)
  else expandedChangeIds.value.push(id)
}

async function openVersionDetail(v) {
  try {
    const d = await getVersionDetail(v.id)
    versionDetailDlg.data = d
    versionDetailDlg.visible = true
  } catch (e) {
    // 拦截器已提示
  }
}

async function init() {
  try {
    domains.value = await getDomains()
  } catch (e) {
    return
  }
  if (domains.value.length) {
    if (domainId.value && domains.value.some((d) => d.id === domainId.value)) {
      await loadVersions()
      await loadAll()
    } else {
      domainId.value = domains.value.find(d => d.code === route.query.domain)?.id || domains.value[0].id
    }
  } else {
    domainId.value = null
  }
}

watch(domainId, async (v) => {
  viewingVersionId.value = null
  versions.value = []
  changes.value = []
  changePreview.value = null
  resetWorkspace()
  if (!v) return
  nextTick(() => nsTreeRef.value?.setCurrentKey(v))
  await Promise.all([loadVersions(), loadAll()])
})

defineExpose({ loadAll, locateInstance, selectDefinition, showLinks })

onMounted(() => {
  init()
  applyFocus()
  window.addEventListener('keydown', onFocusKeydown)
})
// 开启页面缓存时，失活期间不响应 Esc 退出专注模式
onActivated(() => window.addEventListener('keydown', onFocusKeydown))
onDeactivated(() => window.removeEventListener('keydown', onFocusKeydown))
onBeforeUnmount(() => {
  clearTimeout(focusTimer)
  window.removeEventListener('keydown', onFocusKeydown)
  clearSelection()
})

// ==================== 域 ====================

const domainDlg = reactive({
  visible: false,
  editingId: null,
  form: { code: '', name: '', description: '', parentId: null, namespaceType: 'DOMAIN', sortNo: 0 },
})

function openDomainDialog() {
  domainDlg.editingId = null
  domainDlg.form = {
    code: '',
    name: '',
    description: '',
    parentId: currentDomain.value?.id ?? null,
    namespaceType: currentDomain.value ? 'DOMAIN' : 'ROOT',
    sortNo: 0,
  }
  domainDlg.visible = true
}

function openEditDomainDialog() {
  const d = currentDomain.value
  if (!d) return
  domainDlg.editingId = d.id
  domainDlg.form = {
    code: d.code,
    name: d.name,
    description: d.description || '',
    parentId: d.parentId ?? null,
    namespaceType: d.namespaceType || 'DOMAIN',
    sortNo: d.sortNo || 0,
  }
  domainDlg.visible = true
}

async function submitDomain() {
  const f = domainDlg.form
  if (!f.code.trim() || !f.name.trim()) return ElMessage.warning('编码和名称必填')
  try {
    if (domainDlg.editingId) {
      await updateDomain(domainDlg.editingId, {
        name: f.name.trim(),
        description: f.description,
        parentId: f.parentId ?? null,
        namespaceType: f.namespaceType,
        sortNo: f.sortNo || 0,
      })
      ElMessage.success('域已更新')
    } else {
      const d = await createDomain({
        code: f.code.trim(),
        name: f.name.trim(),
        description: f.description,
        parentId: f.parentId ?? null,
        namespaceType: f.namespaceType,
        sortNo: f.sortNo || 0,
      })
      domainId.value = d.id
      ElMessage.success('域已创建')
    }
    domainDlg.visible = false
    domains.value = await getDomains()
    nextTick(() => nsTreeRef.value?.setCurrentKey(domainId.value))
    if (domainDlg.editingId) await Promise.all([loadVersions(), loadAll()])
  } catch (e) {
    // ignore
  }
}

/** 可选的父域（排除自身及其后代，避免成环） */
const parentCandidates = computed(() => {
  if (!domainDlg.editingId) return domains.value
  const editing = domains.value.find((d) => d.id === domainDlg.editingId)
  const banned = new Set()
  if (editing?.path) {
    for (const d of domains.value) {
      if (d.path && d.path.startsWith(editing.path)) banned.add(d.id)
    }
  }
  return domains.value.filter((d) => !banned.has(d.id))
})

/** 父域名称（新建弹窗提示用） */
function parentNameOf(pid) {
  return domains.value.find((d) => d.id === pid)?.name || '—'
}

async function removeDomain() {
  if (!currentDomain.value) return
  const kids = childDomains.value
  const extra = kids.length ? `，以及其下 ${kids.length} 个子域` : ''
  try {
    await ElMessageBox.confirm(
      `删除域「${currentDomain.value.name}」会清空其下所有类型、实例、关系和图数据${extra}，确定？`,
      '删除域',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deleteDomain(currentDomain.value.id)
  ElMessage.success('已删除')
  domains.value = await getDomains()
  if (domains.value.length) {
    domainId.value = domains.value[0].id
  } else {
    domainId.value = null
  }
}

// ==================== 类型和属性定义 ====================

async function definitionSaved({ kind, id, domainId: savedDomain }) {
  if (savedDomain === domainId.value && await loadAll()) {
    selectDefinition(kind === 'property' ? 'object' : kind, id)
  }
}

async function removeDefinition(kind, item) {
  if (!canModel.value) return
  const label = { object: '对象类型', relation: '关系类型', property: '属性' }[kind]
  const did = domainId.value
  const owner = selectedObject.value
  const edgeCount = kind === 'relation' ? edges.value.filter(e => e.relationTypeId === item.id).length : 0
  const message = edgeCount ? `删除「${item.name}」会一并删除 ${edgeCount} 条实例关系，删除后无法恢复。`
    : '确定删除' + label + '「' + item.name + '」？'
  try {
    await ElMessageBox.confirm(message, '删除' + label, {
      type: 'warning', confirmButtonText: edgeCount ? '确认一并删除' : '删除', cancelButtonText: '取消',
      confirmButtonClass: 'el-button--danger',
    })
    if (!canModel.value || did !== domainId.value) return
    if (kind === 'property') await deleteProperty(did, owner.id, item.code)
    else if (kind === 'object') await deleteObjectType(item.id, did)
    else await deleteRelationType(item.id, did, edgeCount)
    ElMessage.success('已删除' + label)
    await loadAll()
  } catch {
    // 取消或服务端返回引用提示时，保留原选择。
  }
}

// ==================== 实例 ====================

const instDlg = reactive({ visible: false, editingId: null, form: { objectTypeId: null, name: '', propsRows: [] } })

const instanceFormType = computed(() => objectTypes.value.find(t => t.id === instDlg.form.objectTypeId))
const manualProperties = computed(() => instanceFormType.value?.properties?.filter(p => p.source === 'NATIVE') || [])

/** 图谱节点用 props，实例接口返回 propsJson，统一取值 */
function nodeProps(o) {
  return o?.props ?? o?.propsJson ?? '{}'
}

function parsedProps(props) {
  try {
    return JSON.parse(props || '{}')
  } catch (e) {
    return {}
  }
}

function openInstDialog(node) {
  if (!objectTypes.value.length) return ElMessage.warning('请先创建对象类型')
  instDlg.editingId = node?.id || null
  const objectTypeId = node?.typeId ?? node?.objectTypeId ?? objectTypes.value[0].id
  const type = objectTypes.value.find(t => t.id === objectTypeId)
  const values = parsedProps(nodeProps(node))
  instDlg.form = { objectTypeId, name: node?.name || '', values, propsRows: extraRows(type, values) }
  if (!node && !manualProperties.value.length) addPropRow()
  instDlg.visible = true
}

function addPropRow() {
  instDlg.form.propsRows.push({ key: '', value: '' })
}

function removePropRow(idx) {
  instDlg.form.propsRows.splice(idx, 1)
}

async function submitInst() {
  const f = instDlg.form
  if (!f.objectTypeId) return ElMessage.warning('请选择对象类型')
  if (!f.name.trim()) return ElMessage.warning('名称必填')
  let props
  try {
    props = instanceValues(instanceFormType.value, f.values, f.propsRows)
  } catch (e) {
    return ElMessage.warning(e.message)
  }
  try {
    if (instDlg.editingId) {
      await updateInstance(instDlg.editingId, { name: f.name.trim(), props })
      ElMessage.success('已更新')
    } else {
      await createInstance({
        domainId: domainId.value,
        objectTypeId: f.objectTypeId,
        name: f.name.trim(),
        props,
      })
      ElMessage.success('实例已创建')
    }
    instDlg.visible = false
    await loadAll()
  } catch (e) {
    // ignore
  }
}

async function removeInstance(node) {
  try {
    await ElMessageBox.confirm(`删除实例「${node.name}」及其关联关系？`, '删除', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await deleteInstance(node.id)
    ElMessage.success('已删除')
    await loadAll()
  } catch (e) {
    // ignore
  }
}

// ==================== 边 ====================

const edgeDlg = reactive({ visible: false, form: { relationTypeId: null, srcInstanceId: null, dstInstanceId: null } })

const selectedRel = computed(() => relationTypes.value.find((r) => r.id === edgeDlg.form.relationTypeId))
const srcCandidates = computed(() =>
  selectedRel.value ? instances.value.filter((i) => i.objectTypeId === selectedRel.value.srcTypeId) : []
)
const dstCandidates = computed(() =>
  selectedRel.value ? instances.value.filter((i) => i.objectTypeId === selectedRel.value.dstTypeId) : []
)

function openEdgeDialog() {
  if (!relationTypes.value.length) return ElMessage.warning('请先创建关系类型')
  if (instances.value.length < 2) return ElMessage.warning('至少需要两个实例')
  edgeDlg.form = { relationTypeId: relationTypes.value[0].id, srcInstanceId: null, dstInstanceId: null }
  edgeDlg.visible = true
}

function onRelChange() {
  edgeDlg.form.srcInstanceId = null
  edgeDlg.form.dstInstanceId = null
}

async function submitEdge() {
  const f = edgeDlg.form
  if (!f.relationTypeId || !f.srcInstanceId || !f.dstInstanceId) return ElMessage.warning('请完整选择')
  try {
    await createEdge({
      domainId: domainId.value,
      relationTypeId: f.relationTypeId,
      srcInstanceId: f.srcInstanceId,
      dstInstanceId: f.dstInstanceId,
    })
    ElMessage.success('关系已创建')
    edgeDlg.visible = false
    await loadAll()
  } catch (e) {
    // ignore
  }
}

async function removeEdge(edge) {
  try {
    await ElMessageBox.confirm('删除这条关系？', '删除', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await deleteEdge(edge.id)
    ElMessage.success('已删除')
    await loadAll()
  } catch (e) {
    // ignore
  }
}

// ==================== 重建图索引 ====================

async function doReindex() {
  if (!domainId.value) return
  reindexing.value = true
  try {
    clearSelection()
    const did = domainId.value
    const vo = await reindexGraph(did)
    if (did !== domainId.value || viewingVersionId.value) return
    graphData.value = vo
    ElMessage.success('图索引已重建')
  } catch (e) {
    // ignore
  } finally {
    reindexing.value = false
  }
}

// ==================== 图谱 → 智能体解读 ====================

const EXPLAIN_AGENT_NAME = '异常解读助手'
const explainOpen = ref(false)
const explainSeed = ref(null)
const explainAgent = ref(null)
const explainLoading = ref(false)

/** 选中节点是否为异常（对象类型编码 ANOMALY 或名称为「异常」） */
function isAnomalyNode(node) {
  if (!node) return false
  const t = instanceType(node)
  const code = node.typeCode || t?.code || ''
  const name = node.typeName || t?.name || ''
  return String(code).toUpperCase() === 'ANOMALY' || name === '异常'
}

/** 解析负责解读的智能体（优先启用中的同名智能体）；denied=true 表示无权读取智能体列表 */
async function resolveExplainAgent() {
  try {
    const list = await listAgents()
    const all = Array.isArray(list) ? list : []
    explainAgent.value =
      all.find((a) => a.name === EXPLAIN_AGENT_NAME && a.status !== 0) ||
      all.find((a) => a.name === EXPLAIN_AGENT_NAME) ||
      null
    return { agent: explainAgent.value, denied: false }
  } catch (e) {
    explainAgent.value = null
    return { agent: null, denied: true }
  }
}

/** 从图谱实例打开解读抽屉：带入当前域 + 实例 id 作为种子，由后端做确定性邻域召回 */
async function openExplain(node) {
  if (!node || !domainId.value || explainLoading.value) return
  explainLoading.value = true
  try {
    const { agent, denied } = await resolveExplainAgent()
    if (!agent) {
      ElMessage.warning(
        denied
          ? '无法读取智能体列表（缺少智能体查看权限），请联系管理员授权'
          : `未找到「${EXPLAIN_AGENT_NAME}」，请确认后端已重启完成初始化，或到「智能体」页查看`,
      )
      return
    }
    if (agent.status === 0) {
      ElMessage.warning(`智能体「${EXPLAIN_AGENT_NAME}」已停用，请到「智能体」页启用后再试`)
      return
    }
    batchExplainSeeds.value = []
    explainSeed.value = {
      domainId: domainId.value,
      instanceId: node.id,
      name: node.name,
      typeName: node.typeName || instanceType(node)?.name || '实例',
      typeCode: node.typeCode || instanceType(node)?.code || '',
      isAnomaly: isAnomalyNode(node),
      props: parsedProps(nodeProps(node)),
    }
    explainOpen.value = true
  } finally {
    explainLoading.value = false
  }
}

/** 实例表多选异常 → 一次性聚合解读（后端按多 seed 合并邻域召回） */
async function openBatchExplain() {
  const rows = selectedAnomalyRows.value.filter((r) => isAnomalyNode(r))
  if (!rows.length) return ElMessage.warning('请先勾选异常实例（只有异常可勾选）')
  if (rows.length > 20) return ElMessage.warning('批量解读一次最多选择 20 条异常')
  if (!domainId.value || explainLoading.value) return
  explainLoading.value = true
  try {
    const { agent, denied } = await resolveExplainAgent()
    if (!agent) {
      ElMessage.warning(
        denied
          ? '无法读取智能体列表（缺少智能体查看权限），请联系管理员授权'
          : `未找到「${EXPLAIN_AGENT_NAME}」，请确认后端已重启完成初始化`,
      )
      return
    }
    if (agent.status === 0) {
      ElMessage.warning(`智能体「${EXPLAIN_AGENT_NAME}」已停用，请到「智能体」页启用后再试`)
      return
    }
    batchExplainSeeds.value = rows.map((r) => ({
      domainId: domainId.value,
      instanceId: r.id,
      name: r.name,
      typeName: instanceType(r)?.name || '异常',
      typeCode: instanceType(r)?.code || 'ANOMALY',
      isAnomaly: true,
      props: parsedProps(nodeProps(r)),
    }))
    explainSeed.value = null
    explainOpen.value = true
  } finally {
    explainLoading.value = false
  }
}

// ==================== 辅助 ====================

function typeName(id) {
  return objectTypes.value.find((t) => t.id === id)?.name || '-'
}

function nodeName(id) {
  return graphData.value.nodes.find((n) => String(n.id) === String(id))?.name || '-' + id
}

function instanceType(inst) {
  return objectTypes.value.find((t) => t.id === inst?.objectTypeId) || null
}

/** 实例所属对象类型的颜色（找不到时给默认蓝） */
function instanceColor(id) {
  const inst = instances.value.find((i) => String(i.id) === String(id))
  const node = graphData.value.nodes.find((n) => String(n.id) === String(id))
  return instanceType(inst)?.color || node?.color || '#4E7FFF'
}

function instanceName(id) {
  return instances.value.find((i) => String(i.id) === String(id))?.name || '#' + id
}

function relationName(id) {
  return relationTypes.value.find((r) => r.id === id)?.name || '#' + id
}

/** 实例在图中的关联关系数 */
function instanceDegree(id) {
  return graphData.value.edges.filter(
    (e) => String(e.source) === String(id) || String(e.target) === String(id),
  ).length
}

/** 定位到图谱中的节点（切回图谱视图并选中） */
function locateInstance(id) {
  onViewChange('graph')
  selectNode(String(id))
}

/** 定位到图谱中的边（切回图谱视图并选中） */
function locateEdge(id) {
  onViewChange('graph')
  selectEdge(String(id))
}

/** 表格中点击行：保持当前视图，仅同步右侧详情 */
function onInstanceRowClick(row) {
  selectNode(String(row.id))
}

function onEdgeRowClick(row) {
  selectEdge(String(row.id))
}

function hexAlpha(color, alpha) {
  if (!color || color[0] !== '#') return 'rgba(78,127,255,' + alpha + ')'
  const h = color.slice(1)
  const full = h.length === 3 ? h.split('').map((c) => c + c).join('') : h
  const r = parseInt(full.slice(0, 2), 16)
  const g = parseInt(full.slice(2, 4), 16)
  const b = parseInt(full.slice(4, 6), 16)
  return `rgba(${r},${g},${b},${alpha})`
}

function fmtVersionTime(s) {
  if (!s) return ''
  const t = String(s).replace('T', ' ')
  return t.slice(0, 16)
}
</script>

<template>
  <div class="ontology-page" :class="{ 'focus-mode': focusMode, 'table-mode': isTable, 'has-detail': showRightPanel }">
    <!-- 顶部工具栏 -->
    <div class="toolbar">
      <div class="toolbar-left">
        <div class="domain-pick" :class="{ 'focus-ring': focusKey === 'domains' }">
          <span class="domain-mark"><el-icon><Share /></el-icon></span>
          <div class="domain-pick-text">
            <span class="domain-pick-label">当前本体域
              <router-link v-if="!poc" class="poc-link" to="/ontology">采购业务建模</router-link>
            </span>
            <el-tree-select
              v-model="domainId"
              :data="domainTree"
              :props="{ label: 'name', children: 'children' }"
              node-key="id"
              check-strictly
              default-expand-all
              placeholder="选择本体域"
              class="domain-selector"
            >
              <template #default="{ data }">
                <span class="ns-option">
                  <span class="ns-option-dot" :class="nsTag(data.namespaceType)"></span>
                  <span class="ns-option-name">{{ data.name }}</span>
                  <span v-if="data.childCount" class="ns-option-sub">({{ data.childCount }})</span>
                </span>
              </template>
            </el-tree-select>
          </div>
        </div>
        <template v-if="!poc">
        <el-button v-if="canEdit" type="primary" :icon="Plus" @click="openDomainDialog">新建本体域</el-button>
        <el-button v-if="currentDomain && canModel" link title="编辑当前域" aria-label="编辑当前域" :icon="Edit" @click="openEditDomainDialog"><span class="domain-action">编辑</span></el-button>
        <el-button v-if="currentDomain && canModel" link title="删除当前域" aria-label="删除当前域" type="danger" :icon="Delete" @click="removeDomain"><span class="domain-action">删除当前域</span></el-button>
        </template>
      </div>
      <div v-if="poc" class="toolbar-right">
        <slot name="tools" :item="selectedDefinition" :node="selectedNode" />
      </div>
      <div v-else class="toolbar-right">
        <el-button :icon="Coin" @click="dsDrawerVisible = true">数据源</el-button>
        <el-button :icon="Connection" :disabled="!domainId || !!viewingVersionId" @click="mapDrawerVisible = true">SQL 映射</el-button>
        <el-button :icon="Odometer" :disabled="!domainId || !!viewingVersionId" @click="ruleDrawerVisible = true">指标规则</el-button>
        <el-button :icon="Files" :disabled="!domainId" @click="openGovernanceDrawer">
          变更与发布
          <el-badge
            :value="govOpenCount || versions.length"
            :type="govOpenCount ? 'warning' : 'primary'"
            class="ver-badge"
          />
        </el-button>
        <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
        <el-button v-if="canModel" :icon="RefreshRight" :loading="reindexing" @click="doReindex">重建图索引</el-button>
      </div>
    </div>

    <!-- 工作区 -->
    <div class="workbench" v-if="domainId">
      <div v-if="!isLinks" class="model-rail">
      <!-- 左侧：命名空间树 -->
      <aside class="panel-ns">
        <div class="panel-title-row">
          <div>
            <div class="panel-title">命名空间</div>
            <div class="panel-caption">本体域的层级结构</div>
          </div>
          <el-button v-if="!poc && canEdit" size="small" type="primary" link :icon="Plus" @click="openDomainDialog">
            新建
          </el-button>
        </div>

        <div class="ns-legend">
          <span class="ns-legend-item"><i class="ns-option-dot root"></i>命名空间根</span>
          <span class="ns-legend-item"><i class="ns-option-dot shared"></i>共享语义</span>
          <span class="ns-legend-item"><i class="ns-option-dot domain"></i>业务域</span>
        </div>

        <el-tree
          ref="nsTreeRef"
          :data="domainTree"
          :props="{ label: 'name', children: 'children' }"
          node-key="id"
          default-expand-all
          highlight-current
          :expand-on-click-node="false"
          class="ns-tree"
          @node-click="onTreeNodeClick"
        >
          <template #default="{ data }">
            <div class="ns-tree-node">
              <span class="ns-option-dot" :class="nsTag(data.namespaceType)"></span>
              <span class="ns-tree-name" :class="{ cur: data.id === domainId }">{{ data.name }}</span>
              <span v-if="data.childCount" class="ns-option-sub">({{ data.childCount }})</span>
            </div>
          </template>
        </el-tree>

        <div v-if="!poc" class="ns-tree-hint">
          点击节点切换当前本体域；本体召回会自动包含该节点下的全部子域。
        </div>
      </aside>

      <!-- 左侧：类型定义 -->
      <aside class="panel-left">
        <div class="panel-title-row">
          <div>
            <div class="panel-title">模型定义</div>
            <div class="panel-caption">对象类型与关系约束</div>
          </div>
          <span class="panel-total">{{ objectTypes.length + relationTypes.length }}</span>
        </div>

        <div class="panel-section sec-types" :class="{ 'focus-ring': focusKey === 'types' }">
          <div class="panel-head">
            <span class="panel-head-left"><span class="head-dot type"></span>对象类型</span>
            <el-button v-if="canModel" size="small" type="primary" link :icon="Plus" aria-label="新增对象类型" @click="definitionDialog.open('object')">新增</el-button>
          </div>
          <div v-if="!objectTypes.length" class="panel-empty">暂无对象类型</div>
          <div class="type-item" v-for="t in objectTypes" :key="t.id" :class="{ picked: selectedObject?.id === t.id }">
            <button class="type-select" type="button" :aria-pressed="selectedObject?.id === t.id"
              :title="t.name + ' · ' + t.code" @click="selectDefinition('object', t.id)">
              <span class="type-badge" :style="{ background: hexAlpha(t.color, 0.14), color: t.color }">
                <span class="dot" :style="{ background: t.color }"></span>
              </span>
              <span class="type-info">
                <span class="type-name">{{ t.name }}</span>
                <span class="type-code">{{ t.code }}</span>
              </span>
              <span v-if="!viewingVersionId" class="type-count" title="实例数">{{ typeCounts[t.id] || 0 }}</span>
            </button>
            <button v-if="canModel" type="button" class="del" :aria-label="'删除对象类型 ' + t.name"
              @click.stop="removeDefinition('object', t)"><el-icon><Delete /></el-icon></button>
          </div>
        </div>

        <div class="panel-section sec-relations" :class="{ 'focus-ring': focusKey === 'relations' }">
          <div class="panel-head">
            <span class="panel-head-left"><span class="head-dot rel"></span>关系类型</span>
            <el-button v-if="canModel" size="small" type="primary" link :icon="Plus" aria-label="新增关系类型" @click="definitionDialog.open('relation')">新增</el-button>
          </div>
          <div v-if="!relationTypes.length" class="panel-empty">暂无关系类型</div>
          <div class="rel-item" v-for="r in relationTypes" :key="r.id" :class="{ picked: selectedRelation?.id === r.id }">
            <button type="button" class="rel-select" :aria-pressed="selectedRelation?.id === r.id"
              :title="r.name + ' · ' + r.code" @click="selectDefinition('relation', r.id)">
              <span class="rel-line">{{ r.name }}</span>
              <span class="rel-constraint">
                <span>{{ typeName(r.srcTypeId) }}</span>
                <el-icon><Right /></el-icon>
                <span>{{ typeName(r.dstTypeId) }}</span>
              </span>
            </button>
            <button v-if="canModel" type="button" class="del" :aria-label="'删除关系类型 ' + r.name"
              @click.stop="removeDefinition('relation', r)"><el-icon><Delete /></el-icon></button>
          </div>
        </div>
      </aside>

      </div>

      <!-- 中间：图画布 -->
      <section class="canvas-wrap" :class="{ 'focus-ring': focusKey === 'instances' || focusKey === 'edges' }">
        <div class="canvas-head">
          <div class="canvas-domain">
            <span class="cd-mark"><el-icon><Compass /></el-icon></span>
            <div class="cd-text">
              <div class="cd-crumb" v-if="domainAncestors.length > 1">
                <span class="crumb-label">命名空间路径</span>
                <template v-for="(a, i) in domainAncestors" :key="a.id">
                  <span class="crumb-sep" v-if="i > 0">/</span>
                  <span class="crumb-item" :class="{ cur: a.id === domainId }">{{ a.name }}</span>
                </template>
              </div>
              <div class="cd-name">
                {{ currentDomain?.name || '本体域' }}
                <span class="cd-meta-inline">
                  {{ [currentDomain?.code, nsLabel(currentDomain?.namespaceType), childDomains.length ? `含 ${childDomains.length} 个子域` : ''].filter(Boolean).join(' · ') }}
                </span>
              </div>
              <div class="cd-desc" :title="currentDomain?.description">{{ currentDomain?.description || '拖拽旋转 · 滚轮缩放 · 悬停高亮 · 点击节点或关系查看详情' }}</div>
            </div>
          </div>
          <div class="canvas-stats">
            <el-select
              v-if="!poc" :model-value="viewingVersionId ?? 0"
              placeholder="草稿"
              size="small"
              style="width: 132px"
              @change="switchVersion"
            >
              <el-option :value="0" label="草稿（当前）" />
              <el-option
                v-for="v in versions"
                :key="v.id"
                :value="v.id"
                :label="`${v.versionTag} · ${v.status === 'PUBLISHED' ? '已发布' : v.status === 'ARCHIVED' ? '已归档' : '草稿'}`"
              />
            </el-select>
            <span class="cs-stat"><b>{{ objectTypes.length }}</b> 类型</span>
            <span class="cs-stat"><b>{{ relationTypes.length }}</b> 关系</span>
            <span v-if="viewingVersionId" class="readonly-state">历史版本 · 只读</span>
            <span v-else class="cs-stat"><b>{{ instances.length }}</b> 实例</span>
            <span v-if="!viewingVersionId" class="cs-stat"><b>{{ edges.length }}</b> 边</span>
          </div>
        </div>
        <div class="canvas-bar">
          <div class="view-switch" role="tablist" aria-label="画布视图">
            <button
              v-for="v in NAME_VIEWS"
              :key="v.key"
              type="button"
              role="tab" :aria-selected="viewMode === v.key"
              :disabled="!!viewingVersionId && v.key !== 'schema'"
              :title="viewingVersionId && v.key !== 'schema' ? '历史版本仅保留模型定义' : v.label"
              class="view-btn"
              :class="{ on: viewMode === v.key }"
              @click="onViewChange(v.key)"
            >
              <el-icon><component :is="v.icon" /></el-icon>
              <span>{{ v.label }}</span>
            </button>
          </div>
          <div class="canvas-bar-right">
            <el-button
              v-if="!poc && viewMode === 'instances'"
              size="small"
              type="primary"
              plain
              :icon="ChatDotRound"
              :disabled="!selectedAnomalyRows.length"
              :loading="explainLoading"
              @click="openBatchExplain"
            >批量解读异常{{ selectedAnomalyRows.length ? ` (${selectedAnomalyRows.length})` : '' }}</el-button>
            <el-tag v-if="isTable && tableType" closable @close="tableType = null">{{ tableType.name }}</el-tag>
            <el-input
              v-if="isTable"
              v-model="tableKeyword"
              size="small"
              clearable
              :prefix-icon="Search"
              :placeholder="viewMode === 'instances' ? '搜索实例 / 类型 / 属性' : '搜索关系 / 端点实例'"
              class="table-search"
            />
            <el-tooltip content="收起工具栏与两侧面板，画布全屏；按 Esc 退出" placement="bottom" :show-after="250">
              <el-button
                size="small"
                :type="focusMode ? 'primary' : 'default'"
                :icon="FullScreen"
                @click="toggleFocus"
              >
                {{ focusMode ? '退出专注' : '专注模式' }}
              </el-button>
            </el-tooltip>
            <span v-if="focusMode" class="focus-hint"><kbd>Esc</kbd> 退出</span>
          </div>
        </div>
        <div class="canvas-body">
          <slot v-if="isLinks" name="associations" :item="selectedObject" :focus="focusMode" />
          <template v-else-if="!isTable">
            <OntologyGraph3D
              :key="[domainId, viewingVersionId, viewMode].join('-')"
              :schema="isSchema" :keep-context="!!poc && isSchema"
              :graph="isSchema ? typeGraph : graphData"
              :selected-node-id="isSchema ? selectedObject?.id : selectedNode?.id"
              :selected-edge-id="isSchema ? selectedRelation?.id : selectedEdge?.id"
              @select-node="isSchema ? selectDefinition('object', $event) : selectNode($event)"
              @select-edge="isSchema ? selectDefinition('relation', $event) : selectEdge($event)"
              @clear="clearSelection"
            />
            <div class="canvas-tools" v-if="!poc && canModel && !isSchema">
              <el-button size="small" type="primary" :icon="Plus" @click="openInstDialog()">实例</el-button>
              <el-button size="small" type="success" :icon="Link" @click="openEdgeDialog">关系</el-button>
            </div>
            <div class="canvas-tools" v-if="canModel && isSchema && objectTypes.length">
              <el-button size="small" type="primary" :icon="Plus" @click="definitionDialog.open('object')">对象类型</el-button>
              <el-button size="small" type="success" :icon="Link" @click="definitionDialog.open('relation', null, selectedObject?.id)">关系类型</el-button>
            </div>
            <div v-if="!loading && (isSchema ? !objectTypes.length : !graphData.nodes.length)" class="canvas-empty">
              <div class="empty-card">
                <span class="empty-icon"><el-icon><Box v-if="isSchema" /><Share v-else /></el-icon></span>
                <div class="empty-title">{{ isSchema ? '当前域还没有对象类型' : '图中还没有实例' }}</div>
                <template v-if="canModel">
                  <div class="empty-desc">{{ isSchema ? '先定义一个业务对象，再添加属性和关联关系。' : '可以通过映射接入数据。' }}</div>
                  <el-button v-if="isSchema || !objectTypes.length" size="small" type="primary" :icon="Plus"
                    @click="definitionDialog.open('object')">新建对象类型</el-button>
                  <el-button v-else size="small" type="primary" @click="onViewChange('schema')">查看类型图</el-button>
                </template>
              </div>
            </div>
          </template>

          <!-- 视图：实例表 -->
          <div v-else-if="viewMode === 'instances'" class="view-panel">
            <el-table
              :data="filteredInstances"
              size="small"
              height="100%"
              :row-key="(row) => row.id"
              :row-class-name="({ row }) => (String(selectedNode?.id) === String(row.id) ? 'is-picked' : '')"
              @row-click="onInstanceRowClick"
              @selection-change="(rows) => (selectedAnomalyRows = rows)"
            >
              <el-table-column v-if="!poc" type="selection" width="42" :selectable="(row) => isAnomalyNode(row)" />
              <el-table-column label="实例" min-width="140">
                <template #default="{ row }">
                  <div class="tv-name-cell">
                    <span class="tv-dot" :style="{ background: instanceColor(row.id) }"></span>
                    <span class="tv-name">{{ row.name }}</span>
                    <span class="tv-id">#{{ row.id }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="类型" width="84">
                <template #default="{ row }">
                  <span class="tv-type-plain">{{ instanceType(row)?.name || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="属性" min-width="130">
                <template #default="{ row }">
                  <div class="tv-props" v-if="Object.keys(parsedProps(nodeProps(row))).length">
                    <span class="tv-prop-chip" v-for="(v, k) in parsedProps(nodeProps(row))" :key="k" :title="k + '：' + v">
                      <i>{{ k }}</i>{{ v }}
                    </span>
                  </div>
                  <span v-else class="tv-muted">—</span>
                </template>
              </el-table-column>
              <el-table-column label="关系" width="46" align="center">
                <template #default="{ row }">
                  <span class="tv-deg">{{ instanceDegree(row.id) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" :width="poc ? 78 : 178" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" size="small" :icon="Aim" @click.stop="locateInstance(row.id)">定位</el-button>
                  <template v-if="!poc && canEdit">
                    <el-button link size="small" :icon="Edit" @click.stop="openInstDialog(row)">编辑</el-button>
                    <el-button link type="danger" size="small" :icon="Delete" @click.stop="removeInstance(row)">删除</el-button>
                  </template>
                </template>
              </el-table-column>
              <template #empty>
                <div class="tv-empty">{{ tableKeyword.trim() ? '没有匹配的实例' : poc ? '还没有实例，请配置数据映射' : '还没有实例，可切回「实例图」视图在左下角新建' }}</div>
              </template>
            </el-table>
          </div>

          <!-- 视图：关系表 -->
          <div v-else class="view-panel">
            <el-table
              :data="filteredEdges"
              size="small"
              height="100%"
              :row-class-name="({ row }) => (String(selectedEdge?.id) === String(row.id) ? 'is-picked' : '')"
              @row-click="onEdgeRowClick"
            >
              <el-table-column label="关系" width="130">
                <template #default="{ row }">
                  <div class="tv-name-cell">
                    <span class="tv-dot" style="background: #06b6d4"></span>
                    <span class="tv-name">{{ relationName(row.relationTypeId) }}</span>
                    <span class="tv-id">#{{ row.id }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="源实例" min-width="120">
                <template #default="{ row }">
                  <button type="button" class="tv-endpoint" :title="instanceName(row.srcInstanceId)" @click.stop="selectNode(String(row.srcInstanceId))">
                    <span class="tv-ep-dot" :style="{ background: instanceColor(row.srcInstanceId) }"></span>
                    <span class="tv-ep-name">{{ instanceName(row.srcInstanceId) }}</span>
                  </button>
                </template>
              </el-table-column>
              <el-table-column width="34" align="center">
                <template #default>
                  <el-icon class="tv-arrow"><Right /></el-icon>
                </template>
              </el-table-column>
              <el-table-column label="目标实例" min-width="120">
                <template #default="{ row }">
                  <button type="button" class="tv-endpoint" :title="instanceName(row.dstInstanceId)" @click.stop="selectNode(String(row.dstInstanceId))">
                    <span class="tv-ep-dot" :style="{ background: instanceColor(row.dstInstanceId) }"></span>
                    <span class="tv-ep-name">{{ instanceName(row.dstInstanceId) }}</span>
                  </button>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="118" fixed="right">
                <template #default="{ row }">
                  <el-button link type="primary" size="small" :icon="Aim" @click.stop="locateEdge(row.id)">定位</el-button>
                  <el-button v-if="!poc && canEdit" link type="danger" size="small" :icon="Delete" @click.stop="removeEdge(row)">删除</el-button>
                </template>
              </el-table-column>
              <template #empty>
                <div class="tv-empty">{{ tableKeyword.trim() ? '没有匹配的关系' : '还没有关系边' }}</div>
              </template>
            </el-table>
          </div>
        </div>
      </section>

      <!-- 右侧：属性面板（专注模式下仅选中节点/关系时以浮层出现） -->
      <aside class="panel-right" v-if="!isLinks && showRightPanel" :key="selection.kind + selection.id">
        <OntologyDefinitionPanel v-if="selectedDefinition"
          :object="selectedObject" :relation="selectedRelation" :types="objectTypes" :relations="relationTypes"
          :editable="canModel" :version="versionTag"
          :count="selectedObject ? typeCounts[selectedObject.id] || 0 : edges.filter(e => e.relationTypeId === selectedRelation.id).length"
          @edit="definitionDialog.open(selection.kind, selectedDefinition)"
          @add-property="definitionDialog.open('property', null, selectedObject.id)"
          @edit-property="definitionDialog.open('property', $event, selectedObject.id)"
          @delete-property="removeDefinition('property', $event)"
          @add-relation="definitionDialog.open('relation', null, selectedObject.id)"
          @select-object="selectDefinition('object', $event)" @select-relation="selectDefinition('relation', $event)"
          @instances="showInstances" @close="clearSelection"
        >
          <slot name="definition" :item="selectedDefinition" />
          <template v-if="poc" #property="{ property }">
            <slot name="field" :item="selectedObject" :property="property" />
          </template>
        </OntologyDefinitionPanel>
        <template v-else-if="selectedNode">
          <div class="prop-head">
            <span class="prop-avatar" :style="{ background: hexAlpha(selectedNode.color, 0.16), color: selectedNode.color }">
              <el-icon><Box /></el-icon>
            </span>
            <div class="prop-head-text">
              <div class="prop-name">{{ selectedNode.name }}</div>
              <div class="prop-tags">
                <span class="prop-id">{{ selectedNode.typeName }} · 实例 #{{ selectedNode.id }}</span>
              </div>
            </div>
            <el-icon class="prop-close" @click="clearSelection"><Close /></el-icon>
          </div>
          <slot v-if="poc" name="instance" :node="selectedNode" />
          <div v-else class="ask-agent">
            <el-button
              type="primary"
              class="ask-agent-btn"
              :icon="ChatDotRound"
              :loading="explainLoading"
              @click="openExplain(selectedNode)"
            >
              {{ isAnomalyNode(selectedNode) ? '让智能体解读这条异常' : '问智能体' }}
            </el-button>
            <div class="ask-agent-hint">
              {{
                isAnomalyNode(selectedNode)
                  ? '自动带入该异常及关联的条款、合同、制度依据，只读解读'
                  : '自动带入该实例及其关联关系作为上下文'
              }}
            </div>
          </div>
          <div class="prop-section-title">属性
            <el-button link type="primary" size="small" @click="selectDefinition('object', selectedNode.typeId)">查看类型</el-button>
          </div>
          <template v-if="nodeRows.length">
            <div class="prop-row" v-for="row in nodeRows" :key="row.key">
              <span class="prop-k" :title="row.key">{{ row.name }}</span>
              <slot name="value" :node="selectedNode" :row="row">
                <span class="prop-v" :class="{ missing: row.missing }">{{ row.value }}</span>
              </slot>
            </div>
          </template>
          <div v-else class="prop-empty">暂无属性</div>
          <div class="prop-section-title">关联关系 <span class="prop-id">({{ nodeEdges.length }})</span></div>
          <template v-if="nodeEdges.length">
            <div class="edge-item" v-for="e in nodeEdges" :key="e.id" @click="selectEdge(String(e.id))">
              <span class="edge-rel">{{ e.relationName }}</span>
              <span class="edge-dir">{{ isOut(e, selectedNode.id) ? '→' : '←' }} {{ otherNode(e, selectedNode.id) }}</span>
            </div>
          </template>
          <div v-else class="prop-empty">暂无关联关系</div>
          <div class="prop-actions" v-if="!poc && canEdit">
            <el-button size="small" :icon="Edit" @click="openInstDialog(selectedNode)">编辑</el-button>
            <el-button size="small" type="danger" :icon="Delete" @click="removeInstance(selectedNode)">删除</el-button>
          </div>
        </template>

        <template v-else-if="selectedEdge">
          <div class="prop-head">
            <span class="prop-avatar edge"><el-icon><Link /></el-icon></span>
            <div class="prop-head-text">
              <div class="prop-name">{{ selectedEdge.relationName }}</div>
              <div class="prop-tags">
                <span class="prop-id">实例关系 · #{{ selectedEdge.id }}</span>
              </div>
            </div>
            <el-icon class="prop-close" @click="clearSelection"><Close /></el-icon>
          </div>
          <div class="prop-section-title">连接
            <el-button link type="primary" size="small" @click="selectDefinition('relation', selectedEdge.relationTypeId)">查看关系类型</el-button>
          </div>
          <div class="rel-endpoint" @click="selectNode(String(selectedEdge.source))">
            <span class="ep-label">源</span>
            <span class="ep-name">{{ nodeName(selectedEdge.source) }}</span>
            <el-icon><ArrowRight /></el-icon>
          </div>
          <div class="rel-endpoint" @click="selectNode(String(selectedEdge.target))">
            <span class="ep-label">目标</span>
            <span class="ep-name">{{ nodeName(selectedEdge.target) }}</span>
          </div>
          <div class="prop-actions" v-if="!poc && canEdit">
            <el-button size="small" type="danger" :icon="Delete" @click="removeEdge(selectedEdge)">删除关系</el-button>
          </div>
        </template>

      </aside>
    </div>

    <el-empty v-else description="还没有域，先新建一个本体域" />

    <!-- 弹窗：新建 / 编辑域 -->
    <el-dialog
      v-model="domainDlg.visible"
      :title="domainDlg.editingId ? '编辑本体域' : '新建本体域'"
      width="520px"
      destroy-on-close
    >
      <el-alert type="info" :closable="false" class="ns-dialog-tip">
        <template #title>
          <div class="ns-tip-text">
            <div><b>本体域</b>就是命名空间树上的一个节点。顶层节点是<b>命名空间根</b>，其下可建<b>共享语义</b>层和<b>业务域</b>。</div>
            <div class="ns-tip-sub">
              智能体绑定某个域时，本体召回会<b>自动包含该节点及其全部子域</b>的实例。
              {{ domainDlg.editingId ? '' : '新建时可选择挂在哪个节点下——不选父节点即建为顶层命名空间根。' }}
            </div>
          </div>
        </template>
      </el-alert>
      <el-form label-width="88px">
        <el-form-item label="编码" required v-if="!domainDlg.editingId">
          <el-input v-model="domainDlg.form.code" placeholder="如：dt-risk" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="domainDlg.form.name" placeholder="如：企业风险管理" />
        </el-form-item>
        <el-form-item label="上级节点">
          <el-tree-select
            v-model="domainDlg.form.parentId"
            :data="parentCandidates"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            clearable
            placeholder="不选则为顶层命名空间根"
            style="width: 100%"
          >
            <template #default="{ data }">
              <span class="ns-option">
                <span class="ns-option-dot" :class="nsTag(data.namespaceType)"></span>
                <span class="ns-option-name">{{ data.name }}</span>
              </span>
            </template>
          </el-tree-select>
          <div class="tool-form-hint">
            {{ domainDlg.form.parentId ? `将挂在「${parentNameOf(domainDlg.form.parentId)}」之下` : '将建为顶层命名空间根节点' }}
          </div>
        </el-form-item>
        <el-form-item label="节点类型">
          <el-radio-group v-model="domainDlg.form.namespaceType" size="small">
            <el-radio-button value="ROOT">命名空间根</el-radio-button>
            <el-radio-button value="SHARED">共享语义</el-radio-button>
            <el-radio-button value="DOMAIN">业务域</el-radio-button>
          </el-radio-group>
          <div class="tool-form-hint">仅用于树上的标识与配色，不影响召回范围</div>
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="domainDlg.form.sortNo" :min="0" :max="9999" controls-position="right" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="domainDlg.form.description" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="domainDlg.visible = false">取消</el-button>
        <el-button type="primary" @click="submitDomain">{{ domainDlg.editingId ? '保存' : '创建' }}</el-button>
      </template>
    </el-dialog>

    <!-- 弹窗：变更审批决定 -->
    <el-dialog
      v-model="changeDecideDlg.visible"
      :title="
        changeDecideDlg.decision === 'APPROVE'
          ? (isFixChange(changeDecideDlg.item) ? '通过数据修复申请' : '通过变更申请并发布')
          : (isFixChange(changeDecideDlg.item) ? '驳回数据修复申请' : '驳回变更申请')
      "
      width="520px"
      destroy-on-close
    >
      <template v-if="changeDecideDlg.item">
        <div class="dec-card">
          <div class="dec-line">
            <span class="chg-tag" :class="{ fix: isFixChange(changeDecideDlg.item) }">
              {{ isFixChange(changeDecideDlg.item) ? '数据修复 #' + changeDecideDlg.item.id : changeDecideDlg.item.versionLabel }}
            </span>
            <span class="dec-summary">{{ changeDecideDlg.item.summary }}</span>
          </div>
          <div class="dec-meta">
            {{ changeDecideDlg.item.status === 'DRAFT' ? '创建人' : '提交人' }} {{ changeDecideDlg.item.submitterName || '—' }}
            <template v-if="changeDecideDlg.item.roleCode"> · 审批角色「{{ roleName(changeDecideDlg.item.roleCode) }}」</template>
          </div>
          <div v-if="changeDecideDlg.item.sourceInstanceName" class="dec-meta">
            来源异常「{{ changeDecideDlg.item.sourceInstanceName }}」
            <template v-if="changeDecideDlg.item.agentName"> · 由「{{ changeDecideDlg.item.agentName }}」解读建议</template>
          </div>
          <div v-if="changeDecideDlg.item.changeNote" class="dec-note">
            变更说明：{{ changeDecideDlg.item.changeNote }}
          </div>
        </div>
        <template v-if="isFixChange(changeDecideDlg.item)">
          <div class="dec-fix-wrap">
            <OntologyFixDiff
              :fixes="changeDecideDlg.item.fixes"
              :suggestion="changeDecideDlg.item.suggestionText"
              compact
            />
          </div>
        </template>
        <el-alert v-if="changeDecideDlg.decision === 'APPROVE'" type="success" :closable="false" class="dec-alert">
          <template #title v-if="isFixChange(changeDecideDlg.item)">
            通过后将按冻结的修复内容更新 {{ (changeDecideDlg.item.fixes || []).length }} 处实例属性，并自动重跑来源审查规则刷新异常；不产生新版本。
          </template>
          <template #title v-else>
            通过后按提交时冻结的快照自动发布为 <b>{{ changeDecideDlg.item.versionLabel }}</b>，冻结为不可修改的版本；草稿不受影响。
          </template>
        </el-alert>
        <el-alert v-else type="warning" :closable="false" class="dec-alert">
          <template #title>
            {{ isFixChange(changeDecideDlg.item) ? '驳回后该修复不会生效，实例数据保持不变；可重新采纳生成新草稿。' : '驳回后草稿保留，可修改后重新提交变更申请。' }}
          </template>
        </el-alert>
        <el-input
          v-model="changeDecideDlg.comment"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          :placeholder="changeDecideDlg.decision === 'REJECT' ? '驳回意见（必填）' : '审批意见（可选）'"
        />
      </template>
      <template #footer>
        <el-button @click="changeDecideDlg.visible = false">取消</el-button>
        <el-button
          :type="changeDecideDlg.decision === 'APPROVE' ? 'success' : 'danger'"
          :loading="changeDeciding"
          @click="submitChangeDecision"
        >
          {{
            changeDecideDlg.decision === 'APPROVE'
              ? (isFixChange(changeDecideDlg.item) ? '确认通过并应用修复' : '通过并发布')
              : '确认驳回'
          }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 弹窗：版本快照详情 -->
    <el-dialog v-model="versionDetailDlg.visible" title="版本快照" width="620px" destroy-on-close>
      <template v-if="versionDetailDlg.data">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="版本">{{ versionDetailDlg.data.versionTag }}</el-descriptions-item>
          <el-descriptions-item label="状态">{{ versionDetailDlg.data.status }}</el-descriptions-item>
          <el-descriptions-item label="对象类型">{{ versionDetailDlg.data.typeCount }}</el-descriptions-item>
          <el-descriptions-item label="关系类型">{{ versionDetailDlg.data.relationCount }}</el-descriptions-item>
          <el-descriptions-item label="发布时间">{{ versionDetailDlg.data.publishedAt || '—' }}</el-descriptions-item>
          <el-descriptions-item label="变更说明">{{ versionDetailDlg.data.changeNote || '—' }}</el-descriptions-item>
          <el-descriptions-item label="SHA256" :span="2">
            <span class="ver-sha">{{ versionDetailDlg.data.sha256 || '—' }}</span>
          </el-descriptions-item>
        </el-descriptions>
        <pre class="ver-snapshot">{{ versionDetailDlg.data.snapshotJson || '（无快照内容）' }}</pre>
      </template>
    </el-dialog>

    <OntologyDefinitionDialog ref="definitionDialog" :domain-id="domainId" :types="objectTypes" :palette="PALETTE"
      :editable="canModel" @saved="definitionSaved" />

    <!-- 弹窗：新建/编辑实例 -->
    <el-dialog
      v-model="instDlg.visible"
      :title="instDlg.editingId ? '编辑实例' : '新建实例'"
      width="520px"
      destroy-on-close
    >
      <el-form label-width="96px">
        <el-form-item label="对象类型" required>
          <el-select v-model="instDlg.form.objectTypeId" @change="instDlg.form.values = {}" :disabled="!!instDlg.editingId" style="width: 100%">
            <el-option v-for="t in objectTypes" :key="t.id" :label="t.name + ' (' + t.code + ')'" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="instDlg.form.name" placeholder="实例名称" />
        </el-form-item>
        <el-form-item v-for="p in manualProperties" :key="p.code" :label="p.name" :required="p.required">
          <el-date-picker v-if="['DATE','DATETIME'].includes(p.dataType)" v-model="instDlg.form.values[p.code]"
            :type="p.dataType === 'DATE' ? 'date' : 'datetime'" :value-format="p.dataType === 'DATE' ? 'YYYY-MM-DD' : 'YYYY-MM-DD HH:mm:ss'" />
          <el-select v-else-if="p.dataType === 'BOOLEAN'" v-model="instDlg.form.values[p.code]" clearable>
            <el-option label="是" :value="true" /><el-option label="否" :value="false" />
          </el-select>
          <el-input v-else v-model="instDlg.form.values[p.code]" :placeholder="p.description || p.code">
            <template v-if="p.unit" #append>{{ p.unit }}</template>
          </el-input>
        </el-form-item>
        <el-form-item :label="manualProperties.length ? '附加属性' : '属性'">
          <div class="props-editor">
            <div class="props-row" v-for="(row, idx) in instDlg.form.propsRows" :key="idx">
              <el-input v-model="row.key" placeholder="属性名" />
              <el-input v-model="row.value" placeholder="属性值" />
              <el-button class="prop-del" circle text type="danger" :icon="Delete" title="移除属性" @click="removePropRow(idx)" />
            </div>
            <div v-if="!instDlg.form.propsRows.length" class="props-empty">暂无属性，点击下方按钮添加</div>
            <el-button size="small" :icon="Plus" @click="addPropRow">添加属性</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="instDlg.visible = false">取消</el-button>
        <el-button type="primary" @click="submitInst">{{ instDlg.editingId ? '保存' : '创建' }}</el-button>
      </template>
    </el-dialog>

    <!-- 弹窗：新建关系 -->
    <el-dialog v-model="edgeDlg.visible" title="新建关系" width="480px" destroy-on-close>
      <el-form label-width="92px">
        <el-form-item label="关系类型" required>
          <el-select v-model="edgeDlg.form.relationTypeId" style="width: 100%" @change="onRelChange">
            <el-option
              v-for="r in relationTypes"
              :key="r.id"
              :label="r.name + '（' + typeName(r.srcTypeId) + ' → ' + typeName(r.dstTypeId) + '）'"
              :value="r.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="源实例" required>
          <el-select v-model="edgeDlg.form.srcInstanceId" style="width: 100%" placeholder="先选关系类型">
            <el-option v-for="i in srcCandidates" :key="i.id" :label="i.name" :value="i.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标实例" required>
          <el-select v-model="edgeDlg.form.dstInstanceId" style="width: 100%" placeholder="先选关系类型">
            <el-option v-for="i in dstCandidates" :key="i.id" :label="i.name" :value="i.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="edgeDlg.visible = false">取消</el-button>
        <el-button type="primary" @click="submitEdge">创建</el-button>
      </template>
    </el-dialog>

    <!-- 抽屉：数据源 -->
    <DatasourceDrawer v-model="dsDrawerVisible" :can-edit="canModel" />

    <!-- 抽屉：SQL 映射 -->
    <MappingDrawer
      v-model="mapDrawerVisible"
      :can-edit="canModel"
      :domain-id="domainId"
      :domain-name="currentDomain?.name || ''"
      :object-types="objectTypes"
      :relation-types="relationTypes"
      @synced="loadAll"
    />

    <!-- 抽屉：指标规则 -->
    <ReviewRuleDrawer
      v-model="ruleDrawerVisible"
      :can-edit="canModel"
      :domain-id="domainId"
      :domain-name="currentDomain?.name || ''"
      :object-types="objectTypes"
      @ran="loadAll"
    />

    <!-- 抽屉：智能体解读（以图谱实例为种子） -->
    <OntologyAgentDrawer
      v-model="explainOpen"
      :seed="explainSeed"
      :seeds="batchExplainSeeds"
      :agent="explainAgent"
      :can-adopt="canModel"
      @adopt="onAdoptFromDrawer"
    />

    <!-- 弹窗：采纳为修复建议 / 编辑修复草稿 -->
    <OntologyFixAdoptDialog
      v-model="fixAdopt.visible"
      :draft="fixAdopt.draft"
      :seed="fixAdopt.seed"
      :answer="fixAdopt.answer"
      :agent="fixAdopt.agent"
      :conversation-id="fixAdopt.conversationId"
      :roles="changeRoles"
      @created="onFixCreated"
      @saved="onFixSaved"
      @submitted="onFixSubmitted"
      @discarded="onFixDiscarded"
    />

    <!-- 抽屉：变更与发布工作流 -->
    <el-drawer v-model="versionDrawerVisible" title="变更与发布" size="760px" class="gov-drawer">
      <div class="gov-page">
        <div class="gov-head">
          <div class="gov-head-text">
            <div class="gov-title">{{ currentDomain?.name || '本体域' }}</div>
            <div class="gov-sub">
              模型变更：草稿改动 → 提交申请（冻结快照 + diff）→ 审批 → 发布版本；数据修复：异常采纳智能体建议 → 修复草稿 → 审批 → 应用修复并重跑规则。
            </div>
          </div>
          <div class="gov-head-right">
            <span v-if="pendingChange" class="gov-pending-chip">
              <el-icon><Clock /></el-icon>{{ pendingChange.versionLabel }} 待审批
            </span>
            <span v-if="pendingFixChanges.length" class="gov-pending-chip fix">
              <el-icon><Clock /></el-icon>数据修复待审批 {{ pendingFixChanges.length }}
            </span>
            <el-button size="small" :icon="Refresh" @click="refreshGovernance">刷新</el-button>
          </div>
        </div>

        <el-tabs v-model="drawerTab" class="gov-tabs">
          <!-- Tab 1：变更与发布 -->
          <el-tab-pane name="changes">
            <template #label>
              <span class="gov-tab-label">变更与发布</span>
            </template>

            <div v-if="viewingVersionId != null" class="gov-alert">
              <el-icon><Clock /></el-icon>
              <span>当前正在查看历史版本快照，切回草稿后才能提交新的变更申请。</span>
              <el-button link type="primary" size="small" @click="switchVersion(0)">切回草稿</el-button>
            </div>

            <div v-if="pendingChange" class="gov-pending-card">
              <div class="gp-head">
                <span class="gp-tag">待审批</span>
                <span class="gp-label">{{ pendingChange.versionLabel }}</span>
                <span class="gp-summary">{{ pendingChange.summary }}</span>
              </div>
              <div class="gp-meta">
                提交人 {{ pendingChange.submitterName || '—' }} · {{ fmtVersionTime(pendingChange.createdAt) }} ·
                审批角色「{{ roleName(pendingChange.roleCode) }}」
              </div>
              <div v-if="pendingChange.changeNote" class="gp-note">变更说明：{{ pendingChange.changeNote }}</div>
              <div v-if="pendingChange.draftChanged" class="gp-warn">
                <el-icon><Warning /></el-icon>
                <span>提交后草稿又有新改动：本次审批通过只发布提交时冻结的内容，新改动会保留在草稿中作为下一轮变更。</span>
              </div>
              <div class="gp-actions">
                <el-button
                  v-if="pendingChange.canApprove"
                  size="small"
                  type="success"
                  :icon="CircleCheck"
                  @click="openChangeDecide(pendingChange, 'APPROVE')"
                >通过并发布</el-button>
                <el-button
                  v-if="pendingChange.canApprove"
                  size="small"
                  type="danger"
                  plain
                  :icon="CircleClose"
                  @click="openChangeDecide(pendingChange, 'REJECT')"
                >驳回</el-button>
                <el-button
                  v-if="pendingChange.canCancel"
                  size="small"
                  :icon="RefreshLeft"
                  @click="cancelChangeRequest(pendingChange)"
                >撤回申请</el-button>
                <span v-if="!pendingChange.canApprove && !pendingChange.canCancel" class="gp-wait">
                  等待具备「{{ roleName(pendingChange.roleCode) }}」角色的审批人处理
                </span>
              </div>
            </div>

            <!-- 待审批的数据修复单 -->
            <div v-for="c in pendingFixChanges" :key="c.id" class="gov-pending-card fix-pending">
              <div class="gp-head">
                <span class="gp-tag fix">数据修复待审批</span>
                <span class="gp-label">#{{ c.id }}</span>
                <span class="gp-summary">{{ c.summary }}</span>
              </div>
              <div class="gp-meta">
                来源异常「{{ c.sourceInstanceName || '—' }}」
                <template v-if="c.agentName"> · 由「{{ c.agentName }}」解读建议</template>
                · 提交人 {{ c.submitterName || '—' }} · {{ fmtVersionTime(c.createdAt) }} ·
                审批角色「{{ roleName(c.roleCode) }}」
              </div>
              <div v-if="c.changeNote" class="gp-note">变更说明：{{ c.changeNote }}</div>
              <div class="gp-fix-wrap">
                <OntologyFixDiff :fixes="c.fixes" :suggestion="c.suggestionText" />
              </div>
              <div class="gp-actions">
                <el-button
                  v-if="c.canApprove"
                  size="small"
                  type="success"
                  :icon="CircleCheck"
                  @click="openChangeDecide(c, 'APPROVE')"
                >通过并应用修复</el-button>
                <el-button
                  v-if="c.canApprove"
                  size="small"
                  type="danger"
                  plain
                  :icon="CircleClose"
                  @click="openChangeDecide(c, 'REJECT')"
                >驳回</el-button>
                <el-button
                  v-if="c.canCancel"
                  size="small"
                  :icon="RefreshLeft"
                  @click="cancelChangeRequest(c)"
                >撤回申请</el-button>
                <span v-if="!c.canApprove && !c.canCancel" class="gp-wait">
                  等待具备「{{ roleName(c.roleCode) }}」角色的审批人处理
                </span>
              </div>
            </div>

            <!-- 数据修复草稿 -->
            <div v-if="draftFixChanges.length" class="gov-card gov-draft-card">
              <div class="gov-card-head">
                <div class="gov-card-title-row">
                  <span class="gov-card-title">修复草稿</span>
                  <span class="gov-base">{{ draftFixChanges.length }} 条待处理</span>
                </div>
              </div>
              <div v-for="c in draftFixChanges" :key="c.id" class="draft-row">
                <div class="draft-row-main">
                  <div class="draft-row-head">
                    <span class="chg-tag fix">数据修复草稿</span>
                    <span class="draft-row-summary">{{ c.summary }}</span>
                    <span class="chg-id">#{{ c.id }}</span>
                  </div>
                  <div class="draft-row-meta">
                    来源异常「{{ c.sourceInstanceName || '—' }}」
                    <template v-if="c.agentName"> · 由「{{ c.agentName }}」解读建议</template>
                    · 创建人 {{ c.submitterName || '—' }} · {{ fmtVersionTime(c.createdAt) }}
                  </div>
                </div>
                <div class="draft-row-ops">
                  <el-button
                    v-if="c.canEdit"
                    size="small"
                    type="primary"
                    plain
                    @click="onEditFixDraft(c)"
                  >编辑并提交</el-button>
                  <el-button v-if="c.canEdit" size="small" :icon="Delete" @click="discardFixDraft(c)">丢弃</el-button>
                </div>
              </div>
            </div>

            <div class="gov-card">
              <div class="gov-card-head">
                <div class="gov-card-title-row">
                  <span class="gov-card-title">当前草稿 vs 最新发布版本</span>
                  <span class="gov-base">
                    {{ changePreview?.baseVersionTag ? '基于 ' + changePreview.baseVersionTag : '尚未发布过版本' }}
                  </span>
                </div>
                <div v-if="changePreview?.hasChanges" class="gov-stat-chips">
                  <span v-if="changePreview.typeAdded || changePreview.relAdded" class="gsc add">
                    +{{ (changePreview.typeAdded || 0) + (changePreview.relAdded || 0) }} 新增
                  </span>
                  <span v-if="changePreview.typeUpdated || changePreview.relUpdated" class="gsc upd">
                    ~{{ (changePreview.typeUpdated || 0) + (changePreview.relUpdated || 0) }} 修改
                  </span>
                  <span v-if="changePreview.typeRemoved || changePreview.relRemoved" class="gsc del">
                    -{{ (changePreview.typeRemoved || 0) + (changePreview.relRemoved || 0) }} 删除
                  </span>
                </div>
              </div>
              <div v-if="!changePreview" class="gov-nochange">加载中…</div>
              <OntologyDiff v-else-if="changePreview.hasChanges" :diff="changePreview.diff" />
              <div v-else class="gov-nochange">
                <el-icon><CircleCheck /></el-icon>
                <span>{{ changePreview.baseVersionTag ? '草稿与最新已发布版本一致，没有待发布变更。' : '草稿为空，暂无待发布变更。' }}</span>
              </div>
            </div>

            <div v-if="canEdit && viewingVersionId == null" class="gov-card gov-submit-card">
              <div class="gov-card-title">提交变更申请</div>
              <div class="gov-form-row">
                <div class="gov-field w-label">
                  <label>版本标签</label>
                  <el-input
                    v-model="changeForm.versionLabel"
                    size="small"
                    placeholder="如 V1"
                    :disabled="!!pendingChange"
                  />
                </div>
                <div class="gov-field w-role">
                  <label>审批角色</label>
                  <el-select
                    v-model="changeForm.roleCode"
                    size="small"
                    placeholder="选择审批角色"
                    :disabled="!!pendingChange"
                    style="width: 100%"
                  >
                    <el-option v-for="r in changeRoles" :key="r.code" :label="r.name" :value="r.code" />
                  </el-select>
                </div>
              </div>
              <div class="gov-field">
                <label>变更说明</label>
                <el-input
                  v-model="changeForm.changeNote"
                  type="textarea"
                  :rows="2"
                  maxlength="500"
                  show-word-limit
                  :disabled="!!pendingChange"
                  placeholder="本次变更的内容 / 原因（随变更单记录）"
                />
              </div>
              <div class="gov-submit-foot">
                <span class="gov-submit-hint">
                  {{
                    pendingChange
                      ? '当前有变更单待审批，处理或撤回后才能再次提交。'
                      : changePreview?.hasChanges
                        ? '提交后冻结当前草稿快照进入待审批；通过后自动发布，驳回不影响草稿。'
                        : '草稿没有变更，修改对象类型 / 关系类型后可提交。'
                  }}
                </span>
                <el-button
                  type="primary"
                  size="small"
                  :icon="Promotion"
                  :loading="changeSubmitting"
                  :disabled="!canSubmitChange"
                  @click="submitChangeRequest"
                >提交变更审批</el-button>
              </div>
            </div>
            <div v-else-if="!canEdit" class="gov-hint-line">当前账号没有本体编辑权限，只能查看变更与发布记录。</div>
          </el-tab-pane>

          <!-- Tab 2：审批与记录 -->
          <el-tab-pane name="records">
            <template #label>
              <span class="gov-tab-label">
                审批与记录
                <em v-if="pendingChanges.length" class="gov-tab-count">{{ pendingChanges.length }}</em>
              </span>
            </template>
            <div class="gov-filter-row">
              <el-radio-group v-model="changeFilter" size="small">
                <el-radio-button value="ALL">全部</el-radio-button>
                <el-radio-button value="DRAFT">草稿</el-radio-button>
                <el-radio-button value="PENDING">待审批</el-radio-button>
                <el-radio-button value="APPROVED">已通过</el-radio-button>
                <el-radio-button value="REJECTED">已驳回</el-radio-button>
                <el-radio-button value="CANCELED">已撤回</el-radio-button>
              </el-radio-group>
              <span v-if="pendingMine.length" class="gov-mine-tip">待我审批 {{ pendingMine.length }} 条</span>
            </div>
            <div v-if="!filteredChanges.length" class="gov-empty">暂无变更记录</div>
            <div v-else class="chg-list">
              <div
                v-for="c in filteredChanges"
                :key="c.id"
                class="chg-card"
                :class="['st-' + c.status.toLowerCase(), { 'fix-card': isFixChange(c) }]"
              >
                <div class="chg-head">
                  <div class="chg-head-left">
                    <span class="chg-tag" :class="{ fix: isFixChange(c) }">
                      {{ isFixChange(c) ? '数据修复' : c.versionLabel }}
                    </span>
                    <el-tag size="small" :type="changeStatusType(c.status)" effect="plain">
                      {{ changeStatusLabel(c.status) }}
                    </el-tag>
                    <span v-if="c.summary" class="chg-summary">{{ c.summary }}</span>
                  </div>
                  <span class="chg-id">#{{ c.id }}</span>
                </div>
                <div class="chg-meta">
                  {{ c.status === 'DRAFT' ? '创建人' : '提交人' }} {{ c.submitterName || '—' }} · {{ fmtVersionTime(c.createdAt) }}
                  <template v-if="c.roleCode"> · 审批角色「{{ roleName(c.roleCode) }}」</template>
                  <template v-if="isFixChange(c) && c.sourceInstanceName">
                    · 来源异常「{{ c.sourceInstanceName }}」
                    <template v-if="c.agentName"> · 由「{{ c.agentName }}」解读</template>
                  </template>
                  <template v-if="c.status === 'APPROVED' || c.status === 'REJECTED'">
                    · 审批人 {{ c.approverName || '—' }} · {{ fmtVersionTime(c.decidedAt) }}
                  </template>
                  <template v-else-if="c.status === 'CANCELED'">
                    · {{ c.approverName || '—' }} 撤回 · {{ fmtVersionTime(c.decidedAt) }}
                  </template>
                  <template v-else-if="c.status === 'DRAFT'"> · 草稿待提交审批</template>
                </div>
                <div v-if="c.changeNote" class="chg-note">变更说明：{{ c.changeNote }}</div>
                <div v-if="c.status === 'APPROVED' && c.versionTag" class="chg-published">
                  <el-icon><CircleCheck /></el-icon> 已发布为版本 <b>{{ c.versionTag }}</b>
                </div>
                <div v-if="c.status === 'APPROVED' && isFixChange(c)" class="chg-published fix">
                  <el-icon><CircleCheck /></el-icon> 已应用修复（{{ (c.fixes || []).length }} 项）并重跑审查规则
                </div>
                <div v-if="c.decisionComment && c.status !== 'CANCELED'" class="chg-comment">
                  <span class="chg-comment-label">{{ c.status === 'APPROVED' ? '审批意见' : '驳回意见' }}</span>
                  {{ c.decisionComment }}
                </div>
                <div v-if="c.status === 'PENDING' && c.draftChanged" class="chg-draftwarn">
                  <el-icon><Warning /></el-icon>
                  <span>提交后草稿又有新改动，本次审批只发布提交时冻结的内容。</span>
                </div>
                <div class="chg-actions">
                  <el-button link type="primary" size="small" @click="toggleChangeExpand(c.id)">
                    {{ expandedChangeIds.includes(c.id) ? '收起' : '' }}{{ isFixChange(c) ? '修复内容' : '变更明细' }}
                  </el-button>
                  <template v-if="c.status === 'DRAFT'">
                    <el-button
                      v-if="c.canEdit"
                      size="small"
                      type="primary"
                      plain
                      @click="onEditFixDraft(c)"
                    >编辑并提交</el-button>
                    <el-button
                      v-if="c.canEdit"
                      size="small"
                      :icon="Delete"
                      @click="discardFixDraft(c)"
                    >丢弃草稿</el-button>
                  </template>
                  <template v-else-if="c.status === 'PENDING'">
                    <el-button
                      v-if="c.canApprove"
                      size="small"
                      type="success"
                      :icon="CircleCheck"
                      @click="openChangeDecide(c, 'APPROVE')"
                    >{{ isFixChange(c) ? '通过并应用修复' : '通过并发布' }}</el-button>
                    <el-button
                      v-if="c.canApprove"
                      size="small"
                      type="danger"
                      plain
                      :icon="CircleClose"
                      @click="openChangeDecide(c, 'REJECT')"
                    >驳回</el-button>
                    <el-button
                      v-if="c.canCancel"
                      size="small"
                      :icon="RefreshLeft"
                      @click="cancelChangeRequest(c)"
                    >撤回</el-button>
                  </template>
                  <template v-else-if="c.status === 'REJECTED' || c.status === 'CANCELED'">
                    <el-button
                      v-if="isFixChange(c) && c.canResubmit"
                      size="small"
                      type="primary"
                      plain
                      :icon="RefreshLeft"
                      @click="resubmitFix(c)"
                    >一键重提</el-button>
                  </template>
                </div>
                <div v-if="expandedChangeIds.includes(c.id)" class="chg-diff">
                  <OntologyFixDiff
                    v-if="isFixChange(c)"
                    :fixes="c.fixes"
                    :suggestion="c.suggestionText"
                  />
                  <OntologyDiff v-else :diff="c.diff" />
                </div>
              </div>
            </div>
          </el-tab-pane>

          <!-- Tab 3：版本历史 -->
          <el-tab-pane label="版本历史" name="versions">
            <div class="ver-head">
              <div class="ver-head-text">
                <div class="ver-title">{{ currentDomain?.name || '本体域' }} 的版本快照</div>
                <div class="ver-sub">审批通过后自动发布；已发布版本不可修改，可查看快照或回滚到草稿。</div>
              </div>
            </div>
            <div v-loading="versionsLoading" class="ver-list">
              <el-empty v-if="!versions.length && !versionsLoading" description="还没有发布过版本" :image-size="70" />
              <div
                v-for="v in versions"
                :key="v.id"
                class="ver-item"
                :class="{ cur: viewingVersionId === v.id }"
              >
                <div class="ver-item-main">
                  <div class="ver-item-head">
                    <span class="ver-tag">{{ v.versionTag }}</span>
                    <el-tag size="small" :type="v.status === 'PUBLISHED' ? 'success' : v.status === 'ARCHIVED' ? 'info' : 'warning'" effect="plain">
                      {{ v.status === 'PUBLISHED' ? '已发布' : v.status === 'ARCHIVED' ? '已归档' : '草稿' }}
                    </el-tag>
                    <span class="ver-label">{{ v.versionLabel }}</span>
                  </div>
                  <div class="ver-meta">
                    {{ v.typeCount }} 个类型 · {{ v.relationCount }} 个关系
                    <span v-if="v.publishedAt"> · {{ fmtVersionTime(v.publishedAt) }}</span>
                  </div>
                  <div class="ver-note" v-if="v.changeNote">{{ v.changeNote }}</div>
                  <div class="ver-sha" v-if="v.sha256">sha256:{{ v.sha256.slice(0, 16) }}…</div>
                </div>
                <div class="ver-item-ops">
                  <el-button size="small" link type="primary" @click="switchVersion(v.id)">
                    {{ viewingVersionId === v.id ? '正在查看' : '查看' }}
                  </el-button>
                  <el-button size="small" link @click="openVersionDetail(v)">快照</el-button>
                  <el-button v-if="canEdit && v.status !== 'ARCHIVED'" size="small" link type="warning" @click="doRollback(v)">
                    回滚
                  </el-button>
                  <el-button v-if="canEdit && v.status === 'PUBLISHED'" size="small" link type="info" @click="doArchive(v)">
                    归档
                  </el-button>
                </div>
              </div>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
/* ---- 命名空间树 / 版本 ---- */
.ns-dialog-tip { margin-bottom: 16px; }
.ns-tip-text { font-size: 12px; line-height: 1.7; }
.ns-tip-sub { font-size: 11px; opacity: 0.85; margin-top: 4px; }

.panel-ns {
  width: 240px;
  flex-shrink: 0;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
  display: flex;
  flex-direction: column;
  padding: 14px 12px;
  overflow: hidden;
}
.ns-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 10px;
  padding: 8px 4px 10px;
  border-bottom: 1px dashed #e8ecf3;
  margin-bottom: 6px;
}
.ns-legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 10px;
  color: #94a3b8;
}
.ns-tree {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}
.ns-tree :deep(.el-tree-node__content) {
  height: 28px;
  border-radius: 6px;
}
.ns-tree-node {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  flex: 1;
}
.ns-tree-name {
  font-size: 12px;
  color: #475569;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ns-tree-name.cur { color: #2563eb; font-weight: 600; }
.ns-tree-hint {
  font-size: 10px;
  color: #94a3b8;
  line-height: 1.6;
  padding: 8px 4px 0;
  border-top: 1px dashed #e8ecf3;
  margin-top: 6px;
}

.ns-option {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.ns-option-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
  background: #64748b;
}
.ns-option-dot.root { background: #7c3aed; }
.ns-option-dot.shared { background: #0891b2; }
.ns-option-dot.domain { background: #16a34a; }
.ns-option-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ns-option-sub { font-size: 11px; color: var(--ink-400); flex-shrink: 0; }

.cd-crumb {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: var(--ink-400);
  margin-bottom: 2px;
}
.crumb-label {
  font-size: 10px;
  color: var(--ink-400);
  background: #f1f5f9;
  padding: 1px 6px;
  border-radius: 4px;
  margin-right: 4px;
}
.crumb-sep { opacity: 0.5; }
.crumb-item.cur { color: var(--ink-700); font-weight: 600; }

.cd-ns-tag {
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 4px;
  background: #e2e8f0;
  color: #475569;
  white-space: nowrap;
  flex-shrink: 0;
}
.cd-ns-tag.root { background: #ede9fe; color: #6d28d9; }
.cd-ns-tag.shared { background: #cffafe; color: #0e7490; }
.cd-ns-tag.domain { background: #dcfce7; color: #15803d; }

.ver-badge {
  margin-left: 4px;
}
.ver-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.ver-title { font-size: 14px; font-weight: 600; color: var(--ink-800); }
.ver-sub { font-size: 12px; color: var(--ink-500); margin-top: 4px; line-height: 1.6; }
.ver-list { min-height: 120px; }
.ver-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 12px;
  border: 1px solid var(--line, #e8ecf3);
  border-radius: 10px;
  margin-bottom: 10px;
  background: var(--surface-soft, #f8fafc);
}
.ver-item.cur { border-color: #4e7fff; background: #eff6ff; }
.ver-item-main { min-width: 0; flex: 1; }
.ver-item-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.ver-tag { font-size: 13px; font-weight: 700; color: var(--ink-800); font-family: Consolas, Menlo, monospace; }
.ver-label { font-size: 12px; color: var(--ink-500); }
.ver-meta { font-size: 11px; color: var(--ink-400); margin-top: 5px; }
.ver-note { font-size: 12px; color: var(--ink-600, #475569); margin-top: 5px; }
.ver-sha { font-size: 10px; color: var(--ink-400); font-family: Consolas, Menlo, monospace; margin-top: 4px; word-break: break-all; }
.ver-item-ops { display: flex; flex-direction: column; gap: 2px; flex-shrink: 0; }
.ver-snapshot {
  margin-top: 12px;
  padding: 12px;
  background: #0f172a;
  color: #cbd5e1;
  border-radius: 8px;
  font-size: 11px;
  line-height: 1.6;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
}

.ontology-page {
  container: ontology / inline-size;
  display: flex;
  flex-direction: column;
  height: 100%;
  gap: 12px;
}

.toolbar {
  margin-bottom: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  flex-shrink: 0;
  padding: 10px 14px;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.toolbar-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.domain-pick {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 4px 12px 4px 4px;
  border-radius: 11px;
  border: 1px solid transparent;
  transition: all 0.2s ease;
}

.domain-mark {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #3b82f6, #6d28d9);
  color: #fff;
  font-size: 17px;
  flex-shrink: 0;
  box-shadow: 0 4px 10px rgba(59, 130, 246, 0.25);
}

.domain-pick-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.poc-link { margin-left: 10px; text-decoration: none; color: #315fc4; }
.poc-link:hover { text-decoration: underline; }
.domain-pick-label {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.1;
}

.toolbar-right {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.toolbar .el-button + .el-button { margin-left: 0; }
.domain-selector { width: 182px; }
.model-rail { display: flex; gap: 12px; min-height: 0; }
.focus-mode .model-rail { display: none; }
.domain-pick-label, .ns-legend-item, .ns-tree-hint { color: #596980; }

.focus-ring {
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.35), 0 8px 22px rgba(59, 130, 246, 0.16);
  border-radius: 14px;
  border-color: #93c5fd !important;
  transition: box-shadow 0.25s ease;
}

.workbench {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 12px;
}

.panel-left {
  width: 272px;
  flex-shrink: 0;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 14px;
  padding: 14px 12px;
  overflow: auto;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.panel-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 2px 6px 12px;
  border-bottom: 1px solid #f1f5f9;
  margin-bottom: 10px;
}

.panel-title {
  font-size: 14px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.3;
}

.panel-caption {
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
}

.panel-total {
  min-width: 26px;
  height: 22px;
  padding: 0 8px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 600;
  color: #4338ca;
  background: #eef2ff;
}

.panel-section {
  padding: 6px 4px;
  border-radius: 10px;
  transition: box-shadow 0.2s ease;
}

.panel-section + .panel-section {
  margin-top: 8px;
  padding-top: 12px;
  border-top: 1px dashed #eef2f7;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  padding: 0 4px 6px;
}

.panel-head-left {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  letter-spacing: 0.2px;
}

.head-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.head-dot.type {
  background: #8b5cf6;
}

.head-dot.rel {
  background: #06b6d4;
}

.panel-empty {
  font-size: 12px;
  color: #94a3b8;
  padding: 6px;
}

.type-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 6px;
  border-radius: 9px;
  font-size: 13px;
  color: #334155;
  border: 1px solid transparent;
  transition: all 0.15s ease;
}

.type-select, .rel-select, button.del {
  border: none;
  background: transparent;
  cursor: pointer;
  text-align: left;
  font: inherit;
  padding: 0;
}
.type-select, .rel-select { min-width: 0; flex: 1; }
.type-select, .rel-item { display: flex; align-items: center; gap: 8px; }
button.del { padding: 4px; display: inline-flex; }
.type-item.picked, .rel-item.picked, .type-item.picked:hover, .rel-item.picked:hover {
  background: #edf4ff;
  border-color: #b9d3fe;
}
.picked .type-name, .picked .rel-line { color: #1d4ed8; font-weight: 600; }
.type-item:hover {
  background: #f8fafc;
  border-color: #e8ecf3;
}

.type-badge {
  width: 24px;
  height: 24px;
  border-radius: 7px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  flex-shrink: 0;
}

.type-info {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.type-name {
  font-weight: 500;
  color: #1e293b;
  line-height: 1.25;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.type-code {
  font-size: 10px;
  color: #62718a;
  letter-spacing: 0.2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.type-count {
  min-width: 22px;
  height: 20px;
  padding: 0 6px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 600;
  color: #475569;
  background: #f1f5f9;
  flex-shrink: 0;
}

.del {
  color: #cbd5e1;
  cursor: pointer;
  font-size: 14px;
  transition: color 0.15s ease;
}

.type-item:hover .del, .rel-item:hover .del, .del:focus-visible { color: #65758b; }
.type-item button.del:hover, .rel-item button.del:hover { color: #bc3333; }
.rel-constraint > span, .rel-line { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.rel-item {
  padding: 8px;
  border-radius: 9px;
  border: 1px solid transparent;
  transition: all 0.15s ease;
}

.rel-item:hover {
  background: #f8fafc;
  border-color: #e8ecf3;
}

.rel-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13px;
  color: #1e293b;
  font-weight: 500;
}

.rel-constraint {
  margin-top: 4px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: #64748b;
  background: #f1f5f9;
  padding: 2px 8px;
  border-radius: 999px;
  max-width: 100%;
}

.rel-constraint .el-icon {
  font-size: 10px;
  color: #94a3b8;
}

.canvas-wrap {
  container: canvas / inline-size;
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 14px;
  overflow: hidden;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.canvas-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 10px 14px;
  border-bottom: 1px solid #f1f5f9;
  background: linear-gradient(180deg, #fcfdff 0%, #ffffff 100%);
}

.canvas-domain {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.cd-mark {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: #eef2ff;
  color: #4f46e5;
  font-size: 16px;
  flex-shrink: 0;
}

.cd-text {
  min-width: 0;
}

.cd-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  line-height: 1.3;
}
.cd-name .el-tag {
  white-space: nowrap;
  flex-shrink: 0;
}
.cd-text {
  flex: 1;
  min-width: 0;
}
.cd-code {
  white-space: nowrap;
  flex-shrink: 0;
  font-size: 10px;
  font-weight: 500;
  color: #64748b;
  background: #f1f5f9;
  padding: 1px 6px;
  border-radius: 5px;
  letter-spacing: 0.2px;
}

.cd-meta-inline {
  font-size: 12px;
  font-weight: 400;
  color: #64748b;
}

.cs-stat {
  font-size: 12px;
  color: #64748b;
  white-space: nowrap;
}

.cs-stat b {
  color: #0f172a;
  font-weight: 600;
  margin-right: 2px;
  font-variant-numeric: tabular-nums;
}

.tv-type-plain {
  font-size: 12px;
  color: #475569;
  white-space: nowrap;
}

.cd-desc {
  margin-top: 2px;
  font-size: 11px;
  color: #63718a;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 460px;
}

.canvas-stats {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.cs-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 999px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  font-size: 11px;
  color: #64748b;
}

.cs-chip b {
  color: #0f172a;
  font-weight: 700;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.cs-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.canvas-body {
  position: relative;
  flex: 1;
  min-height: 0;
}

.canvas-tools {
  position: absolute;
  left: 14px;
  bottom: 14px;
  display: flex;
  gap: 8px;
  z-index: 6;
  padding: 6px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.86);
  border: 1px solid #e8ecf3;
  box-shadow: 0 6px 18px rgba(15, 23, 42, 0.1);
  backdrop-filter: blur(6px);
}

.canvas-tools .el-button + .el-button {
  margin-left: 0;
}

.canvas-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  z-index: 4;
}

.empty-card {
  text-align: center;
  padding: 22px 28px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.9);
  border: 1px dashed #cbd5e1;
}

.empty-icon {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  margin: 0 auto 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: #eef2ff;
  color: #4f46e5;
  font-size: 20px;
}

.empty-title {
  font-size: 13px;
  font-weight: 600;
  color: #334155;
}

.empty-desc {
  margin-top: 4px;
  font-size: 11px;
  color: #52627a;
  max-width: 230px;
  line-height: 1.6;
}

.panel-right {
  width: 308px;
  flex-shrink: 0;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 14px;
  padding: 16px;
  overflow: auto;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.prop-head {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding-bottom: 12px;
  border-bottom: 1px solid #f1f5f9;
}

.prop-avatar {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  flex-shrink: 0;
}

.prop-avatar.edge {
  background: #eef2ff;
  color: #4f46e5;
}

.prop-head-text {
  min-width: 0;
  flex: 1;
}

.prop-name {
  font-size: 15px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.35;
  word-break: break-all;
}

.prop-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 5px;
}

.prop-tag {
  display: inline-block;
  font-size: 11px;
  padding: 2px 9px;
  border-radius: 999px;
  font-weight: 500;
}

.prop-tag.edge {
  background: #eef2ff;
  color: #4f46e5;
}

.prop-id {
  font-size: 11px;
  color: #94a3b8;
}

.prop-close {
  color: #94a3b8;
  font-size: 15px;
  cursor: pointer;
  padding: 2px;
  border-radius: 6px;
  transition: all 0.15s ease;
  flex-shrink: 0;
}

.prop-close:hover {
  color: #334155;
  background: #f1f5f9;
}

.prop-section-title {
  margin-top: 16px;
  margin-bottom: 8px;
  font-size: 11px;
  color: #94a3b8;
  font-weight: 600;
  letter-spacing: 0.5px;
  display: flex;
  align-items: center;
  gap: 6px;
}

.count-badge {
  min-width: 18px;
  height: 18px;
  padding: 0 6px;
  border-radius: 999px;
  background: #eef2ff;
  color: #4338ca;
  font-size: 10px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.prop-row {
  display: flex;
  gap: 10px;
  padding: 7px 0;
  border-bottom: 1px dashed #eef2f7;
  font-size: 13px;
}

.prop-k {
  color: #64748b;
  flex-shrink: 0;
  min-width: 60px;
  font-size: 12px;
}

.prop-v {
  color: #0f172a;
  word-break: break-all;
}

.prop-empty {
  font-size: 12px;
  color: #94a3b8;
  padding: 4px 0;
}

.edge-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 7px 9px;
  border-radius: 9px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  margin-bottom: 6px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.edge-item:hover {
  background: #eef2ff;
  border-color: #c7d2fe;
}

.edge-rel {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
}

.edge-dir {
  font-size: 11px;
  color: #64748b;
}

.rel-endpoint {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  margin-bottom: 8px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  cursor: pointer;
  transition: all 0.15s ease;
  font-size: 13px;
}

.rel-endpoint:hover {
  background: #eef2ff;
  border-color: #c7d2fe;
}

.ep-label {
  flex-shrink: 0;
  font-size: 11px;
  color: #4f46e5;
  background: #e0e7ff;
  padding: 1px 7px;
  border-radius: 999px;
  font-weight: 500;
}

.ep-name {
  flex: 1;
  min-width: 0;
  color: #1e293b;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rel-endpoint .el-icon {
  color: #94a3b8;
  font-size: 13px;
  flex-shrink: 0;
}

.prop-actions {
  margin-top: 18px;
  display: flex;
  gap: 8px;
  padding-top: 14px;
  border-top: 1px solid #f1f5f9;
}

.ask-agent {
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 12px;
  background: #f5f7ff;
  border: 1px solid #e3e9ff;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ask-agent-btn {
  width: 100%;
}

.ask-agent-hint {
  font-size: 11px;
  color: #64748b;
  line-height: 1.5;
}

.prop-placeholder {
  height: 100%;
  min-height: 220px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  gap: 6px;
  padding: 10px 14px;
}

.ph-icon {
  width: 44px;
  height: 44px;
  border-radius: 13px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: #f1f5f9;
  color: #94a3b8;
  font-size: 20px;
  margin-bottom: 4px;
}

.ph-title {
  font-size: 13px;
  font-weight: 600;
  color: #475569;
}

.ph-desc {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.65;
  max-width: 190px;
}

.props-editor {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.props-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.props-row .el-input {
  flex: 1;
  min-width: 0;
}

.prop-del {
  flex-shrink: 0;
  color: #f56c6c;
}

.props-empty {
  font-size: 12px;
  color: #94a3b8;
  padding: 0 2px;
}

/* ============ P1-1 视图切换 ============ */

.canvas-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 14px;
  border-bottom: 1px solid #f1f5f9;
  background: #fff;
  flex-shrink: 0;
}

.view-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  background: #f1f5f9;
  border-radius: 10px;
}

.view-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: none;
  background: transparent;
  padding: 5px 9px;
  border-radius: 8px;
  font-size: 12px;
  color: #64748b;
  cursor: pointer;
  transition: all 0.15s ease;
  line-height: 1.3;
}

.view-btn .el-icon {
  font-size: 13px;
}

.view-btn:hover {
  color: #1e293b;
}

.view-btn.on {
  background: #fff;
  color: #2563eb;
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.12);
}

.canvas-bar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.table-search {
  width: 196px;
}

.focus-hint {
  font-size: 11px;
  color: #94a3b8;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.focus-hint kbd {
  font-family: Consolas, Menlo, monospace;
  font-size: 10px;
  padding: 1px 5px;
  border-radius: 4px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  color: #64748b;
  box-shadow: 0 1px 0 #e2e8f0;
}

/* 表格视图 */
.view-panel {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  padding: 10px 12px 12px;
  background: #fff;
  overflow: hidden;
}

.view-panel :deep(.el-table) {
  flex: 1;
  min-height: 0;
  font-size: 12px;
  --el-table-border-color: #eef2f7;
  --el-table-header-bg-color: #f8fafc;
}

.view-panel :deep(.el-table th.el-table__cell) {
  background: #f8fafc;
  color: #475569;
  font-weight: 600;
  font-size: 11px;
}

.view-panel :deep(.el-table .el-table__row) {
  cursor: pointer;
}

.view-panel :deep(.el-table__body tr.is-picked > td.el-table__cell) {
  background: #eff6ff;
}

.view-panel :deep(.el-table__body tr:hover > td.el-table__cell) {
  background: #f8fafc;
}

.view-panel :deep(.el-button.is-link) {
  padding: 0 2px;
  margin-left: 0;
  font-size: 12px;
}

.view-panel :deep(.el-button.is-link + .el-button.is-link) {
  margin-left: 4px;
}

.view-panel :deep(.el-button.is-link .el-icon) {
  margin-right: 2px;
}

.tv-name-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.tv-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}

.tv-name {
  font-weight: 600;
  color: #1e293b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tv-id {
  font-size: 10px;
  color: #94a3b8;
  font-family: Consolas, Menlo, monospace;
  flex-shrink: 0;
}

.tv-type-tag {
  display: inline-block;
  padding: 1px 8px;
  border-radius: 999px;
  font-size: 11px;
  line-height: 1.6;
  white-space: nowrap;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  vertical-align: middle;
}

.tv-props {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.tv-prop-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  max-width: 100%;
  padding: 1px 6px;
  border-radius: 5px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  font-size: 11px;
  color: #334155;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.tv-prop-chip i {
  font-style: normal;
  color: #94a3b8;
  flex-shrink: 0;
}

.tv-muted {
  color: #cbd5e1;
}

.tv-deg {
  display: inline-flex;
  min-width: 20px;
  height: 18px;
  align-items: center;
  justify-content: center;
  padding: 0 6px;
  border-radius: 999px;
  background: #f1f5f9;
  color: #475569;
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.tv-endpoint {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 100%;
  border: none;
  background: transparent;
  padding: 0;
  cursor: pointer;
  font-size: 12px;
  color: #2563eb;
  text-align: left;
}

.tv-endpoint:hover .tv-ep-name {
  text-decoration: underline;
}

.tv-ep-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
}

.tv-ep-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tv-arrow {
  color: #cbd5e1;
  font-size: 13px;
}

.tv-empty {
  padding: 24px 0;
  font-size: 12px;
  color: #94a3b8;
}

/* ============ P1-1 专注模式 ============ */

.ontology-page.focus-mode {
  position: fixed;
  inset: 0;
  z-index: 900;
  height: auto;
  padding: 12px;
  background: #eef2f7;
}

.ontology-page.focus-mode .toolbar,
.ontology-page.focus-mode .panel-ns,
.ontology-page.focus-mode .panel-left {
  display: none;
}

.ontology-page.focus-mode .canvas-wrap {
  border-color: #dbe3ee;
  box-shadow: 0 10px 32px rgba(15, 23, 42, 0.1);
}

.ontology-page.focus-mode .panel-right {
  width: 300px;
  border-color: #dbe3ee;
  box-shadow: 0 16px 48px rgba(15, 23, 42, 0.16);
}

/* 表格视图：收起「模型定义」面板，把宽度让给列表 */
.ontology-page.table-mode .panel-left {
  display: none;
}
.empty-card .el-button { pointer-events: auto; margin-top: 14px; }
.view-btn:disabled { color: #74839a; cursor: not-allowed; }
.readonly-state, .prop-v.missing { font-size: 12px; color: #83520b; }
.panel-caption, .domain-pick-label { color: #62718a; }
.canvas-head { gap: 8px; }
.cd-name { overflow-wrap: anywhere; }
.cd-meta-inline {
  font-size: 12px;
  font-weight: 400;
  color: #64748b;
}

.cs-stat {
  font-size: 12px;
  color: #64748b;
  white-space: nowrap;
}

.cs-stat b {
  color: #0f172a;
  font-weight: 600;
  margin-right: 2px;
  font-variant-numeric: tabular-nums;
}

.tv-type-plain {
  font-size: 12px;
  color: #475569;
  white-space: nowrap;
}

.cd-code { max-width: 100%; overflow: hidden; text-overflow: ellipsis; }
@container ontology (max-width: 1450px) {
  .model-rail { flex-direction: column; width: 240px; flex: none; }
  .model-rail .panel-ns, .model-rail .panel-left { width: 100%; min-height: 0; }
  .model-rail .panel-left { flex: 1; }
  .model-rail .panel-ns { height: clamp(145px, 21vh, 206px); padding: 10px; }
  .panel-ns .panel-title-row { padding: 0 4px 6px; margin-bottom: 4px; }
  .panel-ns .panel-caption, .panel-ns .ns-tree-hint { display: none; }
  .ns-legend { border: 0; padding: 2px 3px 4px; margin-bottom: 2px; }
  .table-mode .panel-ns { height: 100%; }
  .toolbar-left, .toolbar-right { gap: 6px; }
  .toolbar .el-button:not(.is-link) { padding-inline: 10px; }
  .domain-pick { padding-right: 0; }
}
@container ontology (max-width: 1100px) {
  .model-rail { width: 216px; }
  .model-rail .panel-left { padding: 12px 8px; }
  .panel-right { width: 282px; padding: 12px; }
  .workbench { gap: 8px; }
  .ns-legend { display: none; }
}
@container ontology (min-width: 968px) and (max-width: 1140px) {
  .domain-selector { width: 148px; }
  .domain-action, .domain-mark { display: none; }
  .toolbar { padding-inline: 10px; gap: 6px; }
  .toolbar-left, .toolbar-right { gap: 5px; }
  .toolbar .el-button:not(.is-link) { padding-inline: 8px; }
  .toolbar .el-button.is-link { padding-inline: 2px; }
}
@media (max-height: 775px) {
  .model-rail .panel-ns { height: 138px; }
  .model-rail .panel-title-row { padding: 0 4px 6px; margin-bottom: 6px; }
  .model-rail .panel-caption, .model-rail .ns-legend { display: none; }
  .model-rail .panel-section + .panel-section { margin-top: 10px; padding-top: 10px; }
  .table-mode .model-rail .panel-ns { height: 100%; }
}
@container ontology (max-width: 930px) {
  .has-detail .model-rail { display: none; }
  .toolbar { gap: 6px; }
}
@container ontology (max-width: 690px) {
  .workbench { flex-direction: column; overflow: auto; }
  .model-rail { width: 100%; flex-direction: row; height: 170px; }
  .model-rail .panel-ns { width: 37%; height: 100%; }
  .canvas-wrap { flex: none; min-height: 440px; }
  .has-detail .canvas-wrap { min-height: 320px; height: 48%; }
  .workbench .panel-right { width: 100%; flex: none; overflow: visible; }
  .toolbar { max-height: 130px; overflow: auto; }
}
@container canvas (max-width: 630px) {
  .canvas-head { padding: 9px 10px; }
  .canvas-bar { padding: 6px 10px; gap: 6px; }
  .canvas-stats { gap: 5px; }
  .cs-chip { padding: 3px 6px; }
  .view-btn { padding: 5px 7px; }
  .cd-desc { max-width: 72cqw; }
}
@container canvas (max-width: 550px) {
  .canvas-head { flex-wrap: nowrap; }
  .cd-desc, .cd-code, .cd-ns-tag, .cs-chip { display: none; }
  .canvas-domain { flex: 1; }
  .canvas-stats { flex-shrink: 0; }
}
@container canvas (max-width: 445px) {
  .view-btn > .el-icon, .cd-desc, .cd-code, .cd-ns-tag, .cs-chip { display: none; }
  .view-btn { padding: 5px; }
  .canvas-domain { flex: 1; }
  .canvas-tools { left: 8px; bottom: 8px; }
}
/* ============ P1-2 变更与发布工作流 ============ */

.gov-page {
  display: flex;
  flex-direction: column;
}

.gov-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid #eef2f7;
}

.gov-title {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  line-height: 1.3;
}

.gov-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #64748b;
  line-height: 1.6;
}

.gov-head-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  flex-wrap: wrap;
}

.gov-pending-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  font-weight: 600;
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fde68a;
  padding: 3px 9px;
  border-radius: 999px;
  white-space: nowrap;
}

.gov-tabs {
  margin-top: 4px;
}

.gov-tabs :deep(.el-tabs__header) {
  margin-bottom: 12px;
}

.gov-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.gov-tab-count {
  font-style: normal;
  font-size: 10px;
  font-weight: 700;
  color: #fff;
  background: #f59e0b;
  padding: 0 5px;
  border-radius: 999px;
  line-height: 15px;
}

.gov-alert {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  padding: 8px 12px;
  margin-bottom: 10px;
  border-radius: 9px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  font-size: 12px;
  color: #92400e;
  line-height: 1.5;
}

.gov-pending-card {
  padding: 12px 14px;
  border-radius: 12px;
  background: linear-gradient(135deg, #fffbeb 0%, #fff7ed 100%);
  border: 1px solid #fcd34d;
  margin-bottom: 12px;
}

.gp-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.gp-tag {
  font-size: 10px;
  font-weight: 700;
  color: #fff;
  background: #f59e0b;
  padding: 2px 7px;
  border-radius: 5px;
  letter-spacing: 0.3px;
}

.gp-label {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
  font-family: Consolas, Menlo, monospace;
}

.gp-summary {
  font-size: 12px;
  color: #78350f;
}

.gp-meta {
  margin-top: 6px;
  font-size: 11px;
  color: #92400e;
  opacity: 0.85;
  line-height: 1.6;
}

.gp-note {
  margin-top: 6px;
  font-size: 12px;
  color: #78350f;
  line-height: 1.6;
  word-break: break-word;
}

.gp-warn,
.chg-draftwarn {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  margin-top: 8px;
  padding: 6px 9px;
  border-radius: 7px;
  background: #fef3c7;
  border: 1px solid #fde68a;
  font-size: 11px;
  color: #92400e;
  line-height: 1.6;
}

.gp-warn .el-icon,
.chg-draftwarn .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}

.gp-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}

.gp-actions .el-button + .el-button {
  margin-left: 0;
}

.gp-wait {
  font-size: 11px;
  color: #92400e;
}

.gov-card {
  padding: 12px 14px;
  border: 1px solid #e8ecf3;
  border-radius: 12px;
  background: #fff;
  margin-bottom: 12px;
}

.gov-submit-card {
  background: #fbfcfe;
}

.gov-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.gov-card-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.gov-card-title {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
}

.gov-base {
  font-size: 10px;
  color: #64748b;
  background: #f1f5f9;
  padding: 2px 7px;
  border-radius: 999px;
}

.gov-stat-chips {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.gsc {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
}

.gsc.add { color: #15803d; background: #ecfdf5; border: 1px solid #bbf7d0; }
.gsc.upd { color: #b45309; background: #fffbeb; border: 1px solid #fde68a; }
.gsc.del { color: #b91c1c; background: #fef2f2; border: 1px solid #fecaca; }

.gov-nochange {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #64748b;
  padding: 6px 2px;
  line-height: 1.6;
}

.gov-nochange .el-icon {
  color: #22c55e;
  font-size: 15px;
}

.gov-form-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.gov-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 8px;
}

.gov-form-row .gov-field {
  margin-top: 0;
}

.gov-field label {
  font-size: 11px;
  color: #64748b;
  font-weight: 500;
}

.gov-field .el-input,
.gov-field .el-textarea {
  width: 100%;
}

.gov-submit-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 12px;
}

.gov-submit-hint {
  flex: 1;
  min-width: 200px;
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.6;
}

.gov-hint-line {
  font-size: 12px;
  color: #94a3b8;
  padding: 8px 2px;
}

.gov-filter-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.gov-mine-tip {
  font-size: 11px;
  font-weight: 600;
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fde68a;
  padding: 2px 8px;
  border-radius: 999px;
}

.gov-empty {
  padding: 26px 0;
  text-align: center;
  font-size: 12px;
  color: #94a3b8;
}

.chg-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.chg-card {
  padding: 12px 14px;
  border: 1px solid #e8ecf3;
  border-radius: 12px;
  background: #fff;
  border-left: 3px solid #cbd5e1;
}

.chg-card.st-pending { border-left-color: #f59e0b; background: #fffdf7; }
.chg-card.st-approved { border-left-color: #22c55e; }
.chg-card.st-rejected { border-left-color: #ef4444; }

.chg-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.chg-head-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
  min-width: 0;
}

.chg-tag {
  font-size: 12px;
  font-weight: 700;
  color: #3730a3;
  background: #eef2ff;
  padding: 1px 7px;
  border-radius: 5px;
  font-family: Consolas, Menlo, monospace;
  white-space: nowrap;
}

.chg-summary {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
}

.chg-id {
  font-size: 10px;
  color: #94a3b8;
  font-family: Consolas, Menlo, monospace;
  flex-shrink: 0;
}

.chg-meta {
  margin-top: 6px;
  font-size: 11px;
  color: #64748b;
  line-height: 1.7;
}

.chg-note {
  margin-top: 5px;
  font-size: 12px;
  color: #334155;
  line-height: 1.6;
  word-break: break-word;
}

.chg-published {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  margin-top: 6px;
  padding: 3px 8px;
  border-radius: 7px;
  background: #ecfdf5;
  border: 1px solid #bbf7d0;
  color: #15803d;
  font-size: 11px;
}

.chg-published b {
  font-family: Consolas, Menlo, monospace;
  font-size: 12px;
}

.chg-comment {
  margin-top: 7px;
  padding: 7px 9px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  font-size: 12px;
  color: #334155;
  line-height: 1.6;
  word-break: break-word;
}

.chg-comment-label {
  font-size: 10px;
  font-weight: 600;
  color: #64748b;
  background: #e2e8f0;
  padding: 1px 6px;
  border-radius: 4px;
  margin-right: 6px;
}

.chg-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 9px;
}

.chg-actions .el-button + .el-button {
  margin-left: 0;
}

.chg-diff {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed #e2e8f0;
}

/* ---- 数据修复草稿 / 待审批 / 记录（P1 采纳为修复建议） ---- */
.gov-pending-chip.fix {
  color: #1d4ed8;
  background: #eff6ff;
  border-color: #bfdbfe;
}

.gov-pending-card.fix-pending {
  background: linear-gradient(135deg, #eff6ff 0%, #f8fbff 100%);
  border-color: #bfdbfe;
}

.gov-pending-card.fix-pending .gp-summary { color: #1e3a8a; }
.gov-pending-card.fix-pending .gp-meta,
.gov-pending-card.fix-pending .gp-wait { color: #1e40af; }
.gov-pending-card.fix-pending .gp-note { color: #1e3a8a; }

.gp-tag.fix { background: #3b6cf6; }

.gp-fix-wrap {
  margin-top: 8px;
  padding: 8px 10px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.78);
  border: 1px solid #dbeafe;
}

.gov-draft-card { border-color: #dbeafe; }

.draft-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 10px;
  border: 1px solid #e8ecf3;
  border-radius: 10px;
  background: #fbfcff;
}

.draft-row + .draft-row { margin-top: 8px; }

.draft-row-main { min-width: 0; }

.draft-row-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
}

.draft-row-summary {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  word-break: break-word;
}

.draft-row-meta {
  margin-top: 4px;
  font-size: 11px;
  color: #64748b;
  line-height: 1.6;
}

.draft-row-ops {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.draft-row-ops .el-button + .el-button { margin-left: 0; }

.chg-tag.fix {
  color: #1d4ed8;
  background: #dbeafe;
  font-family: inherit;
}

.chg-card.st-draft { border-left-color: #3b6cf6; background: #f8faff; }

.chg-published.fix {
  background: #eff6ff;
  border-color: #bfdbfe;
  color: #1d4ed8;
}

.dec-fix-wrap {
  margin: 8px 0 10px;
  max-height: 240px;
  overflow-y: auto;
  padding: 8px 10px;
  border: 1px solid #e8ecf3;
  border-radius: 10px;
  background: #fbfcfe;
}

.dec-card {
  padding: 10px 12px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  margin-bottom: 10px;
}

.dec-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.dec-summary {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
}

.dec-meta {
  margin-top: 4px;
  font-size: 11px;
  color: #64748b;
  line-height: 1.6;
}

.dec-note {
  margin-top: 4px;
  font-size: 12px;
  color: #334155;
  line-height: 1.6;
  word-break: break-word;
}

.dec-alert {
  margin-bottom: 10px;
}
</style>
