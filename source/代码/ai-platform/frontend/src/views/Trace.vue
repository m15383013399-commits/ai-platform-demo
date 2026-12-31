<script setup>
defineOptions({ name: 'Trace' })
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listTraces, getTraceDetail, getObserveStats, cleanupTraces } from '../api/observe'
import { authState, hasPerm } from '../store/auth'

const canEdit = computed(() => hasPerm('eval:edit'))

const stats = ref({ total: 0, errors: 0, last24h: 0, avgDurationMs: 0, scenes: [] })
const list = ref([])
const loading = ref(false)
const route = useRoute()
const scene = ref(typeof route.query.scene === 'string' ? route.query.scene : '')
const limit = ref(50)

watch(
  () => [route.path, route.query.scene],
  ([path, v]) => {
    if (path !== '/observe') return
    const next = typeof v === 'string' ? v : ''
    if (next !== scene.value) {
      scene.value = next
      load()
    }
  },
)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)

const sceneOptions = [
  { value: '', label: '全部场景' },
  { value: 'AGENT_CHAT', label: '智能体对话' },
  { value: 'KB_QA', label: '知识库问答' },
  { value: 'WORKFLOW_RUN', label: '工作流运行' },
]

function sceneLabel(s) {
  return ({ AGENT_CHAT: '智能体', KB_QA: '知识库问答', WORKFLOW_RUN: '工作流' })[s] || s || '—'
}

function kindLabel(k) {
  return ({
    KB_SEARCH: '检索', ONT_RETRIEVE: '本体', LLM: '模型',
    TOOL: '工具', WORKFLOW_NODE: '节点', ROOT: '根',
  })[k] || k || '阶段'
}

function fmtTime(v) {
  if (!v) return '—'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v)
  return d.toLocaleString('zh-CN', { hour12: false })
}

