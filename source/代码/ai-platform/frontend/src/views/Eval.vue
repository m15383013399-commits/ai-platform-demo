<script setup>
defineOptions({ name: 'Eval' })
import { ref, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus, Close, Search } from '@element-plus/icons-vue'
import {
  listDatasets, getEvalOptions, createDataset, updateDataset, deleteDataset,
  listCases, resolveChunks, getChunks, startEvalRun, listRuns, getRunDetail, deleteRun, annotateResult,
} from '../api/eval'
import { hasPerm } from '../store/auth'

const canEdit = computed(() => hasPerm('eval:edit'))

const datasets = ref([])
const runs = ref([])
const options = ref({ bases: [], agents: [] })
const loading = ref(false)
const runsLoading = ref(false)
const selectedId = ref(null)
const cases = ref([])

const runDetailVisible = ref(false)
const runDetailLoading = ref(false)
const runDetail = ref(null)
let pollTimer = null

const dlg = ref({ visible: false, saving: false, editingId: null, form: emptyForm() })

function emptyForm() {
  return {
    name: '', scene: 'QA', kbId: null, agentId: null, topK: 4,
    description: '', status: 1, cases: [emptyCase()],
  }
}

function emptyCase() {
  return { question: '', expectedAnswer: '', keywords: '', expectedChunkIds: '', sort: 0 }
}

// ---------- 期望切片：裸 ID → 文档名 + 片段序号，可读展示 + 从知识库勾选 ----------
// key 为 String(chunkId)：有值=切片摘要；null=切片已不存在（失效）；undefined=尚未解析
const chunkMap = ref({})
const chunkPending = new Set()
const picker = ref({
  visible: false, caseIndex: -1, kbId: null, kbOptions: [], keyword: '',
  loading: false, list: [], selected: [],
})

function parseChunkIds(v) {
  return String(v || '').split(/[,，、\s]+/).map((s) => s.trim()).filter((s) => /^\d+$/.test(s))
}

async function ensureChunks(ids) {
  const todo = []
  for (const id of ids) {
    const key = String(id)
    if (!(key in chunkMap.value) && !chunkPending.has(key)) {
      chunkPending.add(key)
      todo.push(Number(key))
    }
  }
  if (!todo.length) return
  try {
    const rows = (await resolveChunks(todo.join(','))) || []
    const got = new Set()
    for (const r of rows) {
      chunkMap.value[String(r.id)] = r
      got.add(String(r.id))
    }
    for (const id of todo) if (!got.has(String(id))) chunkMap.value[String(id)] = null
  } catch (e) {
    // 拦截器已提示，保持未解析状态，下次加载可重试
  } finally {
    for (const id of todo) chunkPending.delete(String(id))
  }
}

function chunkLabel(id) {
  const c = chunkMap.value[String(id)]
  if (c) return `#${c.seq} ${c.docName}`
  if (c === null) return `#${id} 已失效`
  return `切片 #${id}`
}

function chunkTip(id) {
  const c = chunkMap.value[String(id)]
  if (c) {
    const title = `#${c.seq} · ${c.docName}${c.section ? ' · ' + c.section : ''}`
    const text = String(c.content || '').replace(/\s+/g, ' ').slice(0, 220)
    return `${title}\n${text}${String(c.content || '').length > 220 ? '…' : ''}`
  }
  if (c === null) return `切片 #${id} 已不存在：知识库重建或重新导入后会生成新切片，请重新选择`
  return `切片 #${id}`
}

function chunkPreview(c) {
  const text = String(c.content || '').replace(/\s+/g, ' ')
  return text.length > 110 ? text.slice(0, 110) + '…' : text
}

/** 表格里的期望切片按文档分组：[{ docName, items: [{ id, label: '#1', tip, invalid }] }] */
function chunkGroups(idStr) {
  const groups = []
  const byKey = {}
  for (const id of parseChunkIds(idStr)) {
    const c = chunkMap.value[String(id)]
    let key
    let docName
    let invalid = false
    if (c) {
      key = 'doc' + c.docId
      docName = c.docName
    } else if (c === null) {
      key = 'invalid'
      docName = '已失效切片'
      invalid = true
    } else {
      key = 'pending'
      docName = '未解析切片'
      invalid = true
    }
    let g = byKey[key]
    if (!g) {
      g = { key, docName, items: [] }
      byKey[key] = g
      groups.push(g)
    }
    g.items.push({ id, label: c ? `#${c.seq}` : `#${id}`, invalid, tip: chunkTip(id) })
  }
  return groups
}

