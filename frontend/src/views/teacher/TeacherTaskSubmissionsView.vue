<script setup lang="ts">
import { computed, inject, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { ArrowLeft, Document, Download, MagicStick, Refresh, Search } from '@element-plus/icons-vue'
import { getClassDetail, getClassStudents, type ClassStudent, type TeachingClass } from '../../api/classes'
import { getTeacherStudents, type TeacherStudent } from '../../api/teacherStudents'
import { aiGradeHomeworkSubmission as requestAiGradeHomeworkSubmission, getTaskDetail, gradeMissingSubmission, gradeSubmission, listTaskSubmissions, type LearningTask, type TaskSubmission } from '../../api/tasks'
import { aiGradeExamAttempt, gradeExamAttempt, getExamAttemptsByTask, getExamPaperByTask, type ExamAttempt, type ExamPaperDetail, type ExamQuestion as ApiExamQuestion } from '../../api/exams'

type TaskType = 'reading' | 'video' | 'checkin' | 'exam' | 'homework'
type SubmissionStatus = 'submitted' | 'late' | 'missing'
type QuestionType = 'single' | 'multiple' | 'fill' | 'judge' | 'short'
type ReviewStatus = 'automatic' | 'ungraded' | 'graded'
type TaskPhase = 'pending' | 'active' | 'grading' | 'ready' | 'published'
type ObjectiveResult = 'correct' | 'incorrect'
type GradingSource = 'system' | 'teacher' | 'ai'

interface TaskContext {
  id: number
  title: string
  type: TaskType
  course: string
  className: string
  related: string
  requirement: string
  submitMethod: string
  gradingMode: 'completion' | 'manual'
  maxScore: number
  completed: number
  total: number
  overdue: number
  scoreSetting: string
  taskStatus: string
  statusCode: string
  startAt?: string | null
  deadlineAt?: string | null
}

interface StudentSubmission {
  id: number
  submissionId?: number
  attemptId?: number
  name: string
  studentNo: string
  className: string
  status: SubmissionStatus
  submittedAt: string
  score?: number
  progress: number
  content: string
  files: string[]
  signInTime: string
  signInLocation: string
  readDurationSeconds: number
  videoWatchedMinutes: number
  videoTotalMinutes: number
  homeworkText: string
  attachmentName: string
  attachmentUrl: string
  attachmentContent: string[]
  examQuestions: ExamQuestion[]
  reviewStatus: ReviewStatus
  aiReviewed: boolean
  homeworkAiReason?: string
}

interface ExamQuestion {
  id: number
  type: QuestionType
  stem: string
  options: string[]
  referenceAnswer: string
  studentAnswer: string
  analysis: string
  maxScore: number
  score?: number
  objectiveResult?: ObjectiveResult
  gradingSource?: GradingSource
  aiReason?: string
}

interface ExamAnswerRecord {
  questionId: number
  answer: string
  score?: number
  maxScore?: number
  correct?: boolean
  objective?: boolean
}

const route = useRoute()
const router = useRouter()
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')

const typeLabels: Record<TaskType, string> = {
  reading: '文件阅读',
  video: '视频阅读',
  checkin: '签到',
  exam: '测验考试',
  homework: '作业上传',
}

const questionTypeLabels: Record<QuestionType, string> = {
  single: '单选题',
  multiple: '多选题',
  fill: '填空题',
  judge: '判断题',
  short: '简答题',
}

const fallbackTasks: Record<number, TaskContext> = {
  1: { id: 1, title: '任务详情', type: 'exam', course: '课程', className: '班级', related: '未关联试卷', requirement: '提交后进入批改队列', submitMethod: '学生答题后教师批改', gradingMode: 'manual', maxScore: 100, completed: 0, total: 0, overdue: 0, scoreSetting: '课程成绩', taskStatus: '进行中', statusCode: 'PUBLISHED', startAt: null, deadlineAt: null },
}

const loading = ref(false)
const taskContext = ref<TaskContext | null>(null)
const taskPaper = ref<ExamPaperDetail | null>(null)
const submissions = ref<StudentSubmission[]>([])
const searchKeyword = ref('')
const selectedClass = ref('全部')
const selectedStatus = ref<string>('全部')
const selectedSubmission = ref<StudentSubmission | null>(null)
const aiExamGradingLoading = ref(false)
const aiHomeworkGradingLoading = ref(false)

const queryText = (key: string, fallback: string) => {
  const value = route.query[key]
  return typeof value === 'string' && value ? value : fallback
}

const queryNumber = (key: string, fallback: number) => {
  const parsed = Number(queryText(key, String(fallback)))
  return Number.isFinite(parsed) ? parsed : fallback
}

const routeTask = computed<TaskContext>(() => {
  const id = Number(route.params.taskId) || 1
  const fallback = fallbackTasks[id] ?? fallbackTasks[1]
  return {
    id,
    title: queryText('title', fallback.title),
    type: queryText('type', fallback.type) as TaskType,
    course: queryText('course', fallback.course),
    className: queryText('className', fallback.className),
    related: queryText('related', fallback.related),
    requirement: queryText('requirement', fallback.requirement),
    submitMethod: queryText('submitMethod', fallback.submitMethod),
    gradingMode: queryText('gradingMode', fallback.gradingMode) as 'completion' | 'manual',
    maxScore: queryNumber('maxScore', fallback.maxScore),
    completed: queryNumber('completed', fallback.completed),
    total: queryNumber('total', fallback.total),
    overdue: queryNumber('overdue', fallback.overdue),
    scoreSetting: queryText('scoreSetting', fallback.scoreSetting),
    taskStatus: queryText('taskStatus', fallback.taskStatus),
    statusCode: queryText('statusCode', fallback.statusCode),
    startAt: fallback.startAt,
    deadlineAt: fallback.deadlineAt,
  }
})

const task = computed(() => taskContext.value ?? routeTask.value)
const classOptions = computed(() => ['全部', ...new Set(submissions.value.map((student) => student.className).filter(Boolean))])
const parseTaskTime = (value?: string | null) => {
  if (!value) return Number.NaN
  return new Date(value.replace(' ', 'T')).getTime()
}
const getTaskPhase = (currentTask: TaskContext): TaskPhase => {
  if (currentTask.statusCode === 'GRADED') return 'published'
  if (currentTask.statusCode === 'READY_TO_PUBLISH') return 'ready'
  const now = Date.now()
  const start = parseTaskTime(currentTask.startAt)
  const deadline = parseTaskTime(currentTask.deadlineAt)
  if (Number.isFinite(start) && now < start) return 'pending'
  if (Number.isFinite(deadline) && now > deadline) return 'grading'
  return 'active'
}
const taskPhase = computed(() => getTaskPhase(task.value))
const deriveTaskStatusLabel = (apiTask: LearningTask) => {
  const phase = getTaskPhase({ ...routeTask.value, statusCode: apiTask.status || 'PUBLISHED', startAt: apiTask.startAt, deadlineAt: apiTask.deadlineAt })
  if (phase === 'pending') return '待进行'
  if (phase === 'active') return '进行中'
  if (phase === 'grading') return '待批改'
  if (phase === 'ready') return '待发布'
  return '已完成'
}
const canGrade = computed(() => taskPhase.value === 'grading' || taskPhase.value === 'ready')
const isCompletionTask = computed(() => task.value.gradingMode === 'completion')
const canEditSelectedScore = computed(() => {
  const submission = selectedSubmission.value
  if (!submission) return false
  if (canGrade.value) return true
  return isCompletionTask.value && submission.reviewStatus === 'graded' && Boolean(submission.submissionId)
})
const visibleStatusOptions = computed(() => {
  if (isCompletionTask.value) {
    return [
      { label: '未提交', value: 'missing' },
      { label: '已完成', value: 'graded' },
    ]
  }
  if (taskPhase.value === 'pending' || taskPhase.value === 'active') {
    return [
      { label: '已提交', value: 'submitted' },
      { label: '未提交', value: 'missing' },
    ]
  }
  return [
    { label: '待批改', value: 'ungraded' },
    { label: '未提交', value: 'missing' },
    { label: '已批改', value: 'graded' },
  ]
})
const getDirectoryStatus = (student: StudentSubmission) => {
  if (isCompletionTask.value && student.reviewStatus === 'graded') return { label: '已完成', className: 'is-submitted', value: 'graded' }
  if (taskPhase.value === 'pending' || taskPhase.value === 'active') {
    return student.status === 'missing'
      ? { label: '未提交', className: 'is-missing', value: 'missing' }
      : { label: '已提交', className: student.status === 'late' ? 'is-late' : 'is-submitted', value: 'submitted' }
  }
  if (student.status === 'missing' && student.reviewStatus !== 'graded') return { label: '未提交', className: 'is-missing', value: 'missing' }
  if (student.reviewStatus === 'graded') return { label: '已批改', className: 'is-submitted', value: 'graded' }
  return { label: '待批改', className: 'is-late', value: 'ungraded' }
}
const shouldShowDirectoryScore = (student: StudentSubmission) => (canGrade.value || (isCompletionTask.value && student.reviewStatus === 'graded')) && (isCompletionTask.value || student.reviewStatus === 'graded' || student.status === 'missing')
const filteredSubmissions = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  return submissions.value.filter((student) => {
    const matchesKeyword = !keyword || [student.name, student.studentNo].some((value) => value.toLowerCase().includes(keyword))
    const matchesClass = selectedClass.value === '全部' || student.className === selectedClass.value
    const matchesStatus = selectedStatus.value === '全部' || getDirectoryStatus(student).value === selectedStatus.value
    return matchesKeyword && matchesClass && matchesStatus
  })
})