function fmtDuration(ms) {
  if (ms == null) return '—'
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)} s` : `${ms} ms`
}

function pretty(json) {
  if (json == null || json === '') return '（无）'
  try {
    return JSON.stringify(typeof json === 'string' ? JSON.parse(json) : json, null, 2)
  } catch (e) {
    return String(json)
  }
}

const maxSpanEnd = computed(() => {
  const spans = detail.value?.spans || []
  if (!spans.length) return 1
  return Math.max(1, ...spans.map((s) => (s.startMs || 0) + (s.durationMs || 0)))
})

function spanStyle(s) {
  const left = ((s.startMs || 0) / maxSpanEnd.value) * 100
  const width = Math.max(0.6, ((s.durationMs || 0) / maxSpanEnd.value) * 100)
  return { left: `${left}%`, width: `${Math.min(100 - left, width)}%` }
}

async function load() {
  loading.value = true
  try {
    const [rows, s] = await Promise.all([
      listTraces({ limit: limit.value, ...(scene.value ? { scene: scene.value } : {}) }),
      getObserveStats(),
    ])
    list.value = rows || []
    stats.value = s || stats.value
  } finally {
    loading.value = false
  }
}

async function openDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await getTraceDetail(row.traceId)
  } finally {
    detailLoading.value = false
  }
}

async function doCleanup() {
  try {
    await ElMessageBox.confirm('将删除 30 天前的追踪记录（保留最近 30 天），确定继续？', '清理过期追踪', {
      type: 'warning', confirmButtonText: '清理', cancelButtonText: '取消',
    })
    const r = await cleanupTraces(30)
    ElMessage.success(`已清理 ${r.deleted} 条追踪`)
    await load()
  } catch (e) {
    if (e !== 'cancel' && e?.message) ElMessage.error(e.message)
  }
}

onMounted(load)
</script>

<template>
  <div class="observe-page">
    <section class="page-hero teal">
      <span class="page-hero-icon"><el-icon><View /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">运行追踪</div>
        <div class="page-hero-sub">
          每次智能体对话 / 知识库问答 / 工作流运行自动生成一条 trace，记录检索、本体、模型、工具与节点各阶段的耗时与状态；出问题可以直接定位到慢在哪一步。
        </div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ stats.total }}</b> 条追踪</span>
          <span class="page-chip"><b>{{ stats.last24h }}</b> 近 24 小时</span>
          <span class="page-chip red"><b>{{ stats.errors }}</b> 失败</span>
          <span class="page-chip green"><b>{{ fmtDuration(stats.avgDurationMs) }}</b> 平均耗时</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-select v-model="scene" style="width: 150px" @change="load">
          <el-option v-for="o in sceneOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button v-if="canEdit" :icon="Delete" @click="doCleanup">清理过期</el-button>
      </div>
    </section>

    <div class="card observe-card">
      <div class="card-head">
        <div>
          <div class="card-title" style="margin-bottom: 0">请求列表</div>
          <div class="observe-sub">点击任意一行查看阶段瀑布图与明细</div>
        </div>
        <div class="observe-limit">
          显示条数
          <el-select v-model="limit" style="width: 90px" @change="load">
            <el-option v-for="n in [20, 50, 100, 200]" :key="n" :label="n" :value="n" />
          </el-select>
        </div>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="还没有追踪记录" @row-click="openDetail" style="cursor: pointer">
        <el-table-column label="时间" width="160">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="场景 / 对象" width="150">
          <template #default="{ row }">
            <div class="ob-scene-line">
              <span class="ob-scene">{{ sceneLabel(row.scene) }}</span>
              <span v-if="row.refName" class="ob-scene-ref" :title="row.refName">{{ row.refName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="问题" min-width="260" show-overflow-tooltip>
          <template #default="{ row }">{{ row.question || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <span class="ob-status" :class="row.status === 'OK' ? 'ok' : 'err'">{{ row.status === 'OK' ? '成功' : '失败' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="阶段" width="80" align="right">
          <template #default="{ row }">{{ row.spanCount }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="100" align="right">
          <template #default="{ row }">{{ fmtDuration(row.durationMs) }}</template>
        </el-table-column>
        <el-table-column label="Tokens" width="130" align="right">
          <template #header>
            <el-tooltip content="输入 tokens（提示词）/ 输出 tokens（模型回答），两者为一次请求累计消耗" placement="top">
              <span class="ob-col-tip">Tokens<i class="ob-col-tip-q">?</i></span>
            </el-tooltip>
          </template>
          <template #default="{ row }">{{ row.promptTokens || 0 }} / {{ row.completionTokens || 0 }}</template>
        </el-table-column>
        <el-table-column label="用户" width="90" show-overflow-tooltip>
          <template #default="{ row }">{{ row.username || '—' }}</template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="detailVisible" size="62%" :with-header="false" class="ob-detail">
      <div v-loading="detailLoading" class="ob-detail-inner">
        <template v-if="detail">
          <div class="ob-detail-head">
            <div>
              <div class="card-title">追踪详情</div>
              <div class="ob-trace-id">{{ detail.run.traceId }}</div>
            </div>
            <el-button text :icon="Close" @click="detailVisible = false" />
          </div>

          <div class="ob-summary">
            <div><span>场景</span><b>{{ sceneLabel(detail.run.scene) }}</b></div>
            <div>
              <span>对象</span>
              <b>{{ detail.run.refName || '—' }}</b>
            </div>
            <div><span>状态</span><b :class="detail.run.status === 'OK' ? 'ok' : 'err'">{{ detail.run.status }}</b></div>
            <div><span>总耗时</span><b>{{ fmtDuration(detail.run.durationMs) }}</b></div>
            <div><span>阶段数</span><b>{{ (detail.spans || []).length }}</b></div>
            <div>
              <span>Tokens（输入/输出）</span><b>{{ detail.run.promptTokens || 0 }} / {{ detail.run.completionTokens || 0 }}</b>
            </div>
            <div><span>时间</span><b>{{ fmtTime(detail.run.createdAt) }}</b></div>
          </div>

          <div class="ob-block">
            <div class="ob-block-title">用户问题</div>
            <div class="ob-text">{{ detail.run.question || '—' }}</div>
          </div>
          <div v-if="detail.run.answerPreview" class="ob-block">
            <div class="ob-block-title">回答预览</div>
            <div class="ob-text">{{ detail.run.answerPreview }}</div>
          </div>
          <div v-if="detail.run.errorMsg" class="ob-error">{{ detail.run.errorMsg }}</div>

          <div class="ob-block">
            <div class="ob-block-title">阶段瀑布图</div>
            <div v-if="!(detail.spans || []).length" class="ob-empty">该请求没有记录阶段明细</div>
            <div v-else class="ob-waterfall">
              <div class="ob-ruler">
                <span>0 ms</span><span>{{ fmtDuration(Math.round(maxSpanEnd / 2)) }}</span><span>{{ fmtDuration(maxSpanEnd) }}</span>
              </div>
              <div v-for="s in detail.spans" :key="s.id" class="ob-wf-row">
                <div class="ob-wf-label">
                  <span class="ob-kind" :class="s.kind.toLowerCase()">{{ kindLabel(s.kind) }}</span>
                  <span class="ob-wf-name" :title="s.name">{{ s.name }}</span>
                </div>
                <div class="ob-wf-track">
                  <div class="ob-wf-bar" :class="[s.kind.toLowerCase(), s.status.toLowerCase()]" :style="spanStyle(s)">
                    <span>{{ fmtDuration(s.durationMs) }}</span>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div class="ob-block">
            <div class="ob-block-title">阶段明细</div>
            <el-collapse>
              <el-collapse-item v-for="s in detail.spans" :key="s.id" :name="s.id">
                <template #title>
                  <span class="ob-collapse-title">
                    <span class="ob-kind" :class="s.kind.toLowerCase()">{{ kindLabel(s.kind) }}</span>
                    {{ s.name }}
                    <span class="ob-collapse-time">+{{ s.startMs }} ms · {{ fmtDuration(s.durationMs) }}</span>
                    <span v-if="s.status === 'ERROR'" class="ob-status err">失败</span>
                  </span>
                </template>
                <pre class="ob-json">{{ pretty(s.detailJson) }}</pre>
                <div v-if="s.errorMsg" class="ob-error">{{ s.errorMsg }}</div>
              </el-collapse-item>
            </el-collapse>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.observe-card { margin-top: 16px; }
.observe-sub { font-size: 12px; color: var(--ink-500); margin-top: 4px; }
.observe-limit { display: flex; align-items: center; gap: 8px; font-size: 12px; color: var(--ink-500); }
.ob-scene { font-size: 12px; padding: 2px 8px; border-radius: 999px; background: #eef2ff; color: #4f46e5; }
.ob-scene-line { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; min-width: 0; }
.ob-scene-ref {
  font-size: 11px; color: var(--ink-500);
  max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.ob-status { font-size: 11px; padding: 2px 8px; border-radius: 999px; }
.ob-status.ok { background: #ecfdf5; color: #059669; }
.ob-status.err { background: #fef2f2; color: #dc2626; }
.ob-col-tip { display: inline-flex; align-items: center; gap: 3px; cursor: help; }
.ob-col-tip-q {
  display: inline-flex; align-items: center; justify-content: center;
  width: 13px; height: 13px; border-radius: 50%;
  background: var(--ink-400, #94a3b8); color: #fff;
  font-size: 9px; font-style: normal; line-height: 1;
}
.ob-detail-inner { padding: 4px 8px 32px; }
.ob-detail-head { display: flex; justify-content: space-between; align-items: flex-start; }
.ob-trace-id { font-family: ui-monospace, monospace; font-size: 11px; color: var(--ink-400); margin-top: 6px; }
.ob-summary { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 10px; margin: 18px 0; }
.ob-summary > div { background: var(--surface-soft, #f8fafc); border: 1px solid var(--line, #e8edf5); border-radius: 10px; padding: 10px 12px; }
.ob-summary span { display: block; font-size: 11px; color: var(--ink-500); }
.ob-summary b { display: block; font-size: 13px; margin-top: 4px; color: var(--ink-900); word-break: break-all; }
.ob-summary b.ok { color: #059669; }
.ob-summary b.err { color: #dc2626; }
.ob-block { margin-top: 20px; }
.ob-block-title { font-size: 13px; font-weight: 600; color: var(--ink-800); margin-bottom: 10px; }
.ob-text { font-size: 13px; line-height: 1.8; color: var(--ink-700); background: var(--surface-soft, #f8fafc); border-radius: 8px; padding: 10px 12px; white-space: pre-wrap; word-break: break-word; max-height: 180px; overflow: auto; }
.ob-error { margin-top: 8px; font-size: 12px; color: #dc2626; background: #fef2f2; border-radius: 8px; padding: 8px 10px; }
.ob-empty { font-size: 12px; color: var(--ink-400); }
.ob-waterfall { border: 1px solid var(--line, #e8edf5); border-radius: 10px; padding: 10px 12px; }
.ob-ruler { display: flex; justify-content: space-between; font-size: 10px; color: var(--ink-400); margin-bottom: 8px; padding-left: 150px; }
.ob-wf-row { display: flex; align-items: center; gap: 10px; min-height: 28px; }
.ob-wf-label { width: 140px; flex-shrink: 0; display: flex; align-items: center; gap: 6px; overflow: hidden; }
.ob-wf-name { font-size: 11px; color: var(--ink-700); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ob-wf-track { position: relative; flex: 1; height: 18px; background: var(--surface-soft, #f8fafc); border-radius: 4px; }
.ob-wf-bar { position: absolute; top: 2px; height: 14px; border-radius: 3px; display: flex; align-items: center; padding: 0 4px; min-width: 16px; background: #93c5fd; }
.ob-wf-bar.kb_search { background: #60a5fa; }
.ob-wf-bar.ont_retrieve { background: #a78bfa; }
.ob-wf-bar.llm { background: #34d399; }
.ob-wf-bar.tool { background: #fbbf24; }
.ob-wf-bar.workflow_node { background: #f472b6; }
.ob-wf-bar.error { background: #ef4444 !important; }
.ob-wf-bar span { font-size: 9px; color: #fff; white-space: nowrap; }
.ob-kind { font-size: 10px; padding: 1px 6px; border-radius: 4px; background: #eef2ff; color: #4f46e5; flex-shrink: 0; }
.ob-kind.kb_search { background: #eff6ff; color: #2563eb; }
.ob-kind.ont_retrieve { background: #f5f3ff; color: #7c3aed; }
.ob-kind.llm { background: #ecfdf5; color: #059669; }
.ob-kind.tool { background: #fffbeb; color: #d97706; }
.ob-kind.workflow_node { background: #fdf2f8; color: #db2777; }
.ob-collapse-title { display: inline-flex; align-items: center; gap: 8px; font-size: 12px; }
.ob-collapse-time { color: var(--ink-400); font-size: 11px; }
.ob-json { font-size: 11px; line-height: 1.6; background: var(--surface-soft, #f8fafc); border-radius: 8px; padding: 10px; overflow: auto; max-height: 220px; margin: 0; }
</style>
