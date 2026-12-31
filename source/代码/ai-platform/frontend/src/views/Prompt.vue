<script setup>
defineOptions({ name: 'Prompt' })
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Refresh, Plus, Search, Upload, Download, CopyDocument, Clock,
} from '@element-plus/icons-vue'
import {
  listPrompts, createPrompt, updatePrompt, deletePrompt,
  listPromptVersions, rollbackPrompt, exportPromptSkill, importPromptSkill,
} from '../api/prompt'
import { hasPerm } from '../store/auth'

const canEdit = computed(() => hasPerm('prompt:edit'))

// 展示用占位符文本（避免在模板表达式中直接写花括号）
const varHint = '{' + '{变量名}' + '}'
const varExample = '{' + '{kbNames}' + '}'
function varLabel(name) {
  return '{' + '{' + name + '}' + '}'
}

const scenes = {
  AGENT: { label: '智能体', cls: 'violet' },
  QA: { label: '知识库问答', cls: 'blue' },
  WORKFLOW: { label: '工作流', cls: 'teal' },
  JUDGE: { label: '评测', cls: 'amber' },
  OTHER: { label: '通用', cls: 'slate' },
}
const sceneOptions = Object.entries(scenes).map(([value, s]) => ({ value, label: s.label }))
function sceneLabel(s) {
  return scenes[s]?.label || s || '通用'
}
function sceneClass(s) {
  return scenes[s]?.cls || 'slate'
}

const rows = ref([])
const loading = ref(false)
const query = ref({ keyword: '', scene: '', status: '' })

const stats = computed(() => ({
  total: rows.value.length,
  enabled: rows.value.filter((r) => r.status === 1).length,
  withVars: rows.value.filter((r) => (r.variables || []).length).length,
  scenes: new Set(rows.value.map((r) => r.scene)).size,
}))

async function load() {
  loading.value = true
  try {
    const params = {}
    const kw = query.value.keyword.trim()
    if (kw) params.keyword = kw
    if (query.value.scene) params.scene = query.value.scene
    if (query.value.status !== '' && query.value.status !== null && query.value.status !== undefined) {
      params.status = query.value.status
    }
    rows.value = (await listPrompts(params)) || []
  } finally {
    loading.value = false
  }
}

function resetQuery() {
  query.value = { keyword: '', scene: '', status: '' }
  load()
}

function snippet(content, max = 80) {
  const s = String(content || '').replace(/\s+/g, ' ').trim()
  return s.length > max ? s.slice(0, max) + '…' : s
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '—'
}

function extractVariables(content) {
  const out = []
  const re = new RegExp(/\{\{\s*([A-Za-z_][A-Za-z0-9_.\-]*)\s*\}\}/.source, 'g')
  let m
  while ((m = re.exec(String(content || '')))) {
    if (!out.includes(m[1])) out.push(m[1])
  }
  return out
}

function renderWithVars(content, vars) {
  return String(content || '').replace(/\{\{\s*([A-Za-z_][A-Za-z0-9_.\-]*)\s*\}\}/g, (all, key) => {
    const val = vars ? vars[key] : undefined
    return val !== undefined && val !== null && String(val).trim() !== '' ? val : all
  })
}

// ---------- 新建 / 编辑（含变量实时预览） ----------
const SAMPLE_VARS = {
  agentName: '风险制度问答助手',
  kbNames: '风险管理制度库（演示）',
  question: '合同审批流程有哪些关键控制点？',
  expectedAnswer: '合同审批需经过业务部门、法务与财务会签。',
  answer: '合同审批需经过业务、法务、财务会签后由分管领导审批。',
  workflowName: '合同风险审查流程',
}
const SAMPLE_PLACEHOLDER = {
  agentName: '智能体名称',
  kbNames: '绑定知识库名称',
  question: '示例问题',
  expectedAnswer: '参考答案',
  answer: '实际回答',
  workflowName: '工作流名称',
}

function emptyForm() {
  return { code: '', name: '', scene: 'AGENT', description: '', content: '', status: 1, changeNote: '' }
}

const dlg = ref({ visible: false, saving: false, editingId: null, originalVersion: 0, form: emptyForm(), previewVars: {} })

