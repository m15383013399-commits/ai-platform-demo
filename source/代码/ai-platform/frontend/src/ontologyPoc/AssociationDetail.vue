<script setup>
import { computed, inject } from 'vue'
import { ArrowRight, Back } from '@element-plus/icons-vue'
import { label } from './rules'
import { ops } from './model'

const props = defineProps({ graph:Object, node:Object, edge:Object })
defineEmits(['select','open','center'])
const { model } = inject('ontologyPoc')
const root = computed(()=>props.graph.nodes[0])
const item = computed(()=>props.node.data)
const byId = id => props.graph.nodes.find(n=>n.id===id)
const rows = computed(()=>{
  if (props.edge) return [props.edge.source,props.edge.target].map((id,i)=>({other:byId(id),text:i?'终点':'起点'}))
  const relevant = props.graph.edges.filter(e=>[e.source,e.target].includes(props.node.id))
  return relevant.sort((a,b)=>Number(a.relationName==='参与')-Number(b.relationName==='参与')).map(e=>{
    const out = e.source===props.node.id
    return {other:byId(out?e.target:e.source),text:out?e.relationName+' →':'← '+e.relationName}
  })
})
const detail = computed(()=>{
  const d = item.value
  const name = id=>label(model.value,id)
  const field = (id,code)=>model.value.types.find(t=>t.id===id)?.properties.find(p=>p.code===code)?.name
  switch (props.node.kind) {
    case 'rule': return [['检查对象',name(d.owner)],['证据属性',field(d.owner,d.field)],['依据',d.basis],
      ['函数快照',d.fn?.name],['命中提示',d.hit]]
    case 'behavior': return [['主体对象',name(d.owner)],['参与对象',d.participants?.map(name).join('、')],
      ['操作角色',d.actors.join('、')],['状态变化',[d.before,d.after].filter(Boolean).join(' → ')]]
    case 'action': return [['操作角色',d.roles.join('、')],['审批要求',d.approval],['执行能力',d.binding || '未绑定'],['回执',d.receipt]]
    case 'fn': return [['输入对象',name(d.owner)],['计算对象',name(d.target)],['汇总方式',ops[d.operation]],
      ['去重依据',field(d.target,d.key)],['结果属性',field(d.owner,d.bind)]]
    case 'property': return [['所属对象',root.value.name],['类型',d.dataType],['单位',d.unit],['来源',d.source==='DERIVED'?'派生属性':'原生属性']]
    default: return []
  }
})
const buttonText = {rule:'查看规则版本', behavior:'查看业务行为',action:'查看动作',fn:'查看与试算',participant:'以此对象为中心',property:'查看所属对象',object:'查看对象定义'}
</script>

<template>
  <aside>
    <button class="back" v-if="edge || node!==root" @click="$emit('select',null)"><el-icon><Back /></el-icon>返回{{root.name}}</button>
    <template v-if="edge">
      <small>关联关系</small>
      <h3>{{byId(edge.source).name}} → {{byId(edge.target).name}}</h3>
      <p v-if="edge.relationName==='引用快照'">已发布规则保留发布时的函数配置。函数节点展示当前定义。</p>
    </template>
    <template v-else>
      <small><i :style="{background:node.color}"></i>{{node.typeName}}</small>
      <h3>{{node.name}}</h3>
      <code>{{item.code}}</code>
      <p v-if="item.description || item.effect">{{item.description || item.effect}}</p>
      <dl v-if="detail.length">
        <template v-for="[k,v] in detail" :key="k">
          <template v-if="v"><dt>{{k}}</dt><dd>{{v}}</dd></template>
        </template>
      </dl>
      <el-button type="primary" plain @click="$emit('open',node)">{{buttonText[node.kind]}}</el-button>
      <el-button v-if="node.kind==='behavior' && item.owner!==root.data.id" link type="primary"
        @click="$emit('center',item.owner)">转到{{label(model,item.owner)}}</el-button>
    </template>
    <h4>{{edge ? edge.relationName : '直接关联 · '+rows.length}}</h4>
    <button class="row" v-for="row in rows" :key="row.text+row.other.id" @click="$emit('select',row.other.id)">
      <span>{{row.text}}</span><i :style="{background:row.other.color}"></i>
      <strong>{{row.other.name}}<small v-if="row.other.kind==='rule'">{{row.other.typeName}}</small></strong>
      <el-icon><ArrowRight /></el-icon>
    </button>
    <p v-if="!rows.length">该对象暂无关联，可从上方工具栏添加业务行为、规则或函数。</p>
  </aside>
</template>

<style scoped>
aside { width:288px; box-sizing:border-box; padding:16px 18px; overflow:auto; border-left:1px solid #e5ebf4; color:#20324b; font-size:13px; overflow-wrap:anywhere; }
small,.row,.back { display:flex; align-items:center; gap:7px; }
small,code,dt,span { font-size:12px; color:#62738b; }
i:not(.el-icon) { display:inline-block; width:9px; height:9px; border-radius:50%; flex:none; }
h3 { margin:8px 0 4px; font-size:19px; line-height:1.4; }
code { display:block; margin-bottom:12px; }
h4 { border-top:1px solid #e8edf4; padding-top:16px; margin:18px 0 6px; font-size:14px; }
p { color:#52637a; line-height:1.7; }
dl { display:grid; grid-template-columns:60px 1fr; gap:8px; line-height:1.5; }
dd { margin:0; }
button:not(.el-button) { border:none; background:none; font:inherit; cursor:pointer; }
.back { color:#295ebe; margin-bottom:15px; padding:0; }
button.row { width:100%; text-align:left; padding:11px 2px; border-bottom:1px solid #eef2f7; color:#283d58; }
button.row:hover { color:#245ecc; background:#f5f8ff; }
.row .el-icon { margin-left:auto; }
span { min-width:48px; }
strong { font-weight:500; }
@container canvas (max-width:1050px) { aside { width:244px; padding:12px; } }
</style>
