<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  Clock,
  DocumentChecked,
  EditPen,
  Files,
  Search,
  Select,
  Timer,
  UploadFilled,
  Warning,
  ArrowRight
} from '@element-plus/icons-vue'
import { getStudentTasks, type StudentTaskSummary } from '../../api/student'

type TaskStatus = 'pending' | 'progress' | 'submitted' | 'done' | 'overdue'
type TaskType = 'homework' | 'quiz' | 'reading' | 'video' | 'checkin' | 'upload'

interface DisplayTask {
  id: number
  title: string
  course: string
  chapter: string
  type: TaskType
  status: TaskStatus
  deadline: string
  description: string
  score?: number
  totalScore?: number
  submittedAt?: string
}

const loading = ref(false)
const tasks = ref<DisplayTask[]>([])
const activeFilter = ref<'all' | TaskStatus>('all')
const searchText = ref('')

const filters = [
  { label: '全部任务', value: 'all' },
  { label: '待完成', value: 'pending' },
  { label: '进行中', value: 'progress' },
  { label: '已提交', value: 'submitted' },
  { label: '已完成', value: 'done' },
  { label: '已逾期', value: 'overdue' },
] as const

const statusMeta = {
  pending: { label: '待完成', className: 'warning', action: '去完成' },
  progress: { label: '进行中', className: 'primary', action: '继续学习' },
  submitted: { label: '已提交', className: 'primary', action: '查看提交' },
  done: { label: '已完成', className: 'success', action: '查看反馈' },
  overdue: { label: '已逾期', className: 'danger', action: '申请补交' },
}

const typeMeta: Record<string, { label: string; icon: any; colorClass: string }> = {
  homework: { label: '作业', icon: EditPen, colorClass: 'bg-orange' },
  quiz: { label: '测验', icon: DocumentChecked, colorClass: 'bg-blue' },
  reading: { label: '阅读', icon: Files, colorClass: 'bg-purple' },
  video: { label: '视频', icon: Timer, colorClass: 'bg-cyan' },
  checkin: { label: '签到', icon: Select, colorClass: 'bg-green' },
  upload: { label: '报告', icon: UploadFilled, colorClass: 'bg-cyan' },
}

const apiTypeMap: Record<string, string> = {
  HOMEWORK: 'homework',
  EXAM: 'quiz',
  READING: 'reading',
  VIDEO: 'video',
  CHECKIN: 'checkin',
  REPORT: 'upload',
  PROJECT: 'upload',
}

const taskMetaPattern = /<!--TASK_META:[\s\S]*?-->/g

function cleanTaskDescription(description?: string | null) {
  return (description || '').replace(taskMetaPattern, '').trim()
}

function resolveChapterTitle(apiTask: StudentTaskSummary): string {
  if (apiTask.chapterTitle) return String(apiTask.chapterTitle)
  const nodes = apiTask.courseInfo?.catalogNodes
  if (!Array.isArray(nodes) || !apiTask.catalogNodeId) return ''
  const matched = nodes.find((node) => {
    if (!node || typeof node !== 'object') return false
    return String((node as Record<string, unknown>).id) === String(apiTask.catalogNodeId)
  }) as Record<string, unknown> | undefined
  return matched?.title ? String(matched.title) : ''
}

function formatDeadline(dateStr?: string | null): string {
  if (!dateStr) return '无截止时间'
  const date = new Date(dateStr)
  const now = new Date()
  const diff = date.getTime() - now.getTime()
  const hours = Math.floor(diff / (1000 * 60 * 60))
  const days = Math.floor(hours / 24)

  if (diff < 0) return '已截止'
  if (hours < 1) return '即将截止'
  if (hours < 24) return `${hours} 小时后截止`
  if (days < 7) return `${days} 天后截止`
  return date.toLocaleDateString('zh-CN', { month: '2-digit', day: '2-digit' })
}