const dialogVariables = computed(() => extractVariables(dlg.value.form.content))
const renderedPreview = computed(() => renderWithVars(dlg.value.form.content, dlg.value.previewVars))
const missingVars = computed(() => {
  const pv = dlg.value.previewVars || {}
  return dialogVariables.value.filter((k) => pv[k] === undefined || pv[k] === null || String(pv[k]).trim() === '')
})
const missingText = computed(() => missingVars.value.map((k) => varLabel(k)).join('、'))

function syncPreviewVars() {
  const pv = dlg.value.previewVars || {}
  for (const k of dialogVariables.value) {
    if (pv[k] === undefined) pv[k] = SAMPLE_VARS[k] || ''
  }
  dlg.value.previewVars = pv
}

function onContentInput() {
  syncPreviewVars()
}

function openCreate() {
  dlg.value = { visible: true, saving: false, editingId: null, originalVersion: 0, form: emptyForm(), previewVars: {} }
}

function openEdit(row) {
  dlg.value = {
    visible: true,
    saving: false,
    editingId: row.id,
    originalVersion: row.version || 1,
    form: {
      code: row.code || '',
      name: row.name || '',
      scene: row.scene || 'AGENT',
      description: row.description || '',
      content: row.content || '',
      status: row.status ?? 1,
      changeNote: '',
    },
    previewVars: {},
  }
  syncPreviewVars()
}

async function savePrompt() {
  const f = dlg.value.form
  if (!f.name.trim()) {
    ElMessage.warning('请填写提示词名称')
    return
  }
  if (!dlg.value.editingId && !/^[A-Za-z][A-Za-z0-9_-]{1,63}$/.test(f.code.trim())) {
    ElMessage.warning('编码需以字母开头，仅支持字母、数字、下划线和短横线（2~64 位）')
    return
  }
  if (!f.content.trim()) {
    ElMessage.warning('请填写提示词内容')
    return
  }
  const payload = {
    code: f.code.trim(),
    name: f.name.trim(),
    scene: f.scene,
    description: f.description || '',
    content: f.content,
    status: f.status,
    changeNote: f.changeNote || '',
  }
  dlg.value.saving = true
  try {
    const editing = dlg.value.editingId
    if (editing) {
      const updated = await updatePrompt(editing, payload)
      if (updated && updated.version > dlg.value.originalVersion) {
        ElMessage.success(`已保存为 v${updated.version}`)
      } else {
        ElMessage.success('已保存')
      }
    } else {
      await createPrompt(payload)
      ElMessage.success('提示词已创建')
    }
    dlg.value.visible = false
    await load()
  } finally {
    dlg.value.saving = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除提示词「${row.name}（${row.code}）」吗？其历史版本将一并删除。`, '删除确认', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch (e) {
    return
  }
  await deletePrompt(row.id)
  ElMessage.success('已删除')
  await load()
}

// ---------- 版本历史 / 回滚 ----------
const verDlg = ref({ visible: false, promptId: null, promptName: '', loading: false, list: [], rolling: false })

async function loadVersions() {
  const id = verDlg.value.promptId
  if (!id) return
  verDlg.value.loading = true
  try {
    const list = await listPromptVersions(id)
    if (verDlg.value.promptId === id) verDlg.value.list = list || []
  } finally {
    if (verDlg.value.promptId === id) verDlg.value.loading = false
  }
}

async function openVersions(row) {
  verDlg.value = { visible: true, promptId: row.id, promptName: row.name, loading: true, list: [], rolling: false }
  await loadVersions()
}

async function doRollback(v) {
  const id = verDlg.value.promptId
  if (!id) return
  try {
    await ElMessageBox.confirm(
      `将「${verDlg.value.promptName}」的内容回滚至 v${v.version}？回滚会生成新的版本记录，历史版本仍保留。`,
      '版本回滚',
      { type: 'warning', confirmButtonText: '回滚', cancelButtonText: '取消' },
    )
  } catch (e) {
    return
  }
  verDlg.value.rolling = true
  try {
    const updated = await rollbackPrompt(id, v.version)
    ElMessage.success(`已回滚至 v${v.version} 内容${updated?.version ? `，当前版本 v${updated.version}` : ''}`)
    await Promise.all([load(), loadVersions()])
  } finally {
    verDlg.value.rolling = false
  }
}

// ---------- Skill 导出 / 导入 ----------
const exportingId = ref(null)
const importing = ref(false)

async function downloadSkill(row) {
  if (exportingId.value != null) return
  exportingId.value = row.id
  try {
    const blob = await exportPromptSkill(row.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${row.code}-v${row.version}.skill.zip`
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 60000)
    ElMessage.success('Skill 包已导出')
  } catch (e) {
    let msg = e?.message || '导出失败'
    const d = e?.response?.data
    if (d instanceof Blob) {
      try {
        const obj = JSON.parse(await d.text())
        if (obj?.msg) msg = obj.msg
      } catch (_) {
        // 非 JSON 错误体，保留默认提示
      }
    }
    ElMessage.error(msg)
  } finally {
    exportingId.value = null
  }
}

