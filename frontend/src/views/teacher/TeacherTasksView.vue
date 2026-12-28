<script setup lang="ts">
import { publishExam } from '../../api/examSessions'
import { publicationId, examError } from '../../utils/examSession'
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import type { UploadFile } from 'element-plus'
import { teaching, scopedClasses } from '../../stores/teaching'
import { useUserStore } from '../../stores/user'
import {
  Delete,
  Edit,
  Plus,
  Promotion,
  Upload,
  Refresh,
  Search,
} from '@element-plus/icons-vue'
import {
  getTasks,
  createTask as apiCreateTask,
  updateTask as apiUpdateTask,
  deleteTask as apiDeleteTask,
  listTaskSubmissions as apiListTaskSubmissions,
  type LearningTask,
  type TaskSubmission,
} from '../../api/tasks'
import type { TeachingClass } from '../../api/classes'
import { getExamAttemptsByTask, getExamPaperByTask, getExamPapers, type ExamPaperDetail } from '../../api/exams'
import { getResources, createResource as apiCreateResource, type CourseResource } from '../../api/resources'
import PublishGrades from '../../components/grades/PublishGrades.vue'
import { confirmDanger } from '../../utils/confirm'
import { hasPublishableKnowledge } from '../../components/teacher/questionData'
import KnowledgeScopeHint from '../../components/teacher/KnowledgeScopeHint.vue'
import GradingRubric from '../../components/teacher/GradingRubric.vue'
import { defaults as defaultRubric,read as readRubric,path as gradingPath,type Rubric } from '../../api/grading'
import KnowledgeTagInput from '../../components/teacher/KnowledgeTagInput.vue'
import { changedKnowledgeIds, chapterTitle, matchesKnowledge, parseKnowledgeIds, queryKnowledgeIds, useCourseKnowledge } from '../../stores/knowledgeHub'

const userStore = useUserStore()
const { validKnowledge, knowledgeNames, loadKnowledge } = useCourseKnowledge()
const classLabel = (cls: TeachingClass) => [cls.className, cls.semester].filter(Boolean).join(' · ')
const savingTask = ref(false)
const classes = computed(() => teaching.classes)
const chapterNodes = computed(() => teaching.course?.catalogNodes ?? [])

type TaskType = 'reading' | 'video' | 'checkin' | 'exam' | 'homework'
type TaskStatus = 'draft' | 'published' | 'ending' | 'grading' | 'reviewed' | 'ended'
type ResourceMode = 'center' | 'upload'
type PaperMode = 'existing' | 'new'
type SubmissionMode = 'file' | 'text'
type DurationUnit = '秒' | '分钟'
type PaperStatus = 'publishable' | 'draft'

interface PaperOption {
  revision: number
  id: number
  title: string
  totalScore: number
  durationMinutes: number
  questionCount: number
  status: PaperStatus
  knowledgeNodeIds: number[]
}

interface TaskResourceOption {
  id: string
  resourceId: number
  title: string
  sourceClass: string
  type: TaskType
  catalogNodeId?: number | null
  knowledgeNodeIds: number[]
}

type ComposeMode = 'create' | 'detail' | 'edit'

interface TaskItem {
  id: number
  classId: number
  title: string
  type: TaskType
  catalogNodeId?: number | null
  statsUnavailable?: boolean
  chapter: string
  className: string
  startTime?: string
  deadline: string
  submitMethod: string
  related: string
  status: TaskStatus
  total: number
  completed: number
  pendingReview: number
  overdue: number
  scoreEnabled: boolean
  scoreComponent?: string
  scoreRule?: string
  maxScore?: number
  gradingMode?: 'completion' | 'manual'
  completionRequirement?: string
  resourceSource?: string
  resourceIds?: number[]
  description: string
  knowledgeNodeIds: number[]
  gradePublished?: boolean
  statusCode?: string
  paperId?: number | null
}

const taskTypes = ['homework', 'exam', 'video', 'reading', 'checkin'] as const
const typeLabels: Record<TaskType, string> = {
  homework: '作业上传', exam: '测验考试', video: '视频阅读', reading: '文件阅读', checkin: '签到',
}

const typeLabel = (type: TaskType) => typeLabels[type]

const statusMeta: Record<TaskStatus, { label: string; className: string }> = {
  draft: { label: '待进行', className: 'status-draft' },
  published: { label: '进行中', className: 'status-published' },
  ending: { label: '进行中', className: 'status-published' },
  grading: { label: '待批改', className: 'status-grading' },
  reviewed: { label: '待发布', className: 'status-reviewed' },
  ended: { label: '已完成', className: 'status-ended' },
}

const statusOptions: Array<{ label: string; value: TaskStatus | '全部' }> = [
  { label: '全部状态', value: '全部' },
  { label: '待进行', value: 'draft' },
  { label: '进行中', value: 'published' },
  { label: '待批改', value: 'grading' },
  { label: '待发布', value: 'reviewed' },
  { label: '已完成', value: 'ended' },
]
const manualReviewTypes: TaskType[] = ['exam', 'homework']
const submitMethodByType: Record<TaskType, string> = {
  reading: '阅读进度自动记录',
  video: '观看进度自动记录',
  checkin: '签到状态自动记录',
  exam: '学生答题后教师批改',
  homework: '学生上传文件或填写文字，教师批改',
}
const defaultGradeComponents = ['平时成绩', '课程考核']

const resourceCenterOptions = ref<TaskResourceOption[]>([])

const paperOptions = ref<PaperOption[]>([])

const tasks = ref<TaskItem[]>([])
const loading = ref(false)
const paperLoading = ref(false)
const taskUploadFile = ref<File | null>(null)

const parseNumberArray = (value?: string | null): number[] => {
  if (!value) return []
  try {
    const parsed = JSON.parse(value)
    return Array.isArray(parsed) ? parsed.map(Number).filter(Number.isFinite) : []
  } catch {
    return []
  }
}

const taskMetaPattern = /<!--TASK_META:(.*?)-->/
const parseTaskMeta = (description?: string | null): Record<string, any> => {
  const matched = (description || '').match(taskMetaPattern)
  if (!matched) return {}
  try { return JSON.parse(matched[1]) as Record<string, any> } catch { return {} }
}
const cleanTaskDescription = (description?: string | null) => (description || '').replace(taskMetaPattern, '').trim()
const buildTaskDescription = () => {
  const meta = taskForm.type === 'exam'
    ? { examLimited: taskForm.examLimited, examLimitMinutes: taskForm.examLimited ? Number(taskForm.examLimitMinutes || 0) : null }
    : {}
  const suffix = Object.keys(meta).length ? `\n<!--TASK_META:${JSON.stringify(meta)}-->` : ''
  return `${taskForm.description || ''}${suffix}`
}

const parseCourseInfo = (cls: TeachingClass) => {
  if (cls.courseInfo) return cls.courseInfo
  try {
    return JSON.parse(cls.courseInfoJson || '{}') as Record<string, unknown>
  } catch {
    return {}
  }
}
const normalizeClock = (time: string) => {
  if (!time) return ''
  const [hour = '00', minute = '00', second = '00'] = time.split(':')
  return `${hour.padStart(2, '0')}:${minute.padStart(2, '0')}:${second.padStart(2, '0')}`
}
const formatDateTime = (value?: string | null) => {
  if (!value) return ''
  const [date = '', rawTime = ''] = value.replace('T', ' ').split(' ')
  const time = rawTime.split('.')[0]
  return date && time ? `${date} ${normalizeClock(time)}` : value
}
const parseTaskTime = (value?: string | null) => {
  if (!value) return Number.NaN
  return new Date(value.replace(' ', 'T')).getTime()
}
const deriveTaskStatus = (status: string, startAt?: string | null, deadlineAt?: string | null): TaskStatus => {
  if (status === 'DRAFT') return 'draft'
  if (status === 'GRADED') return 'ended'
  if (status === 'READY_TO_PUBLISH') return 'reviewed'

  const now = Date.now()
  const start = parseTaskTime(startAt)
  const deadline = parseTaskTime(deadlineAt)
  if (Number.isFinite(start) && now < start) return 'draft'
  if (Number.isFinite(deadline) && now > deadline) return 'grading'
  return 'published'
}
const toApiDateTime = (date: string, time: string) => {
  if (!date || !time) return undefined
  return `${date}T${normalizeClock(time)}`
}
const addDurationToDateTime = (date: string, time: string, value: number, unit: DurationUnit) => {
  const apiValue = toApiDateTime(date, time)
  if (!apiValue) return undefined
  const parsed = new Date(apiValue)
  if (Number.isNaN(parsed.getTime())) return undefined
  const durationMs = Math.max(0, Number(value) || 0) * (unit === '分钟' ? 60000 : 1000)
  const next = new Date(parsed.getTime() + durationMs)
  const pad = (num: number) => String(num).padStart(2, '0')
  return `${next.getFullYear()}-${pad(next.getMonth() + 1)}-${pad(next.getDate())}T${pad(next.getHours())}:${pad(next.getMinutes())}:${pad(next.getSeconds())}`
}
const getTaskStartAt = () => toApiDateTime(taskForm.startDate, taskForm.startClock)
const getTaskDeadlineAt = () => taskForm.type === 'checkin'
  ? addDurationToDateTime(taskForm.startDate, taskForm.startClock, taskForm.checkinDurationMinutes, taskForm.checkinDurationUnit)
  : toApiDateTime(taskForm.endDate, taskForm.endClock)

const mapPaperOption = (paper: ExamPaperDetail): PaperOption => {
  return {
    id: paper.id,
    title: paper.paperTitle,
    revision: paper.revision ?? 1,
    totalScore: Number(paper.totalScore || 0),
    durationMinutes: Number(paper.durationMinutes || 0),
    questionCount: paper.questions?.length ?? 0,
    knowledgeNodeIds: paper.knowledgeNodeIds ?? [],
    status: paper.status !== 'READY' || !paper.hasContentSnapshot || !hasPublishableKnowledge(paper) ? 'draft' : 'publishable',
  }
}

async function loadPaperOptions() {
  paperLoading.value = true
  try {
    const res = await getExamPapers()
    paperOptions.value = (res.data || []).map(mapPaperOption)
  } catch {
    paperOptions.value = []
  } finally {
    paperLoading.value = false
  }
}

// 从后端加载任务
async function loadTasks() {
  loading.value = true
  try {
    await Promise.allSettled([loadPaperOptions(), loadResourceOptions(), loadKnowledge()])

    // 加载任务列表
    const res = await getTasks({ classId: teaching.classId ?? undefined, pageSize: 1000 })
    const visible = new Set(scopedClasses.value.map(cls => cls.id))
    const taskItems = res.data.records.filter(task => visible.has(task.classId)).map(mapApiTaskToItem)
    const stats = await Promise.all(taskItems.map(loadTaskProgressStats))
    tasks.value = taskItems.map((task, index) => normalizeTaskReviewStatus({ ...task, ...stats[index] }))
  } catch {
    tasks.value = []
    paperOptions.value = []
    resourceCenterOptions.value = []
  } finally {
    loading.value = false
  }
}

const loadResourceOptions = async () => {
  try {
    const response = await getResources({ page: 1, pageSize: 1000 })
    resourceCenterOptions.value = (response.data?.records || []).map((resource: CourseResource) => {
      const cls = classes.value.find(item => item.id === resource.classId)
      return {
        id: String(resource.id),
        resourceId: resource.id,
        title: resource.resourceTitle || resource.fileName || `资源 #${resource.id}`,
        sourceClass: cls ? classLabel(cls) : '',
        type: resource.resourceType === 'VIDEO' ? 'video' : 'reading',
        catalogNodeId: resource.catalogNodeId,
        knowledgeNodeIds: parseKnowledgeIds(resource.knowledgeNodeIdsJson),
      }
    })
  } catch {
    resourceCenterOptions.value = []
  }
}

