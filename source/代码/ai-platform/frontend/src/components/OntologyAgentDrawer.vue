<script setup>
import { ref, computed, watch, nextTick, onBeforeUnmount } from 'vue'
import { ChatDotRound, Promotion, VideoPause, RefreshRight, CircleCheck } from '@element-plus/icons-vue'
import { agentChatStream } from '../api/agent'

/**
 * 图谱 → 智能体解读抽屉：
 * 以图谱中选中的实例为种子（domainId + instanceId）发起对「异常解读助手」的只读对话，
 * 每轮请求都带 seed，后端按种子邻域做确定性召回；支持流式输出、停止与错误重试。
 * 异常实例的解读完成后可「采纳为修复建议」→ 交由父组件生成数据修复变更草稿。
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  seed: { type: Object, default: null },
  /** 批量种子（异常列表）：长度 > 1 时进入聚合解读模式，与 seed 二选一 */
  seeds: { type: Array, default: () => [] },
  agent: { type: Object, default: null },
  /** 是否显示「采纳为修复建议」（需要本体编辑权限；批量模式不显示） */
  canAdopt: { type: Boolean, default: false },
})
const emit = defineEmits(['update:modelValue', 'adopt'])

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v),
})

const messages = ref([])
const input = ref('')
const sending = ref(false)
const convId = ref(null)
const listRef = ref(null)
let abortCtrl = null
let runId = 0

const seed = computed(() => props.seed || {})
const batchSeeds = computed(() => props.seeds || [])
const isBatch = computed(() => batchSeeds.value.length > 1)
const hasSeed = computed(() => isBatch.value || !!seed.value.instanceId)
const isAnomaly = computed(() => {
  const s = seed.value
  return String(s.typeCode || '').toUpperCase() === 'ANOMALY' || s.typeName === '异常'
})
const seedDesc = computed(() => seed.value.props?.['异常描述'] || '')
const seedMeta = computed(() => {
  const p = seed.value.props || {}
  if (!isAnomaly.value) return ''
  const parts = []
  if (p['严重程度']) parts.push('严重程度 ' + p['严重程度'])
  if (p['实测值'] != null && p['实测值'] !== '') parts.push('实测值 ' + p['实测值'])
  if (p['阈值']) parts.push('阈值 ' + p['阈值'])
  return parts.join(' · ')
})

