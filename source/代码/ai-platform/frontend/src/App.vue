<script setup>
import { ref, computed, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getHealth } from './api/ontology'
import { changePassword } from './api/auth'
import { authState, doLogout, hasPerm } from './store/auth'

const route = useRoute()
const router = useRouter()

const menus = [
  { path: '/overview', name: '概览', icon: 'DataBoard', perm: 'overview:view' },
  { path: '/ontology', name: '本体管理', icon: 'Share', perm: 'ontology:view' },
  { path: '/knowledge', name: '知识库', icon: 'Collection', tag: 'M1', perm: 'knowledge:view' },
  { path: '/agent/skills/poc', name: '技能库', icon: 'Reading', perm: 'agent:view' },
  { path: '/agent', name: '智能体', icon: 'ChatDotRound', tag: 'M2', perm: 'agent:view' },
  { path: '/tool', name: '工具', icon: 'Tools', tag: 'M3', perm: 'tool:view' },
  { path: '/workflow', name: '工作流', icon: 'Connection', tag: 'M4', perm: 'workflow:view' },
  { path: '/observe', name: '运行追踪', icon: 'View', tag: 'M5', perm: 'observe:view' },
  { path: '/eval', name: '效果评测', icon: 'TrendCharts', tag: 'M5', perm: 'eval:view' },
  { path: '/prompt', name: '提示词', icon: 'MagicStick', tag: 'M10', perm: 'prompt:view' },
]

const sysMenus = [
  { path: '/system/orgs', name: '组织管理', icon: 'OfficeBuilding', perm: 'system:org' },
  { path: '/system/users', name: '用户管理', icon: 'User', perm: 'system:user' },
  { path: '/system/roles', name: '角色权限', icon: 'Key', perm: 'system:role' },
  { path: '/system/ai', name: '模型配置', icon: 'Cpu', perm: 'system:ai' },
]

const visibleMenus = computed(() => menus.filter((m) => hasPerm(m.perm)))
const visibleSys = computed(() => sysMenus.filter((m) => hasPerm(m.perm)))
const isPublic = computed(() => !!route.meta.public)

const infra = ref({ mysql: false, neo4j: false, redis: false })

// 侧边菜单收缩 / 展开（记住上次状态）
const SIDEBAR_KEY = 'ai_sidebar_collapsed'
const collapsed = ref(false)
try {
  collapsed.value = localStorage.getItem(SIDEBAR_KEY) === '1'
} catch (e) {
  // 忽略存储不可用
}
function toggleCollapse() {
  collapsed.value = !collapsed.value
  try {
    localStorage.setItem(SIDEBAR_KEY, collapsed.value ? '1' : '0')
  } catch (e) {
    // 忽略存储不可用
  }
}

const pwdDlg = ref({ visible: false, saving: false, oldPassword: '', newPassword: '', confirm: '' })

onMounted(async () => {
  if (isPublic.value) return
  try {
    infra.value = await getHealth()
  } catch (e) {
    // 忽略，状态点保持灰色
  }
})

async function onUserCmd(cmd) {
  if (cmd === 'logout') {
    await doLogout()
    clearTabs()
    router.replace('/login')
    return
  }
  if (cmd === 'password') {
    pwdDlg.value = { visible: true, saving: false, oldPassword: '', newPassword: '', confirm: '' }
  }
}

async function submitPassword() {
  const f = pwdDlg.value
  if (!f.oldPassword || !f.newPassword) {
    ElMessage.warning('请填写原密码和新密码')
    return
  }
  if (f.newPassword.length < 6) {
    ElMessage.warning('新密码至少 6 位')
    return
  }
  if (f.newPassword !== f.confirm) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  f.saving = true
  try {
    await changePassword({ oldPassword: f.oldPassword, newPassword: f.newPassword })
    ElMessage.success('密码已修改')
    f.visible = false
  } finally {
    f.saving = false
  }
}

