<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowLeft,
  ArrowRight,
  Bell,
  CaretBottom,
  ChatDotRound,
  CircleCheckFilled,
  Connection,
  FolderOpened,
  List,
  MagicStick,
  Memo,
  Reading,
  Refresh,
  TrendCharts,
  VideoPlay,
} from '@element-plus/icons-vue'
import { aiChat } from '../../api/ai'
import { joinByInviteCode } from '../../api/classes'
import { getResources } from '../../api/resources'
import { getContinueLearning, getStudentReport, getStudentReminders, getStudentTasks } from '../../api/student'
import { ElMessage } from 'element-plus'
import type { CourseResource } from '../../api/resources'
import type { ContinueLearning, Reminder, StudentReport, StudentTaskSummary } from '../../api/student'

const inviteCode = ref('')
const joinLoading = ref(false)
const joinDialogVisible = ref(false)
const reportData = ref<StudentReport | null>(null)

const resourcesLoading = ref(true)
const resources = ref<CourseResource[]>([])
const remindersLoading = ref(true)
const reminders = ref<Reminder[]>([])
const homeTasks = ref<StudentTaskSummary[]>([])
const homeTasksLoading = ref(true)
const continueLearning = ref<ContinueLearning>({})
const continueLoading = ref(true)
const aiAskLoading = ref(false)
const router = useRouter()
const aiSuggestedQuestion = '我最近的学习情况有什么需要注意的？'
const aiHomeReplyKey = 'student-home-ai-reply'

const resourceTypeMeta: Record<string, { label: string; icon: typeof VideoPlay; color: string }> = {
  PPT: { label: '课件', icon: Reading, color: 'blue-solid' },
  PDF: { label: '文档', icon: List, color: 'green-solid' },
  DOC: { label: '文档', icon: List, color: 'green-solid' },
  CODE: { label: '代码', icon: Memo, color: 'orange-solid' },
  LINK: { label: '链接', icon: ChatDotRound, color: 'blue-solid' },
}

function formatSize(bytes: number | null): string {
  if (!bytes) return ''
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
}

function formatTime(dateStr: string | null): string {
  if (!dateStr) return ''
  return dateStr.replace('T', ' ').slice(2, 16)
}

async function fetchResources() {
  resourcesLoading.value = true
  try {
    const res = await getResources({ pageSize: 5 })
    resources.value = res.data.records
  } catch {
    // handled by interceptor
  } finally {
    resourcesLoading.value = false
  }
}

const reminderMeta: Record<string, { color: string; icon: typeof TrendCharts; timeColor: string }> = {
  GRADE: { color: 'green', icon: TrendCharts, timeColor: '' },
  TASK_DUE: { color: 'orange', icon: Memo, timeColor: 'highlight-orange' },
  RESOURCE: { color: 'blue', icon: Reading, timeColor: '' },
  QA_REPLY: { color: 'blue', icon: ChatDotRound, timeColor: '' },
}

function formatReminderTime(time: string): string {
  if (!time) return ''
  const d = new Date(time)
  const now = new Date()
  const diffMs = d.getTime() - now.getTime()
  const diffHours = Math.round(diffMs / (1000 * 60 * 60))
  if (diffHours > 0 && diffHours < 48) {
    return `明天 ${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')} 截止`
  }
  if (diffHours > -24 && diffHours <= 0) {
    return `今天 ${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')}`
  }
  return `${(d.getMonth() + 1).toString().padStart(2, '0')}-${d.getDate().toString().padStart(2, '0')} ${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')}`
}

async function fetchReminders() {
  remindersLoading.value = true
  try {
    const res = await getStudentReminders()
    reminders.value = res.data
  } catch {
    // handled by interceptor
  } finally {
    remindersLoading.value = false
  }
}

async function askAiFromHome() {
  if (aiAskLoading.value) return
  aiAskLoading.value = true
  try {
    const res = await aiChat(aiSuggestedQuestion)
    sessionStorage.setItem(aiHomeReplyKey, res.data.reply || '')
    await router.push({
      path: '/student/ai-assistant',
      query: {
        question: aiSuggestedQuestion,
        source: 'home',
      },
    })
  } catch {
    sessionStorage.removeItem(aiHomeReplyKey)
    await router.push({
      path: '/student/ai-assistant',
      query: {
        question: aiSuggestedQuestion,
      },
    })
  } finally {
    aiAskLoading.value = false
  }
}

