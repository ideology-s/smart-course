<script setup lang="ts">
import { computed, onMounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'
import { getConversations } from '../../api/messages'

const menuItems = [
  { label: '工作台', icon: 'desktop', path: '/teacher/workbench' },
  { label: '课程管理', icon: 'book', path: '/teacher/courses' },
  { label: '班级管理', icon: 'building', path: '/teacher/classes' },
  { label: '学生管理', icon: 'users', path: '/teacher/students' },
  { label: '教学资源', icon: 'folder', path: '/teacher/resources' },
  { label: '任务中心', icon: 'clipboard', path: '/teacher/tasks' },
  { label: '题库组卷', icon: 'exam', path: '/teacher/exams' },
  { label: '知识图谱', icon: 'nodes', path: '/teacher/knowledge-graph' },
  { label: '成绩分析', icon: 'chart', path: '/teacher/grades' },
  { label: '互动答疑', icon: 'qa', path: '/teacher/qa' },
  { label: '个人中心', icon: 'profile', path: '/teacher/profile' },
]

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const displayName = computed(() => userStore.state.user?.realName || userStore.state.user?.username || '老师')
const resolveAssetUrl = (url: string) => {
  if (!url) return ''
  if (/^(https?:|data:|blob:)/.test(url)) return url
  const apiBase = import.meta.env.VITE_API_BASE_URL || ''
  return apiBase ? `${apiBase.replace(/\/$/, '')}${url.startsWith('/') ? url : `/${url}`}` : url
}
const avatarUrl = computed(() => resolveAssetUrl(userStore.state.user?.avatarUrl || ''))
const fallbackAvatarUrl = computed(() => `https://api.dicebear.com/7.x/notionists/svg?seed=${userStore.state.user?.username || 'default'}`)
const headerAvatarUrl = computed(() => avatarUrl.value || fallbackAvatarUrl.value)
const unreadMessageCount = ref(0)

const loadMessageBadge = async () => {
  try {
    const response = await getConversations()
    unreadMessageCount.value = (response.data || []).reduce((total, item) => total + Number(item.unreadCount || 0), 0)
  } catch {
    unreadMessageCount.value = 0
  }
}

onMounted(() => {
  void userStore.fetchUser()
  void loadMessageBadge()
})

watch(() => route.path, () => {
  isUserMenuOpen.value = false
  void loadMessageBadge()
})
const activeMenu = computed(() => {
  return menuItems.find((item) => route.path === item.path || route.path.startsWith(`${item.path}/`))?.label ?? '工作台'
})
const isUserMenuOpen = ref(false)
const isSidebarCollapsed = ref(false)
const toastMessage = ref('')
let toastTimer: number | undefined

const showToast = (message: string) => {
  toastMessage.value = message
  window.clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => {
    toastMessage.value = ''
  }, 1600)
}

provide('showTeacherToast', showToast)

const selectMenu = (item: (typeof menuItems)[number]) => {
  if (route.path !== item.path) {
    router.push(item.path)
  }
}

const handleGoProfile = () => {
  isUserMenuOpen.value = false
  router.push('/teacher/profile')
}

const handleGoMessages = () => {
  router.push('/teacher/messages')
}

const handleLogout = () => {
  isUserMenuOpen.value = false
  userStore.logout()
}

const toggleUserMenu = () => {
  isUserMenuOpen.value = !isUserMenuOpen.value
}

const toggleSidebar = () => {
  isSidebarCollapsed.value = !isSidebarCollapsed.value
}
</script>

