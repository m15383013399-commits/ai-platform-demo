<script setup>
import { ref, inject, computed, watch, onBeforeUnmount } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Delete, ArrowRight, Right, Link, Edit } from '@element-plus/icons-vue'
import { clone, getType } from './model'
import { emptyAction, emptyBehavior, availability, roles, stages, isPaidFunction } from './behaviors'
import { ruleOptions, ruleName, refKey, allPublished, appliesTo } from './rules'
const emit=defineEmits(['rule'])
import ActionEditor from './ActionEditor.vue'
import ChangeTrial from './ChangeTrial.vue'

const { model, editable, commit } = inject('ontologyPoc')
const visible = ref(false), draft = ref(), ownerId = ref(), node = ref(), currentId = ref()
const tab = ref('actions'), editor = ref(), context = ref({}), reuse = ref(false), actionId = ref()
const owner = computed(() => getType(model.value,ownerId.value))
const list = computed(() => draft.value.behaviors.filter(b => b.owner === ownerId.value))
const current = computed(() => list.value.find(b => b.id === currentId.value))
const actions = computed(() => current.value.actions.map(id => draft.value.actions.find(a => a.id === id)))
const available = computed(() => draft.value.actions.filter(a => !current.value.actions.includes(a.id)))
const functions = computed(() => model.value.functions.filter(f => f.owner === ownerId.value))
const paid = computed(() => functions.value.find(f => current.value.functions.includes(f.id) && isPaidFunction(model.value,f)))
const isChange = computed(() => !!paid.value || (owner.value.code === 'PURCHASE_CONTRACT' && current.value.code === 'CHANGE_CONTRACT'))
const roleOptions = computed(() => [...new Set([...roles, ...current.value.actors, ...actions.value.flatMap(a => a.roles)])])
const stateOptions = computed(() => [...new Set([current.value.before,current.value.after,'待签订','已签订','履约中','已终止','已完成'].filter(Boolean))])
const stageOptions = computed(() => [...new Set([...stages,...actions.value.map(a => a.stage).filter(Boolean)])])
const references = computed(() => [...new Set([...ruleOptions(model.value,ownerId.value).map(refKey),...current.value.rules])])
const linked = computed(()=>allPublished(model.value.rules).filter(r=>appliesTo(r,current.value)))
const pinned = computed(()=>linked.value.filter(r=>current.value.rules.includes(refKey(r))))
async function openRule(rule) {
  if(await close()) emit('rule',refKey(rule))
}
const previews = computed(() => actions.value.map(action => ({ action, ...availability(current.value,action,context.value) })))
const countUses = id => draft.value.behaviors.filter(b => b.actions.includes(id)).length
const removing = ref(null)
let initial, baseline
const dirty = computed(() => visible.value && JSON.stringify(draft.value) !== initial)
function select(b, mode) {
  reuse.value = false
  currentId.value = b?.id
  tab.value = mode || (b?.actions.length ? 'actions' : 'definition')
  context.value = { role:b?.actors[0] || roles[0], state:b?.before || '', stage:'草稿' }
}
function add() {
  const b = emptyBehavior(ownerId.value,draft.value.next++)
  draft.value.behaviors.push(b)
  select(b)
}
let requestedAction
function openAction() {
  if (requestedAction) editor.value?.open(requestedAction)
  requestedAction = null
}
function open(type, behavior, instance, create = false, action = null) {
  requestedAction = action
  baseline = model.value
  const { behaviors, actions, next } = baseline
  draft.value = clone({ behaviors, actions, next })
  initial = JSON.stringify(draft.value)
  ownerId.value = type.id
  node.value = instance
  if (editable.value && (create || !list.value.length)) add()
  else select(list.value.find(b => b.id === behavior?.id) || list.value[0])
  visible.value = true
}
defineExpose({open})
async function close() {
  if (editor.value && !await editor.value.close()) return false
  if (dirty.value) {
    try {
      await ElMessageBox.confirm('本次行为与动作的修改尚未保存。','放弃修改？',{confirmButtonText:'放弃修改',cancelButtonText:'继续编辑'})
    } catch { return false }
  }
  visible.value = false
  return true
}
onBeforeRouteLeave(() => !visible.value || close())
function warnUnload(e) { e.preventDefault(); e.returnValue = '' }
watch(() => dirty.value || editor.value?.dirty, v => {
  if (v) window.addEventListener('beforeunload',warnUnload)
  else window.removeEventListener('beforeunload',warnUnload)
})
onBeforeUnmount(() => window.removeEventListener('beforeunload',warnUnload))
function applyAction(action) {
  const d = draft.value
  const index = d.actions.findIndex(a => a.id === action.id)
  if (index < 0) {
    d.next++
    d.actions.push(action)
    current.value.actions.push(action.id)
  } else d.actions[index] = action
}
function addReference() {
  if (!available.value.some(a => a.id === actionId.value)) return
  current.value.actions.push(actionId.value)
  reuse.value = false
}
async function removeBehavior() {
  const b = current.value
  try {
    await ElMessageBox.confirm('移除「' + (b.name || '未命名行为') + '」后，已有动作仍可在其他行为中引用。','删除行为',{confirmButtonText:'删除',cancelButtonText:'取消'})
    draft.value.behaviors = draft.value.behaviors.filter(item => item.id !== b.id)
    select(list.value[0])
  } catch { /* 已取消 */ }
}
function removeAction(permanent) {
  const id = removing.value.id
  if (permanent && countUses(id) > 1) return
  current.value.actions = current.value.actions.filter(key => key !== id)
  if (permanent) draft.value.actions = draft.value.actions.filter(a => a.id !== id)
  removing.value = null
}
function save() {
  if (!editable.value) return
  const data = clone(draft.value)
  for (const b of data.behaviors) {
    b.name = b.name.trim()
    b.code = b.code.trim()
    b.rules = [...new Set(b.rules.map(name => name.trim()).filter(Boolean))]
    if (!b.name || !b.code) {
      select(b,'definition')
      return ElMessage.warning('请填写行为名称和编码')
    }
  }
  try {
    commit(m => {
      if (baseline !== model.value) throw Error('模型已更改，请重新打开')
      Object.assign(m,data)
    })
    visible.value = false
    ElMessage.success('业务行为和动作已保存')
  } catch { /* 保留未保存的定义 */ }
}
</script>

