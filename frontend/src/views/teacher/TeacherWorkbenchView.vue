<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getDashboardOverview } from '../../api/teacherDashboard'
import type { KpiCard, RecentTask } from '../../api/teacherDashboard'
import { useUserStore } from '../../stores/user'

const userStore = useUserStore()
const router = useRouter()
const loading = ref(false)

const kpiCards = ref<KpiCard[]>([
  { label: '负责课程', value: '0', unit: '门' },
  { label: '教学班级', value: '0', unit: '个' },
  { label: '学生总数', value: '0', unit: '人' },
  { label: '本周任务完成率', value: '0', unit: '%' },
])

const quickEntries = [
  { label: '发布任务', icon: 'promotion', path: '/teacher/tasks', query: { action: 'publish' } },
  { label: '上传资源', icon: 'upload', path: '/teacher/resources', query: { action: 'upload' } },
  { label: '智能组卷', icon: 'exam', path: '/teacher/exams/compose/auto' },
  { label: '创建课程', icon: 'graph', path: '/teacher/courses', query: { action: 'create' } },
  { label: '成绩预警', icon: 'check', path: '/teacher/grades', query: { action: 'risk' } },
]

const recentTasks = ref<RecentTask[]>([])

const warningItems = ref<string[]>([])
const todoItems = computed(() => {
  const upcomingCount = recentTasks.value.filter((task) => task.status === '进行中' || task.status === '待进行').length
  const reviewCount = recentTasks.value.filter((task) => task.status === '待批改').length
  const publishCount = recentTasks.value.filter((task) => task.status === '待发布').length
  return [
    { label: '即将截止任务', value: upcomingCount, icon: 'calendar' },
    { label: '待批改任务', value: reviewCount, icon: 'document' },
    { label: '待发布成绩', value: publishCount, icon: 'check' },
    { label: '学生预警', value: warningItems.value.length, icon: 'warning' },
  ]
})

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')

const actionRoutes: Record<string, string> = {
  查看全部任务: '/teacher/tasks',
  即将截止任务: '/teacher/tasks',
  待批改任务: '/teacher/tasks',
  待发布成绩: '/teacher/grades',
  学生预警: '/teacher/students',
  查看全部学生预警: '/teacher/students',
  教学动态: '/teacher/tasks',
}

const handleTopAction = (label: string, path?: string, query?: Record<string, string>) => {
  const target = path || actionRoutes[label]
  if (target) {
    router.push(query ? { path: target, query } : target)
    return
  }
  showTeacherToast?.(`${label}暂未配置入口`)
}

const displayName = ref('老师')

const parseCount = (value: unknown) => {
  const parsed = Number(String(value ?? '').replace(/[^\d.-]/g, ''))
  return Number.isFinite(parsed) ? parsed : 0
}

const getStudentTotalFallback = (cards: KpiCard[]) => {
  const studentCard = cards.find((card) => card.label === '学生总数')
  return parseCount(studentCard?.value)
}

const normalizeRecentTasks = (tasks: RecentTask[], studentTotalFallback: number): RecentTask[] => tasks.map((task) => {
  const submitted = parseCount(task.submitted)
  const total = parseCount(task.total) || studentTotalFallback
  const rate = total > 0 ? Math.round((submitted / total) * 100) : parseCount(task.rate)
  return {
    ...task,
    submitted,
    total,
    rate: Math.max(0, Math.min(100, rate)),
  }
})
const teachingActivities = computed(() => {
  const activities = recentTasks.value.slice(0, 4).map((task) => {
    if (task.rate >= 100) return `${task.title} 已全部提交`
    if (task.status === '待批改') return `${task.title} 已截止，等待批改`
    if (task.status === '待发布') return `${task.title} 成绩待发布`
    return `${task.title} 当前提交率 ${task.rate}%`
  })
  return activities.length ? activities : ['暂无最近教学动态']
})
async function loadDashboard() {
  loading.value = true
  try {
    const res = await getDashboardOverview()
    if (res.data) {
      if (res.data.kpiCards && res.data.kpiCards.length > 0) {
        kpiCards.value = res.data.kpiCards
      }
      if (res.data.recentTasks) {
        recentTasks.value = normalizeRecentTasks(res.data.recentTasks, getStudentTotalFallback(kpiCards.value))
      }
    }
  } catch {
    // keep hardcoded data
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  const user = userStore.state.user
  if (user) {
    displayName.value = user.realName || '老师'
  }
  loadDashboard()
})
</script>

