<script setup>
import { computed, inject, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Plus } from '@element-plus/icons-vue'
import { clone } from './model'
import { approvals, bindings, roles, stages, validateBehaviors } from './behaviors'

const props = defineProps({ draft:Object, behavior:Object })
const { editable } = inject('ontologyPoc')
const emit = defineEmits(['apply'])
const action = ref(), visible = ref(false)
let initial
const used = computed(() => props.draft.behaviors.filter(b => b.actions.includes(action.value.id)))
const options = computed(() => new Set([...roles,...props.behavior.actors,...action.value.roles]))
const dirty = computed(() => visible.value && JSON.stringify(action.value) !== initial)
function open(item) {
  action.value = clone(item)
  initial = JSON.stringify(action.value)
  visible.value = true
}
async function close() {
  if (dirty.value) {
    try { await ElMessageBox.confirm('动作配置尚未应用到行为。','放弃修改？',{confirmButtonText:'放弃修改',cancelButtonText:'继续编辑'}) }
    catch { return false }
  }
  visible.value = false
  return true
}
defineExpose({open, close, dirty})
function apply() {
  const a = clone(action.value)
  for (const item of [a,...a.params]) {
    item.name = item.name.trim()
    item.code = item.code.trim()
  }
  try {
    validateBehaviors({ behaviors:[], actions:[...props.draft.actions.filter(x => x.id !== a.id),a] })
  } catch (e) { return ElMessage.warning(e.message) }
  emit('apply',a)
  visible.value = false
}
</script>

<template>
  <el-drawer v-model="visible" append-to-body :before-close="close" destroy-on-close size="min(680px,96vw)"
    :title="!editable ? '动作详情' : draft.actions.some(a => a.id === action?.id) ? '配置动作' : '新建动作'">
    <div v-if="action" class="editor">
      <div class="context">{{ behavior.name }}</div>
      <el-alert v-if="used.length > 1" type="warning" :closable="false" :title="'共享动作，修改后影响 ' + used.map(b => b.name).join('、')" />
      <el-form label-position="top" :disabled="!editable" @submit.prevent>
        <div class="pair">
          <el-form-item label="动作名称" required><el-input v-model="action.name" maxlength="60" placeholder="如 提交审批" /></el-form-item>
          <el-form-item label="动作编码" required><el-input v-model="action.code" maxlength="64" placeholder="如 SUBMIT_CHANGE" /></el-form-item>
        </div>
        <div class="section">输入参数 <small>{{ action.params.length }} 项</small>
          <el-button v-if="editable" link type="primary" :icon="Plus" @click="action.params.push({name:'',code:'',type:'文本',required:true})">添加参数</el-button>
        </div>
        <div class="param labels"><span>参数名</span><span>编码</span><span>类型</span><span>必填</span></div>
        <div v-for="(p,i) in action.params" :key="i" class="param">
          <el-input v-model="p.name" :aria-label="'参数名 ' + (i+1)" placeholder="如 合同编号" maxlength="48" />
          <el-input v-model="p.code" :aria-label="'参数编码 ' + (i+1)" placeholder="contract_no" maxlength="64" />
          <el-select v-model="p.type" :aria-label="'参数类型 ' + (i+1)">
            <el-option v-for="type in ['文本','金额','整数','小数','日期','是 / 否','附件','对象引用']" :key="type" :value="type" />
          </el-select>
          <el-checkbox v-model="p.required" :aria-label="'必填 ' + (i+1)" />
          <el-button v-if="editable" text :icon="Delete" :aria-label="'删除参数 ' + (i+1)" @click="action.params.splice(i,1)" />
        </div>
        <p v-if="!action.params.length">此动作暂无输入参数。</p>
        <div class="section">权限与执行条件</div>
        <div class="pair">
          <el-form-item label="可操作角色" required>
          <el-select v-model="action.roles" multiple filterable allow-create default-first-option placeholder="选择角色或输入后按回车">
            <el-option v-for="r in options" :key="r" :value="r" />
          </el-select>
          </el-form-item>
          <el-form-item label="其他业务前提"><el-input v-model="action.condition" placeholder="需人工确认的条件" /></el-form-item>
        </div>
        <div class="pair">
          <el-form-item label="所需申请状态">
            <el-select v-model="action.stage" clearable filterable allow-create default-first-option placeholder="不限">
              <el-option v-for="s in stages" :key="s" :value="s" />
            </el-select>
          </el-form-item>
          <el-form-item label="审批要求">
            <el-select v-model="action.approval"><el-option v-for="s in approvals" :key="s" :value="s" /></el-select>
          </el-form-item>
        </div>
        <div class="section">执行绑定与结果</div>
        <el-form-item label="执行能力">
          <el-select v-model="action.binding" clearable placeholder="未绑定">
            <el-option label="未绑定" value="" />
            <el-option v-for="name in bindings" :key="name" :value="name" :label="name" />
          </el-select>
        </el-form-item>
        <div class="pair">
          <el-form-item label="执行影响"><el-input v-model="action.effect" type="textarea" :rows="2" placeholder="可能修改哪些数据，是否触发其他流程" /></el-form-item>
          <el-form-item label="预期回执"><el-input v-model="action.receipt" type="textarea" :rows="2" placeholder="如 审批单号、申请状态" /></el-form-item>
        </div>
      </el-form>
    </div>
    <template #footer>
      <el-button @click="close">关闭</el-button>
      <el-button v-if="editable" type="primary" @click="apply">应用到行为</el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.editor { font-size:14px; color:#334155; }
.context,.section { display:flex; align-items:center; gap:8px; font-weight:600; color:#1a2f50; }
.context { padding:10px 12px; background:#f1f6ff; margin-bottom:16px; border-radius:7px; }
.context span,.section small,p { color:#596980; font-weight:400; font-size:12px; }
.context span,.section .el-button { margin-left:auto; }
.section { border-top:1px solid #e7edf5; padding:12px 0; margin-top:6px; font-size:15px; }
.pair,.param { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:12px; }
.param { grid-template-columns:1fr 1.25fr minmax(100px,.85fr) 35px 30px; gap:8px; align-items:center; margin-bottom:8px; }
.param .el-button { padding:4px; }
.labels { color:#64748b; font-size:13px; }
.editor :deep(.el-form-item) { margin-bottom:10px; }
.editor :deep(.el-form-item__label) { margin-bottom:4px; font-size:13px; }
.editor :deep(.el-alert) { margin-bottom:14px; }
</style>
