<script setup>
import { computed, ref, inject } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { onBeforeRouteLeave } from 'vue-router'
import { clone, columns, native, numeric, getType, project } from './model'
import { tables } from './sample'

const { model, editable, commit } = inject('ontologyPoc')
const emit = defineEmits(['saved'])
const visible = ref(false), draft = ref(), id = ref()
const entries = computed(() => [...draft.value.types, ...draft.value.relations])
const item = computed(() => entries.value.find(x => x.id === id.value))
const m = computed(() => item.value.mapping)
const preview = computed(() => project(draft.value))
const source = computed(() => getType(draft.value,item.value.srcTypeId))
const target = computed(() => getType(draft.value,item.value.dstTypeId))
const samples = computed(() => preview.value.rows.filter(r => r.typeId === id.value))
const joins = computed(() => preview.value.links.filter(e => e.relationTypeId === id.value))
const missing = computed(() => entries.value.filter(e => preview.value.problems[e.id].length))
const rowName = id => preview.value.rows.find(r => r.id === id)?.name
let initial
function prepare(t) {
  for (const p of native(t)) t.mapping.columns[p.code] ||= { field: '', factor: 1 }
}
function open(selected) {
  draft.value = clone(model.value)
  for (const t of draft.value.types) {
    t.mapping ||= { source: 'TABLE', table: '', key: '', columns: {} }
    prepare(t)
  }
  for (const r of draft.value.relations) r.mapping ||= { left: '', right: '' }
  initial = JSON.stringify(draft.value)
  id.value = selected.id
  visible.value = true
}
defineExpose({ open })
function changeTable() {
  m.value.key = ''
  m.value.columns = {}
  prepare(item.value)
  for (const r of draft.value.relations) {
    if (r.srcTypeId === id.value) r.mapping.left = ''
    if (r.dstTypeId === id.value) r.mapping.right = ''
  }
}
async function close() {
  if (JSON.stringify(draft.value) !== initial) {
    try { await ElMessageBox.confirm('本次修改的映射尚未保存。', '放弃修改？', { confirmButtonText: '放弃修改', cancelButtonText: '继续编辑' }) }
    catch { return false }
  }
  visible.value = false
  return true
}
onBeforeRouteLeave(() => !visible.value || close())
function save() {
  try {
    commit(next => {
      for (const t of [...next.types,...next.relations]) t.mapping = clone(entries.value.find(e => e.id === t.id).mapping)
    })
    emit('saved')
    visible.value = false
    ElMessage.success('映射已保存，样例数据已更新')
  } catch { /* 保留草稿 */ }
}
</script>

