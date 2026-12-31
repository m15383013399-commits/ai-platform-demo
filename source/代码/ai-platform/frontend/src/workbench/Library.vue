<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { hasPerm } from '../store/auth'
import { freezeResult, newTemplate, numberOf, downloadReport, extract, sharedView, methodText, reuseText, roleChoices, skillDraft } from './governance.js'

const props = defineProps({ data:Object, target:Object, commit:Function, start:String })
const emit = defineEmits(['close','open','run','reuse','task'])
const tab = ref(props.start || 'works')
const active = computed(() => props.data.tasks.find(t=>t.id===props.data.active))
const results = computed(() => (active.value?.turns || []).filter(t=>t.batch || t.doc).slice().reverse())
const no = ref(numberOf(props.target || results.value[0] || {}))
const turn = computed(() => results.value.find(t=>numberOf(t)===no.value))
const date = t => new Date(t).toLocaleString('zh-CN',{hour12:false})
const role = ref(props.data.preferences?.role || roleChoices[0])
const kind = ref('业务经验')
const audience = ref('审计人员')
const preferences = ref({ first:'自动',role:roleChoices[0],...props.data.preferences })
const previewRole = ref('')
const publicRows = computed(() => (props.data.methods || []).map(m=>sharedView(m,previewRole.value)).filter(Boolean))
const canEdit = computed(() => hasPerm('agent:edit'))
const options = ref({})
const label = t => t.batch?.name || '自主探索'
function add(field, entry, message) {
  if (props.commit({...props.data,[field]:[entry,...(props.data[field] || [])]})) ElMessage.success(message)
}
function update(field, item, status) {
  if (!canEdit.value) return
  props.commit({...props.data,[field]:props.data[field].map(m=>m===item?{...m,status}:m)})
}
function keep(type) {
  const source = turn.value
  const id = crypto.randomUUID()
  if (type==='snapshot') add('snapshots',freezeResult(active.value,source,id),'已保存当次快照')
  if (type==='template') {
    add('templates',newTemplate(active.value,source,id),'已保存取数条件与布局')
    tab.value='templates'
  }
  if (type==='method') {
    try {
      add('methods',{...extract(source,kind.value,audience.value),id},'已提炼为私有草稿')
      tab.value='methods'
      previewRole.value=''
    } catch (err) { ElMessage.warning(err.message) }
  }
}
function savePrefs() {
  if (props.commit({...props.data, preferences:{...preferences.value}})) {
    role.value=preferences.value.role
    ElMessage.success('已保存个人偏好')
  }
}
async function exportDraft(entry) {
  try {
    const { download,serializeSkill } = await import('../skillsPoc/markdown.js')
    if (entry.kind === '技能草稿') download('SKILL.md',serializeSkill(skillDraft(entry)))
    else download('采购付款'+entry.kind+'.md','# 采购付款'+entry.kind+'\n\n'+methodText(entry))
  } catch (err) { ElMessage.error(err.message) }
}
function range(entry) {
  if (!options.value[entry.id]) options.value[entry.id]={include:entry.include,until:entry.until}
  return options.value[entry.id]
}
</script>