function beforeImport(file) {
  if (!/\.(zip|json|md)$/i.test(file.name || '')) {
    ElMessage.warning('仅支持 .skill.zip、.json 或 .md 文件')
    return false
  }
  if (file.size > 2 * 1024 * 1024) {
    ElMessage.warning('Skill 包不能超过 2MB')
    return false
  }
  return true
}

async function handleImport(opt) {
  if (!opt?.file || importing.value) return
  importing.value = true
  try {
    const res = await importPromptSkill(opt.file)
    if (res?.codeRenamed) {
      ElMessage.success(`导入成功：「${res.prompt?.name || ''}」已创建，编码由 ${res.originalCode || '—'} 自动重命名为 ${res.prompt?.code || ''}`)
    } else {
      ElMessage.success(`导入成功：${res?.prompt?.name || '提示词模板'}`)
    }
    await load()
  } catch (e) {
    // 错误提示由请求拦截器统一弹出
  } finally {
    importing.value = false
  }
}

// ---------- 复制 ----------
async function copyText(text, tip = '已复制') {
  const value = String(text ?? '')
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(value)
      ElMessage.success(tip)
      return
    }
  } catch (e) {
    // 降级用 execCommand
  }
  try {
    const ta = document.createElement('textarea')
    ta.value = value
    ta.setAttribute('readonly', '')
    ta.style.position = 'fixed'
    ta.style.top = '-1000px'
    document.body.appendChild(ta)
    ta.select()
    const ok = document.execCommand('copy')
    ta.remove()
    if (ok) ElMessage.success(tip)
    else ElMessage.warning('复制失败，请手动选择复制')
  } catch (e) {
    ElMessage.warning('复制失败，请手动选择复制')
  }
}

onMounted(load)
</script>

