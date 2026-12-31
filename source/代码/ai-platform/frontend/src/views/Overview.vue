<script setup>
defineOptions({ name: 'Overview' })
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getStats } from '../api/ontology'
import { listFeedback, getFeedbackStats } from '../api/feedback'
import { authState, hasPerm } from '../store/auth'

const router = useRouter()

const stats = ref({
  domains: 0,
  objectTypes: 0,
  relationTypes: 0,
  instances: 0,
  edges: 0,
  kbs: 0,
  kbDocuments: 0,
  kbChunks: 0,
  agents: 0,
  tools: 0,
  mcpServers: 0,
  workflows: 0,
  workflowRuns: 0,
  evalDatasets: 0,
  evalRuns: 0,
  feedbackUp: 0,
  feedbackDown: 0,
  feedbacks: 0,
  infra: {},
})

const scopeLabel = { ALL: '全部数据', ORG_AND_CHILD: '本组织及下级', ORG: '本组织', SELF: '仅本人' }

const greet = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '夜深了'
  if (h < 12) return '上午好'
  if (h < 14) return '中午好'
  if (h < 18) return '下午好'
  return '晚上好'
})
const displayName = computed(() => authState.user?.realName || authState.user?.username || '访客')

const infraItems = [
  { key: 'mysql', label: 'MySQL', desc: '元数据与业务库', icon: 'Monitor' },
  { key: 'neo4j', label: 'Neo4j', desc: '图存储', icon: 'Share' },
  { key: 'redis', label: 'Redis', desc: '缓存', icon: 'Lightning' },
]

const quickActions = computed(() =>
  [
    { label: '开始对话', icon: 'ChatDotRound', to: '/agent', perm: 'agent:view', primary: true },
    { label: '本体建模', icon: 'Share', to: '/ontology', perm: 'ontology:view' },
    { label: '知识库', icon: 'Collection', to: '/knowledge', perm: 'knowledge:view' },
    { label: '工作流编排', icon: 'Share', to: '/workflow', perm: 'workflow:view' },
    { label: '工具配置', icon: 'Tools', to: '/tool', perm: 'tool:view' },
    { label: '效果评测', icon: 'DataAnalysis', to: '/eval', perm: 'eval:view' },
  ].filter((a) => hasPerm(a.perm))
)

