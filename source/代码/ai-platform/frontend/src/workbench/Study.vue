<script setup>
import { computed, nextTick, onMounted, provide, ref, shallowRef } from 'vue'
import EvidenceGraph from '../ontologyPoc/EvidenceGraph.vue'
import { clone } from '../ontologyPoc/model.js'
import { shortKey } from './review.js'
import { downloadReport } from './governance.js'
import { analyze, amount } from './explore.js'

const props = defineProps({ turn:Object, start:String, initial:String, frozen:Boolean, snapshot:Boolean })
const emit = defineEmits(['close','quote','save','review'])
provide('ontologyPoc', { model: shallowRef(null) })
const names = { compare:'订单对比', timeline:'付款时间轴', graph:'单据证据', rank:'供应商排行', report:'分节汇报' }
const result = computed(() => analyze(props.turn.frame.facts,props.turn.job.suppliers))
const list = computed(() => [...result.value.groups].sort((a,b) => Number(!!b.extra?.length) - Number(!!a.extra?.length)))
const selected = ref(props.initial || list.value[0].key)
const current = computed(() => list.value.find(g => g.key === selected.value))
const doc = ref(clone(props.turn.doc))
const changed = computed(() => JSON.stringify(doc.value) !== JSON.stringify(props.turn.doc))
const body = ref(null)
const visible = ref(props.start)
const graphReady = ref(false)
const editing = ref(false)
const payment = ref('')
const focusPayment = computed(() => payment.value || current.value.extra?.[0]?.key || current.value.items[0].key)
const evidence = computed(() => current.value.items.filter(p => focusPayment.value==='all' || p.key===focusPayment.value).flatMap(p => p.evidence))
function jump(name) {
  visible.value = name
  if (name === 'graph') graphReady.value = true
  nextTick(() => {
    const box = body.value
    const part = box?.querySelector('[data-part="' + name + '"]')
    if (part) box.scrollTop = part.offsetTop
  })
}
function move(index, delta) {
  const [item] = doc.value.layout.splice(index,1)
  doc.value.layout.splice(index+delta,0,item)
  jump(item)
}
function select(key) {
  selected.value = key
  payment.value = ''
  graphReady.value = true
  jump('timeline')
}
function save() {
  emit('save', { ...clone(doc.value), revision:props.turn.doc.revision + 1 })
  editing.value = false
}
onMounted(() => jump(props.start))
</script>

