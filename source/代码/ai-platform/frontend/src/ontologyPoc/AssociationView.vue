<script setup>
import { computed, inject, ref, watch } from 'vue'
import OntologyGraph3D from '../components/OntologyGraph3D.vue'
import AssociationDetail from './AssociationDetail.vue'
import { associations, categories, visibleGraph } from './associationGraph'
import { refKey } from './rules'
import { getType } from './model'

const props = defineProps({ owner:Number, focus:Boolean })
const emit = defineEmits(['center','type','behavior','rule','fn'])
const { model, editable } = inject('ontologyPoc')
const selected = ref(null)
const shown = ref(['behavior','rule','fn','action'])
const source = computed(()=>associations(model.value,props.owner,editable.value))
const counts = computed(()=>Object.keys(categories).filter(k=>k!=='object').map(kind=>({
  kind, name:categories[kind][0], color:categories[kind][1],
  count:source.value.nodes.filter(n=>n.kind===kind).length,
})))
const graph = computed(()=>visibleGraph(source.value,shown.value))
const node = computed(()=>source.value.nodes.find(n=>n.id===selected.value))
const edge = computed(()=>graph.value.edges.find(e=>e.id===selected.value))
watch(()=>props.owner,()=>{selected.value=null})
function toggle(kind) {
  const active = new Set(shown.value)
  if (active.has(kind)) {
    active.delete(kind)
    if (kind==='behavior') { active.delete('action'); active.delete('participant') }
  } else {
    active.add(kind)
    if (['action','participant'].includes(kind)) active.add('behavior')
  }
  shown.value = [...active]
  selected.value = null
}
function select(id) {
  const n = source.value.nodes.find(n=>n.id===id)
  if (n?.kind==='property' && !shown.value.includes('fn') && !shown.value.includes('rule')) {
    toggle(n.data.source==='DERIVED' ? 'fn' : 'rule')
  }
  if (n && n.kind!=='object' && !shown.value.includes(n.kind)) toggle(n.kind)
  selected.value = id
}
function open({kind,data}) {
  if (kind==='rule') emit('rule',refKey(data))
  else if (kind==='fn') emit('fn',data,data.owner)
  else if (kind==='participant') emit('center',data.id)
  else if (kind==='behavior' || kind==='action') {
    const b = kind==='behavior' ? data : model.value.behaviors.find(b=>b.owner===props.owner && b.actions.includes(data.id))
    emit('behavior',getType(model.value,b.owner),b,kind==='action'?data:null)
  } else emit('type',props.owner)
}
</script>

<template>
  <div class="association">
    <section class="stage">
      <div class="filters">
        <el-select :model-value="owner" aria-label="中心对象" filterable @change="emit('center',$event)">
          <el-option v-for="t in model.types" :key="t.id" :label="t.name" :value="t.id" />
        </el-select>
        <button v-for="c in counts" :key="c.kind" :aria-pressed="shown.includes(c.kind)" :disabled="!c.count"
          :title="(shown.includes(c.kind)?'隐藏':'显示')+c.name" @click="toggle(c.kind)">
          <i :style="{background:c.color}"></i>{{c.name}} <span>{{c.count}}</span>
        </button>
      </div>
      <div class="space">
        <OntologyGraph3D :key="owner" schema association :graph="graph" :selected-node-id="node?.id"
          :selected-edge-id="edge?.id" @select-node="select" @select-edge="select" @clear="selected=null" />
      </div>
    </section>
    <AssociationDetail v-if="!focus" :key="selected || owner" :graph="source" :node="node || source.nodes[0]"
      :edge="edge" @select="select" @open="open" @center="emit('center',$event)" />
  </div>
</template>

<style scoped>
.association { position:absolute; inset:0; display:flex; min-height:0; }
.stage { flex:1; min-width:0; display:flex; flex-direction:column; }
.filters { display:flex; align-items:center; gap:6px; flex-wrap:wrap; padding:8px 14px 12px; }
.filters .el-select { width:148px; margin-right:7px; }
button { display:flex; align-items:center; gap:5px; border:1px solid #e2e8f0; background:white; border-radius:7px; font:inherit; font-size:13px; padding:6px 9px; color:#5b6980; cursor:pointer; }
i { width:9px; height:9px; border-radius:50%; }
button[aria-pressed=true]:enabled { color:#203959; background:#f0f5ff; border-color:#d3e2fa; }
button:disabled { opacity:.52; cursor:default; }
button:hover:enabled { border-color:#7faaff; }
span { color:#607391; font-size:12px; }
.space { flex:1; position:relative; }
@container canvas (max-width:1050px) {
  .filters {gap:4px; padding:6px 10px 10px;}
  button {padding:6px; font-size:12px}
  .filters .el-select {width:125px; margin-right:2px}
}
</style>
