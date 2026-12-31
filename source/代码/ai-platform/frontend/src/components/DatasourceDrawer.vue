<script setup>
import { reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getDatasources, createDatasource, updateDatasource, deleteDatasource, testDatasource,
} from '../api/ontology'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  canEdit: { type: Boolean, default: false },
})
const emit = defineEmits(['update:modelValue'])

const loading = ref(false)
const list = ref([])
const testingId = ref(null)

const dlg = reactive({
  visible: false,
  saving: false,
  testing: false,
  editingId: null,
  form: emptyForm(),
})

function emptyForm() {
  return {
    code: '',
    name: '',
    jdbcUrl: 'jdbc:mysql://localhost:3306/',
    username: 'root',
    password: '',
    status: 1,
  }
}

async function load() {
  loading.value = true
  try {
    list.value = await getDatasources()
  } catch (e) {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (v) => {
    if (v) load()
  }
)

function openCreate() {
  dlg.editingId = null
  dlg.form = emptyForm()
  dlg.visible = true
}

function openEdit(row) {
  dlg.editingId = row.id
  dlg.form = {
    code: row.code,
    name: row.name,
    jdbcUrl: row.jdbcUrl,
    username: row.username,
    password: '',
    status: row.status,
  }
  dlg.visible = true
}

async function submit() {
  const f = dlg.form
  if (!f.code.trim() || !f.name.trim()) return ElMessage.warning('编码和名称必填')
  if (!f.jdbcUrl.trim()) return ElMessage.warning('JDBC URL 必填')
  if (!f.username.trim()) return ElMessage.warning('用户名必填')
  dlg.saving = true
  try {
    const payload = {
      code: f.code.trim(),
      name: f.name.trim(),
      jdbcUrl: f.jdbcUrl.trim(),
      username: f.username.trim(),
      password: f.password,
      status: f.status,
    }
    if (dlg.editingId) {
      await updateDatasource(dlg.editingId, payload)
      ElMessage.success('数据源已更新')
    } else {
      await createDatasource(payload)
      ElMessage.success('数据源已创建')
    }
    dlg.visible = false
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    dlg.saving = false
  }
}

async function testFromForm() {
  const f = dlg.form
  if (!f.jdbcUrl.trim()) return ElMessage.warning('JDBC URL 必填')
  dlg.testing = true
  try {
    const res = await testDatasource({
      id: dlg.editingId || undefined,
      jdbcUrl: f.jdbcUrl.trim(),
      username: f.username.trim(),
      password: f.password,
    })
    if (res.ok) {
      ElMessage.success(`连接成功（${res.latencyMs}ms${res.database ? '，库 ' + res.database : ''}）`)
    } else {
      ElMessage.error(`连接失败：${res.message || '未知错误'}`)
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    dlg.testing = false
  }
}

async function testRow(row) {
  testingId.value = row.id
  try {
    const res = await testDatasource({ id: row.id })
    if (res.ok) {
      ElMessage.success(`「${row.name}」连接成功（${res.latencyMs}ms${res.database ? '，库 ' + res.database : ''}）`)
    } else {
      ElMessage.error(`「${row.name}」连接失败：${res.message || '未知错误'}`)
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    testingId.value = null
  }
}

async function remove(row) {
  const tip = row.mappingCount
    ? `数据源「${row.name}」下还有 ${row.mappingCount} 个映射，需要先删除映射；确定继续？`
    : `确定删除数据源「${row.name}」吗？`
  try {
    await ElMessageBox.confirm(tip, '删除确认', { type: 'warning' })
  } catch (e) {
    return
  }
  try {
    await deleteDatasource(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    // 拦截器已提示（有映射时后端会拒绝）
  }
}

function fmtTime(t) {
  if (!t) return '-'
  return String(t).replace('T', ' ').slice(0, 19)
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    title="数据源"
    size="900px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="ds-body">
      <div class="ds-toolbar">
        <div class="ds-tip">
          业务库只读连接；密码加密落库，接口只返回是否已设置。目前支持 MySQL。
        </div>
        <div class="ds-actions">
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
          <el-button v-if="canEdit" size="small" type="primary" @click="openCreate">+ 新建数据源</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="list" size="small" border empty-text="还没有数据源">
        <el-table-column label="名称" min-width="120">
          <template #default="{ row }">
            <div class="ds-name">{{ row.name }}</div>
            <div class="ds-code">{{ row.code }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="jdbcUrl" label="JDBC URL" min-width="180" show-overflow-tooltip />
        <el-table-column prop="username" label="用户名" width="84" />
        <el-table-column label="密码" width="70" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.hasPassword ? 'success' : 'info'">
              {{ row.hasPassword ? '已设置' : '未设置' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="mappingCount" label="映射数" width="66" align="center" />
        <el-table-column label="状态" width="64" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="156" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canEdit"
              link
              size="small"
              type="primary"
              :loading="testingId === row.id"
              @click="testRow(row)"
            >测试</el-button>
            <el-button v-if="canEdit" link size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canEdit" link size="small" type="danger" @click="remove(row)">删除</el-button>
            <span v-if="!canEdit" class="ds-ro">只读</span>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog
      v-model="dlg.visible"
      :title="dlg.editingId ? '编辑数据源' : '新建数据源'"
      width="540px"
      append-to-body
      destroy-on-close
    >
      <el-form label-width="88px">
        <el-form-item label="编码" required>
          <el-input v-model="dlg.form.code" :disabled="!!dlg.editingId" placeholder="如：risk-db" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="dlg.form.name" placeholder="如：风险管理系统库" />
        </el-form-item>
        <el-form-item label="JDBC URL" required>
          <el-input v-model="dlg.form.jdbcUrl" placeholder="jdbc:mysql://localhost:3306/risk_db" />
        </el-form-item>
        <el-form-item label="用户名" required>
          <el-input v-model="dlg.form.username" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="dlg.form.password"
            type="password"
            show-password
            :placeholder="dlg.editingId ? '留空则沿用已保存的密码' : '数据库密码'"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="dlg.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="ds-dlg-foot">
          <el-button :loading="dlg.testing" @click="testFromForm">测试连接</el-button>
          <div>
            <el-button @click="dlg.visible = false">取消</el-button>
            <el-button type="primary" :loading="dlg.saving" @click="submit">保存</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
.ds-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ds-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ds-tip {
  font-size: 12px;
  color: #64748b;
}

.ds-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.ds-name {
  font-weight: 500;
  color: #0f172a;
}

.ds-code {
  font-size: 11px;
  color: #94a3b8;
}

.ds-ro {
  font-size: 12px;
  color: #94a3b8;
}

.ds-dlg-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
</style>
