<script setup>
defineOptions({ name: 'Knowledge' })
import { ref, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getBases, createBase, updateBase, deleteBase,
  getDocuments, uploadDocument, deleteDocument, downloadDocument,
  getChunks, searchKnowledge, getSearchConfig, qaKnowledgeStream, getQaModels, rebuildVectors, getVectorStatus,
} from '../api/knowledge'
import { getOrgTree } from '../api/system'
import { hasPerm } from '../store/auth'
import FeedbackBar from '../components/FeedbackBar.vue'

const canEdit = computed(() => hasPerm('knowledge:edit'))

// ==================== 知识库 ====================
const bases = ref([])
const currentKbId = ref(null)
const currentBase = computed(() => bases.value.find((b) => b.id === currentKbId.value) || null)

const baseDlg = ref({ visible: false, saving: false, editingId: null, form: emptyBaseForm() })
const orgTree = ref([])

function emptyBaseForm() {
  return { code: '', name: '', description: '', status: 1, orgId: null }
}

async function loadBases(selectId) {
  bases.value = await getBases()
  if (selectId && bases.value.some((b) => b.id === selectId)) {
    currentKbId.value = selectId
  } else if (!bases.value.some((b) => b.id === currentKbId.value)) {
    currentKbId.value = bases.value.length ? bases.value[0].id : null
  }
}

function openBaseDialog(base) {
  if (base) {
    baseDlg.value = {
      visible: true,
      saving: false,
      editingId: base.id,
      form: {
        code: base.code,
        name: base.name,
        description: base.description || '',
        status: base.status,
        orgId: base.orgId,
      },
    }
  } else {
    baseDlg.value = { visible: true, saving: false, editingId: null, form: emptyBaseForm() }
  }
}

async function submitBase() {
  const f = baseDlg.value.form
  if (!f.code || !f.name) {
    ElMessage.warning('请填写知识库编码和名称')
    return
  }
  baseDlg.value.saving = true
  try {
    if (baseDlg.value.editingId) {
      await updateBase(baseDlg.value.editingId, f)
      ElMessage.success('知识库已更新')
      baseDlg.value.visible = false
      await loadBases(currentKbId.value)
    } else {
      const created = await createBase(f)
      ElMessage.success('知识库已创建')
      baseDlg.value.visible = false
      await loadBases(created.id)
    }
  } finally {
    baseDlg.value.saving = false
  }
}

