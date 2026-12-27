<script setup lang="ts">
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import type { UploadFile } from 'element-plus'
import KnowledgeTagInput from '../../components/teacher/KnowledgeTagInput.vue'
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
  publishTaskGrades as apiPublishTaskGrades,
  deleteTask as apiDeleteTask,
  listTaskSubmissions as apiListTaskSubmissions,
  type LearningTask,
  type TaskSubmission,
} from '../../api/tasks'
import { getClasses, type TeachingClass } from '../../api/classes'
import { getExamAttemptsByTask, getExamPaperByTask, getExamPapers, type ExamPaperDetail } from '../../api/exams'
import { getResources, createResource as apiCreateResource, type CourseResource } from '../../api/resources'
import { confirmDanger, confirmPrimary } from '../../utils/confirm'
import {
  addKnowledgeNode,
  knowledgeNames,
  listKnowledgeNodes,
  setKnowledgeAssociation,
} from '../../stores/knowledgeHub'

type TaskType = 'reading' | 'video' | 'checkin' | 'exam' | 'homework'
type TaskStatus = 'draft' | 'published' | 'ending' | 'grading' | 'reviewed' | 'ended'
type ResourceMode = 'center' | 'upload'
type PaperMode = 'existing' | 'new'
type SubmissionMode = 'file' | 'text'
type DurationUnit = '秒' | '分钟'
type PaperStatus = 'publishable' | 'draft'

interface PaperOption {
  id: number
  classId: number | null
  title: string
  course: string
  totalScore: number
  durationMinutes: number
  questionCount: number
  status: PaperStatus
}

interface TaskResourceOption {
  id: string
  resourceId: number
  title: string
  type: TaskType
  course: string
  chapter: string
  knowledgeNodeIds: number[]
}

type ComposeMode = 'create' | 'detail' | 'edit'

interface TaskItem {
  id: number
  classId: number
  title: string
  type: TaskType
  course: string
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
  knowledgeNodeIds?: number[]
  knowledgePoints?: string[]
  gradePublished?: boolean
  statusCode?: string
  paperId?: number | null
}

const typeMeta: Record<TaskType, { label: string; className: string }> = {
  reading: { label: '文件阅读', className: 'type-reading' },
  video: { label: '视频阅读', className: 'type-video' },
  checkin: { label: '签到', className: 'type-checkin' },
  exam: { label: '测验考试', className: 'type-exam' },
  homework: { label: '作业上传', className: 'type-homework' },
}

const statusMeta: Record<TaskStatus, { label: string; className: string }> = {
  draft: { label: '待进行', className: 'status-draft' },
  published: { label: '进行中', className: 'status-published' },
  ending: { label: '进行中', className: 'status-published' },
  grading: { label: '待批改', className: 'status-grading' },
  reviewed: { label: '待发布', className: 'status-reviewed' },
  ended: { label: '已完成', className: 'status-ended' },
}

const typeOptions: Array<{ label: string; value: TaskType | '全部' }> = [
  { label: '全部', value: '全部' },
  ...Object.entries(typeMeta).map(([value, meta]) => ({ label: meta.label, value: value as TaskType })),
]
const statusOptions: Array<{ label: string; value: TaskStatus | '全部' }> = [
  { label: '全部', value: '全部' },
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
const classes = ref<TeachingClass[]>([])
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
const classCourseName = (cls: TeachingClass) => String(parseCourseInfo(cls).courseName || cls.className)
const courseClassIds = (courseName: string) => classes.value
  .filter((cls) => classCourseName(cls) === courseName)
  .map((cls) => cls.id)
const courseOptions = computed(() => ['全部', ...new Set(classes.value.map(classCourseName))])
const classOptions = computed(() => ['全部', ...classes.value.map((cls) => cls.className)])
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
  const cls = classes.value.find((item) => item.id === paper.classId)
  return {
    id: paper.id,
    classId: paper.classId ?? null,
    title: paper.paperTitle,
    course: cls ? classCourseName(cls) : '',
    totalScore: Number(paper.totalScore || 0),
    durationMinutes: Number(paper.durationMinutes || 0),
    questionCount: paper.questions?.length ?? 0,
    status: paper.generateType === 'DRAFT' ? 'draft' : 'publishable',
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
    // 先加载班级列表，试卷和任务都需要用班级还原课程名称
    const classRes = await getClasses({ page: 1, pageSize: 100 })
    classes.value = classRes.data?.records || []
    await Promise.all([loadPaperOptions(), loadResourceOptions()])

    // 加载任务列表
    const res = await getTasks({ pageSize: 100 })
    const taskItems = (res.data?.records || []).map(mapApiTaskToItem)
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
    const classMap = new Map(classes.value.map((cls) => [cls.id, cls]))
    const response = await getResources({ page: 1, pageSize: 1000 })
    resourceCenterOptions.value = (response.data?.records || []).map((resource: CourseResource) => {
      const cls = classMap.get(resource.classId)
      const courseInfo = cls ? parseCourseInfo(cls) : {}
      const nodes = Array.isArray(courseInfo.catalogNodes) ? courseInfo.catalogNodes as Array<{ id?: number; title?: string }> : []
      const chapter = nodes.find((node) => node.id === resource.catalogNodeId)?.title || '整门课程'
      return {
        id: String(resource.id),
        resourceId: resource.id,
        title: resource.resourceTitle || resource.fileName || `资源 #${resource.id}`,
        type: resource.resourceType === 'VIDEO' ? 'video' : 'reading',
        course: cls ? classCourseName(cls) : '未知课程',
        chapter,
        knowledgeNodeIds: parseNumberArray(resource.knowledgeNodeIdsJson),
      }
    })
  } catch {
    resourceCenterOptions.value = []
  }
}

