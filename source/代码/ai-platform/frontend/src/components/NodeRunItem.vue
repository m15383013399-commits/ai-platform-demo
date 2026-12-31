<script setup>
import { computed } from 'vue'
import {
  ArrowDown, ArrowRight, VideoPlay, Collection, Share, Tools, Cpu, Operation, Stamp, Finished, Refresh, Grid,
} from '@element-plus/icons-vue'

const props = defineProps({
  nr: { type: Object, required: true },
  idx: { type: Number, default: 0 },
  prefix: { type: String, default: '' },
  depth: { type: Number, default: 0 },
  expanded: { type: Object, default: () => ({}) },
})
const emit = defineEmits(['toggle'])

const META = {
  start: { label: '开始', icon: VideoPlay, color: '#16a34a' },
  kb: { label: '知识库检索', icon: Collection, color: '#3b6cf6' },
  ont: { label: '本体检索', icon: Share, color: '#0891b2' },
  tool: { label: '工具', icon: Tools, color: '#ea580c' },
  llm: { label: '大模型', icon: Cpu, color: '#7c3aed' },
  condition: { label: '条件分支', icon: Operation, color: '#d97706' },
  approval: { label: '人工审批', icon: Stamp, color: '#db2777' },
  output: { label: '输出', icon: Finished, color: '#0f766e' },
  loop: { label: '循环', icon: Refresh, color: '#0284c7' },
  parallel: { label: '并行', icon: Grid, color: '#9333ea' },
  iteration: { label: '循环轮次', icon: Refresh, color: '#0ea5e9' },
  branch: { label: '并行分支', icon: Grid, color: '#a855f7' },
}

const key = computed(() => `${props.prefix}${props.nr.nodeId || ''}`)
const meta = computed(() => META[props.nr.type] || { label: props.nr.type || '节点', icon: Cpu, color: '#64748b' })
const isOpen = computed(() => !!props.expanded[key.value])
const typeLabel = computed(() => meta.value.label)
const statusText = computed(() => {
  const s = props.nr.status
  return s === 'SUCCESS' ? '成功' : s === 'ERROR' ? '失败' : s === 'WAITING' ? '待审批' : '跳过'
})
const hasChildren = computed(() => Array.isArray(props.nr.children) && props.nr.children.length > 0)
const childBadge = computed(() => {
  const nr = props.nr
  const n = Array.isArray(nr.children) ? nr.children.length : 0
  if (nr.status === 'WAITING') return ''
  if (nr.type === 'loop' || nr.iterations != null) {
    const it = nr.iterations != null ? nr.iterations : n
    return it ? `${it} 轮` : ''
  }
  if (nr.type === 'parallel') return n ? `${n} 分支` : ''
  return ''
})
const childTitle = computed(() => {
  const t = props.nr.type
  if (t === 'loop') return '各轮执行明细'
  if (t === 'parallel') return '各分支执行明细'
  if (t === 'iteration') return '本轮子节点明细'
  if (t === 'branch') return '分支子节点明细'
  return '子节点执行明细'
})

function onToggle() {
  emit('toggle', key.value)
}
</script>

<template>
  <div class="nr" :class="['st-' + nr.status, { 'nr-sub': depth > 0 }]">
    <div class="nr-head" @click="onToggle">
      <span class="nr-idx">{{ idx }}</span>
      <span class="nr-ic" :style="{ color: meta.color }" :title="typeLabel">
        <el-icon><component :is="meta.icon" /></el-icon>
      </span>
      <span class="nr-label" :title="nr.label || typeLabel">{{ nr.label || typeLabel }}</span>
      <span v-if="nr.label && nr.label !== typeLabel" class="nr-type">{{ typeLabel }}</span>
      <span class="nr-status">{{ statusText }}</span>
      <span
        v-if="nr.attempts && nr.attempts > 1"
        class="nr-attempts"
        :title="`共执行 ${nr.attempts} 次（含重试 ${nr.attempts - 1} 次）`"
      >重试 {{ nr.attempts - 1 }} 次</span>
      <span v-if="childBadge" class="nr-child-badge">{{ childBadge }}</span>
      <span class="nr-ms">{{ nr.durationMs ?? 0 }} ms</span>
      <el-icon class="nr-arrow">
        <ArrowDown v-if="isOpen" />
        <ArrowRight v-else />
      </el-icon>
    </div>
    <div v-if="nr.summary" class="nr-sum" :title="nr.summary">{{ nr.summary }}</div>
    <div v-if="isOpen" class="nr-body">
      <div v-if="nr.error" class="nr-err">{{ nr.error }}</div>
      <pre class="nr-out">{{ nr.outputText || (hasChildren ? '（无汇总输出文本）' : '（无输出文本）') }}</pre>
      <div v-if="hasChildren" class="nr-children">
        <div class="nr-children-title">{{ childTitle }}（{{ nr.children.length }}）</div>
        <NodeRunItem
          v-for="(c, i) in nr.children"
          :key="i"
          :nr="c"
          :idx="i + 1"
          :prefix="key + '/'"
          :depth="depth + 1"
          :expanded="expanded"
          @toggle="(k) => emit('toggle', k)"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.nr {
  border: 1px solid var(--line-soft);
  border-radius: 10px;
  background: #fff;
  overflow: hidden;
  min-width: 0;
  flex: 0 0 auto;
  transition: box-shadow 0.15s ease;
}