async function removeBase() {
  const b = currentBase.value
  if (!b) return
  try {
    await ElMessageBox.confirm(`确定删除知识库「${b.name}」吗？`, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  await deleteBase(b.id)
  ElMessage.success('已删除')
  currentKbId.value = null
  await loadBases()
}

// ==================== 文档 ====================
const docs = ref([])
const docsLoading = ref(false)
const uploading = ref(0)
const downloadingId = ref(null)
const totalChunks = computed(() => docs.value.reduce((sum, d) => sum + (d.chunkCount || 0), 0))

async function loadDocs() {
  if (!currentKbId.value) {
    docs.value = []
    return
  }
  docsLoading.value = true
  try {
    docs.value = await getDocuments(currentKbId.value)
  } finally {
    docsLoading.value = false
  }
}

async function doUpload(options) {
  const kb = currentBase.value
  if (!kb) {
    ElMessage.warning('请先选择知识库')
    return
  }
  uploading.value++
  try {
    const doc = await uploadDocument(kb.id, options.file)
    if (doc.storageKey) {
      ElMessage.success(`「${doc.name}」解析完成：${doc.chunkCount} 个切片`)
    } else {
      ElMessage.warning(`「${doc.name}」已解析入库（${doc.chunkCount} 个切片），但源文件未存入 MinIO，暂不可下载原件`)
    }
    await loadDocs()
    options.onSuccess?.()
  } catch (e) {
    options.onError?.(e)
  } finally {
    uploading.value--
  }
}

async function downloadDoc(row) {
  if (!row?.storageKey || downloadingId.value != null) return
  downloadingId.value = row.id
  try {
    const blob = await downloadDocument(row.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.name
    document.body.appendChild(a)
    a.click()
    a.remove()
    // 延迟释放 blob URL：过早 revoke 会让浏览器中断尚未落盘的下载（尤其大文件 / 无头环境）
    setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (e) {
    let msg = e?.message || '下载失败'
    const d = e?.response?.data
    if (d instanceof Blob) {
      try {
        const j = JSON.parse(await d.text())
        if (j?.msg) msg = j.msg
      } catch (err) {
        // 非 JSON 错误响应，沿用默认提示
      }
    }
    ElMessage.error(msg)
  } finally {
    downloadingId.value = null
  }
}

async function removeDoc(row) {  try {
    await ElMessageBox.confirm(`确定删除文档「${row.name}」及其 ${row.chunkCount} 个切片吗？`, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  await deleteDocument(row.id)
  ElMessage.success('已删除')
  await loadDocs()
}

// ==================== 切片抽屉 ====================
const chunkDrawer = ref({ visible: false, loading: false, doc: null, list: [] })

async function openChunks(row) {
  chunkDrawer.value = { visible: true, loading: true, doc: row, list: [] }
  try {
    const list = await getChunks(row.id)
    chunkDrawer.value.list = list.map((c) => ({
      ...c,
      table: c.chunkType === 'TABLE' ? parseTable(c.content) : null,
    }))
  } finally {
    chunkDrawer.value.loading = false
  }
}

// ==================== 检索测试 ====================
const searchForm = ref({ query: '', topK: 5 })
const searching = ref(false)
const hasSearched = ref(false)
const searchResult = ref({ mode: '', vectorModel: '', vectorNote: '', rerank: false, rerankModel: '', rerankNote: '', rewrite: false, rewriteModel: '', rewriteNote: '', rewrittenQueries: [], debug: null, hits: [] })
const vectorStatus = ref({ enabled: false, model: '', missingChunks: 0, rerankEnabled: false, rerankModel: '', rewriteEnabled: false })
const rebuilding = ref(false)

// ==================== 检索调试面板 ====================
const debugOpen = ref(false)
const searchConfig = ref({ bm25Weight: 0.55, vectorWeight: 0.45, candidateLimit: 40, vectorEnabled: true, vectorModel: '', rewriteEnabled: true, rerankEnabled: true, rerankModel: '' })
const searchParams = ref({ bm25Weight: 0.55, vectorWeight: 0.45, candidates: 40, vector: true, rewrite: true, rerank: true })
const paramsTouched = ref(false)

async function loadSearchConfig() {
  try {
    const c = await getSearchConfig()
    searchConfig.value = { ...searchConfig.value, ...(c || {}) }
    if (!paramsTouched.value) resetSearchParams()
  } catch (e) {
    // 忽略：调试参数用默认值
  }
}

function resetSearchParams() {
  const c = searchConfig.value
  searchParams.value = {
    bm25Weight: c.bm25Weight ?? 0.55,
    vectorWeight: c.vectorWeight ?? 0.45,
    candidates: c.candidateLimit ?? 40,
    vector: !!c.vectorEnabled,
    rewrite: !!c.rewriteEnabled,
    rerank: !!c.rerankEnabled,
  }
  paramsTouched.value = false
}

function markParamsTouched() {
  paramsTouched.value = true
}

function stageDetailText(stage) {
  const d = stage?.detail || {}
  const parts = []
  for (const [k, v] of Object.entries(d)) {
    if (v == null || v === '') continue
    if (Array.isArray(v)) {
      if (v.length) parts.push(`${k}: ${v.join(' | ')}`)
    } else {
      parts.push(`${k}: ${v}`)
    }
  }
  return parts.join(' · ')
}

async function loadVectorStatus() {
  try {
    vectorStatus.value = { enabled: false, model: '', missingChunks: 0, rerankEnabled: false, rerankModel: '', rewriteEnabled: false, ...(await getVectorStatus()) }
  } catch (e) {
    // 忽略：状态仅作提示
  }
}

async function doRebuildVectors() {
  if (!currentBase.value || rebuilding.value) return
  rebuilding.value = true
  try {
    const data = await rebuildVectors(currentBase.value.id)
    ElMessage.success(`已为 ${data?.chunks ?? 0} 个切片重建向量（${data?.model || 'embedding'}）`)
    await loadVectorStatus()
  } catch (e) {
    // 错误提示由拦截器统一弹出
  } finally {
    rebuilding.value = false
  }
}

function hitScoreTitle(h) {
  const parts = [h.rerankScore != null ? `最终分 ${h.score}（重排相关度）` : `综合分 ${h.score}`]
  if (h.fusedScore != null) parts.push(`重排前融合分 ${h.fusedScore}`)
  if (h.bm25Score != null) parts.push(`BM25 ${h.bm25Score}`)
  if (h.vectorScore != null) parts.push(`向量余弦 ${h.vectorScore}`)
  return parts.join(' · ')
}

function searchModeLabel() {
  const base =
    searchResult.value.mode === 'hybrid'
      ? `混合检索 · BM25 + 向量${searchResult.value.vectorModel ? `（${searchResult.value.vectorModel}）` : ''}`
      : 'BM25 关键词'
  let out = base
  if (searchResult.value.rewrite) {
    out += ` + 改写${searchResult.value.rewriteModel ? `（${searchResult.value.rewriteModel}）` : ''}`
  }
  if (searchResult.value.rerank) {
    out += ` + 重排${searchResult.value.rerankModel ? `（${searchResult.value.rerankModel}）` : ''}`
  }
  return out
}

async function doSearch() {
  if (!currentBase.value) {
    ElMessage.warning('请先选择知识库')
    return
  }
  const q = searchForm.value.query.trim()
  if (!q) {
    ElMessage.warning('请输入检索关键词')
    return
  }
  searching.value = true
  try {
    const data = await searchKnowledge({
      kbId: currentBase.value.id,
      query: q,
      topK: searchForm.value.topK,
      ...(debugOpen.value ? searchParams.value : {}),
    })
    searchResult.value = {
      mode: data.mode || 'bm25',
      vectorModel: data.vectorModel || '',
      vectorNote: data.vectorNote || '',
      rerank: !!data.rerank,
      rerankModel: data.rerankModel || '',
      rerankNote: data.rerankNote || '',
      rewrite: !!data.rewrite,
      rewriteModel: data.rewriteModel || '',
      rewriteNote: data.rewriteNote || '',
      rewrittenQueries: Array.isArray(data.rewrittenQueries) ? data.rewrittenQueries : [],
      debug: data.debug || null,
      hits: (data.hits || []).map((h) => ({ ...h, table: h.chunkType === 'TABLE' ? parseTable(h.content) : null })),
    }
    hasSearched.value = true
  } finally {
    searching.value = false
  }
}

/** 把表格切片的 markdown 转成 { header, rows } 供页面渲染 */
function parseTable(md) {
  const lines = String(md || '').split('\n').filter((l) => l.trim().startsWith('|'))
  if (!lines.length) return null
  const parseRow = (line) =>
    line
      .trim()
      .replace(/^\|/, '')
      .replace(/\|$/, '')
      .split(/(?<!\\)\|/)
      .map((s) => s.trim().replace(/\\\|/g, '|'))
  const cells = lines.map(parseRow)
  const header = cells[0] || []
  const rows = []
  for (let i = 1; i < cells.length; i++) {
    const row = cells[i]
    if (row.every((c) => /^:?-{2,}:?$/.test(c))) continue
    rows.push(row)
  }
  return { header, rows }
}

function resetSearch() {
  hasSearched.value = false
  searchResult.value = { mode: '', vectorModel: '', vectorNote: '', rerank: false, rerankModel: '', rerankNote: '', rewrite: false, rewriteModel: '', rewriteNote: '', rewrittenQueries: [], debug: null, hits: [] }
}

// ==================== AI 问答（BM25 召回 + 可选对话模型） ====================
const rightTab = ref('search')

function emptyCitationCheck() {
  return { valid: true, total: 0, cited: [], invalid: [], uncited: [], warning: '' }
}

function emptyQaResult() {
  return {
    answer: '',
    model: '',
    modelName: '',
    promptTokens: 0,
    completionTokens: 0,
    references: [],
    searchMode: '',
    vectorModel: '',
    vectorNote: '',
    rerank: false,
    rerankModel: '',
    rerankNote: '',
    rewrite: false,
    rewriteModel: '',
    rewriteNote: '',
    rewrittenQueries: [],
    citationCheck: emptyCitationCheck(),
    traceId: '',
  }
}

const qaForm = ref({ query: '', topK: 4, modelId: null })
const asking = ref(false)
const hasAsked = ref(false)
const qaModels = ref([])
const qaResult = ref(emptyQaResult())
const flashRef = ref(0)

// 加载问答可选模型（启用且有 Key），默认选中系统默认模型
async function loadQaModels() {
  try {
    qaModels.value = (await getQaModels()) || []
    if (qaModels.value.length && !qaModels.value.some((m) => m.id === qaForm.value.modelId)) {
      const def = qaModels.value.find((m) => m.isDefault) || qaModels.value[0]
      qaForm.value.modelId = def.id
    }
  } catch (e) {
    // 接口报错已由拦截器提示，仍可留空走默认模型
  }
}

// 把回答按 [n] / 【n】 切成文本与引用标记片段，供模板安全渲染（不使用 v-html）
const answerSegments = computed(() => {
  const ans = qaResult.value.answer || ''
  const total = (qaResult.value.references || []).length
  const out = []
  const re = /(\[\s*\d{1,3}\s*\]|【\s*\d{1,3}\s*】)/g
  let last = 0
  let m
  while ((m = re.exec(ans)) !== null) {
    if (m.index > last) {
      out.push({ type: 'text', text: ans.slice(last, m.index), key: `t${last}` })
    }
    const num = parseInt(m[0].replace(/\D/g, ''), 10)
    out.push({
      type: 'cite',
      num,
      raw: m[0],
      invalid: num < 1 || num > total,
      key: `c${m.index}`,
    })
    last = m.index + m[0].length
  }
  if (last < ans.length) {
    out.push({ type: 'text', text: ans.slice(last), key: `t${last}` })
  }
  return out
})

function isCited(n) {
  return (qaResult.value.citationCheck?.cited || []).includes(n)
}

let flashTimer = null
function focusRef(n) {
  const el = document.getElementById(`kb-ref-${n}`)
  if (!el) return
  el.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
  flashRef.value = n
  if (flashTimer) clearTimeout(flashTimer)
  flashTimer = setTimeout(() => {
    flashRef.value = 0
  }, 1300)
}

async function doAsk() {
  if (!currentBase.value) {
    ElMessage.warning('请先选择知识库')
    return
  }
  const q = qaForm.value.query.trim()
  if (!q) {
    ElMessage.warning('请输入要提问的内容')
    return
  }
  if (asking.value) return
  asking.value = true
  hasAsked.value = true
  qaResult.value = emptyQaResult()
  try {
    await qaKnowledgeStream(
      {
        kbId: currentBase.value.id,
        query: q,
        topK: qaForm.value.topK,
        modelId: qaForm.value.modelId || null,
      },
      {
        refs: (meta) => {
          if (!meta) return
          qaResult.value.searchMode = meta.searchMode || ''
          qaResult.value.vectorModel = meta.vectorModel || ''
          qaResult.value.vectorNote = meta.vectorNote || ''
          qaResult.value.rerank = !!meta.rerank
          qaResult.value.rerankModel = meta.rerankModel || ''
          qaResult.value.rerankNote = meta.rerankNote || ''
          qaResult.value.rewrite = !!meta.rewrite
          qaResult.value.rewriteModel = meta.rewriteModel || ''
          qaResult.value.rewriteNote = meta.rewriteNote || ''
          qaResult.value.rewrittenQueries = Array.isArray(meta.rewrittenQueries) ? meta.rewrittenQueries : []
          qaResult.value.model = meta.model || ''
          qaResult.value.modelName = meta.modelName || ''
          qaResult.value.references = (meta.references || []).map((h) => ({
            ...h,
            table: h.chunkType === 'TABLE' ? parseTable(h.content) : null,
          }))
        },
        delta: (d) => {
          if (d?.content) qaResult.value.answer += d.content
        },
        done: (vo) => {
          if (!vo) return
          if (vo.answer != null) qaResult.value.answer = vo.answer
          qaResult.value.model = vo.model || qaResult.value.model
          qaResult.value.modelName = vo.modelName || qaResult.value.modelName
          qaResult.value.promptTokens = vo.promptTokens || 0
          qaResult.value.completionTokens = vo.completionTokens || 0
          if (vo.searchMode) qaResult.value.searchMode = vo.searchMode
          if (vo.vectorModel) qaResult.value.vectorModel = vo.vectorModel
          if (vo.vectorNote) qaResult.value.vectorNote = vo.vectorNote
          qaResult.value.rerank = !!vo.rerank
          qaResult.value.rerankModel = vo.rerankModel || ''
          qaResult.value.rerankNote = vo.rerankNote || ''
          if (vo.rewrite != null) qaResult.value.rewrite = !!vo.rewrite
          if (vo.rewriteModel) qaResult.value.rewriteModel = vo.rewriteModel
          if (vo.rewriteNote) qaResult.value.rewriteNote = vo.rewriteNote
          if (Array.isArray(vo.rewrittenQueries)) qaResult.value.rewrittenQueries = vo.rewrittenQueries
          if (Array.isArray(vo.references)) {
            qaResult.value.references = vo.references.map((h) => ({
              ...h,
              table: h.chunkType === 'TABLE' ? parseTable(h.content) : null,
            }))
          }
          qaResult.value.citationCheck = { ...emptyCitationCheck(), ...(vo.citationCheck || {}) }
          if (vo.traceId) qaResult.value.traceId = vo.traceId
        },
      },
    )
  } catch (e) {
    if (!qaResult.value.answer && !qaResult.value.references.length) hasAsked.value = false
    ElMessage.error(e?.message || '问答失败，请稍后重试')
  } finally {
    asking.value = false
  }
}

function resetQa() {
  hasAsked.value = false
  flashRef.value = 0
  qaResult.value = emptyQaResult()
}

// ==================== 工具 ====================
function formatSize(b) {
  if (b == null) return '—'
  if (b < 1024) return `${b} B`
  if (b < 1024 * 1024) return `${(b / 1024).toFixed(1)} KB`
  return `${(b / 1024 / 1024).toFixed(1)} MB`
}

function formatTime(t) {
  if (!t) return '—'
  return String(t).replace('T', ' ').slice(0, 16)
}

watch(currentKbId, () => {
  resetSearch()
  resetQa()
  loadDocs()
  loadVectorStatus()
})

onMounted(async () => {
  try {
    await loadBases()
    await loadDocs()
    await loadQaModels()
    await loadVectorStatus()
    await loadSearchConfig()
    if (canEdit.value) {
      orgTree.value = await getOrgTree()
    }
  } catch (e) {
    // 接口报错已由拦截器提示
  }
})
</script>

<template>
  <div class="kb-page">
    <section class="page-hero teal">
      <span class="page-hero-icon"><el-icon><Collection /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">知识库</div>
        <div class="page-hero-sub">上传 docx / pdf / txt / md 文档，按结构感知切片后建立 BM25 索引，支撑检索测试与 AI 问答（RAG）。</div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ bases.length }}</b> 个知识库</span>
          <span class="page-chip"><b>{{ docs.length }}</b> 篇文档</span>
          <span class="page-chip"><b>{{ totalChunks }}</b> 个切片</span>
          <span v-if="currentBase" class="page-chip"><el-icon><Document /></el-icon>{{ currentBase.name }} · {{ currentBase.code }}</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-select v-model="currentKbId" placeholder="选择知识库" style="width: 210px" :disabled="!bases.length">
          <el-option v-for="b in bases" :key="b.id" :label="`${b.name}（${b.code}）`" :value="b.id" />
        </el-select>
        <el-button :icon="Refresh" @click="loadBases(currentKbId)">刷新</el-button>
        <template v-if="canEdit">
          <el-button type="primary" :icon="Plus" @click="openBaseDialog(null)">新建知识库</el-button>
          <el-button :icon="Edit" :disabled="!currentBase" @click="openBaseDialog(currentBase)">编辑</el-button>
          <el-button type="danger" plain :icon="Delete" :disabled="!currentBase" @click="removeBase">删除</el-button>
        </template>
      </div>
    </section>

    <div v-if="currentBase" class="kb-meta-line">
      <span class="kb-chip">{{ currentBase.code }}</span>
      <span class="kb-desc">{{ currentBase.description || '暂无描述' }}</span>
      <span class="kb-meta-right">文档 {{ docs.length }} 篇 · 切片 {{ totalChunks }} 个</span>
    </div>

    <div class="kb-grid">
      <!-- 文档列表 -->
      <div class="card kb-docs">
        <div class="toolbar" style="margin-bottom: 12px">
          <span class="card-title" style="margin-bottom: 0">文档</span>
          <span class="spacer"></span>
          <el-upload
            v-if="canEdit && currentBase"
            :show-file-list="false"
            :http-request="doUpload"
            accept=".docx,.pdf,.txt,.md"
            multiple
          >
            <el-button type="primary" :loading="uploading > 0">上传文档</el-button>
          </el-upload>
        </div>

        <div v-if="!currentBase" class="kb-empty">还没有知识库，先新建一个</div>
        <el-table
          v-else
          v-loading="docsLoading"
          :data="docs"
          size="small"
          empty-text="还没有文档，上传 docx / pdf / txt / md"
        >
          <el-table-column prop="name" label="文件名" min-width="170" show-overflow-tooltip />
          <el-table-column label="类型" width="62">
            <template #default="{ row }"><span class="kb-type">{{ row.fileType }}</span></template>
          </el-table-column>
          <el-table-column label="大小" width="78">
            <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column prop="charCount" label="字数" width="76" />
          <el-table-column prop="chunkCount" label="切片" width="60" />
          <el-table-column label="上传时间" width="132">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="160" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openChunks(row)">切片</el-button>
              <el-button
                v-if="row.storageKey"
                link
                type="primary"
                size="small"
                :loading="downloadingId === row.id"
                title="下载上传时的原始文件"
                @click="downloadDoc(row)"
              >
                下载
              </el-button>
              <el-button v-if="canEdit" link type="danger" size="small" @click="removeDoc(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <!-- 检索测试 / AI 问答 -->
      <div class="card kb-search">
        <el-tabs v-model="rightTab" class="kb-tabs">
          <el-tab-pane label="检索测试" name="search">
            <div class="toolbar" style="margin-bottom: 12px">
              <span class="kb-mode-tag" :class="{ hybrid: searchResult.mode === 'hybrid' }">
                {{ searchModeLabel() }}
              </span>
              <span class="spacer"></span>
              <span class="kb-sub">
                向量服务：{{ vectorStatus.enabled ? vectorStatus.model || '已启用' : '未启用' }}{{
                  vectorStatus.missingChunks ? ` · 待补齐 ${vectorStatus.missingChunks} 片` : ''
                }}
                · 重排：{{ vectorStatus.rerankEnabled ? vectorStatus.rerankModel || '已启用' : '未启用' }}
                · 改写：{{ vectorStatus.rewriteEnabled ? '已启用' : '未启用' }}
              </span>
              <el-button size="small" :type="debugOpen ? 'primary' : ''" plain @click="debugOpen = !debugOpen">
                调试面板
              </el-button>
              <el-button
                v-if="canEdit"
                size="small"
                :loading="rebuilding"
                :disabled="!currentBase"
                title="为当前知识库全部切片重新生成向量（切换 embedding 模型或补齐历史数据时用）"
                @click="doRebuildVectors"
              >
                重建向量
              </el-button>
            </div>

            <div class="kb-search-bar">
          <el-input
            v-model="searchForm.query"
            placeholder="输入问题或关键词，回车检索"
            clearable
            @keyup.enter="doSearch"
          />
          <el-select v-model="searchForm.topK" style="width: 92px">
            <el-option label="3 条" :value="3" />
            <el-option label="5 条" :value="5" />
            <el-option label="10 条" :value="10" />
          </el-select>
          <el-button type="primary" :loading="searching" :disabled="!currentBase" @click="doSearch">检索</el-button>
        </div>

        <div v-if="debugOpen" class="kb-debug-panel">
          <div class="kb-debug-title">
            <span>检索参数（仅本次请求生效，不改全局配置）</span>
            <el-button link type="primary" size="small" @click="resetSearchParams">恢复默认</el-button>
          </div>
          <div class="kb-debug-grid">
            <div class="kb-debug-row">
              <label>BM25 权重 <b>{{ searchParams.bm25Weight.toFixed(2) }}</b></label>
              <el-slider v-model="searchParams.bm25Weight" :min="0" :max="1" :step="0.05" @change="markParamsTouched" />
            </div>
            <div class="kb-debug-row">
              <label>向量权重 <b>{{ searchParams.vectorWeight.toFixed(2) }}</b></label>
              <el-slider v-model="searchParams.vectorWeight" :min="0" :max="1" :step="0.05" @change="markParamsTouched" />
            </div>
            <div class="kb-debug-row kb-debug-row-short">
              <label>候选上限 <b>{{ searchParams.candidates }}</b></label>
              <el-input-number v-model="searchParams.candidates" :min="5" :max="40" :step="1" size="small" controls-position="right" @change="markParamsTouched" />
            </div>
            <div class="kb-debug-row kb-debug-row-short">
              <label>向量召回</label>
              <el-switch v-model="searchParams.vector" size="small" @change="markParamsTouched" />
            </div>
            <div class="kb-debug-row kb-debug-row-short">
              <label>查询改写</label>
              <el-switch v-model="searchParams.rewrite" size="small" @change="markParamsTouched" />
            </div>
            <div class="kb-debug-row kb-debug-row-short">
              <label>交叉重排</label>
              <el-switch v-model="searchParams.rerank" size="small" @change="markParamsTouched" />
            </div>
          </div>
          <div class="kb-debug-actions">
            <el-button type="primary" size="small" :loading="searching" :disabled="!currentBase" @click="doSearch">
              用当前参数重新检索
            </el-button>
            <span class="kb-debug-hint">
              全局：BM25 {{ searchConfig.bm25Weight }} / 向量 {{ searchConfig.vectorWeight }} ·
              候选上限 {{ searchConfig.candidateLimit }} · 向量模型 {{ searchConfig.vectorModel || '—' }}
            </span>
          </div>
        </div>

        <div v-if="searchResult.vectorNote" class="kb-vector-note">{{ searchResult.vectorNote }}</div>
        <div v-if="searchResult.rerankNote" class="kb-vector-note">{{ searchResult.rerankNote }}</div>
        <div v-if="searchResult.rewriteNote" class="kb-vector-note">{{ searchResult.rewriteNote }}</div>
        <div v-if="searchResult.rewrite && searchResult.rewrittenQueries.length" class="kb-rewrite-row">
          <span class="kb-rewrite-label">改写检索</span>
          <span v-for="(q, i) in searchResult.rewrittenQueries" :key="i" class="kb-rewrite-chip">{{ q }}</span>
        </div>

        <div v-if="debugOpen && hasSearched && searchResult.debug" class="kb-debug-stages">
          <div class="kb-debug-stage-head">
            <span>检索阶段明细</span>
            <span>总耗时 {{ searchResult.debug.totalMs }} ms</span>
          </div>
          <div v-for="s in searchResult.debug.stages" :key="s.name" class="kb-debug-stage">
            <span class="kb-debug-stage-name" :class="{ off: !s.ok }">{{ s.label }}</span>
            <span class="kb-debug-stage-ms">{{ s.ms }} ms</span>
            <span class="kb-debug-stage-detail">{{ stageDetailText(s) }}</span>
          </div>
        </div>

        <div v-if="hasSearched && !searchResult.hits.length" class="kb-empty">
          没有命中片段，换个关键词试试
        </div>
        <div v-else class="kb-hits">
          <div v-for="(h, i) in searchResult.hits" :key="h.chunkId" class="kb-hit">
            <div class="kb-hit-head">
              <span class="kb-rank">#{{ i + 1 }}</span>
              <span class="kb-hit-doc">{{ h.docName }}</span>
              <span class="kb-hit-seq">第 {{ h.seq }} 片</span>
              <span v-if="h.chunkType === 'TABLE'" class="kb-tag table">表格</span>
              <span v-if="h.matchType === 'BOTH' || h.matchType === 'BM25'" class="kb-src bm25">BM25</span>
              <span v-if="h.matchType === 'BOTH' || h.matchType === 'VECTOR'" class="kb-src vec">向量</span>
              <span v-if="h.bm25Score != null" class="kb-hit-sub">BM25 {{ h.bm25Score }}</span>
              <span v-if="h.vectorScore != null" class="kb-hit-sub">余弦 {{ h.vectorScore }}</span>
              <span v-if="h.fusedScore != null" class="kb-hit-sub">融合 {{ h.fusedScore }}</span>
              <span v-if="h.rerankScore != null" class="kb-hit-sub rerank">重排 {{ h.rerankScore }}</span>
              <span class="kb-hit-score" :title="hitScoreTitle(h)">{{ h.score }}</span>
            </div>
            <div v-if="h.section" class="kb-hit-section">{{ h.section }}</div>
            <div v-if="h.table" class="kb-hit-content kb-table-wrap">
              <table class="kb-table">
                <thead>
                  <tr><th v-for="(c, ci) in h.table.header" :key="ci">{{ c }}</th></tr>
                </thead>
                <tbody>
                  <tr v-for="(r, ri) in h.table.rows" :key="ri">
                    <td v-for="(c, ci) in r" :key="ci">{{ c }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <pre v-else class="kb-hit-content">{{ h.content }}</pre>
          </div>
          <div v-if="!hasSearched" class="kb-hint">
            输入关键词或自然语言问题测试召回效果；后端为 BM25 + 向量混合检索（本地 bge-small-zh-v1.5），向量服务不可用时自动回退 BM25。只返回命中片段，不调用模型。
          </div>
        </div>
          </el-tab-pane>

          <el-tab-pane label="AI 问答" name="qa">
            <div class="toolbar" style="margin-bottom: 12px">
              <span class="kb-mode-tag qa">混合检索 + 流式对话模型</span>
              <span class="spacer"></span>
              <span class="kb-sub">回答逐段实时输出</span>
              <el-select
                v-model="qaForm.modelId"
                style="width: 136px"
                placeholder="默认模型"
                :disabled="!qaModels.length"
                title="选择回答使用的对话模型"
              >
                <el-option
                  v-for="m in qaModels"
                  :key="m.id"
                  :label="m.name"
                  :value="m.id"
                >
                  <span>{{ m.name }}</span>
                  <span class="kb-qa-model-opt">{{ m.model }}{{ m.isDefault ? ' · 默认' : '' }}</span>
                </el-option>
              </el-select>
            </div>

            <div class="kb-qa-form">
              <el-input
                v-model="qaForm.query"
                type="textarea"
                :rows="3"
                resize="none"
                maxlength="1000"
                show-word-limit
                placeholder="输入问题，如：合同预付款比例有什么要求？"
                @keydown.ctrl.enter="doAsk"
              />
              <div class="kb-qa-bar">
                <el-select v-model="qaForm.topK" style="width: 108px">
                  <el-option label="召回 3 条" :value="3" />
                  <el-option label="召回 4 条" :value="4" />
                  <el-option label="召回 6 条" :value="6" />
                  <el-option label="召回 8 条" :value="8" />
                </el-select>
                <span class="kb-sub">Ctrl + Enter 发送</span>
                <span class="spacer"></span>
                <el-button type="primary" :loading="asking" :disabled="!currentBase" @click="doAsk">提问</el-button>
              </div>
            </div>

            <div v-if="hasAsked" class="kb-qa-result">
              <div class="kb-qa-answer-head">
                <span class="kb-qa-label">回答</span>
                <span v-if="qaResult.modelName || qaResult.model" class="kb-qa-model">
                  {{ qaResult.modelName || qaResult.model }}<template v-if="qaResult.modelName && qaResult.model"> · {{ qaResult.model }}</template>
                </span>
                <span v-if="qaResult.promptTokens || qaResult.completionTokens" class="kb-qa-tokens">
                  {{ qaResult.promptTokens }} + {{ qaResult.completionTokens }} tokens
                </span>
                <span v-if="asking" class="kb-qa-live">生成中</span>
              </div>
              <div v-if="qaResult.vectorNote" class="kb-vector-note">{{ qaResult.vectorNote }}</div>
              <div v-if="qaResult.rerankNote" class="kb-vector-note">{{ qaResult.rerankNote }}</div>
              <div v-if="qaResult.rewriteNote" class="kb-vector-note">{{ qaResult.rewriteNote }}</div>
              <div v-if="qaResult.rewrite && qaResult.rewrittenQueries.length" class="kb-rewrite-row">
                <span class="kb-rewrite-label">改写检索</span>
                <span v-for="(q, i) in qaResult.rewrittenQueries" :key="i" class="kb-rewrite-chip">{{ q }}</span>
              </div>
              <div class="kb-qa-answer">
                <template v-if="qaResult.answer">
                  <template v-for="seg in answerSegments" :key="seg.key">
                    <span v-if="seg.type === 'text'">{{ seg.text }}</span>
                    <span
                      v-else
                      class="kb-cite"
                      :class="{ invalid: seg.invalid }"
                      :title="seg.invalid ? '无效引用编号（无对应引用片段）' : `查看引用片段 [${seg.num}]`"
                      @click="!seg.invalid && focusRef(seg.num)"
                    >{{ seg.invalid ? seg.raw : `[${seg.num}]` }}</span>
                  </template>
                  <span v-if="asking" class="stream-cursor"></span>
                </template>
                <span v-else-if="asking" class="kb-qa-wait">正在检索并生成回答…</span>
              </div>
              <div v-if="qaResult.citationCheck.warning" class="kb-cite-warning">
                <el-icon><WarningFilled /></el-icon>
                <span>{{ qaResult.citationCheck.warning }}</span>
              </div>
              <FeedbackBar v-if="qaResult.answer && !asking" biz-type="QA"
                :ref-id="qaResult.traceId" :question="qaForm.query" />

              <template v-if="qaResult.references.length">
                <div class="kb-qa-refs-head">
                  引用片段（{{ qaResult.references.length }}）
                  <span class="kb-qa-refs-sub">
                    已引用 {{ (qaResult.citationCheck.cited || []).length }} 条 · 点击回答中的 [n] 可定位
                  </span>
                </div>
                <div class="kb-hits qa-refs">
                  <div
                    v-for="(h, i) in qaResult.references"
                    :id="'kb-ref-' + (i + 1)"
                    :key="h.chunkId"
                    class="kb-hit"
                    :class="{ flash: flashRef === i + 1 }"
                  >
                    <div class="kb-hit-head">
                      <span class="kb-rank">[{{ i + 1 }}]</span>
                      <span class="kb-ref-state" :class="isCited(i + 1) ? 'cited' : 'uncited'">
                        {{ isCited(i + 1) ? '已引用' : '未引用' }}
                      </span>
                      <span class="kb-hit-doc">{{ h.docName }}</span>
                      <span class="kb-hit-seq">第 {{ h.seq }} 片</span>
                      <span v-if="h.chunkType === 'TABLE'" class="kb-tag table">表格</span>
                      <span class="kb-hit-score">{{ h.score }}</span>
                    </div>
                    <div v-if="h.section" class="kb-hit-section">{{ h.section }}</div>
                    <div v-if="h.table" class="kb-hit-content kb-table-wrap">
                      <table class="kb-table">
                        <thead>
                          <tr><th v-for="(c, ci) in h.table.header" :key="ci">{{ c }}</th></tr>
                        </thead>
                        <tbody>
                          <tr v-for="(r, ri) in h.table.rows" :key="ri">
                            <td v-for="(c, ci) in r" :key="ci">{{ c }}</td>
                          </tr>
                        </tbody>
                      </table>
                    </div>
                    <pre v-else class="kb-hit-content">{{ h.content }}</pre>
                  </div>
                </div>
              </template>
            </div>
            <div v-else class="kb-hint">
              先用混合检索（BM25 + 向量）从当前知识库召回相关切片，再交给「系统管理 → 模型配置」里的对话模型流式作答，答案会标注引用编号。未配置模型时请管理员先添加并设为默认。
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>

    <!-- 新建 / 编辑知识库 -->
    <el-dialog v-model="baseDlg.visible" :title="baseDlg.editingId ? '编辑知识库' : '新建知识库'" width="460px">
      <el-form label-width="76px">
        <el-form-item label="编码">
          <el-input v-model="baseDlg.form.code" :disabled="!!baseDlg.editingId" placeholder="如 risk-rule" />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="baseDlg.form.name" placeholder="如 合同审查制度库" />
        </el-form-item>
        <el-form-item label="所属组织">
          <el-tree-select
            v-model="baseDlg.form.orgId"
            :data="orgTree"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            default-expand-all
            :disabled="!!baseDlg.editingId"
            placeholder="默认当前用户组织"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="baseDlg.form.description" type="textarea" :rows="3" placeholder="可选" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="baseDlg.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="baseDlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="baseDlg.saving" @click="submitBase">保存</el-button>
      </template>
    </el-dialog>

    <!-- 切片明细 -->
    <el-drawer v-model="chunkDrawer.visible" :title="`切片明细 · ${chunkDrawer.doc?.name || ''}`" size="640px">
      <div v-loading="chunkDrawer.loading" class="kb-chunks">
        <div v-for="c in chunkDrawer.list" :key="c.id" class="kb-chunk">
          <div class="kb-chunk-head">
            <span class="kb-rank">{{ c.seq }}</span>
            <span v-if="c.chunkType === 'TABLE'" class="kb-tag table">表格</span>
            <span v-else class="kb-tag">正文</span>
            <span v-if="c.section" class="kb-chunk-section">{{ c.section }}</span>
            <span class="kb-chunk-len">{{ c.charCount }} 字</span>
          </div>
          <div v-if="c.table" class="kb-table-wrap">
            <table class="kb-table">
              <thead>
                <tr><th v-for="(h, hi) in c.table.header" :key="hi">{{ h }}</th></tr>
              </thead>
              <tbody>
                <tr v-for="(r, ri) in c.table.rows" :key="ri">
                  <td v-for="(cell, ci) in r" :key="ci">{{ cell }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <pre v-else class="kb-chunk-text">{{ c.content }}</pre>
        </div>
        <div v-if="!chunkDrawer.loading && !chunkDrawer.list.length" class="kb-empty">暂无切片</div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.kb-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.kb-docs,
.kb-search {
  padding: 16px 18px;
}

.kb-meta-line {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 14px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid #e8edf6;
  font-size: 12px;
  color: #64748b;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.025);
}

.kb-chip {
  font-family: var(--font-mono);
  background: #f1f5f9;
  color: #475569;
  padding: 1px 8px;
  border-radius: 5px;
  flex-shrink: 0;
}

.kb-desc {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kb-meta-right {
  color: #94a3b8;
}

.kb-grid {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 14px;
  align-items: start;
}

@media (max-width: 1180px) {
  .kb-grid {
    grid-template-columns: 1fr;
  }
}

.kb-empty {
  padding: 28px 0;
  text-align: center;
  font-size: 13px;
  color: #94a3b8;
}

.kb-type {
  font-size: 11px;
  font-family: Consolas, Menlo, monospace;
  color: #64748b;
  background: #f1f5f9;
  padding: 1px 6px;
  border-radius: 4px;
}

.kb-mode-tag {
  font-size: 11px;
  color: #1d4ed8;
  background: #dbeafe;
  border: 1px solid #bfdbfe;
  padding: 1px 8px;
  border-radius: 999px;
}

.kb-mode-tag.hybrid {
  color: #0f766e;
  background: #ccfbf1;
  border-color: #99f6e4;
}

.kb-rewrite-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0 0 10px;
}

.kb-rewrite-label {
  font-size: 11px;
  color: #64748b;
}

.kb-rewrite-chip {
  display: inline-block;
  max-width: 100%;
  padding: 2px 8px;
  font-size: 12px;
  line-height: 1.6;
  color: #1d4ed8;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  border-radius: 999px;
  word-break: break-all;
}

.kb-debug-panel {
  margin: 0 0 12px;
  padding: 10px 12px;
  border: 1px solid #c7d2fe;
  border-radius: 8px;
  background: #f8fafc;
}

.kb-debug-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
  font-size: 12px;
  font-weight: 600;
  color: #334155;
}

.kb-debug-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 6px 0;
}

.kb-debug-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.kb-debug-row label {
  flex: 0 0 92px;
  font-size: 11px;
  color: #64748b;
}

.kb-debug-row label b {
  color: #0f766e;
  font-family: Consolas, Menlo, monospace;
}

.kb-debug-row :deep(.el-slider) {
  flex: 1;
  min-width: 100px;
}

.kb-debug-row-short :deep(.el-input-number) {
  width: 120px;
}

.kb-debug-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 8px;
}

.kb-debug-hint {
  font-size: 11px;
  color: #94a3b8;
}

.kb-debug-stages {
  margin: 0 0 12px;
  padding: 8px 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fafc;
}

.kb-debug-stage-head {
  display: flex;
  justify-content: space-between;
  margin-bottom: 6px;
  font-size: 11px;
  font-weight: 600;
  color: #475569;
}

.kb-debug-stage {
  display: grid;
  grid-template-columns: 108px 58px 1fr;
  gap: 8px;
  padding: 3px 0;
  border-top: 1px dashed #e2e8f0;
}

.kb-debug-stage-name {
  font-size: 11px;
  font-weight: 600;
  color: #1d4ed8;
}

.kb-debug-stage-name.off {
  color: #b45309;
}

.kb-debug-stage-ms {
  font-family: Consolas, Menlo, monospace;
  font-size: 10px;
  color: #64748b;
}

.kb-debug-stage-detail {
  font-size: 11px;
  line-height: 1.5;
  color: #475569;
  word-break: break-all;
}

.kb-vector-note {
  margin: 0 0 10px;
  padding: 6px 10px;
  font-size: 12px;
  line-height: 1.6;
  color: #b45309;
  background: #fff7ed;
  border: 1px solid #fed7aa;
  border-radius: 8px;
}

.kb-src {
  font-size: 10px;
  font-weight: 600;
  padding: 0 5px;
  border-radius: 4px;
  line-height: 1.6;
}

.kb-src.bm25 {
  color: #1d4ed8;
  background: #e0e7ff;
}

.kb-src.vec {
  color: #0f766e;
  background: #ccfbf1;
}

.kb-hit-sub {
  font-family: Consolas, Menlo, monospace;
  font-size: 10px;
  color: #94a3b8;
}

.kb-hit-sub.rerank {
  color: #b45309;
  font-weight: 600;
}

.kb-qa-live {
  font-size: 11px;
  color: #2563eb;
  background: #dbeafe;
  padding: 0 6px;
  border-radius: 999px;
}

.kb-qa-wait {
  color: #94a3b8;
}

.stream-cursor {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  vertical-align: -0.15em;
  background: #2563eb;
  animation: kb-blink 0.9s steps(2, start) infinite;
}

@keyframes kb-blink {
  to {
    visibility: hidden;
  }
}

.kb-search-bar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.kb-search-bar .el-input {
  flex: 1;
  min-width: 0;
}

.kb-search-bar .el-select,
.kb-search-bar .el-button {
  flex-shrink: 0;
}

.kb-hint {
  font-size: 12px;
  color: #94a3b8;
  line-height: 1.7;
  padding: 18px 4px;
}

.kb-hits {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 560px;
  overflow: auto;
}

.kb-hit {
  border: 1px solid #e8ecf3;
  border-radius: 10px;
  padding: 10px 12px;
  background: #fafbfd;
}

.kb-hit-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
}

.kb-rank {
  font-size: 11px;
  font-weight: 700;
  color: #1d4ed8;
  background: #dbeafe;
  border-radius: 4px;
  padding: 0 6px;
}

.kb-hit-doc {
  font-weight: 600;
  color: #0f172a;
}

.kb-hit-seq {
  color: #94a3b8;
}

.kb-hit-score {
  margin-left: auto;
  font-family: Consolas, Menlo, monospace;
  color: #059669;
  font-weight: 600;
}

.kb-hit-section {
  margin-top: 6px;
  font-size: 11px;
  color: #64748b;
}

.kb-hit-content {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.7;
  color: #334155;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 180px;
  overflow: auto;
}

.kb-tag {
  font-size: 11px;
  padding: 0 6px;
  border-radius: 4px;
  background: #f1f5f9;
  color: #64748b;
}

.kb-tag.table {
  background: #fef3c7;
  color: #b45309;
}

.kb-chunks {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 120px;
}

.kb-chunk {
  border: 1px solid #e8ecf3;
  border-radius: 10px;
  padding: 10px 12px;
  background: #fafbfd;
}

.kb-chunk-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
}

.kb-chunk-section {
  color: #64748b;
  font-size: 11px;
}

.kb-chunk-len {
  margin-left: auto;
  color: #94a3b8;
  font-size: 11px;
}

.kb-chunk-text {
  margin: 8px 0 0;
  font-family: inherit;
  font-size: 12px;
  line-height: 1.7;
  color: #334155;
  white-space: pre-wrap;
  word-break: break-word;
}

.kb-table-wrap {
  margin-top: 6px;
  max-height: 220px;
  overflow: auto;
}

.kb-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
  line-height: 1.5;
}

