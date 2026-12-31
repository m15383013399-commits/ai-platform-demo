<script setup>
import {computed,ref} from 'vue'
import { Search, ArrowLeft, CircleCheck, Warning } from '@element-plus/icons-vue'
import { format } from './model'
import { findings } from './rules'
import EvidenceGraph from './EvidenceGraph.vue'
const props=defineProps({report:Object,history:Boolean,canKeep:Boolean})
defineEmits(['back','keep'])
const index=ref(0), active=ref(''), filter=ref(''), keyword=ref(''), keys=ref(false)
const g=computed(()=>props.report.groups[index.value])
const counts=computed(()=>findings.map(state=>({state,n:g.value?.checks.filter(x=>x.state===state).length||0})))
const rows=computed(()=>[...g.value.checks].filter(x=>(!filter.value || x.state===filter.value) &&
  [x.key,...x.keys,x.summary,x.evidence?.[0]?.nodes[0]?.metric?.name || ''].some(k=>k.toLowerCase().includes(keyword.value.trim().toLowerCase()))).sort((a,b)=>findings.indexOf(a.state)-findings.indexOf(b.state)))
const current=computed(()=>rows.value.find(r=>r.key===active.value)||rows.value[0])
const subject=computed(()=>current.value?.evidence?.[0]?.nodes[0])
const metric=computed(()=>subject.value?.metric)
const tone=s=>({'命中':'danger','缺证':'warning','报错':'danger','一致':'success','不适用':'info'})[s]
const complete=computed(()=>props.report.groups.every(x=>x.ok) && !props.report.scope?.unresolved?.length)
function select(i,key='') {
  index.value=i
  active.value=key
  filter.value=''
  keyword.value=''
  keys.value=false
}
</script>
<template>
  <div class="report">
    <div class="report-header">
      <el-button link :icon="ArrowLeft" @click="$emit('back')">返回</el-button>
      <b>{{report.name}}</b>
      <small>{{report.v?'V'+report.v:'草稿'}} · {{ history?'历史快照':'试算结果' }}</small>
      <small v-if="report.scope">{{ report.scope.entries.length }} 条入口记录{{report.scope.statuses?.length?' · '+report.scope.statuses.join('、'):''}} {{ report.scope.until?' · 截至 '+report.scope.until:'' }}</small>
      <span class="spacer"></span>
      <span class="state-plain">{{complete?'标识已核对':'覆盖待核对'}}</span>
      <el-button v-if="canKeep" size="small" type="primary" @click="$emit('keep')">保存检查记录</el-button>
    </div>
    <div class="group-nav" v-if="report.summary">
      <button v-for="(group,i) in report.groups" :key="group.id" :class="{on:index===i}" @click="select(i)">
        {{group.name}} <small>V{{group.v}}</small>
      </button>
      <button :class="{on:index===-1}" @click="select(-1)">按{{ report.scope.subject }}归集</button>
    </div>
    <div v-if="!g" class="summary">
      <p>按{{report.scope.subject}}归集，按规则、计算对象{{report.scope.dedup==='结算单'?'及结算单':''}}去重。结算登记合同仅供归集，发生冲突时仍需核实。超额不可相加。本样例没有独立合同期次清单。</p>
      <p v-if="report.scope.unresolved.length">入口缺证 · {{report.scope.unresolved.join('、')}}</p>
      <div v-for="row in report.summary" :key="row.key" class="bucket">
        <div><b>{{row.key}} {{row.evidence?.[0]?.nodes[0]?.metric?.name}}</b><small>{{row.keys.join('、')}}</small></div>
        <div class="links">
          <button v-for="i in row.items" :key="i.tag" @click="select(report.groups.findIndex(r=>r.id===i.rule),i.key)">
            <span class="state-plain">[{{i.state}}]</span>
            {{report.groups.find(r=>r.id===i.rule).name}} · {{i.key}}
          </button>
        </div>
      </div>
      <el-empty v-if="!report.summary.length" description="没有符合范围的记录" />
    </div>
    <template v-else>
      <div class="counts">
        <button :class="{on:!filter}" @click="filter='';active=''">全部 {{g.checks.length}}</button>
        <button v-for="s in counts" :key="s.state" :class="{on:filter===s.state}" :disabled="!s.n" @click="filter=s.state;active=''">
          {{s.state}} {{s.n}}
        </button>
        <span class="spacer"></span>
        <el-button link type="primary" @click="keys=true">应查 {{g.coverage.expected.length}} · 实查 {{g.coverage.actual.length}}　查看对账</el-button>
      </div>
      <div class="split">
        <div class="results">
          <el-input v-model="keyword" placeholder="查找编号、名称或结果" clearable :prefix-icon="Search" />
          <div class="list">
            <button v-for="row in rows" :key="row.key" :class="{picked:row.key===current?.key}" @click="active=row.key">
              <div><b>{{row.key}} {{row.evidence?.[0]?.nodes[0]?.metric?.name}}</b><span class="state-plain">{{row.state}}</span></div>
              <small>{{row.summary}}</small>
            </button>
            <p v-if="!rows.length">没有符合筛选条件的记录</p>
          </div>
        </div>
        <div v-if="current" class="details" :key="g.id+'/'+current.key">
          <div class="heading"><b>{{current.key}} {{metric?.name}}</b><span class="state-plain">{{current.state}}</span><small>{{g.name}} · 按{{g.title}}核对</small></div>
          <p class="message" :class="{warn:['命中','报错','缺证'].includes(current.state)}"><b>{{current.summary}}</b>　{{current.reason}}</p>
          <div v-if="current.metrics" class="totals">
            <span>累计已付<b>{{format(current.metrics.total)}} 万元</b></span>
            <span>核对上限<b>{{format(current.metrics.limit)}} 万元</b></span>
            <span>付款比例<b>{{current.metrics.ratio==null?'—':format(current.metrics.ratio)+'%'}}</b></span>
          </div>
          <template v-if="metric">
            <div class="totals">
              <span>{{metric.field}}<b>{{format(metric.value)}} {{metric.unit}}</b></span>
              <span>命中条件<b>{{metric.op}} {{format(metric.threshold)}} {{metric.unit}}</b></span>
            </div>
            <p>属性来源 · {{subject.source}}.{{metric.column || '未映射'}}</p>
          </template>
          <EvidenceGraph v-else-if="current.evidence.length" :evidence="current.evidence" />
          <p class="note">依据 · {{g.basis || '尚未填写制度依据'}}。{{metric ? '检查结果仅供复核。' : '检查结果只供复核，不代表资金损失。'}}</p>
        </div>
        <el-empty v-else description="未找到对应记录" />
      </div>
      <el-drawer v-model="keys" title="逐键对账" size="min(630px,94vw)" append-to-body>
        <div class="reconcile">
          <b>{{g.name}} · {{g.v?'V'+g.v:'草稿'}}</b>
          <p>按{{g.title}}检查。无法归集或不适用的记录保留原入口标识。对账核对标识集合，缺证或报错仍须单独处理。</p>
          <p v-if="report.scope?.unresolved?.length">未关联入口 · {{report.scope.unresolved.join('、')}}</p>
          <div v-for="(c,i) in [g.coverage,g.sources]" :key="i">
            <h4>{{i?'入口记录':'计算对象'}} · {{c.ok?'标识一致':'待核对'}}</h4>
            <p>应查 {{c.expected.length}} · {{c.expected.join('、') || '无'}}</p>
            <p>实查 {{c.actual.length}} · {{c.actual.join('、') || '无'}}</p>
            <p>漏查 {{c.missing.join('、')||'无'}}　多查 {{c.extra.join('、')||'无'}}　重复 {{c.duplicates.join('、')||'无'}}</p>
          </div>
        </div>
      </el-drawer>
    </template>
  </div>
