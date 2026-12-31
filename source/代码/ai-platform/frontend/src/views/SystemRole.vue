<script setup>
defineOptions({ name: 'SystemRole' })
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getRoles, createRole, updateRole, deleteRole, getPermissions } from '../api/system'

const roles = ref([])
const permissions = ref([])
const loading = ref(false)

const scopeOptions = [
  { value: 'ALL', label: '全部数据', desc: '不受组织限制，可看所有用户与数据', cls: 'violet' },
  { value: 'ORG_AND_CHILD', label: '本组织及下级', desc: '可看自己所在组织及所有下级组织的用户', cls: 'blue' },
  { value: 'ORG', label: '本组织', desc: '仅可看自己所在组织的用户', cls: 'teal' },
  { value: 'SELF', label: '仅本人', desc: '只能看到自己的数据', cls: 'slate' },
]
const scopeLabel = Object.fromEntries(scopeOptions.map((s) => [s.value, s.label]))
const scopeClass = Object.fromEntries(scopeOptions.map((s) => [s.value, s.cls]))

const groups = computed(() => {
  const map = new Map()
  for (const p of permissions.value) {
    if (!map.has(p.module)) map.set(p.module, [])
    map.get(p.module).push(p)
  }
  return Array.from(map.entries()).map(([module, items]) => ({ module, items }))
})

const emptyForm = () => ({
  code: '', name: '', description: '', dataScope: 'ORG_AND_CHILD', status: 1, permissionIds: [],
})
const dialog = ref({ visible: false, saving: false, editingId: null, editingCode: '', form: emptyForm() })

const stats = computed(() => ({
  roles: roles.value.length,
  perms: permissions.value.length,
  modules: groups.value.length,
}))

async function load() {
  loading.value = true
  try {
    const [r, p] = await Promise.all([getRoles(), getPermissions()])
    roles.value = r
    permissions.value = p
  } finally {
    loading.value = false
  }
}

function openCreate() {
  dialog.value = { visible: true, saving: false, editingId: null, editingCode: '', form: emptyForm() }
}

function openEdit(row) {
  dialog.value = {
    visible: true,
    saving: false,
    editingId: row.id,
    editingCode: row.code,
    form: {
      code: row.code,
      name: row.name,
      description: row.description || '',
      dataScope: row.dataScope || 'ORG_AND_CHILD',
      status: row.status ?? 1,
      permissionIds: [...(row.permissionIds || [])],
    },
  }
}

function toggleModule(group, checked) {
  const ids = group.items.map((i) => i.id)
  const set = new Set(dialog.value.form.permissionIds)
  if (checked) {
    ids.forEach((i) => set.add(i))
  } else {
    ids.forEach((i) => set.delete(i))
  }
  dialog.value.form.permissionIds = Array.from(set)
}

function moduleChecked(group) {
  return group.items.length > 0 && group.items.every((i) => dialog.value.form.permissionIds.includes(i.id))
}

