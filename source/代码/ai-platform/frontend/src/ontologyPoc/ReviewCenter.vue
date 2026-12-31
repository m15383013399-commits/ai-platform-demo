<script setup>
import { ref, computed, inject, watch, onBeforeUnmount } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, VideoPlay, Delete } from '@element-plus/icons-vue'
import { clone } from './model'
import { statuses, settlement, defaultRule, defaultPlan, kinds, latest, version, saveVersion, checkDefinition, involved, label, refKey } from './rules'
import { runPlan,runRule } from './checks'
import RuleEditor from './RuleEditor.vue'
import PlanEditor from './PlanEditor.vue'
import CheckReport from './CheckReport.vue'

const { model, editable, projection, commit }=inject('ontologyPoc')
const emit=defineEmits(['type'])
const visible=ref(false), section=ref('rules'), editing=ref(false), d=ref(), options=ref({})
const report=ref(), history=ref(false), kept=ref(false), filter=ref(null)
const titles={rules:'规则管理',plans:'检查方案',reports:'检查记录'}
const isRule=computed(()=>section.value==='rules')
const noun=computed(()=>isRule.value?'规则':'方案')
const list=computed(()=>model.value[section.value].filter(rec=>section.value==='reports'||(!filter.value||involved(model.value,rec.draft||latest(rec)).has(filter.value))&&(editable.value||latest(rec))))
const record=computed(()=>list.value.find(r=>r.id===d.value?.id))
const preview=computed(()=>!!d.value && (isRule.value || !!d.value.items.length))
let initial
const dirty=computed(()=>visible.value && editing.value && JSON.stringify(d.value)!==initial)
function display(def,edit=false) {
  editing.value=edit
  d.value=def?clone(def):null
  if (!def) return
  if (edit) {
    d.value.v=0
    if (isRule.value && d.value.fnId) d.value.fn=clone(model.value.functions.find(f=>f.id===d.value.fnId)||null)
  }
  initial=JSON.stringify(d.value)
  options.value={ statuses:isRule.value?[...statuses]:[...def.statuses],until:def.until||'',optional:def.items?.filter(i=>!i.required).map(i=>i.id)||[],paid:80,proposed:70 }
}
function load(tab,def,type) {
  section.value=tab
  filter.value=type||null
  report.value=null
  const first=list.value[0]
  display(tab==='reports'?null:def || (editable.value && first?.draft) || latest(first))
}
function open(tab='rules',type=null,key=null) {
  const target=key && model.value.rules.flatMap(x=>editable.value && x.draft ? [...x.versions,x.draft] : x.versions).find(r=>refKey(r)===key)
  load(tab,target,type)
  visible.value=true
}
defineExpose({open})
async function confirm() {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm('本次修改尚未保存。','放弃修改？',{confirmButtonText:'放弃修改',cancelButtonText:'继续编辑'})
    return true
  } catch { return false }
}
async function close() {
  if (!await confirm()) return false
  visible.value=false
  return true
}
onBeforeRouteLeave(()=>!visible.value || close())
function unload(e){ e.preventDefault(); e.returnValue='' }
watch(dirty,on=>on?window.addEventListener('beforeunload',unload):window.removeEventListener('beforeunload',unload))
onBeforeUnmount(()=>window.removeEventListener('beforeunload',unload))
async function navigate(tab,def,type) {
  if (await confirm()) load(tab,def,type)
}
async function create() {
  if (!await confirm()) return
  const next=isRule.value ? defaultRule(model.value,filter.value?'number':'match',filter.value||undefined) : defaultPlan(model.value)
  if (filter.value) next.field=model.value.types.find(t=>t.id===filter.value)?.properties.find(p=>p.source!=='DERIVED' && ['INTEGER','DECIMAL'].includes(p.dataType))?.code || ''
  display(next,true)
}
function pick(v) { display(v?version(list.value,d.value.id,v):record.value.draft) }
function save(publish) {
  try {
    const result=commit(next=>saveVersion(next,section.value,d.value,publish))
    filter.value=null
    display(result)
    ElMessage.success(publish?'已发布 V'+result.v+'，原有引用保持不变':'草稿已保存')
  } catch { /* 存储层提示 */ }
}
async function discard() {
  const id=d.value.id
  try {
    await ElMessageBox.confirm('删除尚未发布的草稿，已发布版本不受影响。','删除草稿',{confirmButtonText:'删除草稿',cancelButtonText:'取消'})
    commit(m=>{
      const rec=m[section.value].find(r=>r.id===id)
      rec.draft=null
      if (!rec.versions.length) m[section.value]=m[section.value].filter(r=>r.id!==id)
    })
    load(section.value)
  } catch { /* 取消 */ }
}
function run() {
  try {
    if (editing.value||!d.value.v) checkDefinition(model.value,section.value,d.value)
    const trial=isRule.value?runRule:runPlan
    report.value=trial(model.value,projection.value,d.value,options.value)
    kept.value=false
    history.value=false
  } catch (e) { ElMessage.warning(e.message) }
}
function keep() {
  try {
    commit(m=>{m.reports.unshift({...clone(report.value),id:m.next++})})
    kept.value=true
    ElMessage.success('已保存本次检查快照')
  } catch { /* 存储层提示 */ }
}
async function deleteReport(id) {
  try {
    await ElMessageBox.confirm('删除本次检查记录及其证据快照？','删除记录',{confirmButtonText:'删除',cancelButtonText:'取消'})
    commit(m=>{m.reports=m.reports.filter(r=>r.id!==id)})
  } catch { /* 取消 */ }
}
</script>

