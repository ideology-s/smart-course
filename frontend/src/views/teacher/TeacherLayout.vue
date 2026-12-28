<script setup lang="ts">
import { computed, onMounted, provide, ref, watch } from 'vue'
import { teaching, semesters, semesterClasses, refreshTeaching, selectScope } from '../../stores/teaching'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'
import { getConversations } from '../../api/messages'

const menuItems = [
  { label: '工作台', icon: 'desktop', path: '/teacher/workbench' },
  { label: '课程建设', icon: 'book', path: '/teacher/courses' },
  { label: '班级管理', icon: 'building', path: '/teacher/classes' },
  { label: '学生管理', icon: 'users', path: '/teacher/students' },
  { label: '教学资源', icon: 'folder', path: '/teacher/resources' },
  { label: '任务中心', icon: 'clipboard', path: '/teacher/tasks' },
  { label: '题库组卷', icon: 'exam', path: '/teacher/exams' },
  { label: '知识图谱', icon: 'nodes', path: '/teacher/knowledge-graph' },
  { label: '视频学习', icon: 'chart', path: '/teacher/video-study' },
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
const unreadMessageCount = ref(0)

const loadMessageBadge = async () => {
  try {
    const response = await getConversations()
    unreadMessageCount.value = (response.data || []).reduce((total, item) => total + Number(item.unreadCount || 0), 0)
  } catch {
    unreadMessageCount.value = 0
  }
}

const ready = ref(false)
const failed = ref(false)
const coursePage = computed(() => route.path.startsWith('/teacher/courses') || route.path === '/teacher/knowledge-graph')
async function setupScope() {
  failed.value = false
  try {
    const user = await userStore.fetchUser()
    if (!user) { await router.replace('/login'); return }
    await refreshTeaching(user.id)
    applyGradeScope()
    ready.value = true
  } catch { failed.value = true }
}
function applyGradeScope() {
  const id = Number(route.query.classId)
  if (!['/teacher/grades','/teacher/video-study'].includes(route.path) || !id || !userStore.state.user) return
  const target = teaching.classes.find(c=>c.id===id)
  if (target) selectScope(userStore.state.user.id, target.semester, target.id)
}
async function switchScope(semester: string, id: number | null) {
  const user = userStore.state.user
  if (!user) return
  if (route.path === '/teacher/grades') await router.replace({path:route.path,query:{tab:route.query.tab}})
  if (route.path.endsWith('/submissions')) void router.replace('/teacher/tasks')
  selectScope(user.id, semester || '', id || null)
}
onMounted(() => {
  void setupScope()
  void loadMessageBadge()
})

watch(() => route.path, () => {
  applyGradeScope()
  isUserMenuOpen.value = false
  void loadMessageBadge()
})
const activeMenu = computed(() => {
  return menuItems.find((item) => route.path === item.path || route.path.startsWith(`${item.path}/`))?.label
})
const isUserMenuOpen = ref(false)
const isSidebarCollapsed = ref(window.matchMedia?.('(max-width: 960px)')?.matches ?? false)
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
          <img :src="'/favicon.svg'" width="28" height="28" alt="" />
          <span class="brand-text">文枢</span>
        </a>
        
        <button class="collapse-toggle" type="button" :aria-label="isSidebarCollapsed ? '展开导航' : '收起导航'"
          :aria-expanded="!isSidebarCollapsed" @click="toggleSidebar">
          <svg viewBox="0 0 24 24" :class="{ 'is-flipped': isSidebarCollapsed }">
            <path d="M4 6h16M4 12h10M4 18h16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
          </svg>
        </button>
      </div>

      <nav class="sidebar-nav" aria-label="教师端导航">
        <button
          v-for="item in menuItems"
          :key="item.label"
          type="button"
          class="nav-item"
          :class="{ 'is-active': activeMenu === item.label }"
          :aria-current="activeMenu === item.label ? 'page' : undefined"
          :aria-label="item.label"
          :title="isSidebarCollapsed ? item.label : ''" 
          @click="selectMenu(item)"
        >
          <span class="nav-item-content">
            <span class="nav-icon" aria-hidden="true">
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
            <span class="nav-label">{{ item.label }}</span>
          </span>
        </button>
      </nav>
    </aside>

    <section class="workspace-shell">
      <header class="teacher-topbar">
        <div v-if="ready" class="scope-bar" :class="{ 'course-only': coursePage }">
          <strong>{{ teaching.course?.courseName }}</strong>
          <template v-if="!coursePage">
            <el-select aria-label="当前学期" :model-value="teaching.semester" placeholder="全部学期" style="width:170px" @change="switchScope($event,null)">
              <el-option label="全部学期" value="" />
              <el-option v-for="s in semesters" :key="s" :label="s" :value="s"/>
            </el-select>
            <el-select aria-label="当前教学班" :model-value="teaching.classId ?? 0" style="width:260px" @change="switchScope(teaching.semester,$event)">
              <el-option label="全部教学班" :value="0"/>
              <el-option v-for="c in semesterClasses" :key="c.id" :label="teaching.semester ? c.className : c.className + ' · ' + c.semester" :value="c.id"/>
            </el-select>
          </template>
        </div>
        <div class="topbar-actions">
          <button class="topbar-action message-action" type="button" @click="handleGoMessages">
            <span>消息</span>
            <span v-if="unreadMessageCount > 0" class="message-badge">{{ unreadMessageCount > 99 ? '99+' : unreadMessageCount }}</span>
          </button>

          <div class="user-menu-wrapper" @keydown.esc="isUserMenuOpen = false">
            <button class="user-entry" type="button" :aria-expanded="isUserMenuOpen" @click="toggleUserMenu">
              <span class="avatar" aria-hidden="true"><img v-if="avatarUrl" :src="avatarUrl" alt="" /><span v-else>{{ displayName.slice(0, 1) }}</span></span>
              <span>{{ displayName }}</span>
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
        <router-view v-if="ready" :key="coursePage ? route.path : route.path + teaching.semester + teaching.classId" />
        <el-result v-else-if="failed" icon="warning" title="无法读取课程与教学班"><template #extra><el-button @click="setupScope">重试</el-button></template></el-result>
        <el-skeleton v-else :rows="6" animated />
      </div>
    </section>
  </main>
</template>

<style scoped src="../navigation.css">@media (max-width: 960px) {
  .teacher-topbar { padding: 0 14px; gap: 10px }
  .scope-bar, .topbar-actions { gap: 8px }
  .workspace-body > :deep(.sc-page) { padding: 16px }
}
@media (max-width: 720px) {
  .teacher-topbar { flex-wrap: wrap-reverse; flex-basis: auto; height: auto; padding: 10px }
  .scope-bar { flex: 1 1 100% }
  .scope-bar .el-select { flex: 1; min-width: 0; max-width: none }
}
</style>
<style scoped>
.scope-bar { min-width:0;display:flex;align-items:center;gap:12px;margin-right:auto;color:#54666b;font-size:14px; }
.scope-bar strong { color:#1f3339; font-size:16px;margin-right:12px }
@media(max-width:1100px){.scope-bar:not(.course-only) strong{display:none}.scope-bar .el-select{max-width:180px}}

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

.nav-icon svg {
  width: 18px;
  height: 18px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
}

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
  background: #f5f7f8;
}
.workspace-body > :deep(.sc-page) {padding: 24px 28px 28px;}
@media (max-height: 780px), (max-width: 1180px) {
  .workspace-body > :deep(.sc-page.list-page) { padding: 12px 16px; }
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
  font-size: 14px;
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
  color: #077466;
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
  width: 32px;
  height: 32px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  border-radius: 999px;
  background: #e1f3ef;
  color: #096c61;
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
  color: #077466;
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
  background: #077466;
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
@media (max-width: 960px) {
  .teacher-topbar { padding: 0 14px; gap: 10px }
  .scope-bar, .topbar-actions { gap: 8px }
  .workspace-body > :deep(.sc-page) { padding: 16px }
}
@media (max-width: 720px) {
  .teacher-topbar { flex-wrap: wrap-reverse; flex-basis: auto; height: auto; padding: 10px }
  .scope-bar { flex: 1 1 100% }
  .scope-bar .el-select { flex: 1; min-width: 0; max-width: none }
}
</style>