// ===== 页面书签（打开的菜单保留在上方，可点击切换 / 关闭 / 拖动排序 / 收起展开 / 菜单配置 / 页面缓存）=====
const HOME_PATH = '/overview'
const TABS_KEY = 'ai_tabs_v1'
const TABS_COLLAPSED_KEY = 'ai_tabs_collapsed'
const MENU_PREFS_KEY = 'ai_menu_prefs_v1'
// 路由 path → 视图组件名（与各 views/*.vue 的 defineOptions({ name }) 一致，供 keep-alive include 匹配）
const ROUTE_COMP = {
  '/overview': 'Overview',
  '/ontology': 'OntologyPoc',
  '/ontology/domains': 'Ontology',
  '/knowledge': 'Knowledge',
  '/agent': 'Agent',
  '/agent/workbench': 'AgentWorkbench',
  '/agent/skills/poc': 'SkillsPoc',
  '/tool': 'Tool',
  '/workflow': 'Workflow',
  '/observe': 'Trace',
  '/eval': 'Eval',
  '/prompt': 'Prompt',
  '/system/orgs': 'SystemOrg',
  '/system/users': 'SystemUser',
  '/system/roles': 'SystemRole',
  '/system/ai': 'SystemAi',
}
const MENU_MAP = {
  '/agent/workbench': { name: '智能体工作台', icon: 'Monitor', perm: 'agent:view' },
  '/ontology/domains': { name: '其他本体域', icon: 'Share', perm: 'ontology:view' },
}
for (const m of [...menus, ...sysMenus]) MENU_MAP[m.path] = m

// ----- 菜单配置（固定书签 / 页面缓存，预留后续扩展字段）-----
const menuPrefs = ref({})
function loadMenuPrefs() {
  try {
    const raw = JSON.parse(localStorage.getItem(MENU_PREFS_KEY) || '{}')
    menuPrefs.value = raw && typeof raw === 'object' && !Array.isArray(raw) ? raw : {}
  } catch (e) {
    menuPrefs.value = {}
  }
}
loadMenuPrefs()

function defaultPref(path) {
  // 概览固定置顶；工作流（画布编辑页）默认开启页面缓存，其余默认不缓存
  return { pinned: path === HOME_PATH, cache: path === '/workflow' }
}

function prefOf(path) {
  const saved = menuPrefs.value[path] ?? (path === '/ontology' ? menuPrefs.value['/ontology/poc'] : null)
  const d = defaultPref(path)
  return {
    pinned: saved && saved.pinned !== undefined ? !!saved.pinned : d.pinned,
    cache: saved && saved.cache !== undefined ? !!saved.cache : d.cache,
  }
}

function saveMenuPrefs(next) {
  menuPrefs.value = next
  try {
    localStorage.setItem(MENU_PREFS_KEY, JSON.stringify(next))
  } catch (e) {
    // 忽略存储不可用
  }
  // 书签的固定状态跟随配置刷新
  for (const t of tabs.value) t.pinned = prefOf(t.path).pinned
}

const menuCfg = ref({ visible: false, draft: {} })
const configGroups = computed(() =>
  [
    { title: '业务菜单', items: visibleMenus.value },
    { title: '系统管理', items: visibleSys.value },
  ].filter((g) => g.items.length)
)

function openMenuConfig() {
  const draft = {}
  for (const g of configGroups.value) {
    for (const m of g.items) draft[m.path] = { ...prefOf(m.path) }
  }
  menuCfg.value = { visible: true, draft }
}

function resetMenuConfigDraft() {
  const draft = {}
  for (const g of configGroups.value) {
    for (const m of g.items) draft[m.path] = defaultPref(m.path)
  }
  menuCfg.value.draft = draft
}

function saveMenuConfig() {
  const next = { ...(menuPrefs.value || {}) }
  for (const path of Object.keys(menuCfg.value.draft || {})) {
    next[path] = { ...menuCfg.value.draft[path] }
  }
  saveMenuPrefs(next)
  menuCfg.value.visible = false
  ElMessage.success('菜单配置已保存')
}

// 开启缓存的书签对应组件名 → keep-alive include（关闭书签 / 关闭缓存后自动释放缓存）
const cachedNames = computed(() => {
  const names = new Set()
  for (const t of tabs.value) {
    if (prefOf(t.path).cache && ROUTE_COMP[t.path]) names.add(ROUTE_COMP[t.path])
  }
  return [...names]
})

const tabs = ref([])
let tabsUser = ''

function makeTab(path) {
  const m = MENU_MAP[path]
  return m
    ? { path, title: m.name, icon: m.icon || '', pinned: prefOf(path).pinned }
    : { path, title: route.meta?.title || path, icon: '', pinned: prefOf(path).pinned }
}

function tabAllowed(path) {
  const m = MENU_MAP[path]
  return !(m && m.perm && !hasPerm(m.perm))
}