const loadTaskProgressStats = async (task: TaskItem) => {
  const cls = classes.value.find((item) => item.id === task.classId)
  const total = Number(cls?.studentCount || 0)
  try {
    if (task.type === 'exam') {
      const response = await getExamAttemptsByTask(task.id)
      const attempts = (response.data || []).filter(a => a.submittedAt)
      return {
        total,
        completed: attempts.length,
        pendingReview: attempts.filter((attempt) => attempt.status !== 'GRADED').length,
        overdue: 0,
      }
    }
    const response = await apiListTaskSubmissions(task.id)
    const submissions = (response.data || []) as TaskSubmission[]
    const submittedSubmissions = submissions.filter((submission) => submission.submitAt && submission.status !== 'MISSING' && submission.status !== 'NOT_SUBMITTED')
    const completed = submittedSubmissions.length
    const pendingReview = manualReviewTypes.includes(task.type)
      ? submittedSubmissions.filter((submission) => submission.status !== 'GRADED').length
      : 0
    const overdue = submittedSubmissions.filter((submission) => submission.status === 'LATE').length
    return { total, completed, pendingReview, overdue }
  } catch {
    return { total, completed: 0, pendingReview: 0, overdue: 0, statsUnavailable: true }
  }
}

const normalizeTaskReviewStatus = (task: TaskItem): TaskItem => {
  if (task.gradePublished) return { ...task, status: 'ended' }
  if (task.statsUnavailable || !manualReviewTypes.includes(task.type)) return task
  if (task.type === 'exam' && task.completed) {
    if (task.pendingReview) return { ...task, status: 'grading' }
    if (task.total > 0 && task.completed >= task.total) return { ...task, status: 'reviewed' }
  }
  if (task.status === 'reviewed' || task.status === 'ended') return task
  if (task.status !== 'grading') return task
  return task.pendingReview > 0 ? task : { ...task, status: 'reviewed' }
}

// 将 API 任务转换为显示格式
function mapApiTaskToItem(task: LearningTask): TaskItem {
  const typeMap: Record<string, TaskType> = {
    HOMEWORK: 'homework',
    EXAM: 'exam',
    READING: 'reading',
    VIDEO: 'video',
    CHECKIN: 'checkin',
  }

  const cls = classes.value.find(c => c.id === task.classId)
  const resourceIds = parseNumberArray(task.resourceIdsJson)
  const linkedResources = resourceCenterOptions.value.filter((resource) => resourceIds.includes(resource.resourceId))

  return {
    id: task.id,
    classId: task.classId,
    title: task.taskTitle,
    type: task.taskType === 'HOMEWORK' && task.submitMethod?.includes('签到') ? 'checkin' : typeMap[task.taskType] || 'homework',
    catalogNodeId: task.catalogNodeId,
    chapter: chapterTitle(task.catalogNodeId),
    className: cls ? classLabel(cls) : '',
    startTime: formatDateTime(task.startAt),
    deadline: formatDateTime(task.deadlineAt),
    submitMethod: task.submitMethod || '',
    related: paperOptions.value.find((paper) => paper.id === task.paperId)?.title || linkedResources.map((resource) => resource.title).join('、'),
    status: deriveTaskStatus(task.status, task.startAt, task.deadlineAt),
    total: 0,
    completed: 0,
    pendingReview: 0,
    overdue: 0,
    scoreEnabled: Boolean(task.scoreComponent),
    scoreComponent: task.scoreComponent || '',
    maxScore: task.totalScore,
    description: task.description,
    knowledgeNodeIds: parseKnowledgeIds(task.knowledgeNodeIdsJson),
    gradePublished: task.status === 'GRADED',
    statusCode: task.status,
    resourceIds,
    resourceSource: resourceIds.length ? '资源中心' : '',
    paperId: task.paperId ?? null,
  }
}

onMounted(() => {
  void loadTasks().then(() => {
    selectedType.value ??= taskTypes.find(type => groupedTasks.value[type].length) ?? 'homework'
    return openInitialTaskAction()
  })
})
const searchKeyword = ref('')
const selectedType = ref<TaskType | '全部'>()
const selectedStatus = ref<TaskStatus | '全部'>('全部')
const currentPage = ref(1)
const pageSize = ref(10)
const publishDialogVisible = ref(false)
const activeTask = ref<TaskItem | null>(null)
const selectedTasks = ref<TaskItem[]>([])
const taskTable = ref<{ clearSelection(): void; setScrollTop(top: number): void }>()
const composeMode = ref<ComposeMode>('create')
const taskFormSyncing = ref(false)

const videoThreshold=ref(90)
const gradingRubric=ref<Rubric|undefined>(defaultRubric())
const taskForm = reactive({
  title: '',
  type: 'reading' as TaskType,
  catalogNodeId: null as number | null,
  classIds: [] as number[],
  startDate: '',
  startClock: '',
  endDate: '',
  endClock: '',
  scoreEnabled: false,
  scoreComponent: '',
  maxScore: 10,
  description: '',
  examLimited: true,
  examLimitMinutes: 30,
  knowledgeNodeIds: [] as number[],
  resourceMode: 'upload' as ResourceMode,
  resourceId: '',
  resourceIds: [] as string[],
  resourceKeyword: '',
  uploadName: '',
  completionDuration: 60,
  completionDurationUnit: '秒' as DurationUnit,
  requireFullWatch: true,
  checkinDurationMinutes: 10,
  checkinDurationUnit: '分钟' as DurationUnit,
  restrictLocation: false,
  checkinLocation: '',
  paperMode: 'existing' as PaperMode,
  paperId: null as number | null,
  homeworkAttachment: '',
  submissionModes: ['file'] as SubmissionMode[],
})

const selectedCatalogNodeId = computed(() => taskForm.catalogNodeId ?? null)
const gradeComponentOptions = computed(() => {
  const labels = classes.value
    .filter(cls => taskForm.classIds.includes(cls.id))
    .flatMap((cls) => {
      const weights = parseCourseInfo(cls).gradeWeights
      return Array.isArray(weights)
        ? weights.map((item) => String((item as Record<string, unknown>).label || '').trim()).filter(Boolean)
        : []
    })
  return labels.length ? Array.from(new Set(labels)) : defaultGradeComponents
})
const resourceListOptions = computed(() => resourceCenterOptions.value.filter((resource) => {
  const matchesChapter = !taskForm.catalogNodeId || resource.catalogNodeId === taskForm.catalogNodeId
  const matchesType = taskForm.type === 'reading' || taskForm.type === 'video' ? resource.type === taskForm.type : true
  return matchesChapter && matchesType
}))
const filteredResourceList = computed(() => {
  const keyword = taskForm.resourceKeyword.trim().toLowerCase()
  if (!keyword) return resourceListOptions.value
  return resourceListOptions.value.filter((resource) => [resource.title, resource.sourceClass, ...knowledgeNames(resource.knowledgeNodeIds)]
    .some((value) => value.toLowerCase().includes(keyword)))
})
const selectedResources = computed(() => resourceListOptions.value.filter((resource) => taskForm.resourceIds.includes(resource.id)))
const paperOptionsForCourse = computed(() => paperOptions.value.filter(paper =>
  paper.status === 'publishable' || paper.id === activeTask.value?.paperId))
const selectedPaper = computed(() => paperOptionsForCourse.value.find((paper) => paper.id === taskForm.paperId) ?? null)
const selectedPaperTotalScore = computed(() => Number(selectedPaper.value?.totalScore || 0))
const getTaskTotalScore = () => taskForm.type === 'exam' ? selectedPaperTotalScore.value : Number(taskForm.maxScore || 0)
const classPublishOptions = computed(() => classes.value.filter(cls => cls.status !== 'ARCHIVED' || cls.id === activeTask.value?.classId))
const composeDialogTitle = computed(() => composeMode.value === 'create' ? '发布任务' : composeMode.value === 'detail' ? '任务详情' : '修改任务')
const isTaskReadOnly = computed(() => composeMode.value === 'detail')


const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const router = useRouter()
const route = useRoute()
const selectedKnowledge = ref<number[]>([])
watch(() => route.query.knowledgeNodeId, value => { selectedKnowledge.value = queryKnowledgeIds(value) }, { immediate: true })

// New tasks follow their source until the teacher changes the selection. Stored tasks are always manual.
const manualKnowledge = ref(false)
const suggestedKnowledge = computed(() => {
  if (taskForm.type === 'exam') return validKnowledge(selectedPaper.value?.knowledgeNodeIds ?? [])
  if (['video', 'reading'].includes(taskForm.type) && taskForm.resourceMode === 'center') {
    return validKnowledge(selectedResources.value.flatMap(resource => resource.knowledgeNodeIds))
  }
  return []
})
watch(suggestedKnowledge, ids => {
  if (!taskFormSyncing.value && !manualKnowledge.value) taskForm.knowledgeNodeIds = [...ids]
})
function setKnowledge(ids: number[]) {
  manualKnowledge.value = true
  taskForm.knowledgeNodeIds = ids
}
function appendSuggestions() {
  setKnowledge([...new Set([...taskForm.knowledgeNodeIds, ...suggestedKnowledge.value])])
}
function associatedKnowledge(task: TaskItem) {
  const paper = paperOptions.value.find(p => p.id === task.paperId)
  return [...new Set([...task.knowledgeNodeIds, ...(paper?.knowledgeNodeIds ?? [])])]
}

const splitDateTime = (value?: string) => {
  if (!value || value === '待设置') return { date: '', time: '' }
  const [date = '', time = ''] = value.split(' ')
  return { date, time }
}
const getDateTime = (date: string, time: string) => `${date} ${time}`.trim() || '待设置'
const setDateTimeParts = (value: string, target: 'start' | 'end') => {
  const { date, time } = splitDateTime(value)
  if (target === 'start') {
    taskForm.startDate = date
    taskForm.startClock = time
  } else {
    taskForm.endDate = date
    taskForm.endClock = time
  }
}
const checkinStartDateTime = computed({
  get: () => {
    const value = getDateTime(taskForm.startDate, taskForm.startClock)
    return value === '待设置' ? '' : value
  },
  set: (value: string) => setDateTimeParts(value, 'start'),
})
const taskStartDateTime = computed({
  get: () => checkinStartDateTime.value,
  set: (value: string) => setDateTimeParts(value, 'start'),
})
const taskEndDateTime = computed({
  get: () => {
    const value = getDateTime(taskForm.endDate, taskForm.endClock)
    return value === '待设置' ? '' : value
  },
  set: (value: string) => setDateTimeParts(value, 'end'),
})
const handleTaskUploadChange = (uploadFile: UploadFile, field: 'uploadName' | 'homeworkAttachment') => {
  const rawFile = uploadFile.raw
  if (!rawFile) return
  taskUploadFile.value = rawFile
  taskForm[field] = rawFile.name
  taskForm.resourceMode = 'upload'
  showTeacherToast?.('已选择本地文件')
}

const clearTaskUploadFile = () => {
  taskUploadFile.value = null
}

const handleTaskResourceUploadChange = (uploadFile: UploadFile) => handleTaskUploadChange(uploadFile, 'uploadName')
const handleTaskHomeworkUploadChange = (uploadFile: UploadFile) => handleTaskUploadChange(uploadFile, 'homeworkAttachment')
const getResourceKnowledgeText = (ids: number[]) => knowledgeNames(ids).join('、') || '暂无关联知识点'
const getDefaultTitle = () => {
  const scope = taskForm.catalogNodeId ? chapterTitle(taskForm.catalogNodeId) : ''
  if (taskForm.type === 'checkin') return `${scope}签到`
  if (taskForm.type === 'reading') return `${scope}文件阅读`
  if (taskForm.type === 'video') return `${scope}视频阅读`
  if (taskForm.type === 'exam') return `${scope}测验考试`
  return `${scope}作业上传`
}

