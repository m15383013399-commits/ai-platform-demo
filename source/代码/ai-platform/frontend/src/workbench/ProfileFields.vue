<script setup>
import { computed } from 'vue'
import { bindingInfo } from './storage.js'

const props = defineProps({ rows: Array })
const form = defineModel({ required: true })
const options = computed(() => props.rows.filter(row => row.versions.length).map(row => ({
  code: row.code, name: row.versions.at(-1).data.name, versions: [...row.versions].reverse(), disabled: row.disabled,
})))
const bound = code => form.value.skills.find(item => item.code === code)
const invalid = computed(() => form.value.skills.map(ref => bindingInfo(props.rows, ref)).filter(item => item.issue))
function toggle(row, checked) {
  form.value.skills = form.value.skills.filter(item => item.code !== row.code)
  if (checked) form.value.skills.push({ code: row.code, version: row.versions[0].version })
}
</script>

<template>
  <el-form-item label="智能体名称" required><el-input placeholder="例如，采购核查助手" v-model="form.name" maxlength="32" /></el-form-item>
  <el-form-item label="角色与职责" required><el-input v-model="form.role" type="textarea" :rows="2" maxlength="240" /></el-form-item>
  <el-form-item label="本体域">
    <el-select v-model="form.domain" clearable value-on-clear="" placeholder="选择本体域">
      <el-option label="采购管理" value="procurement" />
    </el-select>
  </el-form-item>
  <b>绑定技能</b>　<span>已选 {{ form.skills.length }} 项，可多选已发布版本</span>
  <div class="options">
    <div v-for="row in options" :key="row.code" class="skill">
      <el-checkbox :model-value="!!bound(row.code)" :disabled="row.disabled" @change="toggle(row, $event)">
        {{ row.name }} {{ row.disabled ? '· 已停用' : '' }}
      </el-checkbox>
      <el-select v-if="bound(row.code)" v-model="bound(row.code).version" :aria-label="row.name + '版本'" :disabled="row.disabled" size="small" style="width:96px">
        <el-option v-for="v in row.versions" :key="v.version" :label="'v' + v.version" :value="v.version" />
      </el-select>
    </div>
    <div v-if="!options.length">暂无已发布技能，请先到技能库发布。</div>
    <div v-for="row in invalid" :key="row.code" class="skill">
      {{ row.name }} · {{ row.issue }} <el-button link type="danger" @click="toggle(row, false)">移除绑定</el-button>
    </div>
  </div>
  <small>方案核查使用「穿透式监管检查」，付款时序与共同规律使用「自主探索分析」。</small>
</template>

<style scoped>
.options { margin:8px 0; max-height:180px; overflow:auto; border-block:1px solid var(--line); padding:5px 0; }
.skill { display:flex; gap:8px; align-items:center; justify-content:space-between; min-height:36px; }
.skill .el-checkbox { min-width:0; margin:0; height:auto; }
.skill :deep(.el-checkbox__label) { white-space:normal; overflow-wrap:anywhere; }
small { font-size:12px; color:var(--ink-500); }
</style>