function loadTabs() {
  try {
    const raw = JSON.parse(localStorage.getItem(TABS_KEY) || 'null')
    if (!raw || raw.user !== (authState.user?.username || '') || !Array.isArray(raw.paths)) return
    const seen = new Set()
    for (const oldPath of raw.paths) {
      const p = oldPath === '/ontology/poc' ? '/ontology' : oldPath
      if (typeof p !== 'string' || seen.has(p) || !tabAllowed(p)) continue
      seen.add(p)
      tabs.value.push(makeTab(p))
    }
  } catch (e) {
    // 忽略存储不可用 / 格式异常
  }
}

function saveTabs() {
  try {
    localStorage.setItem(
      TABS_KEY,
      JSON.stringify({ user: authState.user?.username || '', paths: tabs.value.map((t) => t.path) })
    )
  } catch (e) {
    // 忽略存储不可用
  }
}

function clearTabs() {
  tabs.value = []
  tabsUser = ''
  try {
    localStorage.removeItem(TABS_KEY)
  } catch (e) {
    // 忽略存储不可用
  }
}

function ensureTabsUser() {
  const u = authState.user?.username || ''
  if (u === tabsUser) return
  tabsUser = u
  tabs.value = []
  if (u) loadTabs()
}

function addTab(path) {
  if (!path || path === '/login' || !tabAllowed(path)) return
  if (tabs.value.some((t) => t.path === path)) return
  tabs.value.push(makeTab(path))
  saveTabs()
}

function scrollActiveTab() {
  const el = tabScrollRef.value?.querySelector('.tab-item.active')
  if (el && typeof el.scrollIntoView === 'function') {
    el.scrollIntoView({ inline: 'nearest', block: 'nearest' })
  }
}

const tabScrollRef = ref(null)

// ----- 书签栏收起 / 展开（记住上次状态）-----
const tabsCollapsed = ref(false)
try {
  tabsCollapsed.value = localStorage.getItem(TABS_COLLAPSED_KEY) === '1'
} catch (e) {
  // 忽略存储不可用
}

function toggleTabsCollapsed() {
  tabsCollapsed.value = !tabsCollapsed.value
  try {
    localStorage.setItem(TABS_COLLAPSED_KEY, tabsCollapsed.value ? '1' : '0')
  } catch (e) {
    // 忽略存储不可用
  }
  if (!tabsCollapsed.value) nextTick(scrollActiveTab)
}

// 收起时仅保留当前页书签，展开恢复全部
const visibleTabs = computed(() =>
  tabsCollapsed.value ? tabs.value.filter((t) => t.path === route.path) : tabs.value
)

// ----- 书签拖动排序（HTML5 drag & drop）-----
const dragPath = ref('')
const dragOver = ref({ path: '', side: '' })
let dragEndAt = 0

function onTabDragStart(e, t) {
  if (tabsCollapsed.value) {
    e.preventDefault()
    return
  }
  dragPath.value = t.path
  if (e.dataTransfer) {
    e.dataTransfer.effectAllowed = 'move'
    e.dataTransfer.setData('text/plain', t.path)
  }
}

function onTabDragOver(e, t) {
  if (tabsCollapsed.value || !dragPath.value || dragPath.value === t.path) return
  e.preventDefault()
  if (e.dataTransfer) e.dataTransfer.dropEffect = 'move'
  const rect = e.currentTarget.getBoundingClientRect()
  const side = e.clientX < rect.left + rect.width / 2 ? 'before' : 'after'
  if (dragOver.value.path !== t.path || dragOver.value.side !== side) {
    dragOver.value = { path: t.path, side }
  }
}

function resetTabDrag() {
  dragPath.value = ''
  dragOver.value = { path: '', side: '' }
}

function onTabDrop(e, t) {
  e.preventDefault()
  const fromPath = dragPath.value
  if (!fromPath || fromPath === t.path) {
    resetTabDrag()
    return
  }
  const rect = e.currentTarget.getBoundingClientRect()
  const side = e.clientX < rect.left + rect.width / 2 ? 'before' : 'after'
  const from = tabs.value.findIndex((x) => x.path === fromPath)
  if (from < 0) {
    resetTabDrag()
    return
  }
  const list = [...tabs.value]
  const [moved] = list.splice(from, 1)
  const targetIdx = list.findIndex((x) => x.path === t.path)
  if (targetIdx >= 0) list.splice(side === 'after' ? targetIdx + 1 : targetIdx, 0, moved)
  tabs.value = list
  saveTabs()
  resetTabDrag()
  dragEndAt = Date.now()
}

