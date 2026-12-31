<script setup>
defineOptions({ name: 'SystemUser' })
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getUsers, createUser, updateUser, deleteUser, resetUserPassword,
  getUserRoleOptions, getOrgTree,
} from '../api/system'

const users = ref([])
const roles = ref([])
const orgTree = ref([])
const loading = ref(false)

const query = ref({ keyword: '', orgId: null, status: null })

const emptyForm = () => ({
  username: '', password: '', realName: '', orgId: null,
  roleIds: [], phone: '', email: '', status: 1, remark: '',
})
const dialog = ref({ visible: false, saving: false, editingId: null, form: emptyForm() })

const scopeLabel = {
  ALL: '全部数据',
  ORG_AND_CHILD: '本组织及下级',
  ORG: '本组织',
  SELF: '仅本人',
}

const stats = computed(() => ({
  total: users.value.length,
  on: users.value.filter((u) => u.status === 1).length,
  off: users.value.filter((u) => u.status !== 1).length,
}))

function initialOf(row) {
  const n = row.realName || row.username || '?'
  return String(n).slice(0, 1).toUpperCase()
}

function avatarClass(row) {
  const palette = ['a', 'b', 'c', 'd', 'e']
  const n = row.id || 0
  return palette[n % palette.length]
}

async function loadMeta() {
  const [r, o] = await Promise.all([getUserRoleOptions(), getOrgTree()])
  roles.value = r || []
  orgTree.value = o || []
}

async function loadUsers() {
  loading.value = true
  try {
    users.value = await getUsers({
      keyword: query.value.keyword || undefined,
      orgId: query.value.orgId || undefined,
      status: query.value.status === null || query.value.status === '' ? undefined : query.value.status,
    })
  } finally {
    loading.value = false
  }
}

function resetQuery() {
  query.value = { keyword: '', orgId: null, status: null }
  loadUsers()
}

function openCreate() {
  dialog.value = { visible: true, saving: false, editingId: null, form: emptyForm() }
}

function openEdit(row) {
  dialog.value = {
    visible: true,
    saving: false,
    editingId: row.id,
    form: {
      username: row.username,
      password: '',
      realName: row.realName,
      orgId: row.orgId,
      roleIds: roleIdsByCodes(row.roleCodes || []),
      phone: row.phone || '',
      email: row.email || '',
      status: row.status ?? 1,
      remark: row.remark || '',
    },
  }
}

function roleIdsByCodes(codes) {
  return roles.value.filter((r) => codes.includes(r.code)).map((r) => r.id)
}

async function submit() {
  const f = dialog.value.form
  if (!f.username || !f.realName) {
    ElMessage.warning('登录名和姓名不能为空')
    return
  }
  if (!dialog.value.editingId && f.password && f.password.length < 6) {
    ElMessage.warning('密码至少 6 位')
    return
  }
  dialog.value.saving = true
  try {
    if (dialog.value.editingId) {
      await updateUser(dialog.value.editingId, f)
      ElMessage.success('用户已更新')
    } else {
      await createUser(f)
      ElMessage.success(f.password ? '用户已创建' : '用户已创建，初始密码 123456')
    }
    dialog.value.visible = false
    await loadUsers()
  } finally {
    dialog.value.saving = false
  }
}

