<script setup lang="ts">
import { taskTitle } from '../../utils/taskTitle'
import { studentScope } from '../../stores/studentClass'
import { computed, onMounted, ref } from 'vue'
import {
  Clock,
  DocumentChecked,
  EditPen,
  Files,
  Search,
  Select,
  Timer,
  Warning,
  UploadFilled,
  ArrowRight
} from '@element-plus/icons-vue'
import { getStudentTasks, type StudentTaskSummary } from '../../api/student'

type TaskStatus = 'upcoming' | 'pending' | 'progress' | 'submitted' | 'done' | 'overdue'
type TaskType = 'homework' | 'quiz' | 'reading' | 'video' | 'checkin' | 'upload'

interface DisplayTask {
  id: number
  title: string
  course: string
  examSummary: string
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
  { label: '未开始', value: 'upcoming' },
  { label: '待完成', value: 'pending' },
  { label: '进行中', value: 'progress' },
  { label: '已提交', value: 'submitted' },
  { label: '已完成', value: 'done' },
  { label: '已逾期', value: 'overdue' },
] as const

const examActions = {pending:'开始考试', progress:'继续考试', submitted:'已提交', done:'查看成绩', upcoming:'未开始', overdue:'已截止'}
const statusMeta = {
  upcoming: { label:'未开始',className:'primary',action:'未开始' },
  pending: { label: '待完成', className: 'warning', action: '去完成' },
  progress: { label: '进行中', className: 'primary', action: '继续学习' },
  submitted: { label: '已提交', className: 'primary', action: '查看提交' },
  done: { label: '已完成', className: 'success', action: '查看反馈' },
  overdue: { label: '已逾期', className: 'danger', action: '申请补交' },
}

const typeMeta: Record<string, { label: string; icon: any; colorClass: string }> = {
  homework: { label: '作业', icon: EditPen, colorClass: 'bg-orange' },
  quiz: { label: '考试', icon: DocumentChecked, colorClass: 'bg-blue' },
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
  } else if (type === 'quiz') {
    if (apiTask.studentStatus === 'UPCOMING') status = 'upcoming'
    if (apiTask.studentStatus === 'IN_PROGRESS') status = 'progress'
    if (apiTask.studentStatus === 'OVERDUE') status = 'overdue'
  } else if (apiTask.studentStatus === 'OVERDUE' || (deadline && deadline < now)) {
    status = 'overdue'
  } else if (!start || start <= now) {
    status = 'progress'
  }

  const courseInfo = apiTask.courseInfo || {}
  const courseName = String(courseInfo.courseName || apiTask.className || '未知课程')

  return {
    id: apiTask.id,
    title: taskTitle(apiTask.taskTitle),
    course: courseName,
    examSummary: type === 'quiz' ? [ apiTask.durationMinutes && apiTask.durationMinutes + ' 分钟', apiTask.questionCount && apiTask.questionCount + ' 题', apiTask.totalScore != null && apiTask.totalScore + ' 分'].filter(Boolean).join('　') : '',
    chapter: resolveChapterTitle(apiTask),
    type: type as TaskType,
    status,
    deadline: type === 'quiz' ? [apiTask.startAt && '开始 ' + apiTask.startAt.replace('T',' ').slice(0,16), apiTask.deadlineAt && '截止 ' + apiTask.deadlineAt.replace('T',' ').slice(0,16)].filter(Boolean).join('　') : formatDeadline(apiTask.deadlineAt),
    description: cleanTaskDescription(apiTask.description),
    score: apiTask.studentStatus === 'GRADED' && apiTask.score !== undefined && apiTask.score !== null ? Number(apiTask.score) : undefined,
    totalScore: apiTask.totalScore === undefined || apiTask.totalScore === null ? undefined : Number(apiTask.totalScore),
    submittedAt: apiTask.submittedAt,
  }
}