const groups = [
  {
    title: '本体资产',
    subtitle: '域 · 类型 · 实例与关系',
    icon: 'Share',
    accent: '#3b82f6',
    cards: [
      { key: 'domains', label: '本体域', sub: '领域空间', icon: 'Grid', color: '#3b82f6', soft: '#eff6ff', to: '/ontology/domains?focus=domains', perm: 'ontology:view' },
      { key: 'objectTypes', label: '对象类型', sub: '实体建模', icon: 'Box', color: '#8b5cf6', soft: '#f5f3ff', to: '/ontology/domains?focus=types', perm: 'ontology:view' },
      { key: 'relationTypes', label: '关系类型', sub: '关系约束', icon: 'Connection', color: '#06b6d4', soft: '#ecfeff', to: '/ontology/domains?focus=relations', perm: 'ontology:view' },
      { key: 'instances', label: '实例', sub: '本体数据', icon: 'Files', color: '#10b981', soft: '#ecfdf5', to: '/ontology/domains?focus=instances', perm: 'ontology:view' },
      { key: 'edges', label: '关系边', sub: '实体关联', icon: 'Link', color: '#f59e0b', soft: '#fffbeb', to: '/ontology/domains?focus=edges', perm: 'ontology:view' },
    ],
  },
  {
    title: '知识与智能',
    subtitle: '知识库 · 智能体 · 工具',
    icon: 'MagicStick',
    accent: '#8b5cf6',
    cards: [
      { key: 'kbs', label: '知识库', sub: '文档集合', icon: 'Collection', color: '#0ea5e9', soft: '#f0f9ff', to: '/knowledge', perm: 'knowledge:view' },
      { key: 'kbDocuments', label: '文档', sub: '已解析入库', icon: 'Document', color: '#6366f1', soft: '#eef2ff', to: '/knowledge', perm: 'knowledge:view' },
      { key: 'kbChunks', label: '切片', sub: '可检索片段', icon: 'Tickets', color: '#14b8a6', soft: '#f0fdfa', to: '/knowledge', perm: 'knowledge:view' },
      { key: 'agents', label: '智能体', sub: '对话助手', icon: 'ChatDotRound', color: '#ec4899', soft: '#fdf2f8', to: '/agent', perm: 'agent:view' },
      { key: 'tools', label: '工具', sub: '内置 / HTTP / MCP / 智能体', icon: 'Tools', color: '#f97316', soft: '#fff7ed', to: '/tool', perm: 'tool:view' },
    ],
  },
  {
    title: '编排与评测',
    subtitle: '工作流 · MCP · 评测 · 反馈',
    icon: 'Histogram',
    accent: '#0ea5e9',
    cards: [
      { key: 'workflows', label: '工作流', sub: 'DAG 编排', icon: 'Share', color: '#6366f1', soft: '#eef2ff', to: '/workflow', perm: 'workflow:view' },
      { key: 'workflowRuns', label: '工作流运行', sub: '持久化运行记录', icon: 'VideoPlay', color: '#0ea5e9', soft: '#f0f9ff', to: '/observe?scene=WORKFLOW_RUN', perm: 'observe:view' },
      { key: 'mcpServers', label: 'MCP 服务', sub: '远程工具同步', icon: 'Connection', color: '#14b8a6', soft: '#f0fdfa', to: '/tool?tab=mcp', perm: 'tool:view' },
      { key: 'evalDatasets', label: '评测集', sub: '效果评测', icon: 'DataAnalysis', color: '#8b5cf6', soft: '#f5f3ff', to: '/eval', perm: 'eval:view' },
      { key: 'evalRuns', label: '评测运行', sub: '批量执行', icon: 'TrendCharts', color: '#ec4899', soft: '#fdf2f8', to: '/eval', perm: 'eval:view' },
      { key: 'feedbacks', label: '用户反馈', sub: '点赞 / 点踩', icon: 'ChatLineRound', color: '#f97316', soft: '#fff7ed', action: 'feedback', perm: 'agent:view' },
    ],
  },
]

const roadmap = [
  { phase: 'M0', title: '本体管理', desc: '域 / 对象类型 / 关系类型 / 实例 / 边 + 图可视化 + SQL 映射同步', status: 'done' },
  { phase: 'M0.5', title: '组织权限', desc: '组织 / 用户 / 角色 / 权限点（RBAC）+ 数据范围 + 登录', status: 'done' },
  { phase: 'M1', title: '知识库 / RAG', desc: '结构感知切片、BM25 + 向量混合检索（本地向量服务）、流式 RAG 问答 + 引用校验', status: 'done' },
  { phase: 'M2', title: '智能体', desc: '知识库 + 本体联合召回 + 多轮会话 + SSE 流式对话 + 工具调用 + 引用/本体快照', status: 'done' },
  { phase: 'M3', title: '工具', desc: '内置 kb_search / ont_search + HTTP 工具 + 调用日志 + function calling（自动 / 人工引用）', status: 'done' },
  { phase: 'M4', title: '工作流编排', desc: 'Vue Flow DAG 画布（点击 / 拖拽添加节点）+ 发布/开放 API + 节点重试/条件分支/撤销重做 + 画布复制粘贴 + 工作流型智能体', status: 'done' },
  { phase: 'M5', title: '可观测', desc: '运行追踪（trace/span 瀑布时间线）+ 效果评测（评测集 / 批量运行 / 指标）', status: 'done' },
  { phase: 'M6', title: '人工审批 / HITL', desc: '审批节点异步暂停 + 断点续跑（含循环 / 并行子流程内审批）+ 按角色审批待办 + 通过/驳回（审批结果可作变量引用）', status: 'done' },
  { phase: 'M7', title: '本体治理', desc: '命名空间分层（域树 + 子树召回）+ 版本快照 + 图谱/实例/关系视图切换与专注模式 + 变更与发布审批流（diff / 审批角色 / 通过自动发布）', status: 'done' },
  { phase: 'M8', title: '编排增强', desc: '循环 / 并行容器节点（COUNT、FOR_EACH、CONDITION；2~4 分支 join / failMode / 超时；嵌套 2 层）+ 子画布下钻 + 运行明细递归树 + 容器内审批断点续跑 + 画布复制粘贴与拖拽添加', status: 'done' },
  { phase: 'M9', title: '智能化与生态', desc: 'MCP 原生协议、rerank 与 LLM-as-judge、查询改写 / 会话摘要、子工作流、智能体作为工具、回答反馈与人工标注', status: 'done' },
  { phase: 'M10', title: '提示词与插件生态', desc: '提示词模板 / 版本管理与 Skill 打包已上线（P4）；插件包与开放扩展（P5）规划中', status: 'doing' },
]

