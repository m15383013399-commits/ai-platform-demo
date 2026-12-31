<script setup>
defineOptions({ name: 'Workflow' })
import { ref, reactive, computed, watch, onMounted, onUnmounted, onActivated, onDeactivated, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Plus, Refresh, CaretRight, Delete, Promotion, Key, Clock, CopyDocument,
  VideoPlay, Collection, Share, Tools, Cpu, Operation, Finished, Aim, ArrowRight, ArrowDown, ArrowLeft,
  RefreshLeft, RefreshRight, MagicStick, Upload, Download, Stamp, Grid,
} from '@element-plus/icons-vue'
import { VueFlow, Handle, Position, MarkerType, useVueFlow } from '@vue-flow/core'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import {
  listWorkflows, getWorkflowOptions, createWorkflow, updateWorkflow, deleteWorkflow,
  runWorkflow, listWorkflowRuns, getWorkflowRun, publishWorkflow, unpublishWorkflow, resetWorkflowKey,
  listApprovalTodo, listApprovals, decideApproval,
} from '../api/workflow'
import { hasPerm } from '../store/auth'
import NodeRunItem from '../components/NodeRunItem.vue'

const { fitView, screenToFlowCoordinate } = useVueFlow()

const canEdit = computed(() => hasPerm('workflow:edit'))

const ICONS = { VideoPlay, Collection, Share, Tools, Cpu, Operation, Finished, Stamp, Refresh, Grid }
const NODE_META = {
  start: { label: '开始', icon: 'VideoPlay', desc: '流程入口：输入问题 question，全局唯一' },
  kb: { label: '知识库检索', icon: 'Collection', desc: 'BM25 / 向量混合检索一个或多个知识库片段' },
  ont: { label: '本体检索', icon: 'Share', desc: '按问题召回本体实体与关系' },
  tool: { label: '工具', icon: 'Tools', desc: '调用内置工具或 HTTP 工具' },
  llm: { label: '大模型', icon: 'Cpu', desc: '汇总上游上下文并生成回答' },
  condition: { label: '条件分支', icon: 'Operation', desc: '按判断值从「是 / 否」出口分支' },
  approval: { label: '人工审批', icon: 'Stamp', desc: '暂停流程，等待指定角色审批后继续' },
  loop: { label: '循环', icon: 'Refresh', desc: '按次数 / 列表 / 条件重复执行子流程（子画布编辑）' },
  parallel: { label: '并行', icon: 'Grid', desc: '并行执行 2~4 个分支子流程后汇聚（子画布编辑）' },
  subflow: { label: '子工作流', icon: 'Share', desc: '调用另一个已发布工作流（嵌套 ≤2 层，支持入参映射与超时）' },
  output: { label: '输出', icon: 'Finished', desc: '组装流程的最终输出文本' },
}
const NODE_TYPES = ['start', 'kb', 'ont', 'tool', 'llm', 'condition', 'approval', 'loop', 'parallel', 'subflow', 'output']
const ID_PREFIX = { start: 'start', kb: 'kb_', ont: 'ont_', tool: 'tool_', llm: 'llm_', condition: 'cond_', approval: 'appr_', loop: 'lp_', parallel: 'par_', subflow: 'sub_', output: 'out_' }
const NODE_VARS = {
  start: ['question', 'input'],
  kb: ['text', 'count', 'query'],
  ont: ['text', 'count', 'edgeCount'],
  tool: ['result', 'text'],
  llm: ['text', 'count', 'model'],
  condition: ['branch'],
  approval: ['decision', 'comment', 'approver', 'text'],
  loop: ['iteration', 'index', 'total', 'item', 'itemText', 'text', 'count'],
  parallel: ['text', 'count', 'total'],
  subflow: ['text', 'answer', 'runId', 'status', 'workflowName', 'workflowCode'],
  output: ['text'],
}
/** 与后端 WorkflowEngine.MAX_SUBGRAPH_DEPTH 一致：容器最多嵌套 2 层 */
const SUBGRAPH_MAX_DEPTH = 2
/** 子画布允许的节点类型（不含开始；可放人工审批，容器受嵌套层数限制） */
const SUB_BASE_TYPES = ['kb', 'ont', 'tool', 'llm', 'condition', 'approval', 'output']
const CONTAINER_TYPES = ['loop', 'parallel']
const OPERATORS = [
  { value: 'CONTAINS', label: '包含（CONTAINS）' },
  { value: 'NOT_CONTAINS', label: '不包含（NOT_CONTAINS）' },
  { value: 'EQUALS', label: '等于（EQUALS）' },
  { value: 'NOT_EQUALS', label: '不等于（NOT_EQUALS）' },
  { value: 'GT', label: '大于（GT）' },
  { value: 'GTE', label: '大于等于（GTE）' },
  { value: 'LT', label: '小于（LT）' },
  { value: 'LTE', label: '小于等于（LTE）' },
  { value: 'EMPTY', label: '为空（EMPTY）' },
  { value: 'NOT_EMPTY', label: '不为空（NOT_EMPTY）' },
]

const list = ref([])
const loading = ref(false)
const keyword = ref('')
const options = reactive({ models: [], kbs: [], domains: [], tools: [], roles: [], workflows: [] })
const currentId = ref(null)
const current = ref(null)
const nodes = ref([])
const edges = ref([])
const dirty = ref(false)
const saving = ref(false)
const running = ref(false)
const publishing = ref(false)
const selectedNodeId = ref(null)
const selectedEdgeId = ref(null)
const canvasRef = ref(null)

// 人工审批待办
const pendingCount = ref(0)
const approvalDlg = reactive({ visible: false, tab: 'PENDING', list: [], loading: false, deciding: null, comments: {} })

let suppressDirty = false
let dirtyTimer = null

const filteredList = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return list.value
  return list.value.filter(
    (w) => (w.name || '').toLowerCase().includes(k) || (w.code || '').toLowerCase().includes(k),
  )
})
const stats = computed(() => ({
  total: list.value.length,
  published: list.value.filter((w) => w.status === 1).length,
  draft: list.value.filter((w) => w.status === 0).length,
}))
const selectedNode = computed(() => nodes.value.find((n) => n.id === selectedNodeId.value) || null)
const selectedEdge = computed(() => edges.value.find((e) => e.id === selectedEdgeId.value) || null)
const hasStart = computed(() => nodes.value.some((n) => n.type === 'start'))
const paletteItems = computed(() => {
  const depth = subCrumbs.value.length
  return NODE_TYPES.filter((t) => {
    if (depth === 0) return true
    if (t === 'start') return false
    if (CONTAINER_TYPES.includes(t) && depth >= SUBGRAPH_MAX_DEPTH) return false
    return true
  }).map((t) => ({ type: t, ...NODE_META[t] }))
})
const apiUrl = computed(() => `${window.location.origin}${import.meta.env.BASE_URL}api/open/workflows/${current.value?.code || ''}/run`)
const VAR_QUESTION = '{{start.question}}'
const VAR_LLM_TEXT = '{{llm_1.text}}'
const LOOP_ITER_VAR = '{{lp_1.iteration}}'
const LOOP_ITEM_VAR = '{{lp_1.item}}'
const PAR_MERGE_PLACEHOLDER = '{{par_1.branches.b1.text}}\n---\n{{par_1.branches.b2.text}}'
const REQ_BODY_EXAMPLE = '{\n  "question": "哪些合同存在异常？"\n}'
const RESP_EXAMPLE = '{\n  "code": 0,\n  "data": {\n    "runId": 1,\n    "status": "SUCCESS",\n    "outputText": "...",\n    "durationMs": 1234\n  }\n}'
const apiCurl = computed(() => {
  const key = current.value?.apiKey || 'YOUR_API_KEY'
  return `curl -X POST "${apiUrl.value}" -H "Content-Type: application/json" -H "X-API-Key: ${key}" -d '{"question":"哪些合同存在异常？"}'`
})

// ---------------- 图模型 ----------------

function clampInt(v, min, max, dflt) {
  const n = Number(v)
  if (!Number.isFinite(n)) return dflt
  return Math.min(max, Math.max(min, Math.round(n)))
}

/** 归一化条件规则集合（condition 节点 / loop 退出条件共用）：兼容旧版 left/operator/right */
function normalizeRuleSet(raw, ensureOne = false) {
  const legacy = raw && typeof raw === 'object' ? raw : {}
  let rules = Array.isArray(legacy.rules) ? legacy.rules : []
  rules = rules
    .filter((r) => r && typeof r === 'object')
    .map((r) => ({
      left: r.left == null ? '' : String(r.left),
      operator: r.operator || 'CONTAINS',
      right: r.right == null ? '' : String(r.right),
    }))
  if (!rules.length && legacy.operator) {
    rules = [
      {
        left: legacy.left == null ? '' : String(legacy.left),
        operator: legacy.operator || 'CONTAINS',
        right: legacy.right == null ? '' : String(legacy.right),
      },
    ]
  }
  if (!rules.length && ensureOne) rules = [{ left: '', operator: 'CONTAINS', right: '' }]
  return { logic: legacy.logic === 'OR' ? 'OR' : 'AND', rules }
}

/** 子流程默认图：单个输出节点（可运行的最小合法子流程） */
function defaultSubGraph(template = '') {
  return {
    nodes: [{ id: 'sub_out_1', type: 'output', label: '输出', x: 320, y: 160, config: { template } }],
    edges: [],
  }
}

function defaultConfig(type, nodeId) {
  switch (type) {
    case 'kb':
      return { query: '{{start.question}}', kbIds: [], topK: 4, retryCount: 0 }
    case 'ont':
      return { query: '{{start.question}}', domainIds: [], limit: 8, retryCount: 0 }
    case 'tool':
      return { toolId: null, args: {}, retryCount: 0 }
    case 'llm':
      return { modelId: null, systemPrompt: '', userPrompt: '', contextMode: 'auto', retryCount: 0 }
    case 'condition':
      return { logic: 'AND', rules: [{ left: '', operator: 'CONTAINS', right: '' }] }
    case 'approval':
      return { roleCode: 'ORG_ADMIN', description: '', retryCount: 0 }
    case 'loop': {
      const id = nodeId || 'lp_1'
      return {
        mode: 'COUNT',
        count: 3,
        items: '',
        maxIterations: 10,
        collect: 'append',
        breakRules: { logic: 'AND', rules: [] },
        subGraph: defaultSubGraph(`第 {{${id}.iteration}} 轮`),
      }
    }
    case 'parallel':
      return {
        branches: [
          { key: 'b1', label: '分支 1', subGraph: defaultSubGraph('分支 b1 完成') },
          { key: 'b2', label: '分支 2', subGraph: defaultSubGraph('分支 b2 完成') },
        ],
        join: 'ALL',
        nOfM: 1,
        failMode: 'FAIL_FAST',
        timeoutMs: 60000,
        mergeTemplate: '',
      }
    case 'subflow':
      return { workflowId: null, question: '{{start.question}}', inputMapping: {}, timeoutMs: 60000, retryCount: 0 }
    case 'output':
      return { template: '' }
    default:
      return {}
  }
}

/** 归一化子流程（canonical {nodes:[{id,type,label,x,y,config}], edges:[{id,source,target,sourceHandle}]}） */
function normalizeSubGraph(raw) {
  const g = raw && typeof raw === 'object' ? raw : {}
  const rawNodes = Array.isArray(g.nodes) ? g.nodes : []
  // 子流程内不允许开始节点（与后端校验一致，加载时丢弃）；人工审批允许放在子流程内
  const kept = rawNodes.filter((n) => n && n.id && n.type && n.type !== 'start' && NODE_TYPES.includes(n.type))
  const typeMap = {}
  kept.forEach((n) => {
    typeMap[n.id] = n.type
  })
  const nodesOut = kept.map((n) => ({
    id: String(n.id),
    type: n.type,
    label: n.label || NODE_META[n.type]?.label || n.type,
    x: Number(n.x) || 0,
    y: Number(n.y) || 0,
    config: normalizeNodeConfig(n.type, n.config, String(n.id)),
  }))
  const edgesOut = (Array.isArray(g.edges) ? g.edges : [])
    .filter((e) => e && typeMap[e.source] && typeMap[e.target])
    .map((e) => ({
      id: e.id || `e_${e.source}_${e.target}_${e.sourceHandle || 'out'}`,
      source: e.source,
      target: e.target,
      sourceHandle: typeMap[e.source] === 'condition' ? e.sourceHandle || null : null,
      targetHandle: null,
    }))
  return { nodes: nodesOut, edges: edgesOut }
}

/** 归一化节点配置：补齐默认值，条件/循环退出条件迁移为 rules 数组，容器子流程递归归一化 */
function normalizeNodeConfig(type, raw, nodeId) {
  const cfg = { ...defaultConfig(type, nodeId), ...(raw || {}) }
  if (type === 'tool' && (!cfg.args || typeof cfg.args !== 'object' || Array.isArray(cfg.args))) {
    cfg.args = {}
  }
  if (type === 'tool') {
    // 历史数据中数值型工具参数可能存成字符串（如 domainId: "6"），归一化为数字以便下拉框回显
    const t = options.tools.find((x) => x.id === cfg.toolId)
    for (const p of t?.params || []) {
      if (p.type !== 'integer' && p.type !== 'number') continue
      const v = cfg.args[p.name]
      if (typeof v === 'string' && /^-?\d+(\.\d+)?$/.test(v.trim())) cfg.args[p.name] = Number(v.trim())
    }
  }
  if (type === 'condition') {
    cfg.rules = normalizeRuleSet(raw || {}, true).rules
    cfg.logic = (raw && raw.logic) === 'OR' ? 'OR' : 'AND'
  }
  if (type === 'loop') {
    const mode = String(cfg.mode || 'COUNT').trim().toUpperCase()
    cfg.mode = ['COUNT', 'FOR_EACH', 'CONDITION'].includes(mode) ? mode : 'COUNT'
    cfg.count = clampInt(cfg.count, 1, 20, 3)
    if (Array.isArray(cfg.items)) cfg.items = JSON.stringify(cfg.items)
    else cfg.items = cfg.items == null ? '' : String(cfg.items)
    cfg.maxIterations = clampInt(cfg.maxIterations, 1, 20, 10)
    cfg.collect = cfg.collect === 'last' ? 'last' : 'append'
    cfg.breakRules = normalizeRuleSet(cfg.breakRules, false)
    cfg.subGraph = normalizeSubGraph(cfg.subGraph)
  }
  if (type === 'parallel') {
    let branches = Array.isArray(cfg.branches) ? cfg.branches.filter((b) => b && typeof b === 'object') : []
    if (!branches.length) branches = defaultConfig('parallel').branches
    cfg.branches = branches.map((b, i) => ({
      key: b.key == null || String(b.key).trim() === '' ? `b${i + 1}` : String(b.key).trim(),
      label: b.label == null || String(b.label).trim() === '' ? `分支 ${i + 1}` : String(b.label),
      subGraph: normalizeSubGraph(b.subGraph),
    }))
    const join = String(cfg.join || 'ALL').trim().toUpperCase()
    cfg.join = ['ALL', 'ANY', 'N_OF_M'].includes(join) ? join : 'ALL'
    cfg.nOfM = clampInt(cfg.nOfM, 1, Math.max(1, cfg.branches.length), 1)
    cfg.failMode = String(cfg.failMode || 'FAIL_FAST').trim().toUpperCase() === 'COLLECT' ? 'COLLECT' : 'FAIL_FAST'
    cfg.timeoutMs = clampInt(cfg.timeoutMs, 1000, 300000, 60000)
    cfg.mergeTemplate = cfg.mergeTemplate == null ? '' : String(cfg.mergeTemplate)
  }
  return cfg
}

function edgeStyleFrom(branch) {
  return {
    type: 'default',
    markerEnd: MarkerType.ArrowClosed,
    label: branch === 'true' ? '是' : branch === 'false' ? '否' : '',
    style: { stroke: branch === 'false' ? '#94a3b8' : '#3b6cf6', strokeWidth: 1.6 },
    labelStyle: { fill: '#334155', fontSize: 11 },
    labelBgStyle: { fill: '#ffffff', fillOpacity: 0.92 },
  }
}

function makeEdge({ id, source, target, sourceHandle }) {
  const src = nodes.value.find((n) => n.id === source)
  const branch = src && src.type === 'condition' ? sourceHandle || null : null
  return {
    id: id || `e_${Date.now().toString(36)}${Math.random().toString(36).slice(2, 5)}`,
    source,
    target,
    sourceHandle: branch,
    targetHandle: null,
    ...edgeStyleFrom(branch),
  }
}

