<script setup>
defineOptions({ name: 'AgentWorkbench' })
import { authState } from '../store/auth'
import Workspace from '../workbench/Workspace.vue'

defineProps({ agentId: String })
</script>

<template>
  <Workspace v-if="authState.user?.username" :key="authState.user.username" :username="authState.user.username" :agent-id="agentId" />
</template>