const parseCourseInfo = (cls?: TeachingClass | null) => {
  if (!cls) return {}
  if (cls.courseInfo) return cls.courseInfo
  try { return JSON.parse(cls.courseInfoJson || '{}') as Record<string, unknown> } catch { return {} }
}
const classCourseName = (cls?: TeachingClass | null) => String(parseCourseInfo(cls).courseName || cls?.className || '未知课程')

const taskTypeMap: Record<string, TaskType> = {
  HOMEWORK: 'homework',
  EXAM: 'exam',
  READING: 'reading',
  VIDEO: 'video',
  CHECKIN: 'checkin',
}
const questionTypeMap: Record<string, QuestionType> = {
  SINGLE: 'single',
  MULTIPLE: 'multiple',
  FILL: 'fill',
  JUDGE: 'judge',
  SHORT: 'short',
  CODING: 'short',
}

const stripHtml = (value: string) => value.replace(/<[^>]*>/g, '').replace(/&nbsp;/g, ' ').trim()
const optionLabel = (option: string) => stripHtml(option).match(/^([A-Z])[\.、]?\s*/i)?.[1]?.toUpperCase() || option.trim().slice(0, 1).toUpperCase()
const answerLabels = (answer: string) => normalizeAnswer(answer).split('').filter(Boolean)
const isStudentOption = (question: ExamQuestion, option: string) => answerLabels(question.studentAnswer).includes(optionLabel(option))
const isReferenceOption = (question: ExamQuestion, option: string) => answerLabels(question.referenceAnswer).includes(optionLabel(option))
const parseJson = <T,>(value: string | undefined | null, fallback: T): T => {
  if (!value) return fallback
  try { return JSON.parse(value) as T } catch { return fallback }
}

const parseOptions = (optionsJson?: string) => {
  const raw = parseJson<unknown[]>(optionsJson, [])
  return Array.isArray(raw) ? raw.map((item, index) => typeof item === 'string' ? item : `${String.fromCharCode(65 + index)}. ${String(item)}`) : []
}

const parseAnswer = (answerJson?: string) => {
  const raw = parseJson<unknown>(answerJson, '')
  if (Array.isArray(raw)) return raw.join('；')
  return typeof raw === 'string' ? raw : String(raw || '')
}

const normalizeClock = (time: string) => {
  if (!time) return ''
  const [hour = '00', minute = '00', second = '00'] = time.split(':')
  return `${hour.padStart(2, '0')}:${minute.padStart(2, '0')}:${second.padStart(2, '0')}`
}
const formatDateTime = (value?: string | null) => {
  if (!value) return '尚未提交'
  const [date = '', rawTime = ''] = value.replace('T', ' ').split(' ')
  const time = rawTime.split('.')[0]
  return date && time ? `${date} ${normalizeClock(time)}` : value
}
const resolveAttachmentUrl = (url?: string) => {
  if (!url) return ''
  if (/^(blob:|data:|https?:\/\/)/i.test(url)) return url
  const normalizedUrl = url.startsWith('/') ? url : `/${url}`
  const apiBase = import.meta.env.VITE_API_BASE_URL || ''
  const uploadBase = apiBase || 'http://127.0.0.1:8080'
  if (normalizedUrl.startsWith('/uploads/')) return `${uploadBase.replace(/\/$/, '')}${normalizedUrl}`
  return apiBase ? `${apiBase.replace(/\/$/, '')}${normalizedUrl}` : normalizedUrl
}

const attachmentFileName = (submission: StudentSubmission) => `${submission.attachmentName || submission.attachmentUrl || ''}`.toLowerCase()
const isImageAttachment = (submission: StudentSubmission) => /\.(png|jpe?g|gif|webp|bmp)$/i.test(attachmentFileName(submission))
const isPdfAttachment = (submission: StudentSubmission) => /\.pdf$/i.test(attachmentFileName(submission))
const isObjectiveQuestion = (type: QuestionType) => type !== 'short'
const normalizeAnswer = (answer: string) => {
  const compact = answer.trim().replace(/[\s,，;；、]/g, '').toUpperCase()
  return /^[A-Z]+$/.test(compact) ? compact.split('').sort().join('') : compact
}

const getSubmissionContent = (currentTask: TaskContext, name: string) => {
  if (currentTask.type === 'homework') return `${name}已提交本次作业。`
  if (currentTask.type === 'exam') return '已完成测验提交，系统已保存答题记录。'
  if (currentTask.type === 'video') return `已观看“${currentTask.related}”，系统记录学习进度。`
  if (currentTask.type === 'reading') return `已完成“${currentTask.related}”阅读记录。`
  return `已完成“${currentTask.title}”签到。`
}

const answerMapFromAttempt = (attempt: ExamAttempt) => {
  const answers = parseJson<ExamAnswerRecord[]>(attempt.answerJson, [])
  return new Map(answers.map((item) => [Number(item.questionId), {
    questionId: Number(item.questionId),
    answer: String(item.answer ?? ''),
    score: item.score === undefined || item.score === null ? undefined : Number(item.score),
    maxScore: item.maxScore === undefined || item.maxScore === null ? undefined : Number(item.maxScore),
    correct: typeof item.correct === 'boolean' ? item.correct : undefined,
    objective: typeof item.objective === 'boolean' ? item.objective : undefined,
  }]))
}

const buildExamQuestionsFromPaper = (attempt: ExamAttempt): ExamQuestion[] => {
  const answers = answerMapFromAttempt(attempt)
  return (taskPaper.value?.questions || []).map((question: ApiExamQuestion) => {
    const type = questionTypeMap[question.questionType] || 'single'
    const referenceAnswer = stripHtml(parseAnswer(question.answerJson))
    const answerRecord = answers.get(question.id)
    const studentAnswer = stripHtml(answerRecord?.answer || '')
    const maxScore = Number(question.questionScore || question.score || 0)
    const objective = isObjectiveQuestion(type)
    const correct = answerRecord?.correct ?? (objective && studentAnswer !== '' && normalizeAnswer(studentAnswer) === normalizeAnswer(referenceAnswer))
    return {
      id: question.id,
      type,
      stem: question.stem,
      options: parseOptions(question.optionsJson),
      referenceAnswer,
      studentAnswer,
      analysis: question.analysis || '暂无解析',
      maxScore,
      score: answerRecord?.score !== undefined ? answerRecord.score : objective ? (correct ? maxScore : 0) : undefined,
      objectiveResult: objective ? (correct ? 'correct' : 'incorrect') : undefined,
      gradingSource: answerRecord?.score !== undefined && !objective ? 'teacher' : objective ? 'system' : undefined,
    }
  })
}

const mapSubmissionStatus = (status: string, submitAt?: string | null): SubmissionStatus => {
  if (!submitAt && status === 'GRADED') return 'missing'
  return status === 'LATE' ? 'late' : status === 'MISSING' || status === 'NOT_SUBMITTED' ? 'missing' : 'submitted'
}
const mapTaskSubmission = (item: TaskSubmission, currentTask: TaskContext): StudentSubmission => {
  const status = mapSubmissionStatus(item.status, item.submitAt)
  const submitted = status !== 'missing'
  return {
    id: item.studentId,
    submissionId: item.id,
    name: `学生${item.studentId}`,
    studentNo: String(item.studentId),
    className: currentTask.className,
    status,
    submittedAt: formatDateTime(item.submitAt),
    score: item.score === undefined || item.score === null ? undefined : Number(item.score),
    progress: submitted ? 100 : 0,
    content: item.submitText || (submitted ? getSubmissionContent(currentTask, `学生${item.studentId}`) : '该学生尚未提交。'),
    files: item.submitFileName ? [item.submitFileName] : [],
    signInTime: formatDateTime(item.submitAt),
    signInLocation: '暂无位置记录',
    readDurationSeconds: submitted ? Number(parseJson<Record<string, unknown>>(item.submitText, {}).readDurationSeconds || 60) : 0,
    videoWatchedMinutes: submitted ? 30 : 0,
    videoTotalMinutes: 30,
    homeworkText: item.submitText || '',
    attachmentName: item.submitFileName || '',
    attachmentUrl: item.submitFileUrl || '',
    attachmentContent: item.submitText ? [item.submitText] : [],
    examQuestions: [],
    reviewStatus: item.status === 'GRADED' || item.score !== undefined && item.score !== null ? 'graded' : currentTask.gradingMode === 'manual' ? 'ungraded' : 'automatic',
    aiReviewed: false,
  }
}

const mapExamAttempt = (attempt: ExamAttempt, currentTask: TaskContext): StudentSubmission => {
  const examQuestions = buildExamQuestionsFromPaper(attempt)
  const objectiveScore = examQuestions.filter((question) => isObjectiveQuestion(question.type)).reduce((sum, question) => sum + (question.score ?? 0), 0)
  const totalScore = Number(attempt.totalScore || 0) || objectiveScore
  return {
    id: attempt.studentId,
    attemptId: attempt.id,
    name: `学生${attempt.studentId}`,
    studentNo: String(attempt.studentId),
    className: currentTask.className,
    status: 'submitted',
    submittedAt: formatDateTime(attempt.submittedAt),
    score: totalScore,
    progress: 100,
    content: getSubmissionContent(currentTask, `学生${attempt.studentId}`),
    files: [],
    signInTime: formatDateTime(attempt.submittedAt),
    signInLocation: '无',
    readDurationSeconds: 0,
    videoWatchedMinutes: 0,
    videoTotalMinutes: 0,
    homeworkText: '',
    attachmentName: '',
    attachmentUrl: '',
    attachmentContent: [],
    examQuestions,
    reviewStatus: attempt.status === 'GRADED' ? 'graded' : 'ungraded',
    aiReviewed: false,
  }
}


