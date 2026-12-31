<script setup>
defineOptions({ name: 'SystemAi' })
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getAiModels, createAiModel, updateAiModel, deleteAiModel,
  setDefaultAiModel, testAiModel,
} from '../api/ai'

const presets = [
  { provider: 'deepseek', label: 'DeepSeek', baseUrl: 'https://api.deepseek.com', model: 'deepseek-chat' },
  { provider: 'custom', label: '自定义（OpenAI 兼容）', baseUrl: '', model: '' },
]
const providerLabel = { deepseek: 'DeepSeek', custom: '自定义' }
const modelHints = {
  deepseek: '实测可用：deepseek-chat（当前路由到 deepseek-flash）、deepseek-v4-pro；DeepSeek 仅提供对话接口',
  custom: '任意兼容 /chat/completions 的服务，例如通义千问 compatible-mode、硅基流动、自建网关',
}

const list = ref([])
const loading = ref(false)

function emptyForm() {
  return {
    name: '',
    provider: 'deepseek',
    baseUrl: 'https://api.deepseek.com',
    model: 'deepseek-chat',
    apiKey: '',
    temperature: 0.3,
    maxTokens: 1024,
    isDefault: 0,
    status: 1,
  }
}

const dlg = ref({
  visible: false,
  saving: false,
  testing: false,
  editingId: null,
  keyMask: '',
  testResult: null,
  form: emptyForm(),
})

const isPreset = computed(() => presets.some((p) => p.provider === dlg.value.form.provider))
const currentHint = computed(() => modelHints[dlg.value.form.provider] || modelHints.custom)
const defaultName = computed(() => {
  const d = list.value.find((m) => m.isDefault === 1 || m.isDefault === true)
  return d ? d.name : '未设置'
})