function canGo(card) {
  return !!(card && (card.to || card.action) && hasPerm(card.perm))
}

function go(card) {
  if (!card || (!card.to && !card.action)) return
  if (card.perm && !hasPerm(card.perm)) {
    ElMessage.warning(`暂无权限访问「${card.label}」`)
    return
  }
  if (card.action === 'feedback') {
    openFeedback()
    return
  }
  router.push(card.to)
}

// ===== 用户反馈明细抽屉 =====
const feedbackVisible = ref(false)
const feedbackLoading = ref(false)
const feedbackList = ref([])
const feedbackStats = ref({ up: 0, down: 0, total: 0, goodRate: null })
const feedbackScore = ref('all')
const feedbackBiz = ref('')

function fmtFeedbackTime(v) {
  if (!v) return '—'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v)
  return d.toLocaleString('zh-CN', { hour12: false })
}

function scoreText(score) {
  if (score === 1) return '👍 点赞'
  if (score === -1) return '👎 点踩'
  return '已撤销'
}

const feedbackRateText = computed(() => {
  const r = feedbackStats.value.goodRate
  if (r == null) return '暂无'
  return `${(Number(r) * 100).toFixed(0)}%`
})

async function loadFeedback() {
  feedbackLoading.value = true
  try {
    const params = { limit: 100 }
    if (feedbackScore.value !== 'all') params.score = Number(feedbackScore.value)
    if (feedbackBiz.value) params.bizType = feedbackBiz.value
    const [rows, st] = await Promise.all([
      listFeedback(params),
      getFeedbackStats(feedbackBiz.value || undefined),
    ])
    feedbackList.value = rows || []
    if (st) feedbackStats.value = st
  } catch (e) {
    // 静默：由拦截器提示
  } finally {
    feedbackLoading.value = false
  }
}

function openFeedback() {
  feedbackVisible.value = true
  feedbackScore.value = 'all'
  feedbackBiz.value = ''
  loadFeedback()
}

onMounted(async () => {
  try {
    const s = (await getStats()) || {}
    stats.value = {
      ...stats.value,
      ...s,
      feedbacks: (s.feedbackUp || 0) + (s.feedbackDown || 0),
    }
  } catch (e) {
    // 忽略，保留默认值
  }
})
</script>