function pickerKbOptions() {
  const f = dlg.value.form
  const all = options.value.bases || []
  if (f.scene === 'AGENT') {
    const ag = (options.value.agents || []).find((a) => String(a.id) === String(f.agentId))
    if (ag && Array.isArray(ag.kbIds) && ag.kbIds.length) {
      const bound = ag.kbIds.map(String)
      return all.filter((b) => bound.includes(String(b.id)))
    }
  }
  return all
}

function openPicker(caseIndex) {
  const f = dlg.value.form
  const kbOptions = pickerKbOptions()
  const prefer = f.scene === 'QA' ? f.kbId : null
  let kbId = null
  if (prefer && kbOptions.some((b) => String(b.id) === String(prefer))) {
    kbId = prefer
  } else if (kbOptions.length) {
    kbId = kbOptions[0].id
  }
  picker.value = {
    visible: true, caseIndex, kbId, kbOptions, keyword: '', loading: false, list: [],
    selected: parseChunkIds(f.cases[caseIndex]?.expectedChunkIds),
  }
  loadPickerChunks()
}

let pickerReqSeq = 0
async function loadPickerChunks() {
  const p = picker.value
  if (!p.kbId) {
    p.list = []
    return
  }
  const seq = ++pickerReqSeq
  p.loading = true
  try {
    const rows = (await getChunks({ kbId: p.kbId, keyword: p.keyword || undefined })) || []
    if (seq !== pickerReqSeq) return
    p.list = rows
    // 顺手写入缓存，确定后用例行即可直接显示可读标签
    for (const r of rows) chunkMap.value[String(r.id)] = r
  } catch (e) {
    if (seq === pickerReqSeq) p.list = []
  } finally {
    if (seq === pickerReqSeq) p.loading = false
  }
}

let pickerSearchTimer = null
watch(() => picker.value.keyword, () => {
  if (!picker.value.visible) return
  clearTimeout(pickerSearchTimer)
  pickerSearchTimer = setTimeout(loadPickerChunks, 300)
})
watch(() => picker.value.kbId, (n, o) => {
  if (picker.value.visible && n && String(n) !== String(o)) loadPickerChunks()
})

function isPicked(id) {
  return picker.value.selected.some((x) => String(x) === String(id))
}

function togglePick(id) {
  const s = picker.value.selected
  const idx = s.findIndex((x) => String(x) === String(id))
  if (idx >= 0) s.splice(idx, 1)
  else s.push(id)
}

function confirmPicker() {
  const p = picker.value
  const c = p.caseIndex >= 0 ? dlg.value.form.cases[p.caseIndex] : null
  if (c) c.expectedChunkIds = p.selected.join(',')
  p.visible = false
}

function removeCaseChunk(caseIndex, id) {
  const c = dlg.value.form.cases[caseIndex]
  if (!c) return
  c.expectedChunkIds = parseChunkIds(c.expectedChunkIds).filter((x) => String(x) !== String(id)).join(',')
}

const selectedDataset = computed(() => datasets.value.find((d) => d.id === selectedId.value))

async function loadDatasets(keepSelection = true) {
  loading.value = true
  try {
    datasets.value = (await listDatasets()) || []
    if (!keepSelection || !datasets.value.some((d) => d.id === selectedId.value)) {
      selectedId.value = datasets.value.length ? datasets.value[0].id : null
      await loadCases(selectedId.value)
    }
  } finally {
    loading.value = false
  }
}

async function loadRuns() {
  runsLoading.value = true
  try {
    runs.value = (await listRuns()) || []
  } finally {
    runsLoading.value = false
  }
}

async function loadOptions() {
  try {
    options.value = (await getEvalOptions()) || options.value
  } catch (e) {
    // 拦截器已提示
  }
}

let casesReqSeq = 0
async function loadCases(id) {
  const seq = ++casesReqSeq
  if (!id) {
    cases.value = []
    return
  }
  try {
    const rows = (await listCases(id)) || []
    if (seq === casesReqSeq) {
      cases.value = rows
      ensureChunks(rows.flatMap((c) => parseChunkIds(c.expectedChunkIds)))
    }
  } catch (e) {
    if (seq === casesReqSeq) cases.value = []
  }
}

async function selectDataset(id) {
  selectedId.value = id
  await loadCases(id)
}

function openCreate() {
  dlg.value = { visible: true, saving: false, editingId: null, form: emptyForm() }
}

