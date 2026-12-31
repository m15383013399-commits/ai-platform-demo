<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Right } from '@element-plus/icons-vue'
import {
  adoptOntFixDraft, updateOntFixDraft, submitOntFixDraft, discardOntFixDraft, getOntChangeRoles,
} from '../api/ontology'

/**
 * 采纳为修复建议 · 变更草稿对话框。
 * - 新建模式（draft 为空）：打开时立即以异常为来源生成后端草稿（含推导出的修复项）
 * - 编辑模式（draft 有值）：直接编辑已有草稿
 * 可调整修复值、变更说明与审批角色；支持仅保存草稿 / 保存并提交审批 / 丢弃草稿。
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** 已有草稿（编辑模式） */
  draft: { type: Object, default: null },
  /** 来源异常（新建模式）：{ domainId, instanceId, name, typeName, typeCode, props } */
  seed: { type: Object, default: null },
  /** 智能体回答原文（新建模式） */
  answer: { type: String, default: '' },
  /** 解读智能体 { id, name } */
  agent: { type: Object, default: null },
  conversationId: { type: [Number, String], default: null },
  /** 可选审批角色列表；为空时内部拉取 */
  roles: { type: Array, default: () => [] },
})
const emit = defineEmits(['update:modelValue', 'created', 'saved', 'submitted', 'discarded'])

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v),
})

const loading = ref(false)
const saving = ref(false)
const submitting = ref(false)
const discarding = ref(false)
const current = ref(null)
const localRoles = ref([])

const form = reactive({
  changeNote: '',
  roleCode: '',
  fixes: [],
})

const roleOptions = computed(() => (props.roles && props.roles.length ? props.roles : localRoles.value))
const draftId = computed(() => current.value?.id ?? null)
const isEdit = computed(() => !!props.draft)

const src = computed(() => {
  const snap = current.value?.sourceSnapshot
  if (snap && (snap.name || snap.props)) {
    const p = snap.props || {}
    const meta = []
    if (p['严重程度']) meta.push('严重程度 ' + p['严重程度'])
    if (p['实测值'] != null && p['实测值'] !== '') meta.push('实测值 ' + p['实测值'])
    if (p['阈值']) meta.push('阈值 ' + p['阈值'])
    return { name: snap.name || '—', desc: p['异常描述'] || '', meta: meta.join(' · ') }
  }
  const s = props.seed || {}
  const p = s.props || {}
  const meta = []
  if (p['严重程度']) meta.push('严重程度 ' + p['严重程度'])
  if (p['实测值'] != null && p['实测值'] !== '') meta.push('实测值 ' + p['实测值'])
  if (p['阈值']) meta.push('阈值 ' + p['阈值'])
  return { name: s.name || '—', desc: p['异常描述'] || '', meta: meta.join(' · ') }
})

const suggestionText = computed(() => {
  const t = current.value?.suggestionText || props.answer || ''
  return String(t).trim()
})

const agentLabel = computed(() => current.value?.agentName || props.agent?.name || '')

function roleLabel(code) {
  return roleOptions.value.find((r) => r.code === code)?.name || code || '—'
}

async function ensureRoles() {
  if (roleOptions.value.length) {
    applyDefaultRole()
    return
  }
  try {
    localRoles.value = (await getOntChangeRoles()) || []
  } catch (e) {
    localRoles.value = []
  }
  applyDefaultRole()
}

function applyDefaultRole() {
  if (form.roleCode && roleOptions.value.some((r) => r.code === form.roleCode)) return
  const admin = roleOptions.value.find((r) => r.code === 'ADMIN')
  form.roleCode = admin?.code || roleOptions.value[0]?.code || ''
}

function hydrate(vo) {
  current.value = vo || null
  form.changeNote = vo?.changeNote || ''
  form.roleCode = vo?.roleCode || ''
  form.fixes = (vo?.fixes || []).map((f) => ({ ...f, after: f.after == null ? '' : String(f.after) }))
}

