<script setup>
import { computed, inject, ref } from 'vue'
import {changeCheck} from './rules'
import { balance } from './behaviors'
import { compute, format, getType } from './model'

const props = defineProps({ fn:Object, node:Object, rules:Array })
const { model, projection } = inject('ontologyPoc')
const mode = ref(props.node && props.fn ? 'instance' : 'manual')
const original = ref(100), paid = ref(80), proposed = ref(70)
const rows = computed(() => projection.value.rows.filter(r => r.typeId === props.fn?.owner))
const selected = ref(props.node?.id || rows.value.find(r => r.name === 'CT-2026-007')?.id || rows.value[0]?.id)
const until = ref(props.fn?.until)
const row = computed(() => rows.value.find(r => r.id === selected.value))
const field = computed(() => getType(model.value, props.fn.owner)?.properties.find(p => p.code === 'amount'))
const actual = computed(() => compute(model.value,projection.value,{ ...props.fn, until:until.value },selected.value))
const manual = computed(() => mode.value === 'manual')
const base = computed(() => manual.value ? original.value : field.value?.unit === '万元' ? row.value?.values.amount : null)
const total = computed(() => manual.value ? paid.value : actual.value.value)
const remaining = computed(() => balance(proposed.value,total.value))
const delta = computed(() => balance(proposed.value,base.value))
const money = n => Number.isFinite(n) ? format(n) + ' 万元' : '—'
</script>

<template>
  <div class="trial">
    <div class="top">
      <el-radio-group v-model="mode">
        <el-radio-button value="manual">假设金额</el-radio-button>
        <el-radio-button value="instance" :disabled="!fn">引用合同实例</el-radio-button>
      </el-radio-group>
      <span>只读试算 · 不修改原合同</span>
    </div>
    <p v-if="!fn">关联累计已付款金额函数后，可从合同实例读取金额。</p>
    <div v-if="!manual" class="source">
      <label>采购合同<el-select v-model="selected" filterable aria-label="采购合同" placeholder="暂无合同实例">
        <el-option v-for="r in rows" :key="r.id" :value="r.id" :label="r.name" />
      </el-select></label>
      <label v-if="fn.date">付款截止日期（含）<el-date-picker v-model="until" value-format="YYYY-MM-DD" placeholder="不限" /></label>
    </div>
    <div class="values">
      <label>原合同金额（万元）
        <el-input-number v-if="manual" v-model="original" aria-label="原合同金额" :min="0" :precision="2" :controls="false" />
        <b v-else>{{ money(base) }}</b>
      </label>
      <label>累计已付（万元）
        <el-input-number v-if="manual" v-model="paid" aria-label="累计已付" :min="0" :precision="2" :controls="false" />
        <b v-else>{{ total == null ? actual.state : money(total) }}</b>
      </label>
      <label>拟变更金额（万元）
        <el-input-number v-model="proposed" aria-label="拟变更金额" :min="0" :precision="2" :controls="false" />
      </label>
    </div>
    <div class="answer" :class="{ negative: remaining != null && remaining < 0 }" aria-live="polite">
      <div>变更后余额<strong>{{ money(remaining) }}</strong></div>
      <div>调整金额<b>{{ money(delta) }}</b></div>
    </div>
    <p v-if="remaining != null">{{ money(proposed) }} − {{ money(total) }} = {{ money(remaining) }}。{{ remaining < 0 ? '已付金额高于拟变更金额。' : '' }}</p>
    <p v-else>{{ !manual && actual.reason || '请补全拟变更金额与累计已付。' }}</p>
    <div v-for="r in rules?.filter(r=>r.kind==='change')" :key="r.id+'-'+r.v" class="record">
      <span>{{r.name}} · V{{r.v}}</span>
      <small>{{changeCheck(r,proposed,total).reason}}</small>
      <span>{{changeCheck(r,proposed,total).state}}</span>
    </div>
    <p v-if="manual">金额来自本次输入，不代表已发生的付款。样例规则仅供试算。</p>
    <template v-else>
      <h4>引用函数 · {{ fn.name }}</h4>
      <p v-if="base == null">原合同金额或万元单位映射缺失，无法计算调整金额。</p>
      <p v-if="actual.value != null">共命中 {{ actual.hits }} 次，去重后计入 {{ actual.details.length }} 笔。</p>
      <div class="record" v-for="entry in actual.details" :key="entry.key">
        <span>{{ entry.key }}</span><span>{{ entry.date }}</span><b>{{ money(entry.value) }}</b>
      </div>
    </template>
  </div>
</template>

<style scoped>
.trial { font-size:14px; color:#334155; }
.top,.record,.answer { display:flex; align-items:center; justify-content:space-between; gap:12px; }
.top span,p,.record span:nth-child(2) { font-size:13px; color:#5a6d85; line-height:1.65; }
.source,.values { display:grid; grid-template-columns:1fr 1fr; margin:14px 0; gap:16px; }
.values { grid-template-columns:repeat(3,minmax(0,1fr)); }
label { display:flex; flex-direction:column; gap:8px; font-size:13px; }
label b { line-height:32px; font-size:16px; }
label .el-input-number,label :deep(.el-date-editor.el-input) { width:100%; }
label :deep(.el-input__inner) { text-align:left; }
.answer { padding:14px 20px; background:#f1f6ff; color:#254cac; border-radius:10px; }
.answer.negative { background:#fff5ec; color:#a24610; }
.answer strong,.answer b { display:block; margin-top:7px; font-size:26px; }
.answer b { font-size:17px; }
h4 { margin:13px 0 6px; }
.record { border-top:1px solid #ebeff5; padding:10px 0; }
</style>
