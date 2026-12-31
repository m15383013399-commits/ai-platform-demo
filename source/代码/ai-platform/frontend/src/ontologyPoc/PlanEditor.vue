<script setup>
import { computed,inject } from 'vue'
import { Delete,Plus } from '@element-plus/icons-vue'
import { settlement,order,contract,latest,version,unit,label,statuses,ruleRef,dateRange } from './rules'
const props=defineProps({d:Object,editing:Boolean,options:Object})
const emit=defineEmits(['rule'])
const {model:m}=inject('ontologyPoc')
const owners=computed(()=>[settlement(m.value),contract(m.value),order(m.value)].filter(Boolean))
const eligible=r=>r && (['match','cap'].includes(r.kind) || (r.kind==='number' && r.owner===settlement(m.value)?.id))
const choices=computed(()=>m.value.rules.filter(rec=>rec.versions.some(eligible) && !props.d.items.some(i=>i.id===rec.id)))
const versions=id=>[...m.value.rules.find(x=>x.id===id).versions].reverse().filter(eligible)
const rule=i=>version(m.value.rules,i.id,i.v)
const update=i=>latest(m.value.rules.find(x=>x.id===i.id))?.v>i.v
function add(id) { props.d.items.push(ruleRef(versions(id)[0])) }
</script>
<template>
  <el-form v-if="editing" label-position="top" @submit.prevent>
    <div class="two">
      <el-form-item label="方案名称" required><el-input v-model="d.name" maxlength="60" /></el-form-item>
      <el-form-item label="方案编码" required><el-input v-model="d.code" :disabled="!!d.id" /></el-form-item>
    </div>
    <el-form-item label="检查目的"><el-input v-model="d.description" /></el-form-item>
    <div class="two">
      <el-form-item label="检查入口"><el-select v-model="d.entry">
        <el-option v-for="t in owners" :key="t.id" :label="t.name" :value="t.id" />
      </el-select></el-form-item>
      <el-form-item label="报告归集主体"><el-select v-model="d.reportBy">
        <el-option v-for="t in owners" :key="t.id" :label="t.name" :value="t.id" />
      </el-select></el-form-item>
      <el-form-item label="起始日"><el-date-picker v-model="d.from" value-format="YYYY-MM-DD" placeholder="不限" /></el-form-item>
      <el-form-item label="截止日（含）"><el-date-picker v-model="d.until" value-format="YYYY-MM-DD" placeholder="不限" /></el-form-item>
      <el-form-item label="强制范围 · 结算状态"><el-checkbox-group v-model="d.statuses">
        <el-checkbox v-for="s in statuses" :key="s" :value="s">{{s}}</el-checkbox>
      </el-checkbox-group></el-form-item>
      <el-form-item label="同一主体下的结果去重"><el-select v-model="d.dedup">
        <el-option value="单据" label="规则 + 计算对象" /><el-option value="结算单" label="规则 + 计算对象 + 结算单" />
      </el-select></el-form-item>
    </div>
  </el-form>
  <template v-else>
    <p>{{d.description}}</p>
    <div class="summary">
      <span>检查入口<b>{{label(m,d.entry)}}</b></span>
      <span>报告主体<b>{{label(m,d.reportBy)}}</b></span>
      <span>结果去重<b>规则 + 计算对象{{d.dedup==='结算单'?' + 结算单':''}}</b></span>
    </div>
    <div class="section">本次检查范围 <small>{{dateRange(d.from,d.until)}}</small></div>
    <div class="range">
      <el-checkbox-group v-model="options.statuses">
        <el-checkbox v-for="s in statuses" :key="s" :value="s" :disabled="!d.statuses.includes(s)">{{s}}</el-checkbox>
      </el-checkbox-group>
      <el-date-picker v-model="options.until" aria-label="本次截止日期" value-format="YYYY-MM-DD" placeholder="付款截止日（含）" :disabled-date="date=>Boolean((d.until && date>new Date(d.until+'T23:59:59'))||(d.from && date<new Date(d.from+'T00:00:00')))" />
    </div>
  </template>
  <div class="section">检查规则 <small>{{ d.items.length }} 条</small>
    <el-dropdown v-if="editing" trigger="click" @command="add" :disabled="!choices.length">
      <el-button type="primary" plain size="small" :icon="Plus" :disabled="!choices.length">添加规则</el-button>
      <template #dropdown><el-dropdown-menu>
        <el-dropdown-item v-for="rec in choices" :key="rec.id" :command="rec.id">{{ versions(rec.id)[0].name }}</el-dropdown-item>
      </el-dropdown-menu></template>
    </el-dropdown>
  </div>
  <div v-if="!d.items.length" class="tip">请添加适用于结算检查的已发布规则。</div>
  <div v-for="(i,index) in d.items" :key="i.id" class="rule">
    <el-checkbox v-if="!editing" :aria-label="rule(i).name" :model-value="i.required || options.optional.includes(i.id)" :disabled="i.required"
      @change="yes=>options.optional=yes?[...options.optional,i.id]:options.optional.filter(k=>k!==i.id)" />
    <span class="name"><button v-if="!editing" @click="emit('rule',rule(i))">{{rule(i).name}}</button><b v-else>{{rule(i).name}}</b>
      <small>按{{label(m,unit(m,rule(i)))}}核对 · {{rule(i).statuses.join('、')}}</small>
    </span>
    <small v-if="update(i)" class="new">有新版</small>
    <template v-if="editing">
      <el-select v-model="i.v" aria-label="规则版本" style="width:85px">
        <el-option v-for="r in versions(i.id)" :key="r.v" :value="r.v" :label="'V'+r.v" />
      </el-select>
      <el-switch v-model="i.required" inline-prompt active-text="必查" inactive-text="选查" width="54" />
      <el-button text :icon="Delete" :aria-label="'移除'+rule(i).name" @click="d.items.splice(index,1)" />
    </template>
    <template v-else><span>V{{i.v}}</span><small>{{i.required?'必查':'选查'}}</small></template>
  </div>
</template>
<style scoped>
p { color:#51657c; margin:0 0 16px; line-height:1.7; }
.summary,.range,.section,.rule { display:flex; align-items:center; gap:16px; }
.summary { background:#f2f6fc; padding:15px 19px; border-radius:9px; font-size:13px; color:#60728a; }
.summary span { flex:1; }
.summary b { display:block; color:#203754; margin-top:6px; }
.section { font-weight:600; margin:22px 0 11px; }
.range { justify-content:space-between; flex-wrap:wrap; }
.rule { border-top:1px solid #e8edf5; padding:14px 2px; }
.name { flex:1; }
small,.tip { display:block; font-size:12px; font-weight:400; color:#60738c; }
.name small { margin-top:4px; }
.new { color:#a55913; }
.tip { margin:12px 0; }
.rule button { font:inherit; font-weight:600; color:#2659ba; background:none; border:0; cursor:pointer; padding:0; text-align:left; }
.el-dropdown { margin-left:auto; }
</style>