.kb-table th,
.kb-table td {
  border: 1px solid #e2e8f0;
  padding: 4px 8px;
  text-align: left;
  color: #334155;
  vertical-align: top;
}

.kb-table th {
  background: #f1f5f9;
  color: #0f172a;
  font-weight: 600;
  white-space: nowrap;
}

.kb-tabs :deep(.el-tabs__header) {
  margin-bottom: 12px;
}

.kb-tabs :deep(.el-tabs__item) {
  font-size: 13px;
  font-weight: 600;
}

.kb-sub {
  font-size: 12px;
  color: #94a3b8;
}

.kb-mode-tag.qa {
  color: #6d28d9;
  background: #ede9fe;
  border-color: #ddd6fe;
}

.kb-qa-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.kb-qa-bar {
  display: flex;
  align-items: center;
  gap: 8px;
}

.kb-qa-bar .spacer {
  flex: 1;
}

.kb-qa-model-opt {
  margin-left: 10px;
  font-size: 12px;
  color: #94a3b8;
}

.kb-qa-result {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kb-qa-answer-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
}

.kb-qa-label {
  font-size: 11px;
  font-weight: 700;
  color: #6d28d9;
  background: #ede9fe;
  border-radius: 4px;
  padding: 0 6px;
}

.kb-qa-model {
  color: #64748b;
}