async function load() {
  loading.value = true
  try {
    list.value = await getAiModels()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  dlg.value = {
    visible: true,
    saving: false,
    testing: false,
    editingId: null,
    keyMask: '',
    testResult: null,
    form: emptyForm(),
  }
}

function openEdit(row) {
  dlg.value = {
    visible: true,
    saving: false,
    testing: false,
    editingId: row.id,
    keyMask: row.apiKeyMask || '',
    testResult: null,
    form: {
      name: row.name,
      provider: row.provider || 'custom',
      baseUrl: row.baseUrl || '',
      model: row.model || '',
      apiKey: '',
      temperature: row.temperature ?? 0.3,
      maxTokens: row.maxTokens ?? 1024,
      isDefault: row.isDefault ?? 0,
      status: row.status ?? 1,
    },
  }
}

function onProviderChange(p) {
  const preset = presets.find((x) => x.provider === p)
  if (preset) {
    dlg.value.form.baseUrl = preset.baseUrl
    dlg.value.form.model = preset.model
    if (!dlg.value.editingId && dlg.value.form.name === '' && p === 'deepseek') {
      dlg.value.form.name = 'DeepSeek 对话'
    }
  }
  dlg.value.testResult = null
}

function testPayload() {
  const f = dlg.value.form
  return {
    id: dlg.value.editingId,
    baseUrl: f.baseUrl,
    model: f.model,
    apiKey: f.apiKey,
  }
}

async function doTest() {
  const f = dlg.value.form
  if (!f.baseUrl || !f.model) {
    ElMessage.warning('请先填写接口地址和模型名')
    return
  }
  if (!f.apiKey && !dlg.value.editingId) {
    ElMessage.warning('请填写 API Key')
    return
  }
  dlg.value.testing = true
  dlg.value.testResult = null
  try {
    const res = await testAiModel(testPayload())
    dlg.value.testResult = res.ok
      ? { ok: true, text: `连接成功（${res.latencyMs} ms）· 模型返回「${res.reply || ''}」· 实际模型 ${res.model || f.model}` }
      : { ok: false, text: res.error || '连接失败' }
  } catch (e) {
    dlg.value.testResult = { ok: false, text: e?.message || '测试请求失败' }
  } finally {
    dlg.value.testing = false
  }
}

function validateForm() {
  const f = dlg.value.form
  if (!f.name || !f.name.trim()) {
    ElMessage.warning('请填写配置名称')
    return false
  }
  if (!f.baseUrl || !/^https?:\/\//.test(f.baseUrl.trim())) {
    ElMessage.warning('接口地址需以 http:// 或 https:// 开头')
    return false
  }
  if (!f.model || !f.model.trim()) {
    ElMessage.warning('请填写模型名')
    return false
  }
  if (!f.apiKey && !dlg.value.editingId) {
    ElMessage.warning('请填写 API Key')
    return false
  }
  return true
}

async function submit() {
  if (!validateForm()) return
  const f = dlg.value.form
  const payload = {
    name: f.name.trim(),
    provider: f.provider,
    baseUrl: f.baseUrl.trim(),
    model: f.model.trim(),
    apiKey: f.apiKey.trim() || null,
    temperature: f.temperature,
    maxTokens: f.maxTokens,
    isDefault: f.isDefault,
    status: f.status,
  }
  dlg.value.saving = true
  try {
    if (dlg.value.editingId) {
      await updateAiModel(dlg.value.editingId, payload)
      ElMessage.success('模型配置已更新')
    } else {
      await createAiModel(payload)
      ElMessage.success('模型配置已添加')
    }
    dlg.value.visible = false
    await load()
  } finally {
    dlg.value.saving = false
  }
}

async function makeDefault(row) {
  await setDefaultAiModel(row.id)
  ElMessage.success(`「${row.name}」已设为默认模型`)
  await load()
}

async function testRow(row) {
  try {
    const res = await testAiModel({ id: row.id })
    if (res.ok) {
      ElMessageBox.alert(
        `耗时 ${res.latencyMs} ms<br/>模型返回：${escapeHtml(res.reply || '')}<br/>实际模型：${escapeHtml(res.model || row.model)}`,
        `「${row.name}」连接成功`,
        { dangerouslyUseHTMLString: true, type: 'success' },
      )
    } else {
      ElMessageBox.alert(escapeHtml(res.error || '连接失败'), `「${row.name}」连接失败`, {
        dangerouslyUseHTMLString: true,
        type: 'error',
      })
    }
  } catch (e) {
    // 拦截器已提示
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除模型配置「${row.name}」吗？`, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  await deleteAiModel(row.id)
  ElMessage.success('已删除')
  await load()
}

function escapeHtml(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

onMounted(async () => {
  try {
    await load()
  } catch (e) {
    // 拦截器已提示
  }
})
</script>

<template>
  <div class="ai-page">
    <section class="page-hero teal">
      <span class="page-hero-icon"><el-icon><Cpu /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">模型配置</div>
        <div class="page-hero-sub">对话模型用于知识库 AI 问答与智能体对话；按 OpenAI 兼容格式调用 /chat/completions，API Key 只保存在后端，列表只显示脱敏值。</div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ list.length }}</b> 个模型配置</span>
          <span class="page-chip green"><b>{{ list.filter((m) => m.status === 1).length }}</b> 启用</span>
          <span class="page-chip amber"><b>{{ defaultName }}</b> 默认模型</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增模型</el-button>
      </div>
    </section>

    <div class="card ai-card">
      <div class="ai-card-head">
        <div>
          <div class="card-title" style="margin-bottom: 0">模型列表</div>
          <div class="ai-card-sub">支持 DeepSeek 预设与任意 OpenAI 兼容服务（通义 compatible-mode、硅基流动、自建网关等）</div>
        </div>
        <span class="ai-total">共 {{ list.length }} 条</span>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="还没有模型配置，点右上角「新增模型」添加">
        <el-table-column label="配置名称" min-width="165">
          <template #default="{ row }">
            <div class="ai-name-line">
              <span class="ai-avatar" :class="row.isDefault ? 'default' : ''">
                <el-icon><Cpu /></el-icon>
              </span>
              <div class="ai-name-text">
                <div class="ai-name">{{ row.name }}</div>
                <div v-if="row.isDefault" class="ai-default-tag">默认模型</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="供应商" width="88">
          <template #default="{ row }">
            <span class="ai-provider" :class="row.provider === 'deepseek' ? 'deepseek' : 'custom'">
              {{ providerLabel[row.provider] || row.provider }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="baseUrl" label="接口地址" min-width="160" show-overflow-tooltip>
          <template #default="{ row }"><span class="ai-mono">{{ row.baseUrl }}</span></template>
        </el-table-column>
        <el-table-column prop="model" label="模型" min-width="125" show-overflow-tooltip>
          <template #default="{ row }"><span class="ai-model-chip">{{ row.model }}</span></template>
        </el-table-column>
        <el-table-column label="API Key" width="118">
          <template #default="{ row }">
            <span class="ai-key">{{ row.apiKeyMask || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="参数" width="130">
          <template #default="{ row }">
            <span class="ai-params"><b>T</b> {{ row.temperature }} · <b>max</b> {{ row.maxTokens }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <span class="ai-status" :class="row.status === 1 ? 'on' : 'off'">
              <i></i>{{ row.status === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="214" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="testRow(row)">测试</el-button>
            <el-button link type="primary" size="small" :disabled="row.isDefault === 1" @click="makeDefault(row)">设为默认</el-button>
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dlg.visible" :title="dlg.editingId ? '编辑模型配置' : '新增模型配置'" width="560px">
      <el-form label-width="96px">
        <el-form-item label="配置名称" required>
          <el-input v-model="dlg.form.name" maxlength="64" placeholder="如 DeepSeek 对话" />
        </el-form-item>
        <el-form-item label="供应商">
          <el-select v-model="dlg.form.provider" style="width: 100%" @change="onProviderChange">
            <el-option v-for="p in presets" :key="p.provider" :label="p.label" :value="p.provider" />
          </el-select>
          <div class="ai-form-hint">{{ currentHint }}</div>
        </el-form-item>
        <el-form-item label="接口地址" required>
          <el-input v-model="dlg.form.baseUrl" placeholder="https://api.deepseek.com" />
          <div class="ai-form-hint">不带 /chat/completions 也可以，调用时会自动拼接</div>
        </el-form-item>
        <el-form-item label="模型名" required>
          <el-input v-model="dlg.form.model" placeholder="deepseek-chat" />
        </el-form-item>
        <el-form-item label="API Key" :required="!dlg.editingId">
          <el-input
            v-model="dlg.form.apiKey"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="dlg.editingId && dlg.keyMask ? `留空表示不修改已保存的 Key（${dlg.keyMask}）` : '请输入 API Key'"
          />
        </el-form-item>
        <el-form-item label="温度 / 输出">
          <div class="ai-param-row">
            <el-input-number v-model="dlg.form.temperature" :min="0" :max="2" :step="0.1" :precision="2" controls-position="right" />
            <span class="ai-form-hint inline">temperature（0~2）</span>
          </div>
          <div class="ai-param-row" style="margin-top: 8px">
            <el-input-number v-model="dlg.form.maxTokens" :min="64" :max="16384" :step="64" controls-position="right" />
            <span class="ai-form-hint inline">max_tokens（64~16384）</span>
          </div>
        </el-form-item>
        <el-form-item label="默认 / 状态">
          <el-switch v-model="dlg.form.isDefault" :active-value="1" :inactive-value="0" active-text="设为默认" style="margin-right: 18px" />
          <el-switch v-model="dlg.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>

      <div v-if="dlg.testResult" class="ai-test-result" :class="{ ok: dlg.testResult.ok, fail: !dlg.testResult.ok }">
        {{ dlg.testResult.text }}
      </div>

      <template #footer>
        <el-button :loading="dlg.testing" @click="doTest">测试连接</el-button>
        <span style="flex: 1"></span>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ai-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ai-card {
  padding: 16px 18px 16px;
}

.ai-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 14px;
  margin-bottom: 12px;
  border-bottom: 1px dashed #e9eef7;
}

.ai-card-sub {
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
}

.ai-total {
  font-size: 12px;
  color: #64748b;
  background: #f6f8fc;
  border: 1px solid #e8eef7;
  padding: 3px 10px;
  border-radius: 999px;
  white-space: nowrap;
}

.ai-name-line {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ai-avatar {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  color: #0f766e;
  background: linear-gradient(135deg, #e6fbf8, #ccfbf1);
  border: 1px solid #c3f2ea;
}

.ai-avatar.default {
  color: #fff;
  background: linear-gradient(135deg, #14b8a6, #0ea5e9);
  border-color: transparent;
  box-shadow: 0 6px 14px -6px rgba(20, 184, 166, 0.65);
}

.ai-name {
  font-weight: 600;
  color: #0f172a;
  font-size: 13px;
  line-height: 1.35;
}

.ai-default-tag {
  display: inline-block;
  margin-top: 2px;
  font-size: 10px;
  line-height: 16px;
  padding: 0 6px;
  border-radius: 999px;
  color: #1d4ed8;
  background: #e8f0ff;
}

.ai-provider {
  display: inline-block;
  font-size: 11px;
  line-height: 20px;
  padding: 0 9px;
  border-radius: 999px;
  font-weight: 500;
}

.ai-provider.deepseek {
  color: #1d4ed8;
  background: #e8f0ff;
}

.ai-provider.custom {
  color: #6d28d9;
  background: #f3edff;
}

.ai-mono {
  font-family: var(--font-mono);
  font-size: 12px;
  color: #475569;
}

.ai-model-chip {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #0f766e;
  background: #eafaf7;
  border: 1px solid #c9f0e8;
  padding: 1px 7px;
  border-radius: 6px;
}

.ai-key {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #64748b;
}

.ai-params {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.ai-params b {
  color: #94a3b8;
  font-weight: 600;
}

.ai-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  line-height: 20px;
  padding: 0 8px;
  border-radius: 999px;
}

.ai-status i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.ai-status.on {
  color: #15803d;
  background: #e7fbef;
}

.ai-status.off {
  color: #64748b;
  background: #f1f5f9;
}

.ai-form-hint {
  font-size: 11px;
  color: #94a3b8;
  line-height: 1.6;
  margin-top: 4px;
}

.ai-form-hint.inline {
  margin-top: 0;
  margin-left: 8px;
}

.ai-param-row {
  display: flex;
  align-items: center;
}

.ai-test-result {
  margin-top: 4px;
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 12px;
  line-height: 1.7;
  word-break: break-word;
}

.ai-test-result.ok {
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  color: #15803d;
}

.ai-test-result.fail {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
}
</style>
