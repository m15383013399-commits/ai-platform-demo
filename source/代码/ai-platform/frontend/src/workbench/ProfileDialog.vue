<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { authState, hasPerm } from '../store/auth'
import { clone } from '../skillsPoc/model.js'
import ProfileFields from './ProfileFields.vue'
import { readProfile, saveProfile } from './storage.js'

const props = defineProps({ username: String, source: Object })
const emit = defineEmits(['close', 'saved'])
const form = ref(clone(props.source.profile))
const editable = computed(() => hasPerm('agent:edit'))
function save() {
  if (!editable.value || authState.user?.username !== props.username) return
  try {
    const current = readProfile(localStorage, props.username, location.origin, props.source.agentId)
    saveProfile(localStorage, { ...props.source, rows: current.rows }, form.value)
    emit('saved')
    ElMessage.success('已保存智能体配置')
  } catch (err) {
    ElMessage.error(err.message)
  }
}
</script>

<template>
  <el-dialog :model-value="true" title="配置智能体" width="min(520px, 94vw)" align-center destroy-on-close
    :close-on-click-modal="false" @close="emit('close')">
    <el-form label-position="top" :disabled="!editable" @submit.prevent="save">
      <ProfileFields v-model="form" :rows="source.rows" />
    </el-form>
    <template #footer>
      <el-button @click="emit('close')">取消</el-button>
      <el-button type="primary" v-if="editable" @click="save">保存配置</el-button>
    </template>
  </el-dialog>
</template>