const loadTaskProgressStats = async (task: TaskItem): Promise<Pick<TaskItem, 'total' | 'completed' | 'pendingReview' | 'overdue'>> => {
  const cls = classes.value.find((item) => item.className === task.className)
  const total = Number(cls?.studentCount || 0)
  try {
    if (task.type === 'exam') {
      const response = await getExamAttemptsByTask(task.id)
      const attempts = response.data || []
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
    return { total, completed: 0, pendingReview: 0, overdue: 0 }
  }
}

const normalizeTaskReviewStatus = (task: TaskItem): TaskItem => {
  if (task.gradePublished) return { ...task, status: 'ended' }
  if (!manualReviewTypes.includes(task.type)) return task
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
  const courseName = cls ? classCourseName(cls) : '未知课程'
  const resourceIds = parseNumberArray(task.resourceIdsJson)
  const linkedResources = resourceCenterOptions.value.filter((resource) => resourceIds.includes(resource.resourceId))
  const nodes = cls && Array.isArray(parseCourseInfo(cls).catalogNodes)
    ? parseCourseInfo(cls).catalogNodes as Array<{ id?: number; title?: string }>
    : []

  return {
    id: task.id,
    classId: task.classId,
    title: task.taskTitle,
    type: task.taskType === 'HOMEWORK' && task.submitMethod?.includes('签到') ? 'checkin' : typeMap[task.taskType] || 'homework',
    course: courseName,
    chapter: nodes.find((node) => node.id === task.catalogNodeId)?.title || '整门课程',
    className: cls?.className || '',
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
    description: cleanTaskDescription(task.description),
    knowledgeNodeIds: parseNumberArray(task.knowledgeNodeIdsJson),
    knowledgePoints: knowledgeNames(parseNumberArray(task.knowledgeNodeIdsJson)),
    gradePublished: task.status === 'GRADED',
    statusCode: task.status,
    resourceIds,
    resourceSource: resourceIds.length ? '资源中心' : '',
    paperId: task.paperId ?? null,
  }
}

onMounted(() => {
  void loadTasks().then(() => openInitialTaskAction())
})
const searchKeyword = ref('')
const selectedCourse = ref('全部')
const selectedClass = ref('全部')
const selectedType = ref<TaskType | '全部'>('全部')
const selectedStatus = ref<TaskStatus | '全部'>('全部')
const currentPage = ref(1)
const pageSize = ref(10)
const publishDialogVisible = ref(false)
const activeTask = ref<TaskItem | null>(null)
const selectedTasks = ref<TaskItem[]>([])
const composeMode = ref<ComposeMode>('create')
const taskFormSyncing = ref(false)

const taskForm = reactive({
  title: '',
  type: 'reading' as TaskType,
  course: '',
  chapter: '',
  className: '全部教学班',
  classNames: [] as string[],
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

const taskChapterNodes = computed(() => {
  const courseClass = classes.value.find((cls) => classCourseName(cls) === taskForm.course)
  const nodes = courseClass ? parseCourseInfo(courseClass).catalogNodes : []
  return Array.isArray(nodes)
    ? (nodes as Array<{ id: number; title: string }>).filter((node) => node.id && node.title)
    : []
})
const taskChapterOptions = computed(() => taskChapterNodes.value.map((node) => node.title))
const selectedCatalogNodeId = computed(() => taskChapterNodes.value.find((node) => node.title === taskForm.chapter)?.id ?? null)
const gradeComponentOptions = computed(() => {
  const labels = classes.value
    .filter((cls) => classCourseName(cls) === taskForm.course)
    .flatMap((cls) => {
      const weights = parseCourseInfo(cls).gradeWeights
      return Array.isArray(weights)
        ? weights.map((item) => String((item as Record<string, unknown>).label || '').trim()).filter(Boolean)
        : []
    })
  return labels.length ? Array.from(new Set(labels)) : defaultGradeComponents
})
const resourceOptionsForType = computed(() => resourceCenterOptions.value.filter((resource) => {
  const matchesCourse = resource.course === taskForm.course
  const matchesChapter = !taskForm.chapter || resource.chapter === taskForm.chapter
  return matchesCourse && matchesChapter && resource.type === taskForm.type
}))
const resourceListOptions = computed(() => resourceCenterOptions.value.filter((resource) => {
  const matchesCourse = resource.course === taskForm.course
  const matchesChapter = !taskForm.chapter || resource.chapter === taskForm.chapter
  const matchesType = taskForm.type === 'reading' || taskForm.type === 'video' ? resource.type === taskForm.type : true
  return matchesCourse && matchesChapter && matchesType
}))
const filteredResourceList = computed(() => {
  const keyword = taskForm.resourceKeyword.trim().toLowerCase()
  if (!keyword) return resourceListOptions.value
  return resourceListOptions.value.filter((resource) => [resource.title, ...knowledgeNames(resource.knowledgeNodeIds)]
    .some((value) => value.toLowerCase().includes(keyword)))
})
const selectedResources = computed(() => resourceListOptions.value.filter((resource) => taskForm.resourceIds.includes(resource.id)))
const selectedResource = computed(() => selectedResources.value[0] ?? resourceOptionsForType.value.find((resource) => resource.id === taskForm.resourceId) ?? null)
const paperOptionsForCourse = computed(() => {
  const classIds = new Set(courseClassIds(taskForm.course))
  return paperOptions.value.filter((paper) => paper.status === 'publishable' && paper.course === taskForm.course && (!paper.classId || classIds.has(paper.classId)))
})
const selectedPaper = computed(() => paperOptionsForCourse.value.find((paper) => paper.id === taskForm.paperId) ?? null)
const selectedPaperTotalScore = computed(() => Number(selectedPaper.value?.totalScore || 0))
const getTaskTotalScore = () => taskForm.type === 'exam' ? selectedPaperTotalScore.value : Number(taskForm.maxScore || 0)
const taskKnowledgeOptions = computed(() => {
  const scoped = listKnowledgeNodes(taskForm.course, taskForm.chapter)
  return scoped.length ? scoped : listKnowledgeNodes(taskForm.course)
})
const taskKnowledgeSuggestions = computed(() => taskKnowledgeOptions.value.map((node) => ({
  id: node.id,
  name: node.name,
  chapter: node.chapter,
})))

const resolveTaskKnowledgeTags = (tags: string[]) => {
  if (!taskForm.course) return []
  const courseClass = classes.value.find((cls) => classCourseName(cls) === taskForm.course)
  const chapter = taskForm.chapter || '整门课程'
  const courseId = courseClass?.id ?? 0
  const catalogNodeId = selectedCatalogNodeId.value ?? undefined
  const ids: number[] = []

  tags.forEach((tag) => {
    const name = tag.trim()
    if (!name) return
    const existing = listKnowledgeNodes(taskForm.course).find((node) => node.name === name)
    const node = existing ?? addKnowledgeNode({
      courseId,
      courseName: taskForm.course,
      catalogNodeId,
      chapter,
      name,
      code: `MANUAL-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      description: `由任务「${taskForm.title || '未命名任务'}」手动添加`,
      difficulty: '基础',
      parentId: undefined,
      sourceType: 'MANUAL',
      status: 'CONFIRMED',
    })
    if (!ids.includes(node.id)) ids.push(node.id)
  })

  return ids
}

const taskKnowledgeTags = computed({
  get: () => knowledgeNames(taskForm.knowledgeNodeIds),
  set: (tags: string[]) => { taskForm.knowledgeNodeIds = resolveTaskKnowledgeTags(tags) },
})
const classPublishOptions = computed(() => classes.value
  .filter((cls) => !taskForm.course || classCourseName(cls) === taskForm.course)
  .map((cls) => cls.className))
const composeDialogTitle = computed(() => composeMode.value === 'create' ? '发布任务' : composeMode.value === 'detail' ? '任务详情' : '修改任务')
const isTaskReadOnly = computed(() => composeMode.value === 'detail')


const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const router = useRouter()
const route = useRoute()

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
  const scope = taskForm.chapter || taskForm.course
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
  taskForm.paperId = paperOptionsForCourse.value[0]?.id ?? null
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
  taskForm.knowledgeNodeIds = selectedResource.value?.knowledgeNodeIds ? [...selectedResource.value.knowledgeNodeIds] : []
  taskForm.title = getDefaultTitle()
}

const resetForm = () => {
  Object.assign(taskForm, {
    title: '',
    type: 'reading' as TaskType,
    course: courseOptions.value[1] ?? '',
    chapter: '',
    className: '全部教学班',
    classNames: [],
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
  taskForm.classNames = [...classPublishOptions.value]
  resetTypeFields()
}

watch(() => taskForm.course, () => {
  if (taskFormSyncing.value) return
  taskForm.chapter = ''
  taskForm.classNames = [...classPublishOptions.value]
  if (taskForm.scoreEnabled) taskForm.scoreComponent = gradeComponentOptions.value[0] ?? ''
  resetTypeFields()
})

watch(() => taskForm.chapter, () => {
  if (taskFormSyncing.value) return
  resetTypeFields()
})

watch(() => taskForm.type, () => {
  if (taskFormSyncing.value) return
  resetTypeFields()
})

watch(() => taskForm.resourceIds, () => {
  if (taskFormSyncing.value) return
  if (taskForm.resourceMode === 'center') {
    taskForm.resourceId = taskForm.resourceIds[0] ?? ''
    taskForm.knowledgeNodeIds = Array.from(new Set(selectedResources.value.flatMap((resource) => resource.knowledgeNodeIds)))
  }
}, { deep: true })

watch(() => taskForm.resourceMode, (mode) => {
  if (taskFormSyncing.value) return
  if (mode === 'upload') {
    taskForm.resourceIds = []
    taskForm.resourceId = ''
    taskForm.uploadName = ''
    taskForm.homeworkAttachment = ''
    taskForm.knowledgeNodeIds = []
  }
})

watch(() => taskForm.scoreEnabled, (enabled) => {
  if (taskFormSyncing.value) return
  taskForm.scoreComponent = enabled ? (taskForm.scoreComponent || gradeComponentOptions.value[0] || '') : ''
})

watch(selectedPaperTotalScore, (score) => {
  if (taskForm.type === 'exam') taskForm.maxScore = score
})

const getCompletionRate = (task: TaskItem) => task.total > 0 ? Math.round((task.completed / task.total) * 100) : 0
const getTypeMeta = (type: TaskType) => typeMeta[type]
const getStatusMeta = (status: TaskStatus) => statusMeta[status]
const getReviewMode = (type: TaskType) => manualReviewTypes.includes(type) ? '教师手动评分' : '完成给满分，未完成 0 分'
const getScoreSetting = (task: TaskItem) => task.scoreEnabled ? `${task.scoreComponent || '课程成绩'} · ${task.scoreRule || getReviewMode(task.type)}` : '有成绩 · 不计入课程总评'
const getTaskKnowledgeIds = () => [...taskForm.knowledgeNodeIds]

const filteredTasks = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return tasks.value.filter((task) => {
    const matchesKeyword = !keyword || [task.title, task.course, task.chapter, task.related]
      .some((value) => value.toLowerCase().includes(keyword))
    const matchesCourse = selectedCourse.value === '全部' || task.course === selectedCourse.value
    const matchesClass = selectedClass.value === '全部' || task.className === selectedClass.value
    const matchesType = selectedType.value === '全部' || task.type === selectedType.value
    const matchesStatus = selectedStatus.value === '全部'
      || (selectedStatus.value === 'published' ? task.status === 'published' || task.status === 'ending' : task.status === selectedStatus.value)

    return matchesKeyword && matchesCourse && matchesClass && matchesType && matchesStatus
  })
})

const pagedTasks = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredTasks.value.slice(start, start + pageSize.value)
})

const overview = computed(() => ({
  ending: tasks.value.filter((task) => task.status === 'ending').length,
  grading: tasks.value.filter((task) => task.status === 'grading' || task.pendingReview > 0).length,
}))

watch([searchKeyword, selectedCourse, selectedClass, selectedType, selectedStatus], () => {
  currentPage.value = 1
})

watch(filteredTasks, (items) => {
  const maxPage = Math.max(1, Math.ceil(items.length / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})
const handleSearch = () => {
  currentPage.value = 1
  showTeacherToast?.('任务筛选条件已更新')
}

const handleReset = () => {
  searchKeyword.value = ''
  selectedCourse.value = '全部'
  selectedClass.value = '全部'
  selectedType.value = '全部'
  selectedStatus.value = '全部'
  currentPage.value = 1
  showTeacherToast?.('任务筛选条件已重置')
}


const getTaskClassNames = (task: TaskItem) => {
  if (task.className === '全部教学班') return [...classPublishOptions.value]
  return task.className.split('、').filter((name) => classPublishOptions.value.includes(name))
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
  taskFormSyncing.value = true
  const start = splitDateTime(task.startTime)
  const end = splitDateTime(task.deadline)
  const duration = task.completionRequirement?.match(/(\d+)\s*(秒|分钟)/)
  const checkinDuration = getCheckinDuration(task)
  clearTaskUploadFile()
  const matchedResources = resourceCenterOptions.value.filter((resource) => (task.resourceIds ?? []).includes(resource.resourceId))
  const resourceMode: ResourceMode = matchedResources.length ? 'center' : 'upload'
  let matchedPaper = paperOptions.value.find((paper) => paper.id === task.paperId) ?? paperOptions.value.find((paper) => paper.title === task.related)
  if (task.type === 'exam' && !matchedPaper) {
    try {
      const response = await getExamPaperByTask(task.id)
      const paperOption = mapPaperOption(response.data)
      const existing = paperOptions.value.find((paper) => paper.id === paperOption.id)
      if (!existing) paperOptions.value = [paperOption, ...paperOptions.value]
      matchedPaper = existing ?? paperOption
    } catch {
      matchedPaper = undefined
    }
  }

  Object.assign(taskForm, {
    title: task.title,
    type: task.type,
    course: task.course,
    chapter: task.chapter === '整门课程' || task.chapter === '未关联章节' ? '' : task.chapter,
    className: task.className,
    classNames: getTaskClassNames(task),
    startDate: start.date,
    startClock: start.time,
    endDate: end.date,
    endClock: end.time,
    scoreEnabled: task.scoreEnabled,
    scoreComponent: task.scoreComponent ?? '',
    maxScore: task.type === 'exam' ? Number(matchedPaper?.totalScore || task.maxScore || 0) : task.maxScore ?? (manualReviewTypes.includes(task.type) ? 100 : 10),
    description: cleanTaskDescription(task.description),
    examLimited: parseTaskMeta(task.description).examLimited !== false,
    examLimitMinutes: Number(parseTaskMeta(task.description).examLimitMinutes || 30),
    knowledgeNodeIds: [...(task.knowledgeNodeIds ?? [])],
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
  if (!paper) {
    showTeacherToast?.('未找到要发布的试卷，请在任务中心手动选择')
    return
  }

  const paperClass = paper.classId ? classes.value.find((cls) => cls.id === paper.classId) : null
  taskFormSyncing.value = true
  taskForm.type = 'exam'
  taskForm.course = paper.course
  taskForm.chapter = ''
  taskForm.classNames = paperClass ? [paperClass.className] : [...classPublishOptions.value]
  taskForm.paperMode = 'existing'
  taskForm.paperId = paper.id
  taskForm.title = `${paper.title}发布`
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
  taskForm.knowledgeNodeIds = []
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
    query: {
      title: task.title,
      type: task.type,
      classId: String(task.classId),
      course: task.course,
      className: task.className,
      related: task.related,
      requirement: task.completionRequirement ?? '',
      submitMethod: task.submitMethod,
      gradingMode: task.gradingMode ?? 'completion',
      maxScore: String(task.maxScore ?? 100),
      completed: String(task.completed),
      total: String(task.total),
      overdue: String(task.overdue),
      scoreSetting: getScoreSetting(task),
      taskStatus: getStatusMeta(task.status).label,
      statusCode: task.statusCode || (task.gradePublished ? 'GRADED' : 'PUBLISHED'),
    },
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

const createUploadedTaskResource = async (classId: number, uploaderId: number) => {
  if (!taskUploadFile.value) return [] as number[]
  const file = taskUploadFile.value
  const response = await apiCreateResource({
    classId,
    catalogNodeId: selectedCatalogNodeId.value,
    uploaderId,
    resourceTitle: (taskForm.title || file.name).replace(/\.[^.]+$/, ''),
    resourceType: inferTaskResourceType(file.name),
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
  if (!taskForm.classNames.length) {
    showTeacherToast?.('请选择覆盖班级')
    return false
  }
  if (!taskForm.startDate || !taskForm.startClock || (taskForm.type !== 'checkin' && !taskForm.endDate) || (taskForm.type !== 'checkin' && !taskForm.endClock)) {
    showTeacherToast?.(taskForm.type === 'checkin' ? '请设置签到开始时间' : '请设置任务开始时间和结束时间')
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
  if (taskForm.type === 'homework' && taskForm.resourceMode === 'upload' && !taskUploadFile.value) {
    showTeacherToast?.('请上传作业任务附件')
    return false
  }
  if (taskForm.type === 'homework' && !taskForm.submissionModes.length) {
    showTeacherToast?.('请至少选择一种学生提交方式')
    return false
  }
  return true
}

const publishTask = async () => {
  if (!validateTaskForm()) return
  const userJson = localStorage.getItem('user')
  const userId = userJson ? JSON.parse(userJson).id : 1

  const typeMap: Record<string, string> = {
    homework: 'HOMEWORK',
    exam: 'EXAM',
    reading: 'READING',
    video: 'VIDEO',
    checkin: 'CHECKIN',
  }

  try {
    const targetClasses = classes.value.filter((cls) => taskForm.classNames.includes(cls.className))
    await Promise.all(targetClasses.map(async (cls) => {
      const resourceIds = await resolveTaskResourceIds(cls.id, userId)
      return apiCreateTask({
      classId: cls.id,
      catalogNodeId: selectedCatalogNodeId.value,
      creatorId: userId,
      taskTitle: taskForm.title || getDefaultTitle(),
      taskType: typeMap[taskForm.type] || 'HOMEWORK',
      description: buildTaskDescription(),
      resourceIds,
      knowledgeNodeIds: getTaskKnowledgeIds(),
      paperId: taskForm.type === 'exam' ? taskForm.paperId : null,
      startAt: getTaskStartAt(),
      deadlineAt: getTaskDeadlineAt(),
      submitMethod: submitMethodByType[taskForm.type],
      totalScore: getTaskTotalScore(),
      scoreComponent: taskForm.scoreEnabled ? taskForm.scoreComponent : '',
      allowLateSubmit: true,
      status: 'PUBLISHED',
    })
    }))
    publishDialogVisible.value = false
    currentPage.value = 1
    showTeacherToast?.('任务已发布')
    await loadTasks()
  } catch {
    showTeacherToast?.('发布失败，请重试')
  }
}

const saveTaskEdit = async () => {
  if (!activeTask.value || !validateTaskForm()) return
  const current = activeTask.value
  const userJson = localStorage.getItem('user')
  const userId = userJson ? JSON.parse(userJson).id : 1
  const typeMap: Record<TaskType, string> = {
    homework: 'HOMEWORK', exam: 'EXAM', reading: 'READING', video: 'VIDEO', checkin: 'CHECKIN',
  }
  try {
    await apiUpdateTask(current.id, {
      catalogNodeId: selectedCatalogNodeId.value,
      taskTitle: taskForm.title || getDefaultTitle(),
      taskType: typeMap[taskForm.type],
      description: buildTaskDescription(),
      resourceIds: await resolveTaskResourceIds(current.classId, userId),
      knowledgeNodeIds: getTaskKnowledgeIds(),
      paperId: taskForm.type === 'exam' ? taskForm.paperId : null,
      startAt: getTaskStartAt(),
      deadlineAt: getTaskDeadlineAt(),
      submitMethod: submitMethodByType[taskForm.type],
      totalScore: getTaskTotalScore(),
      scoreComponent: taskForm.scoreEnabled ? taskForm.scoreComponent : '',
      allowLateSubmit: true,
    })
    setKnowledgeAssociation({
      entityType: 'task',
      entityId: String(current.id),
      title: taskForm.title || getDefaultTitle(),
      courseName: taskForm.course,
      chapter: taskForm.chapter || '整门课程',
      nodeIds: getTaskKnowledgeIds(),
    })
    await loadTasks()
    composeMode.value = 'detail'
    publishDialogVisible.value = false
    showTeacherToast?.('任务信息已保存')
  } catch {
    showTeacherToast?.('任务保存失败，请重试')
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

const publishTaskGrades = async (task: TaskItem) => {
  if (task.status !== 'reviewed') {
    showTeacherToast?.('任务完成批改后才能发布成绩')
    return
  }
  try {
    await apiPublishTaskGrades(task.id)
    task.gradePublished = true
    task.status = 'ended'
    showTeacherToast?.(`“${task.title}”成绩已发布并生效`)
    await loadTasks()
  } catch {
    showTeacherToast?.('成绩发布失败，请重试')
  }
}
const getGradePublishConfirmText = (task: TaskItem) => task.scoreEnabled
  ? '确认发布该任务成绩吗？发布后将成为有效成绩并计入课程总评。'
  : '确认发布该任务成绩吗？发布后学生可查看有效成绩，但不计入课程总评。'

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

    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="任务信息">
          <el-input
            v-model="searchKeyword"
            placeholder="搜索任务名称 / 课程 / 章节 / 关联内容"
            :prefix-icon="Search"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="课程">
          <el-select v-model="selectedCourse">
            <el-option v-for="option in courseOptions" :key="option" :label="option" :value="option" />
          </el-select>
        </el-form-item>
        <el-form-item label="班级">
          <el-select v-model="selectedClass">
            <el-option v-for="option in classOptions" :key="option" :label="option" :value="option" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="selectedType">
            <el-option v-for="option in typeOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="selectedStatus">
            <el-option v-for="option in statusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="table-toolbar">
        <div class="toolbar-actions">
          <el-button type="primary" :icon="Plus" @click="openPublishDialog">发布任务</el-button>
          <el-button plain type="danger" :icon="Delete" :disabled="!selectedTasks.length" @click="confirmDanger(
            `确认删除选中的 ${selectedTasks.length} 项任务吗？删除后无法恢复。`,
            batchDeleteTasks,
            '批量删除任务',
          )">
            批量删除{{ selectedTasks.length ? ` (${selectedTasks.length})` : '' }}
          </el-button>
        </div>
        <div class="toolbar-summary" aria-label="任务提醒">
          <span class="summary-pill is-warning"><span>即将截止</span><strong>{{ overview.ending }}</strong><em>项任务</em></span>
          <span class="summary-pill is-danger"><span>待批改</span><strong>{{ overview.grading }}</strong><em>项任务</em></span>
        </div>
      </div>

      <el-table
        class="task-table"
        :data="pagedTasks"
        row-key="id"
        empty-text="暂无任务数据"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="54" align="center" />
        <el-table-column label="任务名称" min-width="230">
          <template #default="{ row }">
            <div class="task-title-cell">
              <strong>{{ row.title }}</strong>
              <span>{{ row.related }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="116" align="center">
          <template #default="{ row }">
            <span class="type-tag" :class="getTypeMeta(row.type).className">{{ getTypeMeta(row.type).label }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="course" label="所属课程" min-width="190" />
        <el-table-column prop="className" label="发布班级" min-width="130" align="center" />
        <el-table-column label="起止时间" min-width="190">
          <template #default="{ row }">{{ row.startTime || '待设置' }} 至 {{ row.deadline || '待设置' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <span class="status-tag" :class="getStatusMeta(row.status).className">{{ getStatusMeta(row.status).label }}</span>
          </template>
        </el-table-column>
        <el-table-column label="完成率" min-width="150">
          <template #default="{ row }">
            <div class="progress-cell">
              <el-progress :percentage="getCompletionRate(row)" :stroke-width="8" :show-text="false" />
              <span>{{ row.completed }}/{{ row.total }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="是否计分" width="120" align="center">
          <template #default="{ row }">
            <span class="grade-publish-tag" :class="row.scoreEnabled ? 'is-counted' : 'is-not-counted'">{{ row.scoreEnabled ? '计入总评' : '不计入总评' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" min-width="300" align="center" fixed="right">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button plain type="primary" size="small" @click="viewTask(row)">查看</el-button>
              <el-button plain type="primary" size="small" @click="openDetail(row)">详情</el-button>
              <el-button
                v-if="row.status === 'reviewed' && !row.gradePublished"
                plain
                type="success"
                size="small"
                :icon="Promotion"
                @click="confirmPrimary(
                  getGradePublishConfirmText(row),
                  () => publishTaskGrades(row),
                  '确认发布',
                  '发布成绩',
                )"
              >
                发布成绩
              </el-button>
              <el-button v-else-if="row.gradePublished" plain type="success" size="small" :icon="Promotion" disabled>已发布</el-button>
              <el-button v-else plain type="success" size="small" :icon="Promotion" disabled title="完成批改后可发布">发布成绩</el-button>
              <el-button plain type="danger" size="small" @click="confirmDanger(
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
      <div class="task-compose-body" :class="{ 'is-readonly': isTaskReadOnly }" :inert="isTaskReadOnly">
        <section class="task-scope-panel">
          <div class="task-scope-field">
            <span>所属课程</span>
            <el-select v-model="taskForm.course" placeholder="选择课程">
              <el-option v-for="option in courseOptions.slice(1)" :key="option" :label="option" :value="option" />
            </el-select>
          </div>
          <div class="task-scope-field">
            <span>关联章节</span>
            <el-select v-model="taskForm.chapter" clearable placeholder="整门课程">
              <el-option label="整门课程" value="" />
              <el-option v-for="option in taskChapterOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </div>
          <div class="task-scope-field">
            <span>覆盖班级</span>
            <el-select v-model="taskForm.classNames" multiple collapse-tags collapse-tags-tooltip placeholder="默认全部教学班">
              <el-option v-for="option in classPublishOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </div>
        </section>
        <section class="task-knowledge-panel">
          <div>
            <strong>关联知识点</strong>
            <span>手动输入或选择标签，保存后会和当前章节、任务建立关联。</span>
          </div>
          <KnowledgeTagInput
            v-model="taskKnowledgeTags"
            :suggestions="taskKnowledgeSuggestions"
            :disabled="isTaskReadOnly"
            placeholder="输入知识点后回车，例如：傅里叶算法"
          />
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
                  <el-input v-model="taskForm.resourceKeyword" placeholder="检索文件名 / 知识点" :prefix-icon="Search" clearable />
                  <el-checkbox-group v-model="taskForm.resourceIds" class="resource-mini-list">
                    <el-checkbox v-for="resource in filteredResourceList" :key="resource.id" :label="resource.id" class="resource-mini-item">
                      <strong>{{ resource.title }}</strong><span>{{ getResourceKnowledgeText(resource.knowledgeNodeIds) }}</span>
                    </el-checkbox>
                  </el-checkbox-group>
                  <div v-if="!filteredResourceList.length" class="resource-empty-state">当前课程章节暂无匹配资源</div>
                </div>
                <el-upload v-else class="task-upload-uploader" drag :auto-upload="false" :limit="1" :show-file-list="false" :on-change="handleTaskResourceUploadChange"><div class="task-upload-drop"><el-icon><Upload /></el-icon><strong>{{ taskForm.uploadName || '拖拽文件到此处，或点击上传' }}</strong><span>支持 PDF / Word / PPT 等文档</span></div></el-upload>
                <div class="task-form-grid single-row"><label>完成时长</label><div class="suffix-input-row"><el-input v-model.number="taskForm.completionDuration" inputmode="numeric" class="plain-number-input" placeholder="例如 60" /><el-select v-model="taskForm.completionDurationUnit" class="duration-unit-select"><el-option label="秒" value="秒" /><el-option label="分钟" value="分钟" /></el-select></div></div>
              </div>
            </section>
          </el-tab-pane>

          <el-tab-pane label="视频阅读" name="video">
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
                <div v-if="taskForm.resourceMode === 'center'" class="resource-select-panel"><el-input v-model="taskForm.resourceKeyword" placeholder="检索文件名 / 知识点" :prefix-icon="Search" clearable /><el-checkbox-group v-model="taskForm.resourceIds" class="resource-mini-list"><el-checkbox v-for="resource in filteredResourceList" :key="resource.id" :label="resource.id" class="resource-mini-item"><strong>{{ resource.title }}</strong><span>{{ getResourceKnowledgeText(resource.knowledgeNodeIds) }}</span></el-checkbox></el-checkbox-group><div v-if="!filteredResourceList.length" class="resource-empty-state">当前课程章节暂无匹配资源</div></div>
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
              <div class="submission-entry-panel flat-entry-panel"><span>考试限时</span><div class="switch-field-row"><el-switch v-model="taskForm.examLimited" active-text="限时" inactive-text="不限时" /><template v-if="taskForm.examLimited"><el-input v-model.number="taskForm.examLimitMinutes" inputmode="numeric" class="plain-number-input mini-input" placeholder="例如 45" /><span>分钟</span></template></div></div>
              <div class="task-paper-section">
                <div class="upload-section-head"><strong>试卷</strong><div class="resource-mode-switch"><button type="button" :class="{ active: taskForm.paperMode === 'existing' }" @click="taskForm.paperMode = 'existing'">已有试卷</button><button type="button" :class="{ active: taskForm.paperMode === 'new' }" @click="taskForm.paperMode = 'new'">手动创建</button></div></div>
                <div v-if="taskForm.paperMode === 'existing'" class="paper-select-panel">
                  <el-select v-model="taskForm.paperId" placeholder="从试卷管理中选择已创建试卷">
                    <el-option v-for="paper in paperOptionsForCourse" :key="paper.id" :label="`${paper.title} · ${paper.questionCount}题 · ${paper.totalScore}分`" :value="paper.id" />
                  </el-select>
                  <div v-if="selectedPaper" class="paper-score-note"><span>试卷满分</span><strong>{{ selectedPaper.totalScore }} 分</strong></div>
                  <div v-if="!paperOptionsForCourse.length" class="resource-empty-state">当前课程暂无可选试卷</div>
                </div>
                <div v-else class="compose-paper-entry">
                  <div><strong>手动创建试卷</strong><span>跳转到试卷管理的手动组卷界面。</span></div>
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
                <div class="upload-section-head"><strong>任务附件</strong><div class="resource-mode-switch"><button type="button" :class="{ active: taskForm.resourceMode === 'center' }" @click="taskForm.resourceMode = 'center'">教学资源</button><button type="button" :class="{ active: taskForm.resourceMode === 'upload' }" @click="taskForm.resourceMode = 'upload'">手动上传</button></div></div>
                <div v-if="taskForm.resourceMode === 'center'" class="resource-select-panel"><el-input v-model="taskForm.resourceKeyword" placeholder="检索文件名 / 知识点" :prefix-icon="Search" clearable /><el-checkbox-group v-model="taskForm.resourceIds" class="resource-mini-list"><el-checkbox v-for="resource in filteredResourceList" :key="resource.id" :label="resource.id" class="resource-mini-item"><strong>{{ resource.title }}</strong><span>{{ getResourceKnowledgeText(resource.knowledgeNodeIds) }}</span></el-checkbox></el-checkbox-group><div v-if="!filteredResourceList.length" class="resource-empty-state">当前课程章节暂无匹配资源</div></div>
                <el-upload v-else class="task-upload-uploader" drag :auto-upload="false" :limit="1" :show-file-list="false" :on-change="handleTaskHomeworkUploadChange"><div class="task-upload-drop"><el-icon><Upload /></el-icon><strong>{{ taskForm.homeworkAttachment || '拖拽文件到此处，或点击上传' }}</strong><span>上传作业要求、模板或项目资料</span></div></el-upload>
              </div>
              <div class="submission-entry-panel flat-entry-panel"><span>学生提交入口</span><el-checkbox-group v-model="taskForm.submissionModes"><el-checkbox label="file">上传文件</el-checkbox><el-checkbox label="text">填写文字</el-checkbox></el-checkbox-group></div>
            </section>
          </el-tab-pane>
        </el-tabs>
      </div>
      <template #footer>
        <div v-if="composeMode === 'create'" class="dialog-actions"><el-button @click="publishDialogVisible = false">取消</el-button><el-button type="primary" @click="publishTask">发布</el-button></div>
        <div v-else-if="composeMode === 'detail'" class="dialog-actions"><el-button @click="publishDialogVisible = false">关闭</el-button><el-button type="primary" :icon="Edit" @click="startTaskEdit">修改</el-button></div>
        <div v-else class="dialog-actions"><el-button @click="cancelTaskEdit">取消修改</el-button><el-button type="primary" @click="saveTaskEdit">保存</el-button></div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.task-page {
  min-height: calc(100vh - 56px);
  padding: 24px 28px 28px;
  background: #f2f6fb;
  box-sizing: border-box;
  color: #14213d;
}

.page-title {
  margin: 0 0 20px;
  color: #14213d;
  font-size: 24px;
  font-weight: 700;
  line-height: 1.2;
  letter-spacing: 0;
}

.filter-card,
.table-card {
  border: 1px solid #e9eef6;
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.filter-card {
  margin-bottom: 22px;
}

.filter-card :deep(.el-card__body) {
  padding: 26px 28px;
}

.filter-form {
  display: grid;
  grid-template-columns: minmax(280px, 1.2fr) minmax(190px, 0.8fr) minmax(170px, 0.7fr) minmax(160px, 0.7fr) minmax(150px, 0.7fr) auto;
  align-items: end;
  gap: 18px 24px;
}

.filter-form :deep(.el-form-item) {
  margin-bottom: 0;
}

.filter-form :deep(.el-form-item__label) {
  color: #14213d;
  font-size: 14px;
  font-weight: 700;
}

.filter-form :deep(.el-input__wrapper),
.filter-form :deep(.el-select__wrapper) {
  min-height: 44px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.filter-actions {
  display: flex;
  justify-content: flex-end;
  gap: 14px;
}

.filter-actions :deep(.el-button),
.table-toolbar :deep(.el-button) {
  height: 44px;
  border-radius: 5px;
  font-weight: 700;
}

.filter-actions :deep(.el-button) {
  width: 86px;
}

.filter-actions :deep(.el-button--primary),
.table-toolbar :deep(.el-button--primary),
.task-dialog :deep(.el-button--primary),
.task-detail-dialog :deep(.el-button--primary),
.task-submission-dialog :deep(.el-button--primary),
.task-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
  --el-button-bg-color: #2fb8aa;
  --el-button-border-color: #2fb8aa;
  --el-button-hover-bg-color: #26a79a;
  --el-button-hover-border-color: #26a79a;
  background-color: #2fb8aa;
  border-color: #2fb8aa;
}

.table-card :deep(.el-card__body) {
  padding: 0;
  overflow-x: auto;
}

.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 22px 24px;
  border-bottom: 1px solid #edf1f7;
}

.toolbar-actions,
.toolbar-summary {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.table-toolbar :deep(.el-button) {
  padding: 0 20px;
}

.toolbar-summary {
  flex: 1;
  justify-content: flex-end;
  gap: 18px;
  min-height: 44px;
  padding-right: 8px;
}

.summary-pill {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  height: 44px;
  color: #64748b;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
}

.summary-pill strong {
  font-size: 22px;
  line-height: 1;
}

.summary-pill em {
  color: #94a3b8;
  font-style: normal;
  font-size: 12px;
  font-weight: 600;
}

.summary-pill.is-warning strong {
  color: #d97706;
}

.summary-pill.is-danger strong {
  color: #e11d48;
}

.task-table :deep(.el-table__header th) {
  height: 56px;
  background: #fbfdff;
  color: #14213d;
  font-size: 14px;
  font-weight: 700;
}

.task-table :deep(.el-table__row) {
  height: 64px;
}

.task-table :deep(.el-table__cell) {
  color: #14213d;
}

.task-title-cell {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.task-title-cell strong {
  color: #14213d;
  font-size: 15px;
}

.task-title-cell span {
  color: #64748b;
  font-size: 12px;
}

.type-tag,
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

.type-reading { background: #eaf7f5; color: #147c73; }
.type-video { background: #eef5ff; color: #2563eb; }
.type-checkin { background: #ecfdf5; color: #15803d; }
.type-homework { background: #fff1f2; color: #be123c; }
.type-exam { background: #f0f9ff; color: #0369a1; }

.status-draft { background: #f1f5f9; color: #64748b; }
.status-published { background: #eaf7f5; color: #147c73; }
.status-ending { background: #fff7ed; color: #c2410c; }
.status-grading { background: #eff6ff; color: #1d4ed8; }
.status-reviewed { background: #fff5e7; color: #b76a08; }
.status-ended { background: #f1f5f9; color: #475569; }

.grade-publish-tag {
  display: inline-flex;
  min-width: 58px;
  height: 26px;
  align-items: center;
  justify-content: center;
  padding: 0 8px;
  border-radius: 5px;
  font-size: 12px;
  font-weight: 700;
}

.grade-publish-tag.is-counted { background: #e8f8f5; color: #16867c; }
.grade-publish-tag.is-not-counted { background: #f1f5f9; color: #64748b; }

.progress-cell {
  display: grid;
  grid-template-columns: minmax(70px, 1fr) auto;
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
  margin: 0;
  border-radius: 6px;
}

.task-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 24px 26px 26px;
  border-top: 1px solid #edf1f7;
}

.total-text {
  flex-shrink: 0;
  color: #14213d;
  font-size: 15px;
}

.task-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: #2fb8aa;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.task-pagination :deep(.el-select__wrapper),
.task-pagination :deep(.el-input__wrapper) {
  height: 36px;
  min-height: 36px;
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
  color: #14213d;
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
  color: #14213d;
  font-size: 16px;
}

.detail-section p {
  margin: 8px 0;
  color: #14213d;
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
  grid-template-columns: minmax(260px, 1.2fr) minmax(220px, 1fr) minmax(260px, 1fr);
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
  color: #14213d;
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
  color: #14213d;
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
  color: #14213d;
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
  color: #14213d;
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
  color: #2fb8aa;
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
  color: #14213d;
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
  border-color: #2fb8aa;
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
  color: #14213d;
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
  color: #14213d;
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
  color: #2fb8aa;
  font-size: 26px;
}

.submission-work-content {
  min-height: 90px;
  margin: 18px 0;
  padding: 16px;
  border-left: 3px solid #2fb8aa;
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
  color: #14213d;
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

@media (max-width: 1400px) {
  .filter-form {
    grid-template-columns: repeat(3, minmax(180px, 1fr));
  }

  .table-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }

  .toolbar-summary {
    justify-content: flex-start;
  }
}

@media (max-width: 900px) {
  .task-page { padding: 18px; }
  .filter-form,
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

  .toolbar-actions,
  .toolbar-summary,
  .task-pagination,
  .dialog-actions {
    align-items: stretch;
    flex-direction: column;
  }

  .toolbar-actions :deep(.el-button),
  .filter-actions :deep(.el-button),
  .dialog-actions :deep(.el-button) {
    width: 100%;
  }
}
</style>
