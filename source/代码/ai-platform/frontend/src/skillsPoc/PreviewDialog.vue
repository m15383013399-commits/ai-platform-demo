<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { simulate } from './model.js'
import GuidePreview from './GuidePreview.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: true },
  working: { type: Object, required: true },
  versions: { type: Array, default: () => [] },
  initial: { type: Number, default: 0 },
  label: { type: String, default: '当前编辑内容' },
})
const emit = defineEmits(['close', 'update:modelValue'])

const version = ref(props.initial || 0)
const selected = computed(() => {
  if (version.value && props.versions[version.value - 1]) {
    return props.versions[version.value - 1].data
  }
  return props.working
})

const sampleTasks = [
  '核查上月采购付款单据的覆盖范围与异常归属',
  '分析哪些供应商关联订单较集中',
]
const input = ref('')
const output = ref('')

watch(() => props.initial, val => {
  version.value = val || 0
})
watch([version, input], () => {
  output.value = ''
}, { flush: 'sync' }) // 先清掉旧结果，再由示例点击事件生成新结果。

function runSimulation() {
  try {
    output.value = simulate(selected.value, input.value)
  } catch (e) {
    ElMessage.warning(e.message)
  }
}

function useSampleTask(task) {
  input.value = task
  runSimulation()
}

function closeDialog() {
  emit('update:modelValue', false)
  emit('close')
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="测试预览"
    width="min(940px, 95vw)"
    top="5vh"
    @update:model-value="val => !val && closeDialog()"
  >
    <div class="preview-grid">
      <section class="preview-pane">
        <div class="pane-title">指引预览</div>
        <el-select v-model="version" aria-label="选用版本" style="width: 100%; margin-bottom: 12px">
          <el-option :label="label" :value="0" />
          <el-option
            v-for="(item, i) in versions"
            :key="i"
            :value="i + 1"
            :label="`v${i + 1} · ${item.time}`"
          />
        </el-select>
        <div class="guide-wrap">
          <GuidePreview :data="selected" />
        </div>
      </section>

      <section class="preview-pane sim-pane">
        <div class="pane-title">试跑测试</div>

        <div class="sample-row">
          <button
            v-for="task in sampleTasks"
            :key="task"
            type="button"
            class="sample-chip"
            @click="useSampleTask(task)"
          >
            {{ task }}
          </button>
        </div>

        <el-input
          v-model="input"
          type="textarea"
          :rows="3"
          placeholder="输入测试问题，如：核查采购付款履约覆盖情况"
        />

        <div class="sim-actions">
          <el-button type="primary" icon="VideoPlay" :disabled="!input.trim()" @click="runSimulation">
            运行测试
          </el-button>
        </div>

        <div class="output-box" :class="{ empty: !output }">
          {{ output || '输入测试内容后点击「运行测试」查看响应结构。' }}
        </div>
      </section>
    </div>
    <template #footer>
      <el-button @click="closeDialog">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.preview-grid {
  display: grid;
  grid-template-columns: 1.18fr 1fr;
  gap: 20px;
}

.preview-pane {
  min-width: 0;
  max-height: 70vh;
  overflow: auto;
  padding: 2px 6px;
}

.sim-pane {
  border-left: 1px solid var(--line);
  padding-left: 20px;
}

.pane-title {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink-900);
  margin-bottom: 10px;
}

.guide-wrap {
  padding: 12px 14px;
  border-radius: 10px;
  background: #fbfcfe;
  border: 1px solid #e6ecf5;
}

.sample-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
}

.sample-chip {
  padding: 3px 9px;
  border-radius: 6px;
  border: 1px solid #dbe3ef;
  background: #ffffff;
  color: var(--ink-700);
  font-size: 12px;
  cursor: pointer;
  text-align: left;
}

.sample-chip:hover {
  border-color: #93c5fd;
  color: #1d4ed8;
}

.sim-actions {
  margin: 12px 0;
}

.output-box {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  padding: 12px 14px;
  border-radius: 8px;
  background: #f8fafd;
  border: 1px solid #e6ecf5;
  color: var(--ink-800);
  font-size: 12.5px;
  line-height: 1.8;
}

.output-box.empty {
  color: var(--ink-400);
}

@media (max-width: 820px) {
  .preview-grid {
    display: flex;
    flex-direction: column;
  }

  .sim-pane {
    border-left: none;
    border-top: 1px solid var(--line);
    padding-left: 6px;
    padding-top: 16px;
  }
}
</style>
