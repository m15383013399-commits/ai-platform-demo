<script setup>
import { ref, provide, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import ReviewCenter from '../ontologyPoc/ReviewCenter.vue'
import AssociationView from '../ontologyPoc/AssociationView.vue'
import { Tickets, List, Operation, Connection, Odometer, RefreshLeft, Switch } from '@element-plus/icons-vue'
import { ElMessageBox } from 'element-plus'
import Ontology from './Ontology.vue'
import MappingEditor from '../ontologyPoc/MappingEditor.vue'
import BehaviorPanel from '../ontologyPoc/BehaviorPanel.vue'
import FunctionPanel from '../ontologyPoc/FunctionPanel.vue'
import ModelLinks from '../ontologyPoc/ModelLinks.vue'
import { createPoc } from '../ontologyPoc/service'
import { getType } from '../ontologyPoc/model'

const poc = createPoc()
const route = useRoute()
const review = ref()
onMounted(() => {
  if (['rules','plans','reports'].includes(route.query.review)) review.value.open(route.query.review)
})
const { model, editable, binding } = poc
const workspace = ref(), mapping = ref(), functions = ref(), behaviors = ref()
function openBehaviors(type, behavior, node, create) {
  const owner = type?.properties ? type : getType(model.value,node?.typeId || type?.srcTypeId) || model.value.types[0]
  if (owner) behaviors.value.open(owner, behavior, node, create)
}
provide('ontologyPoc', poc)
function map(item) {
  mapping.value.open(item || model.value.types[0])
}
function openFunction(fn, owner, node, tab) {
  functions.value.open(fn, owner, node, tab)
}
function functionLabel(item, node) {
  const id = item?.properties ? item.id : node?.typeId
  return model.value.functions.some(f => !id || f.owner === id) ? '计算函数' : '新建函数'
}
function openCurrent(item, node) {
  const id = item?.properties ? item.id : node?.typeId
  const fn = id ? model.value.functions.find(f => f.owner === id) : model.value.functions[0]
  openFunction(fn, fn?.owner || id || model.value.types[0].id, node?.typeId === fn?.owner ? node : null)
}
async function reset() {
  try {
    await ElMessageBox.confirm('当前账号的定义、映射、函数、行为、动作、规则、方案和记录将还原为默认样例。', '还原样例', { confirmButtonText: '还原', cancelButtonText: '取消' })
    poc.commit(m => Object.assign(m, poc.prepare()))
    await workspace.value.loadAll()
  } catch { /* 取消或存储失败 */ }
}
</script>

<template>
  <Ontology ref="workspace">
    <template #tools="{ item, node }">
      <div class="poc-tools">
      <el-button :icon="Connection" :disabled="!model.types.length" @click="map(item || getType(model,node?.typeId))">数据映射</el-button>
      <el-button :icon="Odometer" :disabled="!model.types.length || (!editable && functionLabel(item,node)==='新建函数')"
        @click="openCurrent(item,node)">{{ functionLabel(item,node) }}</el-button>
      <el-button :icon="Operation" :disabled="!model.types.length" @click="openBehaviors(item,null,node)">业务行为</el-button>
      <el-button :icon="Tickets" @click="review.open('rules')">规则管理</el-button>
      <el-button type="primary" :icon="List" @click="review.open('plans')">检查方案</el-button>
      <el-button v-if="editable" text :icon="RefreshLeft" title="还原样例" aria-label="还原样例" @click="reset" />
      <el-button link :icon="Switch" @click="$router.push('/ontology/domains')">其他本体域</el-button>
      </div>
    </template>
    <template #associations="{ item, focus }">
      <AssociationView v-if="item" :owner="item.id" :focus="focus"
        @center="workspace.showLinks($event)" @type="workspace.selectDefinition('object',$event)"
        @behavior="(type,b,action) => behaviors.open(type,b,null,false,action)"
        @rule="review.open('rules',null,$event)" @fn="openFunction" />
    </template>
    <template #definition="{ item }">
      <ModelLinks @links="workspace.showLinks($event)" :item="item" @map="map" @open="openFunction" @behavior="openBehaviors" @rules="review.open('rules',$event)" />
    </template>
    <template #field="{ item, property }">
      <div v-if="property.source === 'DERIVED'" class="source" :class="{ pending: !binding(item.id, property.code) }">
        {{ binding(item.id, property.code) ? '函数 · ' + binding(item.id, property.code).name : '待绑定函数' }}
      </div>
    </template>
    <template #instance="{ node }">
      <ModelLinks @links="workspace.showLinks($event)" :item="getType(model,node.typeId)" :node="node" @map="map" @open="openFunction" @behavior="openBehaviors" @rules="review.open('rules',$event)" />
    </template>
    <template #value="{ node, row }">
      <ModelLinks v-if="binding(node.typeId, row.key)" :node="node" :field="row.key" @open="openFunction" />
      <span v-else :style="{ color: row.missing ? '#64748b' : '#1e293b' }">{{ row.value }}</span>
    </template>
  </Ontology>
  <ReviewCenter ref="review" @type="workspace.selectDefinition('object',$event)" />
  <BehaviorPanel ref="behaviors" @rule="review.open('rules',null,$event)" />
  <MappingEditor ref="mapping" @saved="workspace.loadAll()" />
  <FunctionPanel ref="functions" @saved="workspace.loadAll()" @locate="workspace.locateInstance($event)" />
</template>

<style scoped>
.poc-tools { display:flex; align-items:center; gap:7px; flex-wrap:wrap; }
.poc-tools .el-button { margin:0; padding-inline:11px; }
@media(max-width:1380px){ .poc-tools .el-button {padding-inline:7px;font-size:13px;} .poc-tools{gap:4px} }
.source { color: #2162b6; font-size: 12px; margin-top: 4px; }
.source.pending { color: #985204; }
</style>