const taskTypeMeta: Record<string, { color: string; icon: typeof Memo }> = {
  HOMEWORK: { color: 'orange', icon: Memo },
  EXAM: { color: 'blue', icon: List },
  READING: { color: 'blue', icon: Reading },
  VIDEO: { color: 'purple', icon: VideoPlay },
}

function formatDeadline(time: string | null): string {
  if (!time) return ''
  const d = new Date(time)
  const now = new Date()
  const diffMs = d.getTime() - now.getTime()
  const diffHours = Math.round(diffMs / (1000 * 60 * 60))
  if (diffHours < 0) return '已过期'
  if (diffHours < 24) return `今天 ${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')} 截止`
  if (diffHours < 48) return `明天 ${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')} 截止`
  return `${(d.getMonth() + 1).toString().padStart(2, '0')}-${d.getDate().toString().padStart(2, '0')} 截止`
}

const completedTaskCount = computed(() =>
  homeTasks.value.filter(t => t.studentStatus === 'GRADED' || t.studentStatus === 'SUBMITTED').length
)

const displayedHomeTasks = computed(() => homeTasks.value.slice(0, 5))

async function fetchHomeTasks() {
  homeTasksLoading.value = true
  try {
    const res = await getStudentTasks()
    homeTasks.value = res.data || []
  } catch {
    // handled by interceptor
  } finally {
    homeTasksLoading.value = false
  }
}

async function fetchContinueLearning() {
  continueLoading.value = true
  try {
    const res = await getContinueLearning()
    continueLearning.value = res.data || {}
  } catch {
    // handled by interceptor
  } finally {
    continueLoading.value = false
  }
}

const continueProgress = computed(() => Math.max(0, Math.min(100, continueLearning.value.progress ?? 0)))
const continueCourseName = computed(() => continueLearning.value.courseName || '')
const continueChapterTitle = computed(() => continueLearning.value.chapterTitle || '')
const continueLastLearn = computed(() => continueLearning.value.lastLearn ? `上次学习：${continueLearning.value.lastLearn}` : '')
const continueLink = computed(() => continueLearning.value.link || '/student/courses')
const hasContinueLearning = computed(() => Boolean(continueLearning.value.classId && continueLearning.value.videoId))

async function handleJoinClass() {
  if (!inviteCode.value.trim()) {
    ElMessage.warning('请输入邀请码')
    return
  }

  joinLoading.value = true
  try {
    const res = await joinByInviteCode(inviteCode.value.trim())
    ElMessage.success(`已加入班级课程：${res.data.className}`)
    inviteCode.value = ''
    joinDialogVisible.value = false
  } catch {
    // handled by interceptor
  } finally {
    joinLoading.value = false
  }
}

async function fetchReport() {
  try {
    const res = await getStudentReport()
    reportData.value = res.data
  } catch {
    // handled by interceptor
  }
}

onMounted(() => {
  fetchContinueLearning()
  fetchResources()
  fetchReminders()
  fetchHomeTasks()
  fetchReport()
})

const weekDays = ['一', '二', '三', '四', '五', '六', '日']

const calendarDays = computed(() => {
  const now = new Date()
  const year = now.getFullYear()
  const month = now.getMonth()
  const today = now.getDate()

  const firstDay = new Date(year, month, 1)
  let startDay = firstDay.getDay() - 1
  if (startDay < 0) startDay = 6

  const daysInMonth = new Date(year, month + 1, 0).getDate()
  const daysInPrevMonth = new Date(year, month, 0).getDate()

  const days: Array<{ date: number; isPrev?: boolean; isNext?: boolean; isActive?: boolean; hasEvent?: boolean }> = []

  for (let i = startDay - 1; i >= 0; i--) {
    days.push({ date: daysInPrevMonth - i, isPrev: true })
  }

  for (let d = 1; d <= daysInMonth; d++) {
    days.push({ date: d, isActive: d === today })
  }

  const remaining = 42 - days.length
  for (let d = 1; d <= remaining; d++) {
    days.push({ date: d, isNext: true })
  }

  return days
})

