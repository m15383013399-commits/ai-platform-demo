<script setup>
import { computed } from 'vue'
import { render } from './markdown.js'
import { missing } from './model.js'

const props = defineProps({ data: { type: Object, required: true } })
const absent = computed(() => missing(props.data))
</script>

<template>
  <div class="guide">
    <div class="guide-head">
      <h3>{{ data.name || '未命名技能' }}</h3>
      <span class="guide-sub">{{ [data.code, data.category].filter(Boolean).join(' · ') }}</span>
    </div>
    <p class="guide-desc">{{ data.description || '未填写适用描述' }}</p>
    <article class="guide-article" v-html="render(data.body || '*未填写工作指引*')" />
    <div class="guide-meta">
      <div v-if="data.constraints" class="meta-row">
        <b>工作约束</b>
        <span>{{ data.constraints }}</span>
      </div>
      <div v-if="data.output" class="meta-row">
        <b>输出要求</b>
        <span>{{ data.output }}</span>
      </div>
      <div class="meta-row">
        <b>能力边界</b>
        <span>{{ data.abilities?.length ? data.abilities.join('、') : '无特定声明' }}（{{ data.mode }} · {{ data.check }}）</span>
      </div>
      <div v-if="data.references?.length" class="meta-row">
        <b>参考资料</b>
        <span>{{ data.references.join('、') }}{{ absent.length ? `（未上传原件：${absent.join('、')}）` : '' }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.guide {
  line-height: 1.75;
  color: var(--ink-700);
  overflow-wrap: anywhere;
  font-size: 13px;
}

.guide-head {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 10px;
}

.guide h3 {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  color: var(--ink-900);
}

.guide-sub {
  font-size: 12px;
  color: var(--ink-500);
}

.guide-desc {
  margin: 6px 0 12px;
  color: var(--ink-500);
  font-size: 12.5px;
}

.guide-article {
  border-block: 1px solid var(--line);
  padding: 10px 0;
  margin-bottom: 12px;
  overflow: auto;
}

.guide-article :deep(:is(h1, h2, h3, h4, h5, h6)) {
  font-size: 14px;
  font-weight: 700;
  margin: 12px 0 5px;
  color: var(--ink-900);
}

.guide-article :deep(:is(h1, h2, h3):first-child) {
  margin-top: 2px;
}

.guide-article :deep(:is(ol, ul)) {
  padding-left: 20px;
}

.guide-article :deep(:is(ol, ul, p, pre)) {
  margin: 6px 0;
  white-space: pre-wrap;
}

.guide-article :deep(code) {
  font-size: 12px;
  background: #f1f5f9;
  padding: 1px 5px;
  border-radius: 4px;
}

.guide-article :deep(pre) {
  padding: 8px 10px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
}

.guide-article :deep(:is(td, th)) {
  padding: 4px 8px;
  border: 1px solid var(--line);
}

.guide-article :deep(.md-ref-link) {
  color: #2f56c5;
  text-decoration: underline dotted;
}

.guide-meta {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12.5px;
}

.meta-row {
  display: grid;
  grid-template-columns: 68px minmax(0, 1fr);
  gap: 8px;
  align-items: baseline;
  white-space: pre-wrap;
}

.meta-row b {
  color: var(--ink-500);
  font-weight: 600;
}
</style>