<template>
<div class="workbench-page">
          <div class="workbench-grid">
            <section class="workbench-main">
              <section class="welcome-panel dashboard-card">
                <div class="welcome-copy">
                  <h1>下午好，{{ displayName }}</h1>
                  <p>当前教学整体运行良好，继续加油！</p>
                </div>
                <div class="welcome-illustration" aria-hidden="true">
                  <span class="illustration-sheet"></span>
                  <span class="illustration-folder"></span>
                  <span class="illustration-line line-one"></span>
                  <span class="illustration-line line-two"></span>
                  <span class="illustration-shadow"></span>
                </div>
              </section>

              <section class="kpi-grid" aria-label="核心数据">
                <div
                  v-for="card in kpiCards"
                  :key="card.label"
                  class="kpi-card dashboard-card"
                >
                  <span class="kpi-icon" aria-hidden="true">
                    <svg v-if="card.icon === 'book'" viewBox="0 0 24 24">
                      <path d="M5 5.5A2.5 2.5 0 0 1 7.5 3H19v16H7.5A2.5 2.5 0 0 0 5 21.5Z" />
                      <path d="M8 7h7M8 11h7M8 15h5" />
                    </svg>
                    <svg v-else-if="card.icon === 'users'" viewBox="0 0 24 24">
                      <circle cx="8" cy="9" r="3" />
                      <circle cx="16" cy="9" r="3" />
                      <path d="M3.5 20a4.5 4.5 0 0 1 9 0" />
                      <path d="M11.5 20a4.5 4.5 0 0 1 9 0" />
                    </svg>
                    <svg v-else-if="card.icon === 'student'" viewBox="0 0 24 24">
                      <rect x="5" y="4" width="14" height="16" rx="2" />
                      <circle cx="12" cy="10" r="2.5" />
                      <path d="M8.5 16a3.5 3.5 0 0 1 7 0" />
                      <path d="M8 7h1M15 7h1" />
                    </svg>
                    <svg v-else viewBox="0 0 24 24">
                      <rect x="5" y="4" width="14" height="16" rx="2" />
                      <path d="M9 8h6M9 12h6" />
                      <path d="m8.5 16 1.5 1.5L13 14" />
                      <path d="M15 17h1" />
                    </svg>
                  </span>
                  <span class="kpi-content">
                    <span class="kpi-label">{{ card.label }}</span>
                    <span class="kpi-value"><strong>{{ card.value }}</strong>{{ card.unit }}</span>
                  </span>
                </div>
              </section>

              <section class="quick-panel dashboard-card">
                <h2>快捷入口</h2>
                <div class="quick-list">
                  <button
                    v-for="entry in quickEntries"
                    :key="entry.label"
                    type="button"
                    class="quick-entry"
                    @click="handleTopAction(entry.label, entry.path, entry.query)"
                  >
                    <span class="quick-icon" aria-hidden="true">
                      <svg v-if="entry.icon === 'promotion'" viewBox="0 0 24 24">
                        <path d="M6 5h10l2 2v12H6z" />
                        <path d="M16 5v4h4" />
                        <path d="M9 13h5M9 16h3" />
                        <path d="m15 15 3-3 3 3" />
                      </svg>
                      <svg v-else-if="entry.icon === 'upload'" viewBox="0 0 24 24">
                        <path d="M4 7.5A2.5 2.5 0 0 1 6.5 5H10l2 2h5.5A2.5 2.5 0 0 1 20 9.5v7A2.5 2.5 0 0 1 17.5 19h-11A2.5 2.5 0 0 1 4 16.5Z" />
                        <path d="M12 16v-6" />
                        <path d="m9.5 12.5 2.5-2.5 2.5 2.5" />
                      </svg>
                      <svg v-else-if="entry.icon === 'exam'" viewBox="0 0 24 24">
                        <rect x="6" y="4" width="12" height="16" rx="2" />
                        <path d="M9 8h6M9 12h6" />
                        <path d="M9 16h3" />
                        <path d="m14.5 17 1.2 1.2 2.8-3.2" />
                      </svg>
                      <svg v-else-if="entry.icon === 'graph'" viewBox="0 0 24 24">
                        <rect x="4" y="4" width="6" height="5" rx="1.5" />
                        <rect x="14" y="4" width="6" height="5" rx="1.5" />
                        <rect x="9" y="15" width="6" height="5" rx="1.5" />
                        <path d="M7 9v3h5v3M17 9v3h-5" />
                      </svg>
                      <svg v-else viewBox="0 0 24 24">
                        <path d="M7 4h7l4 4v12H7z" />
                        <path d="M14 4v5h5" />
                        <path d="M10 13h5" />
                        <path d="m10 17 1.5 1.5L15 15" />
                      </svg>
                    </span>
                    <span>{{ entry.label }}</span>
                  </button>
                </div>
              </section>

              <section class="recent-panel dashboard-card">
                <div class="card-title-row">
                  <h2>最近任务概览</h2>
                  <button type="button" @click="handleTopAction('查看全部任务')">查看全部任务 &gt;</button>
                </div>
                <div class="recent-task-grid">
                  <article v-for="task in recentTasks" :key="task.title" class="recent-task-card">
                    <span class="task-status" :class="task.status === '已结束' ? 'finished' : 'active'">
                      {{ task.status }}
                    </span>
                    <h3>{{ task.title }}</h3>
                    <p>截止时间：{{ task.deadline }}</p>
                    <div class="task-rate-row">
                      <span>提交率</span>
                      <strong>{{ task.rate }}%</strong>
                    </div>
                    <div class="progress-track">
                      <span :style="{ width: `${task.rate}%` }"></span>
                    </div>
                    <p class="submitted-text">已提交 {{ task.submitted }} / {{ task.total }} 人</p>
                  </article>
                </div>
              </section>
            </section>

            <aside class="workbench-side">
              <section class="dashboard-card side-card todo-card">
                <h2>今日待办</h2>
                <button
                  v-for="item in todoItems"
                  :key="item.label"
                  type="button"
                  class="todo-item"
                  @click="handleTopAction(item.label)"
                >
                  <span class="todo-label">
                    <span class="todo-icon" :class="item.icon" aria-hidden="true">
                      <svg v-if="item.icon === 'document'" viewBox="0 0 24 24">
                        <path d="M7 4h7l3 3v13H7z" />
                        <path d="M14 4v4h4M10 12h5M10 16h4" />
                      </svg>
                      <svg v-else-if="item.icon === 'ai'" viewBox="0 0 24 24">
                        <path d="M7 4h7l4 4v12H7z" />
                        <path d="M14 4v5h5" />
                        <path d="m10 15 1.5 1.5L15 13" />
                      </svg>
                      <svg v-else-if="item.icon === 'calendar'" viewBox="0 0 24 24">
                        <rect x="5" y="5" width="14" height="15" rx="2" />
                        <path d="M8 3v4M16 3v4M5 10h14M12 14h4" />
                      </svg>
                      <svg v-else-if="item.icon === 'check'" viewBox="0 0 24 24">
                        <circle cx="12" cy="12" r="8" />
                        <path d="m8.5 12.5 2.2 2.2 4.8-5" />
                      </svg>
                      <svg v-else viewBox="0 0 24 24">
                        <path d="M12 4 21 20H3z" />
                        <path d="M12 9v4M12 17h.01" />
                      </svg>
                    </span>
                    {{ item.label }}
                  </span>
                  <strong>{{ item.value }}</strong>
                </button>
              </section>

              <section class="dashboard-card side-card warning-card">
                <h2>学生预警</h2>
                <template v-if="warningItems.length">
                  <button
                    v-for="item in warningItems"
                    :key="item"
                    type="button"
                    class="warning-item"
                    @click="handleTopAction('学生预警')"
                  >
                    {{ item }}
                  </button>
                </template>
                <div v-else class="warning-empty">
                  <strong>暂无学生预警</strong>
                  <span>当前班级学习状态稳定</span>
                </div>
                <button class="side-link" type="button" @click="handleTopAction('查看全部学生预警')">查看全部 &gt;</button>
              </section>
              <section class="dashboard-card side-card activity-card">
                <div class="activity-head">
                  <h2>教学动态</h2>
                  <button class="side-link" type="button" @click="handleTopAction('教学动态')">查看任务 &gt;</button>
                </div>
                <button
                  v-for="item in teachingActivities"
                  :key="item"
                  type="button"
                  class="activity-item"
                  @click="handleTopAction('教学动态')"
                >
                  <span class="activity-dot"></span>
                  <span>{{ item }}</span>
                </button>
              </section>
            </aside>
          </div>
        </div>
