<script setup>
defineOptions({ name: 'Agent' })
import { ref, reactive, computed, onActivated, onBeforeUnmount, onMounted, nextTick, shallowRef } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import {
  listAgents, getAgentOptions, createAgent, updateAgent, deleteAgent,
  agentChatStream, listConversations, listConversationMessages, deleteConversation,
} from '../api/agent'
import { getOrgTree } from '../api/system'
import { listWorkflows } from '../api/workflow'
import { listPrompts } from '../api/prompt'
import { authState, hasPerm } from '../store/auth'
import { useRouter } from 'vue-router'
import ProfileFields from '../workbench/ProfileFields.vue'
import { bindingInfo, readProfile, removeProfile, saveProfile, taskKey } from '../workbench/storage.js'
import FeedbackBar from '../components/FeedbackBar.vue'

const canEdit = computed(() => hasPerm('agent:edit'))

const agents = ref([])
const loadingAgents = ref(false)
const currentAgentId = ref(null)
const currentAgent = computed(() => agents.value.find((a) => a.id === currentAgentId.value) || null)

const options = reactive({ models: [], kbs: [], domains: [], tools: [], workflows: [] })
const optionsLoading = ref(false)
let optionsPromise = null
const orgTree = ref([])

const conversations = ref([])
const currentConvId = ref(null)
const messages = ref([])
const loadingMessages = ref(false)
const sending = ref(false)
/** 正在流式生成的助手消息（用于隐藏占位气泡、显示光标） */
const streamingMessage = computed(() => messages.value.find((m) => m._streaming))
const chatInput = ref('')
const chatBody = ref(null)
const openRefs = reactive({})
/** 人工引用模式下本轮选中的工具 id（发送后清空） */
const manualRefToolIds = ref([])

const manualMode = computed(() => currentAgent.value?.toolMode === 'MANUAL' && !currentAgent.value?.workflowId)
/** 当前智能体是否为工作流型（绑定工作流后对话按工作流 DAG 执行） */
const workflowMode = computed(() => !!currentAgent.value?.workflowId)
/** 当前智能体已绑定且启用中的工具（用于输入区引用） */
const manualToolOptions = computed(() => {
  const bound = currentAgent.value?.toolIds || []
  return (options.tools || []).filter((t) => bound.includes(t.id))
})

function toggleRefTool(id) {
  const list = manualRefToolIds.value
  if (list.includes(id)) {
    manualRefToolIds.value = list.filter((x) => x !== id)
  } else {
    manualRefToolIds.value = [...list, id]
  }
}

function clearRefTools() {
  manualRefToolIds.value = []
}

function triggerLabel(tc) {
  if (tc?.triggerSource === 'MANUAL') return '人工引用'
  if (tc?.triggerSource === 'TEST') return '页面测试'
  return '模型自动'
}

const dialog = reactive({ visible: false, saving: false, editingId: null, form: emptyForm() })

// ---------- 从提示词库选择模板（需 prompt:view） ----------
const canPickPrompt = computed(() => hasPerm('prompt:view'))
const agentVarHint = '{' + '{agentName}' + '} / {' + '{kbNames}' + '}'
const promptPicker = ref({ visible: false, loading: false, keyword: '', list: [] })
const promptPickerRows = computed(() => {
  const kw = promptPicker.value.keyword.trim().toLowerCase()
  let list = promptPicker.value.list || []
  if (kw) {
    list = list.filter((p) => [p.name, p.code, p.description || '', p.content || '']
      .some((s) => String(s || '').toLowerCase().includes(kw)))
  }
  return list.map((p) => ({
    ...p,
    preview: String(p.content || '').replace(/\s+/g, ' ').slice(0, 140),
  }))
})

function varText(name) {
  return '{' + '{' + name + '}' + '}'
}

async function openPromptPicker() {
  if (!canPickPrompt.value) return
  promptPicker.value = { visible: true, loading: true, keyword: '', list: [] }
  try {
    promptPicker.value.list = (await listPrompts({ status: 1 })) || []
  } catch (e) {
    promptPicker.value.list = []
  } finally {
    promptPicker.value.loading = false
  }
}

function fillAgentTemplateVars(content) {
  const kbNames = (dialog.form.kbIds || [])
    .map((id) => (options.kbs || []).find((b) => b.id === id)?.name)
    .filter(Boolean)
    .join('、')
  const vars = { agentName: dialog.form.name || '智能助手', kbNames: kbNames || '知识库' }
  return String(content || '').replace(/\{\{\s*([A-Za-z_][A-Za-z0-9_.\-]*)\s*\}\}/g, (all, key) => (
    vars[key] !== undefined ? vars[key] : all
  ))
}

async function choosePromptTemplate(p) {
  const hasExisting = !!(dialog.form.systemPrompt || '').trim()
  if (hasExisting) {
    try {
      await ElMessageBox.confirm(
        `当前系统提示词已有内容，使用「${p.name}」将覆盖现有内容，继续吗？`,
        '使用提示词模板',
        { type: 'warning', confirmButtonText: '覆盖并填入', cancelButtonText: '取消' },
      )
    } catch (e) {
      return
    }
  }
  dialog.form.systemPrompt = fillAgentTemplateVars(p.content)
  promptPicker.value.visible = false
  const rest = [...new Set((dialog.form.systemPrompt.match(/\{\{\s*[A-Za-z_][A-Za-z0-9_.\-]*\s*\}\}/g) || []))]
  if (rest.length) {
    ElMessage.success(`已填入「${p.name}」，剩余变量 ${rest.join('、')} 请按需手工替换`)
  } else {
    ElMessage.success(`已填入提示词模板「${p.name}」，可继续编辑`)
  }
}

function emptyForm() {
  return {
    name: '',
    description: '',
    systemPrompt: '',
    modelId: null,
    kbIds: [],
    domainIds: [],
    topK: 4,
    ontTopK: 8,
    status: 1,
    orgId: authState.user?.orgId || null,
    toolIds: [],
    toolMode: 'AUTO',
    workflowId: null,
  }
}

function toolsArgsText(tc) {
  try {
    return JSON.stringify(tc?.args || {})
  } catch (e) {
    return '{}'
  }
}

function formatTime(t) {
  if (!t) return '—'
  return String(t).replace('T', ' ').slice(0, 16)
}

// 取该助手消息的前一条用户问题，作为反馈的问题快照
function getQuestionFor(m, i) {
  for (let j = i - 1; j >= 0; j--) {
    if (messages.value[j]?.role === 'user') return messages.value[j].content || ''
  }
  return ''
}

function nowLocal() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

function propsText(props) {
  return Object.entries(props || {})
    .map(([k, v]) => `${k}：${v}`)
    .join('；')
}

// ---------- 配置项 ----------
function ensureOptions(force = false) {
  if (optionsPromise && !force) return optionsPromise
  optionsLoading.value = true
  optionsPromise = (async () => {
    try {
      const wfP = hasPerm('workflow:view')
        ? listWorkflows().catch(() => [])
        : Promise.resolve([])
      const [o, tree, wfs] = await Promise.all([getAgentOptions(), getOrgTree(), wfP])
      options.models = o?.models || []
      options.kbs = o?.kbs || []
      options.domains = o?.domains || []
      options.tools = o?.tools || []
      options.workflows = wfs || []
      orgTree.value = tree || []
    } catch (e) {
      optionsPromise = null
    } finally {
      optionsLoading.value = false
    }
  })()
  return optionsPromise
}