const calendarMonth = computed(() => {
  const now = new Date()
  return `${now.getFullYear()} 年 ${now.getMonth() + 1} 月`
})
</script>

<template>
  <div class="dashboard-wrapper">
    <div class="dashboard-left">
      <div class="grid-row-top">
        <div class="dash-card continue-card">
          <div class="card-header">
            <div class="card-title"><el-icon class="icon-blue"><VideoPlay /></el-icon> 继续学习</div>
            <RouterLink to="/student/courses" class="view-all">查看全部课程 <el-icon><ArrowRight /></el-icon></RouterLink>
          </div>
          <div class="continue-body" :class="{ 'is-empty': !continueLoading && !hasContinueLearning }">
            <div class="video-cover" :class="{ 'is-empty': !continueLoading && !hasContinueLearning, 'is-loading': continueLoading }">
              <template v-if="continueLoading">
                <div class="cover-state">
                  <el-icon><VideoPlay /></el-icon>
                  <span>同步中</span>
                </div>
              </template>
              <template v-else-if="hasContinueLearning">
                <div class="course-cover-mark">
                  <el-icon><Reading /></el-icon>
                </div>
                <div class="video-overlay-info">
                  <div class="video-title-overlay">{{ continueChapterTitle || '继续上次学习' }}</div>
                  <div class="video-time-overlay"><el-icon><Reading /></el-icon> {{ continueCourseName }}</div>
                </div>
              </template>
              <template v-else>
                <div class="cover-state">
                  <el-icon><VideoPlay /></el-icon>
                  <span>暂无学习记录</span>
                </div>
              </template>
            </div>

            <div class="course-details">
              <template v-if="continueLoading">
                <div class="tag-row">
                  <span class="course-tag">同步后端</span>
                </div>
                <h2 class="chapter-title">正在获取学习进度</h2>
                <p class="last-learn">正在同步你的课程学习记录...</p>
              </template>
              <template v-else-if="hasContinueLearning">
                <div class="tag-row">
                  <span class="course-tag">{{ continueCourseName || '课程学习' }}</span>
                </div>
                <h2 class="chapter-title">{{ continueChapterTitle || '继续上次学习' }}</h2>
                <p class="last-learn">{{ continueLastLearn || '继续完成当前课程内容' }}</p>
                <div class="progress-bar-wrapper">
                  <el-progress :percentage="continueProgress" :show-text="false" color="#3B6CFF" stroke-width="6" />
                  <span class="pct-text">{{ continueProgress }}%</span>
                </div>
              </template>
              <template v-else>
                <div class="tag-row">
                  <span class="course-tag">等待学习记录</span>
                </div>
                <h2 class="chapter-title">还没有可继续学习的课程</h2>
                <p class="last-learn">开始观看课程后，这里会自动同步进度。</p>
              </template>
              <RouterLink class="primary-btn continue-btn" :to="continueLink">
                <el-icon><VideoPlay /></el-icon> {{ hasContinueLearning ? '继续学习' : '去选课程' }}
              </RouterLink>
            </div>
          </div>
        </div>

        <div class="dash-card ai-assistant-card">
          <div class="card-header">
            <div class="card-title ai-text"><el-icon><MagicStick /></el-icon> AI 学习助理</div>
            <span class="ai-badge">在线问答</span>
          </div>
          <div class="ai-body">
            <p class="ai-message">
              课程卡住、作业没思路，或者想要复习建议，<br />
              都可以直接<span class="highlight-purple">问问他</span>。
            </p>
            <button class="ai-action-btn" type="button" :disabled="aiAskLoading" @click="askAiFromHome">
              <el-icon><MagicStick /></el-icon> {{ aiAskLoading ? '正在询问' : '问问他' }}
            </button>
          </div>
        </div>
      </div>

      <div class="grid-row-middle">
        <div class="dash-card task-center-card">
          <div class="card-header">
            <div class="card-title"><el-icon class="icon-dark"><Memo /></el-icon> 任务中心</div>
            <RouterLink to="/student/tasks" class="view-all">查看全部任务 <el-icon><ArrowRight /></el-icon></RouterLink>
          </div>
          <div class="task-list">
            <div v-if="homeTasksLoading" class="task-item">
              <div class="task-icon blue-bg"><el-icon><List /></el-icon></div>
              <div class="task-info">
                <h4>加载中...</h4>
                <p>正在获取任务列表</p>
              </div>
            </div>
            <template v-else>
              <RouterLink
                v-for="task in displayedHomeTasks"
                :key="task.id"
                class="task-item"
                :to="`/student/tasks/${task.id}`"
              >
                <div class="task-icon" :class="(taskTypeMeta[task.taskType]?.color || 'blue') + '-bg'">
                  <el-icon><component :is="taskTypeMeta[task.taskType]?.icon || Memo" /></el-icon>
                </div>
                <div class="task-info">
                  <h4>{{ task.taskTitle }}</h4>
                  <p>{{ task.taskType === 'HOMEWORK' ? '作业' : task.taskType === 'EXAM' ? '测验' : task.taskType === 'READING' ? '阅读' : '视频' }}</p>
                </div>
                <div class="task-action">
                  <span class="deadline-tag" :class="taskTypeMeta[task.taskType]?.color || 'orange'">{{ formatDeadline(task.deadlineAt) }}</span>
                  <el-icon class="arrow-icon"><ArrowRight /></el-icon>
                </div>
              </RouterLink>
              <p v-if="homeTasks.length === 0" class="empty-state-card">
                <el-icon><Memo /></el-icon>
                <span>暂无待办任务</span>
              </p>
            </template>
          </div>
          <div class="task-footer">
            <span class="completed-text"><el-icon class="text-success"><CircleCheckFilled /></el-icon> 已提交 <strong>{{ completedTaskCount }}</strong> 项</span>
            <el-icon><CaretBottom /></el-icon>
          </div>
        </div>

        <div class="dash-card progress-overview-card">
          <div class="card-header">
            <div class="card-title">课程进度概览</div>
          </div>
          <div class="progress-body">
            <div class="circle-chart">
              <el-progress type="circle" :percentage="reportData?.completionRate ?? 0" :width="120" color="#10B981" stroke-width="8">
                <template #default>
                  <div class="circle-inner">
                    <span class="circle-val">{{ reportData?.completionRate ?? 0 }}<small>%</small></span>
                    <span class="circle-lbl">任务完成率</span>
                  </div>
                </template>
              </el-progress>
            </div>
            <div class="stats-list">
              <div class="stat-item">
                <div class="stat-lbl"><div class="dot green"></div> 已完成任务</div>
                <div class="stat-val">{{ reportData?.completedTasks ?? 0 }} / {{ reportData?.totalTasks ?? 0 }}</div>
              </div>
              <div class="stat-item">
                <div class="stat-lbl"><div class="dot blue"></div> 学习时长</div>
                <div class="stat-val">
                  <span>{{ (reportData?.studyHours ?? 0).toFixed(1) }} <small>小时</small></span>
                </div>
              </div>
              <div class="stat-item">
                <div class="stat-lbl"><div class="dot green"></div> 平均成绩</div>
                <div class="stat-val">{{ reportData?.averageScore ?? 0 }} <small>分</small></div>
              </div>
            </div>
          </div>
          <div class="progress-footer">
            <RouterLink to="/student/courses">进入课程学习 <el-icon><ArrowRight /></el-icon></RouterLink>
          </div>
        </div>
      </div>

      <div class="dash-card resources-card">
        <div class="card-header">
          <div class="card-title">推荐资源</div>
          <RouterLink to="/student/resources" class="view-all">查看全部资源 <el-icon><ArrowRight /></el-icon></RouterLink>
        </div>
        <div class="resource-list">
          <div v-if="resourcesLoading" class="resource-item ghost-item">
            <div class="res-icon skeleton"></div>
            <div class="res-info skeleton-lines">
              <div class="s-line long"></div>
              <div class="s-line short"></div>
            </div>
          </div>
          <template v-else>
            <RouterLink
              v-for="res in resources"
              :key="res.id"
              class="resource-item"
              to="/student/resources"
            >
              <div class="res-icon" :class="resourceTypeMeta[res.resourceType]?.color || 'blue-solid'">
                <el-icon v-if="resourceTypeMeta[res.resourceType]?.icon"><component :is="resourceTypeMeta[res.resourceType].icon" /></el-icon>
                <span v-else>{{ resourceTypeMeta[res.resourceType]?.label?.[0] || 'R' }}</span>
              </div>
              <div class="res-info">
                <h4>{{ res.resourceTitle }}</h4>
                <p>{{ resourceTypeMeta[res.resourceType]?.label || res.resourceType }} · {{ formatSize(res.fileSize) }}</p>
                <p class="res-time">{{ formatTime(res.createdAt) }}</p>
              </div>
            </RouterLink>
            <p v-if="resources.length === 0" class="empty-state-card">
              <el-icon><FolderOpened /></el-icon>
              <span>暂无推荐资源</span>
            </p>
          </template>
        </div>
      </div>
    </div>

    <div class="dashboard-right">
      <div class="dash-card join-class-card">
        <div class="card-header">
          <div class="card-title"><el-icon class="icon-green"><Connection /></el-icon> 加入班级课程</div>
        </div>
        <p class="join-desc">输入教师提供的邀请码加入班级课程</p>
        <div class="join-input-row">
          <el-input
            v-model="inviteCode"
            placeholder="请输入邀请码"
            clearable
            class="invite-input"
            @keyup.enter="joinDialogVisible = true; handleJoinClass()"
          />
          <el-button type="primary" :loading="joinLoading" @click="handleJoinClass">
            加入
          </el-button>
        </div>
      </div>

      <div class="dash-card reminder-card">
        <div class="card-header">
          <div class="card-title">学习提醒</div>
          <RouterLink to="/student/tasks" class="view-all">查看全部 <el-icon><ArrowRight /></el-icon></RouterLink>
        </div>
        <div class="timeline-container">
          <div class="timeline-line"></div>
          <div v-if="remindersLoading" class="timeline-item">
            <div class="tl-dot blue"></div>
            <div class="tl-icon blue-bg"><el-icon><Refresh /></el-icon></div>
            <div class="tl-content">
              <h4>加载中...</h4>
              <p>正在获取学习提醒</p>
            </div>
          </div>
          <template v-else>
            <RouterLink
              v-for="item in reminders"
              :key="item.type + item.time"
              class="timeline-item"
              :to="item.link"
            >
              <div class="tl-dot" :class="reminderMeta[item.type]?.color || 'blue'"></div>
              <div class="tl-icon" :class="(reminderMeta[item.type]?.color || 'blue') + '-bg'">
                <el-icon><component :is="reminderMeta[item.type]?.icon || Memo" /></el-icon>
              </div>
              <div class="tl-content">
                <h4>{{ item.title }}</h4>
                <p>{{ item.description }}</p>
                <span class="tl-time" :class="reminderMeta[item.type]?.timeColor || ''">{{ formatReminderTime(item.time) }}</span>
              </div>
            </RouterLink>
            <p v-if="reminders.length === 0" class="empty-state-card">
              <el-icon><Bell /></el-icon>
              <span>暂无学习提醒</span>
            </p>
          </template>
        </div>
        <RouterLink class="view-all-btn" to="/student/tasks">查看全部提醒 <el-icon><ArrowRight /></el-icon></RouterLink>
      </div>

      <div class="dash-card calendar-card">
        <div class="cal-header">
          <div class="card-title">学习日历</div>
          <div class="cal-controls">
            <span class="month-txt">{{ calendarMonth }}</span>
            <div class="arrows">
              <button type="button"><el-icon><ArrowLeft /></el-icon></button>
              <button type="button"><el-icon><ArrowRight /></el-icon></button>
            </div>
          </div>
        </div>
        <div class="cal-grid">
          <div v-for="day in weekDays" :key="day" class="weekday">{{ day }}</div>
          <div
            v-for="(day, index) in calendarDays"
            :key="index"
            class="cal-day"
            :class="{ 'prev-month': day.isPrev, 'next-month': day.isNext, 'is-active': day.isActive }"
          >
            {{ day.date }}
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.dashboard-wrapper {
  flex: 1;
  display: flex;
  gap: 20px;
  width: 100%;
  max-width: 1400px;
  min-height: min-content;
  margin: 0 auto;
}