</template>

<style scoped>
.workbench-page {
  min-height: 100%;
  padding: 16px 24px 24px;
  background: #f5f7f8;
  box-sizing: border-box;
}

.workbench-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 360px;
  gap: 16px;
  max-width: 100%;
}

.workbench-main,
.workbench-side {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.dashboard-card {
  background: #ffffff;
  border: 1px solid #e8eef2;
  border-radius: 12px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.04);
}

.dashboard-card h2 {
  margin: 0;
  color: #111827;
  font-size: 17px;
  font-weight: 700;
  line-height: 1.3;
}

.welcome-panel {
  position: relative;
  height: clamp(116px, 15vh, 136px);
  min-height: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 28px;
  padding: 18px 34px;
  overflow: hidden;
}

.welcome-copy {
  position: relative;
  z-index: 1;
  min-width: 0;
}

.welcome-copy h1 {
  margin: 0 0 14px;
  color: #111827;
  font-size: 28px;
  font-weight: 800;
  line-height: 1.2;
}

.welcome-copy p {
  margin: 0;
  color: #6b7280;
  font-size: 14px;
  line-height: 1.7;
}

.welcome-illustration {
  position: relative;
  width: 220px;
  height: 116px;
  flex: 0 0 220px;
  opacity: 0.76;
}

