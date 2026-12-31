<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { doLogin } from '../store/auth'

const route = useRoute()
const router = useRouter()

const form = ref({ username: '', password: '' })
const loading = ref(false)

async function submit() {
  if (!form.value.username || !form.value.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await doLogin({ username: form.value.username.trim(), password: form.value.password })
    const redirect = route.query.redirect
    router.replace(typeof redirect === 'string' && redirect.startsWith('/') ? redirect : '/overview')
  } catch (e) {
    // 错误提示已由 http 拦截器处理
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-left">
      <div class="login-brand">
        <div class="brand-logo big">AI</div>
        <div>
          <div class="login-brand-name">AI Platform</div>
          <div class="login-brand-sub">自研 · 一点点累积升级</div>
        </div>
      </div>
      <div class="login-slogan">
        <div class="login-slogan-title">本体 · 知识库 · 智能体 · 工具</div>
        <div class="login-slogan-desc">
          MySQL 存元模型，Neo4j 存图，Redis 做缓存；<br />
          从本体管理起步，一层一层往上长。
        </div>
      </div>
      <div class="login-points">
        <div class="point"><span>01</span>组织 / 用户 / 角色 / 权限点（RBAC）</div>
        <div class="point"><span>02</span>数据权限：全部 / 本组织及下级 / 本组织 / 仅自己</div>
        <div class="point"><span>03</span>接口级权限校验，前端菜单与按钮同步受控</div>
      </div>
    </div>

    <div class="login-right">
      <div class="login-card">
        <div class="login-title">登录</div>
        <div class="login-sub">使用平台账号进入控制台</div>
        <el-form @submit.prevent="submit">
          <el-form-item>
            <el-input v-model="form.username" size="large" placeholder="用户名" prefix-icon="User" />
          </el-form-item>
          <el-form-item>
            <el-input
              v-model="form.password"
              size="large"
              type="password"
              show-password
              placeholder="密码"
              prefix-icon="Lock"
              @keyup.enter="submit"
            />
          </el-form-item>
          <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="submit">
            登 录
          </el-button>
        </el-form>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  display: flex;
  height: 100%;
  background: #f4f6fb;
}

.login-left {
  width: 46%;
  min-width: 380px;
  padding: 48px 56px;
  background: linear-gradient(160deg, #0b1220 0%, #14264d 55%, #1d3a7a 100%);
  color: #e2e8f0;
  display: flex;
  flex-direction: column;
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.brand-logo.big {
  width: 44px;
  height: 44px;
  font-size: 18px;
}

.login-brand-name {
  font-size: 20px;
  font-weight: 700;
  color: #fff;
}

.login-brand-sub {
  font-size: 12px;
  color: #94a3b8;
  margin-top: 2px;
}

.login-slogan {
  margin-top: auto;
}

.login-slogan-title {
  font-size: 30px;
  font-weight: 700;
  color: #fff;
  line-height: 1.3;
}

.login-slogan-desc {
  margin-top: 14px;
  font-size: 14px;
  line-height: 1.9;
  color: #a9b8d4;
}

.login-points {
  margin-top: 36px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.point {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: #cbd5e1;
}

.point span {
  font-size: 11px;
  font-weight: 700;
  color: #60a5fa;
  background: rgba(96, 165, 250, 0.14);
  padding: 2px 7px;
  border-radius: 6px;
}

.login-right {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px;
}

.login-card {
  width: 400px;
  max-width: 100%;
  background: #fff;
  border: 1px solid #e8ecf3;
  border-radius: 16px;
  padding: 32px 30px 26px;
  box-shadow: 0 12px 40px rgba(15, 23, 42, 0.08);
}

.login-title {
  font-size: 22px;
  font-weight: 700;
  color: #0f172a;
}

.login-sub {
  font-size: 13px;
  color: #64748b;
  margin: 6px 0 22px;
}

.login-btn {
  width: 100%;
  margin-top: 4px;
}
</style>
