<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUserStore } from '../../stores/user'
import { getWeeklyOverview } from '../../api/student'
import { getNotifications, type Notification } from '../../api/notifications'
import { getConversations, type Conversation } from '../../api/messages'
import { getStudentQaMeetings, type QaMeeting } from '../../api/qa'
import {
  Bell,
  Calendar,
  CaretBottom,
  ChatDotRound,
  Document,
  Files,
  HomeFilled,
  MagicStick,
  Notebook,
  Reading,
  Setting,
  SwitchButton,
  TrendCharts,
} from '@element-plus/icons-vue'

import JoinClassForm from '../../components/student/JoinClassForm.vue'
import { currentClass, refreshStudentClasses, resetStudentClass, selectStudentClass, studentScope } from '../../stores/studentClass'

const router = useRouter()
const route = useRoute()
const joinDialog = ref(false)

async function changeClass(id: number) {
  for (const parent of ['/student/courses', '/student/tasks', '/student/qa']) {
    if (route.path.startsWith(parent + '/') && await router.replace(parent)) return
  }
  selectStudentClass(id)
}

const userStore = useUserStore()

const user = computed(() => userStore.state.user)
const profile = computed(() => (user.value?.profile || {}) as Record<string, unknown>)
const studentNo = computed(() => String(profile.value.studentNo || user.value?.username || '未绑定学号'))
const school = computed(() => String(profile.value.school || '未填写学院'))
const grade = computed(() => String(profile.value.grade || profile.value.title || ''))
const displayName = computed(() => user.value?.realName || user.value?.username || '同学')
const avatarSrc = computed(() => user.value?.avatarUrl || '')

function handleUserCommand(command: string) {
  if (command === 'settings') {
    router.push('/student/settings')
    return
  }
  if (command === 'logout') {
    resetStudentClass()
    userStore.logout()
  }
}

onMounted(async () => {
  if (!await userStore.fetchUser()) {
    await router.replace('/login')
    return
  }
  await refreshStudentClasses()
})

watch(() => user.value?.id, (id, previous) => {
  if (previous && previous !== id) resetStudentClass()
})

// ================= 本周学习概览数据 =================
const weeklyStudyHours = ref(0)
const weeklyStudySeconds = ref(0)
const continuousStudyDays = ref(0)
const studyDaysThisWeek = ref(0)
const weeklyReady = ref(false)

async function fetchWeeklyOverview() {
  try {
    const id = studentScope.classId
    weeklyReady.value = false
    weeklyStudyHours.value = continuousStudyDays.value = studyDaysThisWeek.value = 0
    if (!id) return
    const res = await getWeeklyOverview(id)
    if (studentScope.classId !== id) return
    weeklyStudyHours.value = res.data?.weeklyStudyHours ?? 0
    weeklyStudySeconds.value = res.data?.weeklyStudySeconds ?? 0
    continuousStudyDays.value = res.data?.continuousStudyDays ?? 0
    studyDaysThisWeek.value = res.data?.studyDaysThisWeek ?? 0
    weeklyReady.value = true
  } catch {
    // handled by interceptor
  }
}

// ================= 未读消息数量 =================
const unreadMessageCount = ref(0)
const scheduledMeetingCount = ref(0)

async function loadUnreadMessageCount() {
  try {
    const res = await getConversations()
    const conversations = res.data || []
    unreadMessageCount.value = conversations.reduce((sum: number, c: Conversation) => sum + (c.unreadCount || 0), 0)
  } catch {
    unreadMessageCount.value = 0
  }
}

async function loadScheduledMeetingCount() {
  try {
    const res = await getStudentQaMeetings()
    const meetings = res.data || []
    scheduledMeetingCount.value = meetings.filter((meeting: QaMeeting) => meeting.classId === studentScope.classId && meeting.status === 'SCHEDULED').length
  } catch {
    scheduledMeetingCount.value = 0
  }
}

// 提供给子组件刷新未读数的函数
provide('refreshUnreadCount', loadUnreadMessageCount)

// 定时刷新未读数
let refreshTimer: ReturnType<typeof setInterval> | null = null

watch(() => studentScope.classId, () => {
  fetchWeeklyOverview()
  loadScheduledMeetingCount()
})

onMounted(() => {
  loadNotifications()
  loadUnreadMessageCount()
  loadScheduledMeetingCount()
  window.addEventListener('focus', handleWindowFocus)
  // 每30秒刷新一次未读数
  refreshTimer = setInterval(() => {
    loadUnreadMessageCount()
    loadScheduledMeetingCount()
  }, 30000)
})