.illustration-sheet,
.illustration-folder,
.illustration-line,
.illustration-shadow {
  position: absolute;
  display: block;
}

.illustration-sheet {
  right: 58px;
  top: 6px;
  width: 82px;
  height: 94px;
  border: 1px solid rgba(19, 181, 165, 0.18);
  border-radius: 14px;
  background: linear-gradient(155deg, rgba(235, 249, 247, 0.94), rgba(166, 227, 218, 0.38));
  box-shadow: 0 10px 20px rgba(19, 181, 165, 0.08);
  transform: rotate(8deg) skewX(-7deg);
}

.illustration-sheet::before,
.illustration-sheet::after {
  content: "";
  position: absolute;
  left: 23px;
  height: 5px;
  border-radius: 999px;
  background: rgba(19, 181, 165, 0.45);
}

.illustration-sheet::before {
  top: 34px;
  width: 40px;
}

.illustration-sheet::after {
  top: 52px;
  width: 54px;
}

.illustration-folder {
  right: 16px;
  bottom: 14px;
  width: 82px;
  height: 66px;
  border: 1px solid rgba(19, 181, 165, 0.16);
  border-radius: 12px;
  background: linear-gradient(145deg, rgba(222, 246, 242, 0.74), rgba(124, 213, 202, 0.26));
}

.illustration-folder::before {
  content: "";
  position: absolute;
  left: 11px;
  top: -12px;
  width: 38px;
  height: 18px;
  border-radius: 9px 9px 0 0;
  background: rgba(199, 238, 232, 0.72);
}

.illustration-line {
  left: 20px;
  height: 5px;
  border-radius: 999px;
  background: rgba(19, 181, 165, 0.18);
  transform: rotate(12deg);
}

.illustration-line.line-one {
  top: 40px;
  width: 78px;
}

.illustration-line.line-two {
  top: 72px;
  width: 118px;
  background: rgba(19, 181, 165, 0.32);
}

