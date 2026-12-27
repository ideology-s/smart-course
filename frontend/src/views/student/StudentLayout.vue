<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { useRouter } from 'vue-router'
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
  CircleCheckFilled,
  Document,
  Files,
  HomeFilled,
  MagicStick,
  Notebook,
  Reading,
  Setting,
  SwitchButton,
  Top,
  TrendCharts,
} from '@element-plus/icons-vue'

const router = useRouter()
const userStore = useUserStore()

const user = computed(() => userStore.state.user)
const profile = computed(() => (user.value?.profile || {}) as Record<string, unknown>)
const studentNo = computed(() => String(profile.value.studentNo || user.value?.username || '未绑定学号'))
const school = computed(() => String(profile.value.school || '未填写学院'))
const grade = computed(() => String(profile.value.grade || profile.value.title || ''))
const displayName = computed(() => user.value?.realName || user.value?.username || '同学')
const roleLine = computed(() => grade.value ? `${school.value} · ${grade.value}` : school.value)
const avatarSrc = computed(() => user.value?.avatarUrl || `https://api.dicebear.com/7.x/notionists/svg?seed=${user.value?.username || 'student'}`)

function handleUserCommand(command: string) {
  if (command === 'settings') {
    router.push('/student/settings')
    return
  }
  if (command === 'logout') {
    userStore.logout()
  }
}

onMounted(() => {
  userStore.fetchUser()
})

// ================= 本周学习概览数据 =================
const weeklyStudyHours = ref(0)
const continuousStudyDays = ref(0)
const studyDaysThisWeek = ref(0)

async function fetchWeeklyOverview() {
  try {
    const res = await getWeeklyOverview()
    weeklyStudyHours.value = res.data?.weeklyStudyHours ?? 0
    continuousStudyDays.value = res.data?.continuousStudyDays ?? 0
    studyDaysThisWeek.value = res.data?.studyDaysThisWeek ?? 0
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
    scheduledMeetingCount.value = meetings.filter((meeting: QaMeeting) => meeting.status === 'SCHEDULED').length
  } catch {
    scheduledMeetingCount.value = 0
  }
}

// 提供给子组件刷新未读数的函数
provide('refreshUnreadCount', loadUnreadMessageCount)

// 定时刷新未读数
let refreshTimer: ReturnType<typeof setInterval> | null = null