<template>
  <main class="teacher-admin-layout">
    <aside class="teacher-sidebar" :class="{ collapsed: isSidebarCollapsed }">
      <div class="sidebar-header">
        <a class="brand" href="/teacher" aria-label="文枢">
          <span class="brand-mark">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M7 7.5c1.4-2.1 3.8-1.7 5 .1 1.2-1.8 3.6-2.2 5-.1 1.6 2.3-.1 5.2-5 8.5-4.9-3.3-6.6-6.2-5-8.5Z" />
            </svg>
          </span>
          <span class="brand-text">文枢</span>
        </a>
        
        <button class="collapse-toggle" type="button" @click="toggleSidebar">
          <svg viewBox="0 0 24 24" :class="{ 'is-flipped': isSidebarCollapsed }">
            <path d="M4 6h16M4 12h10M4 18h16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
          </svg>
        </button>
      </div>

      <nav class="side-nav" aria-label="教师端导航">
        <button
          v-for="item in menuItems"
          :key="item.label"
          type="button"
          class="menu-item"
          :class="{ active: activeMenu === item.label }"
          :title="isSidebarCollapsed ? item.label : ''" 
          @click="selectMenu(item)"
        >
          <span class="menu-item-content">
            <span class="menu-icon" aria-hidden="true">
              <svg v-if="item.icon === 'desktop'" viewBox="0 0 24 24">
                <rect x="4" y="5" width="16" height="11" rx="2" />
                <path d="M9 20h6M12 16v4" />
              </svg>
              <svg v-else-if="item.icon === 'book'" viewBox="0 0 24 24">
                <path d="M5 5.5A2.5 2.5 0 0 1 7.5 3H19v16H7.5A2.5 2.5 0 0 0 5 21.5Z" />
                <path d="M5 5.5A2.5 2.5 0 0 1 7.5 8H19" />
              </svg>
              <svg v-else-if="item.icon === 'building'" viewBox="0 0 24 24">
                <path d="M5 21V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v16" />
                <path d="M9 7h4M9 11h4M9 15h4M3 21h18" />
              </svg>
              <svg v-else-if="item.icon === 'users'" viewBox="0 0 24 24">
                <path d="M16 21v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2" />
                <circle cx="9.5" cy="7" r="4" />
                <path d="M22 21v-2a4 4 0 0 0-3-3.87" />
                <path d="M16 3.13a4 4 0 0 1 0 7.75" />
              </svg>
              <svg v-else-if="item.icon === 'folder'" viewBox="0 0 24 24">
                <path d="M4 6.5A2.5 2.5 0 0 1 6.5 4H10l2 2h5.5A2.5 2.5 0 0 1 20 8.5v9A2.5 2.5 0 0 1 17.5 20h-11A2.5 2.5 0 0 1 4 17.5Z" />
              </svg>
              <svg v-else-if="item.icon === 'clipboard'" viewBox="0 0 24 24">
                <rect x="5" y="4" width="14" height="16" rx="2" />
                <path d="M9 4a3 3 0 0 1 6 0" />
                <path d="M9 12h6" />
                <path d="M9 16h4" />
              </svg>
              <svg v-else-if="item.icon === 'exam'" viewBox="0 0 24 24">
                <path d="M6 4h12v16H6z" />
                <path d="M9 8h6M9 12h6M9 16h3" />
                <path d="m15 16 1 1 2-2" />
              </svg>
              <svg v-else-if="item.icon === 'nodes'" viewBox="0 0 24 24">
                <circle cx="6" cy="7" r="3" />
                <circle cx="18" cy="7" r="3" />
                <circle cx="12" cy="18" r="3" />
                <path d="m8.5 9.2 2 5.5M15.5 9.2l-2 5.5M9 7h6" />
              </svg>
              <svg v-else-if="item.icon === 'qa'" viewBox="0 0 24 24">
                <path d="M5 6.5A3.5 3.5 0 0 1 8.5 3h7A3.5 3.5 0 0 1 19 6.5v4a3.5 3.5 0 0 1-3.5 3.5H11l-4 4v-4.2A3.5 3.5 0 0 1 5 10.5Z" />
                <path d="M9 7h6M9 10.5h4" />
              </svg>
              <svg v-else-if="item.icon === 'profile'" viewBox="0 0 24 24">
                <circle cx="12" cy="8" r="4" />
                <path d="M4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1" />
              </svg>
              <svg v-else-if="item.icon === 'chat'" viewBox="0 0 24 24">
                <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
              </svg>
              <svg v-else viewBox="0 0 24 24">
                <path d="M4 19V5" />
                <path d="M4 19h16" />
                <path d="m7 15 3-3 3 2 5-7" />
              </svg>
            </span>
            <span class="menu-label">{{ item.label }}</span>
          </span>
        </button>
      </nav>
    </aside>

    <section class="workspace-shell">
      <header class="teacher-topbar">
        <div class="topbar-actions">
          <button class="topbar-action message-action" type="button" @click="handleGoMessages">
            <span>消息</span>
            <span v-if="unreadMessageCount > 0" class="message-badge">{{ unreadMessageCount > 99 ? '99+' : unreadMessageCount }}</span>
          </button>

          <div class="user-menu-wrapper">
            <button class="user-entry" type="button" @click="toggleUserMenu">
              <span class="avatar" aria-hidden="true"><img :src="headerAvatarUrl" alt="" /></span>
              <span>Hi，{{ displayName }}</span>
              <svg class="chevron" :class="{ open: isUserMenuOpen }" viewBox="0 0 24 24" aria-hidden="true">
                <path d="m7 10 5 5 5-5" />
              </svg>
            </button>

            <Transition name="fade-down">
              <div v-if="isUserMenuOpen" class="user-dropdown">
                <button type="button" @click="handleGoProfile">个人中心</button>
                <button type="button" @click="handleLogout">退出登录</button>
              </div>
            </Transition>
          </div>
        </div>
      </header>

      <Transition name="toast-fade">
        <div v-if="toastMessage" class="toast">
          <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2">
            <circle cx="12" cy="12" r="10"></circle>
            <path d="M12 8v4M12 16h.01"></path>
          </svg>
          {{ toastMessage }}
        </div>
      </Transition>

      <div class="workspace-body" aria-label="主内容区">
        <router-view />
      </div>
    </section>
  </main>
