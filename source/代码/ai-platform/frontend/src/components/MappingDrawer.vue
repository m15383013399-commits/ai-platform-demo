<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getDatasources, getMappings, createMapping, updateMapping, deleteMapping,
  syncMapping, getMappingLogs,
} from '../api/ontology'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  canEdit: { type: Boolean, default: false },
  domainId: { type: [Number, String], default: null },
  domainName: { type: String, default: '' },
  objectTypes: { type: Array, default: () => [] },
  relationTypes: { type: Array, default: () => [] },
})
const emit = defineEmits(['update:modelValue', 'synced'])

const loading = ref(false)
const list = ref([])
const datasources = ref([])
const syncingId = ref(null)

const dlg = reactive({
  visible: false,
  saving: false,
  editingId: null,
  form: emptyForm(),
})

const syncDlg = reactive({ visible: false, result: null, mappingName: '' })

const logsDlg = reactive({ visible: false, loading: false, mappingName: '', list: [] })

function emptyForm() {
  return {
    name: '',
    datasourceId: null,
    kind: 'INSTANCE',
    targetTypeId: null,
    querySql: '',
    keyCol: '',
    nameCol: '',
    srcKeyCol: '',
    dstKeyCol: '',
    propsRows: [{ key: '', value: '' }],
    status: 1,
    cleanupMissing: false,
  }
}

const targetOptions = computed(() =>
  dlg.form.kind === 'INSTANCE' ? props.objectTypes : props.relationTypes
)

const selectedRel = computed(() => props.relationTypes.find((r) => r.id === dlg.form.targetTypeId))
const selectedObj = computed(() => props.objectTypes.find((t) => t.id === dlg.form.targetTypeId))