onBeforeUnmount(() => {
  if (refreshTimer) {
    clearInterval(refreshTimer)
  }
  window.removeEventListener('focus', handleWindowFocus)
  if (qaBadgeTimer !== null) {
    window.clearInterval(qaBadgeTimer)
    qaBadgeTimer = null
  }
})

const navItems = [
  { path: '/student/home', label: '首页', icon: HomeFilled },
  { path: '/student/courses', label: '我的课程', icon: Reading },
  { path: '/student/tasks', label: '任务中心', icon: Notebook },
  { path: '/student/resources', label: '资源学习', icon: Files },
  { path: '/student/grades', label: '成绩反馈', icon: TrendCharts },
  { path: '/student/reports', label: '学习报告', icon: Document },
  { path: '/student/qa', label: '互动答疑', icon: ChatDotRound, badge: () => scheduledMeetingCount.value },
  { path: '/student/messages', label: '学生私信', icon: Bell, badge: () => unreadMessageCount.value },
  { path: '/student/ai-assistant', label: 'AI 助理', icon: MagicStick },
  { path: '/student/settings', label: '个人设置', icon: Setting },
]

// ================= 消息通知交互逻辑 =================
interface NotificationMsg {
  id: number
  title: string
  content: string
  time: string
  type: 'warning' | 'course' | 'reply'
  isRead: boolean
  detail: string
}

const notifications = ref<NotificationMsg[]>([])
const notificationsLoading = ref(false)

async function loadNotifications() {
  notificationsLoading.value = true
  try {
    const res = await getNotifications()
    notifications.value = (res.data || []).map((n: Notification) => ({
      id: n.id,
      title: n.title,
      content: n.content || '',
      time: formatNotificationTime(n.createdAt),
      type: (n.type === 'TASK_DUE' ? 'warning' : n.type === 'GRADE' ? 'course' : 'reply') as 'warning' | 'course' | 'reply',
      isRead: n.isRead,
      detail: n.content || '',
    }))
  } catch {
    notifications.value = []
  } finally {
    notificationsLoading.value = false
  }
}

function formatNotificationTime(time: string): string {
  if (!time) return ''
  const d = new Date(time)
  const now = new Date()
  const diffMs = now.getTime() - d.getTime()
  const diffMinutes = Math.floor(diffMs / (1000 * 60))
  if (diffMinutes < 1) return '刚刚'
  if (diffMinutes < 60) return `${diffMinutes} 分钟前`
  const diffHours = Math.floor(diffMinutes / 60)
  if (diffHours < 24) return `${diffHours} 小时前`
  const diffDays = Math.floor(diffHours / 24)
  if (diffDays < 2) return '昨天'
  return `${(d.getMonth() + 1).toString().padStart(2, '0')}-${d.getDate().toString().padStart(2, '0')}`
}

// 弹窗状态
const narrowScreen = window.matchMedia?.('(max-width: 960px)')
const isSidebarCollapsed = ref(narrowScreen?.matches ?? false)
function fitSidebar() {
  isSidebarCollapsed.value = narrowScreen?.matches ?? false
}
onMounted(() => narrowScreen?.addEventListener('change', fitSidebar))
onBeforeUnmount(() => narrowScreen?.removeEventListener('change', fitSidebar))
watch(() => route.path, () => {
  if (narrowScreen?.matches) isSidebarCollapsed.value = true
})
let qaBadgeTimer: number | null = null

function toggleSidebar() {
  isSidebarCollapsed.value = !isSidebarCollapsed.value
}

function handleWindowFocus() {
  void refreshStudentClasses()
  loadScheduledMeetingCount()
}

// qaBadgeTimer is handled in the main onMounted/onBeforeUnmount
</script>