</template>

<style scoped>
.teacher-admin-layout {
  width: 100vw;
  height: 100vh;
  display: flex;
  overflow: hidden;
  background: #f7f9fa;
  color: #2f3a43;
  font-family: Inter, "PingFang SC", "Microsoft YaHei", Arial, sans-serif;
}

/* --- 侧边栏及头部样式 --- */
.teacher-sidebar {
  width: 200px;
  height: 100vh;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  background: #ffffff;
  border-right: 1px solid #eef0f2;
  transition: width 0.3s cubic-bezier(0.2, 0, 0, 1);
  overflow: hidden;
  z-index: 10;
}

.teacher-sidebar.collapsed {
  width: 64px;
}

.sidebar-header {
  height: 56px; /* 统一高度 56px */
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px 0 20px;
  white-space: nowrap;
  overflow: hidden;
  border-bottom: 1px solid transparent; /* 预留边框位置避免跳动 */
}

.collapsed .sidebar-header {
  justify-content: center;
  padding: 0;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  color: #2f3a43;
  text-decoration: none;
}

.collapsed .brand {
  display: none;
}

.brand-mark {
  width: 24px;
  height: 24px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 6px;
  background: #67c8b8;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.45);
}

.brand-mark svg {
  width: 16px;
  height: 16px;
  fill: white;
}