const resetTypeFields = () => {
  taskForm.resourceMode = 'upload'
  taskForm.resourceId = ''
  taskForm.resourceIds = []
  taskForm.resourceKeyword = ''
  taskForm.uploadName = ''
  clearTaskUploadFile()
  taskForm.paperMode = 'existing'
  taskForm.paperId = null
  taskForm.homeworkAttachment = ''
  taskForm.submissionModes = ['file']
  taskForm.completionDuration = taskForm.type === 'video' ? 120 : 60
  taskForm.completionDurationUnit = '秒'
  taskForm.checkinDurationMinutes = 10
  taskForm.checkinDurationUnit = '分钟'
  taskForm.restrictLocation = false
  taskForm.checkinLocation = ''
  taskForm.requireFullWatch = taskForm.type === 'video'
  taskForm.maxScore = taskForm.type === 'checkin'
    ? 5
    : taskForm.type === 'exam'
      ? selectedPaperTotalScore.value
      : taskForm.type === 'homework'
        ? 100
        : 10
  taskForm.title = getDefaultTitle()
}

const resetForm = () => {
  gradingRubric.value=defaultRubric()
  manualKnowledge.value = false
  Object.assign(taskForm, {
    title: '',
    type: 'reading' as TaskType,
    catalogNodeId: null,
    classIds: teaching.classId && classPublishOptions.value.some(cls => cls.id === teaching.classId) ? [teaching.classId] : [],
    startDate: '',
    startClock: '',
    endDate: '',
    endClock: '',
    scoreEnabled: false,
    scoreComponent: '',
    maxScore: 10,
    description: '',
    examLimited: true,
    examLimitMinutes: 30,
    knowledgeNodeIds: [],
    resourceMode: 'upload' as ResourceMode,
    resourceId: '',
    resourceIds: [],
    resourceKeyword: '',
    uploadName: '',
    completionDuration: 60,
    completionDurationUnit: '秒' as DurationUnit,
    requireFullWatch: true,
    checkinDurationMinutes: 10,
    checkinDurationUnit: '分钟' as DurationUnit,
    restrictLocation: false,
    checkinLocation: '',
    paperMode: 'existing' as PaperMode,
    paperId: null as number | null,
    homeworkAttachment: '',
    submissionModes: ['file'] as SubmissionMode[],
  })
  resetTypeFields()
}

watch(() => taskForm.catalogNodeId, () => {
  if (taskFormSyncing.value || taskForm.resourceMode !== 'center') return
  taskForm.resourceIds = taskForm.resourceIds.filter(id => resourceListOptions.value.some(item => item.id === id))
})

watch(() => taskForm.type, () => {
  if (taskFormSyncing.value) return
  resetTypeFields()
})

watch(() => taskForm.resourceIds, () => {
  if (taskFormSyncing.value) return
  if (taskForm.resourceMode === 'center') {
    taskForm.resourceId = taskForm.resourceIds[0] ?? ''
  }
}, { deep: true })

watch(() => taskForm.resourceMode, (mode) => {
  if (taskFormSyncing.value) return
  if (mode === 'upload') {
    taskForm.resourceIds = []
    taskForm.resourceId = ''
    taskForm.uploadName = ''
    taskForm.homeworkAttachment = ''
  }
})

watch(() => taskForm.scoreEnabled, (enabled) => {
  if (taskFormSyncing.value) return
  taskForm.scoreComponent = enabled ? (taskForm.scoreComponent || gradeComponentOptions.value[0] || '') : ''
})

watch(selectedPaper, paper => {
  if (paper && composeMode.value === 'create' && !taskFormSyncing.value) taskForm.examLimitMinutes = paper.durationMinutes || 90
})

watch(selectedPaperTotalScore, (score) => {
  if (taskForm.type === 'exam') taskForm.maxScore = score
})

const getCompletionRate = (task: TaskItem) => task.total > 0 ? Math.round((task.completed / task.total) * 100) : 0
const getStatusMeta = (status: TaskStatus) => statusMeta[status]
const getTaskKnowledgeIds = () => [...taskForm.knowledgeNodeIds]

const groupedTasks = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  const groups: Record<TaskType, TaskItem[]> = { homework: [], exam: [], video: [], reading: [], checkin: [] }
  for (const task of tasks.value) {
    const matchesKeyword = !keyword || [task.title, task.chapter, task.related]
      .some(value => value.toLowerCase().includes(keyword))
    const matchesStatus = selectedStatus.value === '全部'
      || (selectedStatus.value === 'published' ? task.status === 'published' || task.status === 'ending' : task.status === selectedStatus.value)
    if (matchesKeyword && matchesStatus && matchesKnowledge(associatedKnowledge(task), selectedKnowledge.value)) {
      groups[task.type].push(task)
    }
  }
  return groups
})
const allTasks = computed(() => taskTypes.flatMap(type => groupedTasks.value[type]))
const filteredTasks = computed(() => selectedType.value === '全部'
  ? allTasks.value : groupedTasks.value[selectedType.value ?? 'homework'])

const pagedTasks = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredTasks.value.slice(start, start + pageSize.value)
})

const overview = computed(() => ({
  ending: filteredTasks.value.filter((task) => task.status === 'ending').length,
  grading: filteredTasks.value.filter((task) => task.status === 'grading' || task.pendingReview > 0).length,
}))

watch([searchKeyword, selectedType, selectedStatus, selectedKnowledge], () => {
  taskTable.value?.clearSelection()
  selectedTasks.value = []
  currentPage.value = 1
})

watch([currentPage, pageSize, filteredTasks], () => taskTable.value?.setScrollTop(0), { flush: 'post' })