/** 按 canonical 子图连线构造画布连线（子画布加载时用，不依赖全局 nodes） */
function makeEdgeFrom(e, typeMap) {
  const branch = typeMap[e.source] === 'condition' ? e.sourceHandle || null : null
  return {
    id: e.id || `e_${e.source}_${e.target}_${branch || 'out'}`,
    source: e.source,
    target: e.target,
    sourceHandle: branch,
    targetHandle: null,
    ...edgeStyleFrom(branch),
  }
}

function toFlowNode(n) {
  return {
    id: n.id,
    type: n.type,
    position: { x: Number(n.x) || 0, y: Number(n.y) || 0 },
    data: {
      label: n.label || NODE_META[n.type]?.label || n.type,
      config: normalizeNodeConfig(n.type, n.config, n.id),
    },
  }
}

// ---------------- 子画布（循环 / 并行容器内部图） ----------------
// frameStack 保存逐层进入子画布时上一层的画布节点/连线与入口信息；当前 nodes/edges 始终是正在编辑的那一层。
let frameStack = []
const subCrumbs = ref([])
const inSubgraph = computed(() => subCrumbs.value.length > 0)

/** 把图 JSON 对象（{nodes,edges}）载入顶层画布；applyWorkflow / 撤销重做 / 导入共用 */
function applyGraphObject(g) {
  frameStack = []
  subCrumbs.value = []
  const safe = g && typeof g === 'object' ? g : {}
  const rawNodes = Array.isArray(safe.nodes) ? safe.nodes : []
  const typeMap = {}
  rawNodes.forEach((n) => {
    if (n && n.id) typeMap[n.id] = n.type
  })
  nodes.value = rawNodes
    .filter((n) => n && n.id && n.type && NODE_TYPES.includes(n.type))
    .map(toFlowNode)
  edges.value = (Array.isArray(safe.edges) ? safe.edges : [])
    .filter((e) => e && typeMap[e.source] && typeMap[e.target])
    .map((e) =>
      makeEdgeFrom(
        {
          id: e.id,
          source: e.source,
          target: e.target,
          sourceHandle: typeMap[e.source] === 'condition' ? e.sourceHandle || null : null,
        },
        typeMap,
      ),
    )
  clearSelection()
}

function applyWorkflow(wf) {
  suppressDirty = true
  if (dirtyTimer) clearTimeout(dirtyTimer)
  clipboardNode = null
  current.value = wf
  currentId.value = wf ? wf.id : null
  if (!wf) {
    frameStack = []
    subCrumbs.value = []
    nodes.value = []
    edges.value = []
    baselineSnapshot = ''
    dirty.value = false
    resetHistory('')
    clearSelection()
    return
  }
  let g = {}
  try {
    g = JSON.parse(wf.graphJson || '{}') || {}
  } catch (e) {
    g = {}
  }
  applyGraphObject(g)
  dirty.value = false
  baselineSnapshot = JSON.stringify(serializeGraph())
  resetHistory(baselineSnapshot)
  nextTick(() => {
    dirtyTimer = setTimeout(() => {
      try {
        fitView({ padding: 0.2, minZoom: 0.72 })
      } catch (e) {
        // 忽略
      }
      suppressDirty = false
    }, 350)
  })
}

/** 保存前清洗子流程（canonical 结构）：递归剔除空 breakRules，避免后端把空 map 当作已配置而报错 */
function sanitizeSubGraphForSave(sg) {
  const safe = sg && typeof sg === 'object' ? sg : {}
  return {
    nodes: (Array.isArray(safe.nodes) ? safe.nodes : []).map((n) => ({
      id: n.id,
      type: n.type,
      label: n.label || '',
      x: Math.round(Number(n.x) || 0),
      y: Math.round(Number(n.y) || 0),
      config: sanitizeNodeConfigForSave(n.type, n.config || {}),
    })),
    edges: (Array.isArray(safe.edges) ? safe.edges : []).map((e) => ({
      id: e.id || `e_${e.source}_${e.target}_${e.sourceHandle || 'out'}`,
      source: e.source,
      target: e.target,
      sourceHandle: e.sourceHandle || null,
      targetHandle: null,
    })),
  }
}

function sanitizeNodeConfigForSave(type, cfg) {
  const raw = cfg && typeof cfg === 'object' ? cfg : {}
  if (type === 'loop') {
    const out = { ...raw }
    const br = out.breakRules
    if (!br || !Array.isArray(br.rules) || br.rules.length === 0) delete out.breakRules
    out.subGraph = sanitizeSubGraphForSave(out.subGraph)
    return out
  }
  if (type === 'parallel') {
    const out = { ...raw }
    out.branches = (Array.isArray(out.branches) ? out.branches : []).map((b) => ({
      ...b,
      subGraph: sanitizeSubGraphForSave(b && b.subGraph),
    }))
    return out
  }
  return raw
}

/** 序列化节点配置：循环节点退出条件为空时省略 breakRules（后端把非空 map 视为已配置，缺 rules 会报错） */
function serializeNodeConfig(n) {
  return sanitizeNodeConfigForSave(n.type, n.data?.config || {})
}

function serializeNodes(nodeList) {
  return nodeList.map((n) => ({
    id: n.id,
    type: n.type,
    label: n.data?.label || '',
    x: Math.round(n.position?.x || 0),
    y: Math.round(n.position?.y || 0),
    config: serializeNodeConfig(n),
  }))
}

function serializeEdges(edgeList) {
  return edgeList.map((e) => ({
    id: e.id || `e_${e.source}_${e.target}_${e.sourceHandle || 'out'}`,
    source: e.source,
    target: e.target,
    sourceHandle: e.sourceHandle || null,
    targetHandle: null,
  }))
}

function serializeCurrentLevel() {
  return { nodes: serializeNodes(nodes.value), edges: serializeEdges(edges.value) }
}

function cloneJson(v) {
  return JSON.parse(JSON.stringify(v))
}

/** 把当前子图层写回父层对应容器（或并行分支）的 config，返回新的父层图（不修改入参） */
function injectSub(parentLevel, entry, sub) {
  const node = parentLevel.nodes.find((n) => n.id === entry.nodeId)
  if (!node) return parentLevel
  const cfg = { ...(node.config || {}) }
  if (entry.branchKey) {
    cfg.branches = (Array.isArray(cfg.branches) ? cfg.branches : []).map((b) =>
      b && b.key === entry.branchKey ? { ...b, subGraph: cloneJson(sub) } : b,
    )
  } else {
    cfg.subGraph = cloneJson(sub)
  }
  node.config = cfg
  return parentLevel
}

function serializeGraph() {
  let level = serializeCurrentLevel()
  for (let i = frameStack.length - 1; i >= 0; i--) {
    const f = frameStack[i]
    const parentLevel = { nodes: serializeNodes(f.nodes), edges: serializeEdges(f.edges) }
    level = injectSub(parentLevel, f.entry, level)
  }
  return level
}

// 未保存判断：对比「可保存快照」（节点 id/类型/标签/位置/配置 + 连线），避免 Vue Flow 内部尺寸等变化误报 dirty
let baselineSnapshot = ''
const graphSnapshot = computed(() => JSON.stringify(serializeGraph()))

// ---------------- 撤销 / 重做（画布快照，最多 60 步；Ctrl+Z 撤销，Ctrl+Y / Ctrl+Shift+Z 重做） ----------------
const undoStack = ref([])
const redoStack = ref([])
const canUndo = computed(() => undoStack.value.length > 0)
const canRedo = computed(() => redoStack.value.length > 0)
const MAX_HISTORY = 60
let historyBaseline = ''
let historyTimer = null
let historyApplying = false

function resetHistory(snap) {
  if (historyTimer) {
    clearTimeout(historyTimer)
    historyTimer = null
  }
  undoStack.value = []
  redoStack.value = []
  historyBaseline = snap || ''
}

/** 把当前画布状态提交为一步历史（有变化才记录） */
function commitHistory() {
  if (historyTimer) {
    clearTimeout(historyTimer)
    historyTimer = null
  }
  if (historyApplying || !current.value) return
  const snap = graphSnapshot.value
  if (snap === historyBaseline) return
  if (historyBaseline) {
    undoStack.value.push(historyBaseline)
    if (undoStack.value.length > MAX_HISTORY) undoStack.value.shift()
  }
  redoStack.value = []
  historyBaseline = snap
}

watch(graphSnapshot, (snap) => {
  if (!suppressDirty && current.value && !historyApplying) dirty.value = snap !== baselineSnapshot
  if (suppressDirty || historyApplying || !current.value) return
  if (historyTimer) clearTimeout(historyTimer)
  historyTimer = setTimeout(() => {
    historyTimer = null
    commitHistory()
  }, 400)
})

function applyHistorySnapshot(snap) {
  let g
  try {
    g = JSON.parse(snap || '{}') || {}
  } catch (e) {
    return
  }
  historyApplying = true
  applyGraphObject(g)
  historyBaseline = graphSnapshot.value
  dirty.value = historyBaseline !== baselineSnapshot
  nextTick(() => {
    historyApplying = false
  })
}

function undo() {
  if (!canEdit.value || !current.value) return
  commitHistory()
  if (!undoStack.value.length) return
  const prev = undoStack.value.pop()
  redoStack.value.push(historyBaseline)
  applyHistorySnapshot(prev)
}

function redo() {
  if (!canEdit.value || !current.value) return
  commitHistory()
  if (!redoStack.value.length) return
  const next = redoStack.value.pop()
  undoStack.value.push(historyBaseline)
  applyHistorySnapshot(next)
}

function onGlobalKeydown(e) {
  if (!current.value || !canEdit.value) return
  if (runDlg.visible || metaDlg.visible || apiDlg.visible || runsDlg.visible) return
  const t = e.target
  const tag = t && t.tagName ? String(t.tagName).toLowerCase() : ''
  if (tag === 'input' || tag === 'textarea' || tag === 'select' || (t && t.isContentEditable)) return
  if (!(e.ctrlKey || e.metaKey) || e.altKey) return
  const k = String(e.key || '').toLowerCase()
  if (k === 'z' && !e.shiftKey) {
    e.preventDefault()
    undo()
  } else if ((k === 'z' && e.shiftKey) || k === 'y') {
    e.preventDefault()
    redo()
  } else if (k === 'c' && !e.shiftKey) {
    if (selectedNode.value) {
      e.preventDefault()
      copySelectedNode()
    }
  } else if (k === 'v' && !e.shiftKey) {
    if (clipboardNode) {
      e.preventDefault()
      pasteNode()
    }
  }
}

function syncListItem(wf) {
  const i = list.value.findIndex((x) => x.id === wf.id)
  if (i >= 0) list.value[i] = wf
  if (current.value && current.value.id === wf.id) current.value = wf
}

// ---------------- 列表 / 加载 ----------------

async function loadOptions() {
  try {
    const opts = (await getWorkflowOptions()) || {}
    options.models = opts.models || []
    options.kbs = opts.kbs || []
    options.domains = opts.domains || []
    options.tools = opts.tools || []
    options.roles = opts.roles || []
    options.workflows = opts.workflows || []
  } catch (e) {
    // 拦截器已提示
  }
}