<template>
  <el-dialog :model-value="true" width="min(760px,95vw)" title="成果中心" align-center @close="emit('close')">
    <el-tabs v-model="tab">
      <el-tab-pane label="成果与快照" name="works">
        <template v-if="turn">
          <b>当前任务</b>
          <el-select v-model="no" aria-label="来源批次" style="margin:8px 0">
            <el-option v-for="t in results" :key="numberOf(t)" :value="numberOf(t)"
              :label="'第 '+numberOf(t)+' 批 · '+label(t)+(t.doc?' · 汇报修订 '+t.doc.revision:'')" />
          </el-select>
          <div class="row">
            <el-button type="primary" @click="keep('snapshot')">保存快照</el-button>
            <el-button @click="keep('template')">保存模板</el-button>
            <el-button @click="downloadReport(turn)">导出报告</el-button>
          </div>
          <p>快照保留当时的证据和报告。模板只保留检查条件与布局，试算时重新取数。</p>
          <div v-if="turn.revisions?.length" class="row">
            历史修订
            <el-button v-for="doc in turn.revisions" :key="doc.revision" link type="primary"
              @click="emit('open',{...turn,doc},'report')">查看修订 {{ doc.revision }}</el-button>
          </div>
          <div class="row">
            <el-select v-model="kind" aria-label="提炼类型" style="width:132px">
              <el-option v-for="k in ['业务经验','规则草稿','技能草稿']" :key="k" :label="k" :value="k" />
            </el-select>
            <span>审核后可见</span>
            <el-select v-model="audience" aria-label="可见角色" style="width:126px">
              <el-option v-for="r in roleChoices" :key="r" :label="r" :value="r" />
            </el-select>
            <el-button @click="keep('method')">提炼草稿</el-button>
          </div>
        </template>
        <p v-else>完成检查或探索后，可在这里归档当前任务的成果。</p>
        <h4>我的快照</h4>
        <p v-if="!data.snapshots?.length">暂无快照</p>
        <div class="entry" v-for="s in data.snapshots" :key="s.id">
          <b>{{ label(s.turn) }} · 第 {{ s.no }} 批</b>　{{ date(s.created) }}
          <div class="row">
            <el-button v-if="s.turn.doc" link type="primary" @click="emit('open',s.turn,'report',s.id)">打开快照</el-button>
            <el-button v-if="s.turn.batch" link type="primary" @click="emit('open',s.turn,'checks')">查看检查快照</el-button>
            <el-button link @click="downloadReport(s.turn)">导出</el-button>
            <el-button link @click="emit('task',s.taskId)">返回来源任务</el-button>
          </div>
        </div>
      </el-tab-pane>
      <el-tab-pane label="分析模板" name="templates">
        <p>试算使用当前已发布版本和可用技能。范围变更只影响新批次，付款时序仅分析已付款。</p>
        <p v-if="!data.templates?.length">尚未保存模板</p>
        <div class="entry" v-for="t in data.templates" :key="t.id">
          <b>{{ t.planName || '自主探索' }}{{ t.planId && t.explore ? '与时序分析' : '' }}</b>　{{ date(t.created) }}
          <div class="row">
            <label>付款截止日 <input type="date" :value="range(t).until" @change="range(t).until=$event.target.value"></label>
            <el-checkbox v-if="t.planId" :model-value="range(t).include" @change="range(t).include=$event">纳入已核销</el-checkbox>
            <el-button type="primary" size="small" @click="emit('run',{...t,...range(t)})">按当前数据试算</el-button>
          </div>
        </div>
      </el-tab-pane>
      <el-tab-pane label="复核申请" name="records">
        <div class="row">办理角色
          <el-select v-model="role" aria-label="办理角色" style="width:140px">
            <el-option v-for="r in roleChoices" :key="r" :label="r" :value="r" />
          </el-select>
          <el-button @click="emit('reuse','发起供应商资质复核')">发起供应商复核</el-button>
        </div>
        <p>审批只更新此处的申请状态，原始业务对象保持不变。</p>
        <p v-if="!data.records?.length">暂无申请</p>
        <div class="entry" v-for="r in data.records" :key="r.turnId">
          <b>{{ r.name }} · {{ r.object }} · {{ r.status }}</b>　{{ date(r.created) }}
          <p v-for="p in r.params" :key="p.code">{{ p.name }}　{{ r.values[p.code] }}</p>
          <p v-if="r.status==='待审批' && (role!=='审批人' || !canEdit)">须由有权限的审批人办理。</p>
          <div v-else-if="r.status==='待审批'" class="row">
            <el-button type="primary" size="small" @click="update('records',r,'已批准')">批准申请</el-button>
            <el-button size="small" @click="update('records',r,'已退回')">退回</el-button>
          </div>
        </div>
      </el-tab-pane>
      <el-tab-pane label="经验与草稿" name="methods">
        <div class="row">
          查看范围
          <el-select v-model="previewRole" placeholder="我的草稿与审核" aria-label="查看范围" style="width:180px">
            <el-option label="我的草稿与审核" value="" />
            <el-option v-for="r in roleChoices" :key="r" :label="r" :value="r" />
          </el-select>
        </div>
        <p>共享内容只保留通用核查方法，不附带个人对话、单号和证据。复用时填入新任务要求。</p>
        <template v-if="previewRole">
          <p v-if="!publicRows.length">该角色暂无可见经验</p>
          <div class="entry" v-for="(m,index) in publicRows" :key="index">
            <b>{{ m.kind }}</b><p>{{ m.text }}</p>
            <el-button link type="primary" @click="emit('reuse',m.prompt)">复用方法</el-button>
          </div>
        </template>
        <template v-else>
          <p v-if="!data.methods?.length">在「成果与快照」中选择批次提炼草稿。</p>
          <div class="entry" v-for="m in data.methods" :key="m.id">
            <b>{{ m.kind }} · {{ m.status }}</b>　可见角色 · {{ m.role }}
            <p>{{ methodText(m) }}</p>
            <div class="row">
              <el-button link type="primary" @click="emit('reuse',reuseText(m))">复用方法</el-button>
              <el-button link @click="exportDraft(m)">{{ m.kind==='技能草稿' ? '导出 SKILL.md' : '导出草稿' }}</el-button>
              <template v-if="canEdit">
                <el-button v-if="m.status==='待审核'" link type="primary" @click="update('methods',m,'已共享')">审核通过并共享</el-button>
                <el-button v-else-if="m.status==='已共享'" link type="danger" @click="update('methods',m,'已撤回')">收回权限</el-button>
                <el-button v-else link @click="update('methods',m,'待审核')">提交审核</el-button>
                <el-button v-if="m.status==='待审核'" link @click="update('methods',m,'已退回')">退回草稿</el-button>
              </template>
            </div>
          </div>
        </template>
      </el-tab-pane>
      <el-tab-pane label="个人偏好" name="prefs">
        <p>仅影响之后新建的分析和申请。</p>
        <el-form label-width="120px">
          <el-form-item label="优先展示">
            <el-radio-group v-model="preferences.first">
              <el-radio v-for="r in ['自动','付款时间轴','订单对比']" :key="r" :value="r">{{ r }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="常用申请角色">
            <el-select v-model="preferences.role" style="width:170px"><el-option v-for="r in roleChoices" :key="r" :value="r" :label="r" /></el-select>
          </el-form-item>
          <el-form-item><el-button type="primary" @click="savePrefs">保存偏好</el-button></el-form-item>
        </el-form>
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>
<style scoped>
.row { display:flex; flex-wrap:wrap; gap:10px; align-items:center; margin:10px 0; }
.row .el-button { margin:0; }
.entry { border-top:1px solid var(--line); padding:14px 0 4px; line-height:1.8; }
p { white-space:pre-line; color:var(--ink-600); margin:8px 0; }
h4 { color:var(--ink-900); font-size:15px; margin-bottom:6px; }
input { border:1px solid var(--line); border-radius:6px; padding:6px; }
:deep(.el-tab-pane) { max-height:58vh; overflow:auto; padding:0 8px 6px 2px; }
</style>
