<script setup>
import { computed } from 'vue'
import { ArrowRight, Box, Close, Connection, Delete, Edit, Plus, Right } from '@element-plus/icons-vue'
import { propertyTypes } from './ontologyProperties'

const props = defineProps({
  object: Object, relation: Object, types: Array, relations: Array,
  editable: Boolean, version: String, count: Number,
})
defineEmits(['close', 'edit', 'add-property', 'edit-property', 'delete-property', 'add-relation', 'select-object', 'select-relation', 'instances'])
const item = computed(() => props.object || props.relation)
const adjacent = computed(() => props.relations.filter(r => r.srcTypeId === props.object?.id || r.dstTypeId === props.object?.id))
const endpoints = computed(() => [props.relation?.srcTypeId, props.relation?.dstTypeId].map(id => props.types.find(t => t.id === id)))
const byId = computed(() => new Map(props.types.map(t => [t.id, t])))
</script>

<template>
  <div v-if="item" class="definition">
    <header>
      <span class="kind"><el-icon><Box v-if="object" /><Connection v-else /></el-icon>{{ object ? '对象类型' : '关系类型' }}</span>
      <span v-if="version || !editable" class="readonly">{{ version }} 只读</span>
      <el-button class="close" text :icon="Close" aria-label="关闭类型详情" @click="$emit('close')" />
    </header>
    <div class="title">
      <i class="dot" :style="{ background: object?.color || '#0891b2' }"></i>
      <h2>{{ item.name }}</h2>
      <el-button v-if="editable" link type="primary" :icon="Edit" @click="$emit('edit')">编辑</el-button>
    </div>
    <div class="code">{{ item.code }}</div>
    <p class="meaning">{{ item.description || (object ? '暂未填写业务定义' : '暂未填写业务含义') }}</p>
    <slot />
    <template v-if="object">
      <section>
        <div class="section-head">
          <h3>属性定义 <small>{{ object.properties?.length || 0 }}</small></h3>
          <el-button v-if="editable" size="small" type="primary" link :icon="Plus" @click="$emit('add-property')">新增属性</el-button>
        </div>
        <div v-if="!object.properties?.length" class="empty">{{ editable ? '可先定义业务属性，稍后再接入数据。' : '暂无属性定义' }}</div>
        <div v-for="p in object.properties" :key="p.code" class="property">
          <button type="button" class="property-info" :disabled="!editable" :aria-label="editable ? '编辑属性 ' + p.name : p.name" @click="$emit('edit-property', p)">
            <div class="line">
              <strong>{{ p.name }}</strong>
            </div>
            <div class="meta">{{ [p.code, propertyTypes[p.dataType], p.unit, p.source === 'DERIVED' ? '派生' : '原生', p.identity ? '身份标识' : '', p.required && !p.identity ? '必填' : ''].filter(Boolean).join(' · ') }}</div>
            <div v-if="p.description" class="note">{{ p.description }}</div>
            <slot name="property" :property="p">
              <div v-if="p.source === 'DERIVED'" class="pending">待绑定函数，未计算</div>
            </slot>
          </button>
          <div v-if="editable" class="tools">
            <el-button size="small" text :icon="Edit" :aria-label="'修改' + p.name" @click="$emit('edit-property', p)" />
            <el-button size="small" text :icon="Delete" :aria-label="'删除' + p.name" @click="$emit('delete-property', p)" />
          </div>
        </div>
      </section>
      <section>
        <div class="section-head">
          <h3>关联关系 <small>{{ adjacent.length }}</small></h3>
          <el-button v-if="editable" size="small" type="primary" link :icon="Plus" @click="$emit('add-relation')">新增关系</el-button>
        </div>
        <div v-if="!adjacent.length" class="empty">暂无关联关系</div>
        <div v-for="r in adjacent" :key="r.id" class="adjacent">
          <button type="button" class="rel-link" @click="$emit('select-relation', r.id)">
            {{ r.name }} <el-icon><ArrowRight /></el-icon>
          </button>
          <div class="ends">
            <button v-for="(id, index) in [r.srcTypeId, r.dstTypeId]" :key="index" type="button" :disabled="id === object.id"
              @click="$emit('select-object', id)">{{ byId.get(id)?.name }}</button>
            <el-icon><Right /></el-icon>
          </div>
        </div>
      </section>
    </template>
    <section v-else>
      <div class="section-head"><h3>关系方向</h3></div>
      <template v-for="(t, i) in endpoints" :key="i">
        <button v-if="t" type="button" class="endpoint" @click="$emit('select-object', t.id)">
          <span>{{ i ? '目标类型' : '源类型' }}</span>
          <i class="dot" :style="{background: t.color}"></i>{{ t.name }}
          <el-icon><ArrowRight /></el-icon>
        </button>
        <div v-if="!i" class="direction">↓　{{ relation.name }}</div>
      </template>
    </section>
    <section v-if="!version && count">
      <button type="button" class="rel-link" @click="$emit('instances')">
        查看 {{ count }} {{ object ? '个实例' : '条实例关系' }} <el-icon><ArrowRight /></el-icon>
      </button>
    </section>
  </div>