.kb-qa-tokens {
  margin-left: auto;
  font-family: Consolas, Menlo, monospace;
  color: #94a3b8;
  font-size: 11px;
}

.kb-qa-answer {
  border: 1px solid #e8ecf3;
  border-radius: 10px;
  padding: 12px 14px;
  background: #fafbfd;
  font-size: 13px;
  line-height: 1.8;
  color: #1e293b;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 340px;
  overflow: auto;
}

.kb-qa-refs-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  font-weight: 600;
  color: #64748b;
}

.kb-qa-refs-sub {
  font-weight: 400;
  font-size: 11px;
  color: #94a3b8;
}

.kb-cite {
  display: inline-block;
  margin: 0 1px;
  padding: 0 4px;
  border-radius: 4px;
  background: #ede9fe;
  color: #6d28d9;
  font-size: 11px;
  font-weight: 700;
  line-height: 1.5;
  cursor: pointer;
  transition: background 0.15s ease;
}

.kb-cite:hover {
  background: #ddd6fe;
}

.kb-cite.invalid {
  background: #fee2e2;
  color: #b91c1c;
  cursor: default;
  text-decoration: line-through;
}

.kb-cite-warning {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fff7ed;
  border: 1px solid #fed7aa;
  color: #b45309;
  font-size: 12px;
  line-height: 1.6;
}

.kb-ref-state {
  font-size: 11px;
  padding: 0 6px;
  border-radius: 4px;
  line-height: 18px;
}

.kb-ref-state.cited {
  background: #ede9fe;
  color: #6d28d9;
}

.kb-ref-state.uncited {
  background: #f1f5f9;
  color: #94a3b8;
}

.kb-hit.flash {
  border-color: #a78bfa;
  box-shadow: 0 0 0 2px rgba(139, 92, 246, 0.18);
  transition: box-shadow 0.2s ease, border-color 0.2s ease;
}

.kb-hits.qa-refs {
  max-height: 320px;
}
</style>