const applyStudentProfile = (submission: StudentSubmission, student: TeacherStudent): StudentSubmission => ({
  ...submission,
  id: student.id,
  name: student.name || submission.name,
  studentNo: student.studentNo || submission.studentNo,
  className: student.className || submission.className,
})

const createMissingSubmission = (student: TeacherStudent, currentTask: TaskContext): StudentSubmission => ({
  id: student.id,
  name: student.name || `学生${student.id}`,
  studentNo: student.studentNo || String(student.id),
  className: student.className || currentTask.className,
  status: 'missing',
  submittedAt: '尚未提交',
  progress: 0,
  content: '该学生尚未提交。',
  files: [],
  signInTime: '尚未提交',
  signInLocation: '暂无位置记录',
  readDurationSeconds: 0,
  videoWatchedMinutes: 0,
  videoTotalMinutes: 30,
  homeworkText: '',
  attachmentName: '',
  attachmentUrl: '',
  attachmentContent: [],
  examQuestions: [],
  score: 0,
  reviewStatus: currentTask.gradingMode === 'completion' && (getTaskPhase(currentTask) === 'grading' || getTaskPhase(currentTask) === 'ready') ? 'graded' : 'ungraded',
  aiReviewed: false,
})

const mapClassStudentRelation = (relation: ClassStudent, cls: TeachingClass | null): TeacherStudent => ({
  id: relation.studentId,
  name: `学生${relation.studentId}`,
  studentNo: String(relation.studentId),
  email: '',
  school: '',
  college: '',
  classId: relation.classId,
  className: cls?.className || queryText('className', ''),
  major: '',
  joinedAt: relation.joinedAt,
  status: relation.status,
  lastLogin: '',
})

const dedupeStudents = (students: TeacherStudent[]) => {
  const byId = new Map<number, TeacherStudent>()
  students.forEach((student) => byId.set(student.id, student))
  return Array.from(byId.values())
}

const loadStudentsForTaskClass = async (classId: number, cls: TeachingClass | null): Promise<TeacherStudent[]> => {
  let allStudents: TeacherStudent[] = []
  try {
    const studentRes = await getTeacherStudents({ page: 1, pageSize: 1000, classId })
    const directStudents = studentRes.data?.records || []
    if (directStudents.length) return directStudents
  } catch {
    // fall through to the more tolerant lookups below
  }

  try {
    const studentRes = await getTeacherStudents({ page: 1, pageSize: 1000 })
    allStudents = studentRes.data?.records || []
    const byClassId = allStudents.filter((student) => student.classId === classId)
    if (byClassId.length) return byClassId
    const className = cls?.className || queryText('className', '')
    const byClassName = allStudents.filter((student) => student.className === className)
    if (byClassName.length) return byClassName
  } catch {
    allStudents = []
  }

  try {
    const relationRes = await getClassStudents(classId, { page: 1, pageSize: 1000 })
    const profileById = new Map(allStudents.map((student) => [student.id, student]))
    return dedupeStudents((relationRes.data?.records || []).map((relation) => {
      const profile = profileById.get(relation.studentId)
      return profile ? { ...profile, classId: relation.classId, className: cls?.className || profile.className } : mapClassStudentRelation(relation, cls)
    }))
  } catch {
    return []
  }
}

const mergeClassStudentsWithSubmissions = (
  classStudents: TeacherStudent[],
  rawSubmissions: StudentSubmission[],
  currentTask: TaskContext,
) => {
  const studentById = new Map(classStudents.map((student) => [student.id, student]))
  const submissionByStudent = new Map<number, StudentSubmission>()

  rawSubmissions.forEach((submission) => {
    const student = studentById.get(submission.id)
    submissionByStudent.set(submission.id, student ? applyStudentProfile(submission, student) : submission)
  })

  classStudents.forEach((student) => {
    if (!submissionByStudent.has(student.id)) {
      submissionByStudent.set(student.id, createMissingSubmission(student, currentTask))
    }
  })

  return Array.from(submissionByStudent.values())
    .sort((a, b) => a.className.localeCompare(b.className, 'zh-Hans-CN') || a.studentNo.localeCompare(b.studentNo, 'zh-Hans-CN'))
}
const buildTaskContext = (apiTask: LearningTask, cls: TeachingClass | null, paper: ExamPaperDetail | null, completed: number): TaskContext => {
  const type = taskTypeMap[apiTask.taskType] || 'homework'
  const total = Number(cls?.studentCount || completed || 0)
  return {
    id: apiTask.id,
    title: apiTask.taskTitle,
    type,
    course: cls ? classCourseName(cls) : queryText('course', '未知课程'),
    className: cls?.className || queryText('className', `班级${apiTask.classId}`),
    related: type === 'exam' ? (paper?.paperTitle || '未关联试卷') : queryText('related', ''),
    requirement: apiTask.description || (type === 'exam' ? '提交试卷后进入教师批改队列' : '按任务要求完成'),
    submitMethod: apiTask.submitMethod || (type === 'exam' ? '学生答题后教师批改' : ''),
    gradingMode: type === 'exam' || type === 'homework' ? 'manual' : 'completion',
    maxScore: Number(apiTask.totalScore || paper?.totalScore || 0),
    completed,
    total,
    overdue: 0,
    scoreSetting: Number(apiTask.totalScore || 0) > 0 ? `计入总评 · 满分 ${Number(apiTask.totalScore)} 分` : '不计入总评',
    taskStatus: deriveTaskStatusLabel(apiTask),
    statusCode: apiTask.status || 'PUBLISHED',
    startAt: apiTask.startAt,
    deadlineAt: apiTask.deadlineAt,
  }
}