.brand-text {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.collapse-toggle {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: none;
  background: transparent;
  color: #95a0aa;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.2s ease;
}

.collapse-toggle:hover {
  background: #f3f4f6;
  color: #45b9aa;
}

.collapse-toggle svg {
  width: 20px;
  height: 20px;
  transition: transform 0.3s ease;
}

.collapse-toggle svg.is-flipped {
  transform: rotate(180deg);
}

/* --- 导航菜单样式 --- */
.side-nav {
  padding: 12px 0;
  flex: 1;
  overflow-y: auto;
  overflow-x: hidden;
}

.side-nav::-webkit-scrollbar {
  width: 4px;
}
.side-nav::-webkit-scrollbar-thumb {
  background: #eef0f2;
  border-radius: 4px;
}

.menu-item {
  position: relative;
  width: 100%;
  height: 48px;
  display: flex;
  align-items: center;
  padding: 0 20px;
  border: 0;
  background: transparent;
  color: #5f6872;
  cursor: pointer;
  font: inherit;
  font-size: 14px;
  text-align: left;
  white-space: nowrap;
  transition: all 0.2s ease;
}

.menu-item-content {
  display: flex;
  align-items: center;
  gap: 12px;
  transition: transform 0.2s cubic-bezier(0.2, 0, 0, 1);
}

.collapsed .menu-item {
  padding: 0;
  justify-content: center;
}

/* 细腻的交互：hover 时整体内容向右微微偏移 */
.menu-item:hover .menu-item-content {
  transform: translateX(4px);
}
.collapsed .menu-item:hover .menu-item-content {
  transform: none; /* 收起状态不偏移 */
}

.menu-item:hover {
  color: #45b9aa;
  background: #f8fbfb;
}

.menu-item.active {
  background: #f0f9f8;
  color: #3fb8aa;
  font-weight: 600;
}

.menu-item.active .menu-item-content {
  transform: translateX(4px);
}
.collapsed .menu-item.active .menu-item-content {
  transform: none;
}

.menu-item.active::after {
  content: "";
  position: absolute;
  right: 0;
  top: 10px;
  width: 4px;
  height: 28px;
  border-radius: 999px 0 0 999px;
  background: #45b9aa;
}

.menu-icon {
  color: #95a0aa;
  display: flex;
  align-items: center;
  transition: color 0.2s ease;
}

.menu-item.active .menu-icon,
.menu-item:hover .menu-icon {
  color: #45b9aa;
}

.menu-icon svg {
  width: 18px;
  height: 18px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.collapsed .menu-label {
  display: none;
}

/* --- 右侧工作区及顶部导航栏 --- */
.workspace-shell {
  position: relative;
  min-width: 0;
  flex: 1;
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f7f9fa;
}

.workspace-body {
  flex: 1;
  min-height: 0;
  overflow-x: hidden;
  overflow-y: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
  background: #f5f7f8;
}
.workspace-body::-webkit-scrollbar {
  display: none;
}

.teacher-topbar {
  height: 56px; /* 提升高度，显得更加大气 */
  flex: 0 0 56px;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding: 0 24px;
  background: #ffffff;
  border-bottom: 1px solid #eef0f2;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.02); /* 增加极弱的底阴影增强立体感 */
  z-index: 5;
}

.topbar-actions {
  display: flex;
  align-items: center;
  gap: 28px; /* 增加按钮间距 */
  color: #5f6872;
  font-size: 13px; /* 稍微调大字号 */
}

.user-menu-wrapper {
  position: relative;
}

.topbar-action,
.user-entry {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition: all 0.2s ease;
}

.topbar-action:hover,
.user-entry:hover {
  color: #45b9aa;
}

.topbar-action:active {
  transform: scale(0.96); /* 点击时的微缩放反馈 */
}

.chevron {
  width: 14px;
  height: 14px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
  color: #a2aab3;
  transition: transform 0.3s cubic-bezier(0.2, 0, 0, 1);
}

.chevron.open {
  transform: rotate(180deg);
}

.user-entry {
  height: 36px; /* 增加点击区域高度 */
  padding: 0 8px 0 4px;
  border-radius: 999px;
}

.user-entry:hover {
  background: #f4f6f8;
}

.avatar {
  width: 26px; /* 头像稍微放大一点 */
  height: 26px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  border-radius: 999px;
  background: #e7f2fb;
  border: 1px solid #eef0f2;
}

.avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

/* 下拉菜单样式优化 */
.user-dropdown {
  position: absolute;
  top: 44px;
  right: 0;
  z-index: 20;
  width: 120px;
  padding: 6px;
  border: 1px solid #eef0f2;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(32, 42, 52, 0.08);
  transform-origin: top right;
}

.user-dropdown button {
  width: 100%;
  height: 34px;
  padding: 0 12px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #4f5963;
  font-size: 13px;
  text-align: left;
  white-space: nowrap;
  cursor: pointer;
  transition: all 0.2s ease;
}

.user-dropdown button:hover {
  background: #f0f9f8;
  color: #45b9aa;
}

/* 下拉菜单动画 */
.fade-down-enter-active,
.fade-down-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}
.fade-down-enter-from,
.fade-down-leave-to {
  opacity: 0;
  transform: translateY(-8px) scale(0.98);
}

/* --- 修复的 Toast 样式 --- */
.toast {
  position: absolute;
  top: 76px; /* 位于 Topbar 下方 */
  left: 50%;
  transform: translateX(-50%);
  z-index: 3000;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 20px;
  background: #45b9aa;
  border: none;
  border-radius: 8px;
  color: #ffffff;
  font-size: 14px;
  font-weight: 500;
  box-shadow: 0 4px 16px rgba(69, 185, 170, 0.3);
}

.toast svg {
  color: #ffffff;
}

/* Toast 动画 */
.toast-fade-enter-active,
.toast-fade-leave-active {
  transition: all 0.3s cubic-bezier(0.2, 0, 0, 1);
}

.toast-fade-enter-from,
.toast-fade-leave-to {
  opacity: 0;
  transform: translate(-50%, -16px);
}
</style>

