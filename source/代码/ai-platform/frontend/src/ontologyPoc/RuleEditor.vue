<script setup>
import { inject, computed } from 'vue'
import { native, numeric, getType } from './model'
import { appliesTo, defaultRule, kinds, label, latest, order, paidFunctions, pathOptions, contract, relation, settlement, statuses, unit } from './rules'
import EvidenceGraph from './EvidenceGraph.vue'

const props=defineProps({d:Object,editing:Boolean})
const emit=defineEmits(['type','plan'])
const {model:m}=inject('ontologyPoc')
const fields=computed(()=>native(getType(m.value,props.d.owner)).filter(p=>props.d.kind==='match'||numeric(p)))
const owners=computed(()=>props.d.kind==='number'?m.value.types:[contract(m.value),props.d.kind==='cap'?order(m.value):null].filter(Boolean))
const choices=computed(()=>pathOptions(m.value,props.d.owner))
const textPath=p=>[...p].reverse().map(id=>relation(m.value,id)?.name).join(' → ')
const attribute=computed(()=>fields.value.find(p=>p.code===props.d.field)?.name || props.d.field)
const linked=computed(()=>m.value.behaviors.filter(b=>appliesTo(props.d,b)).map(b=>b.name))
const plans=computed(()=>m.value.plans.map(latest).filter(p=>p?.items.some(i=>i.id===props.d.id && i.v===props.d.v)))
const formula=computed(()=>{
  const d=props.d
  if (d.kind==='match') return '各路径的'+attribute.value+'须相同'
  if (d.kind==='cap') return '累计已付 > '+attribute.value+' × '+d.threshold+'%'
  if (d.kind==='change') return '拟变更金额 < 累计已付 × '+d.threshold+'%'
  return attribute.value+' '+d.op+' '+d.threshold
})
function reset(owner) {
  const d=props.d
  const next=defaultRule(m.value,d.kind,owner || (d.kind==='number'?d.owner:contract(m.value)?.id))
  if (d.kind==='number') next.field=native(getType(m.value,next.owner)).find(numeric)?.code || ''
  for (const key of ['field','owner','paths','statuses','fnId','threshold','behaviors']) d[key]=next[key]
  d.fn=null
}
function toggle(p,on) {
  if (props.d.kind==='cap') props.d.paths=[p]
  else props.d.paths=on?[...props.d.paths,p]:props.d.paths.filter(path=>path.join()!==p.join())
}
function linkFn(id) {
  const f=m.value.functions.find(f=>f.id===id)
  props.d.fn=f || null
  if (f) props.d.statuses=['已付款']
  if (props.d.kind==='change') props.d.paths=f?.paths || []
}
</script>
<template>
  <div v-if="!editing" class="read-rule">
    <div>
      <p class="desc">{{ d.description || '未填写业务定义' }}</p>
      <div class="formula">{{ formula }}</div>
      <dl>
        <dt>计算单位</dt><dd><el-button link type="primary" @click="emit('type',unit(m,d))">{{ label(m,unit(m,d)) }}</el-button></dd>
        <dt>核对属性</dt><dd><el-button link type="primary" @click="emit('type',d.owner)">{{label(m,d.owner)}}</el-button> · {{attribute}}</dd>
        <dt>适用条件</dt><dd>{{ d.kind==='change' ? '合同变更试算' : d.kind==='number' && d.owner!==settlement(m)?.id ? '当前类型全部样例' : d.statuses.join('、') }}
          <div v-if="d.from || d.until">{{ d.from||'不限' }} 至 {{ d.until||'不限' }}</div>
        </dd>
        <dt>缺少证据</dt><dd>{{ d.missing }}，不作一致判断</dd>
        <dt>命中提示</dt><dd>{{d.hit}}</dd>
        <dt>制度依据</dt><dd>{{ d.basis || '尚未提供' }}</dd>
        <dt>引用函数</dt><dd>{{ d.fn?.name || (d.kind==='cap'?'按结算单去重求和':'无') }}</dd>
        <dt>关联行为</dt><dd>{{linked.join('、') || '无'}}</dd>
      </dl>
      <div v-if="plans.length" class="refs">引用此版本的方案
        <el-button link type="primary" v-for="p in plans" :key="p.id" @click="emit('plan',p)">{{p.name}} · V{{p.v}}</el-button>
      </div>
    </div>
    <EvidenceGraph v-if="d.paths.length" :rule="d" @type="emit('type',$event)" />
  </div>
  <el-form v-else label-position="top" @submit.prevent>
    <div class="two">
      <el-form-item label="规则名称" required><el-input v-model="d.name" maxlength="60" /></el-form-item>
      <el-form-item label="规则编码" required><el-input v-model="d.code" :disabled="!!d.id" /></el-form-item>
    </div>
    <el-form-item label="业务定义"><el-input v-model="d.description" type="textarea" :rows="2" /></el-form-item>
    <div class="two">
      <el-form-item label="判断方式"><el-select v-model="d.kind" @change="reset()"><el-option v-for="(name,key) in kinds" :key="key" :label="name" :value="key" /></el-select></el-form-item>
      <el-form-item label="核对对象"><el-select v-model="d.owner" @change="reset"><el-option v-for="t in owners" :key="t.id" :value="t.id" :label="t.name" /></el-select></el-form-item>
      <el-form-item label="核对属性"><el-select v-model="d.field"><el-option v-for="p in fields" :key="p.code" :value="p.code" :label="p.name" /></el-select></el-form-item>
      <el-form-item v-if="d.kind!=='match'" :label="d.kind==='number'?'比较条件':'限额比例（%）'">
        <el-select v-if="d.kind==='number'" v-model="d.op" style="width:84px"><el-option v-for="o in ['>','<','=']" :key="o" :value="o" /></el-select>
        <el-input-number v-model="d.threshold" :controls="false" />
      </el-form-item>
      <el-form-item v-if="['cap','change'].includes(d.kind) && d.owner===contract(m)?.id" label="引用函数（发布时固定口径）">
        <el-select v-model="d.fnId" :clearable="d.kind==='cap'" placeholder="按结算单号去重求和" @change="linkFn">
          <el-option v-for="f in paidFunctions(m)" :key="f.id" :value="f.id" :label="f.name" />
        </el-select>
      </el-form-item>
      <el-form-item label="缺证处理"><el-select v-model="d.missing"><el-option value="缺证" /><el-option value="报错" /></el-select></el-form-item>
    </div>
    <template v-if="d.kind!=='change' && (d.kind!=='number'|| d.owner===settlement(m)?.id)">
      <el-form-item label="适用结算状态">
        <el-checkbox-group v-model="d.statuses" :disabled="d.kind==='cap'"><el-checkbox v-for="s in statuses" :key="s" :value="s">{{s}}</el-checkbox></el-checkbox-group>
      </el-form-item>
      <div class="two">
        <el-form-item label="计算起始日"><el-date-picker v-model="d.from" value-format="YYYY-MM-DD" placeholder="不限" /></el-form-item>
        <el-form-item label="计算截止日（含）"><el-date-picker v-model="d.until" value-format="YYYY-MM-DD" placeholder="不限" /></el-form-item>
      </div>
    </template>
    <el-form-item v-if="['match','cap'].includes(d.kind)" :label="d.kind==='match'?'必需证据路径（至少两条）':'付款归集路径（单选）'">
      <div v-for="p in choices" :key="p.join()" style="width:100%">
        <el-checkbox :model-value="d.paths.some(a=>a.join()===p.join())" @change="toggle(p,$event)">{{textPath(p)}}</el-checkbox>
      </div>
    </el-form-item>
    <el-form-item label="关联行为"><el-select v-model="d.behaviors" multiple clearable>
      <el-option v-for="b in m.behaviors" :key="b.id" :value="b.id" :label="label(m,b.owner)+' · '+b.name" />
    </el-select></el-form-item>
    <el-form-item label="制度依据"><el-input v-model="d.basis" placeholder="填写文件、条款或标明模拟假设" /></el-form-item>
    <el-form-item label="命中提示"><el-input v-model="d.hit" /></el-form-item>
    <div class="formula">{{formula}} · 按{{label(m,unit(m,d))}}检查</div>
  </el-form>
</template>
<style scoped>
.read-rule { display:grid; grid-template-columns:minmax(270px,1fr) minmax(360px,1.3fr); gap:22px; }
.desc { line-height:1.75; margin:0 0 16px; color:#475971; }
.formula { background:#eef5ff; color:#1a54bb; font-weight:600; padding:14px; border-radius:8px; }
dl { display:grid; grid-template-columns:76px 1fr; gap:14px 6px; line-height:1.6; font-size:13px; margin:20px 0; }
dt,.refs { color:#64758b; }
dd { margin:0; }
.refs { border-top:1px solid #e3ebf6; padding-top:13px; font-size:13px; }
.refs .el-button { display:block; margin:8px 0; font-size:13px; }
@media(max-width:1050px){ .read-rule {grid-template-columns:1fr;} }
</style>