<template>
  <div class="wenshu-layout" @keydown.esc="narrowScreen?.matches && (isSidebarCollapsed = true)">
    <button v-if="!isSidebarCollapsed" class="sidebar-backdrop" aria-label="关闭导航" @click="toggleSidebar" />
    <aside class="app-sidebar" :class="{ collapsed: isSidebarCollapsed }">
      <div class="sidebar-header">
        <RouterLink class="brand" to="/student/home" aria-label="返回学生首页">
          <span class="brand-mark">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M7 7.5c1.4-2.1 3.8-1.7 5 .1 1.2-1.8 3.6-2.2 5-.1 1.6 2.3-.1 5.2-5 8.5-4.9-3.3-6.6-6.2-5-8.5Z" />
            </svg>
          </span>
          <span class="brand-text">文枢</span>
        </RouterLink>

        <button class="collapse-toggle" type="button" :aria-label="isSidebarCollapsed ? '展开导航' : '收起导航'"
          :aria-expanded="!isSidebarCollapsed" @click="toggleSidebar">
          <svg viewBox="0 0 24 24" :class="{ 'is-flipped': isSidebarCollapsed }" aria-hidden="true">
            <path d="M4 6h16M4 12h10M4 18h16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
          </svg>
        </button>
      </div>

      <nav class="sidebar-nav" aria-label="学生端导航">
        <RouterLink
          v-for="item in navItems"
          :key="item.path"
          class="nav-item"
          :to="item.path"
          active-class="is-active"
          :aria-label="item.label"
          :title="isSidebarCollapsed ? item.label : ''"
        >
          <span class="nav-item-content">
            <el-icon :size="18" class="nav-icon"><component :is="item.icon" /></el-icon>
            <span class="nav-label">{{ item.label }}</span>
            <span v-if="item.badge && item.badge() > 0" class="nav-badge">{{ item.badge() }}</span>
          </span>
        </RouterLink>
      </nav>

      <footer v-if="currentClass && weeklyReady && studyDaysThisWeek" class="sidebar-footer">
        <div class="weekly-label"><el-icon><Calendar /></el-icon>本周学习</div>
        <div class="weekly-figures">
          <strong v-if="weeklyStudySeconds < 60">{{ weeklyStudySeconds }} 秒</strong>
          <strong v-else-if="weeklyStudySeconds < 3600">{{ Math.floor(weeklyStudySeconds / 60) }} 分钟</strong>
          <strong v-else>{{ weeklyStudyHours }} 小时</strong>
          <span>{{ studyDaysThisWeek }} 天</span>
        </div>
        <div class="weekly-streak" v-if="continuousStudyDays > 1">连续学习 <b>{{ continuousStudyDays }} 天</b></div>
      </footer>
    </aside>

    <section class="workspace-shell">
      <header class="app-header">
        <div v-if="route.name !== 'student-home' || !currentClass || studentScope.classes.length > 1" class="class-switch">

          <el-select v-if="studentScope.classes.length > 1" :model-value="studentScope.classId"
            placeholder="选择学期和教学班" aria-label="学期和教学班" style="width: 290px" @change="changeClass">
            <el-option v-for="item in studentScope.classes" :key="item.id" :value="item.id"
              :label="[item.semester, item.className].filter(Boolean).join(' · ')" />
          </el-select>
          <span v-else-if="currentClass && route.name !== 'student-home'">{{ currentClass.semester }} · {{ currentClass.className }}</span>
          <el-button v-if="route.name !== 'student-home' || !currentClass" text type="primary" :disabled="route.name === 'student-task-quiz'" @click="joinDialog = true">加入教学班</el-button>
        </div>
        <div class="action-area">
          
          <!-- 个人资料区 -->
          <el-dropdown trigger="click" popper-class="profile-dropdown-popper" @command="handleUserCommand">
            <button class="user-profile" type="button" aria-label="打开个人菜单">
              <el-avatar class="profile-avatar" :size="36" :src="avatarSrc" aria-hidden="true">{{ displayName.slice(0, 1) }}</el-avatar>
              <div class="user-info">
                <span class="user-name">{{ displayName }}</span>
              </div>
              <el-icon class="dropdown-icon"><CaretBottom /></el-icon>
            </button>
            <template #dropdown>
              <div class="profile-menu-card">
                <div class="profile-menu-head">
                  <el-avatar class="profile-avatar" :size="44" :src="avatarSrc" aria-hidden="true">{{ displayName.slice(0, 1) }}</el-avatar>
                  <div class="profile-identity">
                    <strong>{{ displayName }}</strong>
                    <span>{{ user?.userType === 'STUDENT' ? '学生端账号' : '用户账号' }}</span>
                  </div>
                </div>
                <div class="profile-menu-info">
                  <div class="info-row">
                    <span>学号</span>
                    <strong>{{ studentNo }}</strong>
                  </div>
                  <div class="info-row">
                    <span>学校</span>
                    <strong>{{ school }}</strong>
                  </div>
                  <div v-if="grade" class="info-row">
                    <span>年级</span>
                    <strong>{{ grade }}</strong>
                  </div>
                </div>
                <el-dropdown-menu>
                  <el-dropdown-item command="settings">
                    <el-icon><Setting /></el-icon>
                    个人设置
                  </el-dropdown-item>
                  <el-dropdown-item divided command="logout">
                    <el-icon><SwitchButton /></el-icon>
                    退出登录
                  </el-dropdown-item>
                </el-dropdown-menu>
              </div>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="app-main">
        <el-skeleton v-if="!studentScope.ready" :rows="6" animated />
        <el-empty v-else-if="studentScope.failed" description="未能获取教学班">
          <el-button @click="refreshStudentClasses()">重新加载</el-button>
        </el-empty>
        <RouterView v-else-if="currentClass || route.path === '/student/settings' || route.path === '/student/messages'"
          :key="String(user?.id) + ':' + studentScope.classId + ':' + route.path" />
        <el-empty v-else-if="!studentScope.classes.length" description="尚未加入教学班">
          <el-button type="primary" @click="joinDialog = true">使用邀请码加入</el-button>
        </el-empty>
        <section v-else class="class-choices">
          <h1>选择教学班</h1>
          <el-table :data="studentScope.classes" @row-click="(item: { id: number }) => changeClass(item.id)">
            <el-table-column prop="semester" label="学期" />
            <el-table-column prop="className" label="教学班" />
            <el-table-column width="110"><template #default="{ row }"><el-button link type="primary" @click.stop="changeClass(row.id)">进入班级</el-button></template></el-table-column>
          </el-table>
        </section>
        <el-dialog v-model="joinDialog" title="加入教学班" width="400px" append-to-body destroy-on-close>
          <JoinClassForm dialog @joined="joinDialog = false" @cancel="joinDialog = false" />
        </el-dialog>
      </main>
    </section>

  </div>