.dashboard-left {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  min-width: 0;
}

.dashboard-right {
  width: 320px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.dash-card {
  padding: 20px;
  border: 1px solid rgba(0, 0, 0, 0.02);
  border-radius: var(--border-radius-lg);
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
}

.join-class-card {
  border-color: #e0f2fe;
  background: linear-gradient(135deg, #f0f9ff 0%, #ffffff 100%);
}

.icon-green {
  color: #10b981;
}

.join-desc {
  margin: 0 0 12px 0;
  color: var(--text-secondary);
  font-size: 13px;
}

.join-input-row {
  display: flex;
  gap: 8px;
}

.invite-input {
  flex: 1;
}

.join-input-row .el-button {
  flex-shrink: 0;
}

.card-header,
.cal-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}

.card-title {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text-main);
  font-size: 16px;
  font-weight: 600;
}

.view-all,
.progress-footer a {
  display: flex;
  align-items: center;
  gap: 2px;
  color: var(--text-secondary);
  font-size: 13px;
  text-decoration: none;
}

.task-item,
.resource-item,
.timeline-item,
.primary-btn,
.ai-action-btn,
.view-all-btn {
  color: inherit;
  text-decoration: none;
}

.view-all:hover,
.progress-footer a:hover {
  color: var(--primary-color);
}