</template>
<style scoped>
.report { height:100%; display:flex; flex-direction:column; color:#223650; min-height:0; }
.report-header,.heading,.group-nav,.counts,.list button div,.links,.totals { display:flex; align-items:center; gap:12px; flex-wrap:wrap; }
.report-header { padding:4px 0 14px; border-bottom:1px solid #e6ecf4; }
.report-header b,.heading b { font-size:16px; }
button:not(.el-button) { font:inherit; color:#405571; cursor:pointer; background:none; border:0; text-align:left; }
small,.note { font-size:12px; line-height:1.65; color:#61738b; }
.spacer { flex:1; }
.group-nav { gap:25px; border-bottom:1px solid #e6ecf4; }
.group-nav button { padding:14px 0; border-bottom:2px solid transparent; }
.group-nav button.on { border-bottom-color:#3568eb; }
button.on,button:not(:disabled):hover { color:#195dd3; font-weight:600; }
.counts { padding:12px 0; gap:4px; }
.counts button:not(.el-button) { padding:6px 12px; font-size:13px; border-radius:6px; }
.counts button.on { background:#eef5ff; }
.counts button:disabled { color:#8795a9; cursor:default; }
.split { display:grid; grid-template-columns:clamp(264px,27vw,336px) minmax(0,1fr); gap:22px; flex:1; min-height:0; }
.results { display:flex; flex-direction:column; min-height:0; padding-right:12px; border-right:1px solid #e5edf6; }
.list,.details,.summary { overflow:auto; scrollbar-width:thin; padding-right:6px; }
.list { margin-top:8px; }
.list button { padding:12px; border-radius:8px; width:100%; }
.list button.picked { color:#174fae; background:#edf4ff; }
.list button div { justify-content:space-between; margin-bottom:4px; }
.list button small { display:block; overflow-wrap:anywhere; }
.heading small { margin-left:auto; }
.message,.totals { padding:10px 14px; margin:10px 0; font-size:13px; line-height:1.7; background:#f1f6fc; border-radius:8px; }
.message.warn { background:#fff5e9; color:#94470e; }
.totals { gap:36px; color:#53677e; }
.totals b { margin-left:8px; color:#112e56; }
.summary,.reconcile { line-height:1.7; color:#53677e; font-size:14px; }
.bucket { display:grid; grid-template-columns:30% 1fr; border-top:1px solid #e6edf6; padding:14px 0; gap:22px; }
.bucket b { display:block; color:#122d4d; }
.state-plain { font-size:12px; color:#53677e; font-weight:500; }
.links button { font-size:13px; }
.reconcile h4 { color:#172c49; border-top:1px solid #e2e9f5; padding-top:14px; }
@media(max-width:860px){.report {overflow:auto;display:block}.split{display:block}.results{max-height:240px;margin-bottom:14px}.list{max-height:180px}}
</style>