async function refreshList() {
  loading.value = true
  try {
    const rows = (await listWorkflows()) || []
    list.value = rows
    if (currentId.value) {
      const keep = rows.find((w) => w.id === currentId.value)
      if (keep && !dirty.value) applyWorkflow(keep)
      else if (keep) current.value = { ...current.value, ...keep, graphJson: current.value.graphJson }
      else applyWorkflow(null)
    } else if (rows.length) {
      applyWorkflow(rows[0])
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

async function selectWorkflow(wf) {
  if (!wf || currentId.value === wf.id) return
  if (dirty.value && canEdit.value) {
    try {
      await ElMessageBox.confirm('当前工作流有未保存的修改，切换后将丢失，是否继续？', '提示', {
        type: 'warning',
        confirmButtonText: '继续切换',
        cancelButtonText: '取消',
      })
    } catch (e) {
      return
    }
  }
  applyWorkflow(wf)
}

function bindGlobalKeys() {
  window.addEventListener('keydown', onGlobalKeydown)
}

onMounted(async () => {
  bindGlobalKeys()
  await loadOptions()
  await refreshList()
  loadPendingCount()
})

// 开启页面缓存时，失活期间不响应全局快捷键
onActivated(bindGlobalKeys)
onDeactivated(() => window.removeEventListener('keydown', onGlobalKeydown))

async function loadPendingCount() {
  try {
    const res = await listApprovalTodo('PENDING')
    pendingCount.value = (res || []).length
  } catch (e) { /* 拦截器已提示 */ }
}

function apprStatusText(s) {
  return s === 'PENDING' ? '待审批' : s === 'APPROVED' ? '已通过' : s === 'REJECTED' ? '已驳回' : '已取消'
}
function apprStatusClass(s) {
  return s === 'PENDING' ? 'wait' : s === 'APPROVED' ? 'ok' : 'bad'
}

async function openApprovals() {
  approvalDlg.visible = true
  approvalDlg.tab = 'PENDING'
  await loadApprovals()
}

async function loadApprovals() {
  approvalDlg.loading = true
  try {
    const res = approvalDlg.tab === 'ALL'
      ? await listApprovals()
      : await listApprovalTodo(approvalDlg.tab)
    approvalDlg.list = res || []
    if (approvalDlg.tab === 'PENDING') pendingCount.value = approvalDlg.list.length
  } catch (e) {
    approvalDlg.list = []
  } finally {
    approvalDlg.loading = false
  }
}

async function onDecide(a, decision) {
  if (decision === 'REJECT') {
    try {
      await ElMessageBox.confirm('确认驳回该审批？工作流将被终止。', '驳回确认', { type: 'warning' })
    } catch (e) { return }
  }
  approvalDlg.deciding = a.id
  try {
    const res = await decideApproval(a.id, { decision, comment: approvalDlg.comments[a.id] || '' })
    ElMessage.success(decision === 'APPROVE' ? '已通过，工作流继续执行' : '已驳回，工作流终止')
    if (res) {
      // 若当前正查看该运行详情，刷新
      if (runDlg.result && runDlg.result.id === res.id) runDlg.result = res
    }
    await loadApprovals()
  } catch (e) {
    // 拦截器已提示
  } finally {
    approvalDlg.deciding = null
  }
}

onUnmounted(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
  if (historyTimer) clearTimeout(historyTimer)
  if (dirtyTimer) clearTimeout(dirtyTimer)
})

// ---------------- 画布操作 ----------------

function clearSelection() {
  selectedNodeId.value = null
  selectedEdgeId.value = null
}

function onNodeClick({ node }) {
  selectedNodeId.value = node.id
  selectedEdgeId.value = null
}

function onEdgeClick({ edge }) {
  selectedEdgeId.value = edge.id
  selectedNodeId.value = null
}

/** 生成当前层未使用的新节点 id（排除祖先容器 id：子流程节点 id 不能与父容器 id 相同） */
function nextNodeId(type) {
  if (type === 'start') return 'start'
  const prefix = ID_PREFIX[type] || `${type}_`
  const reserved = new Set(frameStack.map((f) => f.entry.nodeId))
  let i = 1
  while (nodes.value.some((n) => n.id === `${prefix}${i}`) || reserved.has(`${prefix}${i}`)) i++
  return `${prefix}${i}`
}

function addNode(type, dropPoint) {
  if (!canEdit.value) return
  const depth = frameStack.length
  if (depth > 0 && type === 'start') {
    ElMessage.warning('子流程中不能添加开始节点')
    return
  }
  if (depth > 0 && CONTAINER_TYPES.includes(type) && depth >= SUBGRAPH_MAX_DEPTH) {
    ElMessage.warning(`容器节点最多嵌套 ${SUBGRAPH_MAX_DEPTH} 层`)
    return
  }
  if (type === 'start' && hasStart.value) {
    ElMessage.warning('工作流只能有一个开始节点')
    return
  }
  const id = nextNodeId(type)
  let pos = { x: 160 + (nodes.value.length % 4) * 70, y: 130 + (nodes.value.length % 5) * 50 }
  try {
    if (screenToFlowCoordinate) {
      let pt = null
      if (dropPoint) {
        // 拖拽落点：按鼠标位置居中放置（节点约 170×56）
        pt = { x: dropPoint.x, y: dropPoint.y }
      } else {
        const rect = canvasRef.value?.getBoundingClientRect()
        if (rect) {
          pt = {
            x: rect.left + rect.width / 2 + ((nodes.value.length % 3) - 1) * 40,
            y: rect.top + rect.height / 2 + ((nodes.value.length % 4) - 1.5) * 32,
          }
        }
      }
      if (pt) {
        const c = screenToFlowCoordinate(pt)
        pos = { x: Math.round(c.x - 85), y: Math.round(c.y - 28) }
      }
    }
  } catch (e) {
    // 用默认位置
  }
  nodes.value.push({
    id,
    type,
    position: pos,
    data: { label: NODE_META[type]?.label || type, config: defaultConfig(type, id) },
  })
  selectedNodeId.value = id
  selectedEdgeId.value = null
  dirty.value = true
}

// ---------------- 调色板拖拽添加节点 ----------------
const WF_DRAG_MIME = 'application/x-wf-node'
const dragOverCanvas = ref(false)

function paletteDisabled(item) {
  return item?.type === 'start' && (hasStart.value || inSubgraph.value)
}

function onPaletteDragStart(e, type) {
  if (!canEdit.value) {
    e.preventDefault()
    return
  }
  try {
    e.dataTransfer.effectAllowed = 'copy'
    e.dataTransfer.setData(WF_DRAG_MIME, type)
    e.dataTransfer.setData('text/plain', type)
  } catch (err) {
    // ignore
  }
}

function onPaletteDragEnd() {
  dragOverCanvas.value = false
}

function onCanvasDragOver(e) {
  if (!canEdit.value) return
  dragOverCanvas.value = true
  try {
    e.dataTransfer.dropEffect = 'copy'
  } catch (err) {
    // ignore
  }
}

function onCanvasDragLeave(e) {
  const cur = e.currentTarget
  const next = e.relatedTarget
  if (!cur || !next || !cur.contains(next)) dragOverCanvas.value = false
}

function onCanvasDrop(e) {
  dragOverCanvas.value = false
  if (!canEdit.value) return
  let type = ''
  try {
    const dt = e.dataTransfer
    type = (dt && (dt.getData(WF_DRAG_MIME) || dt.getData('text/plain'))) || ''
  } catch (err) {
    type = ''
  }
  // 只接受当前层调色板可用的节点类型（防外部文本 / 禁止类型拖入）
  if (!type || !paletteItems.value.some((it) => it.type === type && !paletteDisabled(it))) return
  addNode(type, { x: e.clientX, y: e.clientY })
}

// ---------------- 节点复制 / 粘贴（Ctrl+C / Ctrl+V，深拷贝配置与子流程） ----------------
/** 复制的节点暂存：type / label / config / position / srcId + 粘贴偏移计数 */
let clipboardNode = null
let pasteSeq = 0

/** 递归重写字符串中的自引用变量：{{srcId.xxx}} → {{newId.xxx}}（容器复制后子流程 / 分支模板仍指向自身） */
function rewriteVarRefs(v, fromId, toId) {
  if (fromId === toId) return v
  if (typeof v === 'string') {
    if (!v.includes(fromId)) return v
    const re = new RegExp(`\\{\\{\\s*${fromId}\\.`, 'g')
    return v.replace(re, `{{${toId}.`)
  }
  if (Array.isArray(v)) return v.map((x) => rewriteVarRefs(x, fromId, toId))
  if (v && typeof v === 'object') {
    const out = {}
    for (const k of Object.keys(v)) out[k] = rewriteVarRefs(v[k], fromId, toId)
    return out
  }
  return v
}

function copySelectedNode() {
  const n = selectedNode.value
  if (!n || !canEdit.value) return
  if (n.type === 'start') {
    ElMessage.warning('开始节点不可复制（工作流只能有一个开始节点）')
    return
  }
  clipboardNode = {
    type: n.type,
    label: n.data?.label || '',
    config: cloneJson(n.data?.config || {}),
    x: Number(n.position?.x) || 0,
    y: Number(n.position?.y) || 0,
    srcId: n.id,
  }
  pasteSeq = 0
  ElMessage.success(`已复制节点「${n.data?.label || n.id}」，按 Ctrl+V 粘贴`)
}

function pasteNode() {
  if (!canEdit.value || !current.value) return
  if (!clipboardNode) {
    ElMessage.warning('还没有复制的节点，请先选中节点按 Ctrl+C')
    return
  }
  const c = clipboardNode
  const depth = frameStack.length
  if (CONTAINER_TYPES.includes(c.type) && depth >= SUBGRAPH_MAX_DEPTH) {
    ElMessage.warning(`容器节点最多嵌套 ${SUBGRAPH_MAX_DEPTH} 层，当前子画布不能再粘贴容器节点`)
    return
  }
  const id = nextNodeId(c.type)
  const cfgRaw = CONTAINER_TYPES.includes(c.type) ? rewriteVarRefs(cloneJson(c.config), c.srcId, id) : cloneJson(c.config)
  const cfg = normalizeNodeConfig(c.type, cfgRaw, id)
  pasteSeq++
  const offset = 48 * pasteSeq
  const pos = {
    x: Math.round((Number(c.x) || 0) + offset),
    y: Math.round((Number(c.y) || 0) + offset),
  }
  nodes.value.push({
    id,
    type: c.type,
    position: pos,
    data: { label: c.label || NODE_META[c.type]?.label || c.type, config: cfg },
  })
  selectedNodeId.value = id
  selectedEdgeId.value = null
  dirty.value = true
  ElMessage.success(`已粘贴为 ${id}`)
}

function createsCycle(source, target) {
  const seen = new Set()
  const stack = [target]
  while (stack.length) {
    const cur = stack.pop()
    if (cur === source) return true
    if (seen.has(cur)) continue
    seen.add(cur)
    for (const e of edges.value) {
      if (e.source === cur && !seen.has(e.target)) stack.push(e.target)
    }
  }
  return false
}

function handleConnect(params) {
  if (!canEdit.value) return
  const { source, target, sourceHandle } = params || {}
  if (!source || !target) return
  if (source === target) {
    ElMessage.warning('不能把节点连到自身')
    return
  }
  const src = nodes.value.find((n) => n.id === source)
  const dst = nodes.value.find((n) => n.id === target)
  if (!src || !dst) return
  if (src.type === 'output') {
    ElMessage.warning('输出节点不能再连出')
    return
  }
  if (dst.type === 'start') {
    ElMessage.warning('开始节点不能作为连线终点')
    return
  }
  let branch = null
  if (src.type === 'condition') {
    branch = sourceHandle
    if (branch !== 'true' && branch !== 'false') {
      ElMessage.warning('请从条件节点的「是」或「否」出口拉线')
      return
    }
  }
  if (edges.value.some((e) => e.source === source && e.target === target && (e.sourceHandle || null) === branch)) {
    ElMessage.warning('这两个节点之间已经连过了')
    return
  }
  if (createsCycle(source, target)) {
    ElMessage.warning('这条连线会形成循环，已取消')
    return
  }
  edges.value.push(makeEdge({ source, target, sourceHandle: branch }))
  dirty.value = true
}

function deleteSelectedNode() {
  const n = selectedNode.value
  if (!n || !canEdit.value) return
  if (n.type === 'start') {
    ElMessage.warning('开始节点不可删除')
    return
  }
  nodes.value = nodes.value.filter((x) => x.id !== n.id)
  edges.value = edges.value.filter((e) => e.source !== n.id && e.target !== n.id)
  selectedNodeId.value = null
  dirty.value = true
}

function deleteSelectedEdge() {
  if (!selectedEdge.value || !canEdit.value) return
  edges.value = edges.value.filter((e) => e.id !== selectedEdgeId.value)
  selectedEdgeId.value = null
  dirty.value = true
}

function fitCanvas() {
  try {
    fitView({ padding: 0.2, minZoom: 0.72 })
  } catch (e) {
    // 忽略
  }
}

// ---------------- 节点展示辅助 ----------------

function abbrev(s, n) {
  if (!s) return ''
  const t = String(s).replace(/\s+/g, ' ').trim()
  return t.length > n ? `${t.slice(0, n)}…` : t
}

function nodeLabel(id) {
  const n = nodes.value.find((x) => x.id === id)
  return n?.data?.label || id
}

function nodeSubtitle(id) {
  const n = nodes.value.find((x) => x.id === id)
  if (!n) return ''
  const c = n.data?.config || {}
  switch (n.type) {
    case 'start':
      return '输入 question'
    case 'kb': {
      const names = (c.kbIds || [])
        .map((kid) => options.kbs.find((k) => k.id === kid)?.name)
        .filter(Boolean)
      return names.length ? abbrev(names.join('、'), 14) : '未选择知识库'
    }
    case 'ont': {
      const names = (c.domainIds || [])
        .map((did) => options.domains.find((d) => d.id === did)?.name)
        .filter(Boolean)
      return names.length ? abbrev(names.join('、'), 14) : '未选择本体域'
    }
    case 'tool': {
      const t = options.tools.find((x) => x.id === c.toolId)
      return t ? abbrev(t.name, 14) : '未选择工具'
    }
    case 'llm': {
      if (!c.modelId) return '默认模型'
      const m = options.models.find((x) => x.id === c.modelId)
      return m ? abbrev(m.name, 14) : `模型#${c.modelId}`
    }
    case 'condition': {
      const rules =
        Array.isArray(c.rules) && c.rules.length
          ? c.rules
          : [{ operator: c.operator, right: c.right }]
      if (rules.length > 1) {
        const logic = (c.logic || 'AND') === 'OR' ? '任一' : '全部'
        return `${logic}满足 ${rules.length} 条条件`
      }
      const r0 = rules[0] || {}
      const op = OPERATORS.find((o) => o.value === r0.operator)?.label || r0.operator || ''
      return abbrev(`${op.split('（')[0]} ${r0.right || ''}`, 16)
    }
    case 'approval': {
      const role = options.roles.find((r) => r.code === c.roleCode)
      const roleName = role ? role.name : (c.roleCode || 'ORG_ADMIN')
      return abbrev(`${roleName} 审批`, 16)
    }
    case 'loop': {
      const m = String(c.mode || 'COUNT').toUpperCase()
      const collect = c.collect === 'last' ? '取末轮' : '汇总各轮'
      if (m === 'FOR_EACH') return abbrev(`逐项迭代 · ${collect}`, 18)
      if (m === 'CONDITION') return abbrev(`条件退出 ≤${c.maxIterations || 10} 轮`, 18)
      return abbrev(`循环 ${c.count || 1} 次 · ${collect}`, 18)
    }
    case 'parallel': {
      const n = (c.branches || []).length
      const join = String(c.join || 'ALL').toUpperCase()
      const jt = join === 'N_OF_M' ? `≥${c.nOfM || 1}` : join
      return abbrev(`${n} 分支 · ${jt}`, 18)
    }
    case 'subflow': {
      const wf = options.workflows.find((x) => x.id === c.workflowId)
      return wf ? abbrev(wf.name, 16) : (c.workflowId ? `工作流#${c.workflowId}` : '未选择工作流')
    }
    case 'output':
      return c.template ? abbrev(c.template, 16) : '未配置输出模板'
    default:
      return ''
  }
}

function nodeVars(node) {
  if (!node) return []
  const base = NODE_VARS[node.type] || []
  const list = base.map((f) => `{{${node.id}.${f}}}`)
  if (node.type === 'parallel') {
    const keys = (node.data?.config?.branches || []).map((b) => b.key).filter(Boolean)
    for (const k of keys) {
      list.push(`{{${node.id}.branches.${k}.text}}`)
      list.push(`{{${node.id}.branches.${k}.status}}`)
    }
  }
  return list
}

/** 子画布中可引用的上层容器变量（循环的轮次 / 当前项变量） */
const upperVars = computed(() => {
  if (!subCrumbs.value.length) return []
  const out = []
  for (const f of frameStack) {
    const node = f.nodes.find((n) => n.id === f.entry.nodeId)
    if (node && node.type === 'loop') {
      for (const v of ['iteration', 'index', 'total', 'item', 'itemText']) out.push(`{{${node.id}.${v}}}`)
    }
  }
  return out
})

function toolParams(node) {
  const cfg = node?.data?.config || {}
  const t = options.tools.find((x) => x.id === cfg.toolId)
  return t?.params || []
}

// 工具参数里指向平台已有资源的字段用下拉选择而不是手填 id
const TOOL_PARAM_SELECT = {
  domainId: {
    listKey: 'domains',
    placeholder: '选择本体域',
    tip: '工作流节点中需选择；智能体调用该工具时可不传，会使用智能体绑定的本体域',
  },
  kbId: { listKey: 'kbs', placeholder: '选择知识库' },
}

function toolParamSelect(p) {
  const m = p && TOOL_PARAM_SELECT[p.name]
  if (!m) return null
  return { list: options[m.listKey] || [], placeholder: m.placeholder, tip: m.tip || p.description || '' }
}

function onToolChange(node) {
  if (!node) return
  const cfg = node.data.config
  const next = {}
  for (const p of toolParams(node)) next[p.name] = ''
  cfg.args = next
}

function isNumericOp(op) {
  return op === 'GT' || op === 'GTE' || op === 'LT' || op === 'LTE'
}

function addRuleTo(holder) {
  if (!holder || !canEdit.value) return
  if (!Array.isArray(holder.rules)) holder.rules = []
  if (holder.rules.length >= 10) {
    ElMessage.warning('最多配置 10 条条件')
    return
  }
  holder.rules.push({ left: '', operator: 'CONTAINS', right: '' })
}

function removeRuleFrom(holder, idx, minKeep = 1) {
  if (!holder || !canEdit.value) return
  const rules = holder.rules
  if (!Array.isArray(rules) || rules.length <= minKeep) return
  rules.splice(idx, 1)
}

function addCondRule(node) {
  if (!node) return
  addRuleTo(node.data.config)
}

function removeCondRule(node, idx) {
  if (!node) return
  removeRuleFrom(node.data.config, idx, 1)
}

/** 循环节点退出条件容器（与 condition 节点同结构 {logic, rules[]}） */
function brConfig(node) {
  const cfg = node.data.config
  if (!cfg.breakRules || typeof cfg.breakRules !== 'object') cfg.breakRules = { logic: 'AND', rules: [] }
  if (!Array.isArray(cfg.breakRules.rules)) cfg.breakRules.rules = []
  if (cfg.breakRules.logic !== 'OR') cfg.breakRules.logic = 'AND'
  return cfg.breakRules
}

function addBreakRule(node) {
  if (!node) return
  addRuleTo(brConfig(node))
}

function removeBreakRule(node, idx) {
  if (!node) return
  removeRuleFrom(brConfig(node), idx, 0)
}

function onLoopModeChange(node) {
  if (!node || !canEdit.value) return
  const cfg = node.data.config
  if (cfg.mode === 'FOR_EACH' && !String(cfg.items || '').trim()) cfg.items = '{{start.items}}'
  const out = (cfg.subGraph?.nodes || []).find((n) => n.type === 'output')
  if (out && out.config) {
    const iterTpl = `{{${node.id}.iteration}}`
    const itemTpl = `{{${node.id}.item}}`
    if (cfg.mode === 'FOR_EACH' && (!out.config.template || out.config.template === iterTpl)) {
      out.config.template = itemTpl
    } else if (cfg.mode === 'COUNT' && out.config.template === itemTpl) {
      out.config.template = iterTpl
    }
  }
}

function nextBranchKey(branches = [], skipIdx = -1) {
  for (let n = 1; n < 100; n++) {
    const k = `b${n}`
    const used = branches.some((b, i) => i !== skipIdx && b && b.key === k)
    if (!used) return k
  }
  return `b${Date.now().toString(36).slice(-4)}`
}

function addBranch(node) {
  if (!node || !canEdit.value) return
  const cfg = node.data.config
  if (!Array.isArray(cfg.branches)) cfg.branches = []
  if (cfg.branches.length >= 4) {
    ElMessage.warning('最多配置 4 个并行分支')
    return
  }
  const key = nextBranchKey(cfg.branches)
  cfg.branches.push({
    key,
    label: `分支 ${cfg.branches.length + 1}`,
    subGraph: defaultSubGraph(`分支 ${key} 完成`),
  })
}

function removeBranch(node, idx) {
  if (!node || !canEdit.value) return
  const cfg = node.data.config
  if (!Array.isArray(cfg.branches) || cfg.branches.length <= 2) {
    ElMessage.warning('并行节点至少保留 2 个分支')
    return
  }
  cfg.branches.splice(idx, 1)
  if (cfg.nOfM > cfg.branches.length) cfg.nOfM = cfg.branches.length
  if (!cfg.nOfM || cfg.nOfM < 1) cfg.nOfM = 1
}

function onBranchKeyChange(node, idx) {
  if (!node || !canEdit.value) return
  const branches = node.data.config.branches || []
  const b = branches[idx]
  if (!b) return
  const k = String(b.key || '').trim()
  if (!/^[A-Za-z][A-Za-z0-9_]{0,19}$/.test(k)) {
    ElMessage.warning('分支 key 需字母开头，仅字母数字下划线，最多 20 位，已自动重命名')
    b.key = nextBranchKey(branches, idx)
  } else if (branches.some((x, i) => i !== idx && x.key === k)) {
    ElMessage.warning('分支 key 不能重复，已自动重命名')
    b.key = nextBranchKey(branches, idx)
  } else {
    b.key = k
  }
  const cfg = node.data.config
  if (cfg.nOfM > branches.length) cfg.nOfM = branches.length
  if (!cfg.nOfM || cfg.nOfM < 1) cfg.nOfM = 1
}

// ===== 子工作流节点：输入映射编辑 =====
const subflowMapKey = ref('')
const subflowMapVal = ref('')
function subflowMap() {
  const cfg = selectedNode.value && selectedNode.value.data && selectedNode.value.data.config
  if (!cfg) return null
  if (!cfg.inputMapping || typeof cfg.inputMapping !== 'object') cfg.inputMapping = {}
  return cfg.inputMapping
}
function setSubflowMap(key, val) {
  const m = subflowMap()
  if (!m || !canEdit.value) return
  m[key] = String(val || '')
}
function removeSubflowMap(key) {
  const m = subflowMap()
  if (!m || !canEdit.value) return
  delete m[key]
}
function addSubflowMap() {
  const m = subflowMap()
  const k = String(subflowMapKey.value || '').trim()
  if (!m || !canEdit.value || !k) return
  if (!/^[A-Za-z][A-Za-z0-9_]{0,39}$/.test(k)) {
    ElMessage.warning('参数名需字母开头，仅字母数字下划线')
    return
  }
  m[k] = String(subflowMapVal.value || '')
  subflowMapKey.value = ''
  subflowMapVal.value = ''
}

function subGraphStat(sg) {
  const ns = Array.isArray(sg?.nodes) ? sg.nodes : []
  const es = Array.isArray(sg?.edges) ? sg.edges : []
  const hasOut = ns.some((n) => n.type === 'output')
  return `${ns.length} 节点 · ${es.length} 连线${hasOut ? '' : ' · 缺少输出节点'}`
}

// ---------------- 子画布进入 / 退出 ----------------

function loadSubGraph(sg) {
  const norm = normalizeSubGraph(sg)
  const typeMap = {}
  norm.nodes.forEach((n) => {
    typeMap[n.id] = n.type
  })
  nodes.value = norm.nodes.map(toFlowNode)
  edges.value = norm.edges.map((e) => makeEdgeFrom(e, typeMap))
  clearSelection()
}

function enterSubgraph(node, branchKey) {
  if (!node || !canEdit.value) return
  const cfg = node.data.config
  let sg
  let label = node.data.label || node.id
  if (branchKey) {
    const b = (cfg.branches || []).find((x) => x.key === branchKey)
    if (!b) return
    sg = b.subGraph
    label = `${node.data.label || node.id} · ${b.label || branchKey}`
  } else {
    sg = cfg.subGraph
  }
  const norm = normalizeSubGraph(sg)
  commitHistory()
  historyApplying = true
  // 把规范化后的子图写回容器配置，保证退出 / 保存时结构完整
  if (branchKey) {
    const b = (cfg.branches || []).find((x) => x.key === branchKey)
    if (b) b.subGraph = norm
  } else {
    cfg.subGraph = norm
  }
  frameStack.push({ nodes: nodes.value, edges: edges.value, entry: { nodeId: node.id, branchKey: branchKey || null, label } })
  subCrumbs.value = frameStack.map((f) => ({ ...f.entry }))
  loadSubGraph(norm)
  dirty.value = graphSnapshot.value !== baselineSnapshot
  nextTick(() => {
    historyBaseline = graphSnapshot.value
    historyApplying = false
    try {
      fitView({ padding: 0.2, minZoom: 0.4 })
    } catch (e) {
      // 忽略
    }
  })
}

/** 把当前层子图写回 frame 对应的容器节点配置，返回 frame（便于恢复上一层画布） */
function writeCurrentSubInto(frame) {
  const sub = normalizeSubGraph(serializeCurrentLevel())
  const parentNode = frame.nodes.find((n) => n.id === frame.entry.nodeId)
  if (parentNode) {
    const cfg = parentNode.data.config
    if (frame.entry.branchKey) {
      const b = (cfg.branches || []).find((x) => x.key === frame.entry.branchKey)
      if (b) b.subGraph = sub
    } else {
      cfg.subGraph = sub
    }
  }
  return frame
}

function exitSubgraph() {
  if (!frameStack.length) return
  commitHistory()
  historyApplying = true
  const frame = writeCurrentSubInto(frameStack.pop())
  nodes.value = frame.nodes
  edges.value = frame.edges
  subCrumbs.value = frameStack.map((f) => ({ ...f.entry }))
  selectedNodeId.value = frame.entry.nodeId
  selectedEdgeId.value = null
  dirty.value = graphSnapshot.value !== baselineSnapshot
  nextTick(() => {
    historyBaseline = graphSnapshot.value
    historyApplying = false
    try {
      fitView({ padding: 0.2, minZoom: 0.6 })
    } catch (e) {
      // 忽略
    }
  })
}

function exitToRoot() {
  if (!frameStack.length) return
  commitHistory()
  historyApplying = true
  while (frameStack.length) {
    const frame = writeCurrentSubInto(frameStack.pop())
    nodes.value = frame.nodes
    edges.value = frame.edges
  }
  subCrumbs.value = []
  clearSelection()
  dirty.value = graphSnapshot.value !== baselineSnapshot
  nextTick(() => {
    historyBaseline = graphSnapshot.value
    historyApplying = false
    try {
      fitView({ padding: 0.2, minZoom: 0.6 })
    } catch (e) {
      // 忽略
    }
  })
}

// ---------------- 自动布局 / 导入导出 ----------------

/** 按连线层级（最长路径）自动排列节点：左→右分列，同列按上游平均纵坐标排序并垂直居中 */
function autoLayout() {
  if (!canEdit.value || !nodes.value.length) return
  const g = serializeCurrentLevel()
  const idx = {}
  const indeg = {}
  const adj = {}
  const rev = {}
  g.nodes.forEach((n, i) => {
    idx[n.id] = i
    indeg[n.id] = 0
    adj[n.id] = []
    rev[n.id] = []
  })
  for (const e of g.edges) {
    if (!adj[e.source] || !rev[e.target]) continue
    adj[e.source].push(e.target)
    rev[e.target].push(e.source)
    indeg[e.target]++
  }
  const layer = {}
  const deg = { ...indeg }
  const q = g.nodes.filter((n) => deg[n.id] === 0).map((n) => n.id)
  let processed = 0
  while (q.length) {
    const id = q.shift()
    processed++
    for (const nx of adj[id]) {
      layer[nx] = Math.max(layer[nx] || 0, (layer[id] || 0) + 1)
      if (--deg[nx] === 0) q.push(nx)
    }
  }
  if (processed < g.nodes.length) ElMessage.warning('存在循环连线，无法对全部节点自动布局')
  let maxLayer = 0
  for (const n of g.nodes) maxLayer = Math.max(maxLayer, layer[n.id] || 0)
  const cols = Array.from({ length: maxLayer + 1 }, () => [])
  for (const n of g.nodes) cols[layer[n.id] || 0].push(n.id)
  const yPos = {}
  const avgParentY = (id) => {
    const parents = (rev[id] || []).filter((p) => yPos[p] != null)
    if (!parents.length) return (idx[id] || 0) * 110
    return parents.reduce((s, p) => s + yPos[p], 0) / parents.length
  }
  cols.forEach((ids, li) => {
    if (li > 0) {
      ids.sort((a, b) => avgParentY(a) - avgParentY(b) || idx[a] - idx[b])
    }
    ids.forEach((id, i) => {
      yPos[id] = i * 110
    })
  })
  const COL_GAP = 250
  const ROW_GAP = 110
  const X0 = 80
  const Y0 = 80
  const maxRows = Math.max(...cols.map((c) => c.length), 1)
  cols.forEach((ids, li) => {
    const offset = ((maxRows - ids.length) * ROW_GAP) / 2
    ids.forEach((id, i) => {
      const node = nodes.value.find((n) => n.id === id)
      if (node) node.position = { x: X0 + li * COL_GAP, y: Y0 + offset + i * ROW_GAP }
    })
  })
  ElMessage.success('已按连线层级自动排列节点')
  nextTick(() => {
    try {
      fitView({ padding: 0.2, minZoom: 0.4 })
    } catch (e) {
      // 忽略
    }
  })
}

const importInputRef = ref(null)

function triggerImport() {
  if (!canEdit.value) return
  importInputRef.value?.click()
}

function onImportFile(ev) {
  const input = ev?.target
  const file = input?.files?.[0]
  if (input) input.value = ''
  if (!file || !canEdit.value) return
  const reader = new FileReader()
  reader.onload = () => {
    let data
    try {
      data = JSON.parse(String(reader.result || ''))
    } catch (e) {
      ElMessage.error('导入失败：不是合法的 JSON 文件')
      return
    }
    const g = data && typeof data === 'object' ? data.graph || data : null
    if (!g || !Array.isArray(g.nodes) || !Array.isArray(g.edges)) {
      ElMessage.error('导入失败：JSON 需包含 nodes 与 edges 数组')
      return
    }
    const bad = g.nodes.find((n) => !n || !n.id || !NODE_TYPES.includes(n.type))
    if (bad) {
      ElMessage.error('导入失败：存在不支持的节点类型或缺少 id')
      return
    }
    commitHistory()
    historyApplying = true
    applyGraphObject(g)
    historyBaseline = graphSnapshot.value
    dirty.value = historyBaseline !== baselineSnapshot
    nextTick(() => {
      historyApplying = false
      try {
        fitView({ padding: 0.2, minZoom: 0.4 })
      } catch (e) {
        // 忽略
      }
    })
    ElMessage.success(`已导入 ${g.nodes.length} 个节点、${g.edges.length} 条连线，确认后点击保存生效`)
  }
  reader.onerror = () => ElMessage.error('读取文件失败')
  reader.readAsText(file, 'utf-8')
}

function exportJson() {
  if (!current.value) return
  const payload = {
    code: current.value.code,
    name: current.value.name,
    description: current.value.description || '',
    exportedAt: new Date().toISOString(),
    graph: serializeGraph(),
  }
  try {
    const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${current.value.code || 'workflow'}.workflow.json`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    setTimeout(() => URL.revokeObjectURL(url), 1000)
    ElMessage.success('已导出工作流 JSON')
  } catch (e) {
    ElMessage.error('导出失败')
  }
}

async function copyText(text, tip = '已复制') {
  if (!text) {
    ElMessage.warning('没有可复制的内容')
    return
  }
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    ElMessage.success(tip)
  } catch (e) {
    ElMessage.warning('复制失败，请手动复制')
  }
}

// ---------------- 保存 / 发布 / 删除 ----------------

async function save(silent = false) {
  if (!current.value || !canEdit.value) return false
  saving.value = true
  try {
    const updated = await updateWorkflow(current.value.id, {
      name: current.value.name,
      description: current.value.description,
      graphJson: JSON.stringify(serializeGraph()),
    })
    suppressDirty = true
    baselineSnapshot = JSON.stringify(serializeGraph())
    current.value = updated
    syncListItem(updated)
    dirty.value = false
    setTimeout(() => {
      suppressDirty = false
    }, 120)
    if (!silent) ElMessage.success('工作流已保存')
    return true
  } catch (e) {
    return false
  } finally {
    saving.value = false
  }
}

async function onPublishToggle() {
  const wf = current.value
  if (!wf) return
  if (wf.status === 1) {
    try {
      await ElMessageBox.confirm('取消发布后开放 API 将无法调用该工作流（已生成的 API Key 保留，重新发布可继续使用）。', '取消发布', {
        type: 'warning',
        confirmButtonText: '取消发布',
        cancelButtonText: '再想想',
      })
    } catch (e) {
      return
    }
    publishing.value = true
    try {
      const updated = await unpublishWorkflow(wf.id)
      syncListItem(updated)
      ElMessage.success('已取消发布')
    } catch (e) {
      // 已提示
    } finally {
      publishing.value = false
    }
    return
  }
  if (dirty.value) {
    const ok = await save(true)
    if (!ok) return
  }
  publishing.value = true
  try {
    const updated = await publishWorkflow(wf.id)
    syncListItem(updated)
    ElMessage.success('发布成功，可通过「API 调用」查看调用方式')
    apiDlg.visible = true
  } catch (e) {
    // 校验失败等，已提示
  } finally {
    publishing.value = false
  }
}

async function onDeleteWorkflow() {
  const wf = current.value
  if (!wf) return
  try {
    await ElMessageBox.confirm(`确定删除工作流「${wf.name}」及其全部运行记录吗？`, '删除工作流', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch (e) {
    return
  }
  try {
    await deleteWorkflow(wf.id)
    list.value = list.value.filter((w) => w.id !== wf.id)
    ElMessage.success('已删除')
    if (list.value.length) applyWorkflow(list.value[0])
    else applyWorkflow(null)
  } catch (e) {
    // 已提示
  }
}

// ---------------- 新建 / 编辑信息 ----------------

const metaDlg = reactive({
  visible: false,
  mode: 'create',
  saving: false,
  form: { name: '', code: '', description: '' },
})

function openCreate() {
  metaDlg.mode = 'create'
  metaDlg.form = { name: '', code: '', description: '' }
  metaDlg.visible = true
}

function openEditMeta() {
  if (!current.value) return
  metaDlg.mode = 'edit'
  metaDlg.form = {
    name: current.value.name,
    code: current.value.code,
    description: current.value.description || '',
  }
  metaDlg.visible = true
}

async function submitMeta() {
  const name = (metaDlg.form.name || '').trim()
  if (!name) {
    ElMessage.warning('请填写工作流名称')
    return
  }
  metaDlg.saving = true
  try {
    if (metaDlg.mode === 'create') {
      const wf = await createWorkflow({
        name,
        code: (metaDlg.form.code || '').trim() || undefined,
        description: (metaDlg.form.description || '').trim(),
      })
      list.value.unshift(wf)
      metaDlg.visible = false
      applyWorkflow(wf)
      nodes.value.push({
        id: 'start',
        type: 'start',
        position: { x: 80, y: 200 },
        data: { label: '开始', config: {} },
      })
      nodes.value.push({
        id: 'out_1',
        type: 'output',
        position: { x: 520, y: 200 },
        data: { label: '输出', config: { template: '' } },
      })
      dirty.value = true
      nextTick(() => fitCanvas())
      ElMessage.success('工作流已创建，画布已放置开始与输出节点，搭建后点击保存')
    } else {
      const updated = await updateWorkflow(current.value.id, {
        name,
        description: (metaDlg.form.description || '').trim(),
        graphJson: JSON.stringify(serializeGraph()),
      })
      baselineSnapshot = JSON.stringify(serializeGraph())
      suppressDirty = true
      dirty.value = false
      current.value = updated
      syncListItem(updated)
      metaDlg.visible = false
      ElMessage.success('已保存')
    }
  } catch (e) {
    // 已提示
  } finally {
    metaDlg.saving = false
  }
}

// ---------------- 试运行 / 运行记录 ----------------

const runDlg = reactive({ visible: false, running: false, readonly: false, question: '', result: null })
const expandedNr = reactive({})

function openRun() {
  if (!current.value) return
  runDlg.readonly = false
  runDlg.result = null
  runDlg.visible = true
}

function collectNrKeys(rows, prefix = '', out = []) {
  for (const r of rows || []) {
    if (!r) continue
    const key = `${prefix}${r.nodeId}`
    out.push(key)
    if (r.children && r.children.length) collectNrKeys(r.children, `${key}/`, out)
  }
  return out
}

function markErrorsExpanded(rows, prefix = '') {
  for (const r of rows || []) {
    if (!r) continue
    const key = `${prefix}${r.nodeId}`
    if (r.status === 'ERROR') expandedNr[key] = true
    if (r.children && r.children.length) markErrorsExpanded(r.children, `${key}/`)
  }
}

function resetExpanded() {
  for (const k of Object.keys(expandedNr)) delete expandedNr[k]
}

function toggleNr(key) {
  expandedNr[key] = !expandedNr[key]
}

async function doRun() {
  if (!current.value || runDlg.running) return
  const q = (runDlg.question || '').trim()
  if (!q) {
    ElMessage.warning('请输入要运行的问题')
    return
  }
  if (dirty.value && canEdit.value) {
    const ok = await save(true)
    if (!ok) return
  }
  runDlg.running = true
  running.value = true
  try {
    const res = await runWorkflow(current.value.id, { question: q })
    resetExpanded()
    runDlg.result = res
    if (res && res.nodeRuns) markErrorsExpanded(res.nodeRuns)
  } catch (e) {
    // 已提示
  } finally {
    runDlg.running = false
    running.value = false
  }
}

const runsDlg = reactive({ visible: false, loading: false, rows: [] })

async function openRuns() {
  if (!current.value) return
  runsDlg.visible = true
  runsDlg.loading = true
  runsDlg.rows = []
  try {
    runsDlg.rows = (await listWorkflowRuns(current.value.id, 30)) || []
  } catch (e) {
    // 已提示
  } finally {
    runsDlg.loading = false
  }
}

async function viewRun(row) {
  try {
    const detail = await getWorkflowRun(row.id)
    resetExpanded()
    runDlg.readonly = true
    runDlg.result = detail
    runDlg.visible = true
  } catch (e) {
    // 已提示
  }
}

function nrStatusText(s) {
  return s === 'SUCCESS' ? '成功' : s === 'ERROR' ? '失败' : s === 'WAITING' ? '待审批' : '跳过'
}
function runStatusText(s) {
  return s === 'SUCCESS' ? '成功' : s === 'ERROR' ? '失败' : s === 'WAITING' ? '待审批' : s === 'REJECTED' ? '已驳回' : s || '—'
}

// 节点明细展示辅助
const nrStat = computed(() => {
  const rows = runDlg.result?.nodeRuns || []
  return {
    total: rows.length,
    ok: rows.filter((r) => r.status === 'SUCCESS').length,
    err: rows.filter((r) => r.status === 'ERROR').length,
    skip: rows.filter((r) => r.status === 'SKIPPED').length,
  }
})
const allNrExpanded = computed(() => {
  const keys = collectNrKeys(runDlg.result?.nodeRuns || [])
  return keys.length > 0 && keys.every((k) => expandedNr[k])
})
function toggleAllNr() {
  const keys = collectNrKeys(runDlg.result?.nodeRuns || [])
  const target = !allNrExpanded.value
  for (const k of keys) expandedNr[k] = target
}

// ---------------- 发布 / API ----------------

const apiDlg = reactive({ visible: false })

function openApi() {
  if (!current.value) return
  apiDlg.visible = true
}

async function onResetKey() {
  try {
    await ElMessageBox.confirm('重置后旧 API Key 立即失效，第三方调用需更新密钥，是否继续？', '重置 API Key', {
      type: 'warning',
      confirmButtonText: '重置',
      cancelButtonText: '取消',
    })
  } catch (e) {
    return
  }
  try {
    const updated = await resetWorkflowKey(current.value.id)
    syncListItem(updated)
    ElMessage.success('API Key 已重置')
  } catch (e) {
    // 已提示
  }
}

function formatTime(t) {
  if (!t) return '—'
  return String(t).replace('T', ' ').slice(0, 19)
}

function statusText(s) {
  return s === 1 ? '已发布' : s === 2 ? '已停用' : '草稿'
}

function statusClass(s) {
  return s === 1 ? 'on' : s === 2 ? 'off' : 'draft'
}
</script>

<template>
  <div class="wf-page">
    <section class="page-hero teal">
      <span class="page-hero-icon"><el-icon><Share /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">工作流</div>
        <div class="page-hero-sub">
          可视化编排 DAG：开始 → 知识库检索 / 本体检索 / 工具 → 大模型 → 条件分支 / 人工审批 / 循环 / 并行 / 子工作流 → 输出。节点配置支持变量引用（如
          <code>{{ VAR_QUESTION }}</code>、<code>{{ VAR_LLM_TEXT }}</code>）；循环 / 并行节点可进入子画布编排子流程；发布后可通过 API Key 供第三方系统调用。
        </div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ stats.total }}</b> 个工作流</span>
          <span class="page-chip green"><b>{{ stats.published }}</b> 已发布</span>
          <span class="page-chip"><b>{{ stats.draft }}</b> 草稿</span>
          <span v-if="pendingCount" class="page-chip" style="background:#fef3e2;color:#d97706"><b>{{ pendingCount }}</b> 待我审批</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" :loading="loading" @click="refreshList">刷新</el-button>
        <el-button :icon="Stamp" @click="openApprovals">审批待办</el-button>
        <el-button v-if="canEdit" type="primary" :icon="Plus" @click="openCreate">新建工作流</el-button>
      </div>
    </section>

    <div class="card wf-card">
      <aside class="wf-side">
        <div class="wf-side-head">
          <el-input v-model="keyword" placeholder="搜索名称 / 编码" clearable size="small" />
        </div>
        <div v-loading="loading" class="wf-list">
          <div
            v-for="wf in filteredList"
            :key="wf.id"
            class="wf-item"
            :class="{ active: currentId === wf.id }"
            @click="selectWorkflow(wf)"
          >
            <div class="wf-item-top">
              <span class="wf-item-name">{{ wf.name }}</span>
              <span class="wf-status" :class="statusClass(wf.status)">{{ statusText(wf.status) }}</span>
            </div>
            <div class="wf-item-code">{{ wf.code }}</div>
            <div class="wf-item-desc">{{ abbrev(wf.description || '暂无简介', 34) }}</div>
          </div>
          <div v-if="!filteredList.length && !loading" class="wf-list-empty">还没有工作流</div>
        </div>
      </aside>

      <section class="wf-main">
        <template v-if="current">
          <div class="wf-toolbar">
            <div class="wf-toolbar-info">
              <span class="wf-name">{{ current.name }}</span>
              <span class="wf-status" :class="statusClass(current.status)">{{ statusText(current.status) }}</span>
              <span class="wf-code mono">{{ current.code }}</span>
              <span v-if="dirty" class="wf-dirty">有未保存修改</span>
            </div>
            <div class="wf-toolbar-actions">
              <el-button size="small" :icon="RefreshLeft" :disabled="!canEdit || !canUndo" title="撤销（Ctrl+Z）" @click="undo" />
              <el-button size="small" :icon="RefreshRight" :disabled="!canEdit || !canRedo" title="重做（Ctrl+Y）" @click="redo" />
              <el-button size="small" :icon="MagicStick" :disabled="!canEdit || !nodes.length" title="自动布局（按连线层级排列）" @click="autoLayout" />
              <el-button size="small" :icon="Upload" :disabled="!canEdit" title="导入工作流 JSON" @click="triggerImport" />
              <el-button size="small" :icon="Download" title="导出工作流 JSON" @click="exportJson" />
              <el-button size="small" @click="fitCanvas">适应画布</el-button>
              <el-button size="small" :loading="saving" :disabled="!canEdit || !dirty" @click="save()">保存</el-button>
              <el-button size="small" type="primary" :icon="CaretRight" :loading="running" @click="openRun">试运行</el-button>
              <el-button
                v-if="canEdit"
                size="small"
                :icon="Promotion"
                :loading="publishing"
                @click="onPublishToggle"
              >{{ current.status === 1 ? '取消发布' : '发布' }}</el-button>
              <el-button v-if="current.status === 1" size="small" :icon="Key" @click="openApi">API 调用</el-button>
              <el-button size="small" :icon="Clock" @click="openRuns">运行记录</el-button>
              <el-button size="small" @click="openEditMeta">编辑信息</el-button>
              <el-button v-if="canEdit" size="small" type="danger" plain :icon="Delete" @click="onDeleteWorkflow">删除</el-button>
            </div>
          </div>

          <div v-if="inSubgraph" class="wf-subbar">
            <span class="wf-subbar-tag">子画布</span>
            <span class="wf-subbar-crumb">
              <button type="button" class="wf-crumb-link" @click="exitToRoot">主流程</button>
              <template v-for="(c, i) in subCrumbs" :key="i">
                <el-icon><ArrowRight /></el-icon>
                <span class="wf-crumb-cur">{{ c.label }}</span>
              </template>
            </span>
            <span class="wf-subbar-tip">
              子画布不含开始节点，可放置人工审批{{ subCrumbs.length < SUBGRAPH_MAX_DEPTH ? '，可继续嵌套循环 / 并行' : '，已达最大嵌套层数' }}
            </span>
            <el-button size="small" :icon="ArrowLeft" @click="exitSubgraph">返回上层</el-button>
          </div>

          <input ref="importInputRef" type="file" accept=".json,application/json" style="display: none" @change="onImportFile" />

          <div class="wf-editor">
            <div v-if="canEdit" class="wf-palette">
              <div class="wf-palette-title">{{ inSubgraph ? '添加子流程节点' : '添加节点' }}</div>
              <button
                v-for="item in paletteItems"
                :key="item.type"
                class="wf-pal-item"
                :class="'wf-t-' + item.type"
                :disabled="paletteDisabled(item)"
                :draggable="canEdit && !paletteDisabled(item)"
                :title="item.desc ? `${item.desc}（点击添加或拖到画布）` : '点击添加或拖到画布'"
                @click="addNode(item.type)"
                @dragstart="onPaletteDragStart($event, item.type)"
                @dragend="onPaletteDragEnd"
              >
                <el-icon><component :is="ICONS[item.icon]" /></el-icon>
                <span>{{ item.label }}</span>
              </button>
              <div class="wf-palette-tip">点击或拖拽节点到画布<br />拖动节点调整位置<br />从节点右侧圆点拉线连接<br />选中节点 Ctrl+C / Ctrl+V 复制粘贴</div>
            </div>

            <div
              ref="canvasRef"
              class="wf-canvas"
              :class="{ 'drag-over': dragOverCanvas }"
              @dragover.prevent="onCanvasDragOver"
              @dragleave="onCanvasDragLeave"
              @drop.prevent="onCanvasDrop"
            >
              <VueFlow
                v-model:nodes="nodes"
                v-model:edges="edges"
                :delete-key-code="null"
                :min-zoom="0.3"
                :max-zoom="1.8"
                :zoom-on-double-click="false"
                :connect-on-click="false"
                :nodes-connectable="canEdit"
                :nodes-draggable="canEdit"
                :default-edge-options="{ type: 'default' }"
                @node-click="onNodeClick"
                @edge-click="onEdgeClick"
                @pane-click="clearSelection"
                @connect="handleConnect"
              >
                <template #node-start="p">
                  <div class="wf-node wf-t-start" :class="{ active: selectedNodeId === p.id }">
                    <el-icon class="wf-node-ic"><VideoPlay /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-kb="p">
                  <div class="wf-node wf-t-kb" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Collection /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-ont="p">
                  <div class="wf-node wf-t-ont" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Share /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-tool="p">
                  <div class="wf-node wf-t-tool" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Tools /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-llm="p">
                  <div class="wf-node wf-t-llm" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Cpu /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-condition="p">
                  <div class="wf-node wf-t-condition" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Operation /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <span class="wf-branch wf-branch-yes">是</span>
                    <span class="wf-branch wf-branch-no">否</span>
                    <Handle
                      id="true"
                      type="source"
                      :position="Position.Right"
                      :connectable="canEdit"
                      style="top: 36%"
                      class="wf-handle-yes"
                    />
                    <Handle
                      id="false"
                      type="source"
                      :position="Position.Right"
                      :connectable="canEdit"
                      style="top: 74%"
                      class="wf-handle-no"
                    />
                  </div>
                </template>

                <template #node-approval="p">
                  <div class="wf-node wf-t-approval" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Stamp /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-loop="p">
                  <div class="wf-node wf-t-loop" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Refresh /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-parallel="p">
                  <div class="wf-node wf-t-parallel" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Grid /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-subflow="p">
                  <div class="wf-node wf-t-subflow" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Share /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                    <Handle type="source" :position="Position.Right" :connectable="canEdit" />
                  </div>
                </template>

                <template #node-output="p">
                  <div class="wf-node wf-t-output" :class="{ active: selectedNodeId === p.id }">
                    <Handle type="target" :position="Position.Left" :connectable="canEdit" />
                    <el-icon class="wf-node-ic"><Finished /></el-icon>
                    <div class="wf-node-body">
                      <div class="wf-node-title">{{ p.data.label }}</div>
                      <div class="wf-node-sub">{{ nodeSubtitle(p.id) }}</div>
                    </div>
                  </div>
                </template>
              </VueFlow>

              <div v-if="selectedEdgeId" class="wf-edge-bar">
                <span>已选连线：{{ nodeLabel(selectedEdge?.source) }} → {{ nodeLabel(selectedEdge?.target) }}</span>
                <el-button v-if="canEdit" size="small" type="danger" plain @click="deleteSelectedEdge">删除连线</el-button>
              </div>
              <div v-if="!nodes.length" class="wf-empty">
                画布为空：{{ canEdit ? '从左侧点击节点类型添加' : '该工作流还没有配置节点' }}
              </div>
            </div>

            <aside v-if="selectedNode || selectedEdge" class="wf-config">
              <template v-if="selectedNode">
                <div class="wf-config-head">
                  <span class="wf-config-type" :class="'wf-t-' + selectedNode.type">
                    {{ NODE_META[selectedNode.type]?.label || selectedNode.type }}
                  </span>
                  <span class="wf-config-id mono">{{ selectedNode.id }}</span>
                </div>

                <el-form label-position="top" size="small" class="wf-form" @submit.prevent>
                  <el-form-item label="节点名称">
                    <el-input v-model="selectedNode.data.label" :disabled="!canEdit" maxlength="32" placeholder="节点显示名称" />
                  </el-form-item>

                  <template v-if="['kb', 'ont', 'tool', 'llm'].includes(selectedNode.type)">
                    <el-form-item label="失败重试次数（0~3）">
                      <el-input-number
                        v-model="selectedNode.data.config.retryCount"
                        :min="0"
                        :max="3"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                  </template>

                  <template v-if="selectedNode.type === 'start'">
                    <div class="wf-form-tip">流程入口：运行时填写的问题会写入变量 <code>{{ VAR_QUESTION }}</code>，供下游节点引用。</div>
                  </template>

                  <template v-if="selectedNode.type === 'kb'">
                    <el-form-item label="检索问题（支持变量）">
                      <el-input
                        v-model="selectedNode.data.config.query"
                        type="textarea"
                        :autosize="{ minRows: 1, maxRows: 3 }"
                        :disabled="!canEdit"
                        :placeholder="'{{start.question}}'"
                      />
                    </el-form-item>
                    <el-form-item label="知识库（可多选）">
                      <el-select
                        v-model="selectedNode.data.config.kbIds"
                        multiple
                        collapse-tags
                        collapse-tags-tooltip
                        :disabled="!canEdit"
                        placeholder="选择知识库"
                        style="width: 100%"
                      >
                        <el-option v-for="kb in options.kbs" :key="kb.id" :label="kb.name" :value="kb.id" />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="返回条数（1~8）">
                      <el-input-number
                        v-model="selectedNode.data.config.topK"
                        :min="1"
                        :max="8"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                  </template>

                  <template v-if="selectedNode.type === 'ont'">
                    <el-form-item label="检索问题（支持变量）">
                      <el-input
                        v-model="selectedNode.data.config.query"
                        type="textarea"
                        :autosize="{ minRows: 1, maxRows: 3 }"
                        :disabled="!canEdit"
                        :placeholder="'{{start.question}}'"
                      />
                    </el-form-item>
                    <el-form-item label="本体域（可多选，最多 5 个）">
                      <el-select
                        v-model="selectedNode.data.config.domainIds"
                        multiple
                        collapse-tags
                        collapse-tags-tooltip
                        :disabled="!canEdit"
                        placeholder="选择本体域"
                        style="width: 100%"
                      >
                        <el-option v-for="d in options.domains" :key="d.id" :label="d.name" :value="d.id" />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="实体上限（1~20）">
                      <el-input-number
                        v-model="selectedNode.data.config.limit"
                        :min="1"
                        :max="20"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                  </template>

                  <template v-if="selectedNode.type === 'tool'">
                    <el-form-item label="工具">
                      <el-select
                        v-model="selectedNode.data.config.toolId"
                        :disabled="!canEdit"
                        placeholder="选择工具"
                        style="width: 100%"
                        @change="onToolChange(selectedNode)"
                      >
                        <el-option
                          v-for="t in options.tools"
                          :key="t.id"
                          :label="`${t.name}（${t.code}）`"
                          :value="t.id"
                        />
                      </el-select>
                    </el-form-item>
                    <template v-if="toolParams(selectedNode).length">
                      <el-form-item
                        v-for="p in toolParams(selectedNode)"
                        :key="p.name"
                        :label="`${p.name}${p.required ? ' *' : ''} · ${p.type}`"
                      >
                        <el-select
                          v-if="toolParamSelect(p)"
                          v-model="selectedNode.data.config.args[p.name]"
                          clearable
                          filterable
                          :disabled="!canEdit"
                          :placeholder="toolParamSelect(p).placeholder"
                          style="width: 100%"
                        >
                          <el-option
                            v-for="o in toolParamSelect(p).list"
                            :key="o.id"
                            :label="o.name"
                            :value="o.id"
                          />
                        </el-select>
                        <div v-if="toolParamSelect(p) && toolParamSelect(p).tip" class="wf-form-tip">{{ toolParamSelect(p).tip }}</div>
                        <el-input
                          v-else
                          v-model="selectedNode.data.config.args[p.name]"
                          :disabled="!canEdit"
                          :placeholder="p.description || '值或变量 {{节点.字段}}'"
                        />
                      </el-form-item>
                    </template>
                    <div v-else-if="selectedNode.data.config.toolId" class="wf-form-tip">该工具无参数，直接执行</div>
                  </template>

                  <template v-if="selectedNode.type === 'llm'">
                    <el-form-item label="对话模型">
                      <el-select
                        v-model="selectedNode.data.config.modelId"
                        clearable
                        :disabled="!canEdit"
                        placeholder="跟随默认模型"
                        style="width: 100%"
                      >
                        <el-option
                          v-for="m in options.models"
                          :key="m.id"
                          :label="`${m.name}${m.isDefault ? '（默认）' : ''}`"
                          :value="m.id"
                        />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="系统提示词">
                      <el-input
                        v-model="selectedNode.data.config.systemPrompt"
                        type="textarea"
                        :rows="3"
                        :disabled="!canEdit"
                        placeholder="留空使用内置默认提示词"
                      />
                    </el-form-item>
                    <el-form-item label="用户提示词（支持变量）">
                      <el-input
                        v-model="selectedNode.data.config.userPrompt"
                        type="textarea"
                        :rows="3"
                        :disabled="!canEdit"
                        :placeholder="'如：请分析：{{start.question}}（留空则自动使用输入问题）'"
                      />
                    </el-form-item>
                    <el-form-item>
                      <template #label>自动汇总上游检索 / 工具结果作为上下文</template>
                      <el-switch
                        :model-value="selectedNode.data.config.contextMode !== 'none'"
                        :disabled="!canEdit"
                        @update:model-value="(v) => (selectedNode.data.config.contextMode = v ? 'auto' : 'none')"
                      />
                    </el-form-item>
                  </template>

                  <template v-if="selectedNode.type === 'condition'">
                    <el-form-item v-if="selectedNode.data.config.rules.length > 1" label="多条条件组合方式">
                      <el-radio-group v-model="selectedNode.data.config.logic" :disabled="!canEdit" size="small">
                        <el-radio-button value="AND">全部满足（AND）</el-radio-button>
                        <el-radio-button value="OR">任一满足（OR）</el-radio-button>
                      </el-radio-group>
                    </el-form-item>
                    <div v-for="(rule, ri) in selectedNode.data.config.rules" :key="ri" class="wf-cond-rule">
                      <div class="wf-cond-rule-head">
                        <span class="wf-cond-rule-idx">条件 {{ ri + 1 }}</span>
                        <el-button
                          v-if="canEdit && selectedNode.data.config.rules.length > 1"
                          link
                          type="danger"
                          size="small"
                          @click="removeCondRule(selectedNode, ri)"
                        >删除</el-button>
                      </div>
                      <el-form-item label="判断值（支持变量）">
                        <el-input v-model="rule.left" :disabled="!canEdit" placeholder="如：{{llm_1.text}} 或 {{kb_1.count}}" />
                      </el-form-item>
                      <el-form-item label="运算符">
                        <el-select v-model="rule.operator" :disabled="!canEdit" style="width: 100%">
                          <el-option v-for="op in OPERATORS" :key="op.value" :label="op.label" :value="op.value" />
                        </el-select>
                      </el-form-item>
                      <el-form-item
                        v-if="rule.operator !== 'EMPTY' && rule.operator !== 'NOT_EMPTY'"
                        label="对比值"
                      >
                        <el-input
                          v-model="rule.right"
                          :disabled="!canEdit"
                          :placeholder="isNumericOp(rule.operator) ? '数字，如 30' : '文本，如 异常'"
                        />
                      </el-form-item>
                    </div>
                    <el-button
                      v-if="canEdit"
                      size="small"
                      plain
                      :icon="Plus"
                      :disabled="selectedNode.data.config.rules.length >= 10"
                      style="margin-bottom: 10px"
                      @click="addCondRule(selectedNode)"
                    >添加条件</el-button>
                    <div class="wf-form-tip">
                      多条条件按组合方式（AND 全部满足 / OR 任一满足）合并判定；从节点右侧「是 / 否」出口连线，未命中的分支节点会标记为跳过。
                    </div>
                  </template>

                  <template v-if="selectedNode.type === 'approval'">
                    <el-form-item label="审批角色">
                      <el-select v-model="selectedNode.data.config.roleCode" :disabled="!canEdit" style="width: 100%">
                        <el-option
                          v-for="r in options.roles"
                          :key="r.code"
                          :label="r.name + '（' + r.code + '）'"
                          :value="r.code"
                        />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="审批事项说明">
                      <el-input
                        v-model="selectedNode.data.config.description"
                        type="textarea"
                        :rows="2"
                        :disabled="!canEdit"
                        placeholder="如：合同金额超过阈值，请财务负责人确认（支持变量）"
                      />
                    </el-form-item>
                    <el-form-item label="失败重试次数">
                      <el-input-number
                        v-model="selectedNode.data.config.retryCount"
                        :min="0"
                        :max="3"
                        controls-position="right"
                        :disabled="!canEdit"
                        style="width: 100%"
                      />
                    </el-form-item>
                    <div class="wf-form-tip">
                      流程运行到此节点会暂停，指定角色的用户在「审批待办」中通过后从断点继续，驳回则终止；审批结果可用变量引用。审批节点可放在顶层，也可放在循环 / 并行子流程内（暂停整个流程，通过后按原轮次 / 分支继续）。
                    </div>
                  </template>

                  <template v-if="selectedNode.type === 'loop'">
                    <el-form-item label="循环模式">
                      <el-radio-group
                        v-model="selectedNode.data.config.mode"
                        :disabled="!canEdit"
                        size="small"
                        @change="onLoopModeChange(selectedNode)"
                      >
                        <el-radio-button value="COUNT">按次数</el-radio-button>
                        <el-radio-button value="FOR_EACH">逐项</el-radio-button>
                        <el-radio-button value="CONDITION">条件退出</el-radio-button>
                      </el-radio-group>
                    </el-form-item>
                    <el-form-item v-if="selectedNode.data.config.mode === 'COUNT'" label="循环次数（1~20）">
                      <el-input-number
                        v-model="selectedNode.data.config.count"
                        :min="1"
                        :max="20"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                    <el-form-item v-else-if="selectedNode.data.config.mode === 'FOR_EACH'" label="迭代项（变量 / 多行文本 / JSON 数组）">
                      <el-input
                        v-model="selectedNode.data.config.items"
                        type="textarea"
                        :autosize="{ minRows: 2, maxRows: 5 }"
                        :disabled="!canEdit"
                        placeholder="如：{{start.items}}、{{kb_1.hits}}，或每行一项 / JSON 数组"
                      />
                    </el-form-item>
                    <el-form-item label="最大迭代次数（1~20）">
                      <el-input-number
                        v-model="selectedNode.data.config.maxIterations"
                        :min="1"
                        :max="20"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                    <el-form-item label="结果收集方式">
                      <el-radio-group v-model="selectedNode.data.config.collect" :disabled="!canEdit" size="small">
                        <el-radio-button value="append">汇总各轮</el-radio-button>
                        <el-radio-button value="last">取末轮</el-radio-button>
                      </el-radio-group>
                    </el-form-item>

                    <div class="wf-subgraph-box">
                      <div class="wf-subgraph-info">
                        <span class="wf-subgraph-name">循环体子流程</span>
                        <span class="wf-subgraph-count">{{ subGraphStat(selectedNode.data.config.subGraph) }}</span>
                      </div>
                      <el-button
                        size="small"
                        type="primary"
                        plain
                        :icon="Operation"
                        :disabled="!canEdit"
                        @click="enterSubgraph(selectedNode)"
                      >进入子画布编辑</el-button>
                    </div>

                    <el-form-item
                      :label="selectedNode.data.config.mode === 'CONDITION' ? '退出条件（命中即提前结束，必填）' : '退出条件（命中即提前结束，可选）'"
                    >
                      <div style="width: 100%">
                        <el-radio-group
                          v-if="brConfig(selectedNode).rules.length > 1"
                          v-model="brConfig(selectedNode).logic"
                          :disabled="!canEdit"
                          size="small"
                          style="margin-bottom: 6px"
                        >
                          <el-radio-button value="AND">全部满足</el-radio-button>
                          <el-radio-button value="OR">任一满足</el-radio-button>
                        </el-radio-group>
                        <div v-for="(rule, ri) in brConfig(selectedNode).rules" :key="ri" class="wf-cond-rule">
                          <div class="wf-cond-rule-head">
                            <span class="wf-cond-rule-idx">退出条件 {{ ri + 1 }}</span>
                            <el-button
                              v-if="canEdit"
                              link
                              type="danger"
                              size="small"
                              @click="removeBreakRule(selectedNode, ri)"
                            >删除</el-button>
                          </div>
                          <el-form-item label="判断值（支持变量）">
                            <el-input v-model="rule.left" :disabled="!canEdit" placeholder="如：{{lp_1.iteration}} 或 {{llm_1.text}}" />
                          </el-form-item>
                          <el-form-item label="运算符">
                            <el-select v-model="rule.operator" :disabled="!canEdit" style="width: 100%">
                              <el-option v-for="op in OPERATORS" :key="op.value" :label="op.label" :value="op.value" />
                            </el-select>
                          </el-form-item>
                          <el-form-item
                            v-if="rule.operator !== 'EMPTY' && rule.operator !== 'NOT_EMPTY'"
                            label="对比值"
                          >
                            <el-input
                              v-model="rule.right"
                              :disabled="!canEdit"
                              :placeholder="isNumericOp(rule.operator) ? '数字，如 3' : '文本，如 完成'"
                            />
                          </el-form-item>
                        </div>
                        <el-button
                          v-if="canEdit"
                          size="small"
                          plain
                          :icon="Plus"
                          :disabled="brConfig(selectedNode).rules.length >= 10"
                          @click="addBreakRule(selectedNode)"
                        >添加退出条件</el-button>
                      </div>
                    </el-form-item>
                    <div class="wf-form-tip">
                      循环体内可引用轮次变量 <code>{{ LOOP_ITER_VAR }}</code>（iteration 从 1 开始）、index（从 0 开始）、total、item / itemText（逐项模式）；子流程不能包含开始节点，可放置人工审批（每轮命中独立暂停，通过后从该轮断点继续）。
                    </div>
                  </template>

                  <template v-if="selectedNode.type === 'parallel'">
                    <el-form-item label="并行分支（2~4 个）">
                      <div class="wf-branch-list">
                        <div v-for="(b, bi) in selectedNode.data.config.branches" :key="bi" class="wf-branch-item">
                          <div class="wf-branch-row">
                            <el-input
                              v-model="b.key"
                              size="small"
                              :disabled="!canEdit"
                              placeholder="b1"
                              maxlength="20"
                              style="width: 76px"
                              @change="onBranchKeyChange(selectedNode, bi)"
                            />
                            <el-input
                              v-model="b.label"
                              size="small"
                              :disabled="!canEdit"
                              placeholder="分支名称"
                              maxlength="20"
                              style="flex: 1; min-width: 0"
                            />
                            <el-button
                              link
                              type="danger"
                              size="small"
                              :disabled="!canEdit || selectedNode.data.config.branches.length <= 2"
                              @click="removeBranch(selectedNode, bi)"
                            >删</el-button>
                          </div>
                          <div class="wf-branch-sub">
                            <span class="wf-branch-stat">{{ subGraphStat(b.subGraph) }}</span>
                            <el-button
                              link
                              type="primary"
                              size="small"
                              :disabled="!canEdit"
                              @click="enterSubgraph(selectedNode, b.key)"
                            >编辑子画布</el-button>
                          </div>
                        </div>
                        <el-button
                          v-if="canEdit"
                          size="small"
                          plain
                          :icon="Plus"
                          :disabled="selectedNode.data.config.branches.length >= 4"
                          @click="addBranch(selectedNode)"
                        >添加分支</el-button>
                      </div>
                    </el-form-item>
                    <el-form-item label="汇聚方式">
                      <el-radio-group v-model="selectedNode.data.config.join" :disabled="!canEdit" size="small">
                        <el-radio-button value="ALL">ALL</el-radio-button>
                        <el-radio-button value="ANY">ANY</el-radio-button>
                        <el-radio-button value="N_OF_M">N_OF_M</el-radio-button>
                      </el-radio-group>
                    </el-form-item>
                    <el-form-item v-if="selectedNode.data.config.join === 'N_OF_M'" label="至少成功分支数（nOfM）">
                      <el-input-number
                        v-model="selectedNode.data.config.nOfM"
                        :min="1"
                        :max="Math.max(1, selectedNode.data.config.branches.length)"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                    <el-form-item label="失败策略">
                      <el-radio-group v-model="selectedNode.data.config.failMode" :disabled="!canEdit" size="small">
                        <el-radio-button value="FAIL_FAST">FAIL_FAST</el-radio-button>
                        <el-radio-button value="COLLECT">COLLECT</el-radio-button>
                      </el-radio-group>
                    </el-form-item>
                    <el-form-item label="超时时间（毫秒，1000~300000）">
                      <el-input-number
                        v-model="selectedNode.data.config.timeoutMs"
                        :min="1000"
                        :max="300000"
                        :step="1000"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                    <el-form-item label="合并模板（可选，留空按成功分支拼接）">
                      <el-input
                        v-model="selectedNode.data.config.mergeTemplate"
                        type="textarea"
                        :autosize="{ minRows: 2, maxRows: 5 }"
                        :disabled="!canEdit"
                        :placeholder="PAR_MERGE_PLACEHOLDER"
                      />
                    </el-form-item>
                    <div class="wf-form-tip">
                      分支并行执行（最多 4 个），按汇聚方式（ALL 全部成功 / ANY 任一成功 / N_OF_M 至少 nOfM 个）判定；合并模板可引用 <code>{{ PAR_MERGE_PLACEHOLDER.split('\n')[0] }}</code> 等分支输出。超时或失败策略见上文。
                    </div>
                  </template>

                  <template v-if="selectedNode.type === 'subflow'">
                    <el-form-item label="目标工作流">
                      <el-select
                        v-model="selectedNode.data.config.workflowId"
                        :disabled="!canEdit"
                        placeholder="选择已发布的工作流"
                        style="width: 100%"
                        filterable
                      >
                        <el-option
                          v-for="w in options.workflows.filter((x) => x.id !== currentId)"
                          :key="w.id"
                          :label="w.name + '（' + w.code + '）'"
                          :value="w.id"
                        />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="提问（支持变量）">
                      <el-input
                        v-model="selectedNode.data.config.question"
                        :disabled="!canEdit"
                        placeholder="如：{{start.question}}，留空则用输入映射中的 question"
                      />
                    </el-form-item>
                    <el-form-item label="输入映射（可选）">
                      <div class="wf-subflow-map">
                        <div
                          v-for="(val, key) in selectedNode.data.config.inputMapping"
                          :key="key"
                          class="wf-subflow-map-row"
                        >
                          <el-input :model-value="key" size="small" disabled style="width: 100px" />
                          <span class="wf-subflow-map-arrow">←</span>
                          <el-input
                            :model-value="val"
                            size="small"
                            :disabled="!canEdit"
                            placeholder="如：{{kb_1.text}}"
                            @update:model-value="(v) => setSubflowMap(key, v)"
                          />
                          <el-button link type="danger" size="small" :disabled="!canEdit" @click="removeSubflowMap(key)">删</el-button>
                        </div>
                        <div class="wf-subflow-map-add">
                          <el-input v-model="subflowMapKey" size="small" placeholder="目标参数名" style="width: 100px" />
                          <el-input v-model="subflowMapVal" size="small" placeholder="模板值，如 {{start.question}}" @keyup.enter="addSubflowMap" />
                          <el-button size="small" :disabled="!canEdit || !subflowMapKey" @click="addSubflowMap">添加</el-button>
                        </div>
                      </div>
                    </el-form-item>
                    <el-form-item label="超时时间（毫秒，1000~300000）">
                      <el-input-number
                        v-model="selectedNode.data.config.timeoutMs"
                        :min="1000"
                        :max="300000"
                        :step="1000"
                        :disabled="!canEdit"
                        controls-position="right"
                        style="width: 140px"
                      />
                    </el-form-item>
                    <div class="wf-form-tip">
                      调用另一个已发布工作流：目标工作流的开始节点接收 question 与输入映射参数，输出文本作为本节点输出，子流程逐节点明细可在运行记录中展开查看。嵌套最多 2 层，递归调用与超过层数会被拒绝。
                    </div>
                  </template>

                  <template v-if="selectedNode.type === 'output'">
                    <el-form-item label="输出模板（支持变量）">
                      <el-input
                        v-model="selectedNode.data.config.template"
                        type="textarea"
                        :rows="4"
                        :disabled="!canEdit"
                        :placeholder="'如：{{llm_1.text}}'"
                      />
                    </el-form-item>
                    <div class="wf-form-tip">留空时默认取上游最近一个已执行成功的 LLM / 检索 / 工具节点文本。</div>
                  </template>
                </el-form>

                <div v-if="upperVars.length" class="wf-vars">
                  <div class="wf-vars-title">上层循环变量（点击复制）</div>
                  <div class="wf-vars-list">
                    <button
                      v-for="v in upperVars"
                      :key="v"
                      type="button"
                      class="wf-var-chip mono"
                      @click="copyText(v)"
                    >{{ v }}</button>
                  </div>
                </div>

                <div class="wf-vars">
                  <div class="wf-vars-title">可引用变量（点击复制）</div>
                  <div class="wf-vars-list">
                    <button
                      v-for="v in nodeVars(selectedNode)"
                      :key="v"
                      type="button"
                      class="wf-var-chip mono"
                      @click="copyText(v)"
                    >{{ v }}</button>
                  </div>
                </div>

                <div class="wf-config-foot">
                  <el-button
                    v-if="canEdit"
                    size="small"
                    :icon="CopyDocument"
                    :disabled="selectedNode.type === 'start'"
                    title="复制节点（Ctrl+C），再按 Ctrl+V 粘贴"
                    @click="copySelectedNode"
                  >复制</el-button>
                  <el-button
                    v-if="canEdit"
                    type="danger"
                    plain
                    size="small"
                    :icon="Delete"
                    :disabled="selectedNode.type === 'start'"
                    @click="deleteSelectedNode"
                  >删除节点</el-button>
                  <el-button size="small" @click="clearSelection">取消选中</el-button>
                </div>
              </template>

              <template v-else-if="selectedEdge">
                <div class="wf-config-head">
                  <span class="wf-config-type">连线</span>
                </div>
                <div class="wf-edge-info">
                  <div><b>{{ nodeLabel(selectedEdge.source) }}</b> → <b>{{ nodeLabel(selectedEdge.target) }}</b></div>
                  <div v-if="selectedEdge.sourceHandle" class="wf-edge-branch">
                    分支：{{ selectedEdge.sourceHandle === 'true' ? '是（条件成立）' : '否（条件不成立）' }}
                  </div>
                </div>
                <div class="wf-config-foot">
                  <el-button v-if="canEdit" type="danger" plain size="small" :icon="Delete" @click="deleteSelectedEdge">删除连线</el-button>
                  <el-button size="small" @click="clearSelection">取消选中</el-button>
                </div>
              </template>
            </aside>
          </div>
        </template>
        <div v-else class="wf-placeholder">
          <el-icon><Share /></el-icon>
          <div>请选择或新建一个工作流</div>
        </div>
      </section>
    </div>

    <!-- 试运行 / 运行详情 -->
    <el-dialog v-model="runDlg.visible" class="wf-run-dialog" :title="runDlg.readonly ? '运行详情' : '试运行'" width="880px" top="5vh">
      <template v-if="!runDlg.readonly">
        <div class="wf-run-form">
          <el-input
            v-model="runDlg.question"
            type="textarea"
            :rows="2"
            maxlength="2000"
            placeholder="输入问题（对应 {{start.question}}），如：哪些合同存在异常？"
            @keydown.ctrl.enter="doRun"
          />
          <div class="wf-run-tip">按已保存的版本执行；如有未保存修改会先自动保存。Ctrl + Enter 快速运行。</div>
        </div>
      </template>
      <template v-if="runDlg.result">
        <div class="wf-run-head">
          <span class="wf-run-status" :class="runDlg.result.status === 'SUCCESS' ? 'ok' : runDlg.result.status === 'WAITING' ? 'wait' : 'bad'">
            {{ runDlg.result.status === 'SUCCESS' ? '运行成功' : runDlg.result.status === 'WAITING' ? '等待审批' : runDlg.result.status === 'REJECTED' ? '审批驳回' : '运行失败' }}
          </span>
          <span class="wf-run-meta">
            耗时 {{ runDlg.result.durationMs ?? 0 }} ms · tokens {{ (runDlg.result.promptTokens || 0) + (runDlg.result.completionTokens || 0) }}
          </span>
          <span v-if="runDlg.result.question" class="wf-run-q">问题：{{ runDlg.result.question }}</span>
        </div>
        <el-alert
          v-if="runDlg.result.errorMsg"
          :title="runDlg.result.errorMsg"
          type="error"
          :closable="false"
          show-icon
          style="margin-bottom: 10px"
        />
        <div v-if="runDlg.result.outputText" class="wf-output-block">
          <div class="wf-block-title">输出结果</div>
          <pre class="wf-output">{{ runDlg.result.outputText }}</pre>
        </div>
        <div v-if="runDlg.result.nodeRuns && runDlg.result.nodeRuns.length" class="wf-output-block wf-nr-block">
          <div class="wf-block-title">
            <span>节点执行明细</span>
            <span class="wf-nr-stats">
              <span class="wf-nr-stat ok">成功 {{ nrStat.ok }}</span>
              <span v-if="nrStat.err" class="wf-nr-stat err">失败 {{ nrStat.err }}</span>
              <span v-if="nrStat.skip" class="wf-nr-stat skip">跳过 {{ nrStat.skip }}</span>
              <el-button link type="primary" size="small" @click.stop="toggleAllNr">
                {{ allNrExpanded ? '全部收起' : '全部展开' }}
              </el-button>
            </span>
          </div>
          <div class="wf-node-runs">
            <NodeRunItem
              v-for="(nr, idx) in runDlg.result.nodeRuns"
              :key="nr.nodeId"
              :nr="nr"
              :idx="idx + 1"
              prefix=""
              :expanded="expandedNr"
              @toggle="toggleNr"
            />
          </div>
        </div>
      </template>
      <template #footer>
        <el-button @click="runDlg.visible = false">关闭</el-button>
        <el-button v-if="!runDlg.readonly" type="primary" :icon="CaretRight" :loading="runDlg.running" @click="doRun">运行</el-button>
      </template>
    </el-dialog>

    <!-- 运行记录 -->
    <el-drawer v-model="runsDlg.visible" title="运行记录" size="660px">
      <el-table v-loading="runsDlg.loading" :data="runsDlg.rows" empty-text="还没有运行记录" size="small">
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="问题" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.question || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="76">
          <template #default="{ row }">
            <span class="wf-run-status" :class="row.status === 'SUCCESS' ? 'ok' : row.status === 'WAITING' ? 'wait' : 'bad'">{{ runStatusText(row.status) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="来源" width="66">
          <template #default="{ row }">{{ row.source === 'API' ? 'API' : row.source === 'AGENT' ? '智能体' : '页面' }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="78">
          <template #default="{ row }">{{ row.durationMs ?? 0 }}ms</template>
        </el-table-column>
        <el-table-column label="操作" width="70">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="viewRun(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <!-- API 调用 -->
    <el-dialog v-model="apiDlg.visible" title="API 调用" width="640px">
      <template v-if="current">
        <el-alert
          v-if="current.status !== 1"
          title="工作流尚未发布：发布后开放 API 才可调用"
          type="warning"
          :closable="false"
          show-icon
          style="margin-bottom: 12px"
        />
        <div class="wf-form-tip">地址按当前访问地址生成；第三方系统调用时请替换为后端服务实际地址。</div>
        <el-form label-width="88px" size="small" class="wf-api-form">
          <el-form-item label="调用地址">
            <code class="wf-code-block">{{ apiUrl }}</code>
          </el-form-item>
          <el-form-item label="方法 / 头">
            <code class="wf-code-block">POST · Content-Type: application/json · X-API-Key: {{ current.apiKey || '发布后生成' }}</code>
          </el-form-item>
          <el-form-item label="API Key">
            <el-input :model-value="current.apiKey || '（发布后生成）'" readonly class="mono">
              <template #append>
                <el-button :icon="CopyDocument" @click="copyText(current.apiKey, 'API Key 已复制')">复制</el-button>
              </template>
            </el-input>
          </el-form-item>
          <el-form-item label="请求体">
            <pre class="wf-code-block">{{ REQ_BODY_EXAMPLE }}</pre>
          </el-form-item>
          <el-form-item label="响应示例">
            <pre class="wf-code-block">{{ RESP_EXAMPLE }}</pre>
          </el-form-item>
          <el-form-item label="curl 示例">
            <pre class="wf-code-block">{{ apiCurl }}</pre>
          </el-form-item>
        </el-form>
        <div v-if="canEdit && current.apiKey" class="wf-api-foot">
          <el-button size="small" :icon="Key" @click="onResetKey">重置 API Key</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 新建 / 编辑信息 -->
    <el-dialog v-model="metaDlg.visible" :title="metaDlg.mode === 'create' ? '新建工作流' : '编辑信息'" width="480px">
      <el-form label-width="80px">
        <el-form-item label="名称">
          <el-input v-model="metaDlg.form.name" maxlength="64" placeholder="如：合同风险分析" />
        </el-form-item>
        <el-form-item label="编码">
          <el-input
            v-model="metaDlg.form.code"
            maxlength="40"
            :disabled="metaDlg.mode === 'edit'"
            placeholder="可选，留空自动生成；字母开头仅字母数字下划线"
          />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="metaDlg.form.description" type="textarea" :rows="2" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="metaDlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="metaDlg.saving" @click="submitMeta">保存</el-button>
      </template>
    </el-dialog>

    <!-- 人工审批待办 -->
    <el-drawer v-model="approvalDlg.visible" title="审批待办" size="720px">
      <div class="wf-appr-head">
        <el-radio-group v-model="approvalDlg.tab" size="small" @change="loadApprovals">
          <el-radio-button value="PENDING">待我审批</el-radio-button>
          <el-radio-button value="ALL">全部记录</el-radio-button>
        </el-radio-group>
        <el-button size="small" :icon="Refresh" :loading="approvalDlg.loading" @click="loadApprovals">刷新</el-button>
      </div>
      <div v-loading="approvalDlg.loading" class="wf-appr-list">
        <div v-for="a in approvalDlg.list" :key="a.id" class="wf-appr-item">
          <div class="wf-appr-top">
            <span class="wf-appr-status" :class="apprStatusClass(a.status)">{{ apprStatusText(a.status) }}</span>
            <span class="wf-appr-wf">{{ a.workflowName || ('工作流#' + a.workflowId) }}</span>
            <span class="wf-appr-node">{{ a.nodeLabel || a.nodeId }}</span>
          </div>
          <div class="wf-appr-q">{{ a.question || '（无输入问题）' }}</div>
          <div class="wf-appr-meta">
            发起人 {{ a.submitterName || '—' }} · 需角色 {{ a.roleCode }} · 提交于 {{ formatTime(a.createdAt) }}
            <template v-if="a.decidedAt"> · 处理于 {{ formatTime(a.decidedAt) }}（{{ a.approverName || '—' }}）</template>
          </div>
          <div v-if="a.comment" class="wf-appr-comment">审批意见：{{ a.comment }}</div>
          <div v-if="a.status === 'PENDING'" class="wf-appr-actions">
            <el-input v-model="approvalDlg.comments[a.id]" size="small" placeholder="审批意见（可选）" style="max-width: 340px" />
            <el-button size="small" type="success" :loading="approvalDlg.deciding === a.id" @click="onDecide(a, 'APPROVE')">通过</el-button>
            <el-button size="small" type="danger" plain :disabled="approvalDlg.deciding === a.id" @click="onDecide(a, 'REJECT')">驳回</el-button>
          </div>
        </div>
        <div v-if="!approvalDlg.list.length && !approvalDlg.loading" class="wf-list-empty">暂无审批任务</div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.wf-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.wf-card {
  display: flex;
  align-items: stretch;
  padding: 0;
  overflow: hidden;
  min-height: 660px;
}

.wf-side {
  width: 236px;
  flex-shrink: 0;
  border-right: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  background: #fbfcfe;
}

.wf-side-head {
  padding: 12px;
  border-bottom: 1px solid var(--line-soft);
}

.wf-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  max-height: 720px;
}

.wf-item {
  padding: 10px 10px;
  border-radius: 10px;
  border: 1px solid transparent;
  cursor: pointer;
  transition: all 0.15s;
}

.wf-item:hover {
  background: #f1f5ff;
}

.wf-item.active {
  background: #eef4ff;
  border-color: #c7d8fd;
}

.wf-item-top {
  display: flex;
  align-items: center;
  gap: 6px;
  justify-content: space-between;
}

.wf-item-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.wf-item-code {
  font-family: var(--font-mono);
  font-size: 11px;
  color: var(--ink-400);
  margin-top: 2px;
}

.wf-item-desc {
  font-size: 11px;
  color: var(--ink-500);
  margin-top: 4px;
  line-height: 1.5;
}

.wf-list-empty {
  text-align: center;
  color: var(--ink-400);
  font-size: 12px;
  padding: 28px 0;
}

.wf-status {
  flex-shrink: 0;
  font-size: 11px;
  line-height: 1;
  padding: 4px 7px;
  border-radius: 999px;
  font-weight: 500;
}

.wf-status.draft {
  background: #f1f5f9;
  color: #64748b;
}

.wf-status.on {
  background: #e8f8ee;
  color: #16a34a;
}

.wf-status.off {
  background: #fdecec;
  color: #dc2626;
}

.wf-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.wf-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 10px 14px;
  border-bottom: 1px solid var(--line);
  background: #fff;
}

.wf-toolbar-info {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.wf-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 220px;
}

.wf-code {
  font-size: 11px;
  color: var(--ink-400);
}

.wf-dirty {
  font-size: 11px;
  color: #d97706;
  background: #fff7e6;
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
}

.wf-toolbar-actions {
  display: flex;
  align-items: center;
  gap: 0;
  flex-wrap: wrap;
}

.wf-editor {
  flex: 1;
  display: flex;
  align-items: stretch;
  min-height: 600px;
}

.wf-palette {
  width: 126px;
  flex-shrink: 0;
  border-right: 1px solid var(--line-soft);
  padding: 12px 10px;
  background: #fbfcfe;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.wf-palette-title {
  font-size: 11px;
  color: var(--ink-400);
  font-weight: 600;
  letter-spacing: 0.4px;
}

.wf-pal-item {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 7px 8px;
  font-size: 12px;
  color: var(--ink-700);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.15s;
  text-align: left;
  white-space: nowrap;
}

.wf-pal-item:hover:not(:disabled) {
  border-color: #b8cbfb;
  background: #f5f8ff;
  color: var(--brand);
}

.wf-pal-item:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.wf-pal-item[draggable='true'] {
  cursor: grab;
  user-select: none;
}

.wf-pal-item[draggable='true']:active {
  cursor: grabbing;
}

.wf-pal-item .el-icon {
  font-size: 14px;
  flex-shrink: 0;
}

.wf-palette-tip {
  margin-top: 6px;
  font-size: 11px;
  color: var(--ink-400);
  line-height: 1.7;
}

.wf-canvas {
  flex: 1;
  min-width: 0;
  position: relative;
  height: 640px;
  background: #f7f9fd;
  background-image: radial-gradient(#d8e1f0 1px, transparent 1px);
  background-size: 20px 20px;
}

.wf-canvas.drag-over {
  box-shadow: inset 0 0 0 2px #93c5fd;
  background-color: #eef5ff;
}

.wf-canvas :deep(.vue-flow) {
  width: 100%;
  height: 100%;
}

/* 选择器带上 .vue-flow__node 前缀，提高特异性：
   默认主题里内置节点类型会改写 handle 颜色（如 output 类型的 handle 是玫红 #ff0072），
   同权重时靠样式注入顺序决胜，不稳定，这里显式压过。 */
.wf-canvas :deep(.vue-flow__node .vue-flow__handle) {
  width: 10px;
  height: 10px;
  background: #3b6cf6;
  border: 2px solid #fff;
  box-shadow: 0 0 0 1px #c7d8fd;
}

.wf-canvas :deep(.vue-flow__node .vue-flow__handle:hover) {
  background: #2f56c5;
}

.wf-handle-yes {
  background: #16a34a !important;
}

.wf-handle-no {
  background: #94a3b8 !important;
}

.wf-canvas :deep(.vue-flow__edge-path) {
  cursor: pointer;
}

.wf-canvas :deep(.vue-flow__node) {
  cursor: grab;
}

/* Vue Flow 默认主题（theme-default.css）为内置节点类型 default / input / output 预置了
   边框、内边距、固定宽度与 hover/selected 阴影。本平台的业务节点类型名恰好也叫 output，
   会命中 `.vue-flow__node-output`，导致输出节点被套上玫红边框(#ff0072) + 10px 内边距 +
   150px 固定宽度，内部 .wf-node 撑破外壳、文字溢出到框外。
   这里把节点外壳重置为完全透明，节点外观全部由 .wf-node 自身控制。
   选择器用 `.vue-flow__node` 前缀复合以提高特异性，确保能压过主题里的 :hover / :focus / .selected 规则。 */
.wf-canvas :deep(.vue-flow__node.vue-flow__node-default),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-input),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-output),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-default:hover),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-input:hover),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-output:hover),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-default.selected),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-input.selected),
.wf-canvas :deep(.vue-flow__node.vue-flow__node-output.selected) {
  padding: 0;
  border: 0;
  border-radius: 0;
  width: auto;
  min-width: 0;
  max-width: none;
  font-size: inherit;
  text-align: left;
  color: inherit;
  background: transparent;
  box-shadow: none;
  outline: none;
}

.wf-canvas :deep(.vue-flow__node:active) {
  cursor: grabbing;
}

.wf-node {
  position: relative;
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 168px;
  max-width: 210px;
  padding: 9px 14px 9px 10px;
  background: #fff;
  border: 1px solid #dbe3ef;
  border-left: 4px solid #94a3b8;
  border-radius: 10px;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.06);
  font-size: 12px;
  transition: box-shadow 0.15s, border-color 0.15s;
}

.wf-node.active {
  border-color: #3b6cf6;
  box-shadow: 0 0 0 2px rgba(59, 108, 246, 0.22), 0 4px 12px rgba(15, 23, 42, 0.1);
}

.wf-node-ic {
  font-size: 16px;
  flex-shrink: 0;
}

.wf-node-body {
  min-width: 0;
  line-height: 1.45;
}

.wf-node-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-800);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.wf-node-sub {
  font-size: 11px;
  color: var(--ink-500);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.wf-t-start {
  border-left-color: #10b981;
}
.wf-t-start .wf-node-ic,
.wf-t-start .wf-nr-type {
  color: #10b981;
}

.wf-t-kb {
  border-left-color: #3b6cf6;
}
.wf-t-kb .wf-node-ic {
  color: #3b6cf6;
}

.wf-t-ont {
  border-left-color: #14b8a6;
}
.wf-t-ont .wf-node-ic {
  color: #14b8a6;
}

.wf-t-tool {
  border-left-color: #f59e0b;
}
.wf-t-tool .wf-node-ic {
  color: #f59e0b;
}

.wf-t-llm {
  border-left-color: #8b5cf6;
}
.wf-t-llm .wf-node-ic {
  color: #8b5cf6;
}

.wf-t-condition {
  border-left-color: #ec4899;
}
.wf-t-condition .wf-node-ic {
  color: #ec4899;
}
.wf-t-condition .wf-node-body {
  padding-right: 16px;
}

.wf-t-approval {
  border-left-color: #db2777;
}
.wf-t-approval .wf-node-ic {
  color: #db2777;
}

.wf-t-loop {
  border-left-color: #0284c7;
}
.wf-t-loop .wf-node-ic {
  color: #0284c7;
}

.wf-t-parallel {
  border-left-color: #9333ea;
}
.wf-t-parallel .wf-node-ic {
  color: #9333ea;
}
.wf-t-subflow {
  border-left-color: #0ea5e9;
}
.wf-t-subflow .wf-node-ic {
  color: #0ea5e9;
}
.wf-subflow-map {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.wf-subflow-map-row,
.wf-subflow-map-add {
  display: flex;
  align-items: center;
  gap: 6px;
}
.wf-subflow-map-arrow {
  color: var(--ink-400);
  font-size: 12px;
}

/* 子画布导航条 */
.wf-subbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 7px 14px;
  background: #f5f8ff;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-600);
}

.wf-subbar-tag {
  font-size: 11px;
  font-weight: 600;
  color: #2f56c5;
  background: #e3ecff;
  border-radius: 999px;
  padding: 2px 8px;
  flex-shrink: 0;
}

.wf-subbar-crumb {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-weight: 600;
  color: var(--ink-800);
}

.wf-subbar-crumb .el-icon {
  font-size: 11px;
  color: var(--ink-400);
}

.wf-crumb-link {
  border: none;
  background: none;
  color: #2f56c5;
  cursor: pointer;
  font-size: 12px;
  padding: 0;
  font-weight: 600;
}

.wf-crumb-link:hover {
  text-decoration: underline;
}

.wf-crumb-cur {
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.wf-subbar-tip {
  color: var(--ink-400);
  font-size: 11px;
}

.wf-subbar .el-button {
  margin-left: auto;
}

/* 容器子流程 / 并行分支配置卡片 */
.wf-subgraph-box {
  border: 1px dashed #c7d8fd;
  background: #f7f9ff;
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: flex-start;
}

.wf-subgraph-info {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.wf-subgraph-name {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-700);
}

.wf-subgraph-count {
  font-size: 11px;
  color: var(--ink-500);
}

.wf-branch-list {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: flex-start;
}

.wf-branch-item {
  width: 100%;
  box-sizing: border-box;
  border: 1px solid var(--line-soft);
  border-radius: 8px;
  padding: 6px 8px;
  background: #fbfcfe;
}

.wf-branch-row {
  display: flex;
  align-items: center;
  gap: 4px;
}

.wf-branch-sub {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 4px;
}

.wf-branch-stat {
  font-size: 11px;
  color: var(--ink-500);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.wf-t-output {
  border-left-color: #64748b;
}
.wf-t-output .wf-node-ic {
  color: #64748b;
}

.wf-branch {
  position: absolute;
  right: 10px;
  font-size: 10px;
  line-height: 1;
  color: var(--ink-500);
  pointer-events: none;
}

.wf-branch-yes {
  top: 36%;
  transform: translateY(-50%);
  color: #16a34a;
}

.wf-branch-no {
  top: 74%;
  transform: translateY(-50%);
}

.wf-empty {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-400);
  font-size: 13px;
  pointer-events: none;
}

.wf-edge-bar {
  position: absolute;
  left: 50%;
  bottom: 16px;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 10px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 999px;
  padding: 5px 8px 5px 14px;
  font-size: 12px;
  color: var(--ink-600);
  box-shadow: 0 4px 14px rgba(15, 23, 42, 0.1);
  z-index: 5;
}

.wf-config {
  width: 318px;
  flex-shrink: 0;
  border-left: 1px solid var(--line);
  background: #fff;
  padding: 14px 14px 16px;
  overflow-y: auto;
  max-height: 640px;
}

.wf-config-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.wf-config-type {
  font-size: 12px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 999px;
  background: #eef4ff;
  color: #2f56c5;
}

.wf-config-id {
  font-size: 11px;
  color: var(--ink-400);
  background: #f6f8fc;
  border-radius: 6px;
  padding: 2px 7px;
}

.wf-form :deep(.el-form-item) {
  margin-bottom: 12px;
}

.wf-form :deep(.el-form-item__label) {
  font-size: 12px;
  color: var(--ink-600);
  margin-bottom: 4px;
  line-height: 1.4;
}

.wf-form-tip {
  font-size: 11px;
  color: var(--ink-500);
  line-height: 1.65;
  background: #f7f9fd;
  border: 1px solid var(--line-soft);
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 10px;
}

.wf-form-tip code {
  background: #eef2ff;
  padding: 0 4px;
  border-radius: 4px;
  color: #4338ca;
}

.wf-vars {
  margin-top: 6px;
  border-top: 1px dashed var(--line);
  padding-top: 10px;
}

.wf-vars-title {
  font-size: 11px;
  color: var(--ink-400);
  margin-bottom: 6px;
}

.wf-vars-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.wf-var-chip {
  font-size: 11px;
  color: #4338ca;
  background: #eef2ff;
  border: 1px solid #dfe5ff;
  border-radius: 6px;
  padding: 2px 7px;
  cursor: pointer;
}

.wf-var-chip:hover {
  background: #e0e7ff;
}

.wf-config-foot {
  display: flex;
  gap: 8px;
  margin-top: 16px;
  padding-top: 12px;
  border-top: 1px solid var(--line-soft);
}

.wf-edge-info {
  font-size: 13px;
  color: var(--ink-700);
  line-height: 1.9;
}

.wf-edge-branch {
  font-size: 12px;
  color: var(--ink-500);
}

.wf-placeholder {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-400);
  font-size: 13px;
}

.wf-placeholder .el-icon {
  font-size: 34px;
}

.wf-run-form {
  margin-bottom: 12px;
}

.wf-run-tip {
  font-size: 11px;
  color: var(--ink-400);
  margin-top: 6px;
}

.wf-run-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 10px;
  font-size: 12px;
  color: var(--ink-500);
}

.wf-run-status {
  font-size: 11px;
  padding: 3px 8px;
  border-radius: 999px;
  font-weight: 600;
}

.wf-run-status.ok {
  background: #e8f8ee;
  color: #16a34a;
}

.wf-run-status.bad {
  background: #fdecec;
  color: #dc2626;
}

.wf-run-status.wait {
  background: #fef3e2;
  color: #d97706;
}

/* ===== 审批待办 ===== */
.wf-appr-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.wf-appr-list { min-height: 120px; }
.wf-appr-item {
  border: 1px solid var(--line, #e2e8f0);
  border-radius: 10px;
  padding: 12px 14px;
  margin-bottom: 10px;
  background: #fff;
}
.wf-appr-top {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
}
.wf-appr-status {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  font-weight: 600;
}
.wf-appr-status.wait { background: #fef3e2; color: #d97706; }
.wf-appr-status.ok { background: #e8f8ee; color: #16a34a; }
.wf-appr-status.bad { background: #fdecec; color: #dc2626; }
.wf-appr-wf { font-weight: 600; color: var(--ink-800, #1e293b); }
.wf-appr-node { font-size: 12px; color: var(--ink-500, #64748b); }
.wf-appr-q { font-size: 13px; color: var(--ink-700, #334155); margin-bottom: 4px; }
.wf-appr-meta { font-size: 11px; color: var(--ink-400, #94a3b8); margin-bottom: 8px; }
.wf-appr-comment {
  font-size: 12px;
  color: var(--ink-600, #475569);
  background: #f8fafc;
  border-radius: 6px;
  padding: 6px 8px;
  margin-bottom: 8px;
}
.wf-appr-actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }

.wf-run-q {
  color: var(--ink-600);
}

.wf-block-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-700);
  margin: 12px 0 8px;
}

.wf-output {
  margin: 0;
  padding: 12px;
  background: #f7f9fd;
  border: 1px solid var(--line-soft);
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--ink-800);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 260px;
  overflow-y: auto;
  font-family: var(--font-sans);
}

/* ---------- 节点执行明细 ---------- */
.wf-nr-stats {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 400;
}

.wf-nr-stat {
  font-size: 11px;
  padding: 1px 8px;
  border-radius: 999px;
  line-height: 1.6;
}

.wf-nr-stat.ok {
  background: #e8f8ee;
  color: #16a34a;
}

.wf-nr-stat.err {
  background: #fdecec;
  color: #dc2626;
}

.wf-nr-stat.skip {
  background: #f1f5f9;
  color: #64748b;
}

.wf-node-runs {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  max-height: 46vh;
  overflow-y: auto;
  padding-right: 4px;
}

.wf-nr {
  border: 1px solid var(--line-soft);
  border-radius: 10px;
  background: #fff;
  overflow: hidden;
  min-width: 0;
  flex: 0 0 auto;
  transition: box-shadow 0.15s ease;
}

.wf-nr:hover {
  box-shadow: 0 2px 10px rgba(59, 108, 246, 0.08);
}

.wf-nr.st-SKIPPED {
  background: #fbfcfe;
}

.wf-nr.st-SKIPPED .wf-nr-head,
.wf-nr.st-SKIPPED .wf-nr-sum {
  opacity: 0.72;
}

.wf-nr.st-ERROR {
  border-color: #f3c6c6;
}

.wf-nr-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 12px;
  cursor: pointer;
  font-size: 13px;
  color: var(--ink-700);
  min-width: 0;
}

.wf-nr-head:hover {
  background: #f7f9fd;
}

.wf-nr-idx {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #eef2f7;
  color: var(--ink-500);
  font-size: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.wf-nr-ic {
  font-size: 15px;
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
}

.wf-nr-label {
  font-weight: 600;
  color: var(--ink-900);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 240px;
}

.wf-nr-type {
  font-size: 11px;
  color: var(--ink-500);
  border: 1px solid var(--line-soft);
  border-radius: 4px;
  padding: 0 5px;
  line-height: 16px;
  flex-shrink: 0;
}

.wf-nr-status {
  font-size: 11px;
  padding: 1px 8px;
  border-radius: 999px;
  flex-shrink: 0;
  line-height: 1.6;
}

.wf-nr.st-SUCCESS .wf-nr-status {
  background: #e8f8ee;
  color: #16a34a;
}

.wf-nr.st-ERROR .wf-nr-status {
  background: #fdecec;
  color: #dc2626;
}

.wf-nr.st-SKIPPED .wf-nr-status {
  background: #f1f5f9;
  color: #64748b;
}

.wf-nr-ms {
  margin-left: auto;
  font-size: 11px;
  color: var(--ink-400);
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
}

.wf-nr-arrow {
  color: var(--ink-400);
  font-size: 13px;
  flex-shrink: 0;
}

.wf-nr-sum {
  padding: 0 12px 8px 40px;
  font-size: 12px;
  color: var(--ink-500);
  line-height: 1.6;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.wf-nr-body {
  border-top: 1px dashed var(--line-soft);
  padding: 10px 12px 12px 40px;
  background: #fbfcfe;
  min-width: 0;
}

.wf-nr-err {
  color: #b91c1c;
  background: #fdecec;
  border: 1px solid #f6cccc;
  border-radius: 8px;
  padding: 8px 10px;
  font-size: 12px;
  line-height: 1.65;
  margin-bottom: 8px;
  white-space: pre-wrap;
  word-break: break-word;
}

.wf-nr-out {
  margin: 0;
  padding: 10px 12px;
  background: #fff;
  border: 1px solid var(--line-soft);
  border-radius: 8px;
  font-size: 12px;
  line-height: 1.75;
  color: var(--ink-700);
  white-space: pre-wrap;
  word-break: break-word;
  overflow-wrap: anywhere;
  max-width: 100%;
  max-height: 300px;
  overflow-y: auto;
  font-family: var(--font-sans);
}

.wf-run-dialog .el-dialog__body {
  max-height: 86vh;
  overflow-y: auto;
}

.wf-code-block {
  display: block;
  width: 100%;
  margin: 0;
  padding: 8px 10px;
  background: #f7f9fd;
  border: 1px solid var(--line-soft);
  border-radius: 8px;
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-700);
  white-space: pre-wrap;
  word-break: break-all;
}

.wf-api-foot {
  display: flex;
  justify-content: flex-end;
}

/* 条件分支：多条件规则卡片 */
.wf-cond-rule {
  border: 1px solid var(--line-soft);
  border-radius: 8px;
  padding: 8px 10px 2px;
  margin-bottom: 8px;
  background: #fbfcfe;
}

.wf-cond-rule-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}

.wf-cond-rule-idx {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-700);
}

/* 节点运行明细：重试次数徽标 */
.wf-nr-attempts {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 999px;
  background: #fff7e6;
  color: #b45309;
  flex-shrink: 0;
  white-space: nowrap;
}
</style>
