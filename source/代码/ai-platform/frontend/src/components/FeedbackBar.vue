<script setup>
defineOptions({ name: 'FeedbackBar' })
import { ref, watch, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { submitFeedback, getFeedbackDetail } from '../api/feedback'

// 复用：知识库问答（QA）与智能体对话（AGENT）回答下方的点赞/点踩/备注
const props = defineProps({
  bizType: { type: String, required: true },   // QA / AGENT
  refId: { type: String, default: '' },        // 回答唯一标识（traceId）
  question: { type: String, default: '' },
  compact: { type: Boolean, default: false },
})
const emit = defineEmits(['change'])

const loading = ref(false)
const detail = ref({ myScore: null, myComment: '', up: 0, down: 0, goodRate: null })
const commentVisible = ref(false)
const commentText = ref('')

const rateText = computed(() => {
  const r = detail.value.goodRate
  if (r == null) return '暂无评价'
  return `好评率 ${(Number(r) * 100).toFixed(0)}%`
})

async function load() {
  if (!props.refId) return
  loading.value = true
  try {
    const d = await getFeedbackDetail(props.bizType, props.refId)
    if (d) {
      detail.value = d
      commentText.value = d.myComment || ''
    }
  } catch (e) {
    // 静默：详情失败不打扰用户
  } finally {
    loading.value = false
  }
}

watch(() => props.refId, (v) => { if (v) load() }, { immediate: true })

async function vote(score) {
  if (!props.refId) {
    ElMessage.warning('该回答暂无可反馈标识')
    return
  }
  const next = detail.value.myScore === score ? 0 : score
  try {
    const d = await submitFeedback({
      bizType: props.bizType,
      refId: props.refId,
      score: next,
      comment: commentText.value || null,
      question: props.question ? props.question.slice(0, 1000) : null,
    })
    if (d) detail.value = d
    emit('change', d)
  } catch (e) {
    // 拦截器已提示
  }
}

async function saveComment() {
  if (!props.refId) return
  const score = detail.value.myScore == null ? 1 : detail.value.myScore
  try {
    const d = await submitFeedback({
      bizType: props.bizType,
      refId: props.refId,
      score,
      comment: commentText.value || null,
      question: props.question ? props.question.slice(0, 1000) : null,
    })
    if (d) detail.value = d
    commentVisible.value = false
    ElMessage.success('反馈已保存')
    emit('change', d)
  } catch (e) {
    // 拦截器已提示
  }
}
</script>

<template>
  <div class="fb-bar" :class="{ compact }" v-loading="loading">
    <el-button link size="small" :type="detail.myScore === 1 ? 'success' : ''" @click="vote(1)">
      <span class="fb-ico">👍</span> 赞 <span v-if="detail.up" class="fb-num">{{ detail.up }}</span>
    </el-button>
    <el-button link size="small" :type="detail.myScore === -1 ? 'danger' : ''" @click="vote(-1)">
      <span class="fb-ico">👎</span> 踩 <span v-if="detail.down" class="fb-num">{{ detail.down }}</span>
    </el-button>
    <el-button link size="small" @click="commentVisible = !commentVisible">
      <span class="fb-ico">💬</span> 备注
    </el-button>
    <span class="fb-rate">{{ rateText }}</span>
    <div v-if="commentVisible" class="fb-comment">
      <el-input v-model="commentText" size="small" type="textarea" :rows="2" maxlength="500"
        placeholder="可选：说说你的评价（提交赞/踩时一并保存）" />
      <el-button size="small" type="primary" @click="saveComment">保存</el-button>
    </div>
  </div>
</template>

<style scoped>
.fb-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--line, #e8edf5);
}
.fb-ico { font-size: 12px; }
.fb-num { color: var(--ink-500); font-size: 11px; }
.fb-rate { margin-left: 8px; font-size: 11px; color: var(--ink-400); }
.fb-comment { display: flex; gap: 6px; width: 100%; margin-top: 6px; align-items: flex-start; }
.fb-comment :deep(.el-textarea) { flex: 1; }
.compact { margin-top: 4px; padding-top: 4px; }
</style>