.illustration-shadow {
  right: 16px;
  bottom: 0;
  width: 154px;
  height: 18px;
  border-radius: 999px;
  background: rgba(19, 181, 165, 0.12);
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.kpi-card {
  height: clamp(104px, 12vh, 116px);
  min-height: 0;
  display: flex;
  align-items: center;
  gap: 22px;
  padding: 18px 22px;
  text-align: left;
  transition: border-color 0.2s ease, transform 0.2s ease;
}

.kpi-card:hover {
  border-color: #caece7;
  transform: translateY(-1px);
}

.kpi-icon,
.quick-icon,
.todo-icon {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #13b5a5;
  background: #eaf8f5;
}

.kpi-icon {
  width: 64px;
  height: 64px;
  border-radius: 999px;
}

.kpi-icon svg,
.quick-icon svg,
.todo-icon svg,
.ai-dot svg {
  width: 26px;
  height: 26px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.9;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.kpi-content {
  min-width: 0;
  display: grid;
  gap: 8px;
}

.kpi-label {
  color: #4b5563;
  font-size: 14px;
  font-weight: 600;
}

.kpi-value {
  color: #111827;
  font-size: 15px;
  white-space: nowrap;
}

.kpi-value strong {
  margin-right: 5px;
  font-size: 28px;
  font-weight: 800;
  line-height: 1;
}

.kpi-desc {
  color: #6b7280;
  font-size: 13px;
}

.kpi-card:nth-child(4) .kpi-desc {
  color: #13a593;
  font-weight: 600;
}

.quick-panel {
  padding: 18px 28px 20px;
}

.quick-list {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  margin-top: 14px;
}

.quick-entry {
  position: relative;
  height: clamp(78px, 10vh, 90px);
  min-height: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  border: 0;
  background: transparent;
  color: #111827;
  font-size: 15px;
  font-weight: 600;
  transition: color 0.2s ease, background 0.2s ease;
}

.quick-entry + .quick-entry::before {
  content: "";
  position: absolute;
  left: 0;
  top: 16px;
  bottom: 16px;
  width: 1px;
  background: #e8eef2;
}

.quick-entry:hover {
  color: #13a593;
  background: #f8fcfb;
}

.quick-icon {
  width: 58px;
  height: 58px;
  border-radius: 10px;
}

.quick-icon svg {
  width: 30px;
  height: 30px;
}

.recent-panel {
  padding: 18px 28px 20px;
}

.card-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.card-title-row button,
.side-link {
  border: 0;
  background: transparent;
  color: #6b7280;
  font-size: 13px;
  font-weight: 500;
}

.card-title-row button:hover,
.side-link:hover {
  color: #13a593;
}

.recent-task-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
  margin-top: 18px;
}

.recent-task-card {
  min-width: 0;
  min-height: 204px;
  padding: 18px 16px;
  border: 1px solid #e8eef2;
  border-radius: 10px;
  background: #ffffff;
  box-sizing: border-box;
}

.task-status {
  display: inline-flex;
  align-items: center;
  height: 26px;
  padding: 0 8px;
  border-radius: 6px;
  font-size: 13px;
  font-weight: 700;
}

.task-status.active {
  color: #f97316;
  background: #fff4e8;
}

.task-status.finished {
  color: #13a593;
  background: #e9f8f5;
}

.recent-task-card h3 {
  margin: 10px 0 8px;
  overflow: hidden;
  color: #111827;
  font-size: 15px;
  font-weight: 700;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-task-card p {
  margin: 0;
  color: #6b7280;
  font-size: 13px;
  line-height: 1.45;
}

.task-rate-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 16px;
  color: #6b7280;
  font-size: 13px;
}

.task-rate-row strong {
  color: #111827;
  font-size: 19px;
  font-weight: 700;
}

.progress-track {
  height: 6px;
  margin-top: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: #e5e7eb;
}

.progress-track span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #13b5a5;
}

.submitted-text {
  margin-top: 8px !important;
}

.side-card {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 22px 26px;
}

.todo-card {
  min-height: 318px;
}

.warning-card {
  min-height: 216px;
}

.ai-card {
  min-height: 286px;
}

.todo-item,
.warning-item,
.ai-item {
  width: 100%;
  border: 0;
  background: transparent;
  color: #374151;
  font-size: 14px;
  text-align: left;
}

.todo-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 28px;
}