async function openEdit(row) {
  try {
    const rows = await listCases(row.id)
    const mapped = (rows || []).map((c) => ({
      question: c.question, expectedAnswer: c.expectedAnswer || '',
      keywords: c.keywords || '', expectedChunkIds: c.expectedChunkIds || '', sort: c.sort || 0,
    }))
    dlg.value = {
      visible: true,
      saving: false,
      editingId: row.id,
      form: {
        name: row.name, scene: row.scene, kbId: row.kbId, agentId: row.agentId,
        topK: row.topK || 4, description: row.description || '', status: row.status ?? 1,
        cases: mapped,
      },
    }
    if (!dlg.value.form.cases.length) dlg.value.form.cases.push(emptyCase())
    ensureChunks(mapped.flatMap((c) => parseChunkIds(c.expectedChunkIds)))
  } catch (e) {
    // 拦截器已提示
  }
}

function addCase() {
  dlg.value.form.cases.push(emptyCase())
}

function removeCase(idx) {
  dlg.value.form.cases.splice(idx, 1)
}

async function saveDataset() {
  const f = dlg.value.form
  if (!f.name.trim()) return ElMessage.warning('请填写评测集名称')
  const cleaned = f.cases.filter((c) => c.question && c.question.trim()).map((c, i) => ({
    question: c.question.trim(), expectedAnswer: c.expectedAnswer || '',
    keywords: c.keywords || '', expectedChunkIds: c.expectedChunkIds || '',
    sort: c.sort || i,
  }))
  if (!cleaned.length) return ElMessage.warning('请至少填写一条用例')
  dlg.value.saving = true
  try {
    const payload = {
      name: f.name.trim(), scene: f.scene, kbId: f.kbId, agentId: f.agentId,
      topK: f.topK, description: f.description, status: f.status, cases: cleaned,
    }
    if (dlg.value.editingId) {
      await updateDataset(dlg.value.editingId, payload)
      ElMessage.success('评测集已更新')
    } else {
      await createDataset(payload)
      ElMessage.success('评测集已创建')
    }
    dlg.value.visible = false
    await loadDatasets(false)
  } finally {
    dlg.value.saving = false
  }
}

async function removeDataset(row) {
  try {
    await ElMessageBox.confirm(`删除评测集「${row.name}」？用例会一并删除。`, '提示', { type: 'warning' })
    await deleteDataset(row.id)
    ElMessage.success('已删除')
    await loadDatasets(false)
  } catch (e) {
    if (e !== 'cancel' && e?.message) ElMessage.error(e.message)
  }
}

async function runEval(row) {
  try {
    await ElMessageBox.confirm(
      `将运行「${row.name}」的 ${cases.value.length} 条用例，逐条调用真实模型，可能需要几十秒。`,
      '启动评测', { type: 'info', confirmButtonText: '开始' },
    )
  } catch (e) {
    return
  }
  try {
    const run = await startEvalRun(row.id)
    ElMessage.success('评测已启动，可在右侧运行记录查看进度')
    await loadRuns()
    openRun(run, true)
  } catch (e) {
    // 拦截器已提示
  }
}

function openRun(row) {
  runDetail.value = row
  runDetailVisible.value = true
  // 从运行记录点开时也自动轮询：未完成前每 1.5s 刷新一次，完成后自动停止
  loadRunDetail(row.id, true)
}

async function loadRunDetail(id, autoPolling = false) {
  runDetailLoading.value = true
  try {
    const d = await getRunDetail(id)
    runDetail.value = d
    if (autoPolling && d.status === 'RUNNING') {
      clearTimeout(pollTimer)
      pollTimer = setTimeout(() => loadRunDetail(id, true), 1500)
    } else {
      clearTimeout(pollTimer)
      await loadRuns()
    }
  } finally {
    runDetailLoading.value = false
  }
}

watch(runDetailVisible, (v) => { if (!v) clearTimeout(pollTimer) })

async function removeRun(row) {
  try {
    await ElMessageBox.confirm('删除这次评测运行及全部结果？', '提示', { type: 'warning' })
    await deleteRun(row.id)
    ElMessage.success('已删除')
    await loadRuns()
  } catch (e) {
    if (e !== 'cancel' && e?.message) ElMessage.error(e.message)
  }
}

/** 人工标注单条结果：本地乐观更新 + 后端持久化 */
async function annotate(row, score) {
  if (!canEdit.value) return
  try {
    const updated = await annotateResult(row.id, { humanScore: score, humanComment: row.humanComment || null })
    row.humanScore = updated.humanScore
    row.humanComment = updated.humanComment
    ElMessage.success(score == null ? '已清除标注' : '已标注')
  } catch (e) {
    // 拦截器已提示
  }
}

function judgeLabel(v) {
  return v == null ? '—' : `${(Number(v) * 10).toFixed(1)}`
}