<template>
  <div class="sys-page prompt-page">
    <section class="page-hero violet">
      <span class="page-hero-icon"><el-icon><MagicStick /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">提示词</div>
        <div class="page-hero-sub">集中管理提示词模板与版本：支持 {{ varHint }} 变量与实时预览、版本历史与回滚，并可打包为 Skill 包导出或导入分享。</div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ stats.total }}</b> 个模板</span>
          <span class="page-chip green"><b>{{ stats.enabled }}</b> 启用</span>
          <span class="page-chip"><b>{{ stats.withVars }}</b> 含变量</span>
          <span class="page-chip"><b>{{ stats.scenes }}</b> 个场景</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-upload
          v-if="canEdit"
          class="import-upload"
          accept=".zip,.json,.md"
          :show-file-list="false"
          :before-upload="beforeImport"
          :http-request="handleImport"
        >
          <el-button :icon="Upload" :loading="importing">导入 Skill</el-button>
        </el-upload>
        <el-button v-if="canEdit" type="primary" :icon="Plus" @click="openCreate">新建提示词</el-button>
      </div>
    </section>

    <div class="card prompt-card">
      <div class="filter-bar">
        <el-input
          v-model="query.keyword"
          placeholder="搜索编码 / 名称 / 说明"
          clearable
          :prefix-icon="Search"
          style="width: 230px"
          @keyup.enter="load"
        />
        <el-select v-model="query.scene" placeholder="适用场景" clearable style="width: 150px" @change="load">
          <el-option v-for="s in sceneOptions" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 110px" @change="load">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="resetQuery">重置</el-button>
        <span class="spacer"></span>
        <span class="filter-count">当前显示 <b>{{ rows.length }}</b> 条</span>
      </div>

      <el-table v-loading="loading" :data="rows" empty-text="暂无提示词模板">
        <el-table-column label="提示词" min-width="210">
          <template #default="{ row }">
            <div class="p-cell">
              <span class="p-avatar"><el-icon><MagicStick /></el-icon></span>
              <div class="p-text">
                <div class="p-name">{{ row.name }}</div>
                <div class="p-code">{{ row.code }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="场景" width="100">
          <template #default="{ row }">
            <span class="scene-tag" :class="sceneClass(row.scene)">{{ sceneLabel(row.scene) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="内容预览" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            <span class="content-preview">{{ snippet(row.content, 46) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="变量" min-width="130">
          <template #default="{ row }">
            <div v-if="(row.variables || []).length" class="var-chips">
              <span v-for="v in row.variables" :key="v" class="var-chip">{{ varLabel(v) }}</span>
            </div>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="版本" width="62" align="center">
          <template #default="{ row }">
            <span class="ver-pill">v{{ row.version || 1 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="74">
          <template #default="{ row }">
            <span class="status-pill" :class="row.status === 1 ? 'on' : 'off'">
              <i></i>{{ row.status === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="130">
          <template #default="{ row }">
            <span class="time-text">{{ formatTime(row.updatedAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="214" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canEdit" link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" size="small" @click="openVersions(row)">版本</el-button>
            <el-button link type="primary" size="small" :loading="exportingId === row.id" @click="downloadSkill(row)">导出 Skill</el-button>
            <el-button v-if="canEdit" link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新建 / 编辑 -->
    <el-dialog
      v-model="dlg.visible"
      :title="dlg.editingId ? `编辑提示词 · ${dlg.form.name || ''}` : '新建提示词'"
      width="980px"
      top="5vh"
      destroy-on-close
      append-to-body
    >
      <el-form label-position="top" class="prompt-form">
        <div class="form-grid">
          <el-form-item label="编码" required>
            <el-input v-model="dlg.form.code" :disabled="!!dlg.editingId" maxlength="64" placeholder="如 risk-qa-assistant（字母开头，可含数字 / _ / -）" />
          </el-form-item>
          <el-form-item label="名称" required>
            <el-input v-model="dlg.form.name" maxlength="64" placeholder="如 风险制度问答助手" />
          </el-form-item>
          <el-form-item label="场景">
            <el-select v-model="dlg.form.scene" style="width: 100%">
              <el-option v-for="s in sceneOptions" :key="s.value" :label="s.label" :value="s.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="状态">
            <el-switch v-model="dlg.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
          </el-form-item>
        </div>
        <el-form-item label="说明">
          <el-input v-model="dlg.form.description" maxlength="255" placeholder="选填：说明适用场景与用法" />
        </el-form-item>

        <div class="editor-grid">
          <div class="editor-pane">
            <div class="pane-head">
              <span class="pane-title">提示词内容 <em>*</em></span>
              <span class="pane-hint">使用 <code>{{ varHint }}</code> 声明变量，如 <code>{{ varExample }}</code></span>
            </div>
            <el-input
              v-model="dlg.form.content"
              type="textarea"
              :rows="14"
              maxlength="8000"
              show-word-limit
              placeholder="填写系统提示词或模板内容，可包含变量占位符"
              class="prompt-textarea"
              @input="onContentInput"
            />
            <div class="var-row">
              <span class="var-label">识别到变量</span>
              <template v-if="dialogVariables.length">
                <span v-for="v in dialogVariables" :key="v" class="var-chip">{{ varLabel(v) }}</span>
              </template>
              <span v-else class="var-empty">暂无变量</span>
            </div>
            <el-form-item v-if="dlg.editingId" label="本次变更说明" style="margin: 10px 0 0">
              <el-input v-model="dlg.form.changeNote" maxlength="255" placeholder="选填；内容有变化时记录到版本历史" />
            </el-form-item>
          </div>

          <div class="preview-pane">
            <div class="pane-head">
              <span class="pane-title">变量示例与预览</span>
              <el-button v-if="dlg.form.content" size="small" text type="primary" :icon="CopyDocument" @click="copyText(renderedPreview, '已复制渲染结果')">复制</el-button>
            </div>
            <div v-if="dialogVariables.length" class="var-inputs">
              <div v-for="v in dialogVariables" :key="v" class="var-input-row">
                <label>{{ varLabel(v) }}</label>
                <el-input v-model="dlg.previewVars[v]" size="small" :placeholder="SAMPLE_PLACEHOLDER[v] || '示例值'" />
              </div>
            </div>
            <div v-else class="var-empty-box">提示词未使用 {{ varHint }}，下方即原文预览</div>
            <pre class="preview-box">{{ renderedPreview || '（暂无内容）' }}</pre>
            <div v-if="missingVars.length" class="preview-warn">未填写示例值的变量将保留占位符：{{ missingText }}</div>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.saving" @click="savePrompt">保存</el-button>
      </template>
    </el-dialog>

    <!-- 版本历史 -->
    <el-drawer v-model="verDlg.visible" :title="`版本历史 · ${verDlg.promptName}`" size="600px" append-to-body>
      <div v-loading="verDlg.loading" class="ver-list">
        <div v-if="!verDlg.list.length && !verDlg.loading" class="ver-empty">
          <el-icon><Clock /></el-icon>
          <span>暂无版本记录</span>
        </div>
        <div v-for="v in verDlg.list" :key="v.id" class="ver-item" :class="{ current: v.current }">
          <div class="ver-head">
            <div class="ver-left">
              <span class="ver-no" :class="{ current: v.current }">v{{ v.version }}</span>
              <span v-if="v.current" class="ver-current">当前版本</span>
              <span class="ver-time">{{ formatTime(v.createdAt) }}</span>
              <span v-if="v.createdByName" class="ver-by">{{ v.createdByName }}</span>
            </div>
            <div class="ver-actions">
              <el-button link type="primary" size="small" :icon="CopyDocument" @click="copyText(v.content, `已复制 v${v.version} 内容`)">复制</el-button>
              <el-button v-if="canEdit && !v.current" link type="warning" size="small" :loading="verDlg.rolling" @click="doRollback(v)">回滚到此版本</el-button>
            </div>
          </div>
          <div v-if="v.changeNote" class="ver-note">{{ v.changeNote }}</div>
          <pre class="ver-content">{{ v.content }}</pre>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.prompt-card {
  padding: 14px 18px 16px;
}

.import-upload {
  display: inline-block;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 10px 12px;
  margin-bottom: 14px;
  border-radius: 12px;
  background: #f8fafd;
  border: 1px solid #eef2f8;
}

.filter-bar .spacer {
  flex: 1;
}

.filter-count {
  font-size: 12px;
  color: #94a3b8;
}

.filter-count b {
  color: #334155;
  font-variant-numeric: tabular-nums;
}

.p-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.p-avatar {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #6d28d9;
  background: linear-gradient(135deg, #f3edff, #ede9fe);
  border: 1px solid #e3d7ff;
  font-size: 15px;
}

.p-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.35;
}

.p-code {
  margin-top: 1px;
  font-family: var(--font-mono);
  font-size: 11px;
  color: #94a3b8;
}

.scene-tag {
  display: inline-block;
  font-size: 11px;
  line-height: 20px;
  padding: 0 9px;
  border-radius: 999px;
  font-weight: 500;
}

.scene-tag.violet {
  color: #6d28d9;
  background: #f3edff;
}

.scene-tag.blue {
  color: #1d4ed8;
  background: #e8f0ff;
}

.scene-tag.teal {
  color: #0f766e;
  background: #e3f9f6;
}

.scene-tag.amber {
  color: #b45309;
  background: #fef3e2;
}

.scene-tag.slate {
  color: #475569;
  background: #eef2f7;
}

.content-preview {
  font-size: 12px;
  color: #475569;
  line-height: 1.5;
}

.var-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.var-chip {
  display: inline-block;
  font-family: var(--font-mono);
  font-size: 11px;
  line-height: 18px;
  padding: 1px 7px;
  border-radius: 999px;
  background: #f3edff;
  color: #6d28d9;
  border: 1px solid #e9ddff;
  white-space: nowrap;
}

.ver-pill {
  display: inline-block;
  font-family: var(--font-mono);
  font-size: 11px;
  line-height: 20px;
  padding: 0 8px;
  border-radius: 999px;
  background: #eef4ff;
  color: #2f56c5;
  border: 1px solid #dbe7ff;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  line-height: 20px;
  padding: 0 8px;
  border-radius: 999px;
}

.status-pill i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.status-pill.on {
  color: #15803d;
  background: #e7fbef;
}

.status-pill.off {
  color: #64748b;
  background: #f1f5f9;
}

.time-text {
  font-size: 12px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
}

/* ---------- 编辑弹窗 ---------- */
.form-grid {
  display: grid;
  grid-template-columns: 1.15fr 1.15fr 0.8fr 0.6fr;
  gap: 10px;
}

.form-grid :deep(.el-form-item) {
  margin-bottom: 10px;
}

.editor-grid {
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  gap: 14px;
  align-items: stretch;
}

.editor-pane,
.preview-pane {
  border: 1px solid #e9eef7;
  border-radius: 12px;
  padding: 10px 12px 12px;
  background: #fbfcfe;
  min-width: 0;
}

.pane-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}

.pane-title {
  font-size: 12px;
  font-weight: 700;
  color: #1e293b;
}

.pane-title em {
  color: #ef4444;
  font-style: normal;
}

.pane-hint {
  font-size: 11px;
  color: #94a3b8;
}

.pane-hint code,
.var-empty-box code {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #6d28d9;
  background: #f3edff;
  padding: 0 4px;
  border-radius: 4px;
}

.prompt-textarea :deep(.el-textarea__inner) {
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.65;
  color: #1e293b;
}

.var-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
  min-height: 22px;
}

.var-label {
  font-size: 11px;
  color: #64748b;
}

.var-empty {
  font-size: 11px;
  color: #94a3b8;
}

.var-inputs {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 8px;
  max-height: 132px;
  overflow: auto;
}

.var-input-row {
  display: grid;
  grid-template-columns: 118px 1fr;
  align-items: center;
  gap: 8px;
}

.var-input-row label {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #6d28d9;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.var-empty-box {
  font-size: 11px;
  color: #94a3b8;
  padding: 6px 0 8px;
}

.preview-box {
  margin: 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: #0f172a;
  color: #e2e8f0;
  font-family: var(--font-mono);
  font-size: 12px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
  min-height: 190px;
  max-height: 300px;
  overflow: auto;
}

.preview-warn {
  margin-top: 8px;
  font-size: 11px;
  color: #b45309;
  background: #fff7ed;
  border: 1px solid #fde8d0;
  border-radius: 8px;
  padding: 5px 8px;
  line-height: 1.5;
}

/* ---------- 版本抽屉 ---------- */
.ver-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 120px;
}

.ver-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 48px 0;
  color: #94a3b8;
  font-size: 12px;
}

.ver-item {
  border: 1px solid #e9eef7;
  border-radius: 12px;
  padding: 10px 12px;
  background: #fbfcfe;
}

.ver-item.current {
  border-color: #d8c9ff;
  background: #faf8ff;
}

.ver-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.ver-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.ver-no {
  font-family: var(--font-mono);
  font-size: 12px;
  font-weight: 700;
  color: #475569;
  background: #eef2f7;
  border-radius: 999px;
  padding: 1px 9px;
}

.ver-no.current {
  color: #fff;
  background: linear-gradient(135deg, #8b5cf6, #6366f1);
}

.ver-current {
  font-size: 11px;
  color: #6d28d9;
  background: #f3edff;
  border-radius: 999px;
  padding: 1px 8px;
}

.ver-time,
.ver-by {
  font-size: 11px;
  color: #94a3b8;
}

.ver-note {
  margin-top: 6px;
  font-size: 12px;
  color: #475569;
}

.ver-content {
  margin: 8px 0 0;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fff;
  border: 1px solid #eef2f8;
  font-family: var(--font-mono);
  font-size: 11px;
  line-height: 1.6;
  color: #334155;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 180px;
  overflow: auto;
}

@media (max-width: 1100px) {
  .form-grid {
    grid-template-columns: 1fr 1fr;
  }
  .editor-grid {
    grid-template-columns: 1fr;
  }
}
</style>