// ---------- 智能体列表 ----------
async function loadAgents() {
  loadingAgents.value = true
  try {
    agents.value = (await listAgents()) || []
    if (currentAgentId.value && !agents.value.some((a) => a.id === currentAgentId.value)) {
      resetChat()
      currentAgentId.value = null
    }
    if (!currentAgentId.value && agents.value.length) {
      await selectAgent(agents.value[0])
    }
  } finally {
    loadingAgents.value = false
  }
}

async function selectAgent(a) {
  if (!a) return
  if (currentAgentId.value === a.id && (messages.value.length || currentConvId.value)) return
  currentAgentId.value = a.id
  currentConvId.value = null
  messages.value = []
  chatInput.value = ''
  clearRefTools()
  clearOpenRefs()
  await loadConversations()
  if (conversations.value.length) {
    await openConversation(conversations.value[0].id)
  }
}

function resetChat() {
  conversations.value = []
  currentConvId.value = null
  messages.value = []
  chatInput.value = ''
  clearRefTools()
  clearOpenRefs()
}

// ---------- 会话历史 ----------
async function loadConversations() {
  if (!currentAgentId.value) {
    conversations.value = []
    return
  }
  try {
    conversations.value = (await listConversations(currentAgentId.value)) || []
  } catch (e) {
    conversations.value = []
  }
}

async function openConversation(id) {
  if (!id) return
  currentConvId.value = id
  loadingMessages.value = true
  try {
    messages.value = (await listConversationMessages(id)) || []
    clearOpenRefs()
    scrollToBottom()
  } catch (e) {
    messages.value = []
  } finally {
    loadingMessages.value = false
  }
}

function onConvChange(id) {
  if (id) {
    openConversation(id)
  } else {
    currentConvId.value = null
    messages.value = []
    clearOpenRefs()
  }
}

function newConversation() {
  currentConvId.value = null
  messages.value = []
  chatInput.value = ''
  clearRefTools()
  clearOpenRefs()
}

