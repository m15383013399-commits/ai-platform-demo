<script setup>
import { inject, computed, ref, watch, nextTick, onBeforeUnmount } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Right } from '@element-plus/icons-vue'
import * as ontologyApi from '../api/ontology'
import { propertyTypes } from './ontologyProperties'

const poc = inject('ontologyPoc', null)
const {
  createObjectType, updateObjectType, createRelationType, updateRelationType,
  createProperty, updateProperty,
} = poc?.api || ontologyApi

const props = defineProps({
  domainId: Number,
  types: { type: Array, required: true },
  editable: Boolean,
  palette: Array,
})
const emit = defineEmits(['saved'])
const visible = ref(false)
const saving = ref(false)
const form = ref({})
const nameInput = ref()
const kind = ref('object')
const editing = ref(false)
const ownerId = ref(null)
const owner = computed(() => props.types.find(t => t.id === ownerId.value))
const label = computed(() => ({ object: '对象类型', relation: '关系类型', property: '属性' })[kind.value])
const derived = computed(() => form.value.source === 'DERIVED')
let initial = ''
let domain
let id

function open(mode, item, typeId) {
  if (!props.editable) return
  if (mode === 'relation' && !props.types.length) return ElMessage.warning('请先创建对象类型')
  domain = props.domainId
  ownerId.value = typeId
  id = item?.id
  kind.value = mode
  editing.value = !!item
  const fields = { name: '', code: '', description: '' }
  if (mode === 'object') {
    fields.color = props.palette[props.types.length % props.palette.length]
  } else if (mode === 'relation') {
    fields.srcTypeId = typeId || props.types[0].id
    fields.dstTypeId = props.types.find(t => t.id !== fields.srcTypeId)?.id ?? null
  } else {
    Object.assign(fields, { dataType: 'TEXT', unit: '', source: 'NATIVE', required: false, identity: false })
  }
  for (const key of Object.keys(fields)) fields[key] = item?.[key] ?? fields[key]
  form.value = fields
  initial = JSON.stringify(fields)
  visible.value = true
  nextTick(() => nameInput.value?.focus())
}
defineExpose({ open })

const dirty = computed(() => visible.value && JSON.stringify(form.value) !== initial)
async function close() {
  if (saving.value) return false
  if (dirty.value) {
    try {
      await ElMessageBox.confirm('关闭后，这次填写的内容将丢失。', label.value + '尚未保存', {
        confirmButtonText: '放弃修改', cancelButtonText: '继续编辑', type: 'warning',
      })
    } catch { return false }
  }
  visible.value = false
  return true
}
function warnUnload(event) {
  event.preventDefault()
  event.returnValue = ''
}
watch(dirty, changed => {
  if (changed) window.addEventListener('beforeunload', warnUnload)
  else window.removeEventListener('beforeunload', warnUnload)
})
onBeforeUnmount(() => window.removeEventListener('beforeunload', warnUnload))
onBeforeRouteLeave(() => visible.value ? close() : true)