<template>
  <div class="overview">
    <!-- Hero -->
    <section class="hero">
      <div class="hero-glow g1"></div>
      <div class="hero-glow g2"></div>
      <div class="hero-main">
        <div class="hero-eyebrow">
          <span class="hero-dot"></span>
          {{ greet }}，{{ displayName }}
        </div>
        <h1 class="hero-title">AI Platform 控制台</h1>
        <p class="hero-desc">
          本体 + 知识库 + 智能体 + 工具 + 工作流 + 评测的一体化平台：从元模型建模、文档检索，到多轮对话、function calling 与可视化编排。
        </p>
        <div class="hero-meta">
          <span class="meta-chip">
            <el-icon><OfficeBuilding /></el-icon>
            {{ authState.user?.orgName || '未分配组织' }}
          </span>
          <span class="meta-chip">
            <el-icon><UserFilled /></el-icon>
            {{ (authState.user?.roleNames || []).join(' / ') || '—' }}
          </span>
          <span class="meta-chip">
            <el-icon><Compass /></el-icon>
            {{ scopeLabel[authState.user?.dataScope] || authState.user?.dataScope || '—' }}
          </span>
          <span class="meta-chip">
            <el-icon><Key /></el-icon>
            {{ authState.user?.permissions?.length || 0 }} 个权限点
          </span>
        </div>
        <div class="hero-actions" v-if="quickActions.length">
          <button
            v-for="a in quickActions"
            :key="a.to"
            class="hero-btn"
            :class="{ primary: a.primary }"
            @click="router.push(a.to)"
          >
            <el-icon><component :is="a.icon" /></el-icon>
            <span>{{ a.label }}</span>
          </button>
        </div>
      </div>

      <div class="hero-side">
        <div class="infra-panel">
          <div class="infra-title">基础设施状态</div>
          <div class="infra-row" v-for="it in infraItems" :key="it.key">
            <span class="infra-icon"><el-icon><component :is="it.icon" /></el-icon></span>
            <div class="infra-text">
              <div class="infra-name">{{ it.label }}</div>
              <div class="infra-desc">{{ it.desc }}</div>
            </div>
            <span class="infra-state" :class="{ on: stats.infra?.[it.key] }">
              <i></i>{{ stats.infra?.[it.key] ? '正常' : '未连接' }}
            </span>
          </div>
        </div>
      </div>
    </section>

    <!-- 统计分组 -->
    <section v-for="g in groups" :key="g.title" class="group">
      <div class="group-head">
        <span class="group-icon" :style="{ background: g.accent + '18', color: g.accent }">
          <el-icon><component :is="g.icon" /></el-icon>
        </span>
        <div>
          <div class="group-title">{{ g.title }}</div>
          <div class="group-sub">{{ g.subtitle }}</div>
        </div>
      </div>
      <div class="stat-grid">
        <div
          v-for="c in g.cards"
          :key="c.key"
          class="stat-card"
          :class="{ clickable: canGo(c), locked: !canGo(c) }"
          :style="{ '--accent': c.color, '--soft': c.soft }"
          role="button"
          tabindex="0"
          @click="go(c)"
          @keydown.enter="go(c)"
          @keydown.space.prevent="go(c)"
        >
          <div class="stat-top">
            <span class="stat-icon"><el-icon><component :is="c.icon" /></el-icon></span>
            <span class="stat-arrow"><el-icon><ArrowRight /></el-icon></span>
          </div>
          <div class="stat-num">{{ stats[c.key] ?? 0 }}</div>
          <div class="stat-label">{{ c.label }}</div>
          <div class="stat-sub">{{ c.sub }}</div>
        </div>
      </div>
    </section>

    <!-- 升级路线 -->
    <section class="card roadmap-card">
      <div class="section-head">
        <div>
          <div class="card-title">升级路线</div>
          <div class="section-sub">按模块逐步累积演进，M0–M9 已上线</div>
        </div>
        <span class="section-badge">编排与评测已上线</span>
      </div>
      <div class="roadmap">
        <div v-for="r in roadmap" :key="r.phase" class="roadmap-item" :class="r.status">
          <div class="roadmap-head">
            <span class="rm-phase">{{ r.phase }}</span>
            <span class="rm-status" v-if="r.status === 'done'">已上线</span>
            <span class="rm-status doing" v-else-if="r.status === 'doing'">进行中</span>
            <span class="rm-status next" v-else-if="r.status === 'next'">下一步</span>
            <span class="rm-status todo" v-else>规划中</span>
          </div>
          <div class="rm-title">{{ r.title }}</div>
          <div class="rm-desc">{{ r.desc }}</div>
        </div>
      </div>
    </section>

    <!-- 用户反馈明细 -->
    <el-drawer v-model="feedbackVisible" size="820px" title="用户反馈">
      <div class="fb-drawer">
        <div class="fb-overview">
          <div class="fb-stat">
            <span class="fb-stat-label">点赞</span>
            <b class="fb-stat-num up">👍 {{ feedbackStats.up }}</b>
          </div>
          <div class="fb-stat">
            <span class="fb-stat-label">点踩</span>
            <b class="fb-stat-num down">👎 {{ feedbackStats.down }}</b>
          </div>
          <div class="fb-stat">
            <span class="fb-stat-label">好评率</span>
            <b class="fb-stat-num">{{ feedbackRateText }}</b>
          </div>
          <div class="fb-filters">
            <el-radio-group v-model="feedbackScore" size="small" @change="loadFeedback">
              <el-radio-button value="all">全部</el-radio-button>
              <el-radio-button value="1">👍 点赞</el-radio-button>
              <el-radio-button value="-1">👎 点踩</el-radio-button>
            </el-radio-group>
            <el-select v-model="feedbackBiz" size="small" style="width: 132px" @change="loadFeedback">
              <el-option label="全部来源" value="" />
              <el-option label="智能体对话" value="AGENT" />
              <el-option label="知识库问答" value="QA" />
            </el-select>
            <el-button size="small" :icon="Refresh" @click="loadFeedback">刷新</el-button>
          </div>
        </div>
        <el-table v-loading="feedbackLoading" :data="feedbackList" empty-text="暂无反馈">
          <el-table-column label="评价" width="96">
            <template #default="{ row }">
              <span class="fb-tag" :class="row.score === 1 ? 'up' : 'down'">{{ scoreText(row.score) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="问题" min-width="170" show-overflow-tooltip>
            <template #default="{ row }">{{ row.question || '—' }}</template>
          </el-table-column>
          <el-table-column label="用户备注" min-width="170" show-overflow-tooltip>
            <template #default="{ row }">{{ row.comment || '—' }}</template>
          </el-table-column>
          <el-table-column label="来源" width="104">
            <template #default="{ row }">{{ row.bizType === 'QA' ? '知识库问答' : '智能体对话' }}</template>
          </el-table-column>
          <el-table-column label="用户" width="86" show-overflow-tooltip>
            <template #default="{ row }">{{ row.username || '—' }}</template>
          </el-table-column>
          <el-table-column label="时间" width="150">
            <template #default="{ row }">{{ fmtFeedbackTime(row.updatedAt || row.createdAt) }}</template>
          </el-table-column>
        </el-table>
        <div class="fb-drawer-tip">仅展示有效的「点赞 / 点踩」记录（最近 100 条，可修改或撤销）；好评率 = 赞 /（赞 + 踩）。</div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.overview {
  display: flex;
  flex-direction: column;
  gap: 18px;
  max-width: 1400px;
  margin: 0 auto;
}

/* ===== Hero ===== */
.hero {
  position: relative;
  overflow: hidden;
  display: flex;
  align-items: stretch;
  justify-content: space-between;
  gap: 28px;
  padding: 28px 32px;
  border-radius: 18px;
  color: #fff;
  background: linear-gradient(135deg, #1e3a8a 0%, #3730a3 52%, #6d28d9 100%);
  box-shadow: 0 14px 34px rgba(49, 46, 129, 0.28);
}

.hero-glow {
  position: absolute;
  border-radius: 50%;
  pointer-events: none;
  filter: blur(2px);
}

.hero-glow.g1 {
  width: 320px;
  height: 320px;
  right: -80px;
  top: -140px;
  background: radial-gradient(circle, rgba(96, 165, 250, 0.55), transparent 68%);
}

.hero-glow.g2 {
  width: 280px;
  height: 280px;
  left: 34%;
  bottom: -170px;
  background: radial-gradient(circle, rgba(192, 132, 252, 0.42), transparent 68%);
}

.hero-main {
  position: relative;
  z-index: 1;
  min-width: 0;
  flex: 1;
}

.hero-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  padding: 4px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.14);
  color: #e0e7ff;
  letter-spacing: 0.3px;
}

.hero-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.9);
}