</template>

<style scoped>
:global(body) {
  margin: 0; padding: 0; overflow: hidden;
}

:global(body:has(.wenshu-layout)) {
  --el-color-primary: #3b6cff;
  --el-color-primary-dark-2: #2955d9;
  --el-color-primary-light-3: #6087ff;
  --el-color-primary-light-5: #9db6ff;
  --el-color-primary-light-7: #c4d3ff;
  --el-color-primary-light-8: #d8e2ff;
  --el-color-primary-light-9: #edf3ff;
  --el-table-row-hover-bg-color: #f4f7ff;
  --el-mask-color: rgb(15 28 58 / 42%);
}
.wenshu-layout :deep(:focus-visible) { outline-color: var(--primary-color) }
.wenshu-layout :deep(::selection) { background: #d6e3ff; color: #183367 }
.wenshu-layout :deep(.el-table) {
  --el-table-header-bg-color: #f5f8fe;
  --el-table-row-hover-bg-color: #f3f7ff;
}
.wenshu-layout :deep(.el-table th) { color: #475569 }

.wenshu-layout {
  --primary-color: #3b6cff;
  --primary-hover: #2955d9;
  --ai-purple: #8b5cf6;
  --text-main: #1e293b;
  --text-regular: #475569;
  --text-secondary: #66768b;
  --border-color: #e2e8f0;
  --bg-page: #f4f6f9;
  --bg-white: #ffffff;
  --success-color: #10b981;
  --warning-color: #f97316;
  --danger-color: #f53f3f;
  --card-shadow: 0 4px 16px rgba(0, 0, 0, 0.04);
  --border-radius-lg: 16px;

  width: 100%; height: 100dvh;
  display: flex;
  background-color: var(--bg-page); color: var(--text-main);
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Arial, sans-serif;
  overflow: hidden;
}

/* =========== 侧边栏与右侧工作区 =========== */
.app-sidebar {
  width: 200px;
  height: 100dvh;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  background-color: var(--bg-white);
  border-right: 1px solid #eef0f2;
  transition: width 0.3s cubic-bezier(0.2, 0, 0, 1);
  overflow: hidden;
  z-index: 10;
}

.app-sidebar.collapsed {
  width: 64px;
}

.sidebar-header {
  height: 56px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 16px 0 20px;
  white-space: nowrap;
  overflow: hidden;
  border-bottom: 1px solid transparent;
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
  background: var(--primary-color);
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.42);
}

.brand-mark svg {
  width: 16px;
  height: 16px;
  fill: white;
}

.brand-text {
  color: var(--text-main);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.collapse-toggle {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border: none;
  background: transparent;
  color: #95a0aa;
  border-radius: 6px;
  cursor: pointer;
  transition: all 0.2s ease;
}

.collapse-toggle:hover {
  background: #f3f4f6;
  color: var(--primary-color);
}

.collapse-toggle svg {
  width: 20px;
  height: 20px;
  transition: transform 0.3s ease;
}

.collapse-toggle svg.is-flipped {
  transform: rotate(180deg);
}

.workspace-shell {
  min-width: 0;
  flex: 1;
  height: 100dvh;
  display: flex;
  flex-direction: column;
  background: #f5f7f8;
}

/* 顶部搜索与控制区 */
.app-header {
  height: 56px;
  flex: 0 0 56px;
  display: flex;
  align-items: center;
  padding: 0 24px;
  background-color: var(--bg-white);
  border-bottom: 1px solid #eef0f2;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.02);
  box-sizing: border-box;
  z-index: 5;
}
.action-area { display: flex; align-items: center; gap: 12px; margin-left: auto; }

.action-btn { width: 40px; height: 40px; border-radius: 50%; color: var(--text-regular); background: transparent; border: none; cursor: pointer; display: flex; align-items: center; justify-content: center; transition: background-color 0.2s ease, color 0.2s ease; }
.action-btn:hover { background-color: var(--bg-page); color: var(--primary-color); }

/* =========== 🔔 消息通知菜单 (现代重构) =========== */
:global(.notification-dropdown-popper) {
  min-width: 360px; border-radius: 16px !important; box-shadow: 0 14px 40px rgba(15, 23, 42, 0.12) !important;
  padding: 0 !important; border: 1px solid var(--border-color) !important; overflow: hidden;
}

.notification-menu-card { display: flex; flex-direction: column; }

.notification-head {
  display: flex; align-items: center; justify-content: space-between;
  padding: 16px 20px; border-bottom: 1px solid #F1F5F9; background: var(--bg-white);
}
.head-left { display: flex; align-items: center; gap: 8px; }
.head-left strong { color: var(--text-main); font-size: 16px; font-weight: 700; }

.unread-badge { background: #F0F4FF; color: var(--primary-color); padding: 4px 10px; border-radius: 12px; font-size: 11px; font-weight: 700; }
.clear-btn { background: transparent; border: none; color: var(--text-secondary); font-size: 13px; font-weight: 500; cursor: pointer; transition: 0.2s; padding: 4px; }
.clear-btn:hover { color: var(--primary-color); }

.notification-list { display: flex; flex-direction: column; max-height: 380px; overflow-y: auto; padding-bottom: 8px;}
.notification-list::-webkit-scrollbar { width: 4px; }
.notification-list::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 4px; }

.empty-notif { padding: 40px 0; display: flex; flex-direction: column; align-items: center; color: var(--text-secondary); font-size: 13px; }
.empty-img { width: 80px; height: 80px; opacity: 0.8; margin-bottom: 8px; }

.notification-item {
  position: relative; width: 100%; display: flex; align-items: flex-start; gap: 14px;
  padding: 16px 20px; border: 0; border-bottom: 1px solid #F8FAFC; background: var(--bg-white);
  color: inherit; cursor: pointer; text-align: left; transition: 0.2s ease;
}
.notification-item:last-child {
  border-bottom: none;
}
.notification-item:hover {
  background: #F8FBFF;
}

/* 🌟 已读状态视觉明显减弱 🌟 */
.notification-item.is-read { opacity: 0.6; background: var(--bg-white); }
.notification-item.is-read:hover { opacity: 1; background: #F8FAFC; }
.notification-item.is-read .notification-content strong { color: var(--text-regular); font-weight: 500; }
.notification-item.is-read .notification-content p { color: var(--text-secondary); }

/* 🌟 加大未读点，彻底隐藏已读点 🌟 */
.notification-dot-wrapper { padding-top: 5px; flex-shrink: 0; width: 10px; display: flex; justify-content: center; }
.notification-dot { display: block; width: 10px; height: 10px; border-radius: 50%; background: var(--primary-color); box-shadow: 0 0 0 3px rgba(26, 98, 255, 0.1); }
.notification-dot.is-warning { background: var(--warning-color); box-shadow: 0 0 0 3px rgba(249, 115, 22, 0.1); }
.notification-dot.is-course { background: var(--success-color); box-shadow: 0 0 0 3px rgba(16, 185, 129, 0.1); }
.notification-dot.is-reply { background: var(--ai-purple); box-shadow: 0 0 0 3px rgba(139, 92, 246, 0.1); }
.notification-dot.is-read-dot { background: transparent; box-shadow: none; }

.nav-badge {
  background: #bd3d3d;
  color: white;
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 10px;
  min-width: 18px;
  text-align: center;
  margin-left: auto;
}

.notification-content { flex: 1; display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.content-header { display: flex; justify-content: space-between; align-items: center; }
.content-header strong { color: var(--text-main); font-size: 14px; font-weight: 700; line-height: 1.4; }
.content-header time { color: var(--text-secondary); font-size: 12px; }

.notification-content p { margin: 0; color: var(--text-regular); font-size: 13px; line-height: 1.5; padding-right: 16px;}

/* 🌟 放大删除按钮 🌟 */
.delete-action { position: absolute; right: 16px; top: 50%; transform: translateY(-50%); opacity: 0; transition: 0.2s; }
.notification-item:hover .delete-action { opacity: 1; }
.del-btn {
  width: 36px; height: 36px; border-radius: 50%; border: none; background: #FFFFFF;
  color: var(--text-secondary); display: flex; align-items: center; justify-content: center;
  font-size: 18px; cursor: pointer; box-shadow: 0 2px 8px rgba(0,0,0,0.08); transition: 0.2s;
}
.del-btn:hover { color: var(--danger-color); background: #FFECE8; transform: scale(1.05); }

/* 🌟 底部查看全部 🌟 */
.notification-footer {
  width: 100%; padding: 14px; border: 0; border-top: 1px solid var(--border-color);
  background: var(--bg-white); color: var(--primary-color); cursor: pointer;
  font-size: 13px; font-weight: 600; transition: 0.2s ease;
}
.notification-footer:hover { background: #F8FBFF; }


/* =========== 👤 个人资料下拉 =========== */
.user-profile {
  display: flex; align-items: center; gap: 10px; padding: 4px 8px 4px 4px; border-radius: 20px;
  background: transparent; border: none; outline: none; cursor: pointer; transition: background-color 0.2s ease;
}
.user-profile:hover { background-color: var(--bg-page); }
.profile-avatar {
  --el-avatar-bg-color: #e0eaff;
  --el-avatar-text-color: #2955d9;
  --el-avatar-text-size: 16px;
  flex-shrink: 0;
  font-weight: 600;
  line-height: 1;
}

.user-info { display: flex; flex-direction: column; text-align: left; }
.user-name { color: var(--text-main); font-size: 14px; font-weight: 600; line-height: 1.2; }

.dropdown-icon { color: var(--text-secondary); transition: transform 0.2s ease; margin-left: 2px; }
.user-profile[aria-expanded="true"] .dropdown-icon { transform: rotate(180deg); }

:global(.profile-dropdown-popper) { min-width: 260px; border-radius: 16px !important; box-shadow: 0 10px 30px rgba(0, 0, 0, 0.08) !important; padding: 4px !important; }
.profile-menu-head { display: flex; align-items: center; gap: 12px; padding: 12px 16px; }
.profile-menu-head .profile-avatar { --el-avatar-text-size: 20px; }
.profile-identity { display: grid; gap: 2px; }
.profile-identity strong { color: var(--text-main, #1e293b); font-size: 15px; line-height: 1.4; }
.profile-identity span { color: var(--text-secondary, #66768b); font-size: 12px; }
.profile-menu-info { display: flex; flex-direction: column; gap: 8px; margin: 0 8px 8px; padding: 12px; border-radius: 12px; background: #f8fafc; }
.info-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; color: var(--text-secondary); font-size: 12px; }
.info-row strong { max-width: 140px; overflow: hidden; color: var(--text-main); font-size: 12px; font-weight: 700; text-overflow: ellipsis; white-space: nowrap; }

.profile-dropdown-popper :deep(.el-dropdown-menu) { padding: 4px; box-shadow: none; border: none; }
.profile-dropdown-popper :deep(.el-dropdown-menu__item) { gap: 8px; min-height: 38px; border-radius: 10px; color: var(--text-regular); font-weight: 600; margin-bottom: 2px; }
.profile-dropdown-popper :deep(.el-dropdown-menu__item:hover) { color: var(--primary-color); background: #eef2ff; }

.sidebar-nav {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  padding: 12px 0;
  overflow-x: hidden;
  overflow-y: auto;
}

.sidebar-nav::-webkit-scrollbar {
  width: 4px;
}

.sidebar-nav::-webkit-scrollbar-thumb {
  background: #eef0f2;
  border-radius: 4px;
}

.nav-item {
  position: relative;
  width: 100%;
  min-height: 48px;
  display: flex;
  align-items: center;
  padding: 0 20px;
  color: #5f6872;
  text-decoration: none;
  white-space: nowrap;
  transition: all 0.2s ease;
}

.collapsed .nav-item {
  justify-content: center;
  padding: 0;
}

.nav-item-content {
  display: flex;
  align-items: center;
  gap: 12px;
  transition: transform 0.2s cubic-bezier(0.2, 0, 0, 1);
}

.nav-item:hover .nav-item-content,
.nav-item.is-active .nav-item-content {
  transform: translateX(4px);
}

.collapsed .nav-item:hover .nav-item-content,
.collapsed .nav-item.is-active .nav-item-content {
  transform: none;
}

.nav-icon {
  color: #95a0aa;
  transition: color 0.2s ease;
}

.nav-label { font-size: 14px; font-weight: 500; }
.nav-item:hover { color: var(--primary-color); background-color: #f8fbff; }
.nav-item:hover .nav-icon,
.nav-item.is-active .nav-icon { color: var(--primary-color); }
.nav-item.is-active { color: var(--primary-color); background-color: #eef4ff; font-weight: 600; }
.nav-item.is-active::after {
  content: "";
  position: absolute;
  right: 0;
  top: 10px;
  width: 4px;
  height: 28px;
  border-radius: 999px 0 0 999px;
  background: var(--primary-color);
}

.collapsed .nav-label {
  display: none;
}

.collapsed .nav-badge { position: absolute; right: 4px; top: 4px }
.sidebar-footer {
  margin: 16px;
  padding: 16px;
  border-radius: 12px;
  background: var(--bg-page);
  color: #556781;
  font-size: 13px;
  white-space: nowrap;
}
.weekly-label, .weekly-figures, .weekly-streak { display: flex; align-items: center; gap: 6px }
.weekly-figures, .weekly-streak { justify-content: space-between; margin-top: 8px }
.weekly-figures strong { font-weight: 650; font-size: 19px; color: var(--text-main) }
.weekly-figures span { color: #087c5f }
.weekly-streak { padding-top: 10px; border-top: 1px solid var(--border-color) }
.weekly-streak b { color: var(--text-main) }
.collapsed .sidebar-footer { display: none }
@media (max-height: 650px) { .sidebar-footer { display: none } }
@media (prefers-reduced-motion: reduce) {
  .app-sidebar, .nav-item-content, .nav-item { transition: none }
}

.app-main { flex: 1; min-height: 0; display: flex; flex-direction: column; overflow-y: auto; padding: 20px 24px; box-sizing: border-box; background: #f5f7f8; }
.app-main::-webkit-scrollbar { width: 6px; }
.app-main::-webkit-scrollbar-thumb { border-radius: 10px; background-color: #cbd5e1; }

/* =========== 🌟 全局现代弹窗样式 (El-Dialog 覆盖) 🌟 =========== */
:global(.modern-msg-dialog) {
  border-radius: 20px !important; overflow: hidden; box-shadow: 0 20px 60px rgba(0, 0, 0, 0.15) !important;
}
:global(.modern-msg-dialog .el-dialog__header),
:global(.modern-msg-dialog .el-dialog__body),
:global(.modern-msg-dialog .el-dialog__footer) {
  padding: 0 !important; margin: 0 !important;
}

.msg-dialog-header { padding: 24px 24px 16px; background: var(--bg-white); }
.msg-title { margin: 0; font-size: 18px; font-weight: 700; color: var(--text-main); line-height: 1.4; }
.msg-dialog-body { padding: 0 24px 24px; }
.msg-meta-row { display: flex; align-items: center; gap: 12px; margin-bottom: 20px; }
.msg-time-full { font-size: 13px; color: var(--text-secondary); }
.msg-detail-box { background: #F7F8FA; border-radius: 14px; padding: 20px; }
.msg-detail-box p { margin: 0; font-size: 14px; color: var(--text-main); line-height: 1.7; white-space: pre-wrap; }
.msg-dialog-footer { padding: 16px 24px 24px; display: flex; justify-content: center; }
.primary-btn {
  background: var(--primary-color); color: white; border: none;
  padding: 10px 24px; border-radius: 10px; font-size: 14px; font-weight: 600;
  cursor: pointer; transition: 0.3s;
}
.primary-btn.full-width { width: 100%; padding: 12px 0; font-size: 15px; }
.primary-btn:hover { background: var(--primary-hover); }

/* =========== 全部消息大弹窗 =========== */
:global(.all-messages-dialog) {
  border-radius: 18px !important;
  overflow: hidden;
  box-shadow: 0 20px 60px rgba(15, 23, 42, 0.16) !important;
}
:global(.all-messages-dialog .el-dialog__header),
:global(.all-messages-dialog .el-dialog__body) {
  padding: 0 !important;
  margin: 0 !important;
}

.all-messages-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 20px 24px;
  border-bottom: 1px solid var(--border-color);
  background: var(--bg-white);
}
.all-messages-header h3 {
  margin: 0 0 4px;
  color: var(--text-main);
  font-size: 18px;
  font-weight: 700;
}
.all-messages-header span {
  color: var(--text-secondary);
  font-size: 13px;
}
.dialog-close-btn {
  height: 34px;
  padding: 0 14px;
  border: 0;
  border-radius: 8px;
  background: #eef2ff;
  color: var(--primary-color);
  cursor: pointer;
  font-size: 13px;
  font-weight: 700;
}
.dialog-close-btn:hover {
  background: #e0e7ff;
}

.all-messages-shell {
  display: grid;
  grid-template-columns: 320px minmax(0, 1fr);
  min-height: 440px;
  max-height: 560px;
  background: #f8fafc;
}
.all-messages-list {
  display: flex;
  flex-direction: column;
  overflow-y: auto;
  border-right: 1px solid var(--border-color);
  background: var(--bg-white);
}
.all-message-item {
  width: 100%;
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 16px 18px;
  border: 0;
  border-bottom: 1px solid #f1f5f9;
  background: transparent;
  color: inherit;
  cursor: pointer;
  text-align: left;
  transition: background-color 0.2s ease;
}
.all-message-item:hover,
.all-message-item.active {
  background: #f8fbff;
}
.all-message-item.active {
  box-shadow: inset 3px 0 0 var(--primary-color);
}
.all-message-item.is-read {
  opacity: 0.68;
}
.all-message-item.active.is-read,
.all-message-item.is-read:hover {
  opacity: 1;
}
.all-message-summary {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.all-message-summary strong {
  color: var(--text-main);
  font-size: 14px;
  line-height: 1.35;
}
.all-message-summary span {
  overflow: hidden;
  color: var(--text-regular);
  font-size: 13px;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.all-message-summary time {
  color: var(--text-secondary);
  font-size: 12px;
}

.all-message-detail {
  padding: 28px 32px;
  overflow-y: auto;
  background: #f8fafc;
}
.all-message-detail-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
}
.all-message-detail-head time {
  color: var(--text-secondary);
  font-size: 13px;
}
.all-message-detail h4 {
  margin: 0 0 16px;
  color: var(--text-main);
  font-size: 20px;
  line-height: 1.4;
}
.all-message-detail p {
  margin: 0;
  color: var(--text-regular);
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
}
.all-message-detail.is-empty {
  display: flex;
  flex-direction: column;
  justify-content: center;
  text-align: center;
}
.all-messages-empty {
  padding: 48px 20px;
  color: var(--text-secondary);
  font-size: 14px;
  text-align: center;
}

@media (max-width: 760px) {
  :global(.all-messages-dialog) {
    width: calc(100vw - 24px) !important;
  }
  .all-messages-shell {
    grid-template-columns: 1fr;
    max-height: 70vh;
  }
  .all-messages-list {
    max-height: 240px;
    border-right: 0;
    border-bottom: 1px solid var(--border-color);
  }
  .all-message-detail {
    padding: 22px;
  }
}
.class-switch { display:flex; gap:18px; align-items:center; min-width:0; flex:1; font-size:14px; color:#526273 }
.class-switch > span { text-overflow: ellipsis; overflow: hidden; white-space: nowrap }
.class-choices { max-width:850px; width:100%; margin:20px auto; }
.class-choices h1 { font-size:21px; margin-bottom:18px }

@media (max-width: 860px) {
  .app-header { padding: 0 14px; gap: 10px }
  .class-switch { gap: 8px }
  .app-main { padding: 16px }
}
@media (max-width: 680px) {
  .app-header { flex-wrap: wrap-reverse; height: auto; flex-basis: auto; padding: 10px }
  .class-switch { flex: 1 1 100% }
  .class-switch .el-select { flex: 1; min-width: 0 }
}
.sidebar-backdrop { display: none }
@media (max-width: 960px) {
  .wenshu-layout { padding-left: 64px }
  .app-sidebar { position: fixed; inset: 0 auto 0 0 }
  .sidebar-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    border: none;
    z-index: 9;
    background: rgb(15 28 58 / 30%);
  }
}
@media (max-width: 520px) {
  .wenshu-layout { padding-left: 52px }
  .app-sidebar.collapsed { width: 52px }
  .app-main { padding: 12px }
}
</style>