async function save(more = false) {
  if (saving.value || !props.editable || domain !== props.domainId) return
  const f = { ...form.value, name: form.value.name.trim(), code: form.value.code.trim(), description: form.value.description.trim() }
  if (!f.name) return ElMessage.warning('请填写' + label.value + '名称')
  if (!editing.value && !/^[\p{Script=Han}A-Za-z0-9_-]{1,64}$/u.test(f.code)) return ElMessage.warning('编码请使用汉字、字母、数字、下划线或短横线')
  if (kind.value === 'relation' && (!f.srcTypeId || !f.dstTypeId)) return ElMessage.warning('请选择关系两端的对象类型')
  saving.value = true
  try {
    let resultId = id
    if (kind.value === 'property') {
      if (editing.value) await updateProperty(domain, ownerId.value, f)
      else await createProperty(domain, ownerId.value, f)
      resultId = ownerId.value
    } else {
      const [create, update] = kind.value === 'object'
        ? [createObjectType, updateObjectType] : [createRelationType, updateRelationType]
      const data = { ...f, domainId: domain }
      if (editing.value) await update(id, data)
      else resultId = (await create(data)).id
    }
    emit('saved', { kind: kind.value, id: resultId, domainId: domain })
    ElMessage.success(label.value + '「' + f.name + '」已保存')
    if (more) open('property', null, ownerId.value)
    else visible.value = false
  } catch {
    // 请求拦截器显示服务端的校验信息，保留编辑内容。
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="(editing ? '编辑' : '新建') + label" width="min(500px, 94vw)"
    :before-close="close" destroy-on-close @opened="nameInput?.focus()">
    <el-form label-position="top" class="definition-form" :disabled="saving" @submit.prevent="save()">
      <div v-if="kind === 'property'" class="context">所属对象 <strong>{{ owner?.name }}</strong></div>
      <div class="pair">
        <el-form-item label="名称" required>
          <el-input ref="nameInput" v-model="form.name" maxlength="128"
            :placeholder="kind === 'object' ? '如 采购合同' : kind === 'property' ? '如 合同金额' : '如 关联订单'" />
        </el-form-item>
        <el-form-item label="编码" required>
          <el-input v-model="form.code" :disabled="editing" maxlength="64" placeholder="汉字、字母、数字、_ 或 -" />
        </el-form-item>
      </div>
      <template v-if="kind === 'object'">
        <el-form-item label="图谱颜色">
          <div class="swatches">
            <button v-for="color in palette" :key="color" type="button" :style="{ backgroundColor: color }"
              :aria-label="'颜色 ' + color" :aria-pressed="color === form.color" @click="form.color = color" />
            <el-color-picker v-model="form.color" size="small" aria-label="自定义颜色" />
          </div>
        </el-form-item>
      </template>
      <div v-else-if="kind === 'relation'" class="pair endpoints">
        <el-form-item label="源类型" required>
          <el-select v-model="form.srcTypeId" filterable>
            <el-option v-for="t in types" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-icon><Right /></el-icon>
        <el-form-item label="目标类型" required>
          <el-select v-model="form.dstTypeId" filterable>
            <el-option v-for="t in types" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
      </div>
      <template v-else>
        <div class="pair">
          <el-form-item label="数据类型" required>
            <el-select v-model="form.dataType">
              <el-option v-for="(text, key) in propertyTypes" :key="key" :value="key" :label="text" />
            </el-select>
          </el-form-item>
          <el-form-item label="单位"><el-input v-model="form.unit" placeholder="如 元、吨、%" maxlength="32" /></el-form-item>
        </div>
        <el-form-item label="属性来源">
          <el-radio-group v-model="form.source" @change="form.identity = form.required = false">
            <el-radio-button value="NATIVE">原生属性</el-radio-button>
            <el-radio-button value="DERIVED">派生属性</el-radio-button>
          </el-radio-group>
          <div v-if="derived" class="pending">{{ poc ? '在计算函数中配置派生属性绑定' : '待绑定函数，暂不计算' }}</div>
          <div v-else class="flags">
            <el-checkbox v-model="form.required" :disabled="form.identity">必填</el-checkbox>
            <el-checkbox v-model="form.identity" @change="v => { if (v) form.required = true }">身份标识</el-checkbox>
          </div>
        </el-form-item>
      </template>
      <el-form-item :label="kind === 'object' ? '业务定义' : '业务含义'">
        <el-input v-model="form.description" type="textarea" :rows="3" maxlength="512" show-word-limit
          :placeholder="kind === 'relation' ? '说明两个对象之间的业务联系' : '说明业务含义或使用口径'" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="saving" @click="close">取消</el-button>
      <el-button v-if="kind === 'property' && !editing" :disabled="saving" @click="save(true)">保存并继续添加</el-button>
      <el-button type="primary" :loading="saving" @click="save()">{{ editing || kind === 'property' ? '保存' : '创建' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.definition-form { padding: 4px 6px 0; }
.context { margin-bottom: 16px; color: #52627a; font-size: 13px; }
.context strong { margin-left: 8px; color: #17233d; }
.pair { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
.endpoints { grid-template-columns: minmax(0, 1fr) 16px minmax(0, 1fr); gap: 8px; }
.endpoints > .el-icon { margin-top: 38px; }
.swatches, .flags { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.swatches button { width: 22px; height: 22px; border-radius: 50%; border: 2px solid white; cursor: pointer; }
.swatches button[aria-pressed=true] { outline: 2px solid #334155; }
.flags, .pending { margin-left: auto; }
.flags .el-checkbox { margin: 0 0 0 6px; }
.pending { color: #925b0b; font-size: 12px; }
@media (max-width: 500px) {
  .flags, .pending { margin: 8px 0 0; width: 100%; }
}
</style>
