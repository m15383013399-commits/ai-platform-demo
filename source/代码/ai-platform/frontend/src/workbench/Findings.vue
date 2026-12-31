<script setup>
import { computed } from 'vue'
import { analyze, describeOrder } from './explore.js'
import { shortKey } from './review.js'
const props = defineProps({ turn:Object })
defineEmits(['open'])
const result = computed(() => analyze(props.turn.frame.facts,props.turn.job.suppliers))
const counter = computed(() => result.value.groups.find(g => g.items.length > 1 && g.state === '尚未付足'))
</script>

<template>
  <article class="findings">
    <small>第 {{ turn.frame.no }} 批 · {{ turn.frame.skill.name }} v{{ turn.frame.skill.version }} · 可见期间</small>
    <h3>{{ result.matches.length }} 份订单首次付足后又付款</h3>
    <p>已付款 {{ turn.frame.facts.count }} 笔，归集到 {{ result.groups.length }} 份订单。另有 {{ result.cumulative.length }} 份多笔累计付足后追加。</p>
    <div v-for="g in [...result.matches, ...result.cumulative]" :key="g.key" class="finding">
      <b>{{ shortKey(g.key) }}</b> {{ describeOrder(g).slice(shortKey(g.key).length) }}
    </div>
    <p v-if="counter">{{ describeOrder(counter) }}</p>
    <p v-for="g in result.conflicts" :key="g.key">{{ shortKey(g.key) }} 归属冲突，已单列，未纳入规律判断。</p>
    <p v-for="notice in result.notices" :key="notice" class="caution">{{ notice }}。</p>
    <small>仅依据可见付款记录，不能据此推断完整历史或普遍规律。</small>
    <div class="links">
      <el-button type="primary" plain @click="$emit('open','timeline')">查看追加付款时间轴</el-button>
      <el-button @click="$emit('open','compare')">对比订单</el-button>
      <el-button v-if="turn.job.suppliers" @click="$emit('open','rank')">供应商排行</el-button>
      <el-button @click="$emit('open','report')">生成汇报</el-button>
    </div>
  </article>
</template>

<style scoped>
.findings { margin:18px 0 0; border-top:1px solid var(--line); padding-top:16px; line-height:1.75; }
h3 { color:var(--ink-900); margin:4px 0; font-size:18px; }
small { color:var(--ink-500); font-size:13px; }
p { margin:5px 0; }
.finding { border-left:3px solid #a0bcff; padding:3px 10px; margin:6px 0; }
.caution { color:#a45610; }
.links { display:flex; gap:8px; flex-wrap:wrap; margin-top:12px; }
.links .el-button { margin:0; }
</style>