function pct(v) {
  return v == null ? '—' : `${(Number(v) * 100).toFixed(1)}%`
}

function fmtMs(v) {
  return v == null ? '—' : (v >= 1000 ? `${(v / 1000).toFixed(2)} s` : `${v} ms`)
}

function fmtTime(v) {
  if (!v) return '—'
  const d = new Date(v)
  return Number.isNaN(d.getTime()) ? String(v) : d.toLocaleString('zh-CN', { hour12: false })
}

function sceneLabel(s) {
  return s === 'QA' ? '知识库问答' : s === 'AGENT' ? '智能体' : s || '—'
}

onMounted(async () => {
  await Promise.all([loadDatasets(false), loadRuns(), loadOptions()])
})
</script>

<template>
  <div class="eval-page">
    <section class="page-hero violet">
      <span class="page-hero-icon"><el-icon><TrendCharts /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">效果评测</div>
        <div class="page-hero-sub">
          用固定用例集批量跑知识库问答 / 智能体对话，自动计算关键词覆盖率、引用有效率、切片召回@K、延迟与 token 消耗；每次运行关联运行追踪，可逐条下钻。
        </div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ datasets.length }}</b> 个评测集</span>
          <span class="page-chip"><b>{{ cases.length }}</b> 条当前用例</span>
          <span class="page-chip green"><b>{{ runs.length }}</b> 次运行</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" @click="loadDatasets(); loadRuns()">刷新</el-button>
        <el-button v-if="canEdit" type="primary" :icon="Plus" @click="openCreate">新建评测集</el-button>
      </div>
    </section>

    <div class="eval-grid">
      <div class="card eval-card">
        <div class="card-head">
          <div>
            <div class="card-title" style="margin-bottom: 0">评测集</div>
            <div class="eval-sub">点击左侧行查看用例；创建时可一次录入多条用例</div>
          </div>
        </div>
        <el-table v-loading="loading" :data="datasets" empty-text="还没有评测集"
          highlight-current-row :current-row-key="selectedId" row-key="id" @row-click="(row) => selectDataset(row.id)">
          <el-table-column label="名称" min-width="170" show-overflow-tooltip>
            <template #default="{ row }"><b>{{ row.name }}</b></template>
          </el-table-column>
          <el-table-column label="场景" width="100">
            <template #default="{ row }"><span class="ev-scene">{{ sceneLabel(row.scene) }}</span></template>
          </el-table-column>
          <el-table-column label="TopK" width="70" prop="topK" />
          <el-table-column v-if="canEdit" label="操作" width="150">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
              <el-button link type="primary" @click.stop="runEval(row)">运行</el-button>
              <el-button link type="danger" @click.stop="removeDataset(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="card eval-card">
        <div class="card-head">
          <div>
            <div class="card-title" style="margin-bottom: 0">用例 · {{ selectedDataset?.name || '未选择' }}</div>
            <div class="eval-sub">关键词用逗号分隔；期望切片用于计算召回@K，编辑评测集时从知识库勾选，悬停可看片段内容</div>
          </div>
        </div>
        <el-table v-if="selectedId" :data="cases" empty-text="该评测集还没有用例" size="small">
          <el-table-column type="index" width="46" />
          <el-table-column label="问题" min-width="190" show-overflow-tooltip prop="question" />
          <el-table-column label="关键词" min-width="120" show-overflow-tooltip>
            <template #default="{ row }">{{ row.keywords || '—' }}</template>
          </el-table-column>
          <el-table-column label="期望切片" width="165">
            <template #default="{ row }">
              <div v-if="parseChunkIds(row.expectedChunkIds).length" class="ev-chunk-groups">
                <div v-for="g in chunkGroups(row.expectedChunkIds)" :key="g.key" class="ev-chunk-group">
                  <div class="ev-chunk-doc" :class="{ invalid: g.docName === '已失效切片' }" :title="g.docName">{{ g.docName }}</div>
                  <div class="ev-chunks">
                    <el-tooltip v-for="it in g.items" :key="it.id" placement="top" :show-after="150">
                      <template #content><div class="ev-chunk-tip">{{ it.tip }}</div></template>
                      <span class="ev-chunk-tag" :class="{ invalid: it.invalid }">{{ it.label }}</span>
                    </el-tooltip>
                  </div>
                </div>
              </div>
              <span v-else class="ev-muted">—</span>
            </template>
          </el-table-column>
        </el-table>
        <div v-else class="ev-empty">请先在左侧选择评测集</div>
      </div>
    </div>

    <div class="card eval-card eval-runs">
      <div class="card-head">
        <div>
          <div class="card-title" style="margin-bottom: 0">评测运行记录</div>
          <div class="eval-sub">评测异步执行，点击行查看逐条结果与指标</div>
        </div>
      </div>
      <el-table v-loading="runsLoading" :data="runs" empty-text="还没有评测运行" @row-click="openRun" style="cursor: pointer">
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ fmtTime(row.startedAt) }}</template>
        </el-table-column>
        <el-table-column label="评测集" min-width="160" prop="datasetName" show-overflow-tooltip />
        <el-table-column label="场景" width="110">
          <template #default="{ row }">{{ sceneLabel(row.scene) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <span class="ev-status" :class="row.status.toLowerCase()">{{ row.status }}</span>
          </template>
        </el-table-column>
        <el-table-column label="用例" width="110">
          <template #default="{ row }">{{ row.successCases }} / {{ row.totalCases }}</template>
        </el-table-column>
        <el-table-column label="关键词覆盖" width="115">
          <template #default="{ row }">{{ pct(row.avgKeywordCoverage) }}</template>
        </el-table-column>
        <el-table-column label="引用有效" width="105">
          <template #default="{ row }">{{ pct(row.citationValidRate) }}</template>
        </el-table-column>
        <el-table-column label="召回@K" width="100">
          <template #default="{ row }">{{ pct(row.recallAtK) }}</template>
        </el-table-column>
        <el-table-column label="LLM 评审" width="105">
          <template #default="{ row }">
            <el-tooltip :content="row.judgeCount ? `${row.judgeCount} 条已评审` : '未评审'" placement="top">
              <span>{{ judgeLabel(row.avgJudgeScore) }}<small v-if="row.judgeCount" style="color: var(--ink-400)"> /10</small></span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="平均耗时" width="110">
          <template #default="{ row }">{{ fmtMs(row.avgDurationMs) }}</template>
        </el-table-column>
        <el-table-column label="Tokens" width="140" align="right">
          <template #header>
            <el-tooltip content="平均输入 tokens（提示词）/ 平均输出 tokens（模型回答）" placement="top">
              <span class="ev-col-tip">Tokens<i class="ev-col-tip-q">?</i></span>
            </el-tooltip>
          </template>
          <template #default="{ row }">{{ row.avgPromptTokens || 0 }} / {{ row.avgCompletionTokens || 0 }}</template>
        </el-table-column>
        <el-table-column v-if="canEdit" label="操作" width="80">
          <template #default="{ row }">
            <el-button link type="danger" @click.stop="removeRun(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="runDetailVisible" size="70%" :with-header="false">
      <div v-loading="runDetailLoading" class="ev-detail">
        <template v-if="runDetail">
          <div class="ob-detail-head">
            <div>
              <div class="card-title">评测详情 · {{ runDetail.datasetName }}</div>
              <div class="eval-sub">
                {{ sceneLabel(runDetail.scene) }} · {{ fmtTime(runDetail.startedAt) }} · {{ runDetail.totalCases }} 条用例
              </div>
            </div>
            <el-button text :icon="Close" @click="runDetailVisible = false" />
          </div>
          <div class="ev-metrics" v-if="runDetail.status !== 'RUNNING'">
            <div><span>关键词覆盖</span><b>{{ pct(runDetail.avgKeywordCoverage) }}</b></div>
            <div><span>引用有效率</span><b>{{ pct(runDetail.citationValidRate) }}</b></div>
            <div><span>切片召回@K</span><b>{{ pct(runDetail.recallAtK) }}</b></div>
            <div><span>LLM 评审分（{{ runDetail.judgeCount || 0 }} 条）</span><b>{{ judgeLabel(runDetail.avgJudgeScore) }} /10</b></div>
            <div><span>人工标注（{{ runDetail.humanReviewed || 0 }} 条）</span><b>{{ runDetail.humanReviewed || 0 }}</b></div>
            <div><span>无答案率</span><b>{{ pct(runDetail.noAnswerRate) }}</b></div>
            <div><span>平均 / P95 耗时</span><b>{{ fmtMs(runDetail.avgDurationMs) }} / {{ fmtMs(runDetail.p95DurationMs) }}</b></div>
            <div><span>平均 Tokens（输入/输出）</span><b>{{ runDetail.avgPromptTokens || 0 }} / {{ runDetail.avgCompletionTokens || 0 }}</b></div>
          </div>
          <div v-else class="ev-running">评测运行中… 稍后自动刷新</div>
          <div v-if="runDetail.errorMsg" class="ob-error">{{ runDetail.errorMsg }}</div>

          <div class="ob-block">
            <div class="ob-block-title">逐条结果</div>
            <el-table :data="runDetail.results || []" size="small" empty-text="暂无结果">
              <el-table-column type="expand">
                <template #default="{ row }">
                  <div class="ev-expand">
                    <div class="ob-block-title">回答</div>
                    <div class="ob-text">{{ row.answer || '—' }}</div>
                    <div class="ob-block-title" style="margin-top: 10px">参考答案</div>
                    <div class="ob-text">{{ row.expectedAnswer || '—' }}</div>
                    <div v-if="row.judgeScore != null" class="ev-judge">
                      <div class="ob-block-title" style="margin-top: 10px">LLM 评审 · {{ judgeLabel(row.judgeScore) }} /10（{{ row.judgeModel || '模型' }}）</div>
                      <div class="ob-text">{{ row.judgeReason || '—' }}</div>
                    </div>
                    <div v-if="row.humanScore != null" class="ev-judge">
                      <div class="ob-block-title" style="margin-top: 10px">人工标注 · {{ row.humanScore === 1 ? '赞' : row.humanScore === -1 ? '踩' : '中' }}</div>
                      <div class="ob-text">{{ row.humanComment || '—' }}</div>
                    </div>
                    <div v-if="row.errorMsg" class="ob-error">{{ row.errorMsg }}</div>
                    <div v-if="row.traceId" class="ev-trace">追踪 ID：{{ row.traceId }}（可在运行追踪中查看）</div>
                  </div>
                </template>
              </el-table-column>
              <el-table-column type="index" width="46" />
              <el-table-column label="问题" min-width="220" show-overflow-tooltip prop="question" />
              <el-table-column label="状态" width="80">
                <template #default="{ row }">
                  <span class="ev-status" :class="row.status.toLowerCase()">{{ row.status }}</span>
                </template>
              </el-table-column>
              <el-table-column label="关键词" width="100">
                <template #default="{ row }">{{ pct(row.keywordCoverage) }}</template>
              </el-table-column>
              <el-table-column label="引用" width="80">
                <template #default="{ row }">{{ row.citationValid == null ? '—' : (row.citationValid ? '有效' : '无效') }}</template>
              </el-table-column>
              <el-table-column label="召回" width="90">
                <template #default="{ row }">{{ pct(row.recallAtK) }}</template>
              </el-table-column>
              <el-table-column label="评审" width="80">
                <template #default="{ row }">
                  <span :class="row.judgeScore == null ? '' : 'ev-judge-score'">{{ judgeLabel(row.judgeScore) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="人工标注" width="150">
                <template #default="{ row }">
                  <el-button-group v-if="canEdit">
                    <el-button size="small" :type="row.humanScore === 1 ? 'success' : ''" @click.stop="annotate(row, row.humanScore === 1 ? null : 1)">赞</el-button>
                    <el-button size="small" :type="row.humanScore === 0 ? 'warning' : ''" @click.stop="annotate(row, row.humanScore === 0 ? null : 0)">中</el-button>
                    <el-button size="small" :type="row.humanScore === -1 ? 'danger' : ''" @click.stop="annotate(row, row.humanScore === -1 ? null : -1)">踩</el-button>
                  </el-button-group>
                  <span v-else>{{ row.humanScore == null ? '—' : (row.humanScore === 1 ? '赞' : row.humanScore === -1 ? '踩' : '中') }}</span>
                </template>
              </el-table-column>
              <el-table-column label="耗时" width="95">
                <template #default="{ row }">{{ fmtMs(row.durationMs) }}</template>
              </el-table-column>
            </el-table>
          </div>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="dlg.visible" :title="dlg.editingId ? '编辑评测集' : '新建评测集'" width="860px">
      <el-form :model="dlg.form" label-width="90px">
        <el-row :gutter="12">
          <el-col :span="10">
            <el-form-item label="名称" required>
              <el-input v-model="dlg.form.name" placeholder="例如：合同知识库问答集" />
            </el-form-item>
          </el-col>
          <el-col :span="7">
            <el-form-item label="场景">
              <el-select v-model="dlg.form.scene" style="width: 100%">
                <el-option label="知识库问答" value="QA" />
                <el-option label="智能体对话" value="AGENT" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="7">
            <el-form-item label="TopK">
              <el-input-number v-model="dlg.form.topK" :min="1" :max="8" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item v-if="dlg.form.scene === 'QA'" label="知识库">
              <el-select v-model="dlg.form.kbId" filterable placeholder="选择知识库" style="width: 100%">
                <el-option v-for="b in options.bases" :key="b.id" :label="b.name" :value="b.id" />
              </el-select>
            </el-form-item>
            <el-form-item v-else label="智能体">
              <el-select v-model="dlg.form.agentId" filterable placeholder="选择智能体" style="width: 100%">
                <el-option v-for="a in options.agents" :key="a.id" :label="a.name" :value="a.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="说明">
              <el-input v-model="dlg.form.description" placeholder="可选" />
            </el-form-item>
          </el-col>
        </el-row>

        <div class="ev-cases-head">
          <span>用例（最多 50 条）</span>
          <el-button size="small" :icon="Plus" @click="addCase">添加用例</el-button>
        </div>
        <div class="ev-cases">
          <div v-for="(c, i) in dlg.form.cases" :key="i" class="ev-case">
            <div class="ev-case-top">
              <b>#{{ i + 1 }}</b>
              <el-button link type="danger" @click="removeCase(i)">删除</el-button>
            </div>
            <el-input v-model="c.question" placeholder="问题（必填）" size="small" />
            <el-input v-model="c.expectedAnswer" placeholder="参考答案（可选）" size="small" />
            <el-input v-model="c.keywords" placeholder="期望关键词，逗号分隔" size="small" />
            <div class="ev-chunk-field">
              <div class="ev-chunk-field-head">
                <span>期望切片（用于召回@K）</span>
                <el-button link type="primary" size="small" @click="openPicker(i)">选择切片</el-button>
              </div>
              <div v-if="parseChunkIds(c.expectedChunkIds).length" class="ev-chunks">
                <el-tooltip v-for="id in parseChunkIds(c.expectedChunkIds)" :key="id" placement="top" :show-after="150">
                  <template #content><div class="ev-chunk-tip">{{ chunkTip(id) }}</div></template>
                  <el-tag size="small" class="ev-chunk-edit" :type="chunkMap[String(id)] === null ? 'danger' : 'info'"
                    closable @close="removeCaseChunk(i, id)">{{ chunkLabel(id) }}</el-tag>
                </el-tooltip>
              </div>
              <span v-else class="ev-chunk-none">未选择（不参与召回@K）</span>
            </div>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.saving" @click="saveDataset">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="picker.visible" title="选择期望切片" width="780px" append-to-body>
      <div class="ev-picker-bar">
        <el-select v-model="picker.kbId" placeholder="选择知识库" style="width: 230px"
          :disabled="picker.kbOptions.length <= 1">
          <el-option v-for="b in picker.kbOptions" :key="b.id" :label="b.name" :value="b.id" />
        </el-select>
        <el-input v-model="picker.keyword" placeholder="搜索片段内容 / 文档名 / 章节" clearable style="flex: 1" />
        <el-button :icon="Search" @click="loadPickerChunks">搜索</el-button>
      </div>
      <div class="ev-picker-tip">
        <span>勾选「应被本次检索命中」的切片，评测时按 topK 命中情况计算召回@K；不选则不计入该指标。</span>
        <b v-if="picker.selected.length">已选 {{ picker.selected.length }} 片</b>
      </div>
      <div v-loading="picker.loading" class="ev-picker-list">
        <div v-for="c in picker.list" :key="c.id" class="ev-picker-item" :class="{ on: isPicked(c.id) }"
          @click="togglePick(c.id)">
          <el-checkbox :model-value="isPicked(c.id)" @click.stop @change="togglePick(c.id)" />
          <div class="ev-picker-main">
            <div class="ev-picker-meta">
              <b>{{ c.docName }}</b>
              <span class="ev-picker-seq">第 {{ c.seq }} 片</span>
              <span v-if="c.section" class="ev-picker-section">{{ c.section }}</span>
            </div>
            <div class="ev-picker-text">{{ chunkPreview(c) }}</div>
          </div>
        </div>
        <div v-if="!picker.loading && !picker.list.length" class="ev-picker-empty">
          {{ picker.kbId ? '没有匹配的切片' : '请先选择知识库' }}
        </div>
      </div>
      <template #footer>
        <el-button @click="picker.visible = false">取消</el-button>
        <el-button type="primary" @click="confirmPicker">确定（已选 {{ picker.selected.length }}）</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ev-col-tip { display: inline-flex; align-items: center; gap: 3px; cursor: help; }
.ev-col-tip-q {
  display: inline-flex; align-items: center; justify-content: center;
  width: 13px; height: 13px; border-radius: 50%;
  background: var(--ink-400, #94a3b8); color: #fff;
  font-size: 9px; font-style: normal; line-height: 1;
}
.eval-card { margin-bottom: 16px; }
.eval-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.eval-grid .eval-card { margin-bottom: 0; }
.eval-sub { font-size: 12px; color: var(--ink-500); margin-top: 4px; }
.ev-scene { font-size: 12px; padding: 2px 8px; border-radius: 999px; background: #eef2ff; color: #4f46e5; }
.ev-status { font-size: 11px; padding: 2px 8px; border-radius: 999px; }
.ev-status.ok { background: #ecfdf5; color: #059669; }
.ev-status.error { background: #fef2f2; color: #dc2626; }
.ev-status.running { background: #fffbeb; color: #d97706; }
.ev-empty { padding: 32px; text-align: center; font-size: 12px; color: var(--ink-400); }
.ev-detail { padding: 4px 8px 32px; }
.ev-metrics { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; margin: 18px 0; }
.ev-metrics > div { background: var(--surface-soft, #f8fafc); border: 1px solid var(--line, #e8edf5); border-radius: 10px; padding: 10px 12px; }
.ev-metrics span { display: block; font-size: 11px; color: var(--ink-500); }
.ev-metrics b { display: block; font-size: 14px; margin-top: 4px; color: var(--ink-900); }
.ev-running { margin: 18px 0; font-size: 13px; color: #d97706; }
.ev-expand { padding: 12px 16px; }
.ev-judge { margin-top: 6px; }
.ev-judge-score { color: #7c3aed; font-weight: 600; }
.ev-trace { margin-top: 10px; font-size: 11px; color: var(--ink-400); font-family: ui-monospace, monospace; }
.ev-cases-head { display: flex; justify-content: space-between; align-items: center; font-size: 13px; font-weight: 600; margin: 14px 0 8px; }
.ev-cases { max-height: 360px; overflow: auto; display: flex; flex-direction: column; gap: 8px; }
.ev-case { border: 1px solid var(--line, #e8edf5); border-radius: 10px; padding: 10px; display: flex; flex-direction: column; gap: 8px; }
.ev-case-top { display: flex; justify-content: space-between; font-size: 12px; color: var(--ink-500); }
.ev-muted { color: var(--ink-400); }
.ev-chunks { display: flex; flex-wrap: wrap; gap: 4px; }
.ev-chunk-groups { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.ev-chunk-group { min-width: 0; }
.ev-chunk-doc { font-size: 11px; line-height: 16px; color: var(--ink-500); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ev-chunk-doc.invalid { color: #dc2626; }
.ev-chunk-tag {
  display: inline-block; max-width: 200px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  font-size: 11px; line-height: 18px; padding: 1px 8px; border-radius: 999px;
  background: #eef2ff; color: #4338ca; cursor: default;
}
.ev-chunk-tag.invalid { background: #fef2f2; color: #dc2626; }
.ev-chunk-tip { max-width: 420px; white-space: pre-wrap; line-height: 1.6; font-size: 12px; }
.ev-chunk-field { border: 1px dashed var(--line, #e8edf5); border-radius: 8px; padding: 6px 8px; }
.ev-chunk-field-head { display: flex; justify-content: space-between; align-items: center; font-size: 11px; color: var(--ink-500); margin-bottom: 4px; }
.ev-chunk-none { font-size: 11px; color: var(--ink-400); }
.ev-chunk-edit { max-width: 230px; }
.ev-chunk-edit :deep(.el-tag__content) { display: inline-block; max-width: 190px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.ev-picker-bar { display: flex; gap: 8px; align-items: center; }
.ev-picker-tip { display: flex; justify-content: space-between; gap: 12px; font-size: 12px; color: var(--ink-500); margin: 10px 0 8px; }
.ev-picker-tip b { color: #4f46e5; white-space: nowrap; }
.ev-picker-list { max-height: 380px; overflow: auto; display: flex; flex-direction: column; gap: 6px; }
.ev-picker-item { display: flex; gap: 10px; padding: 8px 10px; border: 1px solid var(--line, #e8edf5); border-radius: 8px; cursor: pointer; align-items: flex-start; }
.ev-picker-item:hover { background: var(--surface-soft, #f8fafc); }
.ev-picker-item.on { border-color: #818cf8; background: #eef2ff; }
.ev-picker-main { min-width: 0; flex: 1; }
.ev-picker-meta { display: flex; flex-wrap: wrap; gap: 8px; align-items: baseline; font-size: 12px; color: var(--ink-900); }
.ev-picker-seq { color: #4f46e5; font-weight: 600; }
.ev-picker-section { color: var(--ink-400); }
.ev-picker-text { font-size: 12px; color: var(--ink-500); margin-top: 3px; line-height: 1.5; }
.ev-picker-empty { padding: 28px; text-align: center; font-size: 12px; color: var(--ink-400); }
</style>
