<script setup>
defineOptions({ name: 'SystemOrg' })
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getOrgTree, createOrg, updateOrg, deleteOrg } from '../api/system'

const tree = ref([])
const loading = ref(false)
const treeRef = ref(null)
const keyword = ref('')

const emptyForm = () => ({ parentId: 0, code: '', name: '', sort: 0, status: 1 })
const dialog = ref({ visible: false, saving: false, editingId: null, form: emptyForm() })

const parentOptions = computed(() => [
  { id: 0, name: '— 作为根组织 —', children: tree.value },
])

const stats = computed(() => {
  let total = 0
  let off = 0
  let maxLevel = 0
  const walk = (list, level) => {
    for (const n of list || []) {
      total++
      if (n.status === 0) off++
      if (level > maxLevel) maxLevel = level
      walk(n.children, level + 1)
    }
  }
  walk(tree.value, 1)
  return { total, off, on: total - off, roots: tree.value.length, maxLevel }
})

watch(keyword, (v) => {
  treeRef.value?.filter(v)
})

function filterNode(value, data) {
  if (!value) return true
  const k = value.trim().toLowerCase()
  if (!k) return true
  return (data.name || '').toLowerCase().includes(k) || (data.code || '').toLowerCase().includes(k)
}

function setAllExpanded(expanded) {
  const map = treeRef.value?.store?.nodesMap || {}
  Object.values(map).forEach((n) => {
    n.expanded = expanded
  })
}

async function load() {
  loading.value = true
  try {
    tree.value = await getOrgTree()
  } finally {
    loading.value = false
  }
}

function openCreate(parent) {
  dialog.value = { visible: true, saving: false, editingId: null, form: { ...emptyForm(), parentId: parent ? parent.id : 0 } }
}

function openEdit(node) {
  dialog.value = {
    visible: true,
    saving: false,
    editingId: node.id,
    form: {
      parentId: node.parentId ?? 0,
      code: node.code,
      name: node.name,
      sort: node.sort ?? 0,
      status: node.status ?? 1,
    },
  }
}

async function submit() {
  const f = dialog.value.form
  if (!f.code || !f.name) {
    ElMessage.warning('组织编码和名称不能为空')
    return
  }
  dialog.value.saving = true
  try {
    if (dialog.value.editingId) {
      await updateOrg(dialog.value.editingId, f)
      ElMessage.success('组织已更新')
    } else {
      await createOrg(f)
      ElMessage.success('组织已创建')
    }
    dialog.value.visible = false
    await load()
  } finally {
    dialog.value.saving = false
  }
}