function mapTask(apiTask: StudentTaskSummary): DisplayTask {
  const type = apiTypeMap[apiTask.taskType] ?? 'homework'
  const now = new Date()
  const start = apiTask.startAt ? new Date(apiTask.startAt) : null
  const deadline = apiTask.deadlineAt ? new Date(apiTask.deadlineAt) : null
  let status: TaskStatus = 'pending'
  if (apiTask.studentStatus === 'GRADED') {
    status = 'done'
  } else if (apiTask.studentStatus === 'SUBMITTED') {
    status = 'submitted'
  } else if (apiTask.studentStatus === 'OVERDUE' || (deadline && deadline < now)) {
    status = 'overdue'
  } else if (!start || start <= now) {
    status = 'progress'
  }

  const courseInfo = apiTask.courseInfo || {}
  const courseName = String(courseInfo.courseName || apiTask.className || '未知课程')

  return {
    id: apiTask.id,
    title: apiTask.taskTitle,
    course: courseName,
    chapter: resolveChapterTitle(apiTask),
    type: type as TaskType,
    status,
    deadline: formatDeadline(apiTask.deadlineAt),
    description: cleanTaskDescription(apiTask.description),
    score: apiTask.studentStatus === 'GRADED' && apiTask.score !== undefined && apiTask.score !== null ? Number(apiTask.score) : undefined,
    totalScore: apiTask.totalScore === undefined || apiTask.totalScore === null ? undefined : Number(apiTask.totalScore),
    submittedAt: apiTask.submittedAt,
  }
}

async function fetchTasks() {
  loading.value = true
  try {
    const res = await getStudentTasks()
    tasks.value = (res.data || []).map(mapTask)
  } catch {
    // error handled by interceptor
  } finally {
    loading.value = false
  }
}

const filteredTasks = computed(() => {
  return tasks.value.filter((task) => {
    const matchesStatus = activeFilter.value === 'all' || task.status === activeFilter.value
    const keyword = searchText.value.trim()
    const matchesSearch =
      keyword === '' ||
      task.title.includes(keyword) ||
      task.course.includes(keyword) ||
      task.chapter.includes(keyword)

    return matchesStatus && matchesSearch
  })
})

const taskStats = computed(() => ({
  pending: tasks.value.filter((task) => task.status === 'pending').length,
  progress: tasks.value.filter((task) => task.status === 'progress').length,
  submitted: tasks.value.filter((task) => task.status === 'submitted' || task.status === 'done').length,
  overdue: tasks.value.filter((task) => task.status === 'overdue').length,
}))

function taskRoute(task: DisplayTask) {
  return task.type === 'quiz' ? `/student/tasks/${task.id}/quiz` : `/student/tasks/${task.id}`
}

onMounted(fetchTasks)
</script>