<template>
  <el-dialog v-model="visible" :before-close="close" destroy-on-close width="min(1240px,96vw)" top="3vh" aria-label="采购检查">
    <template #header>
      <div class="tabs">
        <button v-for="(title,key) in titles" :key="key" :class="{active:key===section}" @click="navigate(key)">{{title}}</button>
        <span>采购管理</span>
      </div>
    </template>
    <div class="review">
      <CheckReport v-if="report" :report="report" :history="history" :can-keep="editable && !history && !kept && !isRule && !!report.v"
        @keep="keep" @back="report=null" />
      <div class="records" v-else-if="section==='reports'">
        <p>检查记录保留运行当时的规则版本、计算结果和单据证据。重新检查会读取当前样例与映射。</p>
        <el-empty v-if="!list.length" description="运行已发布的方案后，可在结果页保存检查记录。" />
        <div class="record" v-for="r in list" :key="r.id">
          <div><b>{{r.name}} · V{{r.v}}</b><small>{{new Date(r.created).toLocaleString('zh-CN')}} · {{r.groups.length}} 条规则 · {{r.scope.entries.length}} 条入口记录</small></div>
          <el-button @click="history=true;report=r">查看快照</el-button>
          <el-button type="primary" plain @click="navigate('plans',version(model.plans,r.planId,r.v))">打开原方案</el-button>
          <el-button v-if="editable" text :icon="Delete" aria-label="删除记录" @click="deleteReport(r.id)" />
        </div>
      </div>
      <div v-else class="layout">
        <aside>
          <div class="catalog">{{isRule?'规则库':'方案列表'}} <small>{{list.length}}</small>
            <el-button v-if="editable" type="primary" link size="small" :icon="Plus" @click="create">新建{{noun}}</el-button>
          </div>
          <el-tag v-if="filter" closable @close="filter=null">{{label(model,filter)}}</el-tag>
          <button v-for="rec in list" :key="rec.id" class="entry" :class="{picked:rec.id===d?.id}"
            @click="navigate(section,editable && rec.draft || latest(rec),filter)">
            <b>{{(editable && rec.draft || latest(rec)).name}}</b>
            <small>{{isRule?kinds[(editable && rec.draft || latest(rec)).kind]:(editable && rec.draft || latest(rec)).items.length+' 条规则'}}
              <span v-if="latest(rec)"> · V{{latest(rec).v}}</span><em v-if="editable && rec.draft"> 草稿</em>
            </small>
          </button>
        </aside>
        <main v-if="d">
          <div class="title">
            <div><b>{{ d.name || '新建'+noun }}</b><small>{{d.code}}</small></div>
            <span v-if="editing" class="editing-label">编辑草稿</span>
            <template v-else>
              <el-select style="width:138px" :model-value="d.v" aria-label="查看版本" @change="pick">
                <el-option v-if="editable && record?.draft" :value="0" label="草稿" />
                <el-option v-for="r in record?.versions" :key="r.v" :value="r.v" :label="'V'+r.v+' · 已发布'" />
              </el-select>
              <el-button v-if="editable" :icon="Edit" :disabled="!!(d.v && record?.draft)" @click="display(d,true)">{{d.v?'基于此版编辑':'编辑草稿'}}</el-button>
              <el-button v-if="editable && !d.v" :icon="Delete" text aria-label="删除草稿" @click="discard" />
            </template>
          </div>
          <div class="content-area" :key="[section,d.id,d.v,editing].join('/')">
            <RuleEditor v-if="isRule" :d="d" :editing="editing" @type="visible=false;emit('type',$event)" @plan="navigate('plans',$event)" />
            <PlanEditor v-else :d="d" :editing="editing" :options="options" @rule="navigate('rules',$event)" />
          </div>
          <div class="foot">
            <template v-if="isRule && !editing">
              <template v-if="d.kind==='change'">
                <label>已付（万）<el-input-number v-model="options.paid" :controls="false" :min="0" /></label>
                <label>拟改（万）<el-input-number v-model="options.proposed" :controls="false" :min="0" /></label>
              </template>
              <template v-else-if="d.kind!=='number'||d.owner===settlement(model)?.id">
                <el-select v-model="options.statuses" multiple collapse-tags aria-label="试算状态" style="width:175px" placeholder="试算状态">
                  <el-option v-for="s in statuses" :key="s" :value="s" />
                </el-select>
                <el-date-picker v-model="options.until" value-format="YYYY-MM-DD" placeholder="付款截止日（含）" />
              </template>
            </template>
            <span class="space"></span>
            <el-button v-if="editing" @click="navigate(section,record?.draft||latest(record),filter)">取消</el-button>
            <el-button v-if="editing" @click="save(false)">保存草稿</el-button>
            <el-button v-if="!editing && preview" type="primary" :icon="VideoPlay" @click="run">{{isRule?'试算规则':'运行检查'}}</el-button>
            <el-button v-if="editable && (editing || !d.v)" :type="editing?'primary':'default'" @click="save(true)">发布 V{{(record?.versions.length||0)+1}}</el-button>
          </div>
        </main>
        <el-empty v-else description="暂无定义" />
      </div>
    </div>
  </el-dialog>
