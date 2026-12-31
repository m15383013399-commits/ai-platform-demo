<script setup>
import { computed } from 'vue'
import { shortKey, summarize } from './review.js'
import { format } from '../ontologyPoc/model.js'

const props = defineProps({ batch: Object })
defineEmits(['open'])
const summary = computed(() => summarize(props.batch))
const cumulative = computed(() => summary.value.hits.filter(row => row.check.metrics))
const overlap = computed(() => {
  const keys = cumulative.value.flatMap(row => row.check.keys)
  return new Set(keys).size < keys.length
})
const counts = list => list.map(item => item.status + ' ' + item.keys.length + ' 笔').join('、')
const keys = list => list.map(shortKey).join('、')
function relatedContracts(check) {
  return summary.value.rows.filter(row => row.group.area === '合同上限' && row.check.state === '一致' &&
    row.check.metrics && check.keys.some(key => row.check.keys.includes(key)))
}
function stateFor(group, key) {
  return group.checks.find(item => item.keys.includes(key))?.state || '未归集'
}
</script>

<template>
  <article class="conclusion">
    <div class="meta">第 {{ batch.no }} 批 · {{ batch.name }} v{{ batch.v }} · {{ batch.skill.name }} v{{ batch.skill.version }}</div>
    <h3 v-if="summary.hits.length">发现 <strong>{{ summary.hits.length }} 项命中</strong>，关联 {{ summary.involved.size }} 笔{{ summary.involved.size > 1 ? '不同' : '' }}结算单</h3>
    <h3 v-else-if="summary.issues.length">暂未发现命中，仍有项目待核实</h3>
    <h3 v-else>{{ batch.scope.entries.length ? '本次检查未发现命中' : '所选范围内没有可检查的结算单' }}</h3>
    <p>纳入{{ counts(batch.scope.selected) || '0 笔' }}<template v-if="summary.extra.length">，共 {{ batch.scope.entries.length }} 笔</template>。<template v-if="batch.scope.excluded.length">{{ counts(batch.scope.excluded) }}未纳入。</template>
      <template v-if="batch.scope.from || batch.scope.until">{{ batch.scope.from || '起始不限' }} 至 {{ batch.scope.until || '截止不限' }}。</template>
      执行 {{ batch.groups.length }} 条规则，{{ summary.incomplete.length ? '覆盖待核实' : '逐条核对了来源与归集键，均相符' }}。</p>
    <ul v-if="summary.hits.length">
      <li v-for="{group, check} in summary.hits" :key="group.id + '/' + check.key">
        <b>{{ shortKey(check.key) }}</b>
        <template v-if="group.area === '归属'"> 合同归属冲突，{{ shortKey(check.summary) }}。请核对登记与订单依据。</template>
        <template v-else-if="check.metrics">
          {{ group.title }}累计 {{ format(check.metrics.total) }} 万元，超上限 <strong>{{ format(check.metrics.difference) }} 万元</strong>（{{ keys(check.keys) }}）<template v-if="group.area === '订单上限'"><template v-for="row in relatedContracts(check)" :key="row.check.key">，合同 {{ shortKey(row.check.key) }} 未超</template></template>。
        </template>
        <template v-else> {{ group.name }}，{{ shortKey(check.summary) }}。</template>
      </li>
    </ul>
    <p v-if="summary.extra.length">已核销不代表已实际支付，仍需付款凭证。<br>
      <template v-for="key in summary.extra" :key="key">{{ shortKey(key) }} · {{ batch.groups.map(g => g.area + stateFor(g, key)).join('、') }}。 </template>
    </p>
    <p v-if="summary.missing.length" class="warning">本方案未检查{{ summary.missing.join('、') }}，无法判断这些项目是否异常。</p>
    <p v-for="issue in summary.issues" :key="issue" class="warning">{{ issue }}</p>
    <p v-if="summary.exceptions.length" class="warning">{{ summary.exceptions.map(r => shortKey(r.check.key) + ' 的' + r.group.area).join('、') }}不适用，详见逐条记录。</p>
    <p class="note" v-if="cumulative.length"><template v-if="overlap">同一笔付款可能同时参与合同和订单累计，超额不能相加。</template>参与累计的单据需逐笔复核，命中金额不能直接认定为损失。</p>
    <p class="note" v-else-if="summary.conflicts.length">归属冲突不代表已发生资金损失。</p>
    <div class="actions">
      <el-button type="primary" plain @click="$emit('open', null)"><el-icon><List /></el-icon>{{ summary.hits.length ? '查看 ' + summary.hits.length + ' 项命中' : '查看检查明细' }}</el-button>
      <el-button v-for="row in summary.conflicts" :key="row.group.id + '/' + row.check.key" @click="$emit('open', row)">
        <el-icon><Share /></el-icon>查看 {{ shortKey(row.check.key) }} 证据
      </el-button>
    </div>
  </article>
</template>

<style scoped>
.conclusion { font-size:14px; line-height:1.8; color:var(--ink-700); }
.meta,.note { font-size:13px; color:var(--ink-500); }
h3 { margin:6px 0; color:var(--ink-900); font-size:19px; line-height:1.5; }
strong,.warning { color:#b45309; }
p { margin:4px 0; }
ul { margin:12px 0; padding-left:20px; }
li + li { margin-top:4px; }
li::marker { color:#88a7e9; }
b { color:var(--ink-900); font-variant-numeric:tabular-nums; margin-right:3px; }
.actions { display:flex; flex-wrap:wrap; gap:8px; margin-top:14px; }
.actions .el-button { margin:0; }
.el-icon { margin-right:6px; }
</style>