.hero-title {
  margin: 14px 0 0;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.5px;
  line-height: 1.25;
}

.hero-desc {
  margin: 10px 0 0;
  max-width: 640px;
  font-size: 13px;
  line-height: 1.7;
  color: rgba(224, 231, 255, 0.86);
}

.hero-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.meta-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 11px;
  border-radius: 8px;
  font-size: 12px;
  color: #e0e7ff;
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.14);
}

.meta-chip .el-icon {
  font-size: 13px;
  opacity: 0.85;
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 20px;
}

.hero-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 8px 16px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.24);
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.16s ease;
  backdrop-filter: blur(4px);
}

.hero-btn:hover {
  background: rgba(255, 255, 255, 0.22);
  transform: translateY(-1px);
}

.hero-btn.primary {
  background: #fff;
  color: #3730a3;
  border-color: #fff;
  font-weight: 600;
  box-shadow: 0 6px 16px rgba(15, 23, 42, 0.18);
}

.hero-btn.primary:hover {
  background: #eef2ff;
}

.hero-side {
  position: relative;
  z-index: 1;
  width: 280px;
  flex-shrink: 0;
  display: flex;
}

.infra-panel {
  width: 100%;
  padding: 14px 16px;
  border-radius: 14px;
  background: rgba(15, 23, 42, 0.22);
  border: 1px solid rgba(255, 255, 255, 0.16);
  backdrop-filter: blur(6px);
}

