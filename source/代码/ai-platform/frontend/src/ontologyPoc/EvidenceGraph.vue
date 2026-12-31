<script setup>
import { computed, ref, inject, watch } from 'vue'
import OntologyGraph3D from '../components/OntologyGraph3D.vue'
import { relation, label, involved } from './rules'
import { format } from './model'
const props=defineProps({rule:Object, evidence:Array})
const emit=defineEmits(['type'])
const {model}=inject('ontologyPoc')
const index=ref(props.evidence ? -1 : 0), selected=ref(null)
const paths=computed(()=>props.evidence || props.rule.paths.map(ids=>{
  const links=[...ids].reverse().map(id=>relation(model.value,id)).filter(Boolean)
  return {
    nodes:[links[0]?.dstTypeId,...links.map(r=>r.srcTypeId)].filter(Boolean).map(id=>({id,name:label(model.value,id)})),
    edges:links,
  }
}))
watch(()=>[props.rule,props.evidence],()=>{index.value=0;selected.value=null})
const graph=computed(()=>{
  if (!props.evidence) {
    const ids=involved(model.value,props.rule)
    return { nodes:model.value.types.filter(t=>ids.has(t.id)).map(t=>({...t,typeId:t.id,propertyCount:t.properties.length})),
      edges:model.value.relations.filter(r=>props.rule.paths.some(p=>p.includes(r.id))).map(r=>({id:r.id,source:r.srcTypeId,target:r.dstTypeId,relationName:r.name})) }
  }
  const nodes=new Map(), edges=new Map()
  // 历史结果完全使用当次检查留下的节点与边。
  for (const p of paths.value) {
    for (const n of p.nodes) nodes.set(n.id,{...n,typeName:n.type})
    for (const e of p.edges) edges.set(e.id,e)
  }
  // 按相邻证据顺序安排环上的节点，尽量避免长链在图中交叉。
  const ordered=[]
  const sorted=paths.value.slice().sort((a,b)=>a.nodes.length-b.nodes.length)
  for (const p of [sorted[0],...sorted.slice(1).reverse()].filter(Boolean)) {
    const chain=ordered.length ? [...p.nodes].reverse() : p.nodes
    for (const n of chain) if (!ordered.includes(n.id)) ordered.push(n.id)
  }
  return {nodes:ordered.map(id=>nodes.get(id)),edges:[...edges.values()]}
})
const focus=computed(()=>index.value===-1 && props.evidence ? graph.value.edges.map(e=>e.id) : paths.value[index.value]?.edges.map(e=>e.id) || [])
function choose(i) { index.value=i; selected.value=null }
function edge(id) {
  const options=paths.value.map((p,i)=>p.edges.some(e=>e.id===Number(id))?i:-1).filter(i=>i>=0)
  if (options.length) choose(options[(options.indexOf(index.value)+1)%options.length])
}
function node(id) {
  if (!props.evidence) emit('type', Number(id))
  else selected.value=graph.value.nodes.find(n=>n.id===Number(id))
}
</script>

<template>
  <div class="evidence">
    <div class="figure" v-if="graph.nodes.length">
      <OntologyGraph3D schema inspection picking-path :evidence="!!evidence" :graph="graph" :path-ids="focus"
        @select-node="node" @select-edge="edge" @clear="choose(-1)" />
    </div>
    <div v-if="selected" class="record">{{ selected.name }} · {{ selected.source }} · {{ selected.type }}
      {{ selected.status }} {{ selected.payment }} {{ selected.date }} {{ selected.supplier }}
      <span v-if="selected.amount != null"> · {{ format(selected.amount) }} {{ selected.unit }}</span>
    </div>
    <div class="caption">
      <b>{{ evidence ? '单据路径' : '必需证据路径' }} · {{ paths.length }}</b>
      <el-button v-if="evidence && paths.length>1" link type="primary" size="small" @click="choose(-1)">全部路径</el-button>
      <small>{{ evidence ? '点节点查看来源和金额' : '点节点打开对象类型' }}</small>
    </div>
    <button v-for="(p,i) in paths" :key="i" type="button" :class="{active:index===i}" @click="choose(i)">
      <span class="seq">{{ i+1 }}</span>
      <span>{{ p.nodes.map(n=>n.name).join(' → ') }}<em v-if="p.missing"> → 缺少{{p.stop}}</em>
        <small v-if="evidence">{{ p.nodes.map(n=>[n.type,n.supplier,n.amount!=null ? format(n.amount)+(n.unit || '') : ''].filter(Boolean).join(' ')).join(' · ') }}</small>
      </span>
    </button>
  </div>
</template>
<style scoped>
.figure :deep(.g3d-badge) { left:12px; right:auto; }
.figure :deep(.g3d-hint) { display:none; }
.figure { position:relative; height:clamp(292px,34vh,384px); border-radius:10px; overflow:hidden; background:#0f1f38; }
.caption,.record { display:flex; gap:10px; align-items:center; margin:12px 0 6px; font-size:13px; }
.caption { justify-content:space-between; }
.record { font-size:12px; color:#2159b7; flex-wrap:wrap; }
button:not(.el-button) { border:1px solid transparent; background:white; border-radius:7px; color:#354966; font:inherit; font-size:13px; display:flex; text-align:left; width:100%; padding:7px; align-items:baseline; gap:9px; line-height:1.6; cursor:pointer; }
button:not(.el-button):hover,button.active { background:#eff5ff; color:#154eac; }
button:not(.el-button).active { border-color:#d7e6ff; }
.seq { width:19px; text-align:center; color:#426293; }
small { display:block; color:#586d87; font-size:12px; }
em { color:#ac5913; font-style:normal; }
</style>