function onTabDragEnd() {
  resetTabDrag()
  dragEndAt = Date.now()
}

function openTab(path) {
  // 拖拽排序松手后浏览器可能补发 click，忽略
  if (Date.now() - dragEndAt < 200) return
  if (route.path !== path) router.push(tabs.value.find(t => t.path === path)?.target || path)
}

function closeTab(path) {
  const idx = tabs.value.findIndex((t) => t.path === path)
  if (idx < 0) return
  if (tabs.value[idx].pinned || tabs.value.length <= 1) return
  tabs.value.splice(idx, 1)
  saveTabs()
  if (route.path === path) {
    const next = tabs.value[idx] || tabs.value[idx - 1]
    if (next) router.push(next.target || next.path)
  }
}

function closeOtherTabs(path) {
  const keep = tabs.value.filter((t) => t.pinned || t.path === path)
  tabs.value = keep.length ? keep : tabs.value.filter((t) => t.path === path)
  saveTabs()
  if (!tabs.value.some((t) => t.path === route.path)) {
    const target = tabs.value.find((t) => t.path === path) || tabs.value[0]
    if (target) router.push(target.target || target.path)
  }
}

function closeAllTabs() {
  const pinned = tabs.value.filter((t) => t.pinned)
  tabs.value = pinned.length ? pinned : tabs.value.filter((t) => t.path === route.path)
  saveTabs()
  if (tabs.value.length && !tabs.value.some((t) => t.path === route.path)) {
    router.push(tabs.value[0].target || tabs.value[0].path)
  }
}

const closableCount = computed(() => tabs.value.filter((t) => !t.pinned).length)

function onTabsCmd(cmd) {
  if (cmd === 'others') closeOtherTabs(route.path)
  else if (cmd === 'all') closeAllTabs()
}

function onTabWheel(e) {
  const el = tabScrollRef.value
  if (!el || Math.abs(e.deltaY) <= Math.abs(e.deltaX)) return
  if (el.scrollWidth <= el.clientWidth) return
  el.scrollLeft += e.deltaY
  e.preventDefault()
}

// 右键菜单
const tabMenu = ref({ visible: false, x: 0, y: 0, path: '' })

function openTabMenu(e, tab) {
  tabMenu.value = {
    visible: true,
    path: tab.path,
    x: Math.min(e.clientX, window.innerWidth - 160),
    y: Math.min(e.clientY, window.innerHeight - 132),
  }
}

function closeTabMenu() {
  if (tabMenu.value.visible) tabMenu.value.visible = false
}

const tabMenuTab = computed(() => tabs.value.find((t) => t.path === tabMenu.value.path) || null)
const menuCanClose = computed(
  () => !!tabMenuTab.value && !tabMenuTab.value.pinned && tabs.value.length > 1
)
const menuHasOthers = computed(() =>
  tabs.value.some((t) => t.path !== tabMenu.value.path && !t.pinned)
)

function onWinDown(e) {
  if (e.button !== 2) closeTabMenu()
}

onMounted(() => {
  window.addEventListener('mousedown', onWinDown)
  window.addEventListener('resize', closeTabMenu)
  window.addEventListener('keydown', onWinKey)
})

onBeforeUnmount(() => {
  window.removeEventListener('mousedown', onWinDown)
  window.removeEventListener('resize', closeTabMenu)
  window.removeEventListener('keydown', onWinKey)
})

function onWinKey(e) {
  if (e.key === 'Escape') closeTabMenu()
}

watch(
  () => route.fullPath,
  () => {
    const p = route.path
    closeTabMenu()
    // 初始导航未完成（/ 重定向）或登录页：不记书签
    if (route.meta?.public || p === '/' || !route.name || !authState.user) return
    ensureTabsUser()
    addTab(p)
    if (p === '/agent/workbench') {
      const tab = tabs.value.find(t => t.path === p)
      if (tab) tab.target = route.fullPath
    }
    nextTick(scrollActiveTab)
  },
  { immediate: true }
)

const avatarText = computed(() => {
  const n = authState.user?.realName || authState.user?.username || '?'
  return n.slice(0, 1).toUpperCase()
})
</script>

