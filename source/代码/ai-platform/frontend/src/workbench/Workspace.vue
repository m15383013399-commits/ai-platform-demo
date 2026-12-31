<script setup>
import { computed, nextTick, onActivated, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import { authState, hasPerm } from '../store/auth'
import { createPoc } from '../ontologyPoc/service.js'
import { bindingInfo, persist, readProfile, readTasks, reviewSkill, saveProfile, taskKey } from './storage.js'
import { example, inspectPayments, interpret, plansFor, selectPlan, summarize } from './review.js'
import Conclusion from './Conclusion.vue'
import Results from './Results.vue'
import { collect, analyze, describeOrder, inquiry, redirect, orderReply } from './explore.js'
import { direction, startJob, adjust, transition, lastNo, stepName } from './plan.js'
import { useJobs } from './useJobs.js'
import { shortKey } from './review.js'
import Library from './Library.vue'
import ReviewForm from './ReviewForm.vue'
import { reviewIntent, requestFor } from './governance.js'
import Findings from './Findings.vue'
import Study from './Study.vue'
import ProfileDialog from './ProfileDialog.vue'

const props = defineProps({ username: String, agentId: String })
const key = taskKey(props.username, location.origin, props.agentId)
const source = shallowRef(null)
const config = shallowRef(null)
const profile = computed(() => source.value?.profile)
const bindingIssue = computed(() => {
  if (!source.value) return '无法读取技能或绑定记录，请检查技能库。'
  try {
    const code = profile.value.skills.some(item => item.code === 'regulatory-review') ? 'regulatory-review' :
      profile.value.skills.some(item => item.code === 'exploratory-analysis') ? 'exploratory-analysis' : ''
    if (!code) return '采购核查需要绑定「穿透式监管检查」或「自主探索分析」。'
    reviewSkill(source.value, code)
    const inactive = profile.value.skills.map(r => bindingInfo(source.value.rows, r)).find(r => r.issue)
    return inactive ? inactive.name + inactive.issue : ''
  } catch (err) { return err.message }
})
const choices = shallowRef([])
const selection = ref('')
const include = ref(false)
const settings = ref(false)
const drafts = ref({})
const tasks = shallowRef({ tasks: [], active: '' })
const active = computed(() => tasks.value.tasks.find(t => t.id === tasks.value.active))
const draft = computed({
  get: () => drafts.value[tasks.value.active] || '',
  set: value => { drafts.value[tasks.value.active] = value },
})
const latestBatch = computed(() => active.value?.turns.findLast(turn => turn.batch)?.batch)
const readonly = ref(false)
const problem = ref('')
const input = ref(null)
const thread = ref(null)
const navigation = ref(false)
const steps = ref(false)
const panel = shallowRef(null)
let viewId = 0
const library = shallowRef(null)
const quote = ref(null)
const study = computed(() => active.value?.turns.findLast(t => t.doc))
const panelTurn = computed(() => panel.value?.frozen || (panel.value?.turnId && active.value?.turns.find(t => t.id === panel.value.turnId)))
const ownsAccount = () => props.username === authState.user?.username
let raw
let alive = true

function refreshProfile() {
  if (!ownsAccount()) return
  try { source.value = readProfile(localStorage, props.username, location.origin, props.agentId) }
  catch { source.value = null }
}
function refreshPlans() {
  if (!ownsAccount()) return
  try { choices.value = plansFor(createPoc().model.value) }
  catch { choices.value = [] }
}
function load() {
  if (!ownsAccount()) return
  refreshProfile()
  refreshPlans()
  try {
    const saved = readTasks(localStorage, key)
    raw = saved.raw
    tasks.value = saved.data
    readonly.value = false
    problem.value = ''
  } catch {
    readonly.value = true
    problem.value = '任务记录无法读取，已停止保存以保护原数据。'
  }
  scrollEnd()
}
function commit(data) {
  if (!ownsAccount() || !alive || readonly.value || (props.agentId && !source.value)) return false
  try {
    raw = persist(localStorage, key, raw, data)
    tasks.value = data
    problem.value = ''
    return true
  } catch (err) {
    problem.value = err.message
    return false
  }
}
function scrollEnd() {
  nextTick(() => {
    if (thread.value) thread.value.scrollTop = thread.value.scrollHeight
  })
}
function configure() {
  refreshProfile()
  config.value = source.value
}
function switchTask(id = '') {
  if (status.value === 'running') control('paused')
  if (!commit({ ...tasks.value, active: id })) return
  quote.value = null
  panel.value = null
  steps.value = navigation.value = settings.value = include.value = false
  selection.value = ''
  scrollEnd()
  input.value?.focus()
}
function openPanel(batch, row) {
  const el = thread.value
  const atEnd = el && el.scrollHeight - el.scrollTop - el.clientHeight < 6
  panel.value = { batch, row, id: ++viewId }
  navigation.value = false
  if (atEnd) scrollEnd()
}
function fill(text) {
  draft.value = text
  input.value?.focus()
}
function updateResources(event) {
  if (event?.type === 'storage' && event.key === key && event.newValue !== raw) {
    library.value = null
    readonly.value = true
    problem.value = '其他窗口已更新工作台，请刷新后查看最新任务与共享权限。'
    return
  }
  refreshProfile()
  refreshPlans()
}
onMounted(() => {
  window.addEventListener('storage', updateResources)
  window.addEventListener('focus', updateResources)
})
onActivated(updateResources)
onBeforeUnmount(() => {
  alive = false
  window.removeEventListener('storage', updateResources)
  window.removeEventListener('focus', updateResources)
})
load()

const planKey = plan => plan.id + '/' + plan.v
const chosen = computed(() => choices.value.find(item => planKey(item.plan) === selection.value)?.plan)
const suggestions = computed(() => {
  const available = new Set(profile.value?.skills.filter(ref => !bindingInfo(source.value.rows, ref).issue).map(ref => ref.code))
  const check = available.has('regulatory-review')
  const explore = available.has('exploratory-analysis')
  return [
    check && { name: '检查采购付款', text: example, icon: 'DocumentChecked' },
    check && explore && { name: '检查并探索规律', text: inquiry, icon: 'TrendCharts' },
    explore && { name: '直接探索付款时序', text: '自主探索采购订单首次付足后又付款的情况', icon: 'Timer' },
    check && { name: '只核对合同归属', text: '只检查已付款结算单的合同归属', icon: 'Share' },
    { name: '了解检查口径', text: '为什么已核销不一定代表已付款？', icon: 'ChatLineRound' },
  ].filter(Boolean)
})
function saveTask(task) {
  const data = tasks.value
  return commit({ ...data, active:task.id, tasks:[{ ...task,updated:Date.now() }, ...data.tasks.filter(t => t.id !== task.id)] })
}
function replace(turn) {
  const task = active.value
  if (!task || !turn.id || !task.turns.some(t => t.id === turn.id)) return false
  return saveTask({ ...task, turns:task.turns.map(t => t.id === turn.id ? turn : t) })
}
const { current, latest, status, control } = useJobs(active,replace,refreshProfile,source,scrollEnd)
function openStudy(turn, start, initial) {
  panel.value = { id:++viewId, turnId:turn.id, start, initial }
  navigation.value = false
}
function reference(key) {
  quote.value = { key, id:panelTurn.value.id, no:panelTurn.value.frame.no, snapshot:panel.value.snapshot }
  input.value?.focus()
}
function saveDoc(doc) {
  const turn = panelTurn.value
  if (replace({ ...turn, doc, revisions:[...(turn.revisions || []),turn.doc] })) ElMessage.success('已保存布局与汇报')
}
function record(turn, receipt) {
  if (!ownsAccount() || !hasPerm('agent:edit')) return
  const data = tasks.value
  if (!active.value?.turns.includes(turn) || turn.cancelled || data.records?.some(r => r.turnId === turn.id)) return
  if (commit({...data, records:[{ ...receipt, taskId:active.value.id }, ...(data.records || [])]})) ElMessage.success('申请已登记')
}
function openSaved(turn, part, snapshot, initial) {
  library.value = null
  if (part === 'checks') openPanel(turn.batch,null)
  else panel.value = { frozen:turn, start:part, id:++viewId, snapshot, initial }
}
function reopen(link) {
  if (link.snapshot) {
    const archive = tasks.value.snapshots?.find(s=>s.id === link.snapshot)
    if (archive) openSaved(archive.turn,link.part,archive.id,link.initial)
    else ElMessage.warning('未找到对应快照。')
  } else {
    const original = active.value.turns.find(t=>t.id === link.id)
    if (original?.doc) openStudy(original,link.part,link.initial)
    else ElMessage.warning('未找到对应批次。')
  }
}
function reuse(text) {
  if (draft.value.trim()) return ElMessage.info('请先处理输入框中的内容。')
  library.value = null
  switchTask()
  fill(text)
}
function runTemplate(template) {
  if (current.value || draft.value.trim()) return ElMessage.info('请先处理当前分析和输入内容。')
  const desc = template.planName || '自主探索'
  const question = desc + ' · 按当前数据试算' + (template.include ? '，含已核销' : '，仅已付款') + (template.until ? '，截至 ' + template.until : '')
  const task = active.value || { id:crypto.randomUUID(),title:question,turns:[] }
  const turn = { id:crypto.randomUUID(),question,name:profile.value?.name,templateId:template.id,until:template.until }
  try {
    execute(turn, {}, {combined:!!template.planId,explore:template.explore}, task, template)
    if (saveTask({...task,turns:[...task.turns,turn]})) {
      library.value=null
      scrollEnd()
    }
  } catch(e) { ElMessage.warning(e.message) }
}
function execute(turn, intent, mode, task, template) {
  refreshProfile()
  if (!source.value) throw Error(bindingIssue.value)
  turn.configure = true
  const skill = mode.combined ? reviewSkill(source.value) : null
  const exploration = mode.explore ? reviewSkill(source.value,'exploratory-analysis') : null
  if (!props.agentId && !source.value.saved.workbenchProfile && hasPerm('agent:edit')) {
    saveProfile(localStorage, source.value, profile.value)
    refreshProfile()
  }
  turn.configure = false
  const { model, projection } = createPoc()
  const no = lastNo(task)+1
  if (mode.combined) {
    if (!template && selection.value && !chosen.value) throw Error('所选版本已不可用，请重新选择方案。')
    const expanded = template ? template.include : !intent.paidOnly && (include.value || intent.include)
    const selectionPlan = template ? plansFor(model.value).find(c => c.plan.id===template.planId)?.plan : chosen.value
    if (template && !selectionPlan) throw Error('模板使用的方案已不可用，请重新选择。')
    const choice = selectPlan(model.value, { only:intent.only, include:expanded, selection:selectionPlan })
    turn.batch = inspectPayments(model.value, projection.value, choice, expanded, skill, turn.until)
    turn.batch.no = no
  }
  if (mode.explore) {
    const facts = collect(model.value,projection.value,turn.batch?.scope,turn.until)
    turn.frame = { no,skill:exploration,facts, created:new Date().toISOString(),
      first:tasks.value.preferences?.first, layout:template?.layout }
    turn.job = startJob(turn.frame,template ? (template.suppliers ? inquiry : redirect) : turn.question)
  }
}
function answer(turn, prior) {
  const text = turn.question
  const snapshot = quote.value?.snapshot
  const g = prior && analyze(prior.frame.facts,false).groups
  const named = text.match(/CG-(?:2026-)?[0-9]+/i)?.[0].toUpperCase()
  const key = named ? shortKey(named) : shortKey(quote.value?.key || '')
  if (prior && /汇报|报告|对比表|打开时间轴|查看时间轴/.test(text) && !/重算|重新/.test(text)) {
    turn.open = { snapshot, id:prior.id, part:/汇报|报告/.test(text) ? 'report' : /对比/.test(text) ? 'compare' : 'timeline' }
    return '已根据第 ' + prior.frame.no + ' 批证据整理，可打开查看和调整。'
  }
  if (!key && !/这笔|这份|那笔|那份|该订单|这单|它的/.test(text)) return
  if (!prior || !key) return '请明确订单编号，或在付款时间轴中选择订单后点击“围绕该对象继续调查”。'
  const group = g.find(item => shortKey(item.key) === key)
  if (!group) return '第 ' + prior.frame.no + ' 批未找到这份订单，请核对单号。'
  turn.open = { snapshot,id:prior.id, part:'timeline', initial:group.key }
  const original = (snapshot ? '历史快照 · ' : '') + orderReply(group,prior.frame.no)
  if (!/当前数据|最新数据|现在还有/.test(text)) return original
  refreshProfile()
  if (!source.value) throw Error(bindingIssue.value)
  reviewSkill(source.value,'exploratory-analysis')
  const { model, projection } = createPoc()
  const current = analyze(collect(model.value,projection.value),false).groups.find(item=>item.key===group.key)
  return original + '\n\n当前可见已付款 · ' + (current ? describeOrder(current) : '未找到该订单，不能推断原记录已撤销。')
}
function send() {
  const question = draft.value.trim()
  if (!question || readonly.value || !ownsAccount()) return
  const mode = direction(question)
  const intent = interpret(question, latestBatch.value)
  const rescope = /纳入|排除|改为只查|仅查已付|重新检查|重算|按最新数据检查/.test(question)
  if (current.value && !rescope && !reviewIntent(question) && (mode.explore || mode.skip)) {
    if (replace(adjust(current.value,question))) { draft.value=''; quote.value=null; scrollEnd() }
    return
  }
  const task = active.value || { id:crypto.randomUUID(),title:question,turns:[] }
  const turn = { id:crypto.randomUUID(), question,name:profile.value?.name || '智能体' }
  const prior = quote.value?.snapshot ? tasks.value.snapshots?.find(s=>s.id===quote.value.snapshot)?.turn :
    quote.value ? task.turns.find(t => t.id === quote.value.id) : study.value
  try {
    if (reviewIntent(question)) {
      const request = requestFor(question,prior,quote.value?.key)
      if (/这笔|那笔|该笔/.test(question) && request.keys.length !== 1) turn.reply='请先在时间轴选择具体订单，或提供结算单号。'
      else turn.request = request
    }
    else if (!rescope && !current.value) turn.reply = answer(turn,prior)
    if (!turn.reply && !turn.request) {
      if (mode.explore && !/审批|删除|提交|转账|执行付款|未支付|未付款/.test(question)) execute(turn,intent,mode,task)
      else if (intent.reply) turn.reply = intent.reply
      else execute(turn,intent,{ combined:true },task)
    }
  } catch (err) {
    turn.reply = err instanceof SyntaxError ? '无法读取采购管理域，请检查本体数据。' : err.message
  }
  const turns = task.turns.map(t => t === current.value && (turn.batch || turn.frame) ? transition(t,'stopped') : t)
  const before = tasks.value.active
  if (!saveTask({ ...task, turns:[...turns,turn] })) return
  drafts.value[before] = ''
  quote.value = null
  if (turn.batch || turn.frame) { selection.value = ''; include.value = false }
  steps.value = settings.value = false
  scrollEnd()
}
function retry(question) {
  fill(question)
  send()
}
function rerun(plan, withClosed) {
  if (draft.value.trim()) {
    ElMessage.info('请先发送或清空输入框中的内容。')
    return
  }
  selection.value = plan ? planKey(plan) : ''
  include.value = withClosed
  fill(withClosed ? '将已核销纳入，重新检查采购付款' : '仅检查已付款的采购款')
  send()
}
const progress = computed(() => {
  const batch = latestBatch.value
  if (!batch) return []
  const { issues } = summarize(batch)
  return [
    '按「' + batch.skill.name + '」v' + batch.skill.version + ' 选择「' + batch.name + '」v' + batch.v,
    '筛选' + batch.scope.statuses.join('、') + '，核查 ' + batch.scope.entries.length + ' 笔结算单',
    batch.groups.map(g => g.name + ' v' + g.v).join('、'),
    issues.length ? '覆盖或证据有 ' + issues.length + ' 项待核实' : '已核对来源、归集键与证据',
  ]
})
</script>

<template>
  <el-empty v-if="agentId && !source" description="无法读取该智能体，请检查配置或返回列表。">
    <el-button @click="$router.push('/agent')">返回智能体</el-button>
  </el-empty>
  <div v-else class="workbench">
    <div class="layout" :class="{ split: panel, navigating: navigation }">
      <div v-if="navigation" class="shade" @click="navigation = false"></div>
      <aside class="card tasks">
        <div class="rail-head"><b>任务记录</b><el-button link @click="switchTask()"><el-icon><Plus /></el-icon>新建任务</el-button></div>
        <div class="history">
          <button v-for="t in tasks.tasks" :key="t.id" :class="{ selected:t.id === tasks.active }" :title="t.title" @click="switchTask(t.id)">
            <span>{{ t.title }}</span>
            <small>{{ new Date(t.updated).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'}) }} · {{ t.turns.length }} 轮对话</small>
          </button>
          <p v-if="!tasks.tasks.length">暂无任务记录</p>
        </div>
        <button class="back" @click="$router.push('/agent')"><el-icon><Back /></el-icon>返回普通对话</button>
      </aside>
      <main class="card conversation">
        <header>
          <el-button class="rail-toggle" link title="任务记录" aria-label="任务记录" @click="navigation = !navigation"><el-icon><Expand /></el-icon></el-button>
          <span class="identity"><el-icon><UserFilled /></el-icon></span>
          <b>{{ profile?.name || '智能体工作台' }}</b>
          <span class="domain" v-if="profile?.domain">采购管理</span>
          <el-button class="quick-new" link @click="switchTask()"><el-icon><Plus /></el-icon>新建任务</el-button>
          <el-button text :disabled="readonly" class="center-btn" @click="library={ target:!panel?.frozen && panelTurn || active?.turns.findLast(t=>t.doc || t.batch) }"><el-icon><FolderOpened /></el-icon>成果中心</el-button>
          <el-button text class="config-btn" :disabled="!source" @click="configure" aria-label="配置智能体"><el-icon><Setting /></el-icon><span>配置智能体</span></el-button>
        </header>
        <div v-if="bindingIssue" class="notice">{{ bindingIssue }}
          <el-button link type="primary" @click="$router.push('/agent/skills/poc')">技能库</el-button>
        </div>
        <div v-if="problem" class="notice">{{ problem }}</div>
        <div ref="thread" class="thread">
          <div v-if="!active" class="welcome">
            <div class="mark"><el-icon><DocumentChecked /></el-icon></div>
            <h1>今天想核查什么？</h1>
            <p>{{ profile?.role }}</p>
            <div class="suggestions">
              <button v-for="item in suggestions" :key="item.name" @click="fill(item.text)">
                <el-icon><component :is="item.icon" /></el-icon>
                <span><b>{{ item.name }}</b><small>{{ item.text }}</small></span>
                <el-icon><TopRight /></el-icon>
              </button>
            </div>
          </div>
          <div v-else class="messages">
            <section v-for="(turn,i) in active.turns" :key="active.id + '/' + i">
              <div class="question">{{ turn.question }}</div>
              <div class="speaker"><span class="identity"><el-icon><UserFilled /></el-icon></span>{{ turn.name }}</div>
              <Conclusion v-if="turn.batch" :batch="turn.batch" @open="openPanel(turn.batch, $event)" />
              <ReviewForm v-if="turn.request" :turn="turn" :role="tasks.preferences?.role" :records="tasks.records || []"
                @cancel="replace({...turn,cancelled:true})" @record="record(turn,$event)" />
              <p v-if="turn.reply" class="reply">{{ turn.reply }}
                <el-button v-if="turn.open" link type="primary" @click="reopen(turn.open)">查看成果</el-button>
                <el-button v-if="turn.configure" link type="primary" @click="configure">检查配置</el-button>
                <el-button v-if="turn.configure" link type="primary" @click="retry(turn.question)">重新执行</el-button>
              </p>
              <template v-if="turn.job">
                <div v-for="(change,j) in turn.changes" :key="j" class="question change">{{ change }}</div>
                <Findings v-if="turn.doc" :turn="turn" @open="openStudy(turn,$event)" />
                <div v-else class="plan-text">
                  <template v-if="turn.job.status==='stopped'">第 {{ turn.frame.no }} 批已停止，未完成{{ turn.job.steps.slice(turn.job.index).map(k => stepName[k]).join('、') }}。</template>
                  <template v-else>
                    {{ turn.batch ? '保留本批检查，继续分析' : '直接探索已付款记录' }} · {{ turn.frame.skill.name }} v{{ turn.frame.skill.version }}<br>
                    {{ turn.job.suppliers ? '按订单检查付款时序，再比较供应商的累计付款。' : '按订单核对首次付足、后续付款及对应入库依据。' }}
                    <el-button v-if="turn.job.suppliers" link type="primary" @click="replace(adjust(turn,redirect)) && scrollEnd()">改查首次付足后追加</el-button>
                    <p v-if="turn.error">{{ turn.error }}</p>
                  </template>
                </div>
              </template>
            </section>
          </div>
        </div>
        <footer>
          <template v-if="current || latest?.doc && latest.frame.no >= (latestBatch?.no || 0)">
            <div class="progress">
              <button @click="steps=!steps" :aria-expanded="steps">
                <el-icon v-if="status==='running'" class="is-loading"><Loading /></el-icon>
                <el-icon v-else><List /></el-icon>
                第 {{ latest.frame.no }} 批 · {{ current ? stepName[current.job.steps[current.job.index]] : '分析完成' }}
                <el-icon><ArrowDown /></el-icon>
              </button>
              <div v-if="current">
                <el-button v-if="status==='running'" link type="primary" @click="control('paused')">暂停</el-button>
                <el-button v-else link type="primary" @click="control('running')">继续</el-button>
                <el-button link type="danger" @click="control('stopped')">停止</el-button>
              </div>
            </div>
            <ol v-if="steps">
              <li v-if="latest.batch">{{ latest.batch.name }} · {{ latest.batch.groups.length }} 条规则已执行</li>
              <li v-for="(k,i) in latest.job.steps" :key="k">{{ stepName[k] }} · {{ i < latest.job.index ? latest.job.log?.[k] || '完成' : i===latest.job.index ? (status==='paused' ? '已暂停' : '进行中') : '待执行' }}</li>
            </ol>
          </template>
          <template v-else-if="latestBatch">
            <div class="progress">
              <button @click="steps = !steps" :aria-expanded="steps"><el-icon><CircleCheckFilled /></el-icon>第 {{ latestBatch.no }} 批 · 已执行 {{ latestBatch.groups.length }} 条规则
                <el-icon><component :is="steps ? 'ArrowDown' : 'ArrowUp'" /></el-icon>
              </button>
              <el-button v-if="latestBatch.plan.statuses.includes('已核销')" link type="primary" @click="rerun(latestBatch.plan, !latestBatch.scope.statuses.includes('已核销'))">
                {{ latestBatch.scope.statuses.includes('已核销') ? '仅查已付款' : '纳入已核销重算' }}
              </el-button>
            </div>
            <ol v-if="steps"><li v-for="step in progress" :key="step">{{ step }}</li></ol>
          </template>
          <div class="composer">
            <el-tag v-if="quote" closable @close="quote=null">{{ quote.snapshot ? '历史快照 · ' : '' }}第 {{ quote.no }} 批 · {{ shortKey(quote.key) }}</el-tag>
            <textarea ref="input" v-model="draft" rows="2" maxlength="2000" placeholder="输入任务或补充要求，按 Enter 发送" aria-label="任务要求"
              @keydown.enter.exact="!$event.isComposing && ($event.preventDefault(), send())"></textarea>
            <div class="tools">
              <el-popover v-model:visible="settings" placement="top-start" trigger="click" :width="300" @show="refreshPlans">
                <template #reference>
                  <button class="picker"><el-icon><Operation /></el-icon><span>{{ chosen?.name || '自动选择方案' }} · {{ include ? '含已核销' : '已付款' }}</span><el-icon><ArrowDown /></el-icon></button>
                </template>
                <b>下一次检查</b>
                <el-select v-model="selection" style="margin:10px 0" aria-label="检查方案" placeholder="自动选择方案" :teleported="false">
                  <el-option label="自动选择方案" value="" />
                  <el-option v-for="{plan} in choices" :key="planKey(plan)" :label="plan.name + ' v' + plan.v" :value="planKey(plan)" />
                </el-select>
                <div v-if="!choices.length">暂无适用的已发布方案</div>
                <el-checkbox v-model="include">已付款之外，纳入已核销</el-checkbox>
                <p v-if="include">核销状态不能证明资金已支付。每条规则仍按发布条件判断。</p>
                <el-button v-if="latestBatch" size="small" type="primary" :disabled="!!selection && !chosen" @click="settings = false; rerun(chosen, include)">按此重算</el-button>
              </el-popover>
              <el-button circle type="primary" aria-label="发送" :disabled="!draft.trim() || readonly" @click="send"><el-icon><Top /></el-icon></el-button>
            </div>
          </div>
        </footer>
      </main>
      <Study v-if="panelTurn" :frozen="!!panel.frozen" :snapshot="!!panel.snapshot" @review="reference($event); fill('给这笔追加付款发起复核')" :key="panel.id" :turn="panelTurn" :start="panel.start" :initial="panel.initial" @quote="reference" @save="saveDoc" @close="panel=null" />
      <Results v-else-if="panel" :key="panel.id" :batch="panel.batch" :initial="panel.row" @close="panel = null" />
    </div>
    <Library v-if="library" :data="tasks" :target="library.target" :start="library.start" :commit="commit"
      @close="library=null" @open="openSaved" @run="runTemplate" @reuse="reuse" @task="library=null; switchTask($event)" />
    <ProfileDialog v-if="config" :source="config" :username="username" @close="config = null" @saved="config = null; refreshProfile()" />
  </div>
</template>

<style scoped src="./workspace.css"></style>