<template>
  <section class="wenshu-task-container">
    <header class="task-dashboard">
      <div class="dashboard-intro">
        <h1 class="page-title">今日学习目标</h1>
        <p class="page-desc">AI 已为您按截止时间和优先级整理了学习任务，高效完成每一天。</p>
      </div>

      <div class="stats-grid">
        <div class="stat-card">
          <div class="stat-icon warning-light"><el-icon><Timer /></el-icon></div>
          <div class="stat-info">
            <span class="stat-val">{{ taskStats.pending }}</span>
            <span class="stat-lbl">待完成</span>
          </div>
        </div>
        <div class="stat-card">
          <div class="stat-icon primary-light"><el-icon><Clock /></el-icon></div>
          <div class="stat-info">
            <span class="stat-val">{{ taskStats.progress }}</span>
            <span class="stat-lbl">进行中</span>
          </div>
        </div>
        <div class="stat-card">
          <div class="stat-icon success-light"><el-icon><Select /></el-icon></div>
          <div class="stat-info">
            <span class="stat-val">{{ taskStats.submitted }}</span>
            <span class="stat-lbl">已提交</span>
          </div>
        </div>
        <div class="stat-card">
          <div class="stat-icon danger-light"><el-icon><Warning /></el-icon></div>
          <div class="stat-info">
            <span class="stat-val">{{ taskStats.overdue }}</span>
            <span class="stat-lbl">已逾期</span>
          </div>
        </div>
      </div>
    </header>

    <div class="task-toolbar">
      <div class="segmented-control" aria-label="任务状态筛选">
        <button
          v-for="filter in filters"
          :key="filter.value"
          type="button"
          class="segment-btn"
          :class="{ 'is-active': activeFilter === filter.value }"
          @click="activeFilter = filter.value"
        >
          {{ filter.label }}
        </button>
      </div>

      <el-input v-model="searchText" class="capsule-search" placeholder="搜索任务、课程或章节" clearable>
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
    </div>

    <div class="task-list-wrapper">
      <div v-if="loading" class="skeleton-list">
        <article v-for="item in 4" :key="item" class="task-skeleton-card">
          <div class="skeleton-icon"></div>
          <div class="skeleton-content">
            <div class="skeleton-line title"></div>
            <div class="skeleton-line meta"></div>
            <div class="skeleton-line desc"></div>
          </div>
          <div class="skeleton-button"></div>
        </article>
      </div>

      <article 
        v-for="task in filteredTasks" 
        v-if="!loading && filteredTasks.length > 0"
        :key="task.id" 
        class="clean-task-card" 
        :class="['status-' + task.status]"
      >
        <div class="task-icon-box" :class="typeMeta[task.type].colorClass">
          <el-icon :size="24"><component :is="typeMeta[task.type].icon" /></el-icon>
        </div>

        <div class="task-content-body">
          <div class="task-title-row">
            <h2 class="task-title">{{ task.title }}</h2>
            <span class="status-chip" :class="statusMeta[task.status].className">
              {{ statusMeta[task.status].label }}
            </span>
          </div>
          
          <div class="task-meta-row">
            <span class="type-tag">{{ typeMeta[task.type].label }}</span>
            <span class="course-text">{{ task.course }}</span>
            <span v-if="task.chapter" class="divider">/</span>
            <span v-if="task.chapter" class="chapter-text">{{ task.chapter }}</span>
          </div>

          <p v-if="task.description" class="task-desc">{{ task.description }}</p>

          <div v-if="task.score !== undefined" class="task-score-line">
            <strong>{{ task.score }}</strong><span>/ {{ task.totalScore || 0 }} 分</span>
          </div>
          <div v-else-if="task.status === 'submitted'" class="task-score-line is-waiting">
            <span>等待老师发布成绩</span>
          </div>

          <div class="task-deadline" :class="{ 'is-overdue': task.status === 'overdue' }">
            <el-icon><Clock /></el-icon>
            <span>{{ task.deadline }}</span>
          </div>
        </div>

        <div class="task-action-area">
          <RouterLink
            class="action-btn"
            :class="statusMeta[task.status].className"
            :to="taskRoute(task)"
          >
            {{ statusMeta[task.status].action }}
            <el-icon class="btn-icon"><ArrowRight /></el-icon>
          </RouterLink>
        </div>
      </article>

      <div v-if="!loading && filteredTasks.length === 0" class="empty-state">
        <img src="https://api.dicebear.com/7.x/shapes/svg?seed=empty&backgroundColor=f4f6f9" alt="Empty" class="empty-img"/>
        <h3 class="empty-title">没有匹配的任务</h3>
        <p class="empty-desc">当前分类下暂无任务，换个关键词或状态试试吧。</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
/* =========== 核心设计系统变量 =========== */
.wenshu-task-container {
  --primary-color: #1A62FF;
  --primary-hover: #0D50E6;
  --success-color: #00C48C;
  --warning-color: #FF7D00;
  --danger-color: #F53F3F;
  --text-main: #1D2129;
  --text-regular: #4E5969;
  --text-secondary: #86909C;
  --border-light: #F2F3F5;
  --bg-white: #FFFFFF;
  --card-shadow: 0 4px 16px rgba(0, 0, 0, 0.03);

  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
}

/* =========== 1. 顶部数据仪表盘 =========== */
.task-dashboard {
  background: var(--bg-white);
  border-radius: 20px;
  padding: 24px 32px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: var(--card-shadow);
  gap: 24px;
  border: 1px solid var(--border-light);
}

.dashboard-intro {
  flex: 1;
}

.page-title {
  margin: 0 0 8px 0;
  color: var(--text-main);
  font-size: 22px;
  font-weight: 700;
}

.page-desc {
  margin: 0;
  color: var(--text-secondary);
  font-size: 14px;
}

.stats-grid {
  display: flex;
  gap: 16px;
}

.stat-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 16px 20px;
  background: #F7F8FA;
  border-radius: 16px;
  min-width: 140px;
  border: 1px solid transparent;
  transition: all 0.2s;
}

.stat-card:hover {
  background: var(--bg-white);
  border-color: #E5E6EB;
  box-shadow: 0 4px 12px rgba(0,0,0,0.03);
}

