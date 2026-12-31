<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { checkReference, isScriptReference, missing } from './model.js'
import { download, readText } from './markdown.js'

const props = defineProps({ form: Object, locked: Boolean, links: Array })
const name = ref('')
const picker = ref()
const targetRefPath = ref('')
const viewingFile = ref(null)

const references = computed(() => [...new Set([...(props.form.references || []), ...(props.links || [])])])
const absent = computed(() => missing({ ...props.form, references: references.value }))
const original = path => props.form.files.find(file => file.name === path)

function formatBytes(text) {
  const bytes = new TextEncoder().encode(text || '').length
  return bytes < 1024 ? `${bytes} B` : `${(bytes / 1024).toFixed(1)} KB`
}

function refStatus(path) {
  const parts = []
  if (props.links.includes(path)) parts.push('正文引用')
  if (isScriptReference(path)) parts.push('脚本仅保留引用')
  else if (original(path)) parts.push(`已上传 (${formatBytes(original(path).content)})`)
  else parts.push('未上传原件')
  return parts.join(' · ')
}

function add(path) {
  checkReference(path)
  if (!props.form.references.includes(path)) props.form.references.push(path)
}

function addReference() {
  try {
    add(name.value.trim())
    name.value = ''
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function pickFor(path = '') {
  targetRefPath.value = path
  picker.value?.click()
}

async function attach(event) {
  const file = event.target.files[0]
  event.target.value = ''
  const boundPath = targetRefPath.value
  targetRefPath.value = ''
  const form = props.form
  if (!file) return
  try {
    const content = await readText(file)
    if (props.locked || form !== props.form) return
    let path = boundPath
    if (!path) {
      const matches = absent.value.filter(item => !isScriptReference(item) && item.split('/').at(-1) === file.name)
      if (matches.length > 1) throw Error('存在多个同名引用，请点击对应行的「上传原件」')
      path = matches[0] || file.name
    }
    if (isScriptReference(path)) throw Error('不支持导入或运行脚本原件')
    if (original(path)) {
      form.files = form.files.map(f => (f.name === path ? { name: path, content } : f))
      ElMessage.success(`已更新：${path}`)
      return
    }
    add(path)
    form.files.push({ name: path, content })
    ElMessage.success(`已上传：${path}`)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function remove(path) {
  if (original(path)) {
    props.form.files = props.form.files.filter(file => file.name !== path)
    if (viewingFile.value?.name === path) viewingFile.value = null
  } else {
    props.form.references = props.form.references.filter(item => item !== path)
  }
}
</script>

<template>
  <div class="refs-box">
    <div v-if="!locked" class="refs-toolbar">
      <el-input
        v-model="name"
        placeholder="相对路径，如 references/检查口径.md"
        clearable
        @keyup.enter="addReference"
      />
      <el-button :disabled="!name.trim()" @click="addReference">添加引用</el-button>
      <el-button icon="Paperclip" @click="pickFor('')">上传原件 (.md/.txt)</el-button>
      <input ref="picker" hidden type="file" accept=".md,.txt" @change="attach">
    </div>

    <div v-if="!references.length" class="refs-empty">暂无参考资料</div>

    <div v-else class="refs-list">
      <div v-for="path in references" :key="path" class="ref-row">
        <div class="ref-main">
          <span class="ref-path">{{ path }}</span>
          <span class="ref-meta">{{ refStatus(path) }}</span>
        </div>
        <div class="ref-actions">
          <template v-if="original(path)">
            <el-button link type="primary" size="small" @click="viewingFile = viewingFile?.name === path ? null : original(path)">
              {{ viewingFile?.name === path ? '收起' : '查看' }}
            </el-button>
            <el-button link type="primary" size="small" @click="download(path.split('/').at(-1), original(path).content)">
              下载
            </el-button>
          </template>
          <el-button
            v-else-if="!locked && !isScriptReference(path)"
            link
            type="primary"
            size="small"
            @click="pickFor(path)"
          >
            上传原件
          </el-button>
          <el-button
            v-if="!locked && (original(path) || !links.includes(path))"
            link
            type="danger"
            size="small"
            @click="remove(path)"
          >
            {{ original(path) ? '移除原件' : '移除' }}
          </el-button>
        </div>
      </div>
    </div>

    <div v-if="viewingFile" class="ref-viewer">
      <div class="ref-viewer-head">
        <strong>{{ viewingFile.name }}</strong>
        <el-button link size="small" @click="viewingFile = null">关闭</el-button>
      </div>
      <pre class="ref-viewer-body">{{ viewingFile.content }}</pre>
    </div>
  </div>
</template>

<style scoped>
.refs-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.refs-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}

.refs-toolbar .el-button + .el-button {
  margin-left: 0;
}

.refs-empty {
  color: var(--ink-400);
  font-size: 12px;
  padding: 6px 0;
}

.refs-list {
  display: flex;
  flex-direction: column;
}

.ref-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 8px 2px;
  border-bottom: 1px solid #eef2f7;
}

.ref-row:last-child {
  border-bottom: none;
}

.ref-main {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
  min-width: 0;
}

.ref-path {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-800);
  overflow-wrap: anywhere;
}

.ref-meta {
  font-size: 12px;
  color: var(--ink-500);
}

.ref-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ref-viewer {
  border-radius: 8px;
  border: 1px solid #dbe3ef;
  background: #ffffff;
  overflow: hidden;
}

.ref-viewer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 12px;
  background: #f8fafc;
  border-bottom: 1px solid #eef2f7;
  font-size: 12px;
}

.ref-viewer-body {
  margin: 0;
  padding: 10px 12px;
  max-height: 180px;
  overflow: auto;
  font-size: 12px;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--ink-700);
}
</style>