async function resetPwd(row) {
  let value
  try {
    const res = await ElMessageBox.prompt(`为用户「${row.realName}」设置新密码（留空则重置为 123456）`, '重置密码', {
      inputPlaceholder: '新密码，6~32 位',
      confirmButtonText: '确定',
      cancelButtonText: '取消',
    })
    value = res.value
  } catch (e) {
    return
  }
  const pwd = (value || '').trim() || '123456'
  if (pwd.length < 6) {
    ElMessage.warning('密码至少 6 位')
    return
  }
  await resetUserPassword(row.id, pwd)
  ElMessage.success(pwd === '123456' ? '已重置为 123456' : '密码已重置')
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除用户「${row.realName}（${row.username}）」吗？`, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  await deleteUser(row.id)
  ElMessage.success('已删除')
  await loadUsers()
}

onMounted(async () => {
  await loadMeta()
  await loadUsers()
})
</script>

<template>
  <div class="sys-page">
    <section class="page-hero">
      <span class="page-hero-icon"><el-icon><User /></el-icon></span>
      <div class="page-hero-main">
        <div class="page-hero-title">用户管理</div>
        <div class="page-hero-sub">管理平台登录账号、所属组织与角色分配；用户的角色决定其功能权限与数据可见范围。</div>
        <div class="page-hero-meta">
          <span class="page-chip brand"><b>{{ stats.total }}</b> 个用户</span>
          <span class="page-chip green"><b>{{ stats.on }}</b> 启用</span>
          <span class="page-chip"><b>{{ stats.off }}</b> 停用</span>
          <span class="page-chip"><b>{{ roles.length }}</b> 个可选角色</span>
        </div>
      </div>
      <div class="page-hero-actions">
        <el-button :icon="Refresh" :loading="loading" @click="loadUsers">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增用户</el-button>
      </div>
    </section>

    <div class="card user-card">
      <div class="filter-bar">
        <el-input
          v-model="query.keyword"
          placeholder="搜索登录名 / 姓名"
          clearable
          :prefix-icon="Search"
          style="width: 220px"
          @keyup.enter="loadUsers"
        />
        <el-tree-select
          v-model="query.orgId"
          :data="orgTree"
          :props="{ label: 'name', children: 'children' }"
          node-key="id"
          check-strictly
          clearable
          placeholder="按组织筛选"
          style="width: 190px"
        />
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
        <el-button type="primary" @click="loadUsers">查询</el-button>
        <el-button @click="resetQuery">重置</el-button>
        <span class="spacer"></span>
        <span class="filter-count">当前显示 <b>{{ users.length }}</b> 条</span>
      </div>

      <el-table v-loading="loading" :data="users" empty-text="没有符合条件的用户">
        <el-table-column label="用户" min-width="210">
          <template #default="{ row }">
            <div class="user-cell">
              <span class="u-avatar" :class="avatarClass(row)">{{ initialOf(row) }}</span>
              <div class="u-text">
                <div class="u-name">{{ row.realName }}</div>
                <div class="u-account">@{{ row.username }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="所属组织" min-width="150">
          <template #default="{ row }">
            <span v-if="row.orgName" class="org-pill"><el-icon><OfficeBuilding /></el-icon>{{ row.orgName }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="角色" min-width="200">
          <template #default="{ row }">
            <div class="role-tags">
              <span v-for="n in row.roleNames" :key="n" class="role-tag">{{ n }}</span>
              <span v-if="!row.roleNames || !row.roleNames.length" class="muted">未分配</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="phone" label="手机" width="126">
          <template #default="{ row }">
            <span class="mono-text">{{ row.phone || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="86">
          <template #default="{ row }">
            <span class="status-pill" :class="row.status === 1 ? 'on' : 'off'">
              <i></i>{{ row.status === 1 ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="最后登录" width="150">
          <template #default="{ row }">
            <span class="time-text">{{ row.lastLoginAt ? row.lastLoginAt.replace('T', ' ').slice(0, 16) : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="196" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" size="small" @click="resetPwd(row)">重置密码</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialog.visible" :title="dialog.editingId ? '编辑用户' : '新增用户'" width="520px" destroy-on-close>
      <el-form label-width="92px">
        <el-form-item label="登录名" required>
          <el-input v-model="dialog.form.username" :disabled="!!dialog.editingId" placeholder="字母 / 数字 / 下划线" />
        </el-form-item>
        <el-form-item v-if="!dialog.editingId" label="初始密码">
          <el-input v-model="dialog.form.password" type="password" show-password placeholder="留空默认 123456" />
        </el-form-item>
        <el-form-item label="姓名" required>
          <el-input v-model="dialog.form.realName" placeholder="如 王鑫" />
        </el-form-item>
        <el-form-item label="所属组织">
          <el-tree-select
            v-model="dialog.form.orgId"
            :data="orgTree"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            default-expand-all
            placeholder="选择组织"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="dialog.form.roleIds" multiple placeholder="选择角色" style="width: 100%">
            <el-option v-for="r in roles" :key="r.id" :label="`${r.name}（${scopeLabel[r.dataScope] || r.dataScope}）`" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="手机">
          <el-input v-model="dialog.form.phone" placeholder="选填" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="dialog.form.email" placeholder="选填" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="dialog.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="dialog.form.remark" type="textarea" :rows="2" placeholder="选填" />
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

.user-card {
  padding: 14px 18px 16px;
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

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.u-avatar {
  width: 32px;
  height: 32px;
  flex-shrink: 0;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, #3b82f6, #6366f1);
  box-shadow: 0 5px 12px -6px rgba(59, 130, 246, 0.65);
}

.u-avatar.b {
  background: linear-gradient(135deg, #8b5cf6, #a855f7);
  box-shadow: 0 5px 12px -6px rgba(139, 92, 246, 0.65);
}

.u-avatar.c {
  background: linear-gradient(135deg, #14b8a6, #0ea5e9);
  box-shadow: 0 5px 12px -6px rgba(20, 184, 166, 0.65);
}

.u-avatar.d {
  background: linear-gradient(135deg, #f59e0b, #f97316);
  box-shadow: 0 5px 12px -6px rgba(245, 158, 11, 0.65);
}

.u-avatar.e {
  background: linear-gradient(135deg, #ec4899, #f43f5e);
  box-shadow: 0 5px 12px -6px rgba(236, 72, 153, 0.65);
}

.u-text {
  min-width: 0;
}

.u-name {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.35;
}

.u-account {
  margin-top: 1px;
  font-family: var(--font-mono);
  font-size: 11px;
  color: #94a3b8;
}

.org-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: #334155;
  background: #f4f7fc;
  border: 1px solid #e8eef7;
  padding: 2px 9px;
  border-radius: 999px;
}

.org-pill .el-icon {
  color: #64748b;
  font-size: 12px;
}

.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.role-tag {
  font-size: 11px;
  line-height: 20px;
  padding: 0 8px;
  border-radius: 6px;
  color: #2f56c5;
  background: #eef4ff;
  border: 1px solid #dbe7ff;
  font-weight: 500;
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

.mono-text {
  font-family: var(--font-mono);
  font-size: 12px;
  color: #475569;
}

.time-text {
  font-size: 12px;
  color: #64748b;
  font-variant-numeric: tabular-nums;
}
</style>