function scrollBottom() {
  nextTick(() => {
    const el = listRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

function firstQuestion() {
  if (isBatch.value) {
    return `请对以下 ${batchSeeds.value.length} 条本体异常做聚合解读：逐条说明判定规则与实测值，再归纳共性原因、按规则或制度分组、涉及合同与相对方，最后给出处理优先级与建议。`
  }
  if (isAnomaly.value) {
    return '请解读这条异常：它是被哪条规则判定的、实测值与阈值差多少、依据了哪条制度和哪个条款，涉及哪些合同与相对方，以及可能的原因和处理建议。'
  }
  return `请结合图谱上下文介绍这个${seed.value.typeName || '实例'}：关键属性、与周边实体的关系，以及值得关注的问题。`
}

function abortCurrent() {
  runId++
  if (abortCtrl) {
    try {
      abortCtrl.abort()
    } catch (e) {
      // ignore
    }
    abortCtrl = null
  }
}

function startNew() {
  abortCurrent()
  convId.value = null
  messages.value = []
  input.value = ''
  sending.value = false
  if (!props.agent || !hasSeed.value) return
  nextTick(() => send(firstQuestion()))
}

async function send(text) {
  const q = (text != null ? String(text) : input.value).trim()
  if (!q || sending.value || !props.agent || !hasSeed.value) return
  if (text == null) input.value = ''
  const rid = ++runId
  const now = Date.now()
  messages.value.push({ id: 'u-' + now, role: 'user', content: q })
  messages.value.push({
    id: 'a-' + now,
    role: 'assistant',
    content: '',
    status: '正在连接…',
    streaming: true,
    error: '',
    stopped: false,
  })
  const cur = messages.value[messages.value.length - 1]
  sending.value = true
  const ctrl = new AbortController()
  abortCtrl = ctrl
  scrollBottom()
  try {
    await agentChatStream(
      {
        agentId: props.agent.id,
        conversationId: convId.value || undefined,
        question: q,
        ...(isBatch.value
          ? {
              seeds: batchSeeds.value.map((s) => ({
                domainId: s.domainId,
                instanceId: s.instanceId,
                scene: 'ANOMALY',
              })),
            }
          : {
              seed: {
                domainId: seed.value.domainId,
                instanceId: seed.value.instanceId,
                scene: isAnomaly.value ? 'ANOMALY' : 'INSTANCE',
              },
            }),
      },
      {
        meta: (d) => {
          if (d?.conversationId) convId.value = d.conversationId
        },
        status: (d) => {
          if (rid === runId) cur.status = d?.text || ''
        },
        delta: (d) => {
          if (!d?.content || rid !== runId) return
          cur.content += d.content
          if (cur.status) cur.status = ''
          scrollBottom()
        },
        done: (vo) => {
          if (!vo || rid !== runId) return
          if (vo.answer != null) cur.content = vo.answer
          cur.modelName = vo.modelName || ''
          cur.model = vo.model || ''
          cur.promptTokens = vo.promptTokens
          cur.completionTokens = vo.completionTokens
          cur.ontInstances = (vo.ontInstances || []).length
          cur.ontEdges = (vo.ontEdges || []).length
          if (vo.conversationId) {
            convId.value = vo.conversationId
            cur.answerConvId = vo.conversationId
          }
        },
      },
      { signal: ctrl.signal },
    )
  } catch (e) {
    if (rid !== runId) return
    if (ctrl.signal.aborted) {
      cur.stopped = true
      if (!cur.content) cur.content = '已停止生成。'
    } else {
      cur.error = e?.message || '解读失败，请稍后重试'
      cur.status = ''
    }
  } finally {
    if (rid === runId) {
      cur.streaming = false
      cur.status = ''
      sending.value = false
      abortCtrl = null
      scrollBottom()
    }
  }
}

function stop() {
  if (abortCtrl) abortCtrl.abort()
}

function retry(m) {
  if (sending.value) return
  const idx = messages.value.indexOf(m)
  if (idx < 0) return
  const prev = [...messages.value].slice(0, idx).reverse().find((x) => x.role === 'user')
  if (!prev) return
  const q = prev.content
  messages.value.splice(idx, 1)
  const qi = messages.value.indexOf(prev)
  if (qi >= 0) messages.value.splice(qi, 1)
  convId.value = null
  send(q)
}

function onKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    send()
  }
}

/** 采纳某条解读回答为修复建议：由父组件打开「采纳对话框」生成变更草稿 */
function adopt(m) {
  if (!canAdoptMessage(m)) return
  m.adopted = true
  emit('adopt', {
    answer: m.content || '',
    conversationId: m.answerConvId || convId.value || null,
    agent: props.agent,
    seed: props.seed,
  })
}

function canAdoptMessage(m) {
  return (
    props.canAdopt &&
    !isBatch.value &&
    isAnomaly.value &&
    m.role === 'assistant' &&
    !m.streaming &&
    !m.error &&
    !!String(m.content || '').trim()
  )
}

watch(
  () => [props.modelValue, props.seed?.instanceId, props.seeds?.length, props.agent?.id],
  () => {
    if (props.modelValue && props.agent && hasSeed.value) {
      startNew()
    } else if (!props.modelValue) {
      abortCurrent()
      sending.value = false
    }
  },
)

onBeforeUnmount(() => {
  abortCurrent()
})
</script>

<template>
  <el-drawer
    v-model="visible"
    :size="440"
    :append-to-body="true"
    :close-on-click-modal="true"
    class="oa-drawer"
  >
    <template #header>
      <div class="oa-head">
        <span class="oa-head-icon"><el-icon><ChatDotRound /></el-icon></span>
        <div class="oa-head-text">
          <div class="oa-head-title">智能体解读</div>
          <div class="oa-head-sub">{{ agent?.name || '异常解读助手' }} · {{ isBatch ? '批量聚合解读 · 只读' : '只读' }}</div>
        </div>
      </div>
    </template>

    <div class="oa-body">
      <div class="oa-seed" :class="{ anomaly: isAnomaly || isBatch }">
        <template v-if="isBatch">
          <div class="oa-seed-line">
            <span class="oa-seed-tag">批量异常 {{ batchSeeds.length }}</span>
            <span class="oa-seed-name">聚合解读</span>
          </div>
          <div class="oa-seed-list">
            <span v-for="s in batchSeeds.slice(0, 6)" :key="s.instanceId" class="oa-seed-chip" :title="s.name">{{ s.name }}</span>
            <span v-if="batchSeeds.length > 6" class="oa-seed-chip more">等 {{ batchSeeds.length }} 条</span>
          </div>
          <div class="oa-seed-note">已带入全部异常及其合并邻域作为回答依据（只读，不修改图谱）</div>
        </template>
        <template v-else>
          <div class="oa-seed-line">
            <span class="oa-seed-tag">{{ isAnomaly ? '异常' : seed.typeName || '实例' }}</span>
            <span class="oa-seed-name" :title="seed.name">{{ seed.name }}</span>
          </div>
          <div v-if="seedDesc" class="oa-seed-desc">{{ seedDesc }}</div>
          <div v-if="seedMeta" class="oa-seed-meta">{{ seedMeta }}</div>
          <div class="oa-seed-note">已带入该实例及其图谱邻域（关联实体与关系）作为回答依据</div>
        </template>
      </div>

      <div ref="listRef" class="oa-msgs">
        <div v-for="m in messages" :key="m.id" class="oa-msg" :class="m.role">
          <div class="oa-bubble" :class="{ streaming: m.streaming, error: !!m.error }">
            <template v-if="m.role === 'user'">{{ m.content }}</template>
            <template v-else>
              <div v-if="m.streaming && !m.content" class="oa-status">
                <span class="oa-dot"></span>{{ m.status || '正在思考…' }}
              </div>
              <template v-else>
                <div v-if="m.content" class="oa-text">{{ m.content }}<span v-if="m.streaming" class="oa-cursor"></span></div>
                <div v-if="m.streaming && m.status" class="oa-status sub"><span class="oa-dot"></span>{{ m.status }}</div>
                <div v-if="m.error" class="oa-err">
                  <span>{{ m.error }}</span>
                  <el-button link type="primary" size="small" :icon="RefreshRight" @click="retry(m)">重试</el-button>
                </div>
                <div v-if="!m.streaming && m.content && !m.error" class="oa-meta">
                  <span v-if="m.ontInstances != null">图谱依据：{{ m.ontInstances }} 个实体 · {{ m.ontEdges || 0 }} 条关系</span>
                  <span v-if="m.modelName">模型：{{ m.modelName }}</span>
                  <span v-if="m.promptTokens != null">tokens {{ m.promptTokens }} / {{ m.completionTokens ?? 0 }}</span>
                </div>
                <div v-if="canAdoptMessage(m)" class="oa-adopt">
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :icon="CircleCheck"
                    @click="adopt(m)"
                  >采纳为修复建议</el-button>
                  <span class="oa-adopt-tip">
                    {{ m.adopted ? '已生成变更草稿，可在「变更与发布」中继续处理' : '生成数据修复变更草稿，审批通过后生效' }}
                  </span>
                </div>
              </template>
            </template>
          </div>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="oa-foot">
        <el-input
          v-model="input"
          type="textarea"
          :autosize="{ minRows: 2, maxRows: 5 }"
          resize="none"
          maxlength="2000"
          :disabled="sending"
          placeholder="继续追问，Enter 发送，Shift + Enter 换行"
          @keydown="onKeydown"
        />
        <div class="oa-foot-row">
          <span class="oa-tip">只读解读，不会修改图谱；修正请走「变更与发布」审批</span>
          <div class="oa-foot-btns">
            <el-button v-if="sending" size="small" :icon="VideoPause" @click="stop">停止</el-button>
            <el-button v-else size="small" type="primary" :icon="Promotion" :disabled="!input.trim()" @click="send()">
              发送
            </el-button>
          </div>
        </div>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.oa-drawer :deep(.el-drawer__header) {
  margin-bottom: 0;
  padding: 16px 18px 12px;
  border-bottom: 1px solid #eef2f7;
}
.oa-drawer :deep(.el-drawer__body) {
  padding: 0;
  overflow: hidden;
}
.oa-drawer :deep(.el-drawer__footer) {
  padding: 12px 16px 14px;
  border-top: 1px solid #eef2f7;
}

.oa-head {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.oa-head-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #3b6cf6, #6d8dff);
  color: #fff;
  font-size: 17px;
  flex-shrink: 0;
}
.oa-head-text {
  min-width: 0;
}
.oa-head-title {
  font-size: 15px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.3;
}
.oa-head-sub {
  font-size: 12px;
  color: #64748b;
  margin-top: 2px;
}

.oa-body {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #f8fafc;
}

.oa-seed {
  margin: 12px 14px 0;
  padding: 10px 12px;
  border-radius: 12px;
  background: #eef2ff;
  border: 1px solid #dfe6ff;
  flex-shrink: 0;
}
.oa-seed.anomaly {
  background: #fef2f2;
  border-color: #fde2e2;
}
.oa-seed-line {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.oa-seed-tag {
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: #dfe6ff;
  color: #3451b2;
}
.oa-seed.anomaly .oa-seed-tag {
  background: #fde2e2;
  color: #b42318;
}
.oa-seed-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.oa-seed-desc {
  margin-top: 6px;
  font-size: 12px;
  color: #334155;
  line-height: 1.55;
}
.oa-seed-meta {
  margin-top: 4px;
  font-size: 12px;
  color: #b42318;
  font-weight: 500;
}
.oa-seed-note {
  margin-top: 5px;
  font-size: 11px;
  color: #64748b;
}
.oa-seed-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 7px;
}
.oa-seed-chip {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 11px;
  line-height: 18px;
  padding: 0 7px;
  border-radius: 999px;
  background: #fff;
  border: 1px solid #fde2e2;
  color: #b42318;
}
.oa-seed-chip.more {
  color: #64748b;
  border-color: #e2e8f0;
}

.oa-msgs {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.oa-msg {
  display: flex;
}
.oa-msg.user {
  justify-content: flex-end;
}
.oa-bubble {
  max-width: 88%;
  padding: 10px 12px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.65;
  word-break: break-word;
  background: #fff;
  color: #0f172a;
  border: 1px solid #e8ecf3;
}
.oa-msg.user .oa-bubble {
  background: #3b6cf6;
  border-color: #3b6cf6;
  color: #fff;
  border-top-right-radius: 4px;
}
.oa-msg.assistant .oa-bubble {
  border-top-left-radius: 4px;
}
.oa-bubble.error {
  border-color: #fecaca;
  background: #fff7f7;
}
.oa-text {
  white-space: pre-wrap;
}
.oa-cursor {
  display: inline-block;
  width: 2px;
  height: 13px;
  margin-left: 2px;
  vertical-align: -2px;
  background: #3b6cf6;
  animation: oa-blink 1s steps(2, start) infinite;
}
@keyframes oa-blink {
  to {
    visibility: hidden;
  }
}
.oa-status {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #64748b;
  font-size: 12px;
}
.oa-status.sub {
  margin-top: 6px;
}
.oa-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #3b6cf6;
  animation: oa-pulse 1.2s ease-in-out infinite;
  flex-shrink: 0;
}
@keyframes oa-pulse {
  0%,
  100% {
    opacity: 0.35;
  }
  50% {
    opacity: 1;
  }
}
.oa-err {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  color: #b42318;
  font-size: 12px;
}
.oa-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  margin-top: 8px;
  padding-top: 7px;
  border-top: 1px dashed #eef2f7;
  font-size: 11px;
  color: #94a3b8;
}

.oa-adopt {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #eef2f7;
}
.oa-adopt-tip {
  font-size: 11px;
  color: #94a3b8;
}

.oa-foot {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.oa-foot-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.oa-tip {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.4;
}
.oa-foot-btns {
  flex-shrink: 0;
}
</style>