.primary-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: white;
  border: none;
  border-radius: 8px;
  background: var(--primary-color);
  cursor: pointer;
  font-weight: 500;
  transition: 0.2s;
}

.primary-btn:hover {
  background: var(--primary-hover);
}

.grid-row-top {
  display: grid;
  grid-template-columns: 1.8fr 1fr;
  gap: 20px;
}

.continue-body {
  display: flex;
  align-items: stretch;
  gap: 20px;
}

.continue-body.is-empty {
  align-items: center;
}

.video-cover {
  position: relative;
  width: 220px;
  height: 156px;
  flex-shrink: 0;
  overflow: hidden;
  border-radius: 12px;
  background: linear-gradient(135deg, #1e1b4b, #312e81);
}

.video-cover.is-loading,
.video-cover.is-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px dashed #c7d2fe;
  background: #f8fbff;
}

.video-cover::after {
  content: "";
  position: absolute;
  bottom: -30px;
  left: -20%;
  z-index: 1;
  width: 140%;
  height: 90px;
  background: radial-gradient(ellipse at top, transparent 40%, rgba(255, 40, 100, 0.2) 100%);
  filter: blur(10px);
}

.video-cover.is-loading::after,
.video-cover.is-empty::after {
  display: none;
}

.cover-state {
  position: relative;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--primary-color);
  font-size: 14px;
  font-weight: 600;
}