.nr:hover {
  box-shadow: 0 2px 10px rgba(59, 108, 246, 0.08);
}

.nr.st-SKIPPED {
  background: #fbfcfe;
}

.nr.st-SKIPPED .nr-head,
.nr.st-SKIPPED .nr-sum {
  opacity: 0.72;
}

.nr.st-ERROR {
  border-color: #f3c6c6;
}

.nr.nr-sub {
  border-radius: 8px;
}

.nr-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 12px;
  cursor: pointer;
  font-size: 13px;
  color: var(--ink-700);
  min-width: 0;
}

.nr-sub .nr-head {
  padding: 7px 10px;
  font-size: 12px;
}

.nr-head:hover {
  background: #f7f9fd;
}

.nr-idx {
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

.nr-ic {
  font-size: 15px;
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
}

.nr-label {
  font-weight: 600;
  color: var(--ink-900);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 220px;
}

.nr-type {
  font-size: 11px;
  color: var(--ink-500);
  border: 1px solid var(--line-soft);
  border-radius: 4px;
  padding: 0 5px;
  line-height: 16px;
  flex-shrink: 0;
}

.nr-status {
  font-size: 11px;
  padding: 1px 8px;
  border-radius: 999px;
  flex-shrink: 0;
  line-height: 1.6;
}

.nr.st-SUCCESS .nr-status {
  background: #e8f8ee;
  color: #16a34a;
}

.nr.st-ERROR .nr-status {
  background: #fdecec;
  color: #dc2626;
}

.nr.st-SKIPPED .nr-status {
  background: #f1f5f9;
  color: #64748b;
}

.nr.st-WAITING {
  border-color: #f5d9a8;
}

.nr.st-WAITING .nr-status {
  background: #fff7e6;
  color: #b45309;
}

.nr-attempts {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 999px;
  background: #fff7e6;
  color: #b45309;
  flex-shrink: 0;
  white-space: nowrap;
}

.nr-child-badge {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 999px;
  background: #eef2ff;
  color: #4338ca;
  flex-shrink: 0;
  white-space: nowrap;
}

.nr-ms {
  margin-left: auto;
  font-size: 11px;
  color: var(--ink-400);
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
}

.nr-arrow {
  color: var(--ink-400);
  font-size: 13px;
  flex-shrink: 0;
}

.nr-sum {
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

.nr-sub .nr-sum {
  padding: 0 10px 6px 36px;
  font-size: 11px;
}

.nr-body {
  border-top: 1px dashed var(--line-soft);
  padding: 10px 12px 12px 40px;
  background: #fbfcfe;
  min-width: 0;
}

.nr-sub .nr-body {
  padding: 8px 10px 10px 36px;
}

.nr-err {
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

.nr-out {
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
  max-height: 240px;
  overflow-y: auto;
  font-family: var(--font-sans);
}

.nr-sub .nr-out {
  padding: 8px 10px;
  font-size: 11px;
  max-height: 180px;
}

.nr-children {
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  border-left: 2px solid #dbe4f5;
  padding-left: 8px;
  min-width: 0;
}

.nr-children-title {
  font-size: 11px;
  font-weight: 600;
  color: var(--ink-500);
  letter-spacing: 0.2px;
}
</style>
