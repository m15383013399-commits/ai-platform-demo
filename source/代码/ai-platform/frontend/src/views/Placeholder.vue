<script setup>
import { useRoute } from 'vue-router'

const route = useRoute()
</script>

<template>
  <div class="placeholder">
    <div class="card ph-card">
      <div class="ph-badge">{{ route.meta.module }}</div>
      <div class="ph-title">{{ route.meta.title }} · 规划中</div>
      <div class="ph-desc">{{ route.meta.desc }}</div>
      <div class="ph-hint">
        先把本体管理跑稳，再按路线图一步步把这块接上。当前可先体验 <router-link to="/ontology">本体管理</router-link>。
      </div>
    </div>
  </div>
</template>

<style scoped>
.placeholder {
  display: flex;
  justify-content: center;
  padding-top: 60px;
}

.ph-card {
  width: 520px;
  text-align: center;
  padding: 40px 32px;
}

.ph-badge {
  display: inline-block;
  font-size: 12px;
  font-weight: 600;
  color: #3b82f6;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  padding: 3px 12px;
  border-radius: 999px;
}

.ph-title {
  margin-top: 16px;
  font-size: 20px;
  font-weight: 700;
  color: #0f172a;
}

.ph-desc {
  margin-top: 10px;
  font-size: 14px;
  color: #475569;
  line-height: 1.7;
}

.ph-hint {
  margin-top: 22px;
  font-size: 13px;
  color: #94a3b8;
}

.ph-hint a {
  color: #3b82f6;
  text-decoration: none;
}
</style>
