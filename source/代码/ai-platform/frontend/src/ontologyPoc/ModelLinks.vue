<script setup>
import { inject, computed } from 'vue'
import { ArrowRight, Connection, Plus } from '@element-plus/icons-vue'
import { latest, involved } from './rules'
import { compute, format, ops } from './model'

const props = defineProps({ item: Object, node: Object, field: String })
defineEmits(['map','open','behavior','rules','links'])
const { projection, model, editable, binding } = inject('ontologyPoc')
const rules = computed(()=>model.value.rules.map(x=>editable.value && x.draft || latest(x)).filter(r=>r && involved(model.value,r).has(props.item?.id)))
const behaviors = computed(() => model.value.behaviors.filter(b => b.owner === props.item?.id))
const functions = computed(() => model.value.functions.filter(f => f.owner === props.item?.id))
const issues = computed(() => projection.value.problems[props.item.id] || [])
const fn = computed(() => binding(props.node.typeId, props.field))
function result(f) {
  const row = props.node
  const r = compute(model.value, projection.value, f, row?.id)
  return { label: r.value == null ? r.state : format(r.value) + ' ' + r.unit, row }
}
</script>

<template>
  <el-button v-if="field" link type="primary" @click="$emit('open', fn, fn.owner, node)">{{ result(fn).label }} <el-icon><ArrowRight /></el-icon></el-button>
  <div v-else-if="item" class="links">
    <button v-if="item.properties" class="map" @click="$emit('links',item.id)">
      <el-icon><Connection /></el-icon>查看关联图<span>行为 · 规则 · 函数 · 动作</span><el-icon><ArrowRight /></el-icon>
    </button>
    <button class="map" @click="$emit('map',item)">
      <el-icon><Connection /></el-icon>数据映射
      <span :class="{ warn: issues.length }">{{ issues.length ? issues.length + ' 项待处理' : node ? item.mapping.table : '已映射' }}</span>
      <el-icon><ArrowRight /></el-icon>
    </button>
    <button v-if="item.properties && rules.length" class="map" @click="$emit('rules',item.id)">
      <el-icon><Connection /></el-icon>关联规则<span>{{rules.length}} 条</span><el-icon><ArrowRight /></el-icon>
    </button>
    <template v-if="item.properties && (!node || behaviors.length)">
      <div class="head"><b>业务行为 <small>{{ behaviors.length }}</small></b>
        <el-button v-if="editable && !node" link type="primary" size="small" :icon="Plus" @click="$emit('behavior',item,null,null,true)">新建行为</el-button>
      </div>
      <button v-for="b in behaviors" :key="b.id" class="behavior" @click="$emit('behavior',item,b,node)">
        <strong>{{ b.name }}</strong>
        <small>{{ b.actions.length ? b.actions.length + ' 个动作' : '仅描述' }}</small>
        <el-icon><ArrowRight /></el-icon>
      </button>
      <small v-if="!behaviors.length">暂无业务行为</small>
    </template>
    <template v-if="item.properties && !node">
      <div class="head"><b>计算函数 <small>{{ functions.length }}</small></b>
        <el-button v-if="editable" link type="primary" size="small" :icon="Plus" @click="$emit('open', null, item.id)">新建函数</el-button>
      </div>
      <button v-for="f in functions" :key="f.id" class="fn" @click="$emit('open', f, item.id)">
        <span><strong>{{ f.name }}</strong><span>{{ ops[f.operation] }} · {{ f.paths.length }} 条路径</span></span>
        <span class="go">试算 <el-icon><ArrowRight /></el-icon></span>
      </button>
      <small v-if="!functions.length">暂未定义计算函数</small>
    </template>
    <button class="fn" v-for="f in node ? functions : []" :key="f.id" @click="$emit('open', f, item.id, node)">
      <span><strong>{{ f.name }}</strong><span>{{ f.date && f.until ? '截至 ' + f.until : '全部记录' }} · 查看明细</span></span>
      <b class="go">{{ result(f).label }} <el-icon><ArrowRight /></el-icon></b>
    </button>
  </div>
</template>

<style scoped>
.links { margin: 14px 0 4px; font-size: 13px; }
:where(button:not(.el-button)),.head,.go { display:flex; align-items:center; gap:6px; }
:where(button:not(.el-button)) { background:none; border:0; color:#334155; cursor:pointer; padding:0; font:inherit; width:100%; text-align:left; }
.map { padding:9px 0; border-block:1px solid #e8ecf3; font-weight:500; }
.map span { margin-left:auto; color:#08775e; font-size:12px; }
.map + .map {border-top:0}
.map span.warn { color:#a05b0b; }
.head,.fn { justify-content:space-between; }
.head { margin:14px 0 8px; font-size:14px; }
.fn { background:#f1f6ff; padding:10px; margin-top:7px; border-radius:8px; }
strong { display:block; margin-bottom:3px; }
small,.fn strong + span { font-size:12px; color:#596980; font-weight:400; }
.go,button:hover { color:#215bd0; }
.go { flex:none; gap:3px; }
.fn:hover { background:#e6efff; }
.behavior { padding:8px 2px; border-bottom:1px solid #edf0f6; }
.behavior strong { margin:0; font-weight:500; }
.behavior small { flex:none; margin-left:auto; }
.behavior .el-icon { color:#6080af; }
.behavior:hover { background:#f6f9ff; }
</style>