.cover-state .el-icon {
  font-size: 18px;
}

.course-cover-mark {
  position: absolute;
  top: 18px;
  right: 18px;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  color: rgba(255, 255, 255, 0.78);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.12);
}

.course-cover-mark .el-icon {
  font-size: 22px;
}

.video-overlay-info {
  position: absolute;
  bottom: 0;
  left: 0;
  z-index: 2;
  width: 100%;
  padding: 20px 16px 12px;
  box-sizing: border-box;
}

.video-title-overlay {
  margin-bottom: 4px;
  color: white;
  font-size: 20px;
  font-weight: 600;
}

.video-time-overlay {
  display: flex;
  align-items: center;
  gap: 4px;
  color: rgba(255, 255, 255, 0.8);
  font-size: 12px;
}

.course-details {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.course-tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  color: var(--text-regular);
  border-radius: 6px;
  background: #f1f5f9;
  font-size: 12px;
  font-weight: 500;
}

.course-tag.small {
  padding: 2px 8px;
  border: 1px solid var(--border-color);
  background: #f8fafc;
}

.py-icon {
  width: 14px;
  height: 14px;
}

.chapter-title {
  margin: 0 0 6px;
  color: var(--text-main);
  font-size: 18px;
  font-weight: 600;
}

.last-learn {
  margin: 0 0 12px;
  color: var(--text-secondary);
  font-size: 13px;
}