<template>
  <el-dialog v-model="visible" @opened="openAction" width="min(1100px,96vw)" top="4vh" destroy-on-close :before-close="close"
    :title="'业务行为 · ' + (owner?.name || '')">
    <div v-if="draft && owner" class="layout">
      <aside>
        <div class="nav-title">行为列表 <small>{{ list.length }}</small>
          <el-button v-if="editable" size="small" type="primary" link :icon="Plus" @click="add">新增</el-button>
        </div>
        <button v-for="b in list" :key="b.id" type="button" class="behavior-choice" :class="{picked:currentId===b.id}" @click="select(b)">
          <span><b>{{ b.name || '未命名行为' }}</b><small>{{ b.actions.length ? b.actions.length + ' 个动作' : '仅描述业务活动' }}</small></span>
          <el-icon><ArrowRight /></el-icon>
        </button>
        <div v-if="node" class="instance">当前实例<strong>{{ node.name }}</strong></div>
      </aside>
      <main v-if="current" :key="current.id">
        <div class="intro">
          <div class="name">
            <h3>{{ current.name || '新建业务行为' }}</h3>
            <small>{{ current.code }}</small>
            <el-button v-if="editable" text :icon="Delete" aria-label="删除行为" @click="removeBehavior" />
          </div>
          <p v-if="current.participants?.length && tab === 'actions'">参与对象 · {{ current.participants.map(id => getType(model,id)?.name).join('、') }}</p>
          <p v-if="current.description && tab === 'actions'">{{ current.description }}</p>
          <div class="flow" v-if="current.before || current.after">
            <span>{{ current.before || '不限状态' }}</span><el-icon><Right /></el-icon>
            <b>{{ current.name || '业务行为' }}</b><el-icon><Right /></el-icon>
            <span>{{ current.after || '状态不变' }}</span>
            <small>{{ current.outcome }}</small>
          </div>
        </div>
        <el-tabs v-model="tab">
          <el-tab-pane label="行为定义" name="definition" />
          <el-tab-pane :label="'业务动作 (' + actions.length + ')'" name="actions" />
          <el-tab-pane v-if="isChange" label="变更试算" name="trial" />
        </el-tabs>
        <div class="scroll" :key="tab">
          <el-form v-if="tab==='definition'" label-position="top" :disabled="!editable" @submit.prevent>
            <div class="pair">
              <el-form-item label="行为名称" required><el-input v-model="current.name" maxlength="60" placeholder="如 合同变更" /></el-form-item>
              <el-form-item label="行为编码" required><el-input v-model="current.code" maxlength="64" placeholder="如 CHANGE_CONTRACT" /></el-form-item>
            </div>
            <el-form-item label="业务含义"><el-input v-model="current.description" type="textarea" :autosize="{minRows:1,maxRows:3}" placeholder="何时发生，参与方要完成什么" /></el-form-item>
            <el-form-item label="参与对象">
              <el-select v-model="current.participants" multiple filterable placeholder="与主体共同参与的其他对象类型">
                <el-option v-for="t in model.types.filter(t => t.id !== ownerId)" :key="t.id" :label="t.name" :value="t.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="参与角色"><el-select v-model="current.actors" multiple filterable allow-create default-first-option placeholder="选择角色或输入后按回车">
              <el-option v-for="role in roleOptions" :key="role" :value="role" />
            </el-select></el-form-item>
            <div class="pair">
              <el-form-item label="前置状态"><el-input v-model="current.before" placeholder="不限状态" /></el-form-item>
              <el-form-item label="完成后状态"><el-input v-model="current.after" placeholder="状态不变" /></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="业务条件"><el-input v-model="current.condition" placeholder="记录所需依据、业务限制或其他前提" /></el-form-item>
              <el-form-item label="业务结果"><el-input v-model="current.outcome" placeholder="行为完成后形成的业务事实或结果" /></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="引用函数"><el-select v-model="current.functions" multiple placeholder="引用当前对象的计算函数" no-data-text="请先在对象中定义计算函数">
                <el-option v-for="f in functions" :key="f.id" :value="f.id" :label="f.name" />
              </el-select></el-form-item>
              <el-form-item label="引用已发布规则">
                <el-select v-model="current.rules" multiple filterable placeholder="选择规则版本">
                  <el-option v-for="r in references" :key="r" :value="r" :label="ruleName(model,r)" />
                </el-select>
              </el-form-item>
            </div>
          </el-form>
          <div v-if="tab==='definition' && linked.length" class="related">查看关联规则
            <el-button link type="primary" v-for="r in linked" :key="refKey(r)" @click="openRule(r)">{{r.name}} · V{{r.v}}</el-button>
          </div>
          <template v-if="tab==='actions'">
            <div v-if="actions.length" class="context">
              <label>模拟角色<el-select v-model="context.role" aria-label="模拟角色">
                <el-option v-for="r in roleOptions" :key="r" :value="r" />
              </el-select></label>
              <label>对象状态<el-select v-model="context.state" aria-label="对象状态" filterable allow-create default-first-option placeholder="不限状态">
                <el-option v-for="s in stateOptions" :key="s" :value="s" />
              </el-select></label>
              <label>申请状态<el-select v-model="context.stage" aria-label="申请状态">
                <el-option v-for="s in stageOptions" :key="s" :value="s" />
              </el-select></label>
            </div>
            <div class="section">
              <b>关联动作</b>
              <el-button v-if="editable" size="small" :icon="Link" :disabled="!available.length" @click="actionId=null; reuse=true">引用已有动作</el-button>
              <el-button v-if="editable" size="small" type="primary" :icon="Plus" @click="editor.open(emptyAction(draft.next))">新建动作</el-button>
            </div>
            <div v-if="!actions.length" class="empty">该行为仅描述业务活动，可以不配置执行动作。</div>
            <div v-for="{ action:a, label, tone, reason } in previews" :key="a.id" class="action">
              <button type="button" class="item" :aria-label="'查看动作 ' + a.name" @click="editor.open(a)">
                <span><b>{{ a.name }}</b><small>{{ a.params.length }} 项参数 · {{ a.approval }}{{ countUses(a.id)>1 ? ' · 共享' : '' }}</small></span>
                <span class="status"><b>{{ label }}</b><small>{{ reason }}</small></span>
              </button>
              <el-button text :icon="editable ? Edit : ArrowRight" :aria-label="'配置' + a.name" @click="editor.open(a)" />
              <el-button v-if="editable" text :icon="Delete" :aria-label="'移除' + a.name" @click="removing=a" />
            </div>
          </template>
          <ChangeTrial v-else-if="tab==='trial' && isChange" :fn="paid" :node="node" :rules="pinned" />
        </div>
        <ActionEditor ref="editor" :draft="draft" :behavior="current" @apply="applyAction" />
      </main>
      <div v-else class="empty">当前对象还没有业务行为。</div>
    </div>
    <template #footer>
      <div class="foot">
        <span>{{ !editable ? '只读模式' : dirty ? '更改尚未保存' : '' }}</span>
        <el-button @click="close">关闭</el-button>
        <el-button v-if="editable" type="primary" :disabled="!dirty" @click="save">保存更改</el-button>
      </div>
    </template>
  </el-dialog>
  <el-dialog :model-value="!!removing" title="移除动作" width="min(440px,90vw)" append-to-body @close="removing=null">
    <p v-if="removing">解除引用后，「{{ removing.name }}」仍可被其他行为复用。{{ countUses(removing.id)>1 ? '其他行为还在使用，暂不能删除定义。' : '' }}</p>
    <template #footer>
      <el-button @click="removing=null">取消</el-button>
      <el-button v-if="removing && countUses(removing.id)===1" type="danger" plain @click="removeAction(true)">删除动作定义</el-button>
      <el-button type="primary" @click="removeAction(false)">仅解除引用</el-button>
    </template>
  </el-dialog>
  <el-dialog v-model="reuse" title="引用已有动作" width="min(460px,90vw)" append-to-body destroy-on-close>
    <p>复用同一份动作定义，后续修改将同步到所有引用它的行为。</p>
    <el-select v-if="current" v-model="actionId" aria-label="选择已有动作" filterable placeholder="选择动作">
      <el-option v-for="a in available" :key="a.id" :value="a.id" :label="a.name">
        {{ a.name }} · {{ countUses(a.id) }} 个行为引用
      </el-option>
    </el-select>
    <template #footer>
      <el-button @click="reuse=false">取消</el-button>
      <el-button type="primary" :disabled="!actionId" @click="addReference">确认引用</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.layout { height:min(705px,calc(90vh - 132px)); display:grid; grid-template-columns:210px minmax(0,1fr); border:1px solid #e4eaf2; border-radius:12px; overflow:hidden; font-size:14px; color:#21314b; }
aside { background:#f6f8fc; border-right:1px solid #e3e9f4; padding:15px 10px; overflow:auto; }
.nav-title,.behavior-choice,.name,.flow,.section,.action,.item,.foot { display:flex; align-items:center; }
.nav-title { font-weight:600; gap:7px; margin:2px 8px 14px; }
.nav-title .el-button,.name .el-button { margin-left:auto; }
small,.foot span,.instance,.note { color:#64748b; font-size:12px; font-weight:400; line-height:1.6; }
button:not(.el-button) { font:inherit; color:inherit; border:0; background:none; cursor:pointer; text-align:left; }
.behavior-choice { width:100%; padding:12px; margin-bottom:4px; border-radius:9px; justify-content:space-between; }
.behavior-choice b,.item b,.instance strong { display:block; margin-bottom:4px; overflow-wrap:anywhere; }
.behavior-choice:hover,.action:hover { background:#f0f5fc; }
button.behavior-choice.picked { background:#e5eeff; color:#1957bf; }
.picked small { color:#3d64a7; }
.instance { margin:20px 9px; overflow-wrap:anywhere; }
main { display:flex; flex-direction:column; min-height:0; min-width:0; padding:20px 23px 0; }
.intro { max-height:32%; flex:none; overflow:auto; overflow-wrap:anywhere; }
.name { gap:10px; }
h3 { margin:0; color:#0f1e38; font-size:18px; }
p { line-height:1.6; margin:5px 0 13px; color:#52647c; }
.flow { gap:9px; padding:11px 13px; background:#f5f8fe; border-radius:8px; font-size:13px; margin:8px 0; flex-wrap:wrap; }
.flow .el-icon { color:#7592c9; }
.flow b { color:#1e5bc4; }
.flow small { margin-left:auto; }
.scroll { flex:1; overflow:auto; padding:2px 8px 16px 0; scrollbar-width:thin; }
.pair,.context { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:16px; }
.context { grid-template-columns:repeat(3,minmax(0,1fr)); }
.context label { color:#52647c; font-size:13px; display:grid; gap:7px; }
.section { margin:22px 0 8px; }
.section b,.foot span { margin-right:auto; }
.action { padding:5px 0; border-top:1px solid #e8edf5; }
.action .el-button { padding:5px; color:#537097; margin:0; }
.item { flex:1; min-width:0; gap:15px; justify-content:space-between; padding:9px 12px 9px 2px; }
.item .status { text-align:right; }
.item small { display:block; margin-top:3px; overflow-wrap:anywhere; }
.empty { text-align:center; color:#61738b; padding:44px 14px; background:#f7f9fc; border-radius:10px; align-self:center; }
.note { margin-top:14px; }
.related { display:flex; flex-wrap:wrap; gap:8px; font-size:13px; }
main :deep(.el-form-item) { margin-bottom:13px; }
main :deep(.el-form-item__label) { font-size:13px; margin-bottom:5px; }
@media(max-width:950px) { .layout { grid-template-columns:170px minmax(0,1fr); } main { padding:12px; } }
@media(max-width:700px) { .layout { display:block; overflow:auto; } aside { max-height:155px; } .pair,.context { grid-template-columns:1fr; } }
</style>