<template>
  <el-drawer v-model="visible" title="数据映射" :before-close="close" size="min(780px, 96vw)" destroy-on-close>
    <div v-if="item" class="mapping">
      <div class="note">采购样例 · 只读数据源<span>{{ missing.length ? missing.length + ' 项映射待处理' : '所有映射已配置' }}</span></div>
      <el-select v-model="id" aria-label="选择对象或关系" filterable>
        <el-option-group v-for="(list,index) in [draft.types,draft.relations]" :key="index" :label="index ? '关系类型' : '对象类型'">
          <el-option v-for="e in list" :key="e.id" :value="e.id" :label="e.name">
            {{ e.name }} <small v-if="preview.problems[e.id].length"> · 待处理</small>
          </el-option>
        </el-option-group>
      </el-select>
      <el-form :disabled="!editable" label-position="top" :key="id">
        <template v-if="item.properties">
          <h3>来源与身份标识</h3>
          <el-radio-group v-model="m.source">
            <el-radio-button value="TABLE">样例表</el-radio-button>
            <el-radio-button value="API">接口</el-radio-button>
            <el-radio-button value="DOC">文档</el-radio-button>
          </el-radio-group>
          <template v-if="m.source === 'TABLE'">
            <div class="pair">
              <el-form-item label="来源表">
                <el-select v-model="m.table" clearable placeholder="选择样例表" @change="changeTable">
                  <el-option v-for="(rows,name) in tables" :key="name" :value="name" :label="name">{{ name }} · {{ rows.length }} 行</el-option>
                </el-select>
              </el-form-item>
              <el-form-item label="身份键">
                <el-select v-model="m.key" clearable placeholder="选择唯一且非空的字段">
                  <el-option v-for="key in columns(item)" :key="key" :value="key" />
                </el-select>
              </el-form-item>
            </div>
            <h3>属性映射</h3>
            <div class="fields header"><span>业务属性</span><span>来源字段</span><span>换算系数</span><span>首行预览</span></div>
            <div class="fields" v-for="p in native(item)" :key="p.code">
              <span>{{ p.name }}<small v-if="p.unit"> ({{ p.unit }})</small></span>
              <el-select v-model="m.columns[p.code].field" clearable placeholder="待绑定" size="small">
                <el-option v-for="key in columns(item)" :key="key" :value="key" />
              </el-select>
              <el-input-number v-if="numeric(p)" v-model="m.columns[p.code].factor" :controls="false" :min="0.00000001" :value-on-clear="1" size="small" />
              <span v-else>—</span>
              <span>{{ samples[0]?.values[p.code] ?? '—' }}</span>
            </div>
            <p>数值按来源值乘以换算系数。样例金额以元记录，换算为万元时填 0.0001。派生属性由函数提供。</p>
          </template>
          <el-form-item v-else label="来源说明">
            <el-input v-model="m.description" placeholder="记录接口或文档名称。当前尚未接入，不读取数据。" />
          </el-form-item>
        </template>
        <template v-else>
          <h3>关联条件</h3>
          <div class="pair join">
            <el-form-item :label="source.name + ' · 源端字段'">
              <el-select v-model="m.left" clearable placeholder="选择关联键">
                <el-option v-for="key in columns(source)" :key="key" :value="key" />
              </el-select>
              <small>{{ source.mapping?.table || '待绑定' }}</small>
            </el-form-item>
            <b>＝</b>
            <el-form-item :label="target.name + ' · 目标端字段'">
              <el-select v-model="m.right" clearable placeholder="选择关联键">
                <el-option v-for="key in columns(target)" :key="key" :value="key" />
              </el-select>
              <small>{{ target.mapping?.table || '待绑定' }}</small>
            </el-form-item>
          </div>
          <p>按两端字段相等关联，跳过空值。只影响当前关系的样例连线。</p>
        </template>
      </el-form>
      <el-alert v-if="preview.problems[id].length" type="warning" :closable="false" :title="preview.problems[id].join('、')" />
      <h3>映射预览 <small>{{ item.properties ? samples.length + ' 条实例' : joins.length + ' 条关系' }}</small></h3>
      <el-table v-if="item.properties" :data="samples" max-height="252" size="small" empty-text="暂无可预览的实例">
        <el-table-column v-for="p in native(item)" :key="p.code" :label="p.name + (p.unit ? ' (' + p.unit + ')' : '')" min-width="124">
          <template #default="{row}">{{ row.values[p.code] ?? '—' }}</template>
        </el-table-column>
      </el-table>
      <el-table v-else :data="joins" max-height="325" size="small" empty-text="暂无匹配的关系">
        <el-table-column :label="source.name"><template #default="{row}">{{ rowName(row.source) }}</template></el-table-column>
        <el-table-column prop="relationName" label="关系" />
        <el-table-column :label="target.name"><template #default="{row}">{{ rowName(row.target) }}</template></el-table-column>
      </el-table>
    </div>
    <template #footer>
      <el-button @click="close">关闭</el-button>
      <el-button type="primary" v-if="editable" @click="save">保存映射</el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.mapping { color:#334155; font-size:14px; }
.note { display:flex; justify-content:space-between; margin-bottom:10px; color:#52637d; }
h3 { font-size:15px; color:#122039; margin:24px 0 12px; }
small,p { font-size:12px; color:#63748e; font-weight:400; }
p { line-height:1.6; }
.pair,.fields { display:grid; gap:12px; align-items:center; }
.pair { grid-template-columns:1fr 1fr; margin-top:15px; }
.pair :deep(.el-form-item) { margin:0; }
.pair.join { grid-template-columns:1fr auto 1fr; }
.fields { grid-template-columns:1fr 1.6fr minmax(86px,.8fr) 1fr; border-bottom:1px solid #e7ecf4; padding:10px 6px; font-size:13px; overflow-wrap:anywhere; }
.header { color:#53657f; background:#f5f7fb; }
.fields .el-input-number { width:100%; }
</style>