.infra-title {
  font-size: 12px;
  font-weight: 600;
  color: rgba(224, 231, 255, 0.82);
  letter-spacing: 0.4px;
  margin-bottom: 10px;
}

.infra-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 0;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
}

.infra-row:first-of-type {
  border-top: none;
  padding-top: 2px;
}

.infra-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.12);
  color: #dbeafe;
  font-size: 15px;
  flex-shrink: 0;
}

.infra-text {
  min-width: 0;
  flex: 1;
}

.infra-name {
  font-size: 13px;
  font-weight: 600;
  color: #fff;
  line-height: 1.25;
}

.infra-desc {
  font-size: 11px;
  color: rgba(203, 213, 225, 0.76);
  margin-top: 1px;
}

.infra-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: #cbd5e1;
  white-space: nowrap;
}

.infra-state i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #94a3b8;
}

.infra-state.on {
  color: #86efac;
}

.infra-state.on i {
  background: #4ade80;
  box-shadow: 0 0 6px rgba(74, 222, 128, 0.85);
}

/* ===== 统计分组 ===== */
.group-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.group-icon {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
}

.group-title {
  font-size: 14px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.3;
}

.group-sub {
  font-size: 11px;
  color: #94a3b8;
  margin-top: 1px;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 14px;
}

.stat-card {
  position: relative;
  overflow: hidden;
  padding: 16px 18px;
  border-radius: 14px;
  background: #fff;
  border: 1px solid #e8ecf3;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
  outline: none;
}

.stat-card::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  height: 3px;
  background: var(--accent);
  opacity: 0.85;
}

.stat-card::before {
  content: '';
  position: absolute;
  right: -28px;
  bottom: -34px;
  width: 110px;
  height: 110px;
  border-radius: 50%;
  background: var(--soft);
  opacity: 0.9;
  z-index: 0;
}

.stat-card.clickable {
  cursor: pointer;
}

.stat-card.clickable:hover,
.stat-card.clickable:focus-visible {
  transform: translateY(-3px);
  box-shadow: 0 12px 26px rgba(15, 23, 42, 0.1);
  border-color: var(--accent);
}

.stat-card.clickable:hover .stat-arrow {
  color: var(--accent);
  transform: translateX(2px);
}

.stat-card.locked {
  cursor: default;
}

.stat-card.locked .stat-arrow {
  opacity: 0.25;
}

.stat-top {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.stat-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
  color: var(--accent);
  background: var(--soft);
}

.stat-arrow {
  font-size: 14px;
  color: #cbd5e1;
  transition: all 0.18s ease;
}

.stat-num {
  position: relative;
  z-index: 1;
  margin-top: 12px;
  font-size: 28px;
  font-weight: 700;
  line-height: 1.1;
  color: #0f172a;
  font-variant-numeric: tabular-nums;
}

