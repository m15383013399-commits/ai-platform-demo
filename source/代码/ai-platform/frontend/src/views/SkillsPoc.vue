<script setup>
defineOptions({ name: 'SkillsPoc' })
import { computed, nextTick, onActivated, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { authState, hasPerm } from '../store/auth'
import {
  abilities,
  blank,
  categories,
  checks,
  clone,
  codeIssue,
  commit,
  current,
  loadBindingCounts,
  missing,
  modes,
  nextCode,
  readStoredLibrary,
} from '../skillsPoc/model.js'
import { download, linkedFiles, serializeSkill, withLinks } from '../skillsPoc/markdown.js'
import AuthorDialog from '../skillsPoc/AuthorDialog.vue'
import PreviewDialog from '../skillsPoc/PreviewDialog.vue'
import References from '../skillsPoc/References.vue'

const username = authState.user?.username || 'guest'
const origin = window.location?.origin || 'local'

const ceiling = computed(() => (!hasPerm('agent:edit') ? 0 : authState.user?.admin ? 2 : 1))
const rights = [
  { value: 0, label: '仅查看' },
  { value: 1, label: '可编辑' },
  { value: 2, label: '可发布' },
]
const level = ref(ceiling.value)
const access = computed(() => Math.min(level.value, ceiling.value))

const rows = shallowRef([])
const bindingCounts = shallowRef({})
function refreshBindings() {
  if (authState.user?.username === username) bindingCounts.value = loadBindingCounts(localStorage, username, origin)
}
onActivated(refreshBindings)
onMounted(() => window.addEventListener('storage', refreshBindings))
onBeforeUnmount(() => window.removeEventListener('storage', refreshBindings))
const fatal = ref('')
let storeKey = ''
let raw = null
let legacyRaw = null

try {
  const loaded = readStoredLibrary(localStorage, username, origin)
  storeKey = loaded.key
  raw = loaded.raw
  legacyRaw = loaded.legacyRaw
  rows.value = loaded.rows
  bindingCounts.value = loadBindingCounts(localStorage, username, origin)
} catch {
  fatal.value = '无法读取技能库数据，原记录未被覆盖。'
}

const selected = ref('')
const row = computed(() => rows.value.find(r => r.code === selected.value) || null)
const form = ref(blank())
const baseline = ref('')
const dirty = computed(() => JSON.stringify(form.value) !== baseline.value)
const locked = computed(() => !access.value || !!row.value?.disabled)

const query = ref('')
const filter = ref('全部')

function filterBucket(item) {
  if (item.disabled) return '已停用'
  if (!item.versions.length || item.draft) return '草稿'
  return '已发布'
}

function itemStateText(item) {
  if (item.disabled) return '已停用'
  if (item.versions.length && item.draft) return `v${item.versions.length} · 草稿`
  if (item.versions.length) return `v${item.versions.length}`
  return '草稿'
}

function itemMetaText(item) {
  const active = current(item)
  const parts = [item.code]
  if (active.category) parts.push(active.category)
  return parts.join(' · ')
}

const filtered = computed(() => {
  const kw = query.value.trim().toLowerCase()
  return rows.value.filter(item => {
    const active = current(item)
    const matchFilter =
      filter.value === '全部' ||
      (filter.value === '已停用' && item.disabled) ||
      (filter.value === '已发布' && !item.disabled && item.versions.length > 0) ||
      (filter.value === '草稿' && filterBucket(item) === '草稿')
    if (!matchFilter) return false
    if (!kw) return true
    return [active.code, active.name, active.category, active.description]
      .filter(Boolean)
      .join(' ')
      .toLowerCase()
      .includes(kw)
  })
})

const issue = computed(() => codeIssue(form.value.code, row.value ? [] : rows.value))
const links = computed(() => {
  try {
    return linkedFiles(form.value.body)
  } catch {
    return []
  }
})
const allReferences = computed(() => [...new Set([...(form.value.references || []), ...links.value])])
const absent = computed(() => missing({ ...form.value, references: allReferences.value }))

const expanded = ref([])
const author = ref('')
const prompt = ref('')
const preview = ref(null)
const editorScroll = ref()
const versionTitle = ref()
const savedHint = ref('')

const headMetaText = computed(() => {
  const parts = []
  if (form.value.code) parts.push(form.value.code)
  if (dirty.value) parts.push('未保存')
  else if (savedHint.value) parts.push(savedHint.value)
  else if (row.value?.disabled) parts.push('已停用')
  else if (row.value?.draft && row.value?.versions.length) parts.push(`草稿（已发布 v${row.value.versions.length}）`)
  else if (row.value?.versions.length) parts.push(`已发布 v${row.value.versions.length}`)
  else parts.push('草稿')
  return parts.join(' · ')
})

function reset(item, data) {
  selected.value = item?.code || ''
  const empty = blank(nextCode(rows.value))
  const original = item ? current(item) : empty
  baseline.value = JSON.stringify(original)
  form.value = clone(data || original)
  savedHint.value = ''
  editorScroll.value?.scrollTo(0, 0)
}

if (!fatal.value) {
  const initialSelected = (() => {
    try {
      const parsed = JSON.parse(raw || legacyRaw || 'null')
      return parsed?.selected || ''
    } catch {
      return ''
    }
  })()
  reset(rows.value.find(r => r.code === initialSelected) || rows.value[0] || null)
}

async function confirmBox(message, title, buttonText, type = 'warning') {
  try {
    await ElMessageBox.confirm(message, title, {
      confirmButtonText: buttonText,
      cancelButtonText: '取消',
      type,
    })
    return true
  } catch {
    return false
  }
}

const mayLeave = () =>
  !dirty.value || confirmBox('当前修改尚未保存，离开后将丢失。', '放弃未保存的修改？', '放弃修改')

onBeforeRouteLeave(() => (authState.user ? mayLeave() : true))

function beforeUnload(event) {
  if (dirty.value) {
    event.preventDefault()
    event.returnValue = ''
  }
}
onMounted(() => window.addEventListener('beforeunload', beforeUnload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', beforeUnload))

async function select(item, data) {
  if (!(await mayLeave())) return false
  reset(item, data)
  return true
}

async function changeLevel(value) {
  if (value === 0 && (dirty.value || !row.value)) {
    if (!(await select(row.value || rows.value[0] || null))) return
  }
  level.value = value
}

function copySkill() {
  if (!row.value) return
  select(null, {
    ...withLinks(form.value),
    code: nextCode(rows.value),
    name: `${form.value.name || '未命名技能'} 副本`,
  })
}

async function acceptAuthorResult(result) {
  if (author.value === 'rewrite') {
    const { name, category, description, body, constraints, output } = result
    Object.assign(form.value, {
      name,
      category: category || form.value.category || '',
      description,
      body,
      constraints,
      output,
    })
  } else {
    const next = { ...result, code: result.code || nextCode(rows.value) }
    if (!(await select(null, next))) return
  }
  author.value = ''
}

function showPreview(versionNum = 0) {
  try {
    preview.value = { working: withLinks(form.value), initial: versionNum }
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function scrollToVersions() {
  versionTitle.value?.scrollIntoView({ block: 'start' })
}

async function openVersionSection() {
  if (!expanded.value.includes('versions')) {
    expanded.value = [...expanded.value, 'versions']
    await nextTick()
  }
  scrollToVersions()
}

async function loadVersionToDraft(verItem) {
  if (locked.value) return
  if (dirty.value && !(await confirmBox('确定用所选历史版本覆盖当前未保存内容吗？', '载入历史版本', '确认载入'))) {
    return
  }
  form.value = clone(verItem.data)
  ElMessage.info(`已载入 v${verItem.version}`)
}

function exportSkill() {
  try {
    const filename = `${form.value.code || 'SKILL'}-SKILL.md`
    download(filename, serializeSkill(form.value))
    if (form.value.files.length) {
      ElMessage.info('已导出 SKILL.md，附件原件可在参考资料中单独下载')
    } else {
      ElMessage.success(`已导出 ${filename}`)
    }
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function save(action) {
  try {
    if (action === 'toggle' && row.value && !row.value.disabled) {
      const bound = bindingCounts.value[row.value.code] || 0
      const impact = bound > 0
        ? `当前有 ${bound} 个智能体引用该技能，停用后不可编辑或新增绑定，历史版本仍可查看。`
        : '停用后不可编辑、发布或新增绑定，历史版本仍可查看。'
      if (!(await confirmBox(impact, `停用「${current(row.value).name}」？`, '确认停用'))) return
    }
    if (action === 'discardDraft') {
      if (!(await confirmBox(`丢弃未发布草稿，恢复为 v${row.value.versions.length}？`, '丢弃草稿', '确认'))) return
    }
    if (action === 'publish' && absent.value.length) {
      if (!(await confirmBox(`还有 ${absent.value.length} 份参考资料未上传原件，发布版本将仅保留引用路径。`, '继续发布？', '继续发布'))) {
        return
      }
    }
    if ((authState.user?.username || 'guest') !== username) {
      throw Error('登录账号已变化，请刷新页面后重试')
    }

    const payload = ['save', 'publish'].includes(action) ? withLinks(form.value) : null
    const targetCode = action === 'save' || action === 'publish' ? form.value.code : selected.value
    const result = commit({
      storage: localStorage,
      key: storeKey,
      raw,
      legacyRaw,
      level: access.value,
      action,
      code: selected.value,
      data: payload,
    })

    raw = result.raw
    legacyRaw = result.legacyRaw
    rows.value = result.rows
    if (['save', 'publish'].includes(action)) {
      query.value = ''
      filter.value = '全部'
    }
    const updatedRow = rows.value.find(r => r.code === targetCode) || rows.value[0] || null
    reset(updatedRow)

    if (action === 'publish') {
      savedHint.value = `已发布 v${updatedRow.versions.length}`
      ElMessage.success(savedHint.value)
    } else if (action === 'save') {
      savedHint.value = '草稿已保存'
      ElMessage.success(savedHint.value)
    } else if (action === 'discardDraft') {
      savedHint.value = `已恢复 v${updatedRow.versions.length}`
      ElMessage.success(savedHint.value)
    } else {
      savedHint.value = updatedRow?.disabled ? '已停用' : '已启用'
      ElMessage.success(savedHint.value)
    }
  } catch (e) {
    ElMessage.error(`${e.message}（当前输入已保留）`)
  }
}

const previewLabel = computed(() => {
  if (dirty.value) return '当前编辑内容（未保存）'
  if (!row.value) return '新建草稿'
  if (row.value.draft) return '当前草稿'
  if (row.value.versions.length) return `当前内容（v${row.value.versions.length}）`
  return '当前内容'
})
</script>

<template>
  <div class="skills-page">
    <el-alert v-if="fatal" type="error" show-icon :closable="false" :title="fatal" />

    <div v-else class="skills-workspace">
      <!-- 左侧技能目录 -->
      <aside class="card skills-side">
        <div class="side-head">
          <span class="side-head-icon"><el-icon><Collection /></el-icon></span>
          <span class="side-title">技能库</span>
          <span class="side-count">{{ rows.length }}</span>
          <span class="spacer"></span>
          <el-button type="primary" size="small" :disabled="!access" @click="select(null)">
            <el-icon style="margin-right: 3px"><Plus /></el-icon>新建
          </el-button>
        </div>

        <div class="create-ways">
          <el-button size="small" icon="Upload" :disabled="!access" @click="author = 'import'">导入</el-button>
          <el-button size="small" icon="MagicStick" :disabled="!access" @click="author = 'create'">AI 创建</el-button>
        </div>

        <el-input
          v-model="query"
          clearable
          prefix-icon="Search"
          placeholder="搜索名称、编码或分类"
        />
        <el-segmented v-model="filter" size="small" :options="['全部', '草稿', '已发布', '已停用']" block class="status-seg" />

        <div class="skill-list">
          <button
            v-for="item in filtered"
            :key="item.code"
            type="button"
            class="skill-item"
            :class="{ active: selected === item.code, off: item.disabled }"
            :aria-pressed="selected === item.code"
            @click="selected !== item.code && select(item)"
          >
            <div class="skill-item-top">
              <span class="skill-item-name">{{ current(item).name || '未命名技能' }}</span>
              <span class="skill-item-state">{{ itemStateText(item) }}</span>
            </div>
            <div class="skill-item-meta">
              <span class="skill-code">{{ itemMetaText(item) }}</span>
              <span>{{ bindingCounts[item.code] > 0 ? '已绑定 ' + bindingCounts[item.code] : '未绑定' }}</span>
            </div>
          </button>

          <div v-if="!filtered.length" class="side-empty">
            <div>{{ rows.length ? '无匹配技能' : '暂无技能' }}</div>
            <el-button v-if="rows.length" link type="primary" size="small" @click="query = ''; filter = '全部'">
              清除筛选
            </el-button>
          </div>
        </div>

        <div class="side-foot">
          <el-button link icon="ArrowLeft" @click="$router.push('/agent')">返回智能体</el-button>
        </div>
      </aside>

      <!-- 右侧统一编辑器 -->
      <section class="card skills-editor">
        <header class="editor-head">
          <div class="editor-title-row">
            <h2 class="editor-title">{{ !row ? '新建技能' : locked ? '查看技能' : '编辑技能' }}</h2>
            <span class="head-meta">{{ headMetaText }}</span>
          </div>

          <div class="editor-primary-actions">
            <el-select
              :model-value="level"
              aria-label="权限视图"
              size="small"
              style="width: 96px"
              @change="changeLevel"
            >
              <el-option
                v-for="item in rights"
                :key="item.value"
                :value="item.value"
                :label="item.label"
                :disabled="item.value > ceiling"
              />
            </el-select>
            <el-button icon="MagicStick" :disabled="locked" @click="author = 'rewrite'">AI 帮我写</el-button>
            <el-button icon="VideoPlay" @click="showPreview(0)">测试预览</el-button>
            <el-button :disabled="locked || !dirty" @click="save('save')">存草稿</el-button>
            <el-button
              type="primary"
              icon="Promotion"
              :disabled="locked || access < 2 || (!dirty && !row?.draft && !!row)"
              @click="save('publish')"
            >
              发布
            </el-button>
          </div>
        </header>

        <div class="editor-subbar">
          <div class="subbar-left">
            <el-button
              v-if="row?.versions.length"
              link
              type="primary"
              icon="Clock"
              @click="openVersionSection"
            >
              版本记录 ({{ row.versions.length }})
            </el-button>
          </div>

          <div class="subbar-right">
            <el-button v-if="dirty || !row" link @click="select(row || rows[0] || null)">
              {{ !row ? '取消新建' : '放弃修改' }}
            </el-button>
            <el-button
              v-if="!dirty && row?.draft && row?.versions.length && !locked"
              link
              @click="save('discardDraft')"
            >
              恢复 v{{ row.versions.length }}
            </el-button>
            <el-button link icon="CopyDocument" :disabled="!access || !row" @click="copySkill">复制</el-button>
            <el-button link icon="Download" @click="exportSkill">导出 SKILL.md</el-button>
            <el-button
              v-if="row?.versions.length"
              link
              :type="row.disabled ? 'primary' : 'danger'"
              :disabled="access < 2 || dirty"
              @click="save('toggle')"
            >
              {{ row.disabled ? '启用' : '停用' }}
            </el-button>
          </div>
        </div>

        <div ref="editorScroll" class="editor-body">
          <div v-if="locked" class="lock-banner">
            <el-icon><Lock /></el-icon>
            <span>{{ !access ? '当前为只读模式' : '该技能已停用，启用后可继续编辑' }}</span>
          </div>

          <el-form label-position="top" :disabled="locked" class="core-form" @submit.prevent>
            <div class="identity-grid">
              <el-form-item label="技能名称" required>
                <el-input v-model="form.name" maxlength="64" placeholder="请输入技能名称" />
              </el-form-item>
              <el-form-item label="技能编码" :error="issue">
                <el-input v-model.trim="form.code" :disabled="!!row" placeholder="字母、数字、短横线" />
              </el-form-item>
              <el-form-item label="技能分类">
                <el-select
                  v-model="form.category"
                  clearable
                  filterable
                  allow-create
                  default-first-option
                  placeholder="选择或输入分类"
                  style="width: 100%"
                >
                  <el-option v-for="cat in categories" :key="cat" :label="cat" :value="cat" />
                </el-select>
              </el-form-item>
            </div>

            <el-form-item label="适用描述" required>
              <el-input
                v-model="form.description"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 4 }"
                placeholder="说明适用场景与触发条件"
              />
            </el-form-item>

            <el-form-item label="工作指引" required>
              <el-input
                v-model="form.body"
                class="guide-textarea"
                type="textarea"
                :autosize="{ minRows: 12, maxRows: 24 }"
                placeholder="编写工作步骤、判断依据与交付要求（支持 Markdown）"
              />
            </el-form-item>
          </el-form>

          <el-collapse v-model="expanded" class="extra-collapse">
            <el-collapse-item name="output" title="约束与输出要求">
              <el-form label-position="top" :disabled="locked">
                <el-form-item label="工作约束">
                  <el-input
                    v-model="form.constraints"
                    type="textarea"
                    :autosize="{ minRows: 2, maxRows: 5 }"
                    placeholder="填写限制条件或禁止结论"
                  />
                </el-form-item>
                <el-form-item label="输出要求" style="margin-bottom: 4px">
                  <el-input
                    v-model="form.output"
                    type="textarea"
                    :autosize="{ minRows: 2, maxRows: 5 }"
                    placeholder="填写交付结构要求"
                  />
                </el-form-item>
              </el-form>
            </el-collapse-item>

            <el-collapse-item name="capabilities">
              <template #title>
                <span>能力与验收</span>
                <span class="collapse-hint">{{ form.mode }} · {{ form.check }}</span>
              </template>
              <el-form label-position="top" :disabled="locked">
                <el-form-item label="通用能力">
                  <el-checkbox-group v-model="form.abilities">
                    <el-checkbox v-for="a in abilities" :key="a" :value="a">{{ a }}</el-checkbox>
                  </el-checkbox-group>
                </el-form-item>
                <div class="two-col-grid">
                  <el-form-item label="读写限制" style="margin-bottom: 4px">
                    <el-select v-model="form.mode" style="width: 100%">
                      <el-option v-for="m in modes" :key="m" :label="m" :value="m" />
                    </el-select>
                  </el-form-item>
                  <el-form-item label="验收策略" style="margin-bottom: 4px">
                    <el-select v-model="form.check" style="width: 100%">
                      <el-option v-for="c in checks" :key="c" :label="c" :value="c" />
                    </el-select>
                  </el-form-item>
                </div>
              </el-form>
            </el-collapse-item>

            <el-collapse-item name="references">
              <template #title>
                <span>参考资料</span>
                <span v-if="allReferences.length" class="collapse-hint">
                  {{ allReferences.length }} 份{{ absent.length ? `（缺原件 ${absent.length}）` : '' }}
                </span>
              </template>
              <References :key="selected || 'new'" :form="form" :links="links" :locked="locked" />
            </el-collapse-item>

            <el-collapse-item name="versions"
              @transitionend="$event.propertyName === 'max-height' && expanded.includes('versions') && scrollToVersions()">
              <template #title>
                <span ref="versionTitle" style="scroll-margin-top: 16px">版本记录</span>
                <span v-if="row?.versions.length" class="collapse-hint">v{{ row.versions.length }}</span>
              </template>
              <div v-if="!row?.versions.length" class="ver-empty">尚未发布版本</div>
              <div v-else class="ver-list">
                <div
                  v-for="ver in [...row.versions].reverse()"
                  :key="ver.version"
                  class="ver-row"
                >
                  <div class="ver-main">
                    <strong>v{{ ver.version }}</strong>
                    <span class="ver-time">{{ ver.time }}</span>
                    <span class="ver-summary">{{ ver.data.name }} · {{ ver.data.mode }} · {{ ver.data.check }}</span>
                  </div>
                  <div class="ver-actions">
                    <el-button link type="primary" size="small" @click="showPreview(ver.version)">预览</el-button>
                    <el-button v-if="!locked" link size="small" @click="loadVersionToDraft(ver)">载入为草稿</el-button>
                  </div>
                </div>
              </div>
            </el-collapse-item>
          </el-collapse>
        </div>
      </section>
    </div>

    <AuthorDialog
      v-if="author"
      :model-value="true"
      v-model:prompt="prompt"
      :kind="author"
      :rows="rows"
      @accept="acceptAuthorResult"
      @cancel="author = ''"
    />
    <PreviewDialog
      v-if="preview"
      :model-value="true"
      v-bind="preview"
      :versions="row?.versions || []"
      :label="previewLabel"
      @close="preview = null"
    />
  </div>
</template>

<style scoped>
.skills-page {
  height: calc(100vh - 56px - 42px - 40px);
  min-height: 520px;
}

.spacer {
  flex: 1;
}

.skills-workspace {
  display: grid;
  grid-template-columns: 296px minmax(0, 1fr);
  gap: 16px;
  height: 100%;
  min-height: 0;
}

.status-seg :deep(.el-segmented__item) {
  padding: 0 4px;
  font-size: 12px;
}

.skills-side {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px 14px 12px;
  min-height: 0;
  overflow: hidden;
}

.side-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px 2px 12px;
  border-bottom: 1px dashed #e9eef7;
}

.side-head-icon {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 15px;
  background: linear-gradient(135deg, #3b82f6, #8b5cf6);
  box-shadow: 0 6px 12px -6px rgba(99, 102, 241, 0.7);
}

.side-title {
  font-size: 14px;
  font-weight: 700;
  color: #0f172a;
}

.side-count {
  font-size: 12px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
}

.create-ways {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.create-ways .el-button {
  margin-left: 0;
}

.skill-list {
  flex: 1;
  min-height: 0;
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 2px 1px;
}

.skill-item {
  width: 100%;
  text-align: left;
  border: 1px solid #e8ecf3;
  border-radius: 10px;
  padding: 10px 12px;
  cursor: pointer;
  background: #ffffff;
  color: var(--ink-800);
  outline: none;
  transition: border-color 0.15s ease, background 0.15s ease;
}

.skill-item:hover {
  border-color: #bfdbfe;
  background: #f8fbff;
}

.skill-item.active {
  border-color: #93c5fd;
  background: #eff6ff;
}

.skill-item:focus-visible {
  box-shadow: 0 0 0 2px #3b82f6;
}

.skill-item.off {
  opacity: 0.68;
}

.skill-item-top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}

.skill-item-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.skill-item.active .skill-item-name {
  color: #1d4ed8;
}

.skill-item-state {
  flex-shrink: 0;
  font-size: 11.5px;
  color: #64748b;
}

.skill-item-meta {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  margin-top: 4px;
  font-size: 11.5px;
  color: #64748b;
  white-space: nowrap;
}

.skill-code {
  overflow: hidden;
  text-overflow: ellipsis;
}

.side-empty {
  padding: 32px 10px;
  text-align: center;
  color: #94a3b8;
  font-size: 13px;
}

.side-foot {
  padding-top: 8px;
  border-top: 1px solid #eef2f7;
}

/* ===== 右侧统一编辑器 ===== */
.skills-editor {
  display: flex;
  flex-direction: column;
  padding: 0;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.editor-head {
  padding: 13px 20px;
  border-bottom: 1px solid #eef2f7;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  background: #ffffff;
}

.editor-title-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}

.editor-title {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
}

.head-meta {
  font-size: 12px;
  color: #64748b;
}

.editor-primary-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.editor-primary-actions .el-button + .el-button {
  margin-left: 0;
}

.editor-subbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 7px 20px;
  background: #fafbfd;
  border-bottom: 1px solid #eef2f7;
  font-size: 12px;
}

.subbar-left,
.subbar-right {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.subbar-right .el-button + .el-button {
  margin-left: 0;
}

.editor-body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 16px 22px 24px;
}

.lock-banner {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 12px;
  margin-bottom: 14px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  color: #475569;
  font-size: 12px;
}

.identity-grid {
  display: grid;
  grid-template-columns: 1.4fr 1fr 0.95fr;
  gap: 16px;
}

.two-col-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

.guide-textarea :deep(textarea) {
  line-height: 1.75;
  padding: 11px 14px;
  font-size: 13.5px;
  color: var(--ink-800);
}

:deep(.core-form .el-form-item__label) {
  font-weight: 600;
  color: var(--ink-800);
  margin-bottom: 6px;
}

.extra-collapse {
  margin-top: 4px;
}

:deep(.extra-collapse .el-collapse-item__header) {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink-800);
}

.collapse-hint {
  margin-left: 10px;
  font-size: 12px;
  font-weight: 400;
  color: var(--ink-500);
}

.ver-empty {
  color: var(--ink-400);
  font-size: 12px;
  padding: 6px 0;
}

.ver-list {
  display: flex;
  flex-direction: column;
}

.ver-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 8px 2px;
  border-bottom: 1px solid #eef2f7;
}

.ver-row:last-child {
  border-bottom: none;
}

.ver-main {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}

.ver-main strong {
  font-size: 13px;
  color: var(--ink-900);
}

.ver-time,
.ver-summary {
  font-size: 12px;
  color: var(--ink-500);
}

.ver-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

@media (max-width: 1120px) {
  .identity-grid {
    grid-template-columns: 1fr 1fr;
  }
}

@media (max-width: 960px) {
  .skills-page {
    height: auto;
  }

  .skills-workspace {
    display: flex;
    flex-direction: column;
  }

  .skill-list {
    max-height: 240px;
  }

  .identity-grid,
  .two-col-grid {
    grid-template-columns: 1fr;
    gap: 0;
  }
}
</style>