async function submit() {
  const f = dialog.value.form
  if (!f.code || !f.name) {
    ElMessage.warning('角色编码和名称不能为空')
    return
  }
  dialog.value.saving = true
  try {
    if (dialog.value.editingId) {
      await updateRole(dialog.value.editingId, f)
      ElMessage.success('角色已更新')
    } else {
      await createRole(f)
      ElMessage.success('角色已创建')
    }
    dialog.value.visible = false
    await load()
  } finally {
    dialog.value.saving = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除角色「${row.name}」吗？`, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  await deleteRole(row.id)
  ElMessage.success('已删除')
  await load()
}

onMounted(load)
</script>

<template>
  <div class="sys-page">
    <section class="page-hero violet">
      <span class="page-hero-icon"><el-icon><Key /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">角色权限</div>
        <div class="page-hero-sub">以「角色」聚合权限点与数据范围：接口级鉴权与前端菜单 / 按钮控制都读取这里配置的角色权限。</div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ stats.roles }}</b> 个角色</span>
          <span class="page-chip"><b>{{ stats.perms }}</b> 个权限点</span>
          <span class="page-chip"><b>{{ stats.modules }}</b> 个权限模块</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增角色</el-button>
      </div>
    </section>

    <div class="card role-card">
      <div class="role-card-head">
        <div>
          <div class="card-title" style="margin-bottom: 0">角色与权限点</div>
          <div class="role-card-sub">ADMIN 为内置超级管理员角色，不可修改或删除</div>
        </div>
        <span class="role-total">共 {{ roles.length }} 个角色</span>
      </div>

      <el-table v-loading="loading" :data="roles" empty-text="暂无角色">
        <el-table-column label="角色" min-width="190">
          <template #default="{ row }">
            <div class="role-cell">
              <span class="role-avatar" :class="{ admin: row.code === 'ADMIN' }">
                <el-icon><Key /></el-icon>
              </span>
              <div>
                <div class="role-name">{{ row.name }}</div>
                <div class="role-code">{{ row.code }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.description" class="role-desc">{{ row.description }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="数据范围" width="140">
          <template #default="{ row }">
            <span class="scope-tag" :class="scopeClass[row.dataScope] || 'slate'">
              {{ scopeLabel[row.dataScope] || row.dataScope }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="权限点" width="100" align="center">
          <template #default="{ row }">
            <span class="count-pill">{{ row.permissionIds?.length || 0 }} 个</span>
          </template>
        </el-table-column>
        <el-table-column label="用户数" width="88" align="center">
          <template #default="{ row }">
            <span class="count-num">{{ row.userCount ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="86">
          <template #default="{ row }">
            <span class="status-pill" :class="row.status === 1 ? 'on' : 'off'">
              <i></i>{{ row.status === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="158" fixed="right">
          <template #default="{ row }">
            <template v-if="row.code === 'ADMIN'">
              <span class="builtin-note"><el-icon><Lock /></el-icon>内置不可改</span>
            </template>
            <template v-else>
              <el-button link type="primary" size="small" @click="openEdit(row)">编辑 / 授权</el-button>
              <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialog.visible" :title="dialog.editingId ? '编辑角色与权限' : '新增角色'" width="660px" destroy-on-close>
      <el-form label-width="92px">
        <el-form-item label="角色编码" required>
          <el-input v-model="dialog.form.code" :disabled="!!dialog.editingId" placeholder="如 AUDITOR" />
        </el-form-item>
        <el-form-item label="角色名称" required>
          <el-input v-model="dialog.form.name" placeholder="如 审计员" />
        </el-form-item>
        <el-form-item label="数据范围">
          <el-select v-model="dialog.form.dataScope" style="width: 100%">
            <el-option v-for="s in scopeOptions" :key="s.value" :label="`${s.label} — ${s.desc}`" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="dialog.form.description" placeholder="选填" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="权限点">
          <div class="perm-box">
            <div v-for="g in groups" :key="g.module" class="perm-group">
              <div class="perm-group-head">
                <el-checkbox :model-value="moduleChecked(g)" @change="(v) => toggleModule(g, v)">
                  <span class="perm-module">{{ g.module }}</span>
                </el-checkbox>
                <span class="perm-module-count">{{ g.items.length }} 项</span>
              </div>
              <el-checkbox-group v-model="dialog.form.permissionIds" class="perm-items">
                <el-checkbox v-for="p in g.items" :key="p.id" :value="p.id" class="perm-item">
                  {{ p.name }}
                  <span class="perm-code">{{ p.code }}</span>
                </el-checkbox>
              </el-checkbox-group>
            </div>
          </div>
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

.role-card {
  padding: 16px 18px 16px;
}

.role-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 14px;
  margin-bottom: 12px;
  border-bottom: 1px dashed #e9eef7;
}

.role-card-sub {
  margin-top: 2px;
  font-size: 11px;
  color: #94a3b8;
}

.role-total {
  font-size: 12px;
  color: #64748b;
  background: #f6f8fc;
  border: 1px solid #e8eef7;
  padding: 3px 10px;
  border-radius: 999px;
}

.role-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.role-avatar {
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

.role-avatar.admin {
  color: #fff;
  background: linear-gradient(135deg, #8b5cf6, #6366f1);
  border-color: transparent;
  box-shadow: 0 6px 14px -6px rgba(124, 58, 237, 0.65);
}

.role-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.35;
}

.role-code {
  margin-top: 1px;
  font-family: var(--font-mono);
  font-size: 11px;
  color: #94a3b8;
}

.role-desc {
  font-size: 12px;
  color: #475569;
}

.scope-tag {
  display: inline-block;
  font-size: 11px;
  line-height: 20px;
  padding: 0 9px;
  border-radius: 999px;
  font-weight: 500;
}

.scope-tag.violet {
  color: #6d28d9;
  background: #f3edff;
}

.scope-tag.blue {
  color: #1d4ed8;
  background: #e8f0ff;
}

.scope-tag.teal {
  color: #0f766e;
  background: #e3f9f6;
}

.scope-tag.slate {
  color: #475569;
  background: #eef2f7;
}

.count-pill {
  font-size: 11px;
  color: #2f56c5;
  background: #eef4ff;
  border: 1px solid #dbe7ff;
  padding: 1px 8px;
  border-radius: 999px;
  font-variant-numeric: tabular-nums;
}

.count-num {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  font-variant-numeric: tabular-nums;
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

.builtin-note {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: #94a3b8;
}

.perm-box {
  width: 100%;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  max-height: 300px;
  overflow: auto;
  padding: 2px;
}

.perm-group {
  border: 1px solid #e9eef7;
  border-radius: 10px;
  padding: 8px 10px 10px;
  background: #fbfcfe;
}

.perm-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 6px;
  margin-bottom: 6px;
  border-bottom: 1px dashed #e9eef7;
}

.perm-module {
  font-size: 12px;
  font-weight: 700;
  color: #1e293b;
}

.perm-module-count {
  font-size: 10px;
  color: #94a3b8;
}

.perm-items {
  display: flex;
  flex-direction: column;
  gap: 0;
}

.perm-item {
  height: 26px;
  margin-right: 0 !important;
}

.perm-item :deep(.el-checkbox__label) {
  font-size: 12px;
  color: #334155;
}

.perm-code {
  margin-left: 4px;
  font-family: var(--font-mono);
  font-size: 10px;
  color: #94a3b8;
}
</style>