const loadTaskPage = async () => {
  const taskId = Number(route.params.taskId)
  if (!taskId) return
  loading.value = true
  try {
    const taskRes = await getTaskDetail(taskId)
    const apiTask = taskRes.data
    const taskClassId = Number(apiTask.classId || queryNumber('classId', 0))
    let cls: TeachingClass | null = null
    try {
      const classRes = await getClassDetail(taskClassId)
      cls = classRes.data
    } catch {
      cls = null
    }

    let paper: ExamPaperDetail | null = null
    let attempts: ExamAttempt[] = []
    if (apiTask.taskType === 'EXAM') {
      try {
        const paperRes = await getExamPaperByTask(taskId)
        paper = paperRes.data
      } catch {
        paper = null
      }
      try {
        const attemptsRes = await getExamAttemptsByTask(taskId)
        attempts = attemptsRes.data || []
      } catch {
        attempts = []
      }
    }

    let taskSubmissions: TaskSubmission[] = []
    try {
      const submissionRes = await listTaskSubmissions(taskId)
      taskSubmissions = submissionRes.data || []
    } catch {
      taskSubmissions = []
    }

    const classStudents = taskClassId ? await loadStudentsForTaskClass(taskClassId, cls) : []

    taskPaper.value = paper
    const submittedStudentIds = new Set([
      ...attempts.map((attempt) => attempt.studentId),
      ...taskSubmissions.filter((item) => item.status !== 'MISSING' && item.status !== 'NOT_SUBMITTED').map((item) => item.studentId),
    ])
    const nextTask = buildTaskContext(apiTask, cls, paper, submittedStudentIds.size)
    if (classStudents.length) nextTask.total = classStudents.length
    taskContext.value = nextTask

    const rawSubmissions = apiTask.taskType === 'EXAM'
      ? (() => {
          const attemptStudents = new Set(attempts.map((attempt) => attempt.studentId))
          return [
            ...attempts.map((attempt) => mapExamAttempt(attempt, nextTask)),
            ...taskSubmissions.filter((item) => !attemptStudents.has(item.studentId)).map((item) => mapTaskSubmission(item, nextTask)),
          ]
        })()
      : taskSubmissions.map((item) => mapTaskSubmission(item, nextTask))

    submissions.value = mergeClassStudentsWithSubmissions(classStudents, rawSubmissions, nextTask)
    selectedSubmission.value = submissions.value[0] ?? null
  } catch {
    taskContext.value = routeTask.value
    submissions.value = []
    selectedSubmission.value = null
    showTeacherToast?.('任务详情加载失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

const readingRequiredSeconds = computed(() => Number(task.value.requirement.match(/(\d+)/)?.[1]) || 60)
const formatDuration = (seconds: number) => {
  const minutes = Math.floor(seconds / 60)
  const restSeconds = seconds % 60
  return minutes ? `${minutes} 分 ${restSeconds} 秒` : `${restSeconds} 秒`
}
const getExamTotalScore = (submission: StudentSubmission) => submission.examQuestions.reduce((total, question) => total + (question.score ?? 0), 0)
const getExamMaxScore = (submission: StudentSubmission) => submission.examQuestions.reduce((total, question) => total + question.maxScore, 0) || task.value.maxScore
const getObjectiveScore = (submission: StudentSubmission) => submission.examQuestions.filter((question) => isObjectiveQuestion(question.type)).reduce((total, question) => total + (question.score ?? 0), 0)
const getSubjectiveScore = (submission: StudentSubmission) => submission.examQuestions.filter((question) => !isObjectiveQuestion(question.type)).reduce((total, question) => total + (question.score ?? 0), 0)
const getPendingSubjectiveCount = (submission: StudentSubmission) => submission.examQuestions.filter((question) => !isObjectiveQuestion(question.type) && question.score === undefined).length
const updateExamTotalScore = (submission: StudentSubmission) => {
  submission.score = getExamTotalScore(submission)
}
const handleObjectiveReview = (question: ExamQuestion, submission: StudentSubmission) => {
  question.score = question.objectiveResult === 'correct' ? question.maxScore : 0
  question.gradingSource = 'teacher'
  updateExamTotalScore(submission)
}
const parseScore = (value: string, maxScore: number) => {
  if (!value.trim()) return undefined
  const score = Number(value)
  if (!Number.isFinite(score)) return undefined
  return Math.min(maxScore, Math.max(0, score))
}
const getErrorMessage = (error: unknown, fallback: string) => {
  const err = error as { response?: { data?: { message?: string } }; message?: string }
  return err?.response?.data?.message || err?.message || fallback
}
const handleSubjectiveScore = (question: ExamQuestion, value: string, submission: StudentSubmission) => {
  question.score = parseScore(value, question.maxScore)
  question.gradingSource = 'teacher'
  updateExamTotalScore(submission)
}
const handleTaskScore = (value: string, submission: StudentSubmission) => {
  submission.score = parseScore(value, task.value.maxScore)
}
const aiGradeSubjectiveQuestions = async () => {
  const submission = selectedSubmission.value
  if (!submission || task.value.type !== 'exam') return
  if (!submission.attemptId) {
    showTeacherToast?.('缺少测验提交记录，暂不能进行 AI 批改')
    return
  }
  const subjectiveQuestions = submission.examQuestions.filter((question) => !isObjectiveQuestion(question.type))
  if (!subjectiveQuestions.length) {
    showTeacherToast?.('当前试卷没有需要 AI 批改的主观题')
    return
  }
  aiExamGradingLoading.value = true
  try {
    const response = await aiGradeExamAttempt(submission.attemptId)
    const suggestions = response.data?.questions || []
    const suggestionByQuestionId = new Map(suggestions.map((item) => [Number(item.questionId), item]))
    let appliedCount = 0
    subjectiveQuestions.forEach((question) => {
      const suggestion = suggestionByQuestionId.get(question.id)
      if (!suggestion) return
      question.score = parseScore(String(suggestion.score ?? 0), question.maxScore)
      question.gradingSource = 'ai'
      question.aiReason = suggestion.comment || suggestion.analysis || 'AI 已根据学生答案、参考答案和答案解析生成建议分。'
      appliedCount += 1
    })
    if (!appliedCount) {
      showTeacherToast?.('AI 未返回可匹配的题目评分，请检查工作流输出格式')
      return
    }
    submission.aiReviewed = true
    updateExamTotalScore(submission)
    showTeacherToast?.('AI 已完成主观题初评，请教师确认后完成批改')
  } catch (error) {
    showTeacherToast?.(getErrorMessage(error, 'AI 批改失败，请检查 Dify 工作流配置后重试'))
  } finally {
    aiExamGradingLoading.value = false
  }
}
const aiGradeHomeworkSubmission = async () => {
  const submission = selectedSubmission.value
  if (!submission || task.value.type !== 'homework') return
  if (!submission.submissionId) {
    showTeacherToast?.('缺少作业提交记录，暂不能进行 AI 批改')
    return
  }
  aiHomeworkGradingLoading.value = true
  try {
    const response = await requestAiGradeHomeworkSubmission(submission.submissionId)
    const result = response.data
    submission.score = parseScore(String(result?.score ?? 0), task.value.maxScore)
    submission.reviewStatus = 'ungraded'
    submission.aiReviewed = true
    const improvementText = Array.isArray(result?.improvements) && result.improvements.length
      ? ` 改进建议：${result.improvements.join('；')}`
      : ''
    submission.homeworkAiReason = `${result?.comment || 'AI 已根据作业要求和学生提交内容生成建议分。'}${result?.analysis ? ` ${result.analysis}` : ''}${improvementText}`
    showTeacherToast?.('AI 已生成作业建议分，请教师确认后完成批改')
  } catch (error) {
    showTeacherToast?.(getErrorMessage(error, 'AI 作业批改失败，请检查 Dify 工作流配置后重试'))
  } finally {
    aiHomeworkGradingLoading.value = false
  }
}

const videoTrackingDetail = computed(() => {
  const submission = selectedSubmission.value
  if (!submission || task.value.type !== 'video' || submission.status === 'missing') return null
  const completionRate = Math.round((submission.videoWatchedMinutes / submission.videoTotalMinutes) * 100)
  const baseHeat = [42, 68, 86, 94, 88, 76, 64, 48].map((value, index) => Math.max(18, Math.min(100, value + ((submission.id * 7 + index * 3) % 17) - 8)))
  const repeatedIndexes = submission.id % 2 === 0 ? [2, 4] : [1, 5]
  const formatMinutes = (minutes: number) => `${minutes} 分钟`
  return {
    completionRate,
    watched: submission.videoWatchedMinutes,
    total: submission.videoTotalMinutes,
    totalDuration: formatMinutes(submission.videoTotalMinutes),
    watchedDuration: formatMinutes(submission.videoWatchedMinutes),
    skippedSegments: ['暂无明显跳过片段'],
    repeatedSegments: repeatedIndexes.map((index) => `${index * 5}-${(index + 1) * 5} min`),
    segments: baseHeat.map((heat, index) => ({
      label: `${index * 5}-${(index + 1) * 5} min`,
      heat,
      repeated: repeatedIndexes.includes(index),
    })),
  }
})

let videoHeatmapChart: ReturnType<typeof echarts.init> | null = null
const videoHeatmapRef = ref<HTMLDivElement | null>(null)
const renderVideoHeatmap = () => {
  if (!videoHeatmapRef.value || !videoTrackingDetail.value) return
  videoHeatmapChart = echarts.getInstanceByDom(videoHeatmapRef.value) ?? echarts.init(videoHeatmapRef.value)
  const detail = videoTrackingDetail.value
  videoHeatmapChart.setOption({
    color: ['#2fb8aa'],
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { top: 20, right: 18, bottom: 48, left: 42 },
    xAxis: { type: 'category', data: detail.segments.map((item) => item.label), axisTick: { show: false }, axisLabel: { color: '#64748b', fontSize: 12 } },
    yAxis: { type: 'value', min: 0, max: 100, axisLabel: { formatter: '{value}%', color: '#64748b' }, splitLine: { lineStyle: { color: '#eef3f9' } } },
    series: [{
      type: 'bar',
      data: detail.segments.map((item) => item.heat),
      barWidth: 30,
      itemStyle: { borderRadius: [5, 5, 0, 0], color: (params: any) => detail.segments[params.dataIndex].repeated ? '#f59e0b' : '#2fb8aa' },
      label: { show: true, position: 'top', formatter: '{c}%', color: '#14213d', fontWeight: 700 },
    }],
  }, true)
}
const scheduleVideoHeatmapRender = () => nextTick(() => window.requestAnimationFrame(renderVideoHeatmap))
const resizeVideoHeatmapChart = () => videoHeatmapChart?.resize()
const disposeVideoHeatmapChart = () => {
  videoHeatmapChart?.dispose()
  videoHeatmapChart = null
}

watch(() => route.params.taskId, () => {
  void loadTaskPage()
})

watch(filteredSubmissions, (students) => {
  if (!students.some((student) => student.id === selectedSubmission.value?.id)) selectedSubmission.value = students[0] ?? null
})

watch([() => selectedSubmission.value?.id, () => task.value.type], () => {
  if (task.value.type === 'video') scheduleVideoHeatmapRender()
  else disposeVideoHeatmapChart()
})

onMounted(() => {
  window.addEventListener('resize', resizeVideoHeatmapChart)
  void loadTaskPage().then(scheduleVideoHeatmapRender)
})

onUnmounted(() => {
  window.removeEventListener('resize', resizeVideoHeatmapChart)
  disposeVideoHeatmapChart()
})

const goBack = () => router.push('/teacher/tasks')
const handleSearch = () => showTeacherToast?.('学生提交筛选已更新')
const handleReset = () => {
  searchKeyword.value = ''
  selectedClass.value = '全部'
  selectedStatus.value = '全部'
  showTeacherToast?.('筛选条件已重置')
}
const saveSubmissionScore = async () => {
  const submission = selectedSubmission.value
  if (!submission) return
  if (!canEditSelectedScore.value) {
    showTeacherToast?.('当前任务暂不能修改成绩')
    return
  }
  if (submission.status === 'missing' && !submission.submissionId) {
    try {
      const response = await gradeMissingSubmission(task.value.id, { studentId: submission.id, score: submission.score ?? 0, gradedBy: 1 })
      submission.submissionId = response.data.id
      submission.reviewStatus = 'graded'
      showTeacherToast?.('缺交成绩已保存到后端')
    } catch {
      showTeacherToast?.('成绩保存失败，请稍后重试')
    }
    return
  }
  if (task.value.type === 'exam' && getPendingSubjectiveCount(submission) > 0) {
    showTeacherToast?.('请先完成所有主观题评分')
    return
  }
  if (task.value.type === 'exam') {
    submission.score = getExamTotalScore(submission)
    if (submission.attemptId) {
      try {
        await gradeExamAttempt(submission.attemptId, {
          objectiveScore: getObjectiveScore(submission),
          subjectiveScore: getSubjectiveScore(submission),
          totalScore: submission.score,
          answers: submission.examQuestions.map((question) => ({
            questionId: question.id,
            answer: question.studentAnswer,
            score: question.score ?? 0,
            maxScore: question.maxScore,
            correct: isObjectiveQuestion(question.type) ? question.objectiveResult === 'correct' : undefined,
            objective: isObjectiveQuestion(question.type),
          })),
        })
      } catch {
        showTeacherToast?.('成绩保存失败，请稍后重试')
        return
      }
    }
  }
  if (task.value.gradingMode === 'manual' && submission.score === undefined) {
    showTeacherToast?.('请先填写任务得分')
    return
  }
  if (task.value.type !== 'exam' && submission.submissionId) {
    try {
      await gradeSubmission(submission.submissionId, { score: submission.score ?? 0, gradedBy: 1 })
    } catch {
      showTeacherToast?.('成绩保存失败，请稍后重试')
      return
    }
  }
  submission.reviewStatus = 'graded'
  showTeacherToast?.(submission.attemptId || submission.submissionId ? '成绩已保存到后端' : '当前批改结果已更新')
}
</script>

<template>
  <div class="submission-page">
    <div class="submission-topbar">
      <el-button text :icon="ArrowLeft" @click="goBack">返回任务中心</el-button>
      <span></span>
      <div><strong>{{ task.title }}</strong><em>{{ task.course }} / {{ typeLabels[task.type] }} / {{ task.taskStatus }}</em></div>
    </div>

    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="学生信息">
          <el-input v-model="searchKeyword" placeholder="搜索姓名 / 学号" :prefix-icon="Search" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="班级">
          <el-select v-model="selectedClass"><el-option v-for="option in classOptions" :key="option" :label="option" :value="option" /></el-select>
        </el-form-item>
        <el-form-item label="提交状态">
          <el-select v-model="selectedStatus">
            <el-option label="全部" value="全部" />
            <el-option v-for="option in visibleStatusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <div class="filter-actions"><el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button><el-button :icon="Refresh" @click="handleReset">重置</el-button></div>
      </el-form>
    </el-card>

    <section class="submission-master-detail">
      <aside class="submission-student-panel">
        <div class="submission-list-head">
          <div><h2>学生目录</h2><span>{{ selectedClass === '全部' ? '全部班级' : selectedClass }}</span></div>
          <strong>{{ filteredSubmissions.length }} 名</strong>
        </div>
        <div v-if="filteredSubmissions.length" class="submission-student-list">
          <button v-for="student in filteredSubmissions" :key="student.id" type="button" class="submission-student-item" :class="{ active: selectedSubmission?.id === student.id }" @click="selectedSubmission = student">
            <span class="submission-student-main"><strong>{{ student.name }}</strong><em>{{ student.studentNo }} / {{ student.className }}</em></span>
            <span class="submission-student-side"><strong v-if="shouldShowDirectoryScore(student)" class="directory-score">{{ student.score ?? 0 }} 分</strong><span class="submission-status" :class="getDirectoryStatus(student).className">{{ getDirectoryStatus(student).label }}</span></span>
          </button>
        </div>
        <div v-else class="submission-list-empty"><strong>暂无符合条件的学生</strong><span>调整筛选条件后继续查看</span></div>
      </aside>

      <section v-if="selectedSubmission" class="submission-content-panel">
        <header class="submission-profile-head">
          <div><span>{{ typeLabels[task.type] }}</span><h2>{{ selectedSubmission.name }}的提交情况</h2><p>{{ selectedSubmission.studentNo }} / {{ selectedSubmission.className }}</p></div>
          <div class="profile-status-group">
            <span class="submission-status large" :class="getDirectoryStatus(selectedSubmission).className">{{ getDirectoryStatus(selectedSubmission).label }}</span>
            <span v-if="task.gradingMode === 'manual' && canGrade && selectedSubmission.status !== 'missing'" class="review-status" :class="selectedSubmission.reviewStatus === 'graded' ? 'is-graded' : 'is-ungraded'">{{ selectedSubmission.reviewStatus === 'graded' ? '已批改' : '待批改' }}</span>
          </div>
        </header>

        <div v-if="taskPhase === 'pending'" class="completion-empty"><strong>任务还未开始</strong><span>当前只能查看发布范围内的学生名单</span></div>
        <div v-else-if="selectedSubmission.status === 'missing'" class="completion-empty"><strong>该学生尚未提交任务</strong><span>{{ canGrade ? (task.gradingMode === 'completion' ? '系统已按未完成自动记 0 分，教师仍可在下方调整。' : '截止后可按缺交录入 0 分或调整分数') : '任务进行中，暂无可展示的提交记录' }}</span></div>

        <template v-else-if="task.type === 'checkin'">
          <section class="completion-record-panel">
            <div class="record-panel-head"><div><h3>签到记录</h3><span>{{ task.title }}</span></div><strong class="result-success">签到成功</strong></div>
            <div class="record-metric-grid checkin-grid">
              <p><span>签到时间</span><strong>{{ selectedSubmission.signInTime }}</strong></p>
              <p><span>签到地点</span><strong>{{ selectedSubmission.signInLocation }}</strong></p>
              <p><span>签到状态</span><strong>{{ selectedSubmission.status === 'late' ? '迟到签到' : '正常签到' }}</strong></p>
            </div>
          </section>
        </template>

        <template v-else-if="task.type === 'reading'">
          <section class="completion-record-panel">
            <div class="record-panel-head"><div><h3>文档阅读记录</h3><span>{{ task.related }}</span></div><strong :class="selectedSubmission.readDurationSeconds >= readingRequiredSeconds ? 'result-success' : 'result-warning'">{{ selectedSubmission.readDurationSeconds >= readingRequiredSeconds ? '已达要求' : '未达要求' }}</strong></div>
            <div class="record-metric-grid">
              <p><span>有效阅读时长</span><strong>{{ formatDuration(selectedSubmission.readDurationSeconds) }}</strong></p>
              <p><span>任务要求</span><strong>{{ formatDuration(readingRequiredSeconds) }}</strong></p>
              <p><span>完成时间</span><strong>{{ selectedSubmission.submittedAt }}</strong></p>
            </div>
            <el-progress :percentage="Math.min(100, Math.round(selectedSubmission.readDurationSeconds / readingRequiredSeconds * 100))" :stroke-width="10" />
          </section>
        </template>

        <template v-else-if="task.type === 'video'">
          <section v-if="videoTrackingDetail" class="video-tracking-panel">
            <div class="tracking-panel-head"><div><h3>个人视频学习记录</h3><p>{{ task.related }}</p></div><span>{{ videoTrackingDetail.completionRate }}%</span></div>
            <div class="tracking-metrics">
              <div><span>视频总时长</span><strong>{{ videoTrackingDetail.totalDuration }}</strong></div>
              <div><span>有效观看时长</span><strong>{{ videoTrackingDetail.watchedDuration }}</strong></div>
              <div><span>观看完成率</span><strong>{{ videoTrackingDetail.completionRate }}%</strong></div>
            </div>
            <div class="tracking-detail-grid">
              <div class="tracking-segment-card"><h4>跳过片段</h4><p v-for="segment in videoTrackingDetail.skippedSegments" :key="segment">{{ segment }}</p></div>
              <div class="tracking-segment-card"><h4>重复观看片段</h4><p v-for="segment in videoTrackingDetail.repeatedSegments" :key="segment">{{ segment }}</p></div>
            </div>
            <div class="tracking-heatmap"><div class="heatmap-title"><h4>个人观看热力图</h4><span>横轴为视频时间片，颜色表示该学生的行为热度</span></div><div ref="videoHeatmapRef" class="video-heatmap-chart" aria-label="学生视频观看热力图"></div></div>
          </section>
        </template>

        <template v-else-if="task.type === 'exam'">
          <article class="exam-paper-sheet">
            <header class="exam-paper-head">
              <div><h3>{{ task.related }}</h3><p>共 {{ selectedSubmission.examQuestions.length }} 题，满分 {{ getExamMaxScore(selectedSubmission) }} 分</p></div>
              <div class="exam-review-summary"><span :class="selectedSubmission.reviewStatus === 'graded' ? 'is-graded' : 'is-ungraded'">{{ selectedSubmission.reviewStatus === 'graded' ? '已批改' : '待批改' }}</span><strong v-if="selectedSubmission.reviewStatus === 'graded'">{{ getExamTotalScore(selectedSubmission) }} 分</strong><strong v-else>待批改</strong><em v-if="selectedSubmission.aiReviewed">AI 已完成主观题初评，待教师确认</em><em v-else>客观题已自动评分 {{ getObjectiveScore(selectedSubmission) }} 分<span v-if="getPendingSubjectiveCount(selectedSubmission)">，{{ getPendingSubjectiveCount(selectedSubmission) }} 道主观题待评分</span></em></div>
            </header>
            <section v-if="canGrade" class="ai-grading-bar">
              <div><el-icon><MagicStick /></el-icon><span><strong>AI 主观题批改</strong><em>{{ selectedSubmission.aiReviewed ? '已生成主观题建议分，教师可继续修改后完成批改。' : '点击后由 AI 分析简答题等主观题并生成建议分。' }}</em></span></div>
              <el-button type="primary" :icon="MagicStick" :loading="aiExamGradingLoading" :disabled="aiExamGradingLoading" @click="aiGradeSubjectiveQuestions">{{ selectedSubmission.aiReviewed ? 'AI重新批改' : 'AI一键批改' }}</el-button>
            </section>
            <section v-for="(question, index) in selectedSubmission.examQuestions" :key="question.id" class="exam-question">
              <div class="exam-question-head"><span>第 {{ index + 1 }} 题 · {{ questionTypeLabels[question.type] }}</span><strong>{{ question.maxScore }} 分</strong></div>
              <h4 v-html="question.stem"></h4>
              <div v-if="question.options.length" class="exam-options">
                <div v-for="option in question.options" :key="option" :class="{ 'student-selected': isStudentOption(question, option), 'reference-option': isReferenceOption(question, option) }"><span v-html="option"></span><em v-if="isStudentOption(question, option)">学生选择</em><em v-if="isReferenceOption(question, option)">正确答案</em></div>
              </div>
              <div class="exam-answer-review">
                <p><span>学生答案</span><strong>{{ question.studentAnswer }}</strong></p>
                <p><span>参考答案</span><strong>{{ question.referenceAnswer }}</strong></p>
                <p><span>答案解析</span><span v-html="question.analysis"></span></p>
              </div>
              <div v-if="isObjectiveQuestion(question.type)" class="objective-review-row">
                <div><span>{{ question.gradingSource === 'teacher' ? '教师复核' : '系统自动判定' }}</span><em>{{ question.type === 'fill' ? '请核对填空内容后选择判定结果' : '可手动修改系统判定结果' }}</em></div>
                <el-radio-group v-model="question.objectiveResult" class="objective-review-switch" :disabled="!canGrade" @change="handleObjectiveReview(question, selectedSubmission)"><el-radio-button value="correct">正确</el-radio-button><el-radio-button value="incorrect">错误</el-radio-button></el-radio-group>
                <div class="objective-score-result"><strong :class="question.objectiveResult === 'correct' ? 'is-correct' : 'is-wrong'">{{ question.objectiveResult === 'correct' ? '回答正确' : '回答错误' }}</strong><b>{{ question.score ?? 0 }}</b><em>/ {{ question.maxScore }} 分</em></div>
              </div>
              <template v-else>
                <div v-if="question.aiReason" class="ai-grading-reason"><div><el-icon><MagicStick /></el-icon><strong>AI 批改依据</strong><em>建议仅供教师参考</em></div><p>{{ question.aiReason }}</p></div>
                <div class="question-score-editor"><span>教师评分</span><strong v-if="question.gradingSource === 'ai'" class="ai-score-badge">AI建议</strong><el-input class="plain-score-input" :model-value="question.score === undefined ? '' : String(question.score)" inputmode="decimal" maxlength="5" :disabled="!canGrade" placeholder="待评分" @input="handleSubjectiveScore(question, String($event), selectedSubmission)" /><em>/ {{ question.maxScore }} 分</em></div>
              </template>
            </section>
            <footer v-if="canGrade" class="exam-paper-footer"><div><span>{{ selectedSubmission.reviewStatus === 'graded' ? '试卷总分' : '当前累计得分' }}</span><strong>{{ getExamTotalScore(selectedSubmission) }} / {{ getExamMaxScore(selectedSubmission) }} 分</strong></div><el-button type="primary" @click="saveSubmissionScore">{{ selectedSubmission.reviewStatus === 'graded' ? '保存修改' : '完成批改' }}</el-button></footer>
          </article>
        </template>

        <template v-else>
          <section class="homework-submission-panel">
            <section v-if="canGrade" class="ai-grading-bar homework-ai-bar">
              <div><el-icon><MagicStick /></el-icon><span><strong>AI 作业批改</strong><em>{{ selectedSubmission.aiReviewed ? '已读取文字作答和附件正文并生成建议分。' : '读取学生文字作答与附件正文，分析完成度并生成建议分。' }}</em></span></div>
              <el-button type="primary" :icon="MagicStick" :loading="aiHomeworkGradingLoading" :disabled="aiHomeworkGradingLoading" @click="aiGradeHomeworkSubmission">{{ selectedSubmission.aiReviewed ? 'AI重新批改' : 'AI一键批改' }}</el-button>
            </section>
            <div class="homework-prompt"><span>作业题目</span><h3>{{ task.title }}</h3><p>{{ task.requirement }}</p></div>
            <section v-if="selectedSubmission.homeworkText" class="homework-text-answer"><div class="content-block-head"><h4>文字作答</h4><span>学生在线提交</span></div><p>{{ selectedSubmission.homeworkText }}</p></section>
            <section v-if="selectedSubmission.attachmentName" class="attachment-preview">
              <div class="attachment-preview-head">
                <span><el-icon><Document /></el-icon><strong>{{ selectedSubmission.attachmentName }}</strong></span>
                <a v-if="selectedSubmission.attachmentUrl" class="attachment-download-link" :href="resolveAttachmentUrl(selectedSubmission.attachmentUrl)" target="_blank" rel="noreferrer" download :title="`下载${selectedSubmission.attachmentName}`"><el-icon><Download /></el-icon></a>
              </div>
              <article v-if="selectedSubmission.attachmentUrl && isImageAttachment(selectedSubmission)" class="attachment-media-preview">
                <img :src="resolveAttachmentUrl(selectedSubmission.attachmentUrl)" :alt="selectedSubmission.attachmentName" />
              </article>
              <iframe v-else-if="selectedSubmission.attachmentUrl && isPdfAttachment(selectedSubmission)" class="attachment-pdf-preview" :src="resolveAttachmentUrl(selectedSubmission.attachmentUrl)" :title="selectedSubmission.attachmentName"></iframe>
              <article v-else-if="selectedSubmission.attachmentContent.length" class="document-content-preview">
                <template v-for="(paragraph, index) in selectedSubmission.attachmentContent" :key="index"><h4 v-if="paragraph.startsWith('一、') || paragraph.startsWith('二、') || paragraph.startsWith('三、')">{{ paragraph }}</h4><pre v-else-if="paragraph.includes('\n')">{{ paragraph }}</pre><p v-else>{{ paragraph }}</p></template>
              </article>
              <div v-else class="attachment-empty-preview"><strong>附件已提交</strong><span>{{ selectedSubmission.attachmentUrl ? '该类型暂不支持内嵌预览，请点击右上角下载查看。' : '历史提交缺少文件地址，只保留了文件名。' }}</span></div>
            </section>
            <div v-if="selectedSubmission.homeworkAiReason" class="ai-grading-reason"><div><el-icon><MagicStick /></el-icon><strong>AI 批改依据</strong><em>建议仅供教师参考</em></div><p>{{ selectedSubmission.homeworkAiReason }}</p></div>
          </section>
        </template>

        <section v-if="canEditSelectedScore && (task.type !== 'exam' || selectedSubmission.status === 'missing') && (task.gradingMode === 'completion' || selectedSubmission.status !== 'missing' || task.gradingMode === 'manual')" class="submission-score-section">
          <div><h3>任务得分</h3><span>{{ task.scoreSetting }}</span></div>
          <div class="submission-score-control"><el-input class="plain-score-input" :model-value="selectedSubmission.score === undefined ? '' : String(selectedSubmission.score)" inputmode="decimal" maxlength="5" :placeholder="task.gradingMode === 'manual' ? '待评分' : ''" @input="handleTaskScore(String($event), selectedSubmission)" /><span>/ {{ task.maxScore }} 分</span><el-button type="primary" @click="saveSubmissionScore">{{ task.gradingMode === 'manual' ? (selectedSubmission.reviewStatus === 'graded' ? '保存修改' : '完成批改') : '保存成绩' }}</el-button></div>
        </section>
      </section>
      <section v-else class="submission-content-panel submission-empty"><strong>暂无学生提交</strong><span>当前筛选条件下没有可展示的记录</span></section>
    </section>
  </div>
</template>

<style scoped>
.submission-page {
  min-height: calc(100vh - 56px);
  padding: 24px 28px 28px;
  box-sizing: border-box;
  background: #f2f6fb;
  color: #14213d;
}

.submission-topbar {
  display: flex;
  width: max-content;
  max-width: 100%;
  min-height: 52px;
  align-items: center;
  gap: 16px;
  margin-bottom: 22px;
  padding: 0 14px;
  border: 1px solid #e8edf4;
  border-radius: 8px;
  background: #ffffff;
}

.submission-topbar > span {
  width: 1px;
  height: 28px;
  background: #e4eaf2;
}

.submission-topbar > div {
  display: flex;
  min-width: 0;
  align-items: baseline;
  gap: 12px;
}

.submission-topbar strong {
  overflow: hidden;
  color: #14213d;
  font-size: 15px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.submission-topbar em {
  color: #64748b;
  font-size: 12px;
  font-style: normal;
  white-space: nowrap;
}

.submission-topbar :deep(.el-button) { color: #52637a; font-weight: 700; }
.submission-topbar :deep(.el-button:hover) { color: #2fb8aa; }

.filter-card {
  margin-bottom: 22px;
  border: 1px solid #e9eef6;
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.filter-card :deep(.el-card__body) { padding: 24px 28px; }

.filter-form {
  display: grid;
  grid-template-columns: minmax(280px, 1.25fr) minmax(180px, 0.8fr) minmax(180px, 0.8fr) auto;
  align-items: end;
  gap: 20px 24px;
}

.filter-form :deep(.el-form-item) { margin-bottom: 0; }
.filter-form :deep(.el-form-item__label) { color: #14213d; font-size: 14px; font-weight: 700; }
.filter-form :deep(.el-input__wrapper),
.filter-form :deep(.el-select__wrapper) { min-height: 44px; border-radius: 5px; box-shadow: 0 0 0 1px #dce4f0 inset; }

.filter-actions { display: flex; gap: 14px; }
.filter-actions :deep(.el-button) { width: 86px; height: 44px; border-radius: 5px; font-weight: 700; }
.filter-actions :deep(.el-button--primary),
.submission-score-control :deep(.el-button--primary),
.exam-paper-footer :deep(.el-button--primary) {
  --el-button-bg-color: #2fb8aa;
  --el-button-border-color: #2fb8aa;
  --el-button-hover-bg-color: #26a79a;
  --el-button-hover-border-color: #26a79a;
}

.submission-master-detail {
  display: grid;
  grid-template-columns: minmax(300px, 350px) minmax(0, 1fr);
  gap: 18px;
  min-height: 590px;
  height: calc(100vh - 275px);
  overflow: hidden;
}

.submission-student-panel,
.submission-content-panel {
  min-width: 0;
  border: 1px solid #e4ebf4;
  border-radius: 8px;
  background: #ffffff;
}

.submission-student-panel { display: grid; grid-template-rows: auto minmax(0, 1fr); overflow: hidden; }
.submission-list-head,
.submission-profile-head,
.submission-section-head,
.submission-score-section { display: flex; align-items: center; justify-content: space-between; gap: 14px; }
.submission-list-head { padding: 20px 18px 16px; border-bottom: 1px solid #edf1f7; }
.submission-list-head h2 { margin: 0 0 5px; font-size: 17px; }
.submission-list-head span,
.submission-list-head > strong { color: #64748b; font-size: 12px; font-weight: 700; }

.submission-student-list { display: grid; grid-auto-rows: max-content; gap: 8px; padding: 10px; overflow-y: auto; scrollbar-width: none; }
.submission-student-list::-webkit-scrollbar { display: none; }
.submission-student-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 68px;
  padding: 10px 12px;
  border: 1px solid #edf2f7;
  border-radius: 8px;
  background: #fbfdff;
  text-align: left;
  cursor: pointer;
  transition: background 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}
.submission-student-item:hover,
.submission-student-item.active { border-color: #2fb8aa; background: #f0fbf9; box-shadow: 0 6px 16px rgba(47, 184, 170, 0.1); }
.submission-student-main { display: grid; gap: 6px; min-width: 0; }
.submission-student-main strong,
.submission-student-main em { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.submission-student-main strong { color: #14213d; font-size: 15px; }
.submission-student-main em { color: #64748b; font-size: 12px; font-style: normal; }
.submission-student-side { display: grid; justify-items: end; gap: 6px; }
.directory-score { color: #16867c; font-size: 17px; line-height: 1; }

.submission-status { display: inline-flex; min-width: 56px; min-height: 26px; align-items: center; justify-content: center; padding: 0 8px; border-radius: 5px; font-size: 12px; font-weight: 700; }
.submission-status.large { min-width: 68px; min-height: 30px; }
.submission-status.is-submitted { background: #e8f8f5; color: #16867c; }
.submission-status.is-late { background: #fff5e7; color: #b76a08; }
.submission-status.is-missing { background: #f1f5f9; color: #64748b; }
.profile-status-group { display: flex; align-items: center; gap: 8px; }
.review-status,
.exam-review-summary > span { display: inline-flex; min-height: 30px; align-items: center; justify-content: center; padding: 0 10px; border-radius: 5px; font-size: 12px; font-weight: 700; }
.review-status.is-ungraded,
.exam-review-summary > span.is-ungraded { background: #fff5e7; color: #b76a08; }
.review-status.is-graded,
.exam-review-summary > span.is-graded { background: #e8f8f5; color: #16867c; }

.submission-content-panel { display: grid; grid-auto-rows: max-content; gap: 18px; padding: 22px; overflow-y: auto; scrollbar-width: none; }
.submission-content-panel::-webkit-scrollbar { display: none; }
.submission-profile-head { align-items: flex-start; padding-bottom: 18px; border-bottom: 1px solid #edf1f7; }
.submission-profile-head h2 { margin: 5px 0; color: #14213d; font-size: 21px; }
.submission-profile-head p,
.submission-profile-head > div > span { margin: 0; color: #64748b; font-size: 12px; }

.submission-summary-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.submission-summary-grid p { display: grid; gap: 7px; min-height: 74px; margin: 0; padding: 13px 14px; border: 1px solid #e7edf5; border-radius: 7px; background: #f8fbff; }
.submission-summary-grid span { color: #64748b; font-size: 12px; }
.submission-summary-grid strong { overflow-wrap: anywhere; color: #14213d; font-size: 14px; line-height: 1.5; }

.submission-work-section,
.submission-score-section { padding: 18px; border: 1px solid #e4ebf4; border-radius: 8px; background: #ffffff; }
.submission-section-head { align-items: flex-start; }
.submission-section-head h3,
.submission-score-section h3 { margin: 0 0 5px; color: #14213d; font-size: 16px; }
.submission-section-head span,
.submission-score-section span { color: #64748b; font-size: 12px; }
.submission-section-head :deep(.el-icon) { color: #2fb8aa; font-size: 26px; }
.submission-work-content { min-height: 110px; margin: 18px 0; padding: 16px; border-left: 3px solid #2fb8aa; background: #f8fbff; color: #334155; line-height: 1.8; }

.submission-file-list { display: grid; gap: 10px; }
.submission-file-item,
.submission-file-item > span,
.submission-score-control,
.submission-progress-detail { display: flex; align-items: center; }
.submission-file-item { justify-content: space-between; gap: 12px; min-height: 54px; padding: 8px 10px 8px 14px; border: 1px solid #e3eaf3; border-radius: 7px; background: #fbfdff; }
.submission-file-item > span { gap: 9px; min-width: 0; }
.submission-file-item strong { overflow: hidden; color: #334155; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
.submission-progress-detail { gap: 16px; }
.submission-progress-detail :deep(.el-progress) { flex: 1; }
.submission-progress-detail > span { color: #64748b; font-size: 13px; }
.submission-score-control { gap: 10px; }
.submission-score-control > span { font-size: 14px; }

.completion-empty {
  display: grid;
  min-height: 320px;
  place-items: center;
  align-content: center;
  gap: 8px;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
  background: #f8fbff;
  text-align: center;
}

.completion-empty strong { color: #14213d; font-size: 17px; }
.completion-empty span { color: #64748b; font-size: 13px; }

.completion-record-panel,
.video-tracking-panel,
.homework-submission-panel {
  padding: 20px;
  border: 1px solid #e4ebf4;
  border-radius: 8px;
  background: #ffffff;
}

.record-panel-head,
.tracking-panel-head,
.heatmap-title,
.exam-paper-head,
.exam-question-head,
.exam-paper-footer,
.content-block-head,
.attachment-preview-head,
.attachment-preview-head > span {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.record-panel-head,
.tracking-panel-head,
.heatmap-title { align-items: flex-start; }
.record-panel-head h3,
.tracking-panel-head h3,
.tracking-segment-card h4,
.heatmap-title h4,
.exam-paper-head h3,
.content-block-head h4,
.homework-prompt h3 { margin: 0; color: #14213d; font-size: 16px; }
.record-panel-head span,
.tracking-panel-head p,
.tracking-segment-card p,
.heatmap-title span,
.exam-paper-head p,
.content-block-head span { margin: 6px 0 0; color: #64748b; font-size: 13px; line-height: 1.6; }
.result-success,
.result-warning { flex-shrink: 0; padding: 6px 10px; border-radius: 5px; font-size: 13px; }
.result-success { background: #e8f8f5; color: #16867c; }
.result-warning { background: #fff5e7; color: #b76a08; }

.record-metric-grid,
.tracking-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 18px 0;
}
.record-metric-grid p,
.tracking-metrics div { min-height: 78px; margin: 0; padding: 14px; border-radius: 7px; background: #f8fbff; }
.record-metric-grid span,
.tracking-metrics span { display: block; color: #64748b; font-size: 12px; }
.record-metric-grid strong,
.tracking-metrics strong { display: block; margin-top: 8px; color: #14213d; font-size: 19px; line-height: 1.4; }
.checkin-grid p:nth-child(2) strong { font-size: 16px; }

.tracking-panel-head > span { min-width: 64px; color: #2fb8aa; font-size: 26px; font-weight: 800; text-align: right; }
.tracking-detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 12px; }
.tracking-segment-card { padding: 14px; border-radius: 7px; background: #f8fbff; }
.tracking-heatmap { margin-top: 12px; padding: 14px; border-radius: 8px; background: #f8fbff; }
.video-heatmap-chart { width: 100%; height: 240px; margin-top: 10px; }

.exam-paper-sheet {
  color: #14213d;
}
.exam-paper-head { padding: 4px 0 20px; border-bottom: 1px solid #e8edf5; }
.exam-paper-head h3 { font-size: 21px; }
.exam-paper-head > strong { color: #2f8f86; font-size: 24px; }
.exam-review-summary { display: grid; min-width: 250px; justify-items: end; gap: 5px; text-align: right; }
.exam-review-summary > strong { color: #14213d; font-size: 21px; }
.exam-review-summary > em { color: #64748b; font-size: 12px; font-style: normal; line-height: 1.5; }
.ai-grading-bar { display: flex; min-height: 76px; align-items: center; justify-content: space-between; gap: 18px; margin: 18px 0 4px; padding: 14px 16px; border: 1px solid #b9e5df; border-radius: 8px; background: #f0fbf9; }
.ai-grading-bar > div { display: flex; min-width: 0; align-items: center; gap: 12px; }
.ai-grading-bar > div > :deep(.el-icon) { flex-shrink: 0; color: #2fb8aa; font-size: 28px; }
.ai-grading-bar > div > span { display: grid; gap: 5px; }
.ai-grading-bar > div strong { color: #14213d; font-size: 15px; }
.ai-grading-bar > div em { color: #64748b; font-size: 12px; font-style: normal; line-height: 1.5; }
.ai-grading-bar :deep(.el-button) { min-width: 124px; height: 40px; flex-shrink: 0; font-weight: 700; }
.homework-ai-bar { margin: 0; }
.exam-question { padding: 26px 0; border-bottom: 1px solid #edf1f7; }
.exam-question-head span { color: #52637a; font-size: 13px; font-weight: 700; }
.exam-question-head strong { color: #14213d; font-size: 14px; }
.exam-question > h4 { margin: 16px 0; color: #14213d; font-size: 17px; line-height: 1.7; }
.exam-options { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 14px; }
.exam-options > div { display: flex; min-height: 46px; align-items: center; gap: 8px; padding: 10px 13px; border: 1px solid #e2e8f0; border-radius: 7px; color: #42526e; }
.exam-options > div span { flex: 1; }
.exam-options > div em { padding: 2px 6px; border-radius: 4px; background: #f1f5f9; color: #64748b; font-size: 11px; font-style: normal; white-space: nowrap; }
.exam-options > div.reference-option { border-color: #74cfc3; background: #f0fbf9; }
.exam-options > div.student-selected:not(.reference-option) { border-color: #f2b36b; background: #fff8ed; }
.exam-options > div.student-selected.reference-option { box-shadow: 0 0 0 2px rgba(47, 184, 170, 0.13); }
.exam-answer-review { margin-top: 16px; padding: 14px 16px; border-radius: 7px; background: #f8fafc; }
.exam-answer-review p { display: flex; gap: 14px; margin: 6px 0; color: #42526e; line-height: 1.6; }
.exam-answer-review p > span { width: 66px; flex-shrink: 0; color: #94a3b8; }
.exam-answer-review p > strong { color: #16867c; }
.question-score-editor { display: flex; align-items: center; justify-content: flex-end; gap: 10px; margin-top: 16px; }
.question-score-editor > span { color: #52637a; font-size: 13px; font-weight: 700; }
.question-score-editor > em { color: #64748b; font-size: 13px; font-style: normal; }
.plain-score-input { width: 150px; }
.plain-score-input :deep(.el-input__wrapper) { min-height: 40px; border-radius: 5px; box-shadow: 0 0 0 1px #d8e2ee inset; }
.plain-score-input :deep(.el-input__inner) { text-align: center; }
.objective-review-row { display: grid; grid-template-columns: minmax(190px, 1fr) auto auto; align-items: center; gap: 16px; margin-top: 16px; padding: 14px 16px; border: 1px solid #e7edf5; border-radius: 7px; background: #fbfdff; }
.objective-review-row > div:first-child { display: grid; gap: 4px; }
.objective-review-row > div:first-child > span { color: #14213d; font-size: 13px; font-weight: 700; }
.objective-review-row > div:first-child > em { color: #64748b; font-size: 12px; font-style: normal; }
.objective-review-switch :deep(.el-radio-button__inner) { min-width: 66px; border-radius: 5px; box-shadow: none; font-weight: 700; }
.objective-review-switch :deep(.el-radio-button:first-child .el-radio-button__inner) { border: 1px solid #d8e2ee; }
.objective-review-switch :deep(.el-radio-button + .el-radio-button .el-radio-button__inner) { margin-left: 8px; border: 1px solid #d8e2ee; }
.objective-review-switch :deep(.el-radio-button.is-active:first-child .el-radio-button__inner) { border-color: #2fb8aa; background: #2fb8aa; color: #ffffff; }
.objective-review-switch :deep(.el-radio-button.is-active:last-child .el-radio-button__inner) { border-color: #e36a63; background: #e36a63; color: #ffffff; }
.objective-score-result { display: flex; min-width: 190px; align-items: center; justify-content: flex-end; gap: 9px; }
.objective-score-result > strong { padding: 5px 8px; border-radius: 5px; font-size: 12px; }
.objective-score-result > strong.is-correct { background: #e8f8f5; color: #16867c; }
.objective-score-result > strong.is-wrong { background: #fff0ef; color: #d8564f; }
.objective-score-result > b { min-width: 28px; color: #14213d; font-size: 18px; text-align: right; }
.objective-score-result > em { color: #64748b; font-size: 13px; font-style: normal; }
.ai-score-badge { padding: 5px 8px; border-radius: 5px; background: #f1edff; color: #7456c8; font-size: 12px; }
.ai-grading-reason { margin-top: 16px; padding: 14px 16px; border: 1px solid #b9e5df; border-radius: 7px; background: #f5fcfb; }
.ai-grading-reason > div { display: flex; align-items: center; gap: 8px; }
.ai-grading-reason > div :deep(.el-icon) { color: #2fb8aa; font-size: 18px; }
.ai-grading-reason > div strong { color: #16867c; font-size: 13px; }
.ai-grading-reason > div em { margin-left: auto; color: #8292a8; font-size: 11px; font-style: normal; }
.ai-grading-reason > p { margin: 10px 0 0; color: #42526e; font-size: 13px; line-height: 1.75; }
.question-score-editor.auto-score > strong { padding: 5px 8px; border-radius: 5px; font-size: 12px; }
.question-score-editor.auto-score > strong.is-correct { background: #e8f8f5; color: #16867c; }
.question-score-editor.auto-score > strong.is-wrong { background: #fff0ef; color: #d8564f; }
.question-score-editor.auto-score > b { min-width: 32px; color: #14213d; font-size: 18px; text-align: right; }
.exam-paper-footer { position: sticky; bottom: -22px; margin: 0 -22px -22px; padding: 16px 22px; border-top: 1px solid #e4ebf4; background: #ffffff; box-shadow: 0 -8px 22px rgba(36, 58, 95, 0.06); }
.exam-paper-footer > div { display: grid; gap: 4px; }
.exam-paper-footer span { color: #64748b; font-size: 12px; }
.exam-paper-footer strong { color: #14213d; font-size: 18px; }

.homework-submission-panel { display: grid; gap: 18px; }
.homework-prompt { padding-bottom: 18px; border-bottom: 1px solid #edf1f7; }
.homework-prompt > span { color: #2f8f86; font-size: 12px; font-weight: 700; }
.homework-prompt h3 { margin-top: 7px; font-size: 19px; }
.homework-prompt p { margin: 8px 0 0; color: #64748b; font-size: 13px; }
.homework-text-answer { padding: 16px; border-left: 3px solid #2fb8aa; background: #f8fbff; }
.homework-text-answer p { margin: 14px 0 0; color: #334155; line-height: 1.85; }
.attachment-preview { border: 1px solid #e3eaf3; border-radius: 8px; overflow: hidden; }
.attachment-preview-head { min-height: 58px; padding: 8px 10px 8px 16px; border-bottom: 1px solid #e8edf5; background: #f8fbff; }
.attachment-preview-head > span { justify-content: flex-start; min-width: 0; }
.attachment-preview-head :deep(.el-icon) { flex-shrink: 0; color: #2fb8aa; font-size: 20px; }
.attachment-preview-head strong { overflow: hidden; color: #334155; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
.document-content-preview { max-width: 760px; min-height: 360px; margin: 22px auto; padding: 34px 42px; border: 1px solid #e8edf5; background: #ffffff; box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06); box-sizing: border-box; }
.document-content-preview h4 { margin: 22px 0 10px; color: #14213d; font-size: 16px; }
.document-content-preview h4:first-child { margin-top: 0; }
.document-content-preview p { margin: 8px 0; color: #42526e; line-height: 1.9; }
.document-content-preview pre { overflow-x: auto; margin: 12px 0; padding: 14px; border-radius: 6px; background: #f5f7fa; color: #334155; font-family: Consolas, monospace; line-height: 1.7; white-space: pre-wrap; }
.attachment-download-link { display: inline-flex; width: 34px; height: 34px; align-items: center; justify-content: center; border: 1px solid #cfe7e4; border-radius: 50%; color: #2fb8aa; background: #ffffff; text-decoration: none; }
.attachment-download-link:hover { border-color: #2fb8aa; background: #effbf9; }
.attachment-media-preview { display: flex; justify-content: center; padding: 22px; background: #fbfdff; }
.attachment-media-preview img { max-width: min(760px, 100%); max-height: 520px; border: 1px solid #e8edf5; object-fit: contain; box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06); }
.attachment-pdf-preview { display: block; width: min(920px, calc(100% - 44px)); height: 560px; margin: 22px auto; border: 1px solid #e8edf5; background: #ffffff; }
.attachment-empty-preview { display: grid; min-height: 180px; place-items: center; align-content: center; gap: 8px; padding: 24px; color: #64748b; background: #fbfdff; text-align: center; }
.attachment-empty-preview strong { color: #14213d; font-size: 15px; }

.submission-list-empty,
.submission-empty { min-height: 320px; place-items: center; align-content: center; gap: 8px; padding: 28px; text-align: center; }
.submission-list-empty { display: grid; }
.submission-list-empty strong,
.submission-empty strong { color: #14213d; font-size: 16px; }
.submission-list-empty span,
.submission-empty span { color: #64748b; font-size: 13px; }

@media (max-width: 1100px) {
  .filter-form { grid-template-columns: repeat(2, minmax(180px, 1fr)); }
  .submission-master-detail { grid-template-columns: 290px minmax(0, 1fr); }
  .submission-summary-grid { grid-template-columns: 1fr; }
}

@media (max-width: 760px) {
  .submission-page { padding: 18px; }
  .submission-topbar { width: 100%; box-sizing: border-box; }
  .submission-topbar > div { display: grid; gap: 3px; }
  .submission-topbar em { overflow: hidden; text-overflow: ellipsis; }
  .filter-form,
  .submission-master-detail,
  .record-metric-grid,
  .tracking-metrics,
  .tracking-detail-grid,
  .exam-options { grid-template-columns: 1fr; }
  .submission-master-detail { height: auto; min-height: 0; overflow: visible; }
  .submission-student-list { max-height: 280px; }
  .submission-content-panel { overflow: visible; }
  .filter-actions,
  .record-panel-head,
  .tracking-panel-head,
  .exam-paper-head,
  .ai-grading-bar,
  .exam-paper-footer,
  .submission-score-section,
  .submission-score-control,
  .submission-progress-detail { align-items: stretch; flex-direction: column; }
  .filter-actions :deep(.el-button) { width: 100%; }
  .ai-grading-bar > div { align-items: flex-start; }
  .ai-grading-bar :deep(.el-button) { width: 100%; }
  .exam-review-summary { min-width: 0; justify-items: start; text-align: left; }
  .objective-review-row { grid-template-columns: 1fr; }
  .objective-score-result { min-width: 0; justify-content: flex-start; }
}
</style>