watch(filteredTasks, (items) => {
  const maxPage = Math.max(1, Math.ceil(items.length / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})
const handleSearch = () => {
  currentPage.value = 1
  taskTable.value?.setScrollTop(0)
}

const handleReset = () => {
  searchKeyword.value = ''
  selectedKnowledge.value = []
  selectedStatus.value = '全部'
  handleSearch()
}



const getCheckinDuration = (task: TaskItem) => {
  const relativeDuration = task.deadline.match(/(\d+)\s*(秒|分钟)/)
  if (relativeDuration) return { value: Number(relativeDuration[1]), unit: relativeDuration[2] as DurationUnit }
  const start = task.startTime ? new Date(task.startTime.replace(' ', 'T')).getTime() : Number.NaN
  const end = new Date(task.deadline.replace(' ', 'T')).getTime()
  if (Number.isFinite(start) && Number.isFinite(end) && end > start) {
    const diffSeconds = Math.round((end - start) / 1000)
    return diffSeconds >= 60 && diffSeconds % 60 === 0
      ? { value: diffSeconds / 60, unit: '分钟' as DurationUnit }
      : { value: diffSeconds, unit: '秒' as DurationUnit }
  }
  return { value: 10, unit: '分钟' as DurationUnit }
}

const loadTaskIntoForm = async (task: TaskItem) => {
  gradingRubric.value=undefined
  if(task.type==='homework')gradingRubric.value=await readRubric<Rubric>(gradingPath(task.id)+'/rubric').catch(()=>undefined)
  manualKnowledge.value = true
  taskFormSyncing.value = true
  const start = splitDateTime(task.startTime)
  const end = splitDateTime(task.deadline)
  const duration = task.completionRequirement?.match(/(\d+)\s*(秒|分钟)/)
  const checkinDuration = getCheckinDuration(task)
  clearTaskUploadFile()
  const matchedResources = resourceCenterOptions.value.filter((resource) => (task.resourceIds ?? []).includes(resource.resourceId))
  const resourceMode: ResourceMode = matchedResources.length ? 'center' : 'upload'
  let matchedPaper = paperOptions.value.find((paper) => paper.id === task.paperId)
  if (task.type === 'exam') {
    try {
      const response = await getExamPaperByTask(task.id)
      const paperOption = mapPaperOption(response.data)
      const existing = paperOptions.value.find((paper) => paper.id === paperOption.id)
      if (!existing) paperOptions.value = [paperOption, ...paperOptions.value]
      matchedPaper = paperOption
    } catch {
      matchedPaper = undefined
    }
  }

  Object.assign(taskForm, {
    title: task.title,
    type: task.type,
    catalogNodeId: task.catalogNodeId ?? null,
    classIds: [task.classId],
    startDate: start.date,
    startClock: start.time,
    endDate: end.date,
    endClock: end.time,
    scoreEnabled: task.scoreEnabled,
    scoreComponent: task.scoreComponent ?? '',
    maxScore: task.type === 'exam' ? Number(matchedPaper?.totalScore || task.maxScore || 0) : task.maxScore ?? (manualReviewTypes.includes(task.type) ? 100 : 10),
    description: cleanTaskDescription(task.description),
    examLimited: parseTaskMeta(task.description).examLimited !== false,
    examLimitMinutes: Number(matchedPaper?.durationMinutes || parseTaskMeta(task.description).examLimitMinutes || 90),
    knowledgeNodeIds: [...task.knowledgeNodeIds],
    resourceMode,
    resourceId: matchedResources[0]?.id ?? '',
    resourceIds: matchedResources.map((resource) => resource.id),
    resourceKeyword: '',
    uploadName: resourceMode === 'upload' && (task.type === 'reading' || task.type === 'video') ? task.related : '',
    completionDuration: Number(duration?.[1]) || (task.type === 'video' ? 120 : 60),
    completionDurationUnit: (duration?.[2] as DurationUnit | undefined) ?? '秒',
    requireFullWatch: task.completionRequirement?.includes('完整') ?? task.type === 'video',
    checkinDurationMinutes: checkinDuration.value,
    checkinDurationUnit: checkinDuration.unit,
    restrictLocation: task.completionRequirement?.includes('限定地点') ?? false,
    checkinLocation: '',
    paperMode: matchedPaper ? 'existing' : 'new',
    paperId: matchedPaper?.id ?? null,
    homeworkAttachment: task.type === 'homework' && resourceMode === 'upload' ? task.related : '',
    submissionModes: task.completionRequirement?.includes('文字') ? ['file', 'text'] as SubmissionMode[] : ['file'] as SubmissionMode[],
  })
  await nextTick()
  taskFormSyncing.value = false
}

const openPublishDialog = () => {
  activeTask.value = null
  composeMode.value = 'create'
  resetForm()
  if (!route.query.action && selectedType.value && selectedType.value !== '全部') taskForm.type = selectedType.value
  publishDialogVisible.value = true
}

const clearActionQuery = () => {
  const nextQuery = { ...route.query }
  delete nextQuery.action
  delete nextQuery.paperId
  void router.replace({ path: route.path, query: nextQuery })
}

const preloadPaperPublishTask = async (paperId: number) => {
  const paper = paperOptions.value.find((item) => item.id === paperId)
  if (!paper || paper.status !== 'publishable') {
    showTeacherToast?.('试卷不可发布，请在题库核对题目状态和知识点快照')
    return
  }

  taskFormSyncing.value = true
  taskForm.type = 'exam'
  taskForm.catalogNodeId = null
  taskForm.paperMode = 'existing'
  taskForm.paperId = paper.id
  taskForm.title = paper.title
  taskForm.scoreEnabled = true
  taskForm.scoreComponent = gradeComponentOptions.value[0] ?? defaultGradeComponents[0]
  taskForm.maxScore = paper.totalScore
  taskForm.examLimited = true
  taskForm.examLimitMinutes = paper.durationMinutes || taskForm.examLimitMinutes
  taskForm.resourceIds = []
  taskForm.resourceId = ''
  taskForm.resourceMode = 'upload'
  taskForm.uploadName = ''
  taskForm.homeworkAttachment = ''
  taskForm.knowledgeNodeIds = validKnowledge(paper.knowledgeNodeIds)
  await nextTick()
  taskFormSyncing.value = false
}

const openInitialTaskAction = async () => {
  const action = String(route.query.action || '')
  if (action !== 'publish' && action !== 'publish-paper') return
  openPublishDialog()
  if (action === 'publish-paper') {
    const paperId = Number(route.query.paperId)
    if (Number.isFinite(paperId) && paperId > 0) {
      await preloadPaperPublishTask(paperId)
    }
  }
  clearActionQuery()
}

watch(() => route.query.action, () => {
  void openInitialTaskAction()
})

const viewTask = (task: TaskItem) => {
  router.push({
    name: 'teacher-task-submissions',
    params: { taskId: String(task.id) },
  })
}

const openDetail = async (task: TaskItem) => {
  activeTask.value = task
  composeMode.value = 'detail'
  await loadTaskIntoForm(task)
  publishDialogVisible.value = true
}

const startTaskEdit = () => {
  composeMode.value = 'edit'
}

const cancelTaskEdit = async () => {
  if (!activeTask.value) return
  await loadTaskIntoForm(activeTask.value)
  composeMode.value = 'detail'
}
const inferTaskResourceType = (fileName: string): string => {
  const lower = fileName.toLowerCase()
  if (taskForm.type === 'video' || /\.(mp4|mov|webm)$/.test(lower)) return 'VIDEO'
  if (/\.(ppt|pptx)$/.test(lower)) return 'PPT'
  if (/\.(doc|docx)$/.test(lower)) return 'DOC'
  if (/\.(png|jpg|jpeg|gif|webp)$/.test(lower)) return 'IMAGE'
  return 'PDF'
}

import {readVideoDurationSeconds} from '../../components/video/metadata'
const createUploadedTaskResource = async (classId: number, uploaderId: number) => {
  if (!taskUploadFile.value) return [] as number[]
  const file = taskUploadFile.value
  const response = await apiCreateResource({
    classId,
    catalogNodeId: selectedCatalogNodeId.value,
    uploaderId,
    resourceTitle: (taskForm.title || file.name).replace(/\.[^.]+$/, ''),
    resourceType: inferTaskResourceType(file.name),
    durationSeconds: taskForm.type==='video'?await readVideoDurationSeconds(file):undefined,
    file,
    knowledgeNodeIds: getTaskKnowledgeIds(),
    downloadEnabled: true,
  })
  return response.data?.id ? [response.data.id] : []
}

const resolveTaskResourceIds = async (classId: number, uploaderId: number) => {
  if (taskForm.resourceMode === 'upload' && ['reading', 'video', 'homework'].includes(taskForm.type)) {
    return createUploadedTaskResource(classId, uploaderId)
  }
  return taskForm.resourceIds.map(Number).filter(Number.isFinite)
}

const validateTaskForm = () => {
  if (!taskForm.classIds.length || taskForm.classIds.some(id => !classPublishOptions.value.some(cls => cls.id === id))) {
    showTeacherToast?.('请选择目标教学班')
    return false
  }
  if (!taskForm.startDate || !taskForm.startClock || (taskForm.type !== 'checkin' && !taskForm.endDate) || (taskForm.type !== 'checkin' && !taskForm.endClock)) {
    showTeacherToast?.(taskForm.type === 'checkin' ? '请设置签到开始时间' : '请设置任务开始时间和结束时间')
    return false
  }
  if (Date.parse(getTaskDeadlineAt() || '') <= Date.parse(getTaskStartAt() || '')) {
    showTeacherToast?.('截止时间应晚于任务开始时间')
    return false
  }
  if ((taskForm.type === 'reading' || taskForm.type === 'video' || taskForm.type === 'homework') && taskForm.resourceMode === 'center' && !selectedResources.value.length) {
    showTeacherToast?.('请选择教学资源')
    return false
  }
  if ((taskForm.type === 'reading' || taskForm.type === 'video') && taskForm.resourceMode === 'upload' && !taskUploadFile.value) {
    showTeacherToast?.('请上传本次任务资源')
    return false
  }
  if (taskForm.type === 'exam' && taskForm.paperMode === 'new') {
    showTeacherToast?.('请先完成手动组卷后，再选择已创建试卷发布')
    return false
  }
  if (taskForm.type === 'exam' && taskForm.paperMode === 'existing' && !selectedPaper.value) {
    showTeacherToast?.('请选择要发布的试卷')
    return false
  }
  if (taskForm.type === 'homework' && taskForm.resourceMode === 'upload' && !taskUploadFile.value && !taskForm.description.trim()) {
    showTeacherToast?.('请填写作业要求或上传附件')
    return false
  }
  if (taskForm.type === 'homework' && !taskForm.submissionModes.length) {
    showTeacherToast?.('请至少选择一种学生提交方式')
    return false
  }
  return true
}

let examRequestId = ''
watch(publishDialogVisible, visible => { if (visible) examRequestId = publicationId() })
const publishTask = async () => {
  const userId = userStore.state.user?.id
  if (!userId || savingTask.value || !validateTaskForm()) return
  savingTask.value = true

  const typeMap: Record<string, string> = {
    homework: 'HOMEWORK',
    exam: 'EXAM',
    reading: 'READING',
    video: 'VIDEO',
    checkin: 'CHECKIN',
  }

  try {
    const targetIds = Array.from(new Set(taskForm.classIds))
    if (taskForm.type === 'exam' && selectedPaper.value) {
      await publishExam(selectedPaper.value.id, {
        requestId: examRequestId || (examRequestId = publicationId()), revision: selectedPaper.value.revision,
        taskTitle: taskForm.title || selectedPaper.value.title, description:taskForm.description,
        durationMinutes: Number(taskForm.examLimitMinutes), counted: taskForm.scoreEnabled,
        scoreComponent: taskForm.scoreComponent, catalogNodeId: selectedCatalogNodeId.value,
        knowledgeNodeIds: manualKnowledge.value ? getTaskKnowledgeIds() : undefined,
        targets: targetIds.map(classId => ({classId,startAt:getTaskStartAt()!,deadlineAt:getTaskDeadlineAt()!})),
      })
      publishDialogVisible.value = false
      if (selectedType.value !== '全部') selectedType.value = taskForm.type
      currentPage.value = 1
      showTeacherToast?.('已向 ' + targetIds.length + ' 个教学班发布考试')
      await loadTasks()
      return
    }
    const results = await Promise.allSettled(targetIds.map(async classId => {
      const resourceIds = await resolveTaskResourceIds(classId, userId)
      return apiCreateTask({
        gradingRubric: taskForm.type==='homework'?gradingRubric.value:undefined,
        classId,
        catalogNodeId: selectedCatalogNodeId.value,
        creatorId: userId,
        taskTitle: taskForm.title || getDefaultTitle(),
        taskType: typeMap[taskForm.type] || 'HOMEWORK',
        description: buildTaskDescription(),
        resourceIds,
        videoThreshold: taskForm.type==='video'?videoThreshold.value:undefined,
        knowledgeNodeIds: taskForm.type === 'exam' && !manualKnowledge.value ? undefined : getTaskKnowledgeIds(),
        paperId: taskForm.type === 'exam' ? taskForm.paperId : null,
        startAt: getTaskStartAt(),
        deadlineAt: getTaskDeadlineAt(),
        submitMethod: submitMethodByType[taskForm.type],
        totalScore: getTaskTotalScore(),
        scoreComponent: taskForm.scoreEnabled ? taskForm.scoreComponent : '',
        allowLateSubmit: taskForm.type !== 'video',
        status: 'PUBLISHED',
      })
    }))
    const failed = targetIds.filter((_, index) => results[index]?.status === 'rejected')
    if (failed.length) {
      taskForm.classIds = failed
      showTeacherToast?.(`已发布 ${targetIds.length - failed.length} 个班，${failed.length} 个班失败。仅保留失败班级，请核对后重试。`)
      await loadTasks()
      return
    }
    publishDialogVisible.value = false
    if (selectedType.value !== '全部') selectedType.value = taskForm.type
    currentPage.value = 1
    showTeacherToast?.('任务已发布')
    await loadTasks()
  } catch (e) {
    showTeacherToast?.(examError(e,'发布失败，请重试'))
  } finally {
    savingTask.value = false
  }
}

const saveTaskEdit = async () => {
  if (!activeTask.value || !validateTaskForm()) return
  const current = activeTask.value
  const userId = userStore.state.user?.id
  if (!userId || savingTask.value) return
  savingTask.value = true
  const typeMap: Record<TaskType, string> = {
    homework: 'HOMEWORK', exam: 'EXAM', reading: 'READING', video: 'VIDEO', checkin: 'CHECKIN',
  }
  try {
    await apiUpdateTask(current.id, {
      gradingRubric: taskForm.type==='homework'?gradingRubric.value:undefined,
      catalogNodeId: selectedCatalogNodeId.value,
      taskTitle: taskForm.title || getDefaultTitle(),
      taskType: typeMap[taskForm.type],
      description: buildTaskDescription(),
      resourceIds: await resolveTaskResourceIds(current.classId, userId),
      knowledgeNodeIds: changedKnowledgeIds(current.knowledgeNodeIds, taskForm.knowledgeNodeIds),
      paperId: taskForm.type === 'exam' ? taskForm.paperId : null,
      startAt: getTaskStartAt(),
      deadlineAt: getTaskDeadlineAt(),
      submitMethod: submitMethodByType[taskForm.type],
      totalScore: getTaskTotalScore(),
      scoreComponent: taskForm.scoreEnabled ? taskForm.scoreComponent : '',
      allowLateSubmit: true,
    })
    await loadTasks()
    composeMode.value = 'detail'
    publishDialogVisible.value = false
    showTeacherToast?.('任务信息已保存')
  } catch {
    showTeacherToast?.('任务保存失败，请重试')
  } finally {
    savingTask.value = false
  }
}

const openComposePaper = () => {
  publishDialogVisible.value = false
  router.push('/teacher/exams/compose')
}

const deleteTask = async (task: TaskItem) => {
  try {
    await apiDeleteTask(task.id)
    selectedTasks.value = selectedTasks.value.filter((item) => item.id !== task.id)
    showTeacherToast?.('任务已删除')
    await loadTasks()
  } catch {
    showTeacherToast?.('删除失败，请重试')
  }
}

const gradeTargets = ref<number[]>([])

const handleSelectionChange = (rows: TaskItem[]) => {
  selectedTasks.value = rows
}

const batchDeleteTasks = async () => {
  if (!selectedTasks.value.length) return
  let successCount = 0
  for (const task of selectedTasks.value) {
    try {
      await apiDeleteTask(task.id)
      successCount++
    } catch {
      // continue with next
    }
  }
  showTeacherToast?.(`已批量删除 ${successCount} 项任务`)
  selectedTasks.value = []
  await loadTasks()
}

</script>

<template>
  <div class="task-page">
    <h1 class="page-title">任务中心</h1>

    <KnowledgeScopeHint v-if="route.query.knowledgeNodeId && selectedKnowledge.length" />
    <el-card class="filter-card" shadow="never">
      <div class="task-groups" role="group" aria-label="按任务类型查看">
        <button v-for="type in taskTypes" :key="type" type="button" :data-task-type="type"
          :aria-pressed="(selectedType ?? 'homework') === type" @click="selectedType = type">
          {{ typeLabels[type] }} <span>{{ groupedTasks[type].length }}</span>
        </button>
        <button type="button" data-task-type="all" :aria-pressed="selectedType === '全部'" @click="selectedType = '全部'">
          全部 <span>{{ allTasks.length }}</span>
        </button>
      </div>
      <div class="filter-form" role="search" aria-label="筛选任务">
        <el-input
          v-model="searchKeyword"
          aria-label="任务信息"
          placeholder="搜索任务名称 / 章节 / 关联内容"
          :prefix-icon="Search"
          clearable
          @keyup.enter="handleSearch"
        />
        <KnowledgeTagInput v-model="selectedKnowledge" compact title="匹配任一知识点" />
        <el-select v-model="selectedStatus" aria-label="任务状态">
          <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
        </el-select>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </div>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="table-toolbar">
        <div class="toolbar-actions">
          <el-button type="primary" :icon="Plus" @click="openPublishDialog">发布任务</el-button>
          <el-button plain :icon="Promotion" :disabled="!selectedTasks.length" @click="gradeTargets=selectedTasks.map(row=>row.id)">批量发布成绩</el-button>
          <el-button plain type="danger" :icon="Delete" :disabled="!selectedTasks.length" @click="confirmDanger(
            `确认删除选中的 ${selectedTasks.length} 项任务吗？删除后无法恢复。`,
            batchDeleteTasks,
            '批量删除任务',
          )">
            批量删除{{ selectedTasks.length ? ` (${selectedTasks.length})` : '' }}
          </el-button>
        </div>
        <div class="toolbar-summary" aria-label="任务提醒">
          <span class="summary-pill is-warning"><span>即将截止</span><strong>{{ overview.ending }}</strong></span>
          <span class="summary-pill is-danger"><span>待批改</span><strong>{{ overview.grading }}</strong></span>
        </div>
      </div>

      <el-table
        ref="taskTable"
        class="task-table"
        height="100%"
        scrollbar-always-on
        :data="pagedTasks"
        row-key="id"
        :empty-text="loading ? '正在加载任务…' : selectedType === '全部' ? '暂无匹配任务' : '暂无匹配的' + typeLabels[selectedType ?? 'homework'] + '任务'"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="40" align="center" />
        <el-table-column label="任务名称" min-width="156">
          <template #default="{ row }">
            <div class="task-title-cell">
              <strong>{{ row.title }}</strong>
              <span v-if="row.related && row.related !== row.title" :title="row.related">{{ row.related }}</span>
              <details v-if="associatedKnowledge(row).length">
                <summary>{{ associatedKnowledge(row).length }} 个知识点</summary>
                {{ knowledgeNames(associatedKnowledge(row)).join('、') }}
              </details>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-if="selectedType === '全部'" label="类型" width="82" align="center">
          <template #default="{ row }">{{ typeLabel(row.type) }}</template>
        </el-table-column>
        <el-table-column v-if="!teaching.classId" prop="className" label="教学班 · 学期" min-width="190" show-overflow-tooltip />
        <el-table-column label="起止时间" width="184">
          <template #default="{ row }">
            <div class="task-time">{{ row.startTime || '待设置' }}</div>
            <div class="task-time">至 {{ row.deadline || '待设置' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <span class="status-tag" :class="getStatusMeta(row.status).className">{{ getStatusMeta(row.status).label }}</span>
          </template>
        </el-table-column>
        <el-table-column label="完成率" min-width="130">
          <template #default="{ row }">
            <span v-if="row.statsUnavailable">统计暂不可用</span>
            <div v-else class="progress-cell">
              <el-progress :percentage="getCompletionRate(row)" :stroke-width="8" :show-text="false" />
              <span>{{ row.completed }}/{{ row.total }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="是否计分" width="90" align="center">
          <template #default="{ row }">
            <span class="grade-publish-tag" :class="row.scoreEnabled ? 'is-counted' : 'is-not-counted'">{{ row.scoreEnabled ? '计入总评' : '不计入总评' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="244" align="center" fixed="right">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button plain type="primary" size="small" @click="viewTask(row)">查看</el-button>
              <el-button plain type="primary" size="small" @click="openDetail(row)">详情</el-button>
              <el-button
                v-if="row.status !== 'draft' && !row.gradePublished"
                plain type="primary" size="small" :icon="Promotion" @click="gradeTargets = [row.id]"
              >
                发布成绩
              </el-button>
              <el-button v-else-if="row.gradePublished" plain type="primary" size="small" :icon="Promotion" disabled>已发布</el-button>
              <el-button v-else plain type="primary" size="small" :icon="Promotion" disabled title="完成批改后可发布">发布成绩</el-button>
              <el-button v-if="row.type !== 'exam'" plain type="danger" size="small" @click="confirmDanger(
                `确认删除任务“${row.title}”吗？删除后无法恢复。`,
                () => deleteTask(row),
                '删除任务',
              )">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="task-pagination">
        <span class="total-text">共 {{ filteredTasks.length }} 条</span>
        <el-config-provider :locale="zhCn">
          <el-pagination
            v-model:current-page="currentPage"
            v-model:page-size="pageSize"
            background
            layout="sizes, prev, pager, next, jumper"
            :total="filteredTasks.length"
            :page-sizes="[5, 10, 20, 50]"
          />
        </el-config-provider>
      </div>
    </el-card>

    <el-dialog v-model="publishDialogVisible" :title="composeDialogTitle" width="980px" class="task-dialog task-compose-dialog">
      <div class="task-compose-body" :class="{ 'is-readonly': isTaskReadOnly }" :inert="isTaskReadOnly || savingTask">
        <section class="task-scope-panel">
          <div class="task-scope-field">
            <span>关联章节</span>
            <el-select v-model="taskForm.catalogNodeId" clearable filterable placeholder="整门课程">
              <el-option v-for="option in chapterNodes" :key="option.id" :label="option.title" :value="option.id" />
            </el-select>
          </div>
          <div class="task-scope-field">
            <span>目标教学班</span>
            <el-select v-model="taskForm.classIds" multiple collapse-tags collapse-tags-tooltip filterable :disabled="composeMode !== 'create'" placeholder="请选择一个或多个教学班">
              <el-option v-for="option in classPublishOptions" :key="option.id" :label="classLabel(option)" :value="option.id" />
            </el-select>
          </div>
        </section>
        <section class="task-knowledge-panel">
          <div>
            <strong>关联知识点</strong>
            <span v-if="!isTaskReadOnly && ['exam', 'reading', 'video'].includes(taskForm.type)">
              {{ manualKnowledge ? '已手动调整' : '来自试卷或资源，可修改' }}
            </span>
            <el-button v-if="!isTaskReadOnly && manualKnowledge && suggestedKnowledge.length" link type="primary"
              @click="appendSuggestions">追加来源知识点</el-button>
          </div>
          <KnowledgeTagInput :model-value="taskForm.knowledgeNodeIds" :chapter-id="taskForm.catalogNodeId"
            :disabled="isTaskReadOnly" @update:model-value="setKnowledge" />
        </section>
        <el-tabs v-model="taskForm.type" class="task-type-tabs">
          <el-tab-pane label="签到" name="checkin">
            <section class="task-tab-panel">
              <div class="task-form-grid compact-grid">
                <label>任务名称</label>
                <el-input v-model="taskForm.title" placeholder="请输入签到任务名称" />
                <label>开始时间</label>
                <el-date-picker v-model="checkinStartDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="选择签到开始时间" class="task-time-picker" />
                <label>限时多久</label>
                <div class="suffix-input-row">
                  <el-input v-model.number="taskForm.checkinDurationMinutes" inputmode="numeric" class="plain-number-input" placeholder="例如 10" />
                  <el-select v-model="taskForm.checkinDurationUnit" class="duration-unit-select"><el-option label="分钟" value="分钟" /><el-option label="秒" value="秒" /></el-select>
                </div>
                <label>限制地点</label>
                <div class="switch-field-row">
                  <el-switch v-model="taskForm.restrictLocation" active-text="限制" inactive-text="不限制" />
                  <el-input v-if="taskForm.restrictLocation" v-model="taskForm.checkinLocation" placeholder="填写签到地点或范围" />
                </div>
              </div>
              <div class="inline-score-panel">
                <strong>计分设置</strong>
                <div class="score-inline-grid">
                  <span>计入成绩</span>
                  <el-switch v-model="taskForm.scoreEnabled" active-text="计入" inactive-text="不计入" />
                  <span v-if="taskForm.scoreEnabled">成绩构成</span>
                  <el-select v-if="taskForm.scoreEnabled" v-model="taskForm.scoreComponent" placeholder="选择成绩构成">
                    <el-option v-for="option in gradeComponentOptions" :key="option" :label="option" :value="option" />
                  </el-select>
                  <span>满分</span>
                  <el-input v-model.number="taskForm.maxScore" inputmode="numeric" class="plain-number-input" placeholder="请输入满分" />
                </div>
              </div>
            </section>
          </el-tab-pane>

          <el-tab-pane label="文件阅读" name="reading">
            <section class="task-tab-panel">
              <div class="task-form-grid">
                <label>任务名称</label>
                <el-input v-model="taskForm.title" placeholder="请输入文件阅读任务名称" />
                <label>起止时间</label>
                <div class="time-range-line">
                  <el-date-picker v-model="taskStartDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="开始时间" class="task-time-picker" />
                  <span>至</span>
                  <el-date-picker v-model="taskEndDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="截止时间" class="task-time-picker" />
                </div>
              </div>
              <div class="inline-score-panel">
                <strong>计分设置</strong>
                <div class="score-inline-grid">
                  <span>计入成绩</span><el-switch v-model="taskForm.scoreEnabled" active-text="计入" inactive-text="不计入" />
                  <span v-if="taskForm.scoreEnabled">成绩构成</span><el-select v-if="taskForm.scoreEnabled" v-model="taskForm.scoreComponent" placeholder="选择成绩构成"><el-option v-for="option in gradeComponentOptions" :key="option" :label="option" :value="option" /></el-select>
                  <span>满分</span><el-input v-model.number="taskForm.maxScore" inputmode="numeric" class="plain-number-input" placeholder="请输入满分" />
                </div>
              </div>
              <div class="task-upload-section">
                <div class="upload-section-head">
                  <strong>资源上传</strong>
                  <div class="resource-mode-switch"><button type="button" :class="{ active: taskForm.resourceMode === 'center' }" @click="taskForm.resourceMode = 'center'">教学资源</button><button type="button" :class="{ active: taskForm.resourceMode === 'upload' }" @click="taskForm.resourceMode = 'upload'">手动上传</button></div>
                </div>
                <div v-if="taskForm.resourceMode === 'center'" class="resource-select-panel">
                  <el-input v-model="taskForm.resourceKeyword" placeholder="检索文件名 / 教学班 / 知识点" :prefix-icon="Search" clearable />
                  <el-checkbox-group v-model="taskForm.resourceIds" class="resource-mini-list">
                    <el-checkbox v-for="resource in filteredResourceList" :key="resource.id" :label="resource.id" class="resource-mini-item" :value="resource.id">
                      <strong>{{ resource.title }}</strong><span>{{ [resource.sourceClass, getResourceKnowledgeText(resource.knowledgeNodeIds)].filter(Boolean).join(' · ') }}</span>
                    </el-checkbox>
                  </el-checkbox-group>
                  <div v-if="!filteredResourceList.length" class="resource-empty-state">本章暂无匹配资源</div>
                </div>
                <el-upload v-else class="task-upload-uploader" drag :auto-upload="false" :limit="1" :show-file-list="false" :on-change="handleTaskResourceUploadChange"><div class="task-upload-drop"><el-icon><Upload /></el-icon><strong>{{ taskForm.uploadName || '拖拽文件到此处，或点击上传' }}</strong><span>支持 PDF / Word / PPT 等文档</span></div></el-upload>
                <div class="task-form-grid single-row"><label>完成时长</label><div class="suffix-input-row"><el-input v-model.number="taskForm.completionDuration" inputmode="numeric" class="plain-number-input" placeholder="例如 60" /><el-select v-model="taskForm.completionDurationUnit" class="duration-unit-select"><el-option label="秒" value="秒" /><el-option label="分钟" value="分钟" /></el-select></div></div>
              </div>
            </section>
          </el-tab-pane>

          <el-tab-pane label="视频阅读" name="video">
            <el-form-item v-if="composeMode==='create'" label="完成要求">
              <el-input-number v-model="videoThreshold" :min="1" :max="100" :precision="0" />
              <span>　%　所有视频达标后自动提交</span>
            </el-form-item>
            <section class="task-tab-panel">
              <div class="task-form-grid">
                <label>任务名称</label>
                <el-input v-model="taskForm.title" placeholder="请输入视频阅读任务名称" />
                <label>起止时间</label>
                <div class="time-range-line">
                  <el-date-picker v-model="taskStartDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="开始时间" class="task-time-picker" />
                  <span>至</span>
                  <el-date-picker v-model="taskEndDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="截止时间" class="task-time-picker" />
                </div>
              </div>
              <div class="inline-score-panel"><strong>计分设置</strong><div class="score-inline-grid"><span>计入成绩</span><el-switch v-model="taskForm.scoreEnabled" active-text="计入" inactive-text="不计入" /><span v-if="taskForm.scoreEnabled">成绩构成</span><el-select v-if="taskForm.scoreEnabled" v-model="taskForm.scoreComponent" placeholder="选择成绩构成"><el-option v-for="option in gradeComponentOptions" :key="option" :label="option" :value="option" /></el-select><span>满分</span><el-input v-model.number="taskForm.maxScore" inputmode="numeric" class="plain-number-input" placeholder="请输入满分" /></div></div>
              <div class="task-upload-section">
                <div class="upload-section-head"><strong>资源上传</strong><div class="resource-mode-switch"><button type="button" :class="{ active: taskForm.resourceMode === 'center' }" @click="taskForm.resourceMode = 'center'">教学资源</button><button type="button" :class="{ active: taskForm.resourceMode === 'upload' }" @click="taskForm.resourceMode = 'upload'">手动上传</button></div></div>
                <div v-if="taskForm.resourceMode === 'center'" class="resource-select-panel"><el-input v-model="taskForm.resourceKeyword" placeholder="检索文件名 / 教学班 / 知识点" :prefix-icon="Search" clearable /><el-checkbox-group v-model="taskForm.resourceIds" class="resource-mini-list"><el-checkbox v-for="resource in filteredResourceList" :key="resource.id" :label="resource.id" class="resource-mini-item" :value="resource.id"><strong>{{ resource.title }}</strong><span>{{ [resource.sourceClass, getResourceKnowledgeText(resource.knowledgeNodeIds)].filter(Boolean).join(' · ') }}</span></el-checkbox></el-checkbox-group><div v-if="!filteredResourceList.length" class="resource-empty-state">本章暂无匹配资源</div></div>
                <el-upload v-else class="task-upload-uploader" drag :auto-upload="false" :limit="1" :show-file-list="false" :on-change="handleTaskResourceUploadChange"><div class="task-upload-drop"><el-icon><Upload /></el-icon><strong>{{ taskForm.uploadName || '拖拽视频到此处，或点击上传' }}</strong><span>支持 MP4 / MOV 等视频文件</span></div></el-upload>
                <div class="task-form-grid single-row"><label>观看要求</label><div class="switch-field-row"><el-switch v-model="taskForm.requireFullWatch" /><span>{{ taskForm.requireFullWatch ? '要求完整观看' : '按累计时长完成' }}</span><template v-if="!taskForm.requireFullWatch"><el-input v-model.number="taskForm.completionDuration" inputmode="numeric" class="plain-number-input mini-input" placeholder="例如 5" /><el-select v-model="taskForm.completionDurationUnit" class="duration-unit-select"><el-option label="分钟" value="分钟" /><el-option label="秒" value="秒" /></el-select></template></div></div>
              </div>
            </section>
          </el-tab-pane>

          <el-tab-pane label="测验考试" name="exam">
            <section class="task-tab-panel">
              <div class="task-form-grid">
                <label>任务名称</label>
                <el-input v-model="taskForm.title" placeholder="请输入测验考试任务名称" />
                <label>起止时间</label>
                <div class="time-range-line">
                  <el-date-picker v-model="taskStartDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="开始时间" class="task-time-picker" />
                  <span>至</span>
                  <el-date-picker v-model="taskEndDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="截止时间" class="task-time-picker" />
                </div>
              </div>
              <div class="inline-score-panel">
                <strong>计分设置</strong>
                <div class="score-inline-grid">
                  <span>计入成绩</span><el-switch v-model="taskForm.scoreEnabled" active-text="计入" inactive-text="不计入" />
                  <span v-if="taskForm.scoreEnabled">成绩构成</span><el-select v-if="taskForm.scoreEnabled" v-model="taskForm.scoreComponent" placeholder="选择成绩构成"><el-option v-for="option in gradeComponentOptions" :key="option" :label="option" :value="option" /></el-select>
                </div>
              </div>
              <div class="submission-entry-panel flat-entry-panel"><span>考试限时</span><div class="switch-field-row"><el-input-number v-model="taskForm.examLimitMinutes" :min="1" :max="1440" :precision="0" /><span>分钟</span></div></div>
              <div class="task-paper-section">
                <div class="upload-section-head"><strong>试卷</strong><div class="resource-mode-switch"><button type="button" :class="{ active: taskForm.paperMode === 'existing' }" @click="taskForm.paperMode = 'existing'">已有试卷</button><button type="button" :class="{ active: taskForm.paperMode === 'new' }" @click="taskForm.paperMode = 'new'">手动创建</button></div></div>
                <div v-if="taskForm.paperMode === 'existing'" class="paper-select-panel">
                  <el-select v-model="taskForm.paperId" placeholder="从试卷管理中选择已创建试卷">
                    <el-option v-for="paper in paperOptionsForCourse" :key="paper.id" :label="`${paper.title} · ${paper.questionCount}题 · ${paper.totalScore}分`" :value="paper.id" />
                  </el-select>
                  <div v-if="selectedPaper" class="paper-score-note"><span>试卷满分</span><strong>{{ selectedPaper.totalScore }} 分</strong></div>
                  <div v-if="!paperOptionsForCourse.length" class="resource-empty-state">暂无可用试卷</div>
                </div>
                <div v-else class="compose-paper-entry">
                  <div><strong>手动创建试卷</strong></div>
                  <el-button type="primary" :icon="Plus" @click="openComposePaper">去手动组卷</el-button>
                </div>
              </div>
            </section>
          </el-tab-pane>

          <el-tab-pane label="作业上传" name="homework">
            <section class="task-tab-panel">
              <div class="task-form-grid">
                <label>任务名称</label><el-input v-model="taskForm.title" placeholder="请输入作业任务名称" />
                <label>起止时间</label><div class="time-range-line"><el-date-picker v-model="taskStartDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="开始时间" class="task-time-picker" /><span>至</span><el-date-picker v-model="taskEndDateTime" type="datetime" format="YYYY年M月D日 HH:mm:ss" value-format="YYYY-MM-DD HH:mm:ss" placeholder="截止时间" class="task-time-picker" /></div>
                <label>作业要求</label>
                <el-input v-model="taskForm.description" type="textarea" :rows="2" resize="vertical" placeholder="填写作业要求，或在下方上传附件" />
              </div>
              <div class="inline-score-panel">
                <strong>计分设置</strong>
                <div class="score-inline-grid">
                  <span>计入成绩</span><el-switch v-model="taskForm.scoreEnabled" active-text="计入" inactive-text="不计入" />
                  <span v-if="taskForm.scoreEnabled">成绩构成</span><el-select v-if="taskForm.scoreEnabled" v-model="taskForm.scoreComponent" placeholder="选择成绩构成"><el-option v-for="option in gradeComponentOptions" :key="option" :label="option" :value="option" /></el-select>
                  <span>满分</span><el-input v-model.number="taskForm.maxScore" inputmode="numeric" class="plain-number-input" placeholder="请输入满分" />
                </div>
              </div>
              <GradingRubric v-if="gradingRubric" v-model="gradingRubric" />
              <div class="task-upload-section">
                <div class="upload-section-head"><strong>任务附件</strong><div class="resource-mode-switch"><button type="button" :class="{ active: taskForm.resourceMode === 'center' }" @click="taskForm.resourceMode = 'center'">教学资源</button><button type="button" :class="{ active: taskForm.resourceMode === 'upload' }" @click="taskForm.resourceMode = 'upload'">手动上传</button></div></div>
                <div v-if="taskForm.resourceMode === 'center'" class="resource-select-panel"><el-input v-model="taskForm.resourceKeyword" placeholder="检索文件名 / 教学班 / 知识点" :prefix-icon="Search" clearable /><el-checkbox-group v-model="taskForm.resourceIds" class="resource-mini-list"><el-checkbox v-for="resource in filteredResourceList" :key="resource.id" :label="resource.id" class="resource-mini-item" :value="resource.id"><strong>{{ resource.title }}</strong><span>{{ [resource.sourceClass, getResourceKnowledgeText(resource.knowledgeNodeIds)].filter(Boolean).join(' · ') }}</span></el-checkbox></el-checkbox-group><div v-if="!filteredResourceList.length" class="resource-empty-state">本章暂无匹配资源</div></div>
                <el-upload v-else class="task-upload-uploader" drag :auto-upload="false" :limit="1" :show-file-list="false" :on-change="handleTaskHomeworkUploadChange"><div class="task-upload-drop"><el-icon><Upload /></el-icon><strong>{{ taskForm.homeworkAttachment || '拖拽文件到此处，或点击上传' }}</strong><span>上传作业要求、模板或项目资料</span></div></el-upload>
              </div>
              <div class="submission-entry-panel flat-entry-panel"><span>学生提交入口</span><el-checkbox-group v-model="taskForm.submissionModes"><el-checkbox label="file">上传文件</el-checkbox><el-checkbox label="text">填写文字</el-checkbox></el-checkbox-group></div>
            </section>
          </el-tab-pane>
        </el-tabs>
      </div>
      <template #footer>
        <div v-if="composeMode === 'create'" class="dialog-actions"><el-button @click="publishDialogVisible = false">取消</el-button><el-button type="primary" :loading="savingTask" @click="publishTask">发布</el-button></div>
        <div v-else-if="composeMode === 'detail'" class="dialog-actions"><el-button @click="publishDialogVisible = false">关闭</el-button><el-button v-if="activeTask?.type !== 'exam'" type="primary" :icon="Edit" @click="startTaskEdit">修改</el-button></div>
        <div v-else class="dialog-actions"><el-button @click="cancelTaskEdit">取消修改</el-button><el-button type="primary" :loading="savingTask" @click="saveTaskEdit">保存</el-button></div>
      </template>
    </el-dialog>
    <PublishGrades v-model="gradeTargets" @published="loadTasks"/>
  </div>
</template>

<style scoped>
.task-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: 18px 28px;
  background: #f5f7f8;
  box-sizing: border-box;
  color: #20363e;
}

.page-title {
  margin: 0 0 12px;
  color: #20363e;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 0;
}

.filter-card,
.table-card {
  border: 1px solid #e0e8e9;
  border-radius: 10px;
  box-shadow: none;
}

.filter-card {
  flex: none;
  margin-bottom: 12px;
}

.filter-card :deep(.el-card__body) {
  padding: 0 18px 14px;
}

.task-groups {
  display: flex;
  gap: clamp(18px, 2vw, 32px);
  overflow-x: auto;
  border-bottom: 1px solid #dfe9e8;
  margin-bottom: 12px;
}
.task-groups button {
  display: inline-flex;
  align-items: baseline;
  gap: 7px;
  flex-shrink: 0;
  padding: 15px 0 13px;
  color: #455a60;
  font-size: 15px;
  border: 0;
  border-bottom: 3px solid transparent;
  background: transparent;
  cursor: pointer;
}
.task-groups button span { font-size: 13px; font-variant-numeric: tabular-nums }
.task-groups button:hover { color: var(--el-color-primary) }
.task-groups button[aria-pressed="true"] { color: #066f63; border-color: #078271; font-weight: 600 }
.task-groups button:focus-visible { outline: 2px solid var(--el-color-primary); outline-offset: -2px }
.task-time { white-space: nowrap; font-variant-numeric: tabular-nums }

.filter-form {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr) minmax(115px, .55fr) auto;
  gap: 12px;
  align-items: center;
}

.filter-form > * { min-width: 0; }
.filter-actions { display: flex; gap: 10px; }
.filter-actions :deep(.el-button),
.table-toolbar :deep(.el-button) { margin: 0; }

.filter-actions :deep(.el-button--primary),
.table-toolbar :deep(.el-button--primary),
.task-dialog :deep(.el-button--primary),
.task-detail-dialog :deep(.el-button--primary),
.task-submission-dialog :deep(.el-button--primary),
.task-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
  --el-button-bg-color: var(--el-color-primary);
  --el-button-border-color: var(--el-color-primary);
  --el-button-hover-bg-color: var(--el-color-primary-dark-2);
  --el-button-hover-border-color: var(--el-color-primary-dark-2);
  background-color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}

.table-card {
  flex: 1 0 260px;
  min-height: 0;
}

.table-card :deep(.el-card__body) {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto;
  grid-template-columns: minmax(0, 1fr);
  height: 100%;
  padding: 0;
}

.task-table :deep(.el-scrollbar__wrap) { overscroll-behavior: contain; }

.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 18px;
  border-bottom: 1px solid #edf1f7;
}

.toolbar-actions,
.toolbar-summary {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.toolbar-summary {
  flex: 1;
  justify-content: flex-end;
  gap: 18px;
}

.summary-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #64748b;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
}

.summary-pill strong {
  font-size: 16px;
  line-height: 1;
}

.summary-pill.is-warning strong {
  color: #d97706;
}

.summary-pill.is-danger strong {
  color: #20363e;
}

.task-table :deep(.cell) { padding-inline: 8px }
.task-table :deep(.el-table__header th) {
  height: 42px;
  background: #f3f7f7;
  color: #20363e;
  font-size: 14px;
  font-weight: 700;
}

.task-table :deep(.el-table__row) {
  height: 64px;
}

.task-table :deep(.el-table__cell) {
  color: #20363e;
}

.task-title-cell {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.task-title-cell strong {
  color: #20363e;
  font-size: 15px;
}

.task-title-cell span, .task-title-cell details {
  color: #546971;
  font-size: 13px;
}
.task-title-cell span { white-space: nowrap; overflow: hidden; text-overflow: ellipsis }
.task-title-cell summary { cursor: pointer; width: fit-content; color: var(--el-color-primary) }
.task-title-cell summary:hover { text-decoration: underline }

.status-tag {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 72px;
  height: 26px;
  padding: 0 10px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 700;
}

.status-draft { background: #f1f5f9; color: #64748b; }
.status-published { background: #eaf7f5; color: #147c73; }
.status-ending { background: #fff7ed; color: #c2410c; }
.status-grading { background: #eff6ff; color: #1d4ed8; }
.status-reviewed { background: #fff5e7; color: #b76a08; }
.status-ended { background: #f1f5f9; color: #475569; }

.grade-publish-tag {
  display: inline-flex;
  white-space: nowrap;
  min-width: 58px;
  height: 26px;
  align-items: center;
  justify-content: center;
  padding: 0 5px;
  border-radius: 5px;
  font-size: 12px;
  font-weight: 700;
}

.grade-publish-tag.is-counted { background: #e8f8f5; color: #16867c; }
.grade-publish-tag.is-not-counted { background: #f1f5f9; color: #64748b; }

.progress-cell {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
}

.progress-cell span {
  color: #64748b;
  font-size: 12px;
}

.review-count {
  color: #c2410c;
}

.table-actions {
  display: flex;
  justify-content: center;
  gap: 8px;
}

.table-actions :deep(.el-button) {
  padding-inline: 6px;
  margin: 0;
  border-radius: 6px;
}

.task-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 10px 18px;
  border-top: 1px solid #edf1f7;
}

.total-text {
  flex-shrink: 0;
  color: #20363e;
  font-size: 15px;
}

.task-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 32px;
  --el-pagination-button-height: 32px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: var(--el-color-primary);
  flex-wrap: wrap;
  justify-content: flex-end;
}




.task-knowledge-panel {
  display: grid;
  grid-template-columns: 190px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
  margin: 16px 0 18px;
  padding: 16px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #fbfdff;
}

.task-knowledge-panel strong {
  display: block;
  color: #20363e;
  font-size: 15px;
}

.task-knowledge-panel span {
  display: block;
  margin-top: 6px;
  color: #64748b;
  font-size: 12px;
  line-height: 1.6;
}
.task-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

.task-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.task-form :deep(.el-form-item:first-child),
.task-form :deep(.el-form-item:nth-last-child(-n + 2)) {
  grid-column: 1 / -1;
}

.task-form :deep(.el-input__wrapper),
.task-form :deep(.el-select__wrapper),
.task-form :deep(.el-textarea__inner) {
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.type-radio-group {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.type-radio-group :deep(.el-radio-button__inner) {
  border: 1px solid #dbe4f0;
  border-radius: 6px;
  box-shadow: none;
}


.task-form .is-full-row,
.task-form .score-setting-row,
.task-form .description-row {
  grid-column: 1 / -1;
}

.task-form :deep(.el-date-editor.el-input),
.task-form :deep(.el-date-editor.el-input__wrapper) {
  width: 100%;
}

.type-picker,
.score-setting {
  display: flex;
  width: 100%;
  flex-direction: column;
  gap: 10px;
}

.type-picker p,
.score-setting span {
  margin: 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.5;
}

.score-setting {
  flex-direction: row;
  align-items: center;
  flex-wrap: wrap;
}

.score-setting :deep(.el-select) {
  width: 220px;
}
.detail-dialog-content {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

.detail-section {
  padding: 18px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fbff;
}

.detail-section-main {
  grid-column: 1 / -1;
}

.detail-section h3 {
  margin: 0 0 14px;
  color: #20363e;
  font-size: 16px;
}

.detail-section p {
  margin: 8px 0;
  color: #20363e;
  line-height: 1.7;
}

.detail-section span {
  display: inline-block;
  min-width: 76px;
  color: #64748b;
}

.detail-info-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 18px;
}

.knowledge-detail em {
  display: inline-flex;
  margin: 0 6px 4px 0;
  padding: 2px 8px;
  color: #168f86;
  font-style: normal;
  background: #eaf9f7;
  border-radius: 4px;
}

.knowledge-detail i {
  color: #9aa8b8;
  font-style: normal;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}


:global(.task-dialog.task-compose-dialog .el-dialog) {
  max-width: calc(100vw - 48px);
  border-radius: 8px;
}

:global(.task-dialog.task-compose-dialog .el-dialog__header) {
  padding: 22px 26px 18px;
  border-bottom: 1px solid #eef2f7;
}

:global(.task-dialog.task-compose-dialog .el-dialog__body) {
  padding: 22px 26px;
}

:global(.task-dialog.task-compose-dialog .el-dialog__footer) {
  padding: 0 26px 24px;
}

.task-compose-body {
  min-height: 560px;
}

.task-scope-panel {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(300px, 1.4fr);
  gap: 14px;
  margin-bottom: 18px;
  padding: 14px 16px;
  border: 1px solid #dbeafe;
  border-radius: 6px;
  background: #f8fbff;
}

.task-scope-field {
  display: grid;
  gap: 8px;
}

.task-scope-field > span,
.task-form-grid > label,
.score-inline-grid > span,
.flat-entry-panel > span {
  color: #52637a;
  font-size: 14px;
  font-weight: 700;
}

.task-type-tabs :deep(.el-tabs__header) {
  margin-bottom: 18px;
}

.task-type-tabs :deep(.el-tabs__item) {
  height: 46px;
  padding: 0 34px;
  color: #64748b;
  font-size: 16px;
  font-weight: 700;
}

.task-type-tabs :deep(.el-tabs__item.is-active) {
  color: #2b84d6;
}

.task-tab-panel {
  display: grid;
  gap: 18px;
  min-height: 360px;
}

.task-form-grid {
  display: grid;
  grid-template-columns: 92px minmax(0, 1fr);
  gap: 16px 18px;
  align-items: center;
}

.task-form-grid.compact-grid {
  max-width: 760px;
}

.task-form-grid.single-row {
  margin-top: 14px;
}

.time-inline-group,
.suffix-input-row,
.switch-field-row {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.time-inline-group :deep(.el-input) {
  max-width: 190px;
}

.time-range-line {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) auto minmax(220px, 1fr);
  align-items: center;
  gap: 10px;
  max-width: 640px;
  min-width: 0;
}

.time-range-line > span {
  color: #64748b;
  font-size: 14px;
  font-weight: 700;
}

.task-time-picker {
  width: 100%;
  max-width: 300px;
}

.duration-unit-select {
  width: 104px;
  flex: 0 0 104px;
}

.pretty-time-single,
.pretty-time-range {
  display: grid;
  align-items: stretch;
  gap: 12px;
  min-width: 0;
}

.pretty-time-single {
  grid-template-columns: minmax(180px, 240px) minmax(120px, 160px);
}

.pretty-time-single > div,
.time-node {
  display: grid;
  gap: 7px;
  padding: 10px 12px;
  border: 1px solid #dbe4f0;
  border-radius: 7px;
  background: #fbfdff;
}

.pretty-time-single span,
.time-node strong {
  color: #52637a;
  font-size: 13px;
  font-weight: 800;
}

.pretty-time-single :deep(.el-input__wrapper),
.time-node :deep(.el-input__wrapper) {
  min-height: 34px;
  background: #ffffff;
}

.pretty-time-range {
  grid-template-columns: minmax(240px, 1fr) 42px minmax(240px, 1fr);
}

.time-node {
  grid-template-columns: 52px minmax(150px, 1fr) minmax(96px, 0.55fr);
  align-items: center;
}

.time-divider {
  display: grid;
  place-items: center;
  color: #2b84d6;
  font-size: 14px;
  font-weight: 800;
}

.resource-mode-switch {
  display: inline-flex;
  flex-shrink: 0;
  padding: 3px;
  border: 1px solid #dbe4f0;
  border-radius: 7px;
  background: #f8fbff;
}

.resource-mode-switch button {
  min-width: 86px;
  height: 32px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: #64748b;
  cursor: pointer;
  font-weight: 800;
}

.resource-mode-switch button.active {
  background: #ffffff;
  color: #2b84d6;
  box-shadow: 0 0 0 1px #4f95ff inset, 0 4px 12px rgba(79, 149, 255, 0.12);
}

.resource-select-panel {
  display: grid;
  gap: 12px;
}

.resource-mini-list {
  display: grid;
  gap: 10px;
  max-height: 220px;
  overflow: auto;
  padding-right: 4px;
}

.resource-mini-list::-webkit-scrollbar {
  width: 6px;
}

.resource-mini-list::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background: #cbd5e1;
}

.resource-mini-item {
  min-height: 58px;
  margin-right: 0;
  padding: 10px 12px;
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  background: #ffffff;
}

.resource-mini-item:hover {
  border-color: #4f95ff;
  background: #f8fbff;
}

.resource-mini-item :deep(.el-checkbox__label) {
  display: grid;
  gap: 4px;
  width: 100%;
  min-width: 0;
}

.resource-mini-item strong {
  color: #20363e;
  font-size: 14px;
  line-height: 1.3;
}

.resource-mini-item span,
.resource-empty-state {
  color: #64748b;
  font-size: 13px;
}

.resource-empty-state {
  padding: 18px;
  border: 1px dashed #cbd5e1;
  border-radius: 7px;
  background: #f8fbff;
  text-align: center;
}

.range-time-group {
  display: grid;
  grid-template-columns: minmax(160px, 1fr) minmax(110px, 0.7fr) minmax(160px, 1fr) minmax(110px, 0.7fr);
  gap: 12px;
}

.suffix-input-row :deep(.el-input) {
  max-width: 240px;
}

.suffix-input-row > span,
.switch-field-row > span,
.upload-section-head > span,
.task-upload-drop > span,
.empty-task-panel > span {
  color: #64748b;
  font-size: 14px;
}

.switch-field-row :deep(.el-input) {
  max-width: 360px;
}

.mini-input {
  max-width: 120px;
}

.inline-score-panel,
.task-upload-section,
.task-paper-section,
.flat-entry-panel {
  padding: 16px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
}

.inline-score-panel {
  display: grid;
  gap: 14px;
}

.inline-score-panel > strong,
.upload-section-head > strong,
.empty-task-panel > strong {
  color: #20363e;
  font-size: 16px;
}

.score-inline-grid {
  display: grid;
  grid-template-columns: 76px minmax(120px, 180px) 76px minmax(180px, 1fr) 48px minmax(120px, 180px);
  gap: 12px;
  align-items: center;
}

.task-upload-section {
  display: grid;
  gap: 14px;
}

.task-paper-section,
.paper-select-panel {
  display: grid;
  gap: 14px;
}

.paper-score-note {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  border-radius: 8px;
  background: #f8fafc;
  color: #52637a;
  font-weight: 700;
}

.paper-score-note strong {
  color: #20363e;
  font-size: 16px;
}

.compose-paper-entry {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-height: 72px;
  padding: 14px 16px;
  border: 1px solid #e2e8f0;
  border-radius: 7px;
  background: #f8fbff;
}

.compose-paper-entry div {
  display: grid;
  gap: 5px;
}

.compose-paper-entry strong {
  color: #20363e;
  font-size: 15px;
}

.compose-paper-entry span {
  color: #64748b;
  font-size: 13px;
}

.upload-section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
}

.task-upload-drop {
  display: grid;
  min-height: 150px;
  place-items: center;
  align-content: center;
  gap: 10px;
  border: 1px dashed #4f95ff;
  border-radius: 8px;
  background: #fbfdff;
  cursor: pointer;
  transition: background 0.18s ease, border-color 0.18s ease;
}

.task-upload-drop:hover {
  border-color: #2b84d6;
  background: #f5f9ff;
}

.task-upload-drop :deep(.el-icon) {
  color: var(--el-color-primary);
  font-size: 36px;
}

.task-upload-drop > strong {
  color: #4b5563;
  font-size: 15px;
  font-weight: 500;
}

.flat-entry-panel {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
}

.flat-entry-panel :deep(.el-checkbox-group) {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}

.empty-task-panel {
  min-height: 280px;
  place-items: center;
  align-content: center;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
  background: #f8fbff;
  text-align: center;
}

.task-compose-body :deep(.el-input__wrapper),
.task-compose-body :deep(.el-select__wrapper),
.task-compose-body :deep(.el-textarea__inner) {
  min-height: 38px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #d8e2ee inset;
}

.task-compose-body.is-readonly {
  cursor: default;
}

.task-compose-body.is-readonly :deep(.el-input__wrapper),
.task-compose-body.is-readonly :deep(.el-select__wrapper),
.task-compose-body.is-readonly :deep(.el-textarea__inner),
.task-compose-body.is-readonly .inline-score-panel,
.task-compose-body.is-readonly .task-upload-section,
.task-compose-body.is-readonly .task-paper-section,
.task-compose-body.is-readonly .flat-entry-panel {
  background: #f8fafc;
}

.submission-master-detail {
  display: grid;
  grid-template-columns: 310px minmax(0, 1fr);
  gap: 16px;
  height: min(68vh, 700px);
  min-height: 540px;
  overflow: hidden;
}

.submission-student-panel,
.submission-content-panel {
  min-width: 0;
  border: 1px solid #e4ebf4;
  border-radius: 8px;
  background: #ffffff;
}

.submission-student-panel {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  overflow: hidden;
}

.submission-list-head,
.submission-profile-head,
.submission-section-head,
.submission-score-section {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.submission-list-head {
  padding: 18px;
  border-bottom: 1px solid #edf1f7;
}

.submission-list-head h3,
.submission-profile-head h3,
.submission-work-section h4,
.submission-score-section h4 {
  margin: 0;
  color: #20363e;
}

.submission-list-head h3 {
  margin-bottom: 5px;
  font-size: 16px;
}

.submission-list-head span,
.submission-list-head > strong,
.submission-profile-head p,
.submission-profile-head > div > span,
.submission-section-head span,
.submission-score-section span {
  color: #64748b;
  font-size: 12px;
}

.submission-student-list {
  display: grid;
  grid-auto-rows: max-content;
  gap: 8px;
  padding: 10px;
  overflow-y: auto;
}

.submission-student-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 66px;
  padding: 10px 12px;
  border: 1px solid #edf2f7;
  border-radius: 8px;
  background: #fbfdff;
  text-align: left;
  cursor: pointer;
  transition: background 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}

.submission-student-item:hover,
.submission-student-item.active {
  border-color: var(--el-color-primary);
  background: #f0fbf9;
  box-shadow: 0 6px 16px rgba(47, 184, 170, 0.1);
}

.submission-student-main {
  display: grid;
  gap: 6px;
  min-width: 0;
}

.submission-student-main strong,
.submission-student-main em {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.submission-student-main strong {
  color: #20363e;
  font-size: 15px;
}

.submission-student-main em {
  color: #64748b;
  font-size: 12px;
  font-style: normal;
}

.submission-status {
  display: inline-flex;
  min-width: 56px;
  min-height: 26px;
  align-items: center;
  justify-content: center;
  padding: 0 8px;
  border-radius: 5px;
  font-size: 12px;
  font-weight: 700;
}

.submission-status.large {
  min-width: 68px;
  min-height: 30px;
}

.submission-status.is-submitted { background: #e8f8f5; color: #16867c; }
.submission-status.is-late { background: #fff5e7; color: #b76a08; }
.submission-status.is-missing { background: #f1f5f9; color: #64748b; }

.submission-content-panel {
  display: grid;
  grid-auto-rows: max-content;
  gap: 18px;
  padding: 22px;
  overflow-y: auto;
}

.submission-profile-head {
  align-items: flex-start;
  padding-bottom: 18px;
  border-bottom: 1px solid #edf1f7;
}

.submission-profile-head h3 {
  margin: 5px 0;
  font-size: 21px;
}

.submission-profile-head p {
  margin: 0;
}

.submission-summary-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.submission-summary-grid p {
  display: grid;
  gap: 7px;
  min-height: 74px;
  margin: 0;
  padding: 13px 14px;
  border: 1px solid #e7edf5;
  border-radius: 7px;
  background: #f8fbff;
}

.submission-summary-grid span {
  color: #64748b;
  font-size: 12px;
}

.submission-summary-grid strong {
  overflow-wrap: anywhere;
  color: #20363e;
  font-size: 14px;
  line-height: 1.5;
}

.submission-work-section,
.submission-score-section {
  padding: 18px;
  border: 1px solid #e4ebf4;
  border-radius: 8px;
  background: #ffffff;
}

.submission-section-head {
  align-items: flex-start;
}

.submission-section-head h4,
.submission-score-section h4 {
  margin-bottom: 5px;
  font-size: 16px;
}

.submission-section-head :deep(.el-icon) {
  color: var(--el-color-primary);
  font-size: 26px;
}

.submission-work-content {
  min-height: 90px;
  margin: 18px 0;
  padding: 16px;
  border-left: 3px solid var(--el-color-primary);
  background: #f8fbff;
  color: #334155;
  line-height: 1.8;
}

.submission-file-list {
  display: grid;
  gap: 10px;
}

.submission-file-item,
.submission-file-item > span,
.submission-score-control,
.submission-progress-detail {
  display: flex;
  align-items: center;
}

.submission-file-item {
  justify-content: space-between;
  gap: 12px;
  min-height: 54px;
  padding: 8px 10px 8px 14px;
  border: 1px solid #e3eaf3;
  border-radius: 7px;
  background: #fbfdff;
}

.submission-file-item > span {
  gap: 9px;
  min-width: 0;
}

.submission-file-item strong {
  overflow: hidden;
  color: #334155;
  font-size: 14px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.submission-progress-detail {
  gap: 16px;
}

.submission-progress-detail :deep(.el-progress) {
  flex: 1;
}

.submission-progress-detail > span {
  color: #64748b;
  font-size: 13px;
}

.submission-score-control {
  gap: 10px;
}

.submission-score-control > span {
  font-size: 14px;
}

.plain-number-input :deep(input[type='number'])::-webkit-outer-spin-button,
.plain-number-input :deep(input[type='number'])::-webkit-inner-spin-button {
  margin: 0;
  appearance: none;
}

.plain-number-input :deep(input[type='number']) {
  appearance: textfield;
}
:global(.task-dialog .el-dialog),
:global(.task-detail-dialog .el-dialog),
:global(.task-submission-dialog .el-dialog) {
  border-radius: 8px;
}

:global(.task-submission-dialog .el-dialog) {
  max-width: calc(100vw - 32px);
}

:global(.task-dialog .el-dialog__header),
:global(.task-detail-dialog .el-dialog__header),
:global(.task-submission-dialog .el-dialog__header) {
  padding: 20px 24px 14px;
  border-bottom: 1px solid #edf1f7;
  color: #20363e;
  font-weight: 700;
}

:global(.task-dialog .el-dialog__body),
:global(.task-detail-dialog .el-dialog__body),
:global(.task-submission-dialog .el-dialog__body) {
  padding: 22px 24px;
}

:global(.task-dialog .el-dialog__footer),
:global(.task-detail-dialog .el-dialog__footer),
:global(.task-submission-dialog .el-dialog__footer) {
  padding: 12px 24px 20px;
}

@media (max-width: 1180px), (max-height: 780px) {
  .task-page { padding: 10px 16px; }
  .page-title { margin-bottom: 8px; font-size: 20px; }
  .task-groups { margin-bottom: 10px; }
  .task-groups button { padding-block: 10px; }
  .filter-card { margin-bottom: 10px; }
  .filter-card :deep(.el-card__body) { padding: 0 14px 10px; }
  .table-toolbar, .task-pagination { padding: 8px 14px; }
}

@media (max-width: 1000px) {
  .filter-form { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
  .filter-actions { justify-content: flex-end; }
  .table-toolbar, .task-pagination { flex-wrap: wrap; gap: 8px; }
  .toolbar-summary { flex: none; }
  .table-card { flex-basis: 340px; }
}

@media (max-width: 900px) {
  .task-form,
  .task-scope-panel,
  .task-form-grid,
  .score-inline-grid,
  .detail-dialog-content,
  .detail-info-grid,
  .submission-master-detail,
  .submission-summary-grid {
    grid-template-columns: 1fr;
  }

  .submission-master-detail {
    height: auto;
    min-height: 0;
    overflow: visible;
  }

  .submission-student-list {
    max-height: 250px;
  }

  .submission-content-panel {
    overflow: visible;
  }

  .submission-score-section,
  .submission-score-control,
  .submission-progress-detail {
    align-items: stretch;
    flex-direction: column;
  }

  .time-range-line {
    grid-template-columns: 1fr;
    max-width: none;
  }

  .task-time-picker {
    max-width: none;
  }

  .switch-field-row {
    flex-wrap: wrap;
  }

  .compose-paper-entry {
    align-items: stretch;
    flex-direction: column;
  }

  .dialog-actions {
    align-items: stretch;
    flex-direction: column;
  }

  .dialog-actions :deep(.el-button) {
    width: 100%;
  }
}
</style>