async function remove(node) {
  try {
    await ElMessageBox.confirm(`确定删除组织「${node.name}」吗？`, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  await deleteOrg(node.id)
  ElMessage.success('已删除')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="sys-page">
    <section class="page-hero amber">
      <span class="page-hero-icon"><el-icon><OfficeBuilding /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">组织管理</div>
        <div class="page-hero-sub">维护企业组织架构树：用户的组织归属与数据范围（全部 / 本组织及下级 / 本组织 / 仅本人）都以此为准。</div>
        <div class="page-hero-meta">
          <span class="page-chip"><b>{{ stats.total }}</b> 个组织</span>
          <span class="page-chip brand"><b>{{ stats.roots }}</b> 个根组织</span>
          <span class="page-chip"><b>{{ stats.maxLevel }}</b> 级层级</span>
          <span class="page-chip green"><b>{{ stats.on }}</b> 启用</span>
          <span v-if="stats.off" class="page-chip rose"><b>{{ stats.off }}</b> 停用</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate(null)">新增根组织</el-button>
      </div>
    </section>

    <div class="card org-card">
      <div class="org-toolbar">
        <div class="org-toolbar-title">
          <span class="org-toolbar-mark"><el-icon><Share /></el-icon></span>
          <div>
            <div class="card-title" style="margin-bottom: 0">组织架构树</div>
            <div class="org-toolbar-sub">展开节点查看下级组织，鼠标悬停可快速新增下级、编辑或删除</div>
          </div>
        </div>
        <div class="org-toolbar-right">
          <el-input
            v-model="keyword"
            placeholder="搜索组织名称 / 编码"
            clearable
            :prefix-icon="Search"
            style="width: 210px"
          />
          <el-button :icon="Expand" @click="setAllExpanded(true)">展开全部</el-button>
          <el-button :icon="Fold" @click="setAllExpanded(false)">收起全部</el-button>
        </div>
      </div>

      <el-tree
        ref="treeRef"
        v-loading="loading"
        class="org-tree"
        :data="tree"
        node-key="id"
        default-expand-all
        :expand-on-click-node="false"
        :filter-node-method="filterNode"
        :props="{ label: 'name', children: 'children' }"
      >
        <template #default="{ node, data }">
          <div class="org-node" :class="{ root: node.level === 1, off: data.status === 0 }">
            <span class="org-avatar" :class="'lv' + Math.min(node.level, 4)">
              <el-icon><OfficeBuilding /></el-icon>
            </span>
            <div class="org-info">
              <div class="org-line">
                <span class="org-name">{{ data.name }}</span>
                <span class="org-code">{{ data.code }}</span>
                <span class="org-status" :class="data.status === 0 ? 'off' : 'on'">
                  {{ data.status === 0 ? '停用' : '启用' }}
                </span>
              </div>
              <div class="org-sub">
                <span>第 {{ node.level }} 级</span>
                <span v-if="data.children && data.children.length">· {{ data.children.length }} 个下级</span>
                <span v-if="data.sort">· 排序 {{ data.sort }}</span>
              </div>
            </div>
            <div class="org-actions">
              <el-button link type="primary" size="small" :icon="Plus" @click.stop="openCreate(data)">加下级</el-button>
              <el-button link type="primary" size="small" :icon="Edit" @click.stop="openEdit(data)">编辑</el-button>
              <el-button link type="danger" size="small" :icon="Delete" @click.stop="remove(data)">删除</el-button>
            </div>
          </div>
        </template>
      </el-tree>

      <div v-if="!loading && !tree.length" class="org-empty">
        <span class="org-empty-icon"><el-icon><OfficeBuilding /></el-icon></span>
        <div class="org-empty-title">还没有组织</div>
        <div class="org-empty-sub">点击右上角「新增根组织」创建第一个组织节点</div>
      </div>
    </div>

    <el-dialog v-model="dialog.visible" :title="dialog.editingId ? '编辑组织' : '新增组织'" width="480px" destroy-on-close>
      <el-form label-width="96px">
        <el-form-item label="上级组织">
          <el-tree-select
            v-model="dialog.form.parentId"
            :data="parentOptions"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            default-expand-all
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="组织编码" required>
          <el-input v-model="dialog.form.code" placeholder="如 POWER" />
        </el-form-item>
        <el-form-item label="组织名称" required>
          <el-input v-model="dialog.form.name" placeholder="如 发电部" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="dialog.form.sort" :min="0" :max="999" controls-position="right" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.sys-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.org-card {
  padding: 16px 18px 18px;
}

.org-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  padding-bottom: 14px;
  margin-bottom: 12px;
  border-bottom: 1px dashed #e9eef7;
}

.org-toolbar-title {
  display: flex;
  align-items: center;
  gap: 10px;
}

.org-toolbar-mark {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #2563eb;
  background: #eef4ff;
  font-size: 17px;
}

.org-toolbar-sub {
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
}

.org-toolbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.org-tree {
  min-height: 240px;
  background: transparent;
}

.org-tree :deep(.el-tree-node__content) {
  height: auto;
  padding: 6px 8px;
  margin: 3px 0;
  border-radius: 10px;
  background: transparent;
  transition: background 0.15s ease;
}

.org-tree :deep(.el-tree-node__content:hover) {
  background: #f5f8ff;
}

.org-tree :deep(.el-tree-node:focus > .el-tree-node__content) {
  background: #f5f8ff;
}

.org-tree :deep(.el-tree-node.is-current > .el-tree-node__content) {
  background: #eef4ff;
}

.org-tree :deep(.el-tree-node__expand-icon) {
  color: #94a3b8;
  font-size: 13px;
  padding: 4px;
}

.org-tree :deep(.el-tree-node__children) {
  margin-left: 15px;
  border-left: 1px dashed #e6ecf5;
}

.org-tree :deep(.el-tree__empty-block) {
  display: none;
}

.org-node {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 10px;
  padding-right: 6px;
}

.org-avatar {
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  color: #2563eb;
  background: linear-gradient(135deg, #eaf2ff, #dbeafe);
  border: 1px solid #d6e4ff;
}

.org-avatar.lv2 {
  color: #7c3aed;
  background: linear-gradient(135deg, #f3edff, #ede9fe);
  border-color: #e3d7ff;
}

.org-avatar.lv3 {
  color: #0f766e;
  background: linear-gradient(135deg, #e6fbf8, #ccfbf1);
  border-color: #c3f2ea;
}

.org-avatar.lv4 {
  color: #b45309;
  background: linear-gradient(135deg, #fff6e5, #fef3c7);
  border-color: #fbe6b5;
}

.org-node.root .org-avatar {
  color: #fff;
  background: linear-gradient(135deg, #3b82f6, #6366f1);
  border-color: transparent;
  box-shadow: 0 6px 14px -6px rgba(59, 130, 246, 0.65);
}

.org-info {
  flex: 1;
  min-width: 0;
}

.org-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.org-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
}

.org-node.root .org-name {
  font-size: 14px;
}

.org-code {
  font-family: var(--font-mono);
  font-size: 11px;
  color: #64748b;
  background: #f1f5f9;
  padding: 0 6px;
  line-height: 18px;
  border-radius: 5px;
}

.org-status {
  font-size: 10px;
  line-height: 18px;
  padding: 0 7px;
  border-radius: 999px;
}

.org-status.on {
  color: #15803d;
  background: #dcfce7;
}

.org-status.off {
  color: #64748b;
  background: #e2e8f0;
}

.org-sub {
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
  display: flex;
  gap: 5px;
  flex-wrap: wrap;
}

.org-actions {
  display: flex;
  align-items: center;
  gap: 2px;
  opacity: 0.5;
  transition: opacity 0.15s ease;
}

.org-node:hover .org-actions {
  opacity: 1;
}

.org-node.off .org-name {
  color: #64748b;
}

.org-empty {
  padding: 40px 0 30px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  color: #94a3b8;
}

.org-empty-icon {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: #f1f5f9;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  color: #94a3b8;
}

.org-empty-title {
  font-size: 13px;
  font-weight: 600;
  color: #475569;
}

.org-empty-sub {
  font-size: 12px;
  color: #94a3b8;
}
</style>