.stat-label {
  position: relative;
  z-index: 1;
  margin-top: 4px;
  font-size: 13px;
  font-weight: 600;
  color: #334155;
}

.stat-sub {
  position: relative;
  z-index: 1;
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
}

/* ===== 升级路线 ===== */
.roadmap-card {
  border-radius: 14px;
  padding: 20px 22px;
}

.section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.section-head .card-title {
  margin-bottom: 3px;
}

.section-sub {
  font-size: 12px;
  color: #94a3b8;
}

.section-badge {
  font-size: 11px;
  padding: 3px 10px;
  border-radius: 999px;
  background: #eef2ff;
  color: #4338ca;
  font-weight: 500;
  white-space: nowrap;
}

.roadmap {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 12px;
}

.roadmap-item {
  position: relative;
  padding: 14px 15px;
  border-radius: 12px;
  background: #f8fafc;
  border: 1px solid #e8ecf3;
  transition: all 0.16s ease;
}

.roadmap-item:hover {
  border-color: #cbd5e1;
  box-shadow: 0 6px 16px rgba(15, 23, 42, 0.06);
}

.roadmap-item.done {
  background: linear-gradient(160deg, #f0fdf9 0%, #ffffff 70%);
  border-color: #bbf7d0;
}

.roadmap-item.next {
  background: linear-gradient(160deg, #eff6ff 0%, #ffffff 70%);
  border-color: #bfdbfe;
}

.roadmap-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.rm-phase {
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.4px;
  color: #334155;
  padding: 2px 8px;
  border-radius: 6px;
  background: rgba(148, 163, 184, 0.16);
}

.roadmap-item.done .rm-phase {
  color: #047857;
  background: rgba(16, 185, 129, 0.14);
}

.roadmap-item.next .rm-phase {
  color: #1d4ed8;
  background: rgba(59, 130, 246, 0.14);
}

.roadmap-item.doing .rm-phase {
  color: #6d28d9;
  background: rgba(139, 92, 246, 0.14);
}

.rm-status {
  font-size: 11px;
  padding: 1px 8px;
  border-radius: 999px;
  background: #dcfce7;
  color: #15803d;
  font-weight: 500;
}

.rm-status.next {
  background: #dbeafe;
  color: #1d4ed8;
}

.rm-status.doing {
  background: #f3edff;
  color: #6d28d9;
}

.rm-status.todo {
  background: #f1f5f9;
  color: #94a3b8;
}

.rm-title {
  margin-top: 10px;
  font-size: 14px;
  font-weight: 600;
  color: #0f172a;
}

.rm-desc {
  margin-top: 6px;
  font-size: 12px;
  color: #64748b;
  line-height: 1.65;
  overflow-wrap: anywhere;
  word-break: break-word;
}

/* ===== 用户反馈抽屉 ===== */
.fb-drawer {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.fb-overview {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 18px;
  padding: 12px 14px;
  border-radius: 12px;
  background: #f8fafc;
  border: 1px solid #e8ecf3;
}

.fb-stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 72px;
}

.fb-stat-label {
  font-size: 11px;
  color: #94a3b8;
}

.fb-stat-num {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  font-variant-numeric: tabular-nums;
}

.fb-stat-num.up {
  color: #15803d;
}

.fb-stat-num.down {
  color: #dc2626;
}

.fb-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-left: auto;
}

.fb-tag {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.fb-tag.up {
  background: #dcfce7;
  color: #15803d;
}

.fb-tag.down {
  background: #fee2e2;
  color: #b91c1c;
}

.fb-drawer-tip {
  font-size: 12px;
  color: #94a3b8;
  line-height: 1.6;
}

@media (max-width: 980px) {
  .hero {
    flex-direction: column;
    padding: 24px;
  }
  .hero-side {
    width: 100%;
  }

  .infra-panel {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 4px 14px;
  }

  .infra-title {
    grid-column: 1 / -1;
  }

  .infra-row {
    border-top: none;
    padding: 4px 0;
  }
}
</style>