async function deleteCurrentConversation() {
  if (!currentConvId.value) return
  try {
    await ElMessageBox.confirm('删除后该会话的历史消息将一并清除，确定删除？', '删除会话', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch (e) {
    return
  }
  await deleteConversation(currentConvId.value)
  ElMessage.success('会话已删除')
  const wasCurrent = currentConvId.value
  currentConvId.value = null
  messages.value = []
  clearOpenRefs()
  await loadConversations()
  if (conversations.value.length) {
    await openConversation(conversations.value[0].id)
  } else if (wasCurrent) {
    newConversation()
  }
}

// ---------- 对话 ----------
const examples = computed(() => {
  const a = currentAgent.value
  if (!a) return []
  if (a.workflowId) {
    return ['哪些合同存在异常？', '帮我分析一下相关数据']
  }
  const hasOnt = (a.domainIds && a.domainIds.length) || a.domainId
  if (hasOnt) {
    return [
      '这个领域里有哪些主要实体和关系？',
      '有哪些异常或需要重点关注的事项？',
      '相关制度依据是什么？',
    ]
  }
  if (a.kbIds && a.kbIds.length) {
    return ['这份资料的主要内容是什么？', '有哪些关键流程和要求？']
  }
  return ['用一句话介绍你自己', '你能帮我做什么？']
})

const currentBindings = computed(() => {
  const a = currentAgent.value
  if (!a) return []
  if (a.workflowId) {
    return [
      { label: '类型', value: '工作流型' },
      { label: '工作流', value: a.workflowName || `#${a.workflowId}` },
    ]
  }
  const out = [{ label: '模型', value: a.modelName || '默认模型' }]
  if (a.kbNames && a.kbNames.length) out.push({ label: '知识库', value: a.kbNames.join('、') })
  if (a.domainNames && a.domainNames.length) out.push({ label: '本体域', value: a.domainNames.join('、') })
  else if (a.domainName) out.push({ label: '本体域', value: a.domainName })
  if (a.toolNames && a.toolNames.length) {
    out.push({ label: '工具', value: `${a.toolNames.join('、')}（${a.toolMode === 'MANUAL' ? '人工引用' : '模型自动'}）` })
  }
  out.push({ label: '召回', value: `知识库 ${a.topK ?? 4} · 本体 ${a.ontTopK ?? 8}` })
  return out
})

function scrollToBottom() {
  nextTick(() => {
    const el = chatBody.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

async function sendMessage(preset) {
  const agent = currentAgent.value
  if (!agent || sending.value) return
  if (agent.status === 0) {
    ElMessage.warning('智能体已停用，请先启用')
    return
  }
  const q = (typeof preset === 'string' ? preset : chatInput.value).trim()
  if (!q) {
    ElMessage.warning('请输入要提问的内容')
    return
  }
  if (q.length > 2000) {
    ElMessage.warning('问题不能超过 2000 字')
    return
  }
  const availableIds = manualToolOptions.value.map((t) => t.id)
  const selectedTools = manualMode.value
    ? [...manualRefToolIds.value].filter((id) => availableIds.includes(id))
    : []
  const selectedNames = manualToolOptions.value.filter((t) => selectedTools.includes(t.id)).map((t) => t.name)
  chatInput.value = ''
  sending.value = true
  const userKey = 'u-' + Date.now()
  const assistantKey = 'a-' + Date.now()
  messages.value.push({
    id: userKey,
    role: 'user',
    content: q,
    toolRefIds: selectedTools,
    toolRefNames: selectedNames,
    createdAt: nowLocal(),
    _live: true,
  })
  messages.value.push({
    id: assistantKey,
    role: 'assistant',
    content: '',
    kbHits: [],
    ontInstances: [],
    ontEdges: [],
    toolCalls: [],
    domainId: null,
    domainName: '',
    model: '',
    modelName: '',
    promptTokens: 0,
    completionTokens: 0,
    createdAt: nowLocal(),
    _live: true,
    _streaming: true,
    status: '正在连接…',
  })
  // 取到数组里的响应式代理，后续流式增量直接改它即可触发渲染
  const liveMsg = messages.value[messages.value.length - 1]
  scrollToBottom()
  try {
    await agentChatStream(
      {
        agentId: agent.id,
        conversationId: currentConvId.value || undefined,
        question: q,
        toolIds: selectedTools.length ? selectedTools : undefined,
      },
      {
        meta: (d) => {
          if (d?.conversationId) currentConvId.value = d.conversationId
        },
        status: (d) => {
          liveMsg.status = d?.text || ''
        },
        delta: (d) => {
          if (d?.content) {
            liveMsg.content += d.content
            if (liveMsg.status) liveMsg.status = ''
            scrollToBottom()
          }
        },
        done: (vo) => {
          if (!vo) return
          liveMsg.content = vo.answer != null ? vo.answer : liveMsg.content
          liveMsg.kbHits = vo.kbHits || []
          liveMsg.ontInstances = vo.ontInstances || []
          liveMsg.ontEdges = vo.ontEdges || []
          liveMsg.toolCalls = vo.toolCalls || []
          liveMsg.domainId = vo.domainId
          liveMsg.domainName = vo.domainName || ''
          liveMsg.model = vo.model
          liveMsg.modelName = vo.modelName
          liveMsg.promptTokens = vo.promptTokens
          liveMsg.completionTokens = vo.completionTokens
          if (vo.traceId) liveMsg.traceId = vo.traceId
          if (vo.conversationId) currentConvId.value = vo.conversationId
        },
      },
    )
    if (selectedTools.length) clearRefTools()
    await loadConversations()
    if (currentConvId.value && !conversations.value.some((c) => c.id === currentConvId.value)) {
      conversations.value.unshift({ id: currentConvId.value, title: q.slice(0, 40), updatedAt: nowLocal() })
    }
    scrollToBottom()
  } catch (e) {
    // 失败时撤回本轮临时提问与流式占位并还原输入，错误提示在下方统一弹出
    messages.value = messages.value.filter((m) => m.id !== userKey && m.id !== assistantKey)
    chatInput.value = q
    manualRefToolIds.value = selectedTools
    ElMessage.error(e?.message || '发送失败，请稍后重试')
  } finally {
    liveMsg._streaming = false
    liveMsg.status = ''
    sending.value = false
    scrollToBottom()
  }
}

// ---------- 引用 / 本体依据展开 ----------
function refKey(m, i, kind) {
  return `${m.id || i}:${kind}`
}

function toggleRefs(m, i, kind) {
  const k = refKey(m, i, kind)
  openRefs[k] = !openRefs[k]
}

function clearOpenRefs() {
  Object.keys(openRefs).forEach((k) => delete openRefs[k])
}

// ---------- 智能体新建 / 编辑 / 删除 ----------
const router = useRouter()
const username = authState.user.username
const skillAgents = shallowRef([])
const skillSource = shallowRef(null)
const skillMode = ref(false)
const skillForm = ref(null)
const skillError = ref('')
const editingSkill = computed(() => !!skillSource.value?.agentId)
function readSkills(id = '') {
  if (authState.user?.username !== username) throw Error('账号已变更，请刷新页面。')
  return readProfile(localStorage, username, location.origin, id)
}
function refreshSkillAgents() {
  try {
    const { profiles, agents: bindings, rows } = readSkills()
    skillAgents.value = Object.entries(profiles).map(([id, profile]) => ({
      id, name: profile.name, skills: bindings[id].map(ref => bindingInfo(rows, ref)),
    }))
    skillError.value = ''
  } catch {
    skillAgents.value = []
    skillError.value = '无法读取技能配置，请检查技能库与绑定记录。'
  }
}
onActivated(refreshSkillAgents)
onMounted(() => {
  refreshSkillAgents()
  window.addEventListener('storage', refreshSkillAgents)
})
onBeforeUnmount(() => window.removeEventListener('storage', refreshSkillAgents))
function enterWorkbench(id) {
  router.push({ path: '/agent/workbench', query: { agent: id } })
}
function openCreate(id = '') {
  dialog.editingId = null
  dialog.form = emptyForm()
  skillSource.value = null
  try {
    skillSource.value = readSkills(id)
    skillForm.value = id ? structuredClone(skillSource.value.profile) : {
      name: '', role: '分析采购付款，核对单据并说明需要复核的事项。', domain: 'procurement', skills: [],
    }
  } catch (err) {
    ElMessage.error(err.message)
    if (id) return
  }
  skillMode.value = true
  dialog.visible = true
}
function submitSkills() {
  if (!canEdit.value || !skillSource.value || !skillMode.value) return
  try {
    const source = skillSource.value
    const { rows } = readSkills(source.agentId)
    if (!skillForm.value.domain) return ElMessage.warning('请选择本体域。')
    if (!skillForm.value.skills.length) return ElMessage.warning('请至少选择一项已发布技能。')
    const agentId = source.agentId || 'skill-' + crypto.randomUUID()
    saveProfile(localStorage, { ...source, rows, agentId }, skillForm.value)
    refreshSkillAgents()
    dialog.visible = false
    ElMessage.success(source.agentId ? '已保存智能体配置' : '已创建智能体')
    if (!source.agentId) enterWorkbench(agentId)
  } catch (err) { ElMessage.error(err.message) }
}
async function removeSkillAgent(agent) {
  if (!canEdit.value) return
  try {
    const source = readSkills(agent.id)
    const key = taskKey(username, location.origin, agent.id)
    const before = localStorage.getItem(key)
    await ElMessageBox.confirm('将删除「' + agent.name + '」及其任务、成果与技能绑定。', '删除智能体', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
    })
    if (!canEdit.value || authState.user?.username !== username) return
    if (localStorage.getItem(key) !== before) throw Error('其他窗口已更新任务，请刷新后再试。')
    removeProfile(localStorage, source)
    localStorage.removeItem(key)
    refreshSkillAgents()
    ElMessage.success('已删除')
  } catch (err) { if (err?.message) ElMessage.error(err.message) }
}

async function openEdit(a) {
  await ensureOptions()
  skillMode.value = false
  skillSource.value = null
  dialog.editingId = a.id
  dialog.form = {
    name: a.name || '',
    description: a.description || '',
    systemPrompt: a.systemPrompt || '',
    modelId: a.modelId ?? null,
    kbIds: [...(a.kbIds || [])],
    domainIds: a.domainIds?.length ? [...a.domainIds] : (a.domainId ? [a.domainId] : []),
    topK: a.topK ?? 4,
    ontTopK: a.ontTopK ?? 8,
    status: a.status ?? 1,
    orgId: a.orgId ?? null,
    toolIds: [...(a.toolIds || [])],
    toolMode: a.toolMode || 'AUTO',
    workflowId: a.workflowId ?? null,
  }
  dialog.visible = true
}

async function submitAgent() {
  if (!canEdit.value) return
  if (skillMode.value) return submitSkills()
  const f = dialog.form
  if (!f.name || !f.name.trim()) {
    ElMessage.warning('请填写智能体名称')
    return
  }
  if (!f.orgId) {
    ElMessage.warning('请选择所属组织')
    return
  }
  const payload = {
    name: f.name.trim(),
    description: f.description || '',
    systemPrompt: f.systemPrompt || '',
    modelId: f.modelId || null,
    kbIds: f.kbIds || [],
    domainIds: f.domainIds || [],
    topK: f.topK || 4,
    ontTopK: f.ontTopK || 8,
    status: f.status,
    orgId: f.orgId,
    toolIds: f.toolIds || [],
    toolMode: f.toolMode || 'AUTO',
    workflowId: f.workflowId || null,
  }
  dialog.saving = true
  try {
    const editing = dialog.editingId
    const saved = editing ? await updateAgent(editing, payload) : await createAgent(payload)
    ElMessage.success(editing ? '已保存' : '已创建')
    dialog.visible = false
    const wasCurrent = editing && editing === currentAgentId.value
    await loadAgents()
    if (saved?.id && !wasCurrent) {
      const target = agents.value.find((a) => a.id === saved.id)
      if (target) await selectAgent(target)
    }
  } finally {
    dialog.saving = false
  }
}

async function removeAgent(a) {
  try {
    await ElMessageBox.confirm(`确定删除智能体「${a.name}」？其历史会话与消息将一并删除。`, '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch (e) {
    return
  }
  await deleteAgent(a.id)
  ElMessage.success('已删除')
  if (currentAgentId.value === a.id) {
    currentAgentId.value = null
    resetChat()
  }
  await loadAgents()
}

onMounted(async () => {
  ensureOptions()
  await loadAgents()
})
</script>

<template>
  <div class="agent-page">
    <aside class="card agent-side">
      <div class="side-head">
        <span class="side-head-icon"><el-icon><ChatDotRound /></el-icon></span>
        <span class="side-title">智能体</span>
        <span class="side-count">{{ agents.length + skillAgents.length }}</span>
        <span class="spacer"></span>
        <el-button v-if="canEdit" type="primary" size="small" @click="openCreate()">
          <el-icon style="margin-right: 3px"><Plus /></el-icon>新建
        </el-button>
      </div>
      <button type="button" class="skills-entry-btn workbench-entry" @click="$router.push('/agent/workbench')">
        <el-icon><Monitor /></el-icon>
        <span>智能体工作台</span>
        <el-icon class="skills-entry-arrow"><ArrowRight /></el-icon>
      </button>
      <button type="button" class="skills-entry-btn" @click="$router.push('/agent/skills/poc')">
        <el-icon><Collection /></el-icon>
        <span>技能库</span>
        <el-icon class="skills-entry-arrow"><ArrowRight /></el-icon>
      </button>
      <div v-loading="loadingAgents" class="agent-list">
        <el-alert v-if="skillError" type="warning" :closable="false" :title="skillError" />
        <div v-for="a in skillAgents" :key="a.id" class="agent-item" tabindex="0" @keydown.enter.self="enterWorkbench(a.id)" @click="enterWorkbench(a.id)">
          <div class="agent-item-top">
            <span class="agent-item-name">{{ a.name }}</span>
            <span class="spacer"></span>
            <span v-if="canEdit" class="agent-item-actions">
              <el-icon title="编辑" @click.stop="openCreate(a.id)"><Edit /></el-icon>
              <el-icon title="删除" @click.stop="removeSkillAgent(a)"><Delete /></el-icon>
            </span>
          </div>
          <div class="agent-item-meta">智能体工作台 · {{ a.skills.length }} 项技能</div>
          <div class="agent-item-bind">
            <span v-for="item in a.skills" :key="item.code" class="bind-tag ont">
              {{ item.name }} {{ item.issue || 'v' + item.version }}
            </span>
          </div>
        </div>
        <div v-if="!agents.length && !skillAgents.length && !loadingAgents" class="side-empty">
          <div>还没有智能体</div>
          <div v-if="canEdit" class="side-empty-sub">点击右上角「新建」，选择技能或配置普通对话</div>
        </div>
        <div
          v-for="a in agents"
          :key="a.id"
          class="agent-item"
          :class="{ active: a.id === currentAgentId, off: a.status === 0 }"
          @click="selectAgent(a)"
        >
          <div class="agent-item-top">
            <span class="agent-item-name">{{ a.name }}</span>
            <span v-if="a.status === 0" class="off-tag">停用</span>
            <span class="spacer"></span>
            <span v-if="canEdit" class="agent-item-actions">
              <el-icon title="编辑" @click.stop="openEdit(a)"><Edit /></el-icon>
              <el-icon title="删除" @click.stop="removeAgent(a)"><Delete /></el-icon>
            </span>
          </div>
          <div class="agent-item-meta">
            <span>{{ a.orgName || '—' }}</span>
            <span>·</span>
            <span>{{ a.modelName || '默认模型' }}</span>
          </div>
          <div class="agent-item-bind">
            <span v-if="a.workflowId" class="bind-tag wf" :title="a.workflowName || ''">
              工作流 · {{ a.workflowName || `#${a.workflowId}` }}
            </span>
            <span v-if="!a.workflowId && a.kbNames && a.kbNames.length" class="bind-tag kb">知识库 {{ a.kbNames.length }}</span>
            <span v-if="!a.workflowId && a.domainName" class="bind-tag ont" :title="a.domainName">
              本体 · {{ a.domainNames && a.domainNames.length > 1 ? a.domainNames.length + ' 个域' : a.domainName }}
            </span>
            <span v-if="!a.workflowId && a.toolNames && a.toolNames.length" class="bind-tag tool">
              工具 {{ a.toolNames.length }}{{ a.toolMode === 'MANUAL' ? ' · 人工引用' : '' }}
            </span>
            <span
              v-if="
                !a.workflowId &&
                !(a.kbNames && a.kbNames.length) &&
                !a.domainName &&
                !(a.toolNames && a.toolNames.length)
              "
              class="bind-tag plain"
            >纯提示词</span>
          </div>
        </div>
      </div>
    </aside>

    <section class="card agent-chat">
      <template v-if="currentAgent">
        <div class="chat-head">
          <div class="chat-head-main">
            <div class="chat-name-row">
              <span class="chat-name">{{ currentAgent.name }}</span>
              <span v-if="currentAgent.status === 0" class="off-tag">已停用</span>
              <span class="chat-org">{{ currentAgent.orgName }}</span>
            </div>
            <div class="chat-desc">{{ currentAgent.description || '暂无描述' }}</div>
            <div class="chat-bindings">
              <span v-for="b in currentBindings" :key="b.label" class="chat-binding">
                <b>{{ b.label }}</b>{{ b.value }}
              </span>
            </div>
          </div>
          <div class="chat-head-actions">
            <el-select
              v-model="currentConvId"
              class="conv-select"
              placeholder="历史会话"
              clearable
              size="small"
              @change="onConvChange"
            >
              <el-option
                v-for="c in conversations"
                :key="c.id"
                :label="`${c.title || '未命名会话'}（${formatTime(c.updatedAt || c.createdAt)}）`"
                :value="c.id"
              >
                <div class="conv-opt">
                  <span>{{ c.title || '未命名会话' }}</span>
                  <span class="conv-opt-time">{{ formatTime(c.updatedAt || c.createdAt) }}</span>
                </div>
                <div v-if="c.summary" class="conv-opt-summary" :title="c.summary">摘要：{{ c.summary }}</div>
              </el-option>
            </el-select>
            <el-button size="small" @click="newConversation">新会话</el-button>
            <el-button size="small" :disabled="!currentConvId" @click="deleteCurrentConversation">删除会话</el-button>
          </div>
        </div>

        <div ref="chatBody" class="chat-body">
          <div v-if="loadingMessages" class="chat-loading">加载中…</div>
          <div v-else-if="!messages.length" class="chat-welcome">
            <div class="welcome-title">{{ currentAgent.name }}</div>
            <div class="welcome-sub">{{ currentAgent.description || '基于绑定的知识库与本体数据作答' }}</div>
            <div v-if="currentAgent.status === 0" class="welcome-warn">该智能体已停用，暂不可对话</div>
            <div v-else class="welcome-examples">
              <div class="welcome-label">试试这样问：</div>
              <button v-for="q in examples" :key="q" type="button" class="example-btn" @click="sendMessage(q)">
                {{ q }}
              </button>
            </div>
          </div>
          <template v-else>
            <div v-for="(m, i) in messages" :key="m.id || i" class="msg-row" :class="m.role">
              <div class="msg-avatar">{{ m.role === 'user' ? '我' : 'AI' }}</div>
              <div class="msg-main">
                <div v-if="m.role === 'user'" class="msg-bubble">
                  <div class="msg-content">{{ m.content }}</div>
                </div>
                <div v-else class="msg-bubble" :class="{ none: m.model === 'none', streaming: m._streaming }">
                  <div v-if="m._streaming" class="msg-status">
                    <span class="msg-status-dot"></span>{{ m.status || (m.content ? '正在输出…' : '正在生成回答…') }}
                  </div>
                  <div v-if="m.content || !m._streaming" class="msg-content">{{ m.content }}<span v-if="m._streaming" class="stream-cursor"></span></div>
                </div>
                <div v-if="m.role === 'user' && m.toolRefNames && m.toolRefNames.length" class="msg-user-refs">
                  <span v-for="(n, ni) in m.toolRefNames" :key="'ur' + ni" class="user-ref-tag">
                    引用工具 · {{ n }}
                  </span>
                </div>
                <div v-if="m.role === 'assistant'" class="msg-meta">
                  <span v-if="m.modelName || m.model">{{ m.modelName || m.model }}</span>
                  <span v-if="m.promptTokens || m.completionTokens">
                    {{ m.promptTokens || 0 }} + {{ m.completionTokens || 0 }} tokens
                  </span>
                  <span>{{ formatTime(m.createdAt) }}</span>
                </div>
                <FeedbackBar v-if="m.role === 'assistant' && !m._streaming && m.traceId"
                  biz-type="AGENT" :ref-id="m.traceId" :question="getQuestionFor(m, i)" compact />
                <template
                  v-if="
                    m.role === 'assistant' &&
                    ((m.kbHits && m.kbHits.length) ||
                      (m.ontInstances && m.ontInstances.length) ||
                      (m.ontEdges && m.ontEdges.length) ||
                      (m.toolCalls && m.toolCalls.length))
                  "
                >
                  <div class="msg-ref-actions">
                    <el-button
                      v-if="m.kbHits && m.kbHits.length"
                      link
                      type="primary"
                      size="small"
                      @click="toggleRefs(m, i, 'kb')"
                    >
                      {{ openRefs[refKey(m, i, 'kb')] ? '收起' : '查看' }}引用片段（{{ m.kbHits.length }}）
                    </el-button>
                    <el-button
                      v-if="(m.ontInstances && m.ontInstances.length) || (m.ontEdges && m.ontEdges.length)"
                      link
                      type="primary"
                      size="small"
                      @click="toggleRefs(m, i, 'ont')"
                    >
                      {{ openRefs[refKey(m, i, 'ont')] ? '收起' : '查看' }}本体依据（实体
                      {{ (m.ontInstances || []).length }} · 关系 {{ (m.ontEdges || []).length }}）
                    </el-button>
                    <el-button
                      v-if="m.toolCalls && m.toolCalls.length"
                      link
                      type="primary"
                      size="small"
                      @click="toggleRefs(m, i, 'tool')"
                    >
                      {{ openRefs[refKey(m, i, 'tool')] ? '收起' : '查看' }}工具调用（{{ m.toolCalls.length }}）
                    </el-button>
                  </div>
                  <div v-if="openRefs[refKey(m, i, 'kb')]" class="msg-refs">
                    <div v-for="(h, hi) in m.kbHits" :key="hi" class="ref-item">
                      <div class="ref-head">
                        <span class="ref-rank">[{{ hi + 1 }}]</span>
                        <span class="ref-doc">{{ h.docName || '知识库片段' }}</span>
                        <span v-if="h.section" class="ref-section">{{ h.section }}</span>
                        <span v-if="h.score != null" class="ref-score">{{ h.score }}</span>
                      </div>
                      <pre class="ref-content">{{ h.content }}</pre>
                    </div>
                  </div>
                  <div v-if="openRefs[refKey(m, i, 'ont')]" class="msg-refs">
                    <div v-if="m.ontInstances && m.ontInstances.length" class="ont-block">
                      <div class="ont-block-title">实体</div>
                      <div v-for="(f, fi) in m.ontInstances" :key="'i' + fi" class="ont-line">
                        <span class="ont-type">{{ f.typeName }}</span>
                        <span v-if="f.domainName && m.domainName && m.domainName.includes('、')" class="ont-domain">
                          {{ f.domainName }}
                        </span>
                        <span class="ont-name">{{ f.name }}</span>
                        <span v-if="f.props && Object.keys(f.props).length" class="ont-props">
                          {{ propsText(f.props) }}
                        </span>
                      </div>
                    </div>
                    <div v-if="m.ontEdges && m.ontEdges.length" class="ont-block">
                      <div class="ont-block-title">关系</div>
                      <div v-for="(e, ei) in m.ontEdges" :key="'e' + ei" class="ont-line">
                        <span class="ont-name">{{ e.srcName }}</span>
                        <span class="ont-rel">—[{{ e.relationName }}]→</span>
                        <span class="ont-name">{{ e.dstName }}</span>
                      </div>
                    </div>
                  </div>
                  <div v-if="openRefs[refKey(m, i, 'tool')]" class="msg-refs">
                    <div v-for="(tc, ti) in m.toolCalls" :key="'tc' + ti" class="tool-call-item">
                      <div class="tool-call-head">
                        <span class="tool-call-name">{{ tc.toolName }}</span>
                        <span class="tool-call-code">{{ tc.toolCode }}</span>
                        <span class="tool-call-trigger" :class="tc.triggerSource === 'MANUAL' ? 'manual' : 'auto'">
                          {{ triggerLabel(tc) }}
                        </span>
                        <span class="tool-call-status" :class="tc.status === 'SUCCESS' ? 'ok' : 'fail'">
                          {{ tc.status === 'SUCCESS' ? '成功' : '失败' }}
                        </span>
                        <span v-if="tc.durationMs != null" class="tool-call-ms">{{ tc.durationMs }} ms</span>
                      </div>
                      <div class="tool-call-args">入参：{{ toolsArgsText(tc) }}</div>
                      <pre class="tool-call-result">{{ tc.status === 'SUCCESS' ? tc.result : tc.errorMsg }}</pre>
                    </div>
                  </div>
                </template>
              </div>
            </div>
            <div v-if="sending && !streamingMessage" class="msg-row assistant">
              <div class="msg-avatar">AI</div>
              <div class="msg-main">
                <div class="msg-bubble typing">正在思考并生成回答（可能需要调用工具）…</div>
              </div>
            </div>
          </template>
        </div>

        <div class="chat-input-area">
          <div v-if="manualMode" class="ref-tool-bar">
            <span class="ref-tool-label">引用工具</span>
            <template v-if="manualToolOptions.length">
              <button
                v-for="t in manualToolOptions"
                :key="t.id"
                type="button"
                class="ref-tool-chip"
                :class="{ active: manualRefToolIds.includes(t.id) }"
                :disabled="sending || currentAgent.status === 0"
                :title="t.description || t.name"
                @click="toggleRefTool(t.id)"
              >
                {{ t.name }} <code>{{ t.code }}</code>
              </button>
            </template>
            <span v-else class="ref-tool-empty">绑定的工具均已停用或不可用，请到智能体配置中调整</span>
          </div>
          <el-input
            v-model="chatInput"
            type="textarea"
            :rows="3"
            resize="none"
            maxlength="2000"
            show-word-limit
            :disabled="sending || currentAgent.status === 0"
            :placeholder="
              workflowMode
                ? '输入问题，Enter 发送，Shift + Enter 换行；问题会写入工作流开始节点（{{start.question}}）'
                : manualMode
                  ? '输入问题，Enter 发送，Shift + Enter 换行；需要查询工具数据时先点选上方工具（不选则仅检索知识库与本体）'
                  : '输入问题，Enter 发送，Shift + Enter 换行'
            "
            @keydown.enter.exact.prevent="sendMessage()"
          />
          <div class="chat-input-actions">
            <span class="chat-tip">
              {{
                workflowMode
                  ? '工作流型智能体：每次提问按绑定的工作流 DAG 执行（问题作为开始节点输入），工作流输出即回答'
                  : manualMode
                    ? '人工引用模式：点选工具后本轮强制调用所选工具，未点选时仅依据知识库与本体作答'
                    : currentAgent.toolNames && currentAgent.toolNames.length
                      ? '回答依据绑定的知识库资料、本体数据与工具返回结果，引用会标注出处'
                      : '回答仅依据绑定的知识库资料与本体数据，引用会标注出处'
              }}
            </span>
            <span class="spacer"></span>
            <el-button type="primary" :loading="sending" :disabled="currentAgent.status === 0" @click="sendMessage()">
              发送
            </el-button>
          </div>
        </div>
      </template>

      <div v-else class="chat-empty">
        <div class="chat-empty-title">选择左侧的智能体开始对话</div>
        <div class="chat-empty-sub">点击「新建」绑定技能，或配置普通对话和工作流。</div>
        <el-button v-if="canEdit && !agents.length" type="primary" @click="openCreate()">新建智能体</el-button>
      </div>
    </section>

    <el-dialog
      v-model="dialog.visible"
      :title="dialog.editingId || editingSkill ? '编辑智能体' : '新建智能体'"
      :width="skillMode ? 'min(560px, 94vw)' : 'min(680px, 94vw)'"
      top="7vh"
      destroy-on-close
    >
      <el-radio-group v-if="!dialog.editingId && !editingSkill" v-model="skillMode" aria-label="智能体类型" class="agent-kind">
        <el-radio-button :value="true" :disabled="!skillSource">技能工作台</el-radio-button>
        <el-radio-button :value="false">普通对话 / 工作流</el-radio-button>
      </el-radio-group>
      <el-alert v-if="skillMode && !skillSource" type="warning" :closable="false" title="暂时无法读取技能配置，请检查技能库与绑定记录。" />
      <el-form v-else-if="skillMode" label-position="top" @submit.prevent="submitSkills">
        <ProfileFields v-model="skillForm" :rows="skillSource.rows" />
      </el-form>
      <el-form v-else v-loading="optionsLoading" label-width="108px">
        <el-form-item label="名称" required>
          <el-input v-model="dialog.form.name" maxlength="64" placeholder="如：合同审查助手" />
        </el-form-item>
        <el-form-item label="所属组织" required>
          <el-tree-select
            v-model="dialog.form.orgId"
            :data="orgTree"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            placeholder="选择所属组织"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="dialog.form.description" maxlength="255" placeholder="一句话说明这个智能体的用途" />
        </el-form-item>
        <el-form-item label="绑定工作流">
          <el-select
            v-model="dialog.form.workflowId"
            clearable
            filterable
            placeholder="留空为常规智能体；选择后为工作流型智能体"
            style="width: 100%"
          >
            <el-option
              v-for="w in options.workflows"
              :key="w.id"
              :label="`${w.name}（${w.code}）${w.status === 1 ? ' · 已发布' : w.status === 2 ? ' · 已停用' : ' · 草稿'}`"
              :value="w.id"
            />
          </el-select>
          <div class="bind-hint">
            绑定后为「工作流型智能体」：对话按该工作流 DAG 执行，输出文本作为回答（问题作为开始节点输入）；下方系统提示词、模型、知识库、本体域、工具与召回数量不再参与。工作流需已搭建完成且未停用。
          </div>
        </el-form-item>
        <template v-if="!dialog.form.workflowId">
        <el-form-item label="系统提示词">
          <div class="prompt-pick-bar">
            <span class="prompt-pick-hint">可复用提示词库模板，变量 {{ agentVarHint }} 自动替换为当前名称 / 已选知识库</span>
            <el-button v-if="canPickPrompt" size="small" text type="primary" @click="openPromptPicker">
              <el-icon><Collection /></el-icon>从提示词库选择
            </el-button>
          </div>
          <el-input
            v-model="dialog.form.systemPrompt"
            type="textarea"
            :rows="6"
            maxlength="8000"
            show-word-limit
            placeholder="留空使用默认智能助手提示词；可描述角色、语气与回答要求"
          />
        </el-form-item>
        <el-form-item label="对话模型">
          <el-select v-model="dialog.form.modelId" clearable placeholder="留空使用默认模型" style="width: 100%">
            <el-option
              v-for="m in options.models"
              :key="m.id"
              :label="`${m.name}（${m.provider} · ${m.model}）${m.isDefault === 1 ? ' · 默认' : ''}`"
              :value="m.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="绑定知识库">
          <el-select
            v-model="dialog.form.kbIds"
            multiple
            clearable
            placeholder="可多选；不绑定则不检索知识库"
            style="width: 100%"
          >
            <el-option v-for="b in options.kbs" :key="b.id" :label="b.name" :value="b.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="绑定本体域">
          <el-select
            v-model="dialog.form.domainIds"
            multiple
            clearable
            placeholder="可多选；不绑定则不检索本体数据"
            style="width: 100%"
          >
            <el-option v-for="d in options.domains" :key="d.id" :label="d.name" :value="d.id" />
          </el-select>
          <div class="bind-hint">
            可绑定多个本体域，对话时合并检索并按域分配本体召回数（受「本体召回数」总数限制）
          </div>
        </el-form-item>
        <el-form-item label="可用工具">
          <el-select
            v-model="dialog.form.toolIds"
            multiple
            clearable
            placeholder="可多选；绑定后模型按需调用工具（可在「工具」页配置与启用）"
            style="width: 100%"
          >
            <el-option
              v-for="t in options.tools"
              :key="t.id"
              :label="`${t.name}（${t.code}）`"
              :value="t.id"
            />
          </el-select>
          <div class="bind-hint">
            {{
              dialog.form.toolMode === 'MANUAL'
                ? '人工引用：对话时不自动调用工具；用户在输入区点选工具后，本轮强制调用所选工具并据此作答'
                : '模型自动：模型根据问题自行决定是否调用绑定的工具；未绑定则保持仅检索知识库与本体'
            }}
          </div>
        </el-form-item>
        <el-form-item label="工具调用方式">
          <el-radio-group v-model="dialog.form.toolMode">
            <el-radio value="AUTO">模型自动</el-radio>
            <el-radio value="MANUAL">人工引用</el-radio>
          </el-radio-group>
          <div class="bind-hint">
            模型自动：模型按需调用绑定的工具；人工引用：对话时由用户在输入区点选工具，未点选则不调用任何工具
          </div>
        </el-form-item>
        <el-form-item label="召回数量">
          <div class="recall-row">
            <span class="recall-label">知识库 TopK</span>
            <el-input-number v-model="dialog.form.topK" :min="1" :max="8" controls-position="right" style="width: 110px" />
            <span class="recall-label" style="margin-left: 14px">本体 TopK</span>
            <el-input-number
              v-model="dialog.form.ontTopK"
              :min="1"
              :max="20"
              controls-position="right"
              style="width: 110px"
            />
          </div>
        </el-form-item>
        </template>
        <el-form-item label="状态">
          <el-switch
            v-model="dialog.form.status"
            :active-value="1"
            :inactive-value="0"
            active-text="启用"
            inactive-text="停用"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :disabled="skillMode && !skillSource" :loading="dialog.saving" @click="submitAgent">保存</el-button>
      </template>
    </el-dialog>

    <!-- 从提示词库选择模板 -->
    <el-dialog v-model="promptPicker.visible" title="从提示词库选择模板" width="760px" append-to-body destroy-on-close>
      <div class="pp-toolbar">
        <el-input
          v-model="promptPicker.keyword"
          placeholder="搜索名称 / 编码 / 说明 / 内容"
          clearable
          :prefix-icon="Search"
          style="width: 280px"
        />
        <span class="pp-count">共 {{ promptPickerRows.length }} 个启用模板</span>
      </div>
      <div v-loading="promptPicker.loading" class="pp-list">
        <div v-if="!promptPicker.loading && !promptPickerRows.length" class="pp-empty">没有匹配的提示词模板</div>
        <div v-for="p in promptPickerRows" :key="p.id" class="pp-item" @click="choosePromptTemplate(p)">
          <div class="pp-item-head">
            <div class="pp-item-title">
              <span class="pp-name">{{ p.name }}</span>
              <span class="pp-code">{{ p.code }}</span>
              <span class="pp-ver">v{{ p.version }}</span>
            </div>
            <el-button size="small" type="primary" plain @click.stop="choosePromptTemplate(p)">使用</el-button>
          </div>
          <div v-if="p.description" class="pp-desc">{{ p.description }}</div>
          <div class="pp-preview">{{ p.preview || '（空内容）' }}</div>
          <div v-if="(p.variables || []).length" class="pp-vars">
            <span class="pp-vars-label">变量</span>
            <span v-for="v in p.variables" :key="v" class="pp-var">{{ varText(v) }}</span>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="promptPicker.visible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.agent-kind { margin: 0 0 18px; }
.agent-page {
  display: flex;
  gap: 16px;
  height: calc(100vh - 56px - 40px);
  min-height: 520px;
}

.spacer {
  flex: 1;
}

/* ---- 左侧智能体列表 ---- */
.agent-side {
  width: 286px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  padding: 16px 14px 12px;
  min-height: 0;
}

.side-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px 2px 12px;
  margin-bottom: 4px;
  border-bottom: 1px dashed #e9eef7;
}

.side-head-icon {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 15px;
  background: linear-gradient(135deg, #3b82f6, #8b5cf6);
  box-shadow: 0 6px 12px -6px rgba(99, 102, 241, 0.7);
}

.side-title {
  font-size: 14px;
  font-weight: 700;
  color: #0f172a;
}

.side-count {
  font-size: 11px;
  color: #64748b;
  background: #f1f5f9;
  border-radius: 999px;
  padding: 1px 7px;
}

.skills-entry-btn {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  margin: 6px 0 10px;
  padding: 8px 11px;
  border-radius: 9px;
  border: 1px solid #e6ecf5;
  background: #f8fafc;
  color: #1e293b;
  font-size: 13px;
  font-weight: 500;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease, color 0.15s ease;
}

.workbench-entry {
  margin-bottom: 0;
  background: #f1f5ff;
  border-color: #dbe6ff;
  color: var(--brand-deep);
}

.skills-entry-btn:hover {
  border-color: #bfdbfe;
  background: #eff6ff;
  color: #1d4ed8;
}

.skills-entry-arrow {
  margin-left: auto;
  color: #94a3b8;
  font-size: 13px;
}

.agent-list {
  flex: 1;
  min-height: 0;
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.side-empty {
  padding: 36px 10px;
  text-align: center;
  color: #94a3b8;
  font-size: 13px;
}

.side-empty-sub {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.6;
}

.agent-item {
  border: 1px solid #e8ecf3;
  border-radius: 12px;
  padding: 10px 12px;
  cursor: pointer;
  transition: all 0.15s ease;
  background: #fff;
}

.agent-item:hover {
  border-color: #bfdbfe;
  background: #f8fbff;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.06);
}

.agent-item.active {
  border-color: #93c5fd;
  background: linear-gradient(135deg, #eff6ff, #f5f3ff);
  box-shadow: 0 0 0 2px rgba(59, 130, 246, 0.12);
}

.agent-item.off {
  opacity: 0.72;
}

.agent-item-top {
  display: flex;
  align-items: center;
  gap: 6px;
}

.agent-item-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.off-tag {
  font-size: 10px;
  color: #b45309;
  background: #fef3c7;
  border-radius: 999px;
  padding: 1px 6px;
  white-space: nowrap;
}

.agent-item-actions {
  display: inline-flex;
  gap: 8px;
  color: #94a3b8;
  font-size: 14px;
}

.agent-item-actions .el-icon:hover {
  color: #3b82f6;
}

.agent-item-meta {
  margin-top: 5px;
  font-size: 11px;
  color: #64748b;
  display: flex;
  gap: 5px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.agent-item-bind {
  margin-top: 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
}

.bind-tag {
  font-size: 11px;
  color: #64748b;
  background: transparent;
  padding: 0;
}

/* ---- 右侧对话区 ---- */
.agent-chat {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
}

.conv-opt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.conv-opt-time {
  color: var(--ink-400);
  font-size: 11px;
}
.conv-opt-summary {
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink-400);
  font-size: 11px;
}

.chat-head {
  padding: 14px 18px 12px;
  border-bottom: 1px solid #eef2f7;
  display: flex;
  gap: 14px;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  background: linear-gradient(120deg, #ffffff 0%, #f8faff 72%, #eef4ff 100%);
}

.chat-head-main {
  min-width: 0;
  flex: 1;
}

.chat-name-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.chat-name {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  letter-spacing: 0.2px;
}

.chat-org {
  font-size: 11px;
  color: #64748b;
  background: #f1f5f9;
  border-radius: 999px;
  padding: 1px 8px;
}

.chat-desc {
  margin-top: 4px;
  font-size: 12px;
  color: #64748b;
}

.chat-bindings {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 8px;
}

.chat-binding {
  font-size: 11px;
  color: #475569;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 2px 8px;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-binding b {
  font-weight: 500;
  color: #94a3b8;
  margin-right: 5px;
}

.chat-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.conv-select {
  width: 220px;
}

.chat-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 18px 20px;
  background: #fbfcfe;
}

.chat-loading {
  text-align: center;
  color: #94a3b8;
  font-size: 13px;
  padding: 40px 0;
}

.chat-welcome {
  max-width: 640px;
  margin: 40px auto 0;
  text-align: center;
}

.welcome-title {
  font-size: 20px;
  font-weight: 600;
  color: #0f172a;
}

.welcome-sub {
  margin-top: 8px;
  font-size: 13px;
  color: #64748b;
  line-height: 1.6;
}

.welcome-warn {
  margin-top: 14px;
  font-size: 12px;
  color: #b45309;
  background: #fef3c7;
  border-radius: 8px;
  padding: 8px 12px;
  display: inline-block;
}

.welcome-examples {
  margin-top: 22px;
  text-align: left;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 12px;
  padding: 16px 18px;
}

.welcome-label {
  font-size: 12px;
  color: #94a3b8;
  margin-bottom: 10px;
}

.example-btn {
  display: block;
  width: 100%;
  text-align: left;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  color: #334155;
  border-radius: 8px;
  padding: 9px 12px;
  font-size: 13px;
  cursor: pointer;
  margin-bottom: 8px;
  transition: all 0.15s ease;
  font-family: inherit;
}

.example-btn:last-child {
  margin-bottom: 0;
}

.example-btn:hover {
  border-color: #93c5fd;
  background: #eff6ff;
  color: #1d4ed8;
}

.msg-row {
  display: flex;
  gap: 10px;
  margin-bottom: 18px;
}

.msg-row.user {
  flex-direction: row-reverse;
}

.msg-avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #3b82f6, #8b5cf6);
}

.msg-row.user .msg-avatar {
  background: #94a3b8;
}

.msg-main {
  max-width: 82%;
  min-width: 0;
}

.msg-row.user .msg-main {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
}

.msg-bubble {
  border-radius: 12px;
  padding: 10px 14px;
  font-size: 13px;
  line-height: 1.75;
  color: #1f2937;
  background: #fff;
  border: 1px solid #e8ecf3;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
  word-break: break-word;
}

.msg-row.user .msg-bubble {
  background: #3b82f6;
  border-color: #3b82f6;
  color: #fff;
}

.msg-bubble.none {
  background: #fff7ed;
  border-color: #fed7aa;
  color: #9a3412;
}

.msg-bubble.typing {
  color: #64748b;
  font-size: 12px;
}

.msg-bubble.streaming {
  min-width: 120px;
}

.msg-status {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #64748b;
  line-height: 1.6;
}

.msg-status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #3b82f6;
  animation: msg-pulse 1.1s ease-in-out infinite;
}

.stream-cursor {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  vertical-align: -0.15em;
  background: #3b82f6;
  animation: msg-blink 0.9s steps(2, start) infinite;
}

@keyframes msg-blink {
  to {
    visibility: hidden;
  }
}

@keyframes msg-pulse {
  0%,
  100% {
    opacity: 0.35;
    transform: scale(0.85);
  }
  50% {
    opacity: 1;
    transform: scale(1);
  }
}

.msg-content {
  white-space: pre-wrap;
}

.msg-meta {
  margin-top: 5px;
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  font-size: 11px;
  color: #94a3b8;
}

.msg-ref-actions {
  margin-top: 2px;
  display: flex;
  flex-wrap: wrap;
  gap: 2px 10px;
}

.msg-refs {
  margin-top: 4px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ref-item {
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 8px;
  padding: 8px 10px;
}

.ref-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 11px;
  color: #64748b;
}

.ref-rank {
  color: #1d4ed8;
  font-weight: 600;
}

.ref-doc {
  color: #334155;
  font-weight: 500;
}

.ref-section {
  color: #64748b;
}

.ref-score {
  margin-left: auto;
  color: #94a3b8;
}

.ref-content {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: #475569;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 180px;
  overflow: auto;
  font-family: inherit;
}

.ont-block {
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 8px;
  padding: 8px 10px;
}

.ont-block-title {
  font-size: 11px;
  font-weight: 600;
  color: #64748b;
  margin-bottom: 6px;
}

.ont-line {
  font-size: 12px;
  color: #334155;
  line-height: 1.9;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 4px 6px;
}

.ont-type {
  font-size: 10px;
  color: #6d28d9;
  background: #ede9fe;
  border-radius: 4px;
  padding: 0 5px;
  flex-shrink: 0;
}

.ont-domain {
  font-size: 10px;
  color: #0369a1;
  background: #e0f2fe;
  border-radius: 4px;
  padding: 0 5px;
  flex-shrink: 0;
}

.ont-name {
  font-weight: 500;
  color: #0f172a;
}

.ont-rel {
  color: #94a3b8;
  font-size: 11px;
}

.ont-props {
  color: #64748b;
  font-size: 11px;
}

.chat-input-area {
  border-top: 1px solid #eef2f7;
  padding: 12px 18px 14px;
  background: #fff;
}

.ref-tool-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}

.ref-tool-label {
  font-size: 11px;
  color: #64748b;
  margin-right: 2px;
}

.ref-tool-chip {
  border: 1px solid #cbd5e1;
  background: #f8fafc;
  color: #334155;
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
  font-family: inherit;
  transition: all 0.15s ease;
}

.ref-tool-chip code {
  font-family: Consolas, Menlo, monospace;
  font-size: 10px;
  color: #64748b;
  margin-left: 3px;
}

.ref-tool-chip:hover:not(:disabled) {
  border-color: #93c5fd;
  background: #eff6ff;
  color: #1d4ed8;
}

.ref-tool-chip.active {
  border-color: #0d9488;
  background: #ccfbf1;
  color: #0f766e;
  font-weight: 500;
}

.ref-tool-chip.active code {
  color: #0f766e;
}

.ref-tool-chip:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.ref-tool-empty {
  font-size: 11px;
  color: #b45309;
}

.msg-user-refs {
  margin-top: 4px;
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 4px;
}

.user-ref-tag {
  font-size: 10px;
  color: #0f766e;
  background: #ccfbf1;
  border-radius: 4px;
  padding: 1px 6px;
}

.tool-call-trigger {
  font-size: 10px;
  line-height: 16px;
  padding: 0 6px;
  border-radius: 4px;
}

.tool-call-trigger.manual {
  background: #ccfbf1;
  color: #0f766e;
}

.tool-call-trigger.auto {
  background: #f1f5f9;
  color: #64748b;
}

.chat-input-actions {
  display: flex;
  align-items: center;
  margin-top: 8px;
  gap: 10px;
}

.chat-tip {
  font-size: 11px;
  color: #94a3b8;
}

.chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #64748b;
}

.chat-empty-title {
  font-size: 15px;
  font-weight: 600;
  color: #334155;
}

.chat-empty-sub {
  font-size: 12px;
  color: #94a3b8;
  margin-bottom: 6px;
}

.recall-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.recall-label {
  font-size: 12px;
  color: #64748b;
}

.bind-hint {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.6;
  margin-top: 4px;
  width: 100%;
}

.tool-call-item {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 8px 10px;
}

.tool-call-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.tool-call-name {
  font-size: 12px;
  font-weight: 600;
  color: #0f172a;
}

.tool-call-code {
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  color: #64748b;
}

.tool-call-status {
  font-size: 10px;
  line-height: 16px;
  padding: 0 6px;
  border-radius: 4px;
}

.tool-call-status.ok {
  background: #dcfce7;
  color: #15803d;
}

.tool-call-status.fail {
  background: #fee2e2;
  color: #b91c1c;
}

.tool-call-ms {
  font-size: 11px;
  color: #94a3b8;
}

.tool-call-args {
  margin-top: 4px;
  font-size: 11px;
  color: #475569;
  word-break: break-all;
}

.tool-call-result {
  margin: 6px 0 0;
  padding: 6px 8px;
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 200px;
  overflow: auto;
  color: #1e293b;
}

/* ---- 提示词模板选择 ---- */
.prompt-pick-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  margin-bottom: 4px;
}

.prompt-pick-hint {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.5;
}

.pp-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}

.pp-count {
  font-size: 12px;
  color: #64748b;
}

.pp-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 430px;
  overflow: auto;
  min-height: 120px;
}