</template>

<style scoped>
.definition { color: #1e293b; font-size: 13px; line-height: 1.5; overflow-wrap: anywhere; }
header, .kind, .title, .section-head, .line, .tools, .rel-link, .ends, .endpoint { display: flex; align-items: center; gap: 7px; }
header { margin: -5px -5px 12px 0; }
.kind { color: #345aca; font-size: 12px; font-weight: 600; }
.kind .el-icon { font-size: 15px; }
.close { padding: 6px; margin-left: auto; }
.dot { width: 10px; height: 10px; border-radius: 50%; flex: none; }
h2, h3 { color: #0f172a; line-height: 1.4; font-size: 17px; margin: 0; }
h2 { flex: 1; }
h3 { font-size: 14px; font-weight: 600; }
small { font-size: 12px; color: #52627a; margin-left: 4px; }
.code, .meta, .note, .empty, .readonly, .pending { font-size: 12px; color: #596980; margin-top: 3px; }
.code { margin-left: 17px; }
.meaning, .note { white-space: pre-wrap; }
.meaning { margin: 12px 0 0; line-height: 1.65; color: #475569; }
.empty { margin: 12px 0; }
.pending { color: #985204; }
section { border-top: 1px solid #e8ecf3; margin-top: 16px; padding-top: 14px; }
.section-head, .rel-link { justify-content: space-between; }
.section-head { margin-bottom: 6px; }
.property { display: flex; align-items: flex-start; padding: 9px 0; }
.property + .property, .adjacent + .adjacent { border-top: 1px solid #eff2f7; }
button:not(.el-button) { border: 0; font: inherit; background: none; padding: 0; color: inherit; text-align: left; }
button:not(:disabled) { cursor: pointer; }
button:not(.el-button):not(:disabled):hover, .rel-link:hover, .ends button:not(:disabled) { color: #215cd2; }
.property-info { flex: 1; min-width: 0; }
.line { flex-wrap: wrap; }
.line strong { font-weight: 600; }
.identity { padding: 0 5px; font-size: 11px; color: #204fbc; background: #eef4ff; border-radius: 4px; }
.required { font-size: 11px; color: #b33431; }
.tools { gap: 0; }
.tools .el-button { color: #63738a; margin: 0; padding: 5px; font-size: 13px; }
.tools .el-button:hover { color: #215cd2; }
.tools .el-button:last-child:hover { color: #ba3030; }
.adjacent { padding: 8px 0; }
.rel-link, .endpoint { width: 100%; font-weight: 500; }
.ends { margin-top: 4px; font-size: 12px; color: #475569; }
.ends .el-icon { order: 1; flex: none; }
.ends button:nth-child(2) { order: 2; }
button.endpoint { background: #f5f8fc; border-radius: 8px; padding: 12px 10px; }
.endpoint span { color: #52627a; font-size: 12px; margin-right: 8px; flex: none; }
.endpoint .el-icon { margin-left: auto; }
.direction { color: #52627a; padding: 10px 0 10px 28px; }
</style>
