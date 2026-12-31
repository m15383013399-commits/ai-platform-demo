import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authState, fetchMe, clearAuth, hasPerm } from '../store/auth'

const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/Login.vue'),
    meta: { title: '登录', public: true },
  },
  {
    path: '/',
    redirect: '/overview',
  },
  {
    path: '/overview',
    name: 'overview',
    component: () => import('../views/Overview.vue'),
    meta: { title: '概览', perm: 'overview:view' },
  },
  {
    path: '/ontology/poc',
    name: 'ontology-poc',
    redirect: '/ontology',
  },
  {
    path: '/ontology',
    name: 'ontology',
    component: () => import('../views/OntologyPoc.vue'),
    meta: { title: '本体管理', perm: 'ontology:view' },
  },
  {
    path: '/ontology/domains',
    name: 'ontology-domains',
    component: () => import('../views/Ontology.vue'),
    meta: { title: '其他本体域', perm: 'ontology:view' },
  },
  {
    path: '/knowledge',
    name: 'knowledge',
    component: () => import('../views/Knowledge.vue'),
    meta: { title: '知识库', perm: 'knowledge:view' },
  },
  {
    path: '/agent',
    name: 'agent',
    component: () => import('../views/Agent.vue'),
    meta: { title: '智能体', perm: 'agent:view' },
  },
  {
    path: '/agent/workbench',
    name: 'agent-workbench',
    props: route => ({ agentId: route.query.agent || '' }),
    component: () => import('../views/AgentWorkbench.vue'),
    meta: { title: '智能体工作台', perm: 'agent:view' },
  },
  {
    path: '/agent/skills/poc',
    name: 'skills-poc',
    component: () => import('../views/SkillsPoc.vue'),
    meta: { title: '技能库', perm: 'agent:view' },
  },
  {
    path: '/tool',
    name: 'tool',
    component: () => import('../views/Tool.vue'),
    meta: { title: '工具', perm: 'tool:view' },
  },
  {
    path: '/workflow',
    name: 'workflow',
    component: () => import('../views/Workflow.vue'),
    meta: { title: '工作流', perm: 'workflow:view' },
  },
  {
    path: '/observe',
    name: 'observe',
    component: () => import('../views/Trace.vue'),
    meta: { title: '运行追踪', perm: 'observe:view' },
  },
  {
    path: '/eval',
    name: 'eval',
    component: () => import('../views/Eval.vue'),
    meta: { title: '效果评测', perm: 'eval:view' },
  },
  {
    path: '/prompt',
    name: 'prompt',
    component: () => import('../views/Prompt.vue'),
    meta: { title: '提示词', perm: 'prompt:view' },
  },
  {
    path: '/system/orgs',
    name: 'system-orgs',
    component: () => import('../views/SystemOrg.vue'),
    meta: { title: '组织管理', perm: 'system:org' },
  },
  {
    path: '/system/users',
    name: 'system-users',
    component: () => import('../views/SystemUser.vue'),
    meta: { title: '用户管理', perm: 'system:user' },
  },
  {
    path: '/system/roles',
    name: 'system-roles',
    component: () => import('../views/SystemRole.vue'),
    meta: { title: '角色权限', perm: 'system:role' },
  },
  {
    path: '/system/ai',
    name: 'system-ai',
    component: () => import('../views/SystemAi.vue'),
    meta: { title: '模型配置', perm: 'system:ai' },
  },
]

const router = createRouter({
  // 与 vite base 一致（/ai-platform/），路由路径仍写 /login、/overview 即可
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
})

router.beforeEach(async (to) => {
  if (to.meta.public) {
    if (to.path === '/login' && authState.token && authState.user) {
      return '/overview'
    }
    return true
  }
  if (!authState.token) {
    return { path: '/login', query: to.fullPath && to.fullPath !== '/' ? { redirect: to.fullPath } : {} }
  }
  if (!authState.user) {
    try {
      await fetchMe()
    } catch (e) {
      clearAuth()
      return '/login'
    }
  }
  if (to.meta.perm && !hasPerm(to.meta.perm)) {
    ElMessage.warning('没有访问该页面的权限')
    return '/overview'
  }
  return true
})

export default router
