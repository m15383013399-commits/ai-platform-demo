<script setup>
import { computed } from 'vue'

/**
 * 数据修复项展示：实例属性 原值 → 修复值 + 推导依据；可选附带智能体建议原文。
 * 用于采纳对话框、变更与发布列表、待审批卡片与审批弹窗。
 */
const props = defineProps({
  fixes: { type: Array, default: () => [] },
  suggestion: { type: String, default: '' },
  /** 是否默认展开智能体建议（展示时用 details 折叠） */
  showSuggestion: { type: Boolean, default: true },
  compact: { type: Boolean, default: false },
})

const list = computed(() => (Array.isArray(props.fixes) ? props.fixes : []))
const hasSuggestion = computed(() => props.showSuggestion && !!String(props.suggestion || '').trim())
</script>

<template>
  <div class="fd-root" :class="{ compact }">
    <div v-if="!list.length" class="fd-empty">无修复项</div>
    <div v-for="f in list" :key="(f.instanceId ?? '') + '|' + (f.field ?? '')" class="fd-item">
      <div class="fd-line">
        <span class="fd-type">{{ f.typeName || '实例' }}</span>
        <span class="fd-inst" :title="f.instanceName">{{ f.instanceName }}</span>
        <span class="fd-field">{{ f.field }}</span>
      </div>
      <div class="fd-change">
        <span class="fd-before">{{ f.before ?? '—' }}</span>
        <span class="fd-arrow">→</span>
        <span class="fd-after">{{ f.after ?? '—' }}</span>
      </div>
      <div v-if="!compact && f.reason" class="fd-reason">{{ f.reason }}</div>
    </div>
    <details v-if="hasSuggestion" class="fd-sugg" :open="compact ? false : true">
      <summary class="fd-sugg-head">智能体建议原文</summary>
      <div class="fd-sugg-body">{{ suggestion }}</div>
    </details>
  </div>
</template>

<style scoped>
.fd-root { font-size: 12px; color: #334155; }
.fd-empty { font-size: 12px; color: #94a3b8; padding: 4px 2px; }
.fd-item {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid #eef2f7;
  background: #fbfcfe;
}
.fd-item + .fd-item { margin-top: 6px; }
.fd-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  min-width: 0;
}
.fd-type {
  flex-shrink: 0;
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 4px;
  background: #eef2ff;
  color: #3451b2;
  font-weight: 600;
}
.fd-inst {
  font-weight: 600;
  color: #0f172a;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}
.fd-field {
  font-family: Consolas, Menlo, monospace;
  font-size: 11px;
  color: #475569;
  background: #f1f5f9;
  padding: 1px 6px;
  border-radius: 4px;
}
.fd-change {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  font-family: Consolas, Menlo, monospace;
  font-size: 13px;
  font-weight: 600;
}
.fd-before {
  color: #b42318;
  background: #fef2f2;
  padding: 1px 8px;
  border-radius: 5px;
  text-decoration: line-through;
  text-decoration-color: rgba(180, 35, 24, 0.45);
}
.fd-arrow { color: #94a3b8; font-weight: 400; }
.fd-after {
  color: #15803d;
  background: #ecfdf5;
  padding: 1px 8px;
  border-radius: 5px;
}
.fd-reason {
  margin-top: 6px;
  font-size: 11px;
  line-height: 1.6;
  color: #64748b;
}
.fd-root.compact .fd-item { padding: 6px 8px; }
.fd-root.compact .fd-reason { display: none; }
.fd-sugg {
  margin-top: 8px;
  border-radius: 8px;
  border: 1px dashed #e2e8f0;
  background: #f8fafc;
  padding: 6px 10px;
}
.fd-sugg-head {
  cursor: pointer;
  font-size: 11px;
  font-weight: 600;
  color: #475569;
  user-select: none;
}
.fd-sugg-body {
  margin-top: 6px;
  max-height: 200px;
  overflow-y: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 12px;
  line-height: 1.7;
  color: #475569;
}
</style>