.todo-label {
  min-width: 0;
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.todo-icon {
  width: 20px;
  height: 20px;
  border-radius: 5px;
  background: transparent;
}

.todo-icon svg {
  width: 19px;
  height: 19px;
}

.todo-icon.calendar {
  color: #c95d24;
}

.todo-icon.check {
  color: #f59e0b;
}

.todo-icon.warning {
  color: #ef4444;
}

.todo-item strong {
  color: #13a593;
  font-size: 17px;
  font-weight: 800;
}

.todo-item:hover,
.warning-item:hover,
.ai-item:hover {
  color: #13a593;
}

.warning-item {
  position: relative;
  min-height: 28px;
  padding-left: 18px;
  line-height: 1.45;
}

.warning-item::before {
  content: "";
  position: absolute;
  left: 2px;
  top: 12px;
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background: #ff4d4f;
}

.side-link {
  align-self: flex-end;
  margin-top: auto;
}

.ai-item {
  display: grid;
  grid-template-columns: 30px minmax(0, 1fr);
  gap: 12px;
  align-items: center;
  line-height: 1.45;
}

.ai-dot {
  width: 32px;
  height: 32px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 999px;
  color: #ffffff;
}

.ai-dot svg {
  width: 16px;
  height: 16px;
}

.ai-dot.green {
  background: #13b5a5;
}

.ai-dot.blue {
  background: #5b8def;
}

.ai-dot.purple {
  background: #8b7cf6;
}

.ai-dot.cyan {
  background: #2fbfbd;
}

.ai-item strong {
  color: #374151;
  font-weight: 700;
}

.workspace-body {
  min-height: 0;
  flex: 1;
  overflow: auto;
  background: #f5f7f8;
}

@media (max-width: 1380px) {
  .workbench-grid {
    grid-template-columns: minmax(0, 1fr) 330px;
  }

  .kpi-grid,
  .recent-task-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 1100px) {
  .workbench-grid {
    grid-template-columns: 1fr;
  }

  .workbench-side {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .quick-list {
    grid-template-columns: repeat(5, minmax(120px, 1fr));
    overflow-x: auto;
  }
}
/* Compact viewport fit: keep the workbench visible at 100% browser zoom. */
.workbench-page {
  height: 100%;
  min-height: 0;
  padding: 20px 24px 14px;
  box-sizing: border-box;
}

.workbench-grid {
  height: 100%;
  min-height: 0;
  gap: 12px;
}

.workbench-main,
.workbench-side {
  height: 100%;
  min-height: 0;
  gap: 12px;
}

.welcome-panel {
  flex: 0 0 clamp(108px, 14vh, 132px);
  height: auto;
  padding: 16px 34px;
}

.welcome-copy h1 {
  margin-bottom: 8px;
  font-size: 25px;
}

.welcome-copy p {
  line-height: 1.5;
}

.welcome-illustration {
  width: 178px;
  height: 88px;
  flex-basis: 178px;
}

.illustration-sheet {
  top: 0;
  width: 70px;
  height: 82px;
}

.illustration-folder {
  width: 72px;
  height: 56px;
}

.kpi-grid {
  gap: 12px;
}

.kpi-card {
  height: clamp(92px, 11vh, 110px);
  padding: 14px 20px;
  gap: 18px;
}

.kpi-icon {
  width: 52px;
  height: 52px;
}

.kpi-icon svg,
.quick-icon svg {
  width: 24px;
  height: 24px;
}

.kpi-content {
  gap: 5px;
}

.kpi-value strong {
  font-size: 26px;
}

.quick-panel {
  padding: 16px 28px 18px;
}

.quick-list {
  margin-top: 10px;
}

.quick-entry {
  height: clamp(66px, 8.5vh, 78px);
  gap: 8px;
}

.quick-icon {
  width: 44px;
  height: 44px;
}

.recent-panel {
  flex: 1 1 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 16px 28px 18px;
}

.recent-task-grid {
  flex: 1 1 0;
  min-height: 0;
  gap: 12px;
  margin-top: 12px;
}

.recent-task-card {
  min-height: 0;
  padding: 12px 14px;
}

.task-status {
  height: 22px;
  font-size: 12px;
}

.recent-task-card h3 {
  margin: 8px 0 6px;
  font-size: 14px;
}

.recent-task-card p,
.task-rate-row {
  font-size: 12px;
}

.task-rate-row {
  margin-top: 12px;
}

.task-rate-row strong {
  font-size: 18px;
}

.progress-track {
  height: 5px;
  margin-top: 6px;
}

.submitted-text {
  margin-top: 6px !important;
}

.side-card {
  gap: 10px;
  min-height: 0;
  padding: 16px 24px;
}

.todo-card {
  min-height: 0;
  flex: 0 0 clamp(212px, 26vh, 260px);
}

.warning-card {
  min-height: 0;
  flex: 0 0 clamp(176px, 22vh, 214px);
}

.ai-card {
  min-height: 0;
  flex: 1 1 0;
}

.todo-item {
  min-height: 26px;
}

.warning-item {
  min-height: 24px;
}

.ai-item {
  grid-template-columns: 28px minmax(0, 1fr);
  gap: 10px;
  line-height: 1.35;
}

.ai-dot {
  width: 28px;
  height: 28px;
}

.workspace-body {
  overflow: hidden;
}

@media (max-width: 1380px) {
  .kpi-grid,
  .recent-task-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
/* Balanced desktop layout: distribute height across sections without stretching the bottom cards. */
.workbench-page {
  padding: 24px 24px 18px;
}

.workbench-grid {
  align-items: start;
  gap: 14px;
}

.workbench-main,
.workbench-side {
  height: auto;
  gap: 14px;
}

.welcome-panel {
  flex: 0 0 auto;
  height: clamp(148px, 16vh, 166px);
  padding: 22px 34px;
}

.welcome-copy h1 {
  margin-bottom: 12px;
  font-size: 28px;
}

.welcome-copy p {
  font-size: 14px;
  line-height: 1.65;
}

.welcome-illustration {
  width: 210px;
  height: 104px;
  flex-basis: 210px;
}

.illustration-sheet {
  top: 4px;
  width: 82px;
  height: 94px;
}

.illustration-folder {
  width: 82px;
  height: 66px;
}

.kpi-grid {
  gap: 14px;
}

.kpi-card {
  height: clamp(122px, 13vh, 136px);
  padding: 22px 22px;
}

.kpi-icon {
  width: 58px;
  height: 58px;
}

.kpi-value strong {
  font-size: 30px;
}

.quick-panel {
  padding: 22px 28px 26px;
}

.quick-list {
  margin-top: 16px;
}

.quick-entry {
  height: clamp(96px, 10.5vh, 112px);
  gap: 12px;
}

.quick-icon {
  width: 54px;
  height: 54px;
}

.recent-panel {
  flex: 0 0 auto;
  min-height: 0;
  padding: 20px 28px 24px;
}

.recent-task-grid {
  flex: 0 0 auto;
  align-items: start;
  gap: 14px;
  margin-top: 16px;
}

.recent-task-card {
  height: 238px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 16px 16px;
}

.recent-task-card h3 {
  margin: 12px 0 8px;
  font-size: 15px;
}

.recent-task-card p,
.task-rate-row {
  font-size: 13px;
}

.task-rate-row {
  margin-top: auto;
}

.task-rate-row strong {
  font-size: 20px;
}

.progress-track {
  height: 6px;
  margin-top: 8px;
}

.submitted-text {
  margin-top: 10px !important;
}

.side-card {
  gap: 14px;
  padding: 20px 26px;
}

.todo-card {
  flex: 0 0 auto;
  height: 260px;
}

.warning-card {
  flex: 0 0 auto;
  height: 226px;
}

.ai-card {
  flex: 0 0 auto;
  height: 314px;
}

.todo-item {
  min-height: 30px;
}

.warning-item {
  min-height: 28px;
}

.ai-item {
  grid-template-columns: 30px minmax(0, 1fr);
  gap: 12px;
  line-height: 1.5;
}

.ai-dot {
  width: 30px;
  height: 30px;
}

.side-link {
  margin-top: 4px;
}

@media (max-height: 850px) {
  .workbench-page {
    padding-top: 20px;
    padding-bottom: 12px;
  }

  .workbench-grid,
  .workbench-main,
  .workbench-side {
    gap: 10px;
  }

  .welcome-panel {
    height: 124px;
    padding-top: 16px;
    padding-bottom: 16px;
  }

  .kpi-card {
    height: 104px;
    padding-top: 14px;
    padding-bottom: 14px;
  }

  .quick-panel {
    padding-top: 16px;
    padding-bottom: 18px;
  }

  .quick-entry {
    height: 76px;
  }

  .recent-panel {
    padding-top: 16px;
    padding-bottom: 18px;
  }

  .recent-task-grid {
    margin-top: 12px;
  }

  .recent-task-card {
    height: 198px;
    padding-top: 12px;
    padding-bottom: 12px;
  }

  .todo-card {
    height: 220px;
  }

  .warning-card {
    height: 190px;
  }

  .ai-card {
    height: 250px;
  }
}
/* Proportional polish: align both column bottoms without stretching task cards. */
.workbench-page {
  padding: 24px 24px 16px;
}

.workbench-grid {
  align-items: start;
  gap: 14px;
}

.workbench-main,
.workbench-side {
  height: auto;
  gap: 14px;
}

.welcome-panel {
  height: 178px;
  padding: 26px 34px;
}

.welcome-copy h1 {
  margin-bottom: 14px;
  font-size: 30px;
}

.welcome-illustration {
  width: 220px;
  height: 112px;
  flex-basis: 220px;
}

.kpi-card {
  height: 132px;
  padding: 22px 24px;
}

.quick-panel {
  padding: 22px 28px 24px;
}

.quick-entry {
  height: 108px;
}

.recent-panel {
  height: 286px;
  flex: 0 0 auto;
  padding: 18px 28px 20px;
}

.recent-task-grid {
  flex: 0 0 auto;
  margin-top: 14px;
}

.recent-task-card {
  height: 206px;
  padding: 14px 16px;
}

.task-status {
  align-self: flex-start;
  width: fit-content;
  min-width: 0;
  height: 24px;
  padding: 0 9px;
  line-height: 24px;
}

.recent-task-card h3 {
  margin: 10px 0 8px;
}

.task-rate-row {
  margin-top: auto;
}

.submitted-text {
  margin-top: 8px !important;
}

.todo-card {
  height: 250px;
}

.warning-card {
  height: 220px;
}

.ai-card {
  height: 326px;
}

.side-link {
  margin-top: auto;
}

@media (max-height: 850px) {
  .welcome-panel {
    height: 134px;
    padding-top: 18px;
    padding-bottom: 18px;
  }

  .welcome-copy h1 {
    margin-bottom: 8px;
    font-size: 26px;
  }

  .kpi-card {
    height: 106px;
  }

  .quick-entry {
    height: 78px;
  }

  .recent-panel {
    height: 232px;
  }

  .recent-task-card {
    height: 158px;
  }

  .todo-card {
    height: 218px;
  }

  .warning-card {
    height: 186px;
  }

  .ai-card {
    height: 260px;
  }
}
/* Final height tuning: fit todo content, reduce AI blank space, and align column bottoms. */
.workbench-main,
.workbench-side {
  gap: 14px;
}

.recent-panel {
  height: 266px;
  padding: 18px 28px 18px;
}

.recent-task-grid {
  margin-top: 12px;
}

.recent-task-card {
  height: 188px;
  padding: 12px 16px;
}

.task-status {
  align-self: flex-start;
  width: max-content;
  max-width: 100%;
  height: 22px;
  padding: 0 9px;
  line-height: 22px;
  white-space: nowrap;
}

.recent-task-card h3 {
  margin: 9px 0 7px;
}

.task-rate-row {
  margin-top: auto;
}

.progress-track {
  margin-top: 6px;
}

.submitted-text {
  margin-top: 7px !important;
}

.side-card {
  gap: 12px;
  padding: 18px 26px;
}

.todo-card {
  height: 286px;
}

.todo-item {
  min-height: 32px;
}

.warning-card {
  height: 218px;
}

.ai-card {
  height: 278px;
}

.ai-item {
  line-height: 1.42;
}

.side-link {
  margin-top: auto;
}

@media (max-height: 850px) {
  .recent-panel {
    height: 258px;
    padding-top: 14px;
    padding-bottom: 16px;
  }

  .recent-task-card {
    height: 184px;
    padding-top: 11px;
    padding-bottom: 11px;
  }

  .todo-card {
    height: 244px;
  }

  .todo-item {
    min-height: 29px;
  }

  .warning-card {
    height: 182px;
  }

  .ai-card {
    height: 226px;
  }

  .side-card {
    gap: 10px;
    padding-top: 15px;
    padding-bottom: 15px;
  }
}

.warning-empty {
  flex: 1;
  min-height: 104px;
  display: grid;
  align-content: center;
  justify-items: center;
  gap: 8px;
  border: 1px dashed #d9e2e8;
  border-radius: 10px;
  background: #fbfcfd;
  color: #6b7280;
  text-align: center;
}

.warning-empty strong {
  color: #111827;
  font-size: 15px;
  font-weight: 700;
}

.warning-empty span {
  font-size: 13px;
}
/* Right-column teaching activity fill: keep the original layout and use the lower blank area. */
.activity-card {
  height: 278px;
  flex: 0 0 auto;
  overflow: hidden;
}

.activity-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.activity-item {
  width: 100%;
  min-height: 40px;
  display: grid;
  grid-template-columns: 8px minmax(0, 1fr);
  align-items: center;
  gap: 10px;
  border: 0;
  background: transparent;
  color: #374151;
  font-size: 13px;
  line-height: 1.45;
  text-align: left;
}

.activity-item:hover {
  color: #13a593;
}

.activity-dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  background: #13b5a5;
}

.activity-item span:last-child {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-height: 850px) {
  .activity-card {
    height: 226px;
  }

  .activity-item {
    min-height: 34px;
  }
}
</style>
