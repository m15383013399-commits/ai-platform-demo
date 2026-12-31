<script setup>
import { computed, provide, ref, shallowRef } from 'vue'
import EvidenceGraph from '../ontologyPoc/EvidenceGraph.vue'
import { shortKey, summarize } from './review.js'

const props = defineProps({ batch: Object, initial: Object })
defineEmits(['close'])
// 证据模式只使用快照节点与边，历史图不引用当前本体。
provide('ontologyPoc', { model: shallowRef(null) })
const detail = shallowRef(props.initial)
const summary = computed(() => summarize(props.batch))
const filter = ref(summary.value.hits.length ? '命中' : '全部')
const list = computed(() => summary.value.rows.filter(({ check }) =>
  filter.value === '全部' || check.state === filter.value))
const states = computed(() => ['全部', ...new Set(summary.value.rows.map(row => row.check.state))])
const sources = check => check.keys.map(shortKey).join('、')
</script>

<template>
  <aside class="card results" aria-label="检查成果">
    <header>
      <el-button v-if="detail" link @click="detail = null"><el-icon><ArrowLeft /></el-icon>明细</el-button>
      <b>{{ detail ? shortKey(detail.check.key) + ' 证据' : '检查明细' }}</b>
      <el-button link @click="$emit('close')"><el-icon><Fold /></el-icon>收起</el-button>
    </header>
    <section :key="detail ? detail.group.id + '/' + detail.check.key : 'list'">
      <div class="muted">第 {{ batch.no }} 批 · {{ batch.name }} v{{ batch.v }} · {{ batch.scope.entries.length }} 笔</div>
      <template v-if="detail">
        <h3>{{ detail.group.name }} v{{ detail.group.v }} · {{ detail.check.state }}</h3>
        <p>{{ detail.check.key }}　{{ detail.check.summary }}</p>
        <p>{{ detail.check.reason }}</p>
        <EvidenceGraph v-if="detail.check.evidence.length" :evidence="detail.check.evidence" />
        <p v-else>缺少可展示的单据路径。</p>
      </template>
      <template v-else>
        <div class="filters">
          <button v-for="state in states" :key="state" :class="{ chosen: filter === state }" @click="filter = state">
            {{ state }} {{ state === '全部' ? summary.rows.length : summary.rows.filter(r => r.check.state === state).length }}
          </button>
        </div>
        <button v-for="row in list" :key="row.group.id + '/' + row.check.key" class="line" @click="detail = row">
          <span class="muted">{{ row.group.name }} v{{ row.group.v }} · {{ row.check.state }}</span>
          <b>{{ shortKey(row.check.key) }}　{{ shortKey(row.check.summary) }}</b>
          <span v-if="row.check.metrics">累计 {{ row.check.metrics.total }} / 上限 {{ row.check.metrics.limit }} 万元 · {{ sources(row.check) }}</span>
          <span v-else>{{ row.check.reason }}</span>
          <el-icon><ArrowRight /></el-icon>
        </button>
        <h3>规则覆盖</h3>
        <p v-for="group in batch.groups" :key="group.id">
          {{ group.name }} v{{ group.v }} · {{ group.required ? '必查' : '选查' }}<br>
          <span class="muted">来源 {{ group.sources.actual.length }}/{{ group.sources.expected.length }} {{ group.sources.ok ? '相符' : '待核实' }}　归集键 {{ group.coverage.actual.length }}/{{ group.coverage.expected.length }} {{ group.coverage.ok ? '相符' : '待核实' }}</span>
          <template v-for="check in [group.sources, group.coverage]">
            <span v-if="check.missing.length"> 缺少 {{ check.missing.join('、') }}</span>
            <span v-if="check.extra.length"> 多出 {{ check.extra.join('、') }}</span>
            <span v-if="check.duplicates.length"> 重复 {{ check.duplicates.join('、') }}</span>
          </template>
        </p>
      </template>
    </section>
  </aside>
</template>

<style scoped>
.results { display:flex; flex-direction:column; padding:0; overflow:hidden; min-width:0; container-type:inline-size; }
header { display:flex; gap:10px; align-items:center; min-height:62px; padding:0 18px; border-bottom:1px solid var(--line); }
header b { font-size:15px; flex:1; }
header .el-icon { margin-right:4px; }
section { overflow:auto; padding:16px 18px; overflow-wrap:anywhere; }
h3 { color:var(--ink-900); margin:12px 0 6px; }
p { margin:4px 0 10px; }
.muted { color:var(--ink-500); font-size:12px; }
.filters { display:flex; gap:5px; flex-wrap:wrap; margin:12px 0 6px; }
button:not(.el-button) { background:none; font:inherit; color:inherit; border:0; cursor:pointer; }
.filters button { padding:4px 9px; border-radius:6px; }
.filters .chosen, button:not(.el-button):hover { color:var(--brand-deep); background:#edf3ff; }
button.line { display:grid; position:relative; width:100%; padding:12px 24px 12px 4px; text-align:left; gap:3px; border-bottom:1px solid var(--line); }
.line b { color:var(--ink-900); font-size:14px; }
.line .el-icon { position:absolute; right:6px; top:45%; }
@container (max-width:446px) {
  .results :deep(.figure) { height:360px; }
}
@container graph (max-width:410px) {
  .results :deep(.g3d-ctrl) {
    flex-direction:row;
    top:auto;
    bottom:2px;
    right:50%;
    transform:translateX(50%);
    padding:1px 5px;
  }
}
</style>