.pp-empty {
  padding: 40px 0;
  text-align: center;
  color: #94a3b8;
  font-size: 12px;
}

.pp-item {
  border: 1px solid #e9eef7;
  border-radius: 12px;
  padding: 10px 12px;
  background: #fbfcfe;
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s, background 0.15s;
}

.pp-item:hover {
  border-color: #c9b8ff;
  background: #faf8ff;
  box-shadow: 0 6px 16px -12px rgba(109, 40, 217, 0.45);
}

.pp-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.pp-item-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  min-width: 0;
}

.pp-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
}

.pp-code {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #94a3b8;
}

.pp-ver {
  font-family: var(--font-mono);
  font-size: 10px;
  line-height: 18px;
  padding: 0 7px;
  border-radius: 999px;
  background: #eef4ff;
  color: #2f56c5;
  border: 1px solid #dbe7ff;
}

.pp-desc {
  margin-top: 4px;
  font-size: 12px;
  color: #475569;
}

.pp-preview {
  margin-top: 6px;
  padding: 6px 8px;
  border-radius: 8px;
  background: #fff;
  border: 1px solid #eef2f8;
  font-size: 11px;
  line-height: 1.55;
  color: #64748b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pp-vars {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 6px;
}

.pp-vars-label {
  font-size: 11px;
  color: #94a3b8;
}

.pp-var {
  font-family: var(--font-mono);
  font-size: 10px;
  line-height: 17px;
  padding: 0 6px;
  border-radius: 999px;
  background: #f3edff;
  color: #6d28d9;
  border: 1px solid #e9ddff;
}
</style>