<template>
  <aside class="card study" aria-label="分析成果">
    <header>
      <b>第 {{ turn.frame.no }} 批 · {{ frozen ? '历史快照' : '付款分析' }}</b>
      <el-button v-if="!frozen && changed" size="small" type="primary" @click="save">保存修改</el-button>
      <el-button link @click="emit('close')">收起</el-button>
    </header>
    <nav><button v-for="key in doc.layout" :key="key" :class="{chosen:visible===key}" @click="jump(key)">{{ names[key] }}</button></nav>
    <div class="focus">
      <el-select v-model="selected" size="small" aria-label="聚焦订单" style="width:124px" @change="select">
        <el-option v-for="g in list" :key="g.key" :value="g.key" :label="shortKey(g.key)" />
      </el-select>
      <el-button link type="primary" @click="jump('graph')">查看证据图</el-button>
      <el-button v-if="!frozen || snapshot" link type="primary" @click="emit('quote',current.key)">围绕该对象继续调查</el-button>
    </div>
    <div class="scroll" ref="body">
      <section v-for="(part,i) in doc.layout" :key="part" :data-part="part">
        <div class="caption">
          <b>{{ names[part] }}</b>
          <template v-if="!frozen">
            <el-button link :disabled="i===0" :aria-label="'上移'+names[part]" @click="move(i,-1)"><el-icon><Top /></el-icon></el-button>
            <el-button link :disabled="i===doc.layout.length-1" :aria-label="'下移'+names[part]" @click="move(i,1)"><el-icon><Bottom /></el-icon></el-button>
          </template>
        </div>
        <template v-if="part==='timeline'">
          <div class="picks">
            <button v-for="g in list.filter(g => g.items.length>1 || g===current)" :key="g.key" :class="{chosen:current.key===g.key}" @click="select(g.key)">{{ shortKey(g.key) }}</button>
          </div>
          <p>{{ current.key }} · 订单 {{ amount(current.limit) }} · {{ current.state }}</p>
          <div v-for="(p,n) in current.items" :key="p.key" class="event" :class="{extra:n>current.fullAt}">
            <small>{{ p.date || '日期缺失' }}　{{ shortKey(p.key) }}</small>
            <b>{{ amount(p.amount) }}　{{ n===current.fullAt ? '达到订单金额' : n>current.fullAt && p.amount>0 ? '追加付款' : '' }}</b>
            <span v-for="r in p.receipts" :key="r.key">{{ shortKey(r.key) }} · 入库{{ amount(r.amount) }}</span>
            <span v-if="!p.receipts.length">未找到入库关联</span>
          </div>
          <small>仅按可见付款日期排序，同日记录不判先后。</small>
          <el-button v-if="!frozen && current.extra?.length" link type="primary" @click="emit('review',current.key)">复核追加付款</el-button>
        </template>
        <template v-else-if="part==='compare'">
          <small>金额单位为万元，选择订单可定位时间轴和关联路径。</small>
          <table>
            <thead><tr><th>订单</th><th>金额</th><th>各笔付款</th><th>判断</th></tr></thead>
            <tbody><tr v-for="g in list" :key="g.key" :class="{chosen:current.key===g.key}" @click="select(g.key)">
              <td><button @click.stop="select(g.key)">{{ shortKey(g.key) }}</button></td><td>{{ g.limit ?? '缺失' }}</td>
              <td>{{ g.items.map(p => p.amount ?? '缺失').join(' / ') }}</td><td>{{ g.state }}</td>
            </tr></tbody>
          </table>
        </template>
        <template v-else-if="part==='rank'">
          <small>按可见订单累计已付排序，排除归属冲突及缺少金额、供应商的订单。</small>
          <p v-for="[code,total] in result.ranking" :key="code">{{ code }}　{{ amount(total) }}</p>
        </template>
        <template v-else-if="part==='graph'">
          <small>{{ current.key }} · {{ current.items.length }} 笔付款</small>
          <div v-if="current.items.length>1" class="picks">
            <button v-for="p in current.items" :key="p.key" :class="{chosen:focusPayment===p.key}" @click="payment=p.key; graphReady=true">
              {{ shortKey(p.key) }}{{ current.extra?.includes(p) ? ' · 追加' : '' }}
            </button>
            <button :class="{chosen:focusPayment==='all'}" @click="payment='all'; graphReady=true">全部付款</button>
          </div>
          <EvidenceGraph v-if="graphReady && evidence.length" :key="current.key+focusPayment" :evidence="evidence" />
          <el-button v-else link type="primary" @click="jump('graph')">加载单据路径</el-button>
        </template>
        <template v-else-if="part==='report'">
          <small>第 {{ turn.frame.no }} 批 · 修订 {{ doc.revision }}　{{ turn.frame.skill.name }} v{{ turn.frame.skill.version }}</small>
          <el-button v-if="!frozen" link type="primary" @click="editing=!editing">{{ editing ? '预览' : '编辑汇报' }}</el-button>
          <el-button link :disabled="changed" @click="downloadReport(turn)">导出报告</el-button>
          <div v-for="s in doc.sections" :key="s.title" class="paragraph">
            <b>{{ s.title }}</b>
            <el-input v-if="editing" v-model="s.text" type="textarea" :autosize="{minRows:2}" maxlength="4000" />
            <p v-else>{{ s.text }}</p>
          </div>
          <small>依据 · {{ turn.frame.facts.payments.map(p => shortKey(p.key)).join('、') }}</small>
        </template>
      </section>
    </div>
  </aside>
</template>

<style scoped>
.study { min-width:0; padding:0; display:flex; flex-direction:column; overflow:hidden; flex:0 0 46%; }
header, nav, .caption, .picks, .focus { display:flex; align-items:center; gap:6px; }
header { min-height:52px; padding:0 16px; font-size:15px; }
b { color:var(--ink-900); }
header b, .caption b { flex:1; }
nav, .focus { flex-wrap:wrap; padding:5px 14px; border-bottom:1px solid var(--line); }
.focus { justify-content:space-between; padding:9px 14px; background:#f8faff; }
.el-button { margin:0; }
.scroll { position:relative; overflow:auto; padding:0 16px 24px; overflow-wrap:anywhere; }
section { border-bottom:1px solid var(--line); padding:16px 0; }
.caption { margin-bottom:10px; font-size:15px; }
button:not(.el-button) { color:var(--ink-600); border:0; background:none; cursor:pointer; padding:5px 7px; border-radius:6px; font-size:13px; }
button.chosen:not(.el-button), button:not(.el-button):hover, tr.chosen, tbody tr:hover { color:var(--brand-deep); background:#e9f1ff; }
.picks { flex-wrap:wrap; }
[data-part=graph] .picks { margin:6px 0; }
.event { display:grid; gap:3px; position:relative; border-left:2px solid #d6e4ff; margin-left:6px; padding:0 0 14px 18px; }
.event::before { content:''; position:absolute; left:-6px; top:4px; width:10px; height:10px; border-radius:50%; background:var(--brand); }
.extra::before { background:#df852b; }
.extra b { color:#b45309; }
small { color:var(--ink-500); font-size:12px; }
table { width:100%; border-collapse:collapse; margin-top:10px; }
th, td { text-align:left; padding:7px 3px; font-size:12px; border-bottom:1px solid var(--line-soft); }
td button:not(.el-button) { padding:0; color:var(--brand-deep); white-space:nowrap; }
tbody tr { cursor:pointer; }
.paragraph { margin-top:14px; }
.paragraph p { white-space:pre-line; margin:4px 0; line-height:1.8; }
@container (max-width:850px) { .study { flex-basis:49%; } }
@container (max-width:710px) { .study { flex-basis:54%; } }
</style>