.stat-icon {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
}

.warning-light { background: #FFF7E8; color: var(--warning-color); }
.primary-light { background: #F0F4FF; color: var(--primary-color); }
.success-light { background: #E6FFF7; color: var(--success-color); }
.danger-light { background: #FFECE8; color: var(--danger-color); }

.stat-info {
  display: flex;
  flex-direction: column;
}

.stat-val {
  font-size: 24px;
  font-weight: 800;
  color: var(--text-main);
  line-height: 1;
  margin-bottom: 4px;
}

.stat-lbl {
  font-size: 12px;
  color: var(--text-secondary);
}

/* =========== 2. 工具栏 =========== */
.task-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
}

.segmented-control {
  display: flex;
  background: #F2F3F5;
  padding: 4px;
  border-radius: 14px;
}

.segment-btn {
  border: none;
  background: transparent;
  padding: 8px 20px;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 500;
  color: var(--text-regular);
  cursor: pointer;
  transition: all 0.25s;
}

.segment-btn:hover { color: var(--text-main); }

.segment-btn.is-active {
  background: var(--bg-white);
  color: var(--primary-color);
  font-weight: 600;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
}

.capsule-search { width: 280px; }
.capsule-search :deep(.el-input__wrapper) {
  border-radius: 20px;
  background-color: var(--bg-white);
  box-shadow: none;
  border: 1px solid var(--border-light);
  height: 40px;
  padding: 0 16px;
  transition: 0.3s;
}
.capsule-search :deep(.el-input__wrapper.is-focus) {
  border-color: var(--primary-color);
  box-shadow: 0 0 0 3px rgba(26, 98, 255, 0.1);
}

/* =========== 3. 任务卡片列表 (极简重构) =========== */
.task-list-wrapper {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 16px;
  overflow-y: auto;
  padding-right: 6px;
  padding-bottom: 20px;
}

.task-list-wrapper::-webkit-scrollbar { width: 5px; }
.task-list-wrapper::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.clean-task-card {
  display: flex;
  align-items: center; /* 确保左中右整体垂直居中对齐 */
  gap: 20px;
  background: var(--bg-white);
  border-radius: 16px;
  padding: 20px 24px;
  border: 1px solid var(--border-light);
  box-shadow: var(--card-shadow);
  position: relative;
  overflow: hidden;
  transition: transform 0.25s, box-shadow 0.25s;
}

.clean-task-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.06);
}

/* 侧边状态指示线 */
.clean-task-card::before {
  content: '';
  position: absolute;
  left: 0; top: 0; bottom: 0;
  width: 4px;
}
.status-pending::before { background: var(--warning-color); }
.status-progress::before { background: var(--primary-color); }
.status-submitted::before { background: var(--primary-color); }
.status-done::before { background: var(--success-color); }
.status-overdue::before { background: var(--danger-color); }

/* 左侧图标 */
.task-icon-box {
  width: 52px; height: 52px;
  border-radius: 14px;
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.bg-orange { background: linear-gradient(135deg, #FFF7E8, #FFE6C2); color: #FF7D00; }
.bg-blue { background: linear-gradient(135deg, #F0F4FF, #D6E4FF); color: #1A62FF; }
.bg-purple { background: linear-gradient(135deg, #F6F3FF, #E8E3FF); color: #7B61FF; }
.bg-cyan { background: linear-gradient(135deg, #E8FFFB, #B5FFFA); color: #00C48C; }

/* 中间内容区 */
.task-content-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.task-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 6px;
}

.task-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--text-main);
}

.status-chip {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 6px;
  font-weight: 600;
}
.status-chip.warning { color: var(--warning-color); background: #FFF7E8; }
.status-chip.primary { color: var(--primary-color); background: #F0F4FF; }
.status-chip.success { color: var(--success-color); background: #E6FFF7; }
.status-chip.danger { color: var(--danger-color); background: #FFECE8; }

.task-meta-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--text-secondary);
  margin-bottom: 8px;
}

.type-tag {
  background: #F2F3F5;
  color: var(--text-regular);
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 12px;
}

.task-meta-row .divider { color: #E5E6EB; }

.task-score-line {
  display: inline-flex;
  width: fit-content;
  align-items: baseline;
  gap: 4px;
  margin-top: 8px;
  padding: 5px 9px;
  border-radius: 6px;
  color: #16867c;
  background: #e8f8f5;
  font-size: 12px;
  font-weight: 700;
}

.task-score-line strong { font-size: 17px; }
.task-score-line span { color: #52637a; }
.task-score-line.is-waiting { background: #eef6ff; color: var(--primary-color); }

.task-desc {
  margin: 0 0 12px 0;
  font-size: 13px;
  color: var(--text-regular);
  line-height: 1.5;
}

.task-deadline {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-secondary);
  font-weight: 500;
  background: #F7F8FA;
  padding: 6px 10px;
  border-radius: 6px;
  width: fit-content;
}

.task-deadline.is-overdue {
  color: var(--danger-color);
  background: #FFECE8;
}

/* 右侧按钮区 */
.task-action-area {
  flex-shrink: 0;
  display: flex;
  align-items: center;
}

.action-btn {
  border: none;
  padding: 10px 24px;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  text-decoration: none;
  transition: all 0.25s;
}

.action-btn .btn-icon {
  font-size: 14px;
  transition: transform 0.25s;
}

.action-btn:hover .btn-icon { transform: translateX(4px); }

/* 主次按钮视觉区分 */
.action-btn.warning { background: var(--warning-color); color: white; box-shadow: 0 4px 10px rgba(255, 125, 0, 0.2); }
.action-btn.warning:hover { background: #E67000; }

.action-btn.primary { background: var(--primary-color); color: white; box-shadow: 0 4px 10px rgba(26, 98, 255, 0.2); }
.action-btn.primary:hover { background: var(--primary-hover); }

/* 已完成弱化为文字按钮 */
.action-btn.success { background: transparent; color: var(--text-regular); border: 1px solid var(--border-light); }
.action-btn.success:hover { background: #F2F3F5; color: var(--text-main); }

/* 逾期按钮警示化 */
.action-btn.danger { background: var(--bg-white); color: var(--danger-color); border: 1px solid var(--danger-color); }
.action-btn.danger:hover { background: #FFECE8; }

/* =========== 4. 空状态 =========== */
.empty-state {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center;
  background: var(--bg-white); border-radius: 16px; min-height: 260px; border: 1px solid var(--border-light);
}
.empty-img { width: 100px; height: 100px; margin-bottom: 12px; opacity: 0.8; }
.empty-title { margin: 0 0 8px 0; font-size: 16px; color: var(--text-main); }
.empty-desc { margin: 0; font-size: 13px; color: var(--text-secondary); }

/* =========== 加载骨架 =========== */
.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.task-skeleton-card {
  display: flex;
  align-items: center;
  gap: 20px;
  padding: 20px 24px;
  border: 1px solid var(--border-light);
  border-radius: 16px;
  background: var(--bg-white);
}

.skeleton-icon,
.skeleton-line,
.skeleton-button {
  position: relative;
  overflow: hidden;
  border-radius: 10px;
  background: #eef1f6;
}

.skeleton-icon::after,
.skeleton-line::after,
.skeleton-button::after {
  content: "";
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.72), transparent);
  transform: translateX(-100%);
  animation: skeleton-shimmer 1.2s infinite;
}

.skeleton-icon {
  width: 52px;
  height: 52px;
  flex-shrink: 0;
  border-radius: 14px;
}

.skeleton-content {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.skeleton-line.title {
  width: 36%;
  height: 18px;
}

.skeleton-line.meta {
  width: 28%;
  height: 12px;
}

.skeleton-line.desc {
  width: 62%;
  height: 12px;
}

.skeleton-button {
  width: 96px;
  height: 38px;
  flex-shrink: 0;
}

@keyframes skeleton-shimmer {
  100% {
    transform: translateX(100%);
  }
}

/* =========== 响应式 =========== */
@media (max-width: 1024px) {
  .task-dashboard { flex-direction: column; align-items: stretch; }
  .stats-grid { display: grid; grid-template-columns: repeat(2, 1fr); }
}

@media (max-width: 768px) {
  .task-toolbar { flex-direction: column; align-items: stretch; }
  .capsule-search { width: 100%; }
  .segmented-control { overflow-x: auto; }
  .clean-task-card { flex-direction: column; align-items: stretch; gap: 16px; }
  .task-action-area { justify-content: flex-end; }
}
</style>




