<script setup>
import { computed } from 'vue'

/**
 * 本体变更 diff 展示组件（草稿预览与变更申请记录共用）。
 * diff 结构：{ types: {added,updated,removed}, relations: {added,updated,removed} }
 */
const props = defineProps({
  diff: { type: Object, default: () => ({}) },
  compact: { type: Boolean, default: false },
})

const types = computed(() => props.diff?.types || {})
const relations = computed(() => props.diff?.relations || {})

const groups = computed(() => {
  const out = []
  const t = types.value
  const r = relations.value
  if (t.added?.length) out.push({ key: 'typeAdd', tone: 'add', sign: '+', title: '新增对象类型', items: t.added })
  if (t.updated?.length) out.push({ key: 'typeUpd', tone: 'upd', sign: '~', title: '修改对象类型', items: t.updated })
  if (t.removed?.length) out.push({ key: 'typeDel', tone: 'del', sign: '-', title: '删除对象类型', items: t.removed })
  if (r.added?.length) out.push({ key: 'relAdd', tone: 'add', sign: '+', title: '新增关系类型', items: r.added, rel: true })
  if (r.updated?.length) out.push({ key: 'relUpd', tone: 'upd', sign: '~', title: '修改关系类型', items: r.updated, rel: true })
  if (r.removed?.length) out.push({ key: 'relDel', tone: 'del', sign: '-', title: '删除关系类型', items: r.removed, rel: true })
  return out
})
</script>

<template>
  <div class="od-root" :class="{ compact }">
    <div v-if="!groups.length" class="od-empty">没有差异</div>
    <div v-for="g in groups" :key="g.key" class="od-group">
      <div class="od-group-head" :class="g.tone">
        <span class="od-sign">{{ g.sign }}</span>
        <span class="od-group-title">{{ g.title }}</span>
        <span class="od-group-count">{{ g.items.length }}</span>
      </div>
      <div v-for="it in g.items" :key="it.code" class="od-item" :class="g.tone">
        <span class="od-item-sign">{{ g.sign }}</span>
        <div class="od-item-body">
          <div class="od-item-line">
            <span class="od-name">{{ it.name }}</span>
            <span class="od-code">{{ it.code }}</span>
            <template v-if="!g.rel && it.color && g.key === 'typeAdd'">
              <i class="od-color" :style="{ background: it.color }"></i>
              <span class="od-color-code">{{ it.color }}</span>
            </template>
            <template v-if="g.rel">
              <span class="od-rel-flow">
                <span class="od-rel-ep">{{ it.srcName || '—' }}</span>
                <span class="od-arrow">→</span>
                <span class="od-rel-ep">{{ it.dstName || '—' }}</span>
              </span>
            </template>
          </div>
          <div v-if="(g.key === 'typeAdd' || g.key === 'relAdd') && it.description" class="od-desc">
            {{ it.description }}
          </div>
          <div v-if="it.changes?.length" class="od-changes">
            <div v-for="c in it.changes" :key="c.field" class="od-change">
              <span class="od-change-field">{{ c.field }}</span>
              <span class="od-before">{{ c.before }}</span>
              <span class="od-arrow">→</span>
              <span class="od-after">{{ c.after }}</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.od-root { font-size: 12px; }
.od-empty { font-size: 12px; color: #94a3b8; padding: 6px 2px; }
.od-group + .od-group { margin-top: 10px; }
.od-group-head {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  font-weight: 600;
  margin-bottom: 5px;
  padding: 2px 8px 2px 4px;
  border-radius: 6px;
}
.od-group-head.add { color: #15803d; background: #ecfdf5; }
.od-group-head.upd { color: #b45309; background: #fffbeb; }
.od-group-head.del { color: #b91c1c; background: #fef2f2; }
.od-sign {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 15px;
  height: 15px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
  background: rgba(255, 255, 255, 0.7);
}
.od-group-count {
  font-size: 10px;
  font-weight: 600;
  padding: 0 5px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.06);
}
.od-item {
  display: flex;
  gap: 7px;
  padding: 6px 8px;
  border-radius: 8px;
  border: 1px solid #eef2f7;
  background: #fbfcfe;
}
.od-item + .od-item { margin-top: 4px; }
.od-item.add { border-left: 3px solid #22c55e; }
.od-item.upd { border-left: 3px solid #f59e0b; }
.od-item.del { border-left: 3px solid #ef4444; }
.od-item-sign {
  flex-shrink: 0;
  width: 16px;
  height: 16px;
  margin-top: 1px;
  border-radius: 4px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 12px;
  line-height: 1;
}
.od-item.add .od-item-sign { color: #15803d; background: #dcfce7; }
.od-item.upd .od-item-sign { color: #b45309; background: #fef3c7; }
.od-item.del .od-item-sign { color: #b91c1c; background: #fee2e2; }
.od-item-body { min-width: 0; flex: 1; }
.od-item-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px 7px;
  min-height: 18px;
}
.od-name { font-weight: 600; color: #1e293b; }
.od-code {
  font-family: Consolas, Menlo, monospace;
  font-size: 10px;
  color: #64748b;
  background: #f1f5f9;
  padding: 1px 5px;
  border-radius: 4px;
}
.od-color {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  display: inline-block;
}
.od-color-code { font-size: 10px; color: #94a3b8; font-family: Consolas, Menlo, monospace; }
.od-rel-flow {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: #475569;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  padding: 1px 6px;
  border-radius: 5px;
}
.od-rel-ep { max-width: 140px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.od-arrow { color: #94a3b8; font-size: 10px; flex-shrink: 0; }
.od-desc { margin-top: 3px; font-size: 11px; color: #64748b; line-height: 1.5; word-break: break-word; }
.od-changes { margin-top: 4px; display: flex; flex-direction: column; gap: 3px; }
.od-change {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 11px;
  line-height: 1.5;
}
.od-change-field {
  color: #64748b;
  background: #f1f5f9;
  padding: 0 5px;
  border-radius: 4px;
  font-size: 10px;
  flex-shrink: 0;
}
.od-before { color: #94a3b8; text-decoration: line-through; word-break: break-all; }
.od-after { color: #b45309; font-weight: 600; word-break: break-all; }
.od-root.compact .od-desc { display: none; }
</style>
