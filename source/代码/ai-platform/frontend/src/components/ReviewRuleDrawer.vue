<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getReviewRules, createReviewRule, updateReviewRule, deleteReviewRule,
  runReviewRule, runReviewRules, getReviewRuleFields,
} from '../api/ontology'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  canEdit: { type: Boolean, default: false },
  domainId: { type: [Number, String], default: null },
  domainName: { type: String, default: '' },
  objectTypes: { type: Array, default: () => [] },
})
const emit = defineEmits(['update:modelValue', 'ran'])

const VALUE_TYPES = [
  { value: 'NUMERIC', label: '数值比较（默认）' },
  { value: 'TEXT', label: '文本比较' },
  { value: 'CROSS_FIELD', label: '跨字段比较（同一实例）' },
]
const OPS_NUMERIC = [
  { value: 'GT', label: '> 大于' },
  { value: 'GTE', label: '≥ 大于等于' },
  { value: 'LT', label: '< 小于' },
  { value: 'LTE', label: '≤ 小于等于' },
  { value: 'EQ', label: '= 等于' },
  { value: 'BETWEEN', label: '区间（含边界）' },
]
const OPS_TEXT = [
  { value: 'EQ', label: '= 文本等于' },
  { value: 'NE', label: '≠ 文本不等于' },
  { value: 'CONTAINS', label: '包含' },
  { value: 'NOT_CONTAINS', label: '不包含' },
  { value: 'IN', label: '属于列表（逗号分隔）' },
  { value: 'EMPTY', label: '为空' },
  { value: 'NOT_EMPTY', label: '非空' },
]
const OPS_CROSS = [
  { value: 'GT', label: 'A > B' },
  { value: 'GTE', label: 'A ≥ B' },
  { value: 'LT', label: 'A < B' },
  { value: 'LTE', label: 'A ≤ B' },
  { value: 'EQ', label: 'A = B' },
]
const SEVS = ['高', '中', '低']

const loading = ref(false)
const list = ref([])
const runningAll = ref(false)
const runningId = ref(null)
const fields = ref([])
const fieldsLoading = ref(false)

const dlg = reactive({
  visible: false,
  saving: false,
  editingId: null,
  form: emptyForm(),
})

const resultDlg = reactive({
  visible: false,
  summary: null,
})

function emptyForm() {
  return {
    code: '',
    name: '',
    objectTypeId: null,
    fieldKey: '',
    valueType: 'NUMERIC',
    operator: 'GT',
    threshold: null,
    threshold2: null,
    textValue: '',
    compareField: '',
    fixField: '',
    fixValue: '',
    severity: '中',
    anomalyName: '',
    anomalyDesc: '',
    policyCode: '',
    status: 1,
  }
}

const hasAnomalyType = computed(() => props.objectTypes.some((t) => String(t.code).toUpperCase() === 'ANOMALY'))

const fieldOptions = computed(() => {
  const type = props.objectTypes.find(t => t.id === dlg.form.objectTypeId)
  const names = new Map(type?.properties?.map(p => [p.code, p.name]))
  const opts = fields.value.map((f) => ({
    value: f.key,
    label: names.has(f.key) ? `${names.get(f.key)} · ${f.key}${f.numeric ? '（数值）' : ''}` : f.numeric
      ? `${f.key}（数值${f.sample != null ? '，示例 ' + f.sample : ''}）`
      : `${f.key}（非数值）`,
    numeric: f.numeric,
  }))
  if (dlg.form.fieldKey && !opts.some((o) => o.value === dlg.form.fieldKey)) {
    opts.push({ value: dlg.form.fieldKey, label: dlg.form.fieldKey, numeric: true })
  }
  return opts
})

const isTextRule = computed(() => dlg.form.valueType === 'TEXT')
const isCrossRule = computed(() => dlg.form.valueType === 'CROSS_FIELD')
const ops = computed(() => (isTextRule.value ? OPS_TEXT : isCrossRule.value ? OPS_CROSS : OPS_NUMERIC))