.progress-bar-wrapper {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

.progress-bar-wrapper .el-progress {
  flex: 1;
}

.pct-text {
  color: var(--text-regular);
  font-size: 14px;
  font-weight: 600;
}

.continue-btn {
  width: 130px;
  padding: 8px 0;
  font-size: 14px;
}

.ai-assistant-card {
  display: flex;
  flex-direction: column;
  border-color: #ede9fe;
  background: linear-gradient(145deg, #f9f7ff 0%, #ffffff 100%);
}

.ai-text {
  color: var(--ai-purple);
}

.ai-badge {
  padding: 2px 8px;
  color: var(--ai-purple);
  border-radius: 12px;
  background: #f3e8ff;
  font-size: 12px;
  font-weight: 500;
}

.ai-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.ai-message {
  margin: 0 0 16px;
  color: var(--text-main);
  font-size: 13px;
  line-height: 1.6;
}

.highlight-purple {
  color: var(--ai-purple);
  font-weight: 600;
}

.ai-action-btn {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 10px;
  color: white;
  border: none;
  border-radius: 8px;
  background: linear-gradient(90deg, #a855f7, #8b5cf6);
  box-shadow: 0 4px 12px rgba(139, 92, 246, 0.2);
  cursor: pointer;
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
}

.grid-row-middle {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
}

.task-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 12px;
}

.task-item {
  display: flex;
  align-items: center;
  padding: 12px 14px;
  border: 1px solid var(--border-color);
  border-radius: 12px;
  background: #fcfdfe;
  color: inherit;
  text-decoration: none;
}

.task-item:hover {
  border-color: #dce5ff;
  background: #f8fbff;
}

.task-icon {
  width: 36px;
  height: 36px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-right: 14px;
  border-radius: 10px;
  font-size: 18px;
}

.orange-bg {
  color: var(--warning-color);
  background: #fff7ed;
}

.blue-bg {
  color: var(--primary-color);
  background: #eff6ff;
}

.task-info {
  flex: 1;
}

.task-info h4,
.res-info h4,
.tl-content h4 {
  margin: 0 0 4px;
  color: var(--text-main);
  font-size: 14px;
  font-weight: 600;
}

.task-info p,
.res-info p,
.tl-content p {
  margin: 0;
  color: var(--text-secondary);
  font-size: 12px;
}

.task-action {
  display: flex;
  align-items: center;
  gap: 10px;
}

.deadline-tag {
  padding: 3px 6px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 500;
}

.deadline-tag.orange {
  color: var(--warning-color);
  border: 1px solid #ffedd5;
  background: #fff7ed;
}

.primary-btn.small {
  padding: 5px 14px;
  font-size: 12px;
}

.task-footer {
  display: flex;
  justify-content: space-between;
  padding-top: 12px;
  border-top: 1px solid var(--border-color);
  color: var(--text-regular);
  font-size: 13px;
}

.text-success {
  color: var(--success-color);
}

.progress-body {
  display: flex;
  align-items: center;
  gap: 20px;
  margin-bottom: 12px;
}

.circle-chart {
  flex-shrink: 0;
}

.circle-inner {
  display: flex;
  flex-direction: column;
  align-items: center;
}

.circle-val {
  color: var(--text-main);
  font-size: 24px;
  font-weight: bold;
}

.circle-lbl {
  margin-top: 2px;
  color: var(--text-secondary);
  font-size: 11px;
}

.stats-list {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.stat-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 8px;
  border-bottom: 1px solid #f1f5f9;
}

.stat-lbl {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--text-regular);
  font-size: 12px;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.dot.green {
  background: var(--success-color);
}

.dot.blue {
  background: var(--primary-color);
}

.stat-val {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
}

.stat-val.dual {
  flex-direction: column;
  align-items: flex-end;
  gap: 0;
}

.tag.green,
.status-tag.green {
  color: var(--success-color);
  background: #ecfdf5;
}

.tag.green {
  padding: 2px 4px;
  border-radius: 4px;
  font-size: 10px;
}

.progress-footer {
  display: flex;
  justify-content: center;
  padding-top: 12px;
  border-top: 1px solid var(--border-color);
}

.resources-card,
.calendar-card {
  flex: 1;
  display: flex;
  flex-direction: column;
}

.resource-list {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
}

.resource-item {
  position: relative;
  display: flex;
  align-items: center;
  padding: 12px;
  border: 1px solid var(--border-color);
  border-radius: 10px;
  color: inherit;
  text-decoration: none;
}

.resource-item:not(.ghost-item):hover {
  border-color: #dce5ff;
  background: #f8fbff;
}

.res-icon {
  width: 38px;
  height: 38px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-right: 12px;
  color: white;
  border-radius: 8px;
  font-size: 18px;
  font-weight: bold;
}

.blue-solid {
  background: #3b82f6;
}

.purple-solid {
  background: #a855f7;
}

.green-solid {
  background: #22c55e;
}

.orange-solid {
  background: #f97316;
}

.empty-hint {
  padding: 30px 0;
  text-align: center;
  color: #94a3b8;
  font-size: 13px;
}

.empty-state-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 36px 20px;
  margin: 8px 0;
  border-radius: 12px;
  background: #f8fafc;
  border: 1px dashed #e2e8f0;
  color: #94a3b8;
  font-size: 13px;
}

.empty-state-card .el-icon {
  font-size: 28px;
  color: #cbd5e1;
}

.status-tag {
  position: absolute;
  right: 12px;
  bottom: 12px;
  padding: 2px 6px;
  border: 1px solid #d1fae5;
  border-radius: 4px;
  font-size: 10px;
}

.ghost-item {
  border-color: transparent;
  background: linear-gradient(90deg, #f8fafc 0%, #f1f5f9 50%, #f8fafc 100%);
}

.skeleton {
  background: #e2e8f0;
}

.skeleton-lines {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.s-line {
  height: 10px;
  border-radius: 4px;
  background: #e2e8f0;
}

.s-line.long {
  width: 80%;
}

.s-line.short {
  width: 40%;
}

.timeline-container {
  position: relative;
  margin-bottom: 16px;
  padding-left: 16px;
}

.timeline-line {
  position: absolute;
  left: 19px;
  top: 10px;
  bottom: 10px;
  z-index: 1;
  width: 2px;
  background: #e2e8f0;
}

.timeline-item {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: flex-start;
  margin-bottom: 20px;
  color: inherit;
  text-decoration: none;
}

.timeline-item:hover .tl-content h4 {
  color: var(--primary-color);
}

.tl-dot {
  position: absolute;
  left: 0;
  top: 12px;
  z-index: 3;
  width: 8px;
  height: 8px;
  border: 2px solid white;
  border-radius: 50%;
}

.tl-dot.green {
  background: var(--success-color);
}

.tl-dot.orange {
  background: var(--warning-color);
}

.tl-dot.blue {
  background: var(--primary-color);
}

.tl-icon {
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-left: 16px;
  margin-right: 12px;
  border-radius: 50%;
  font-size: 14px;
}

.green-bg {
  color: var(--success-color);
  background: #ecfdf5;
}

.tl-content p {
  margin-bottom: 4px;
  color: var(--text-regular);
}

.tl-time {
  color: var(--text-secondary);
  font-size: 11px;
}

.highlight-orange {
  color: var(--warning-color);
  font-weight: 500;
}

.view-all-btn {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 10px;
  color: var(--text-regular);
  border: 1px solid var(--border-color);
  border-radius: 8px;
  background: transparent;
  cursor: pointer;
  font-size: 12px;
  text-decoration: none;
}

.cal-controls {
  display: flex;
  align-items: center;
  gap: 10px;
}

.month-txt {
  font-size: 13px;
  font-weight: 600;
}

.arrows {
  display: flex;
  gap: 4px;
}

.arrows button {
  width: 22px;
  height: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--border-color);
  border-radius: 4px;
  background: transparent;
  cursor: pointer;
}

.cal-grid {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 6px 0;
  margin: auto 0;
  text-align: center;
}

.weekday {
  margin-bottom: 6px;
  color: var(--text-secondary);
  font-size: 11px;
}

.cal-day {
  position: relative;
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 0 auto;
  color: var(--text-main);
  border-radius: 50%;
  cursor: pointer;
  font-size: 12px;
}

.cal-day.prev-month,
.cal-day.next-month {
  color: var(--border-color);
}

.cal-day.is-active {
  color: white;
  background: var(--primary-color);
}

.event-dot {
  position: absolute;
  bottom: 2px;
  left: 50%;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--success-color);
  transform: translateX(-50%);
}

.cal-day.is-active .event-dot {
  background: white;
}

@media (max-width: 1180px) {
  .dashboard-wrapper {
    flex-direction: column;
  }

  .dashboard-right {
    width: 100%;
  }
}
</style>