async function load() {
  if (!props.domainId) {
    list.value = []
    return
  }
  loading.value = true
  try {
    const [maps, dss] = await Promise.all([getMappings(props.domainId), getDatasources()])
    list.value = maps
    datasources.value = dss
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

watch(
  () => props.domainId,
  () => {
    if (props.modelValue) load()
  }
)

function propsRowsToMap(rows) {
  const m = {}
  for (const r of rows || []) {
    const k = (r.key || '').trim()
    const v = (r.value || '').trim()
    if (!k && !v) continue
    if (!k || !v) throw new Error('属性映射需同时填写属性名和列名')
    m[k] = v
  }
  return m
}

function mapToRows(map) {
  const entries = Object.entries(map || {})
  if (!entries.length) return [{ key: '', value: '' }]
  return entries.map(([key, value]) => ({ key, value: String(value) }))
}

function openCreate() {
  if (!datasources.value.length) return ElMessage.warning('请先在「数据源」里新建数据源')
  dlg.editingId = null
  dlg.form = { ...emptyForm(), datasourceId: datasources.value[0].id }
  dlg.visible = true
}

function openEdit(row) {
  dlg.editingId = row.id
  dlg.form = {
    name: row.name,
    datasourceId: row.datasourceId,
    kind: row.kind,
    targetTypeId: row.targetTypeId,
    querySql: row.querySql,
    keyCol: row.keyCol || '',
    nameCol: row.nameCol || '',
    srcKeyCol: row.srcKeyCol || '',
    dstKeyCol: row.dstKeyCol || '',
    propsRows: mapToRows(row.propsCols),
    status: row.status,
    cleanupMissing: !!row.cleanupMissing,
  }
  dlg.visible = true
}

function onKindChange() {
  dlg.form.targetTypeId = null
  dlg.form.keyCol = ''
  dlg.form.nameCol = ''
  dlg.form.srcKeyCol = ''
  dlg.form.dstKeyCol = ''
}

function addPropRow() {
  dlg.form.propsRows.push({ key: '', value: '' })
}

function removePropRow(idx) {
  dlg.form.propsRows.splice(idx, 1)
}

async function submit() {
  const f = dlg.form
  if (!f.name.trim()) return ElMessage.warning('映射名称必填')
  if (!f.datasourceId) return ElMessage.warning('请选择数据源')
  if (!f.targetTypeId) return ElMessage.warning(f.kind === 'INSTANCE' ? '请选择目标对象类型' : '请选择目标关系类型')
  if (!f.querySql.trim()) return ElMessage.warning('查询 SQL 必填')
  if (f.kind === 'INSTANCE') {
    if (!f.keyCol.trim() || !f.nameCol.trim()) return ElMessage.warning('请填写主键列和名称列')
  } else if (!f.srcKeyCol.trim() || !f.dstKeyCol.trim()) {
    return ElMessage.warning('请填写源/目标主键列')
  }
  let propsCols
  try {
    propsCols = propsRowsToMap(f.propsRows)
  } catch (e) {
    return ElMessage.warning(e.message)
  }
  dlg.saving = true
  try {
    const payload = {
      domainId: props.domainId,
      datasourceId: f.datasourceId,
      name: f.name.trim(),
      kind: f.kind,
      targetTypeId: f.targetTypeId,
      querySql: f.querySql.trim(),
      keyCol: f.kind === 'INSTANCE' ? f.keyCol.trim() : null,
      nameCol: f.kind === 'INSTANCE' ? f.nameCol.trim() : null,
      srcKeyCol: f.kind === 'EDGE' ? f.srcKeyCol.trim() : null,
      dstKeyCol: f.kind === 'EDGE' ? f.dstKeyCol.trim() : null,
      propsCols,
      status: f.status,
      cleanupMissing: !!f.cleanupMissing,
    }
    if (dlg.editingId) {
      await updateMapping(dlg.editingId, payload)
      ElMessage.success('映射已更新')
    } else {
      await createMapping(payload)
      ElMessage.success('映射已创建')
    }
    dlg.visible = false
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    dlg.saving = false
  }
}

async function doSync(row) {
  syncingId.value = row.id
  try {
    const res = await syncMapping(row.id)
    syncDlg.mappingName = row.name
    syncDlg.result = res
    syncDlg.visible = true
    emit('synced')
    await load()
  } catch (e) {
    // 失败原因已由拦截器提示；刷新一次拿最新同步状态
    await load()
  } finally {
    syncingId.value = null
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除映射「${row.name}」吗？已同步生成的实例/边不会被删除。`,
      '删除确认',
      { type: 'warning' }
    )
  } catch (e) {
    return
  }
  try {
    await deleteMapping(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    // 拦截器已提示
  }
}

async function openLogs(row) {
  logsDlg.mappingName = row.name
  logsDlg.visible = true
  logsDlg.loading = true
  logsDlg.list = []
  try {
    logsDlg.list = await getMappingLogs(row.id, 20)
  } catch (e) {
    // 拦截器已提示
  } finally {
    logsDlg.loading = false
  }
}

function targetLabel(row) {
  if (!row.targetTypeName) return '-' + row.targetTypeId
  return row.targetTypeCode ? `${row.targetTypeName}（${row.targetTypeCode}）` : row.targetTypeName
}

function fmtTime(t) {
  if (!t) return '-'
  return String(t).replace('T', ' ').slice(0, 19)
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :title="`SQL 映射${domainName ? ' · ' + domainName : ''}`"
    size="960px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="mp-body">
      <div class="mp-toolbar">
        <div class="mp-tip">
          用只读 SQL 把业务库数据映射成本体实例/边，按业务主键幂等同步；勾选「清理」后才会删除源端已移除的同步记录，手工数据不受影响。
        </div>
        <div class="mp-actions">
          <el-button size="small" :loading="loading" @click="load">刷新</el-button>
          <el-button v-if="canEdit" size="small" type="primary" @click="openCreate">+ 新建映射</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="list" size="small" border empty-text="当前域还没有映射">
        <el-table-column label="名称" min-width="130">
          <template #default="{ row }">
            <div class="mp-name">{{ row.name }}</div>
            <div class="mp-sub">{{ row.datasourceName || '数据源 ' + row.datasourceId }}</div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="82" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.kind === 'INSTANCE' ? 'primary' : 'warning'">
              {{ row.kind === 'INSTANCE' ? '实例' : '关系边' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="目标类型" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">
            {{ targetLabel(row) }}
            <el-tag v-if="row.cleanupMissing" size="small" type="danger" effect="plain" style="margin-left: 4px">清理</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="上次同步" min-width="170">
          <template #default="{ row }">
            <template v-if="row.lastSyncAt">
              <el-tag
                size="small"
                :type="row.lastSyncStatus === 'SUCCESS' ? 'success' : 'danger'"
              >{{ row.lastSyncStatus === 'SUCCESS' ? '成功' : '失败' }}</el-tag>
              <span class="mp-time">{{ fmtTime(row.lastSyncAt) }}</span>
            </template>
            <span v-else class="mp-muted">从未同步</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="68" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="canEdit"
              link
              size="small"
              type="success"
              :disabled="row.status !== 1"
              :loading="syncingId === row.id"
              @click="doSync(row)"
            >同步</el-button>
            <el-button link size="small" @click="openLogs(row)">日志</el-button>
            <el-button v-if="canEdit" link size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canEdit" link size="small" type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新建/编辑映射 -->
    <el-dialog
      v-model="dlg.visible"
      :title="dlg.editingId ? '编辑映射' : '新建映射'"
      width="640px"
      append-to-body
      destroy-on-close
    >
      <el-form label-width="92px">
        <el-form-item label="映射名称" required>
          <el-input v-model="dlg.form.name" placeholder="如：风险点实例同步" />
        </el-form-item>
        <el-form-item label="数据源" required>
          <el-select v-model="dlg.form.datasourceId" style="width: 100%" placeholder="选择数据源">
            <el-option v-for="d in datasources" :key="d.id" :label="`${d.name}（${d.jdbcUrl}）`" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="映射类型" required>
          <el-radio-group v-model="dlg.form.kind" @change="onKindChange">
            <el-radio value="INSTANCE">实例（查询行 → 实例）</el-radio>
            <el-radio value="EDGE">关系边（查询行 → 边）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="目标类型" required>
          <el-select v-model="dlg.form.targetTypeId" style="width: 100%" placeholder="选择目标类型">
            <el-option
              v-for="t in targetOptions"
              :key="t.id"
              :label="t.code ? `${t.name}（${t.code}）` : t.name"
              :value="t.id"
            />
          </el-select>
          <div v-if="dlg.form.kind === 'EDGE' && selectedRel" class="mp-hint">
            关系约束：{{ objectTypes.find((t) => t.id === selectedRel.srcTypeId)?.name || selectedRel.srcTypeId }}
            →
            {{ objectTypes.find((t) => t.id === selectedRel.dstTypeId)?.name || selectedRel.dstTypeId }}
            （端点需先用实例映射同步好）
          </div>
          <div v-else-if="dlg.form.kind === 'INSTANCE' && selectedObj" class="mp-hint">
            仅同步目标类型的实例，按「对象类型 + 业务主键」幂等 upsert。
          </div>
        </el-form-item>
        <el-form-item label="查询 SQL" required>
          <el-input
            v-model="dlg.form.querySql"
            type="textarea"
            :rows="5"
            placeholder="SELECT id, name, level FROM risk_point WHERE status = 1"
            class="mp-sql"
          />
          <div class="mp-hint">仅允许单条只读 SELECT / WITH，不能含分号、INTO OUTFILE、FOR UPDATE；最多 5 万行。</div>
        </el-form-item>

        <template v-if="dlg.form.kind === 'INSTANCE'">
          <el-form-item label="主键列" required>
            <el-input v-model="dlg.form.keyCol" placeholder="业务主键列，如 id（幂等键）" />
          </el-form-item>
          <el-form-item label="名称列" required>
            <el-input v-model="dlg.form.nameCol" placeholder="实例名称列，如 name" />
          </el-form-item>
        </template>
        <template v-else>
          <el-form-item label="源主键列" required>
            <el-input v-model="dlg.form.srcKeyCol" placeholder="源实例业务主键列，如 org_id" />
          </el-form-item>
          <el-form-item label="目标主键列" required>
            <el-input v-model="dlg.form.dstKeyCol" placeholder="目标实例业务主键列，如 risk_id" />
          </el-form-item>
        </template>

        <el-form-item label="属性映射">
          <div class="mp-props">
            <div v-for="(row, idx) in dlg.form.propsRows" :key="idx" class="mp-props-row">
              <el-input v-model="row.key" placeholder="属性名" style="width: 42%" />
              <el-input v-model="row.value" placeholder="查询结果列名" style="width: 42%" />
              <el-button link type="danger" @click="removePropRow(idx)">删</el-button>
            </div>
            <el-button size="small" @click="addPropRow">+ 添加属性映射</el-button>
          </div>
        </el-form-item>
        <el-form-item label="清理源端">
          <el-switch v-model="dlg.form.cleanupMissing" />
          <div class="mp-hint">
            开启后，每次同步成功时会删除「本映射之前同步写入、本次查询未返回」的同类型旧实例/边；
            手工创建的实例/边、其它映射同步的数据不会被清理（清理实例时其关联边会一并移除）。
          </div>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="dlg.form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="dlg.saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 同步结果 -->
    <el-dialog v-model="syncDlg.visible" :title="`同步结果 · ${syncDlg.mappingName}`" width="520px" append-to-body>
      <template v-if="syncDlg.result">
        <div class="mp-sync-msg">{{ syncDlg.result.message }}</div>
        <div class="mp-sync-grid">
          <div class="mp-sync-cell"><span>查询行数</span><b>{{ syncDlg.result.total }}</b></div>
          <div class="mp-sync-cell"><span>新增</span><b>{{ syncDlg.result.created }}</b></div>
          <div class="mp-sync-cell"><span>更新</span><b>{{ syncDlg.result.updated }}</b></div>
          <div class="mp-sync-cell"><span>跳过</span><b>{{ syncDlg.result.skipped }}</b></div>
          <div class="mp-sync-cell"><span>清理</span><b>{{ syncDlg.result.deleted }}</b></div>
          <div class="mp-sync-cell"><span>耗时</span><b>{{ syncDlg.result.durationMs }}ms</b></div>
        </div>
        <template v-if="syncDlg.result.errors && syncDlg.result.errors.length">
          <div class="mp-err-title">行级提示（最多显示前 20 条）</div>
          <div class="mp-err-box">
            <div v-for="(e, i) in syncDlg.result.errors" :key="i" class="mp-err-line">{{ e }}</div>
          </div>
        </template>
      </template>
      <template #footer>
        <el-button type="primary" @click="syncDlg.visible = false">知道了</el-button>
      </template>
    </el-dialog>

    <!-- 同步日志 -->
    <el-dialog v-model="logsDlg.visible" :title="`同步日志 · ${logsDlg.mappingName}`" width="760px" append-to-body>
      <el-table v-loading="logsDlg.loading" :data="logsDlg.list" size="small" border empty-text="暂无同步记录">
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="70" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'SUCCESS' ? 'success' : 'danger'">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="totalRows" label="行数" width="60" align="center" />
        <el-table-column prop="createdCnt" label="新增" width="60" align="center" />
        <el-table-column prop="updatedCnt" label="更新" width="60" align="center" />
        <el-table-column prop="skippedCnt" label="跳过" width="60" align="center" />
        <el-table-column prop="deletedCnt" label="清理" width="60" align="center" />
        <el-table-column label="耗时" width="76" align="right">
          <template #default="{ row }">{{ row.durationMs }}ms</template>
        </el-table-column>
        <el-table-column prop="errorMsg" label="信息" min-width="160" show-overflow-tooltip />
      </el-table>
    </el-dialog>
  </el-drawer>
</template>

<style scoped>
.mp-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.mp-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.mp-tip {
  font-size: 12px;
  color: #64748b;
  line-height: 1.6;
}

.mp-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.mp-name {
  font-weight: 500;
  color: #0f172a;
}

.mp-sub {
  font-size: 11px;
  color: #94a3b8;
}

.mp-time {
  margin-left: 6px;
  font-size: 11px;
  color: #64748b;
}

.mp-muted {
  font-size: 12px;
  color: #94a3b8;
}

.mp-hint {
  width: 100%;
  margin-top: 4px;
  font-size: 11px;
  line-height: 1.6;
  color: #94a3b8;
}

.mp-sql :deep(textarea) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

.mp-props {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.mp-props-row {
  display: flex;
  gap: 6px;
  align-items: center;
}

.mp-sync-msg {
  font-size: 13px;
  color: #0f172a;
  font-weight: 500;
  margin-bottom: 10px;
}

.mp-sync-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.mp-sync-cell {
  border: 1px solid #e8ecf3;
  border-radius: 8px;
  padding: 8px 10px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
  color: #64748b;
}

.mp-sync-cell b {
  font-size: 15px;
  color: #0f172a;
}

.mp-err-title {
  margin-top: 12px;
  font-size: 12px;
  font-weight: 600;
  color: #b45309;
}

.mp-err-box {
  margin-top: 6px;
  max-height: 160px;
  overflow: auto;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 8px;
  padding: 8px 10px;
}

.mp-err-line {
  font-size: 12px;
  line-height: 1.8;
  color: #92400e;
  word-break: break-word;
}
</style>