</template>
<style scoped>
.review { color:#1f344e; height:min(805px,calc(93vh - 91px)); font-size:14px; min-height:0; }
.tabs,.title,.foot,.catalog,.record { display:flex; align-items:center; gap:10px; }
.tabs { gap:26px; }
.tabs span,small { color:#65778f; font-size:12px; line-height:1.6; font-weight:400; }
.tabs span { margin-left:auto; padding-right:22px; }
.tabs button,.entry { cursor:pointer; border:0; background:none; color:#495b76; text-align:left; font:inherit; }
.tabs button { font-size:16px; font-weight:600; padding:0 0 7px; border-bottom:2px solid transparent; }
.tabs button.active { color:#225ad0; border-color:#3268e6; }
.layout { display:grid; grid-template-columns:235px minmax(0,1fr); height:100%; border-radius:12px; overflow:hidden; border:1px solid #e1e9f2; }
aside { padding:14px 10px; background:#f7f9fd; border-right:1px solid #e1e9f2; overflow:auto; }
.catalog { margin:3px 8px 14px; font-weight:600; }
.catalog .el-button { margin-left:auto; }
.entry { width:100%; line-height:1.55; padding:13px; border-radius:8px; margin:4px 0; overflow-wrap:anywhere; }
.entry small,.title small,.record small { display:block; margin-top:4px; }
.entry:hover,.entry.picked { background:#e6efff; color:#154eb7; }
.entry em { color:#a1590f; font-style:normal; }
main { min-height:0; min-width:0; display:flex; flex-direction:column; padding:0 22px; }
.title { padding:18px 0; border-bottom:1px solid #ebeff6; }
.title div:first-child,.record div { flex:1; overflow-wrap:anywhere; }
.title b { font-size:18px; }
.content-area { overflow:auto; flex:1; padding:18px 8px 18px 0; scrollbar-width:thin; }
.content-area :deep(.two) { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:0 18px; }
.content-area :deep(.el-form-item) { margin-bottom:14px; }
.content-area :deep(.el-form-item__label) { font-size:13px; margin-bottom:4px; }
.foot { flex-wrap:wrap; border-top:1px solid #e8edf5; padding:14px 0; }
.foot .el-input-number { width:94px; }
.foot :deep(.el-date-editor.el-input) { width:186px; }
.editing-label { font-size:12px; color:#65778f; }
.space { flex:1; }
.foot .el-button,.title .el-button { margin-left:0; }
.records { overflow:auto; height:100%; }
.record { border-top:1px solid #e8edf5; padding:14px 0; }
@media(max-width:1040px) { .layout {grid-template-columns:188px minmax(0,1fr);} main {padding:0 10px;} .title {flex-wrap:wrap;} }
</style>
