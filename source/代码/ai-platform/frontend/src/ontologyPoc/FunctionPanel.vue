<script setup>
import { ref, inject, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { onBeforeRouteLeave } from 'vue-router'
import { Delete, Aim } from '@element-plus/icons-vue'
import OntologyGraph3D from '../components/OntologyGraph3D.vue'
import { latest, changeCheck } from './rules'
import { isPaidFunction, balance as remaining } from './behaviors'
import { propertyTypes } from '../components/ontologyProperties'
import { clone, native, numeric, getType, samePath, pathsTo, signature, compute, validate, format, ops } from './model'

const { model, projection, editable, commit } = inject('ontologyPoc')
const emit = defineEmits(['saved', 'locate'])
const visible = ref(false), f = ref(), tab = ref(), rowId = ref()
const activePath = ref(), start = ref(), end = ref(), proposal = ref(70)
let initial
const owner = computed(() => getType(model.value, f.value.owner))
const target = computed(() => getType(model.value, f.value.target))
const rows = computed(() => projection.value.rows.filter(r => r.typeId === f.value.owner))
const inputs = computed(() => native(target.value))
const amounts = computed(() => inputs.value.filter(numeric))
const fields = computed(() => inputs.value.filter(p => p.dataType === 'DATE'))
const choices = computed(() => pathsTo(model.value, f.value.owner, f.value.target).sort((a,b) => a.length-b.length))
const sig = computed(() => signature(model.value, f.value))
const statusValues = computed(() => [...new Set(projection.value.rows.filter(r => r.typeId === f.value.target)
  .map(r => r.values[f.value.filter]).filter(v => v != null).map(String))])
const derived = computed(() => owner.value.properties.filter(p => p.source === 'DERIVED'))
const compatible = p => p.dataType === sig.value.dataType && (p.unit || '') === sig.value.unit
const selected = path => f.value.paths.some(p => samePath(p,path))
const graph = computed(() => ({
  nodes: model.value.types.map(t => ({ id:t.id, typeId:t.id, name:t.name, color:t.color, propertyCount:t.properties.length })),
  edges: model.value.relations.map(r => ({ id:r.id, source:r.srcTypeId, target:r.dstTypeId, relationName:r.name })),
}))
const rel = id => model.value.relations.find(r => r.id === id)
const pathLabel = path => [owner.value.name,...path.map(id => getType(model.value,rel(id).dstTypeId).name)].join(' → ')
const dirty = computed(() => visible.value && JSON.stringify(f.value) !== initial)
const result = computed(() => compute(model.value,projection.value,{ ...f.value, from:start.value, until:end.value },rowId.value))
const amount = computed(() => rows.value.find(r => r.id === rowId.value)?.values.amount)
const canSimulate = computed(() => isPaidFunction(model.value,f.value))
const ruleUses = computed(()=>model.value.rules.map(latest).filter(r=>r?.fnId && r.fnId===f.value.id))
const usedBy = computed(() => model.value.behaviors.filter(b => b.functions.includes(f.value.id)))
const changeRule = computed(()=>ruleUses.value.find(r=>r.kind==='change'))
const judgment = computed(()=>changeRule.value && changeCheck(changeRule.value,proposal.value,result.value.value))
const balance = computed(() => remaining(proposal.value, result.value.value))
const rawField = computed(() => target.value.mapping?.columns?.[f.value.operation === 'COUNT' ? f.value.key : f.value.value])
function chooseTarget() {
  Object.assign(f.value,{
    paths:choices.value.slice(0,1), key:(inputs.value.find(p => p.identity) || inputs.value[0])?.code || '',
    operation:amounts.value.length ? 'SUM' : 'COUNT', value:amounts.value[0]?.code || '',
    date:fields.value[0]?.code || '', filter:'', equals:'', bind:'', from:'', until:'',
  })
  start.value = end.value = ''
  activePath.value = choices.value[0]
}
function open(fn, ownerId, node) {
  f.value = fn ? clone(fn) : { owner:ownerId, name:'', code:'', target:ownerId }
  if (!fn) chooseTarget()
  rowId.value = node?.id || rows.value.find(r => r.name === 'CT-2026-007')?.id || rows.value[0]?.id
  activePath.value = f.value.paths.slice().sort((a,b) => b.length-a.length)[0]
  start.value = f.value.from
  end.value = f.value.until
  proposal.value = 60
  tab.value = fn ? 'trial' : 'config'
  initial = JSON.stringify(f.value)
  visible.value = true
}
defineExpose({ open })
function toggle(path, checked) {
  if (checked) f.value.paths.push(path)
  else f.value.paths = f.value.paths.filter(p => !samePath(p,path))
  activePath.value = checked ? path : f.value.paths[0]
}
function pickEdge(id) {
  const options = choices.value.filter(path => path.includes(Number(id)))
  if (!options.length) return ElMessage.info('该关系不在当前输入与计算对象之间')
  const index = options.findIndex(p => samePath(p,activePath.value || []))
  activePath.value = options[(index + 1) % options.length]
  if (tab.value === 'config' && editable.value && !selected(activePath.value)) toggle(activePath.value,true)
}
function pickNode(id) {
  if (tab.value !== 'config' || !editable.value) return ElMessage.info('在函数定义中点选节点，可更换计算对象')
  if (Number(id) !== f.value.target) {
    f.value.target = Number(id)
    chooseTarget()
  }
}
function changeOperation() {
  if (!derived.value.some(p => p.code === f.value.bind && compatible(p))) f.value.bind = ''
}
async function close() {
  if (dirty.value) {
    try { await ElMessageBox.confirm('函数定义尚未保存。', '放弃修改？', { confirmButtonText:'放弃修改', cancelButtonText:'继续编辑' }) }
    catch { return false }
  }
  visible.value = false
  return true
}
onBeforeRouteLeave(() => !visible.value || close())
async function locate() {
  if (await close()) emit('locate',rowId.value)
}
function save() {
  const data = clone(f.value)
  data.name = data.name.trim()
  data.code = data.code.trim()
  const error = validate(model.value,data)
  if (error) return ElMessage.warning(error)
  try {
    commit(m => {
      if (data.id) Object.assign(m.functions.find(x => x.id === data.id), data)
      else m.functions.push({ ...data, id:m.next++ })
    })
    emit('saved')
    ElMessage.success('函数定义已保存')
    visible.value = false
  } catch { /* 保留草稿 */ }
}
async function remove() {
  if (model.value.functions.find(x => x.id === f.value.id)?.bind) return ElMessage.warning('请先解除派生属性绑定并保存')
  try {
    await ElMessageBox.confirm('删除该函数定义？', '删除函数', {type:'warning',confirmButtonText:'删除',cancelButtonText:'取消'})
    commit(m => { m.functions = m.functions.filter(x => x.id !== f.value.id) })
    visible.value = false
    emit('saved')
  } catch { /* 取消 */ }
}
</script>

<template>
  <el-dialog v-model="visible" :before-close="close" destroy-on-close width="min(1150px, 96vw)" top="4vh"
    :title="f?.id ? '计算函数 · ' + f.name : '新建计算函数'" class="poc-function">
    <div v-if="f && owner && target" class="workspace">
      <div class="left">
        <div class="graph">
          <OntologyGraph3D schema picking-path :graph="graph" :path-ids="activePath" @select-edge="pickEdge" @select-node="pickNode" @clear="activePath = null" />
        </div>
        <div class="paths">
          <div class="heading">关系路径 <small>已选 {{ f.paths.length }} 条</small>
            <el-button link type="primary" size="small" @click="activePath = null">清除高亮</el-button>
          </div>
          <div class="path-list">
            <div v-for="path in choices" :key="path.join('/')" class="path" :class="{ active: activePath && samePath(path,activePath) }">
              <el-checkbox v-if="editable && tab === 'config'" :aria-label="pathLabel(path)" :model-value="selected(path)" @change="toggle(path,$event)" />
              <span v-else :class="{ on:selected(path) }">{{ selected(path) ? '✓' : '–' }}</span>
              <button :title="path.map(id => rel(id).name).join(' → ')" @click="activePath = path">{{ pathLabel(path) }}</button>
            </div>
            <p v-if="!choices.length">两个对象间缺少可用的有向关系。</p>
          </div>
          <p>{{ tab === 'config' && editable ? '点击图中节点更换计算对象，点连线选入路径。' : '点选路径或图中连线查看关联。' }}多路径须核对一致，按业务键去重。</p>
        </div>
      </div>
      <div class="right">
        <el-tabs v-model="tab">
          <el-tab-pane label="试算明细" name="trial" />
          <el-tab-pane label="函数定义" name="config" />
          <el-tab-pane label="引用与模拟" name="uses" />
        </el-tabs>
        <div class="scroll" :key="tab">
          <template v-if="tab !== 'config'">
            <div class="heading">{{ owner.name }} <small>输入实例</small>
              <el-button :icon="Aim" link type="primary" size="small" :disabled="!rowId" @click="locate">定位实例</el-button>
            </div>
            <el-select v-model="rowId" aria-label="输入实例" filterable placeholder="暂无映射实例">
              <el-option v-for="r in rows" :key="r.id" :label="r.name" :value="r.id" />
            </el-select>
            <div v-if="f.date" class="dates">
              <label>起始日期<el-date-picker v-model="start" value-format="YYYY-MM-DD" placeholder="不限" /></label>
              <label>截止日期（含）<el-date-picker v-model="end" value-format="YYYY-MM-DD" placeholder="不限" /></label>
            </div>
            <div v-if="f.date && f.owner === 1 && f.target === 5" class="presets">
              <small>对比付款日</small>
              <el-button v-for="d in ['2026-04-11','2026-04-13']" :key="d" size="small" :type="end === d ? 'primary' : 'default'" plain @click="end=d">{{ d.slice(5).replace('-',' 月 ') }} 日</el-button>
            </div>
            <div class="result" :class="{ warn: result.value == null }" aria-live="polite">
              <div>{{ f.name || '试算结果' }} <small>· {{ ops[f.operation] }}{{ f.filter ? ' · ' + f.equals : '' }}</small></div>
              <strong>{{ result.value == null ? result.state : format(result.value) }}</strong>
              <span v-if="result.value != null"> {{ result.unit }}</span>
              <div v-if="result.reason">{{ result.reason }}</div>
              <div v-else>{{ result.hits }} 次路径命中，按{{ inputs.find(p => p.code === f.key)?.name }}去重后计入 {{ result.details.length }} 笔</div>
            </div>
            <template v-if="tab === 'trial'">
              <div class="heading">计算明细 <small>点开单据核对路径</small></div>
              <el-collapse v-if="result.details.length">
                <el-collapse-item v-for="d in result.details" :key="d.key" :name="d.key">
                  <template #title>
                    <div class="detail"><b>{{ d.key }}</b><small>{{ d.date }}</small><strong>{{ format(d.value) }} {{ result.unit }}</strong></div>
                  </template>
                  <button v-for="(t,i) in d.traces" :key="i" class="trace" @click="activePath=t.path">{{ t.names.join(' → ') }}</button>
                  <p v-if="rawField">来源 {{ target.mapping.table }}.{{ rawField.field }} · {{ d.row.raw[rawField.field] }}{{ f.operation === 'COUNT' ? '' : ' × ' + rawField.factor }}</p>
                </el-collapse-item>
              </el-collapse>
              <p v-else>暂无可计入的单据。</p>
              <p v-if="rawField">来源 {{ target.mapping.table }}.{{ rawField.field }}<br>试算日期只影响本次预览，实例使用函数定义中的默认日期。</p>
            </template>
            <template v-else>
              <div class="heading">引用此函数的规则</div>
              <p>{{ruleUses.map(r=>r.name+' · V'+r.v).join('、') || '暂无规则引用'}}</p>
              <div class="heading">关联行为</div>
              <p>{{ usedBy.map(b => b.name).join('、') || '暂无行为引用' }}</p>
              <div class="heading">派生属性</div>
              <p>{{ f.bind ? owner.name + ' / ' + derived.find(p => p.code === f.bind)?.name : '暂未绑定，可在函数定义中选择。' }}</p>
              <template v-if="canSimulate">
                <div class="heading">合同变更试算 <small>示例规则 · 只读</small></div>
                <p>{{ changeRule ? changeRule.name+' · V'+changeRule.v : '未关联变更规则' }}。试算引用当前函数的返回值，不修改合同。</p>
                <div class="sim">原合同金额 <b>{{ format(amount) }} 万元</b></div>
                <div class="sim">拟变更金额（万元）<el-input-number v-model="proposal" :min="0" :precision="2" :controls="false" aria-label="拟变更金额" /></div>
                <div class="sim">变更后余额 <b>{{ format(balance) }} {{ balance == null ? '' : '万元' }}</b>
                  <small v-if="judgment" :title="judgment.reason">{{ judgment.state }}</small>
                </div>
              </template>
              <p v-else>暂无适用的示例规则。</p>
            </template>
          </template>
          <el-form v-else label-position="top" :disabled="!editable" @submit.prevent>
            <div class="pair">
              <el-form-item label="函数名称" required><el-input v-model="f.name" maxlength="60" /></el-form-item>
              <el-form-item label="编码" required><el-input v-model="f.code" :disabled="!!f.id" maxlength="64" /></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="输入对象"><el-input disabled :model-value="owner.name" /></el-form-item>
              <el-form-item label="计算对象"><el-select v-model="f.target" @change="chooseTarget">
                <el-option v-for="t in model.types" :key="t.id" :label="t.name" :value="t.id" />
              </el-select></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="聚合方式"><el-select v-model="f.operation" @change="changeOperation">
                <el-option v-for="(label,key) in ops" :key="key" :value="key" :label="label" />
              </el-select></el-form-item>
              <el-form-item label="聚合字段"><el-select v-model="f.value" :disabled="f.operation==='COUNT'" @change="changeOperation">
                <el-option v-for="p in amounts" :key="p.code" :value="p.code" :label="p.name" />
              </el-select></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="过滤字段"><el-select v-model="f.filter" clearable placeholder="不过滤" @change="f.equals=''">
                <el-option v-for="p in inputs" :key="p.code" :value="p.code" :label="p.name" />
              </el-select></el-form-item>
              <el-form-item label="等于"><el-select v-model="f.equals" :disabled="!f.filter" filterable allow-create default-first-option placeholder="选择或输入">
                <el-option v-for="v in statusValues" :key="v" :value="v" />
              </el-select></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="按此字段去重"><el-select v-model="f.key">
                <el-option v-for="p in inputs" :key="p.code" :value="p.code" :label="p.name" />
              </el-select></el-form-item>
              <el-form-item label="时间字段"><el-select v-model="f.date" clearable placeholder="不限时间">
                <el-option v-for="p in fields" :key="p.code" :value="p.code" :label="p.name" />
              </el-select></el-form-item>
            </div>
            <div v-if="f.date" class="pair">
              <el-form-item label="默认起始日期"><el-date-picker v-model="f.from" value-format="YYYY-MM-DD" placeholder="不限" @change="start=f.from" /></el-form-item>
              <el-form-item label="默认截止日期（含）"><el-date-picker v-model="f.until" value-format="YYYY-MM-DD" placeholder="不限" @change="end=f.until" /></el-form-item>
            </div>
            <div class="pair">
              <el-form-item label="返回类型"><el-input disabled :model-value="[propertyTypes[sig.dataType],sig.unit].filter(Boolean).join(' · ')" /></el-form-item>
              <el-form-item label="绑定派生属性"><el-select v-model="f.bind" clearable placeholder="暂不绑定">
                <el-option v-for="p in derived" :key="p.code" :value="p.code" :label="p.name" :disabled="!compatible(p)" />
              </el-select></el-form-item>
            </div>
            <p>只读取原生字段，防止派生属性循环引用。返回类型和单位须与派生属性一致。</p>
          </el-form>
        </div>
      </div>
    </div>
    <template #footer>
      <div class="foot">
        <el-button v-if="editable && f?.id" :icon="Delete" link type="danger" @click="remove">删除函数</el-button>
        <span></span>
        <el-button @click="close">关闭</el-button>
        <el-button v-if="tab==='config'" @click="tab='trial'">预览试算</el-button>
        <el-button v-if="editable && (tab==='config' || dirty || !f?.id)" type="primary" @click="save">保存函数</el-button>
        <el-button v-else-if="editable" type="primary" @click="tab='config'">编辑定义</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.workspace { display:grid; grid-template-columns: minmax(0,1.2fr) minmax(395px,1fr); height:min(705px,calc(90vh - 134px)); gap:22px; font-size:14px; color:#25354e; }
.left,.right { min-height:0; min-width:0; display:flex; flex-direction:column; }
.graph { flex:1; position:relative; overflow:hidden; background:#0f192b; border-radius:11px; min-height:210px; }
.paths { padding:14px 0 0; }
.heading,.path,.foot,.detail,.sim,.presets { display:flex; align-items:center; gap:10px; }
.heading { font-weight:600; font-size:14px; margin:0 0 9px; }
.heading .el-button, .detail strong,.sim b,.sim .el-input-number { margin-left:auto; }
small,p { color:#62748d; font-size:12px; font-weight:400; }
p { line-height:1.6; margin:8px 0 0; overflow-wrap:anywhere; }
.path-list { max-height:134px; overflow:auto; }
.path { border-radius:7px; padding:0 9px; font-size:13px; color:#42516a; }
.path.active,.path:hover { color:#174fbe; background:#eff5ff; }
.path span { color:#8997ad; }
.path .on { color:#13775e; font-weight:650; }
button:not(.el-button) { text-align:left; border:0; font:inherit; background:none; color:inherit; padding:8px 0; cursor:pointer; flex:1; }
.scroll { padding:2px 12px 6px 0; overflow:auto; scrollbar-width:thin; }
.right :deep(.el-tabs__item) { font-weight:550; }
.right :deep(.el-tabs__header) { margin-bottom:17px; }
.right :deep(.el-date-editor.el-input) { width:100%; }
.right :deep(.el-form-item) { margin-bottom:12px; }
.right :deep(.el-form-item__label) { margin-bottom:5px; font-size:13px; }
.pair,.dates { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:12px; }
.dates { font-size:13px; margin:15px 0 10px; }
.dates label { display:grid; gap:7px; }
.presets .el-button { margin:0; }
.result { padding:14px 16px; font-size:13px; line-height:1.65; color:#295496; background:#eef5ff; border-radius:9px; margin:17px 0 20px; }
.result strong { font-size:29px; color:#194abb; font-variant-numeric:tabular-nums; }
.result.warn,.result.warn strong { color:#95550e; background:#fff7ec; }
.detail { width:100%; margin-right:12px; }
.detail strong { color:#224b9b; }
button.trace { display:block; padding:5px 0; color:#305999; font-size:12px; line-height:1.65; }
button.trace:hover { text-decoration:underline; }
.foot { gap:0; }
.foot span { flex:1; }
.sim { padding:10px 0; border-bottom:1px solid #e7ecf4; }
.sim .el-input-number { width:110px; }
p + .heading { margin-top:22px; }
@media(max-width:880px) {
  .workspace { grid-template-columns:1fr; overflow:auto; display:block; }
  .graph { flex:none; height:310px; }
  .right { margin-top:18px; }
}
</style>