onMounted(() => {
  fetchWeeklyOverview()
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
const isSidebarCollapsed = ref(false)
let qaBadgeTimer: number | null = null

function toggleSidebar() {
  isSidebarCollapsed.value = !isSidebarCollapsed.value
}

function handleWindowFocus() {
  loadScheduledMeetingCount()
}

// qaBadgeTimer is handled in the main onMounted/onBeforeUnmount
</script>

<template>
  <div class="wenshu-layout">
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

        <button class="collapse-toggle" type="button" aria-label="收起或展开学生端导航" @click="toggleSidebar">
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
          :title="isSidebarCollapsed ? item.label : ''"
        >
          <span class="nav-item-content">
            <el-icon :size="18" class="nav-icon"><component :is="item.icon" /></el-icon>
            <span class="nav-label">{{ item.label }}</span>
            <span v-if="item.badge && item.badge() > 0" class="nav-badge">{{ item.badge() }}</span>
          </span>
        </RouterLink>
      </nav>

      <div class="sidebar-footer">
        <div class="integrated-data-card">
          <div class="data-section">
            <div class="data-header"><el-icon><Calendar /></el-icon><span>本周学习概览</span></div>
            <div class="data-main">
              <span class="val">{{ weeklyStudyHours }}</span><span class="unit">小时</span>
              <span class="trend text-success"><el-icon><Top /></el-icon> {{ studyDaysThisWeek }}天</span>
            </div>
          </div>
          <div class="data-divider"></div>
          <div class="data-section flex-row">
            <div class="data-header"><span>连续学习</span></div>
            <div class="data-main">
              <span class="val small">{{ continuousStudyDays }}</span><span class="unit">天</span>
              <el-icon v-if="continuousStudyDays > 0" class="text-success check-icon"><CircleCheckFilled /></el-icon>
            </div>
          </div>
        </div>
      </div>
    </aside>

    <section class="workspace-shell">
      <header class="app-header">
        <div class="action-area">
          
          <!-- 个人资料区 -->
          <el-dropdown trigger="hover" popper-class="profile-dropdown-popper" @command="handleUserCommand">
            <button class="user-profile" type="button" aria-label="打开个人菜单">
              <el-avatar :size="36" :src="avatarSrc" />
              <div class="user-info">
                <span class="user-name">{{ displayName }}</span>
                <span class="user-role">{{ roleLine }}</span>
              </div>
              <el-icon class="dropdown-icon"><CaretBottom /></el-icon>
            </button>
            <template #dropdown>
              <div class="profile-menu-card">
                <div class="profile-menu-head">
                  <el-avatar :size="44" :src="avatarSrc" />
                  <div>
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
        <RouterView />
      </main>
    </section>

  </div>
</template>

<style scoped>
:global(body) {
  margin: 0; padding: 0; overflow: hidden;
}

.wenshu-layout {
  --primary-color: #3b6cff;
  --primary-hover: #2955d9;
  --ai-purple: #8b5cf6;
  --text-main: #1e293b;
  --text-regular: #475569;
  --text-secondary: #94a3b8;
  --border-color: #e2e8f0;
  --bg-page: #f4f6f9;
  --bg-white: #ffffff;
  --success-color: #10b981;
  --warning-color: #f97316;
  --danger-color: #f53f3f;
  --card-shadow: 0 4px 16px rgba(0, 0, 0, 0.04);
  --border-radius-lg: 16px;

  width: 100vw; height: 100vh;
  display: flex;
  background-color: var(--bg-page); color: var(--text-main);
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Arial, sans-serif;
  overflow: hidden;
}

/* =========== 侧边栏与右侧工作区 =========== */
.app-sidebar {
  width: 200px;
  height: 100vh;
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
  height: 100vh;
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
  background: #f56c6c;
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
:deep(.el-tooltip__trigger:focus-visible) { outline: none; }
.user-profile:hover { background-color: var(--bg-page); }

.user-info { display: flex; flex-direction: column; text-align: left; }
.user-name { color: var(--text-main); font-size: 14px; font-weight: 600; line-height: 1.2; }
.user-role { color: var(--text-secondary); font-size: 11px; margin-top: 2px; }

.dropdown-icon { color: var(--text-secondary); transition: transform 0.2s ease; margin-left: 2px; }
.user-profile:hover .dropdown-icon { transform: rotate(180deg); }

:global(.profile-dropdown-popper) { min-width: 260px; border-radius: 16px !important; box-shadow: 0 10px 30px rgba(0, 0, 0, 0.08) !important; padding: 4px !important; }
.profile-menu-head { display: flex; align-items: center; gap: 12px; padding: 12px 16px; }
.profile-menu-head strong, .profile-menu-head span { display: block; }
.profile-menu-head strong { color: var(--text-main); font-size: 15px; line-height: 1.4; }
.profile-menu-head span { margin-top: 2px; color: var(--text-secondary); font-size: 12px; }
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
  gap: 0;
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
  height: 48px;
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

.sidebar-footer { padding: 16px; }
.collapsed .sidebar-footer { display: none; }
.integrated-data-card { padding: 16px; border-radius: 12px; background-color: var(--bg-page); }
.data-section { display: flex; flex-direction: column; }
.data-section.flex-row { flex-direction: row; align-items: flex-end; justify-content: space-between; }
.data-header { display: flex; align-items: center; gap: 6px; margin-bottom: 8px; color: var(--text-secondary); font-size: 12px; }
.data-main { display: flex; align-items: baseline; gap: 4px; }
.data-main .val { color: var(--text-main); font-size: 20px; font-weight: 700; }
.data-main .unit { color: var(--text-secondary); font-size: 12px; }
.trend { display: flex; align-items: center; margin-left: auto; font-size: 12px; font-weight: 500; }
.text-success { color: var(--success-color); }
.data-divider { height: 1px; margin: 12px 0; background-color: #e2e8f0; }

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
</style>