async function load() {
  if (!props.domainId) {
    list.value = []
    return
  }
  loading.value = true
  try {
    list.value = await getReviewRules(props.domainId)
  } catch (e) {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

async function loadFields() {
  if (!props.domainId || !dlg.form.objectTypeId) {
    fields.value = []
    return
  }
  fieldsLoading.value = true
  try {
    fields.value = await getReviewRuleFields(props.domainId, dlg.form.objectTypeId)
  } catch (e) {
    fields.value = []
  } finally {
    fieldsLoading.value = false
  }
}

watch(
  () => props.modelValue,
  (v) => {
    if (v) load()
  }
)

watch(
  () => props.domainId,
  () => {
    if (props.modelValue) load()
  }
)

function opSymbol(op) {
  return { GT: '>', GTE: '≥', LT: '<', LTE: '≤', EQ: '=', BETWEEN: '区间', NE: '≠', CONTAINS: '包含',
    NOT_CONTAINS: '不包含', IN: '属于', EMPTY: '为空', NOT_EMPTY: '非空' }[op] || op
}

function conditionText(row) {
  const vt = row.valueType || 'NUMERIC'
  if (vt === 'TEXT') {
    const op = opSymbol(row.operator)
    return (row.operator === 'EMPTY' || row.operator === 'NOT_EMPTY')
      ? `${row.fieldKey} ${op}` : `${row.fieldKey} ${op} ${row.textValue ?? ''}`
  }
  if (vt === 'CROSS_FIELD') {
    return `${row.fieldKey} ${opSymbol(row.operator)} ${row.compareField || '?'}`
  }
  if (row.operator === 'BETWEEN') {
    return `${row.fieldKey} ∈ [${row.threshold}, ${row.threshold2}]`
  }
  return `${row.fieldKey} ${opSymbol(row.operator)} ${row.threshold}`
}

function formPayload(row) {
  return {
    domainId: props.domainId,
    code: row.code,
    name: row.name,
    objectTypeId: row.objectTypeId,
    fieldKey: row.fieldKey,
    valueType: row.valueType || 'NUMERIC',
    operator: row.operator,
    threshold: row.threshold,
    threshold2: row.threshold2,
    textValue: row.textValue || '',
    compareField: row.compareField || '',
    fixField: row.fixField || '',
    fixValue: row.fixValue || '',
    severity: row.severity,
    anomalyName: row.anomalyName || '',
    anomalyDesc: row.anomalyDesc || '',
    policyCode: row.policyCode || '',
    status: row.status,
  }
}

function sevType(s) {
  return { 高: 'danger', 中: 'warning', 低: 'info' }[s] || 'info'
}

function fmtTime(t) {
  if (!t) return '-'
  return String(t).replace('T', ' ').slice(0, 19)
}

function openCreate() {
  dlg.editingId = null
  dlg.form = emptyForm()
  const preferred =
    props.objectTypes.find((t) => String(t.code).toUpperCase() === 'CLAUSE') ||
    props.objectTypes.find((t) => String(t.code).toUpperCase() !== 'ANOMALY') ||
    props.objectTypes[0]
  dlg.form.objectTypeId = preferred ? preferred.id : null
  loadFields()
  dlg.visible = true
}

function openEdit(row) {
  dlg.editingId = row.id
  dlg.form = {
    code: row.code,
    name: row.name,
    objectTypeId: row.objectTypeId,
    fieldKey: row.fieldKey,
    valueType: row.valueType || 'NUMERIC',
    operator: row.operator,
    threshold: row.threshold,
    threshold2: row.threshold2,
    textValue: row.textValue || '',
    compareField: row.compareField || '',
    fixField: row.fixField || '',
    fixValue: row.fixValue || '',
    severity: row.severity || '中',
    anomalyName: row.anomalyName || '',
    anomalyDesc: row.anomalyDesc || '',
    policyCode: row.policyCode || '',
    status: row.status,
  }
  loadFields()
  dlg.visible = true
}

function onObjectTypeChange() {
  dlg.form.fieldKey = ''
  loadFields()
}

function onValueTypeChange() {
  const list = ops.value
  if (!list.some((o) => o.value === dlg.form.operator)) {
    dlg.form.operator = list[0]?.value || 'GT'
  }
}

function onFieldChange(v) {
  const found = fields.value.find((f) => f.key === v)
  if (found && !found.numeric && !isTextRule.value) {
    ElMessage.warning(`「${v}」当前不是数值属性，检测时会被跳过；建议使用数值字段（在数据源侧结构化）`)
  }
}

async function submit() {
  const f = dlg.form
  if (!dlg.editingId && !String(f.code || '').trim()) return ElMessage.warning('规则编码必填')
  if (!String(f.name || '').trim()) return ElMessage.warning('规则名称必填')
  if (!f.objectTypeId) return ElMessage.warning('请选择检测对象类型')
  if (!String(f.fieldKey || '').trim()) return ElMessage.warning('属性字段必填')
  if (!isTextRule.value && !isCrossRule.value) {
    if (f.threshold === null || f.threshold === undefined || f.threshold === '') return ElMessage.warning('阈值必填')
    if (f.operator === 'BETWEEN' && (f.threshold2 === null || f.threshold2 === undefined || f.threshold2 === '')) {
      return ElMessage.warning('区间比较需填写上限')
    }
  }
  if (isTextRule.value) {
    if (!['EMPTY', 'NOT_EMPTY'].includes(f.operator) && !String(f.textValue || '').trim()) {
      return ElMessage.warning('文本规则需填写比较目标值')
    }
    if (!String(f.fixValue || '').trim()) return ElMessage.warning('文本规则需填写合规值（修复写入值）')
  }
  if (isCrossRule.value) {
    if (!String(f.compareField || '').trim()) return ElMessage.warning('跨字段规则需填写对比属性名')
    if (f.compareField === f.fieldKey) return ElMessage.warning('对比属性不能与检测属性相同')
  }
  dlg.saving = true
  try {
    const payload = formPayload({
      ...f,
      code: String(f.code || '').trim(),
      name: String(f.name || '').trim(),
      fieldKey: String(f.fieldKey || '').trim(),
      threshold: f.threshold === null || f.threshold === undefined || f.threshold === '' ? 0 : Number(f.threshold),
      threshold2: f.operator === 'BETWEEN' ? Number(f.threshold2) : null,
      policyCode: String(f.policyCode || '').trim(),
    })
    if (dlg.editingId) {
      await updateReviewRule(dlg.editingId, payload)
      ElMessage.success('规则已保存，点「执行检测」刷新异常')
    } else {
      await createReviewRule(payload)
      ElMessage.success('规则已创建，点「执行检测」生成异常')
    }
    dlg.visible = false
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    dlg.saving = false
  }
}

async function toggleStatus(row, val) {
  try {
    const payload = formPayload({ ...row, status: val ? 1 : 0 })
    await updateReviewRule(row.id, payload)
    ElMessage.success(val ? '已启用，点「执行检测」生效' : '已停用（已生成的异常保留）')
    await load()
  } catch (e) {
    // 拦截器已提示
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `删除规则「${row.name}」会同时清理它生成的异常实例及关联关系，确定删除？`,
      '删除指标规则',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  try {
    await deleteReviewRule(row.id)
    ElMessage.success('规则及其生成的异常已清理')
    await load()
    emit('ran')
  } catch (e) {
    // 拦截器已提示
  }
}

function showResult(summary) {
  resultDlg.summary = summary
  resultDlg.visible = true
}

async function runAll() {
  if (!props.domainId) return
  runningAll.value = true
  try {
    const summary = await runReviewRules(props.domainId)
    showResult(summary)
    if (!summary.ruleCount) ElMessage.info('当前域没有启用的指标规则')
    else ElMessage.success(`检测完成：命中 ${summary.totalHit} 条异常`)
    await load()
    emit('ran')
  } catch (e) {
    // 拦截器已提示
  } finally {
    runningAll.value = false
  }
}

async function runOne(row) {
  runningId.value = row.id
  try {
    const summary = await runReviewRule(row.id)
    showResult(summary)
    ElMessage.success(`「${row.name}」检测完成：命中 ${summary.totalHit} 条`)
    await load()
    emit('ran')
  } catch (e) {
    // 拦截器已提示
  } finally {
    runningId.value = null
  }
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :title="`指标规则${domainName ? ' · ' + domainName : ''}`"
    size="980px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="rr-body">
      <div class="rr-toolbar">
        <div class="rr-tip">
          按规则自动判定异常（数值 / 文本 / 同实例跨字段）：命中后在本域「异常（ANOMALY）」对象下生成异常实例，
          并建立「检测对象 → 异常 → 制度」链路。文本与跨字段规则需配置合规值，供「采纳为修复建议」自动生成修复项；
          数据源映射同步完成后会自动重跑启用规则。
        </div>
        <div class="rr-actions">
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
          <el-button v-if="canEdit" size="small" type="success" :loading="runningAll" @click="runAll">执行检测</el-button>
          <el-button v-if="canEdit" size="small" type="primary" @click="openCreate">+ 新建规则</el-button>
        </div>
      </div>

      <el-alert
        v-if="!hasAnomalyType"
        type="warning"
        :closable="false"
        show-icon
        title="当前域还没有编码为 ANOMALY 的对象类型（以及 HIT_ANOMALY / VIOLATES 关系），执行检测会失败；请先在模型定义中补齐。"
      />

      <el-table v-loading="loading" :data="list" size="small" border empty-text="当前域还没有指标规则">
        <el-table-column label="规则" min-width="170">
          <template #default="{ row }">
            <div class="rr-name">{{ row.name }}</div>
            <div class="rr-sub">{{ row.code }}</div>
          </template>
        </el-table-column>
        <el-table-column label="判定条件" min-width="200">
          <template #default="{ row }">
            <div class="rr-cond">{{ conditionText(row) }}</div>
            <div class="rr-sub">
              对象：{{ row.objectTypeName || ('类型 ' + row.objectTypeId) }}
              <span v-if="row.valueType && row.valueType !== 'NUMERIC'"> · {{ row.valueType === 'TEXT' ? '文本' : '跨字段' }}</span>
              <span v-if="row.valueType === 'TEXT' && row.fixValue"> · 合规值 {{ row.fixValue }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="严重程度" width="82" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="sevType(row.severity)">{{ row.severity }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="依据制度" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <template v-if="row.policyCode">
              <span>{{ row.policyName || row.policyCode }}</span>
              <span v-if="row.policyName" class="rr-sub rr-policy-code">{{ row.policyCode }}</span>
            </template>
            <span v-else class="rr-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column label="上次检测" min-width="150">
          <template #default="{ row }">
            <template v-if="row.lastRunAt">
              <el-tag size="small" :type="row.lastHitCount > 0 ? 'danger' : 'success'" effect="plain">
                命中 {{ row.lastHitCount ?? 0 }}
              </el-tag>
              <span class="rr-time">{{ fmtTime(row.lastRunAt) }}</span>
            </template>
            <span v-else class="rr-muted">未检测</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="66" align="center">
          <template #default="{ row }">
            <el-switch
              v-if="canEdit"
              :model-value="row.status === 1"
              size="small"
              @change="(v) => toggleStatus(row, v)"
            />
            <el-tag v-else size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="178" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canEdit"
              link
              size="small"
              type="success"
              :disabled="row.status !== 1"
              :loading="runningId === row.id"
              @click="runOne(row)"
            >检测</el-button>
            <el-button v-if="canEdit" link size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canEdit" link size="small" type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新建/编辑规则 -->
    <el-dialog
      v-model="dlg.visible"
      :title="dlg.editingId ? '编辑指标规则' : '新建指标规则'"
      width="660px"
      append-to-body
      destroy-on-close
    >
      <el-form label-width="96px">
        <el-form-item label="规则编码" required>
          <el-input
            v-model="dlg.form.code"
            :disabled="!!dlg.editingId"
            placeholder="如 R-CONTRACT-004（字母、数字、下划线、短横线）"
          />
          <div v-if="dlg.editingId" class="rr-hint">规则编码不可修改（已生成异常以它为标识前缀）</div>
        </el-form-item>
        <el-form-item label="规则名称" required>
          <el-input v-model="dlg.form.name" placeholder="如 预付款比例过高" />
        </el-form-item>
        <el-form-item label="检测对象" required>
          <el-select v-model="dlg.form.objectTypeId" style="width: 100%" placeholder="选择对象类型" @change="onObjectTypeChange">
            <el-option
              v-for="t in objectTypes"
              :key="t.id"
              :label="`${t.name}（${t.code}）`"
              :value="t.id"
            />
          </el-select>
          <div class="rr-hint">命中后在「异常 ANOMALY」对象下生成异常，并关联到该对象实例</div>
        </el-form-item>
        <el-form-item label="比较类型" required>
          <el-select v-model="dlg.form.valueType" style="width: 210px" @change="onValueTypeChange">
            <el-option v-for="v in VALUE_TYPES" :key="v.value" :label="v.label" :value="v.value" />
          </el-select>
          <div class="rr-hint">数值：属性与阈值比较；文本：属性与目标字符串比较；跨字段：同一实例两个属性相互比较</div>
        </el-form-item>
        <el-form-item label="属性字段" required>
          <el-select
            v-model="dlg.form.fieldKey"
            style="width: 100%"
            filterable
            allow-create
            default-first-option
            :loading="fieldsLoading"
            placeholder="选择已定义属性，或输入历史字段名"
            @change="onFieldChange"
          >
            <el-option
              v-for="o in fieldOptions"
              :key="o.value"
              :label="o.label"
              :value="o.value"
            />
          </el-select>
          <div class="rr-hint">参与检测的属性名；数值规则只接受可解析为数字的值，文本规则可接受任意文本</div>
        </el-form-item>
        <el-form-item label="比较符" required>
          <el-select v-model="dlg.form.operator" style="width: 210px">
            <el-option v-for="o in ops" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!isTextRule && !isCrossRule" label="阈值" required>
          <div class="rr-threshold-row">
            <el-input-number
              v-model="dlg.form.threshold"
              :controls="false"
              placeholder="阈值"
              style="width: 150px"
            />
            <template v-if="dlg.form.operator === 'BETWEEN'">
              <span class="rr-range-sep">~</span>
              <el-input-number
                v-model="dlg.form.threshold2"
                :controls="false"
                placeholder="上限"
                style="width: 150px"
              />
            </template>
            <span class="rr-hint rr-inline">命中条件：{{ dlg.form.fieldKey || '属性' }} {{ opSymbol(dlg.form.operator) }} {{ dlg.form.threshold ?? '?' }}{{ dlg.form.operator === 'BETWEEN' ? ' ~ ' + (dlg.form.threshold2 ?? '?') : '' }}</span>
          </div>
        </el-form-item>
        <el-form-item v-if="isTextRule && !['EMPTY', 'NOT_EMPTY'].includes(dlg.form.operator)" label="目标文本" required>
          <el-input v-model="dlg.form.textValue" placeholder="如 待整改；IN 可用中英文逗号分隔多个值" />
          <div class="rr-hint">属性值满足该文本条件时判为异常</div>
        </el-form-item>
        <el-form-item v-if="isCrossRule" label="对比属性" required>
          <el-select
            v-model="dlg.form.compareField"
            style="width: 100%"
            filterable
            allow-create
            default-first-option
            :loading="fieldsLoading"
            placeholder="选择或输入另一个属性名（B）"
          >
            <el-option v-for="o in fieldOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <div class="rr-hint">命中条件：{{ dlg.form.fieldKey || 'A' }} {{ opSymbol(dlg.form.operator) }} {{ dlg.form.compareField || 'B' }}</div>
        </el-form-item>
        <el-form-item v-if="isTextRule || isCrossRule" label="修复属性">
          <el-input v-model="dlg.form.fixField" placeholder="留空则改检测属性（推荐）" />
          <div class="rr-hint">跨字段规则可指定改对比属性 B；留空改检测属性 A</div>
        </el-form-item>
        <el-form-item v-if="isTextRule || isCrossRule" label="合规值" :required="isTextRule">
          <el-input v-model="dlg.form.fixValue" placeholder="审批通过后写入该值" />
          <div class="rr-hint">
            {{ isTextRule ? '文本规则必填，且该值本身不能命中规则；采纳修复建议时作为建议值' : '选填；留空则按对比属性当前值推导合规边界' }}
          </div>
        </el-form-item>
        <el-form-item label="严重程度">
          <el-select v-model="dlg.form.severity" style="width: 120px">
            <el-option v-for="s in SEVS" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item label="异常名称">
          <el-input v-model="dlg.form.anomalyName" placeholder="留空使用规则名称；可用 {name} {field} {value} {threshold}" />
        </el-form-item>
        <el-form-item label="异常描述">
          <el-input
            v-model="dlg.form.anomalyDesc"
            type="textarea"
            :rows="2"
            placeholder="{name}：预付款比例为 {value}%，超过制度规定的 {threshold}% 上限"
          />
          <div class="rr-hint">占位符：{name} 命中对象名、{field} 属性名、{value} 实测值、{threshold} / {threshold2} 阈值</div>
        </el-form-item>
        <el-form-item label="依据制度">
          <el-input v-model="dlg.form.policyCode" placeholder="制度对象实例的业务主键，如 PO-001（可空）" />
          <div class="rr-hint">检测时按该外部主键找到本域「制度 POLICY」实例，生成「异常 → 违反制度 → 制度」关系</div>
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="dlg.form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 检测结果 -->
    <el-dialog v-model="resultDlg.visible" title="指标检测结果" width="740px" append-to-body>
      <div v-if="resultDlg.summary" class="rr-result">
        <div class="rr-result-sum">
          共检测 <b>{{ resultDlg.summary.ruleCount }}</b> 条规则，扫描 <b>{{ resultDlg.summary.totalScanned }}</b> 个实例，
          命中 <b>{{ resultDlg.summary.totalHit }}</b> 条，新增 <b>{{ resultDlg.summary.totalCreated }}</b>，
          更新 <b>{{ resultDlg.summary.totalUpdated }}</b>，清理 <b>{{ resultDlg.summary.totalRemoved }}</b>
        </div>
        <div v-if="!resultDlg.summary.totalHit && !resultDlg.summary.totalRemoved" class="rr-empty">
          本次未命中任何异常。
        </div>
        <div v-for="r in resultDlg.summary.results || []" :key="r.ruleId" class="rr-rule-card">
          <div class="rr-rule-head">
            <span class="rr-rule-name">{{ r.ruleName }}</span>
            <span class="rr-rule-code">{{ r.ruleCode }}</span>
            <span class="rr-rule-stat">
              扫描 {{ r.scanned }} · 命中 {{ r.hit }} · 新增 {{ r.created }} · 更新 {{ r.updated }} · 清理 {{ r.removed }}<template v-if="r.noValue"> · 无值跳过 {{ r.noValue }}</template>
            </span>
          </div>
          <div v-for="(w, i) in r.warnings || []" :key="i" class="rr-warn">{{ w }}</div>
          <div v-for="h in r.hits || []" :key="h.anomalyInstanceId" class="rr-hit-item">
            <el-tag size="small" type="danger" effect="plain">{{ h.anomalyName }}</el-tag>
            <span class="rr-hit-obj">{{ h.instanceName }}（实测值 {{ h.fieldValue }}）</span>
            <div class="rr-hit-desc">{{ h.anomalyDesc }}</div>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button type="primary" @click="resultDlg.visible = false">知道了</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
.rr-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.rr-toolbar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.rr-tip {
  font-size: 12px;
  color: #64748b;
  line-height: 1.6;
}

.rr-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.rr-name {
  font-weight: 500;
  color: #0f172a;
}

.rr-sub {
  font-size: 11px;
  color: #94a3b8;
}

.rr-cond {
  font-size: 13px;
  color: #0f172a;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.rr-policy-code {
  margin-left: 4px;
}

.rr-time {
  margin-left: 6px;
  font-size: 11px;
  color: #64748b;
}

.rr-muted {
  font-size: 12px;
  color: #94a3b8;
}

.rr-hint {
  width: 100%;
  margin-top: 4px;
  font-size: 11px;
  line-height: 1.6;
  color: #94a3b8;
}

.rr-inline {
  width: auto;
  margin-top: 0;
  margin-left: 8px;
}

.rr-threshold-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
}

.rr-range-sep {
  margin: 0 4px;
  color: #64748b;
}

.rr-result-sum {
  font-size: 13px;
  color: #334155;
  margin-bottom: 12px;
}

.rr-result-sum b {
  color: #0f172a;
}

.rr-empty {
  font-size: 12px;
  color: #94a3b8;
  padding: 8px 0;
}

.rr-rule-card {
  border: 1px solid #e8ecf3;
  border-radius: 8px;
  padding: 10px 12px;
  margin-bottom: 10px;
}

.rr-rule-head {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
}

.rr-rule-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
}

.rr-rule-code {
  font-size: 11px;
  color: #94a3b8;
}

.rr-rule-stat {
  margin-left: auto;
  font-size: 12px;
  color: #64748b;
}

.rr-warn {
  margin-top: 6px;
  font-size: 12px;
  color: #b45309;
}

.rr-hit-item {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed #e8ecf3;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.rr-hit-obj {
  font-size: 12px;
  color: #334155;
}

.rr-hit-desc {
  width: 100%;
  font-size: 12px;
  color: #64748b;
  line-height: 1.6;
}
</style>