<template>
  <router-view v-if="isPublic" />

  <div v-else class="app-shell">
    <aside class="sidebar" :class="{ collapsed }">
      <div class="brand">
        <div class="brand-logo">AI</div>
        <div class="brand-text">
          <div class="brand-name">AI Platform</div>
          <div class="brand-sub">本体 · 知识库 · 智能体</div>
        </div>
      </div>
      <nav class="nav">
        <el-tooltip
          v-for="m in visibleMenus"
          :key="m.path"
          :content="m.name"
          placement="right"
          :disabled="!collapsed"
          :show-after="120"
        >
          <router-link :to="m.path" class="nav-item" active-class="active"
            :class="{ active: (m.path === '/agent' && route.path === '/agent/workbench') || (m.path === '/ontology' && route.path === '/ontology/domains') }">
            <el-icon><component :is="m.icon" /></el-icon>
            <span class="nav-label">{{ m.name }}</span>
            <span v-if="m.tag" class="nav-tag">{{ m.tag }}</span>
          </router-link>
        </el-tooltip>

        <div v-if="visibleSys.length" class="nav-group-title">{{ collapsed ? '' : '系统管理' }}</div>
        <el-tooltip
          v-for="m in visibleSys"
          :key="m.path"
          :content="m.name"
          placement="right"
          :disabled="!collapsed"
          :show-after="120"
        >
          <router-link :to="m.path" class="nav-item" active-class="active">
            <el-icon><component :is="m.icon" /></el-icon>
            <span class="nav-label">{{ m.name }}</span>
          </router-link>
        </el-tooltip>
      </nav>
      <div class="sidebar-footer" :class="{ compact: collapsed }">
        <span class="infra-item" title="MySQL">
          <span class="infra-dot" :class="{ on: infra.mysql }"></span>
          <span v-if="!collapsed">MySQL</span>
        </span>
        <span class="infra-item" title="Neo4j">
          <span class="infra-dot" :class="{ on: infra.neo4j }"></span>
          <span v-if="!collapsed">Neo4j</span>
        </span>
        <span class="infra-item" title="Redis">
          <span class="infra-dot" :class="{ on: infra.redis }"></span>
          <span v-if="!collapsed">Redis</span>
        </span>
      </div>
    </aside>
    <div class="main">
      <header class="topbar">
        <div class="topbar-left">
          <button
            class="collapse-btn"
            :title="collapsed ? '展开菜单' : '收起菜单'"
            @click="toggleCollapse"
          >
            <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
          </button>
          <div class="page-title">{{ route.meta.title }}</div>
        </div>
        <div class="topbar-right">
          <el-dropdown trigger="click" @command="onUserCmd">
            <span class="user-chip">
              <span class="user-avatar">{{ avatarText }}</span>
              <span class="user-name">{{ authState.user?.realName || authState.user?.username }}</span>
              <span class="user-role">{{ (authState.user?.roleNames || []).join(' / ') }}</span>
              <el-icon><ArrowDown /></el-icon>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>
                  {{ authState.user?.orgName || '未分配组织' }} · {{ authState.user?.username }}
                </el-dropdown-item>
                <el-dropdown-item divided command="password">修改密码</el-dropdown-item>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>
      <div class="tabbar" :class="{ collapsed: tabsCollapsed }">
        <div ref="tabScrollRef" class="tab-scroll" @wheel="onTabWheel">
          <div
            v-for="t in visibleTabs"
            :key="t.path"
            class="tab-item"
            :class="{
              active: t.path === route.path,
              pinned: t.pinned,
              dragging: dragPath === t.path,
              'drag-before': dragOver.path === t.path && dragOver.side === 'before',
              'drag-after': dragOver.path === t.path && dragOver.side === 'after',
            }"
            :data-tab-path="t.path"
            :title="t.title + '（点击切换 / 拖动排序 / 右键菜单）'"
            :draggable="!tabsCollapsed"
            @click="openTab(t.path)"
            @mousedown.middle.prevent="closeTab(t.path)"
            @contextmenu.prevent="openTabMenu($event, t)"
            @dragstart="onTabDragStart($event, t)"
            @dragover="onTabDragOver($event, t)"
            @drop="onTabDrop($event, t)"
            @dragend="onTabDragEnd"
          >
            <el-icon v-if="t.icon" class="tab-icon"><component :is="t.icon" /></el-icon>
            <span class="tab-label">{{ t.title }}</span>
            <span
              v-if="!t.pinned && tabs.length > 1 && !tabsCollapsed"
              class="tab-close"
              title="关闭"
              @click.stop="closeTab(t.path)"
            >
              <el-icon><Close /></el-icon>
            </span>
          </div>
        </div>
        <div class="tabbar-actions">
          <el-tooltip content="菜单配置（固定书签 / 页面缓存）" placement="bottom" :show-after="300">
            <button class="tab-act-btn" @click="openMenuConfig">
              <el-icon><Setting /></el-icon>
            </button>
          </el-tooltip>
          <el-dropdown trigger="click" @command="onTabsCmd">
            <button class="tab-act-btn" title="书签操作">
              <el-icon><MoreFilled /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="others" :disabled="closableCount === 0 || tabs.length <= 1">
                  关闭其它标签
                </el-dropdown-item>
                <el-dropdown-item command="all" :disabled="closableCount === 0">
                  关闭全部标签
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-tooltip :content="tabsCollapsed ? '展开书签栏' : '收起书签栏'" placement="bottom" :show-after="300">
            <button class="tab-act-btn" :class="{ on: tabsCollapsed }" @click="toggleTabsCollapsed">
              <el-icon><ArrowDown v-if="tabsCollapsed" /><ArrowUp v-else /></el-icon>
            </button>
          </el-tooltip>
        </div>
      </div>
      <main class="content">
        <router-view v-slot="{ Component, route: cur }">
          <keep-alive :include="cachedNames">
            <component :is="Component" :key="cur.fullPath" />
          </keep-alive>
        </router-view>
      </main>
    </div>

    <div
      v-if="tabMenu.visible"
      class="tab-ctx"
      :style="{ left: tabMenu.x + 'px', top: tabMenu.y + 'px' }"
      @mousedown.stop
      @contextmenu.prevent
    >
      <div
        class="tab-ctx-item"
        :class="{ disabled: !menuCanClose }"
        @click="menuCanClose && (closeTab(tabMenu.path), closeTabMenu())"
      >
        关闭当前
      </div>
      <div
        class="tab-ctx-item"
        :class="{ disabled: !menuHasOthers }"
        @click="menuHasOthers && (closeOtherTabs(tabMenu.path), closeTabMenu())"
      >
        关闭其它
      </div>
      <div class="tab-ctx-sep"></div>
      <div
        class="tab-ctx-item"
        :class="{ disabled: closableCount === 0 }"
        @click="closableCount > 0 && (closeAllTabs(), closeTabMenu())"
      >
        关闭全部
      </div>
    </div>

    <el-dialog v-model="pwdDlg.visible" title="修改密码" width="420px">
      <el-form label-width="80px">
        <el-form-item label="原密码">
          <el-input v-model="pwdDlg.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="pwdDlg.newPassword" type="password" show-password placeholder="6~32 位" />
        </el-form-item>
        <el-form-item label="确认密码">
          <el-input v-model="pwdDlg.confirm" type="password" show-password @keyup.enter="submitPassword" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdDlg.visible = false">取消</el-button>
        <el-button type="primary" :loading="pwdDlg.saving" @click="submitPassword">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="menuCfg.visible" title="菜单配置" width="620px">
      <div class="menu-cfg-tip">
        配置各菜单的<strong>固定书签</strong>与<strong>页面缓存</strong>（预留扩展项，后续可在此增加显示 / 排序等设置）。固定书签不可关闭，仅可在此取消固定；开启页面缓存的页面在切换书签时保留筛选、滚动与未保存的编辑内容，关闭对应书签或取消缓存后释放缓存。配置保存在本机浏览器。
      </div>
      <div class="menu-cfg">
        <div class="menu-cfg-head">
          <span>菜单</span>
          <span>固定书签</span>
          <span>页面缓存</span>
        </div>
        <template v-for="g in configGroups" :key="g.title">
          <div class="menu-cfg-group">{{ g.title }}</div>
          <div v-for="m in g.items" :key="m.path" class="menu-cfg-row">
            <div class="menu-cfg-name">
              <el-icon class="menu-cfg-icon"><component :is="m.icon" /></el-icon>
              <span class="menu-cfg-title">{{ m.name }}</span>
              <span class="menu-cfg-path">{{ m.path }}</span>
            </div>
            <el-switch v-model="menuCfg.draft[m.path].pinned" size="small" />
            <el-switch v-model="menuCfg.draft[m.path].cache" size="small" />
          </div>
        </template>
      </div>
      <template #footer>
        <div class="menu-cfg-foot">
          <el-button @click="resetMenuConfigDraft">恢复默认</el-button>
          <div class="menu-cfg-foot-right">
            <el-button @click="menuCfg.visible = false">取消</el-button>
            <el-button type="primary" @click="saveMenuConfig">保存</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>