async function fetchTasks() {
  loading.value = true
  try {
    const res = await getStudentTasks(studentScope.classId)
    const rank = (task:DisplayTask) => {
      if (task.type !== 'quiz') return 2
      if (task.status === 'progress') return 0
      if (task.status === 'pending' || task.status === 'upcoming') return 1
      return 3
    }
    tasks.value = (res.data || []).map(mapTask).sort((a,b) =>
      rank(a)-rank(b) || (a.type === 'quiz' && b.type === 'quiz' ? b.id-a.id : 0))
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
      task.examSummary.includes(keyword) ||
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
  if(task.status==='done' && task.score!=null) return '/student/grades?taskId='+task.id
  return task.type === 'quiz' ? `/student/tasks/${task.id}/quiz` : `/student/tasks/${task.id}`
}

onMounted(fetchTasks)
</script>

<template>
  <section class="wenshu-task-container">
    <header class="task-dashboard">
      <h1 class="page-title">任务中心</h1>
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
          :aria-pressed="activeFilter === filter.value"
          @click="activeFilter = filter.value"
        >
          {{ filter.label }}
        </button>
      </div>

      <el-input v-model="searchText" class="capsule-search" placeholder="搜索任务或章节" clearable>
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
    </div>

    <p v-if="filteredTasks.some(t => t.type === 'quiz' && ['upcoming', 'pending', 'progress'].includes(t.status))" class="exam-notice">考试按北京时间，开始后持续计时。</p>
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
            <span>{{ typeMeta[task.type].label }}</span>
            <span v-if="task.examSummary">{{ task.examSummary }}</span>
            <span v-if="task.chapter && task.chapter !== task.title">{{ task.chapter }}</span>
            <span v-if="task.deadline && task.deadline !== '无截止时间'" class="task-deadline" :class="{ 'is-overdue': task.status === 'overdue' }">
              <el-icon><Clock /></el-icon>{{ task.deadline }}
            </span>
            <strong v-if="task.score !== undefined">{{ task.score }} / {{ task.totalScore || 0 }} 分</strong>
            <span v-else-if="task.status === 'submitted'">待发布成绩</span>
          </div>
          <details v-if="task.description && taskTitle(task.description) !== task.title" class="task-desc">
            <summary>任务说明</summary>
            {{ task.description }}
          </details>
        </div>

        <div class="task-action-area">
          <RouterLink
            class="action-btn"
            :class="[statusMeta[task.status].className, { 'in-progress': task.status === 'progress' }]"
            :to="taskRoute(task)"
          >
            {{ task.type === 'quiz' ? examActions[task.status] : statusMeta[task.status].action }}
            <el-icon class="btn-icon"><ArrowRight /></el-icon>
          </RouterLink>
        </div>
      </article>

      <div v-if="!loading && filteredTasks.length === 0" class="empty-state">
        <el-empty :image-size="70" description=" " aria-hidden="true" />
        <h3 class="empty-title">没有匹配的任务</h3>

      </div>
    </div>
  </section>
</template>

<style scoped>
/* =========== 核心设计系统变量 =========== */
.wenshu-task-container {
  --primary-color: var(--el-color-primary);
  --primary-hover: var(--el-color-primary-dark-2);
  --success-color: #078661;
  --warning-color: #FF7D00;
  --danger-color: #F53F3F;
  --text-main: #1d2129;
  --text-regular: #4e5969;
  --text-secondary: #637083;
  --border-light: #edf0f5;
  --bg-white: #FFFFFF;
  --card-shadow: 0 4px 18px rgb(25 40 74 / 4%);

  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
}

/* 任务概览 */
.task-dashboard {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px 20px;
  flex-shrink: 0;
  background: var(--bg-white);
  border: 1px solid var(--border-light);
  border-radius: 20px;
  padding: 18px 24px;
  box-shadow: var(--card-shadow);
}
.page-title {
  margin: 0 auto 0 0;
  font-size: 22px;
  font-weight: 600;
  color: var(--text-main);
}
.stats-grid { display: flex; flex-wrap: wrap; gap: 12px; }
.stat-card {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 126px;
  padding: 10px 16px;
  background: #f7f8fa;
  border-radius: 14px;
}
.stat-icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  font-size: 20px;
}
.primary-light { background: #edf2ff; color: var(--primary-color); }
.warning-light { background: #fff3dc; color: #d36d08; }
.success-light { background: #dcfaef; color: var(--success-color); }
.danger-light { background: #ffe7e8; color: var(--danger-color); }
.stat-info { display: flex; flex-direction: column; gap: 3px; }
.stat-val { color: var(--text-main); font-size: 22px; font-weight: 700; line-height: 1.1; }
.stat-lbl { color: var(--text-secondary); font-size: 13px; }

/* =========== 2. 工具栏 =========== */
.task-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
}

.segmented-control {
  display: flex;
  background: #f0f2f6;
  min-width: 0;
  overflow-x: auto;
  padding: 4px;
  border-radius: 14px;
}

.segment-btn {
  white-space: nowrap;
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
  border-radius: 10px;
  background-color: var(--bg-white);
  box-shadow: none;
  border: 1px solid var(--border-light);
  height: 40px;
  padding: 0 16px;
  transition: 0.3s;
}
.capsule-search :deep(.el-input__wrapper.is-focus) {
  border-color: var(--primary-color);
  box-shadow: 0 0 0 3px rgba(59, 108, 255, 0.1);
}

/* =========== 3. 任务卡片列表 (极简重构) =========== */
.task-list-wrapper {
  flex: 1;
  min-height:0;
  display: flex;
  flex-direction: column;
  gap: 14px;
  overflow-y: auto;
  padding-right: 6px;
  padding-bottom: 20px;
}

.task-list-wrapper::-webkit-scrollbar { width: 5px; }
.task-list-wrapper::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.clean-task-card {
  flex: none;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 18px 24px;
  background: var(--bg-white);
  border: 1px solid var(--border-light);
  border-radius: 16px;
  box-shadow: var(--card-shadow);
}

/* 左侧图标 */
.task-icon-box {
  width: 48px; height: 48px;
  border-radius: 14px;
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.bg-orange { background: #FFF7E8; color: #FF7D00; }
.bg-blue { background: #f0f4ff; color: var(--el-color-primary); }
.bg-purple { background: #F6F3FF; color: #7B61FF; }
.bg-cyan { background: #e8f3ff; color: #2265d5; }

/* 中间内容区 */
.task-content-body {
  flex: 1;
  min-width: 0;
  overflow-wrap:anywhere;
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
  flex-shrink:0;
  font-size: 13px;
  padding: 2px 8px;
  border-radius: 6px;
  font-weight: 600;
}
.status-chip.warning { color: #8c4c00; background: #FFF7E8; }
.status-chip.primary { color: var(--primary-color); background: #f0f4ff; }
.status-chip.success { color: #116855; background: #E6FFF7; }
.status-chip.danger { color: var(--danger-color); background: #FFECE8; }

.task-meta-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 16px;
  color: #58667c;
  font-size: 14px;
  line-height: 1.6;
}
.task-meta-row strong { color: #05665a }
.task-desc { margin-top: 4px; font-size: 14px; line-height: 1.6; color: var(--text-regular) }
.task-desc summary { width: fit-content; cursor: pointer; color: #2955d9; white-space: normal }
.task-desc summary:hover { text-decoration: underline }

.exam-notice { margin: -6px 0; color: #8c501b; font-size: 13px; }
.task-deadline { display: inline-flex; align-items: center; gap: 5px }
.task-deadline.is-overdue { color: #b23434 }

.task-action-area {
  flex-shrink: 0;
  display: flex;
  align-items: center;
}

.action-btn {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  min-height: 40px;
  padding: 0 18px;
  color: #2955d9;
  font-size: 14px;
  font-weight: 500;
  border: 1px solid #cfdaff;
  border-radius: 10px;
  text-decoration: none;
}
.action-btn:hover { background: #f0f4ff }
.action-btn.warning, .action-btn.in-progress { background: var(--primary-color); color: white; border-color: var(--primary-color) }
.action-btn.warning:hover, .action-btn.in-progress:hover { background: var(--primary-hover) }
.action-btn.danger { color: #b23434 }
.action-btn.danger:hover { background: #fff3f3 }

/* =========== 4. 空状态 =========== */
.empty-state {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center;
  background: var(--bg-white); border-radius: 16px; min-height: 260px; border: 1px solid var(--border-light);
}
.el-empty { padding: 0; --el-empty-description-margin-top: 0; }
.empty-title { margin: 0 0 8px 0; font-size: 16px; color: var(--text-main); }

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
@media (max-width: 1120px), (max-height: 720px) {
  .task-dashboard { padding: 14px 18px; }
  .stats-grid { gap: 8px; }
  .stat-card { min-width: 0; padding: 6px 10px; gap: 8px; }
  .stat-icon { width: 32px; height: 32px; font-size: 18px; }
  .stat-val { font-size: 18px; }
}

@media (max-width: 768px) {
  .stat-info { flex-direction: row-reverse; align-items: center; gap: 6px; }
  .stat-icon { display: none; }
  .task-toolbar { flex-direction: column; align-items: stretch; }
  .capsule-search { width: 100%; }
  .segmented-control { overflow-x: auto; }
  .clean-task-card { flex-direction: column; align-items: stretch; gap: 16px; }
  .task-action-area { justify-content: flex-end; }
}
</style>