async function open() {
  current.value = null
  form.changeNote = ''
  form.roleCode = ''
  form.fixes = []
  if (props.draft) {
    hydrate(props.draft)
    ensureRoles()
    return
  }
  if (!props.seed?.domainId || !props.seed?.instanceId) return
  loading.value = true
  try {
    const vo = await adoptOntFixDraft({
      domainId: props.seed.domainId,
      anomalyInstanceId: props.seed.instanceId,
      agentId: props.agent?.id ?? null,
      agentName: props.agent?.name || null,
      conversationId: props.conversationId ?? null,
      suggestion: props.answer || '',
    })
    hydrate(vo)
    emit('created', vo)
    await ensureRoles()
  } catch (e) {
    visible.value = false
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (v) => {
    if (v) open()
  },
)

function validateFixes() {
  if (!form.fixes.length) {
    ElMessage.warning('修复草稿缺少修复项，请重新采纳生成')
    return false
  }
  for (const f of form.fixes) {
    const after = (f.after ?? '').trim()
    if (!after) {
      ElMessage.warning(`请填写「${f.instanceName}」的修复值`)
      return false
    }
    if (after === String(f.before ?? '').trim()) {
      ElMessage.warning(`修复值不能与原值相同（${f.instanceName}·${f.field}）`)
      return false
    }
  }
  if (form.changeNote && form.changeNote.length > 500) {
    ElMessage.warning('变更说明不能超过 500 个字符')
    return false
  }
  return true
}

function payloadFixes() {
  return form.fixes.map((f) => ({
    instanceId: f.instanceId,
    field: f.field,
    after: (f.after ?? '').trim(),
  }))
}

async function saveDraft(showMsg = true) {
  if (!validateFixes()) return null
  const id = draftId.value
  if (!id) return null
  saving.value = true
  try {
    const vo = await updateOntFixDraft(id, {
      changeNote: form.changeNote.trim(),
      roleCode: form.roleCode || '',
      fixes: payloadFixes(),
    })
    const keepRole = form.roleCode
    hydrate(vo)
    form.roleCode = vo.roleCode || keepRole
    emit('saved', vo)
    if (showMsg) ElMessage.success(`修复草稿已保存（#${vo.id}）`)
    return vo
  } catch (e) {
    return null
  } finally {
    saving.value = false
  }
}

async function submitAll() {
  if (!validateFixes()) return
  if (!form.roleCode) {
    ElMessage.warning('请选择审批角色')
    return
  }
  const saved = await saveDraft(false)
  if (!saved) return
  submitting.value = true
  try {
    const vo = await submitOntFixDraft(saved.id, {
      roleCode: form.roleCode,
      changeNote: form.changeNote.trim(),
    })
    ElMessage.success(`修复申请已提交（#${vo.id}），等待「${roleLabel(vo.roleCode)}」审批`)
    emit('submitted', vo)
    visible.value = false
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

async function discard() {
  const id = draftId.value
  if (!id) {
    visible.value = false
    return
  }
  try {
    await ElMessageBox.confirm(
      `丢弃修复草稿 #${id}？丢弃后不会进入审批，之后可重新采纳生成。`,
      '丢弃修复草稿',
      { type: 'warning', confirmButtonText: '丢弃', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  discarding.value = true
  try {
    await discardOntFixDraft(id)
    ElMessage.success('修复草稿已丢弃')
    emit('discarded', id)
    visible.value = false
  } catch (e) {
    // 拦截器已提示
  } finally {
    discarding.value = false
  }
}

function close() {
  visible.value = false
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="isEdit ? '编辑修复草稿' : '采纳为修复建议 · 变更草稿' + (draftId ? ' #' + draftId : '')"
    width="620px"
    top="6vh"
    :close-on-click-modal="false"
    append-to-body
    class="fa-dlg"
  >
    <div v-if="loading" class="fa-loading">
      <span class="fa-dot"></span>正在根据异常与来源规则推导修复项…
    </div>
    <div v-else class="fa-body">
      <div class="fa-note">
        <span class="fa-note-tag">草稿</span>
        <span>保存草稿不会修改数据；提交审批并通过后，才会按下方修复值更新实例属性并重跑审查规则。</span>
      </div>

      <div class="fa-source">
        <div class="fa-source-line">
          <span class="fa-tag">来源异常</span>
          <span class="fa-source-name" :title="src.name">{{ src.name }}</span>
          <span v-if="agentLabel" class="fa-agent">由「{{ agentLabel }}」解读</span>
          <span v-if="draftId" class="fa-id">#{{ draftId }}</span>
        </div>
        <div v-if="src.desc" class="fa-source-desc">{{ src.desc }}</div>
        <div v-if="src.meta" class="fa-source-meta">{{ src.meta }}</div>
      </div>

      <div class="fa-section-title">修复项（可调整修复值）</div>
      <div v-if="!form.fixes.length" class="fa-empty">没有可自动推导的修复项</div>
      <div v-for="f in form.fixes" :key="(f.instanceId ?? '') + '|' + (f.field ?? '')" class="fa-fix">
        <div class="fa-fix-head">
          <span class="fa-fix-type">{{ f.typeName || '实例' }}</span>
          <span class="fa-fix-inst" :title="f.instanceName">{{ f.instanceName }}</span>
          <span class="fa-fix-field">{{ f.field }}</span>
        </div>
        <div class="fa-fix-row">
          <span class="fa-fix-before">{{ f.before }}</span>
          <el-icon class="fa-fix-arrow"><Right /></el-icon>
          <el-input
            v-model="f.after"
            size="small"
            class="fa-fix-input"
            maxlength="128"
            placeholder="修复后的值"
            :disabled="saving || submitting"
          />
        </div>
        <div v-if="f.reason" class="fa-fix-reason">{{ f.reason }}</div>
      </div>

      <details v-if="suggestionText" class="fa-sugg">
        <summary>查看智能体建议原文</summary>
        <div class="fa-sugg-body">{{ suggestionText }}</div>
      </details>

      <div class="fa-form">
        <div class="fa-field">
          <label>变更说明</label>
          <el-input
            v-model="form.changeNote"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            resize="none"
            placeholder="本次修复的内容与原因（随变更单记录，供审批人查看）"
            :disabled="saving || submitting"
          />
        </div>
        <div class="fa-field">
          <label>审批角色</label>
          <el-select
            v-model="form.roleCode"
            size="small"
            placeholder="选择审批角色"
            style="width: 220px"
            :disabled="saving || submitting"
          >
            <el-option v-for="r in roleOptions" :key="r.code" :label="r.name" :value="r.code" />
          </el-select>
          <span class="fa-field-hint">具备「本体变更审批」权限的角色</span>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="fa-foot">
        <el-button
          v-if="draftId"
          link
          type="danger"
          :loading="discarding"
          :disabled="loading || saving || submitting"
          @click="discard"
        >丢弃草稿</el-button>
        <span v-else></span>
        <div class="fa-foot-right">
          <el-button :disabled="saving || submitting" @click="close">取消</el-button>
          <el-button
            :loading="saving"
            :disabled="loading || submitting || !draftId"
            @click="saveDraft(true)"
          >仅保存草稿</el-button>
          <el-button
            type="primary"
            :loading="submitting"
            :disabled="loading || saving || !draftId"
            @click="submitAll"
          >保存并提交审批</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.fa-body { font-size: 13px; color: #334155; }
.fa-loading {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 36px 6px;
  color: #64748b;
  font-size: 13px;
}
.fa-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #3b6cf6;
  animation: fa-pulse 1.2s ease-in-out infinite;
}
@keyframes fa-pulse {
  0%, 100% { opacity: 0.3; }
  50% { opacity: 1; }
}
.fa-note {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fffbeb;
  border: 1px solid #fef3c7;
  font-size: 12px;
  line-height: 1.55;
  color: #92400e;
  margin-bottom: 10px;
}
.fa-note-tag {
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
  background: #fde68a;
  color: #92400e;
}
.fa-source {
  padding: 10px 12px;
  border-radius: 10px;
  background: #fef2f2;
  border: 1px solid #fde2e2;
  margin-bottom: 12px;
}
.fa-source-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  min-width: 0;
}
.fa-tag {
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: #fde2e2;
  color: #b42318;
}
.fa-source-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.fa-agent {
  font-size: 11px;
  color: #64748b;
}
.fa-id {
  margin-left: auto;
  font-size: 11px;
  color: #94a3b8;
  font-family: Consolas, Menlo, monospace;
}
.fa-source-desc {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.6;
  color: #334155;
}
.fa-source-meta {
  margin-top: 4px;
  font-size: 12px;
  font-weight: 500;
  color: #b42318;
}
.fa-section-title {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  margin-bottom: 6px;
}
.fa-empty {
  font-size: 12px;
  color: #94a3b8;
  padding: 8px 2px;
}
.fa-fix {
  padding: 9px 11px;
  border-radius: 8px;
  border: 1px solid #eef2f7;
  background: #fbfcfe;
}
.fa-fix + .fa-fix { margin-top: 6px; }
.fa-fix-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  min-width: 0;
}
.fa-fix-type {
  flex-shrink: 0;
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 4px;
  background: #eef2ff;
  color: #3451b2;
  font-weight: 600;
}
.fa-fix-inst {
  font-weight: 600;
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 320px;
}
.fa-fix-field {
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  color: #475569;
  background: #f1f5f9;
  padding: 1px 6px;
  border-radius: 4px;
}
.fa-fix-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 7px;
}
.fa-fix-before {
  font-family: Consolas, Menlo, monospace;
  font-size: 13px;
  font-weight: 600;
  color: #b42318;
  background: #fef2f2;
  padding: 2px 9px;
  border-radius: 5px;
  text-decoration: line-through;
  text-decoration-color: rgba(180, 35, 24, 0.45);
  flex-shrink: 0;
}
.fa-fix-arrow { color: #94a3b8; flex-shrink: 0; }
.fa-fix-input { width: 160px; }
.fa-fix-input :deep(.el-input__inner) {
  font-family: Consolas, Menlo, monospace;
  font-weight: 600;
  color: #15803d;
}
.fa-fix-reason {
  margin-top: 6px;
  font-size: 11px;
  line-height: 1.6;
  color: #64748b;
}
.fa-sugg {
  margin-top: 10px;
  border-radius: 8px;
  border: 1px dashed #e2e8f0;
  background: #f8fafc;
  padding: 6px 10px;
}
.fa-sugg summary {
  cursor: pointer;
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  user-select: none;
}
.fa-sugg-body {
  margin-top: 6px;
  max-height: 200px;
  overflow-y: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 12px;
  line-height: 1.7;
  color: #475569;
}
.fa-form {
  margin-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.fa-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.fa-field label {
  font-size: 12px;
  font-weight: 600;
  color: #475569;
}
.fa-field-hint {
  font-size: 11px;
  color: #94a3b8;
}
.fa-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.fa-foot-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
