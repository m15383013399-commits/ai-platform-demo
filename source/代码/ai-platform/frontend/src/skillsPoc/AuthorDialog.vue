<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { codeIssue, examples, nextCode, propose } from './model.js'
import { download, parseSkillWithNotes, readText, serializeSkill } from './markdown.js'
import GuidePreview from './GuidePreview.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: true },
  kind: { type: String, required: true },
  rows: { type: Array, default: () => [] },
})
const emit = defineEmits(['accept', 'cancel', 'update:modelValue'])
const prompt = defineModel('prompt', { type: String, default: '' })

const ai = computed(() => props.kind !== 'import')
const choice = ref(0)
const result = ref(null)
const notes = ref([])
const error = ref('')
const fileName = ref('')
const fileInput = ref()
const attempt = ref(0)

const promptPresets = [
  { label: '供应商集中度排查', text: '分析采购订单中供应商集中度偏高的原因，识别异常分布并列出待补充的核验资料', base: 1 },
  { label: '付款覆盖核查', text: '按已发布采购检查方案核对付款单据归属、累计上限及缺证范围', base: 0 },
  { label: '合同变更溯源', text: '核查大额合同变更审批依据、关联结算差异与未闭环条款', base: 0 },
]

const issue = computed(() => (!ai.value && result.value ? codeIssue(result.value.code, props.rows) : ''))

function onInputChanged() {
  attempt.value = 0
  result.value = null
}

function applyPreset(item) {
  prompt.value = item.text
  choice.value = item.base
  attempt.value = 0
  // 父组件回传 prompt 要等下一次渲染，当前点击直接使用选中的示例。
  generate(item.text)
}

function generate(task = prompt.value) {
  try {
    error.value = ''
    result.value = propose(task, choice.value, attempt.value)
    attempt.value += 1
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function loadFile(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (!file) return
  result.value = null
  notes.value = []
  error.value = ''
  fileName.value = file.name
  try {
    const rawText = await readText(file, true)
    const parsed = parseSkillWithNotes(rawText, nextCode(props.rows))
    result.value = parsed.data
    notes.value = parsed.notes
  } catch (e) {
    error.value = e.message
  }
}

function downloadSampleTemplate(index = 0) {
  const tpl = {
    ...examples[index],
    references: ['references/采购核查口径说明.md'],
  }
  download(`${tpl.code}-SKILL.md`, serializeSkill(tpl))
}

function closeDialog() {
  emit('update:modelValue', false)
  emit('cancel')
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="ai ? (kind === 'rewrite' ? 'AI 帮我写' : 'AI 创建技能') : '导入 SKILL.md'"
    width="min(680px, 94vw)"
    top="6vh"
    :close-on-click-modal="false"
    @update:model-value="val => !val && closeDialog()"
  >
    <div class="dialog-scroll">
      <template v-if="ai">
        <div class="preset-bar">
          <span class="preset-label">示例：</span>
          <button
            v-for="item in promptPresets"
            :key="item.label"
            type="button"
            class="preset-chip"
            @click="applyPreset(item)"
          >
            {{ item.label }}
          </button>
        </div>

        <el-input
          v-model="prompt"
          type="textarea"
          :rows="3"
          maxlength="800"
          placeholder="描述希望技能完成的任务，例如：分析供应商集中度异常，列出事实依据与待补证据"
          @input="onInputChanged"
        />

        <div class="action-bar">
          <el-radio-group v-model="choice" @change="onInputChanged">
            <el-radio v-for="(item, i) in examples" :key="item.code" :value="i">{{ item.name }}</el-radio>
          </el-radio-group>
          <el-button
            type="primary"
            plain
            :disabled="!prompt.trim()"
            :icon="result ? 'Refresh' : 'MagicStick'"
            @click="generate()"
          >
            {{ result ? '换一版草稿' : '生成草稿' }}
          </el-button>
        </div>
      </template>

      <template v-else>
        <input ref="fileInput" hidden type="file" accept=".md" @change="loadFile">
        <div class="action-bar" style="margin-top: 0">
          <div class="file-pick-group">
            <el-button type="primary" plain icon="Upload" @click="fileInput.click()">
              {{ result || error ? '重新选择文件' : '选择 SKILL.md' }}
            </el-button>
            <span v-if="fileName" class="picked-file">{{ fileName }}</span>
          </div>
          <div class="sample-dl">
            <span class="muted">示例模板：</span>
            <el-button link type="primary" size="small" @click="downloadSampleTemplate(0)">监管检查</el-button>
            <el-button link type="primary" size="small" @click="downloadSampleTemplate(1)">自主探索</el-button>
          </div>
        </div>

        <div v-if="result" class="code-resolve">
          <span class="code-label">技能编码</span>
          <el-input v-model.trim="result.code" style="max-width: 220px" aria-label="导入技能编码" />
          <el-button link type="primary" size="small" @click="result.code = nextCode(rows)">
            换用新编码（{{ nextCode(rows) }}）
          </el-button>
        </div>

        <el-alert
          v-if="error || issue"
          :title="error || issue"
          :type="error ? 'error' : 'warning'"
          show-icon
          :closable="false"
          style="margin-top: 10px"
        />
        <div v-if="notes.length" class="import-notes">
          <div v-for="(note, idx) in notes" :key="idx" class="import-note-item">{{ note }}</div>
        </div>
      </template>

      <div v-if="result" class="preview-card">
        <GuidePreview :data="result" />
      </div>
    </div>

    <template #footer>
      <el-button @click="closeDialog">取消</el-button>
      <el-button type="primary" :disabled="!result || !!issue" @click="emit('accept', result)">
        带入编辑器
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-scroll {
  max-height: 68vh;
  overflow: auto;
  padding: 2px 4px;
}

.preset-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
}

.preset-label {
  font-size: 12px;
  color: var(--ink-500);
}

.preset-chip {
  padding: 3px 10px;
  border-radius: 6px;
  border: 1px solid #dbe3ef;
  background: #ffffff;
  color: var(--ink-700);
  font-size: 12px;
  cursor: pointer;
}

.preset-chip:hover {
  border-color: #93c5fd;
  color: #1d4ed8;
}

.action-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin: 12px 0 6px;
}

.file-pick-group,
.sample-dl,
.code-resolve {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.code-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ink-700);
}

.picked-file {
  font-size: 12px;
  color: var(--ink-600);
}

.code-resolve {
  margin-top: 10px;
  padding: 8px 12px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #e6ecf5;
}

.import-notes {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.import-note-item {
  font-size: 12px;
  color: var(--ink-500);
}

.preview-card {
  margin-top: 12px;
  border-radius: 10px;
  border: 1px solid #e6ecf5;
  background: #fbfcfe;
  padding: 14px 16px;
}
</style>
