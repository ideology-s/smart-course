<script setup lang="ts">
import GradingDialogue from '../../components/teacher/GradingDialogue.vue'
import ReviewBatch from '../../components/teacher/ReviewBatch.vue'
import ReviewTools from '../../components/teacher/ReviewTools.vue'
import ReportReview from '../../components/teacher/ReportReview.vue'
import {read,send,path,type Desk,type ExamAdvice} from '../../api/grading'
import QuestionStem from '../../components/shared/QuestionStem.vue'
import { computed, inject, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'
import { teaching } from '../../stores/teaching'
import { ArrowLeft, MagicStick, Refresh, Search } from '@element-plus/icons-vue'
import type { TeachingClass } from '../../api/classes'
import { getTeachingRoster, type TeacherStudent } from '../../api/teacherStudents'
import { getTaskDetail, gradeMissingSubmission, gradeSubmission, listTaskSubmissions, type LearningTask, type TaskSubmission } from '../../api/tasks'
import { gradeExamAttempt, getExamAttemptsByTask, getExamPaperByTask, type ExamAttempt, type ExamPaperDetail, type ExamQuestion as ApiExamQuestion } from '../../api/exams'

type TaskType = 'reading' | 'video' | 'checkin' | 'exam' | 'homework'
type SubmissionStatus = 'submitted' | 'late' | 'missing'
type QuestionType = 'single' | 'multiple' | 'fill' | 'judge' | 'short' | 'coding'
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
  saveRevision?: number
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
  homeworkText: string
  attachmentName: string
  attachmentUrl: string
  attachmentContent: string[]
  examQuestions: ExamQuestion[]
  reviewStatus: ReviewStatus
  aiReviewed: boolean
  teacherComment?: string
  homeworkAiReason?: string
  suggestedScore?: number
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
  comment?: string
  objectiveResult?: ObjectiveResult
  gradingSource?: GradingSource
  advice?: ExamAdvice
  aiReason?: string
  suggestedScore?: number
}

interface ExamAnswerRecord {
  questionId: number
  answer: string
  score?: number
  maxScore?: number
  correct?: boolean
  objective?: boolean
  comment?: string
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
  coding: '编程题',
}

const userStore = useUserStore()

const loading = ref(false)
const taskContext = ref<TaskContext | null>(null)
const taskPaper = ref<ExamPaperDetail | null>(null)
const submissions = ref<StudentSubmission[]>([])
const searchKeyword = ref('')
const selectedStatus = ref<string>('全部')
const selectedSubmission = ref<StudentSubmission | null>(null)
const aiExamGradingLoading = ref(false)
const examDesk=ref<Desk>()
const shareExam=ref(false)
const deskKey=ref(0)
function pickWork(id:number){
  const next=submissions.value.find(s=>(task.value.type==='exam'?s.attemptId:s.submissionId)===id)
  if(next){
    searchKeyword.value=''
    selectedStatus.value='全部'
    selectedSubmission.value=next
    deskKey.value++
    if(task.value.type==='exam')void loadSuggestion()
  }
}
function move(delta:number){
  const list=filteredSubmissions.value
  const i=list.findIndex(s=>s.id===selectedSubmission.value?.id)
  selectedSubmission.value=list[(i+delta+list.length)%list.length]??null
}
function savedReport(score:number,comment:string){
  if(selectedSubmission.value)Object.assign(selectedSubmission.value,{score,teacherComment:comment,reviewStatus:'graded'})
}

const task = computed(() => taskContext.value!)
const parseTaskTime = (value?: string | null) => {
  if (!value) return Number.NaN
  return new Date(value.replace(' ', 'T')).getTime()
}
const getTaskPhase = (currentTask: Pick<TaskContext, 'statusCode' | 'startAt' | 'deadlineAt'>): TaskPhase => {
  if (currentTask.statusCode === 'GRADED') return 'published'
  if (currentTask.statusCode === 'READY_TO_PUBLISH') return 'ready'
  const now = Date.now()
  const start = parseTaskTime(currentTask.startAt)
  const deadline = parseTaskTime(currentTask.deadlineAt)
  if (Number.isFinite(start) && now < start) return 'pending'
  if (Number.isFinite(deadline) && now > deadline) return 'grading'
  return 'active'
}
const taskPhase = computed(() => taskContext.value ? getTaskPhase(taskContext.value) : 'pending')
const deriveTaskStatusLabel = (apiTask: LearningTask) => {
  const phase = getTaskPhase({ statusCode: apiTask.status, startAt: apiTask.startAt, deadlineAt: apiTask.deadlineAt })
  if (phase === 'pending') return '待进行'
  if (phase === 'active') return '进行中'
  if (phase === 'grading') return '待批改'
  if (phase === 'ready') return '待发布'
  return '已完成'
}
const canGrade = computed(() => (['exam','homework'].includes(taskContext.value?.type??'') && taskPhase.value === 'active') || taskPhase.value === 'grading' || taskPhase.value === 'ready')
const isCompletionTask = computed(() => taskContext.value?.gradingMode === 'completion')
const canEditSelectedScore = computed(() => {
  const submission = selectedSubmission.value
  if (!submission || taskPhase.value === 'published') return false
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
  if (taskPhase.value === 'pending' || (taskPhase.value === 'active' && taskContext.value?.type !== 'exam')) {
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
  if (taskPhase.value === 'pending' || (taskPhase.value === 'active' && taskContext.value?.type !== 'exam')) {
    return student.status === 'missing'
      ? { label: '未提交', className: 'is-missing', value: 'missing' }
      : { label: '已提交', className: student.status === 'late' ? 'is-late' : 'is-submitted', value: 'submitted' }
  }
  if (student.status === 'missing' && student.reviewStatus !== 'graded') return { label: '未提交', className: 'is-missing', value: 'missing' }
  if (student.reviewStatus === 'graded') return { label: '已批改', className: 'is-submitted', value: 'graded' }
  return { label: '待批改', className: 'is-late', value: 'ungraded' }
}
const shouldShowDirectoryScore = (student: StudentSubmission) => student.reviewStatus === 'graded' && student.score != null

const filteredSubmissions = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()
  return submissions.value.filter((student) => {
    const matchesKeyword = !keyword || [student.name, student.studentNo].some((value) => value.toLowerCase().includes(keyword))
    const matchesStatus = selectedStatus.value === '全部' || getDirectoryStatus(student).value === selectedStatus.value
    return matchesKeyword && matchesStatus
  })
})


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
  CODING: 'coding',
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
  return Array.isArray(raw) ? raw.map((item, index) => {
    const key = String.fromCharCode(65 + index)
    const value = typeof item === 'string' ? item : String((item as {text?:string})?.text ?? '')
    return key + '. ' + value.replace(new RegExp('^' + key + '[.、．)）]\\s*'),'')
  }) : []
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
  return apiBase ? `${apiBase.replace(/\/$/, '')}${normalizedUrl}` : normalizedUrl
}

const isObjectiveQuestion = (type: QuestionType) => type !== 'short' && type !== 'coding'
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

function displayAnswer(type: QuestionType, value: string) {
  if (!value) return '未作答'
  if (type !== 'fill') return value
  const entries = parseJson<unknown>(value, null)
  if (!Array.isArray(entries)) return value
  return entries.map((blank,i) => '第 ' + (i+1) + ' 空　' + (Array.isArray(blank)
    ? blank.join(' 或 ') : String(blank || '未作答'))).join('\n')
}

const answerMapFromAttempt = (attempt: ExamAttempt) => {
  const answers = parseJson<ExamAnswerRecord[]>(attempt.answerJson, [])
  return new Map(answers.map((item) => [Number(item.questionId), {
    questionId: Number(item.questionId),
    comment: item.comment,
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
    const referenceAnswer = parseAnswer(question.answerJson)
    const answerRecord = answers.get(question.id)
    const studentAnswer = answerRecord?.answer || ''
    const maxScore = Number(question.questionScore || question.score || 0)
    const objective = isObjectiveQuestion(type)
    const correct = answerRecord?.correct
    return {
      id: question.id,
      type,
      stem: question.stem,
      options: parseOptions(question.optionsJson),
      referenceAnswer,
      studentAnswer,
      analysis: question.analysis || '暂无解析',
      maxScore,
      score: answerRecord?.score,
      comment: answerRecord?.comment,
      objectiveResult: objective && correct != null ? (correct ? 'correct' : 'incorrect') : undefined,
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
    teacherComment: item.teacherComment || '',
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
    readDurationSeconds: Number(parseJson<Record<string, unknown>>(item.submitText, {})?.readDurationSeconds) || 0,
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
  const totalScore = attempt.totalScore == null ? undefined : Number(attempt.totalScore)
  return {
    id: attempt.studentId,
    attemptId: attempt.id,
    saveRevision: attempt.saveRevision,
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
  homeworkText: '',
  attachmentName: '',
  attachmentUrl: '',
  attachmentContent: [],
  examQuestions: [],
  reviewStatus: 'ungraded',
  aiReviewed: false,
})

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
    course: teaching.course?.courseName ?? '',
    className: cls ? [cls.className, cls.semester].join(' · ') : '',
    related: type === 'exam' ? (paper?.paperTitle || '未关联试卷') : '',
    requirement: apiTask.description?.replace(/<!--TASK_META:.*?-->/, '').trim() || '',
    submitMethod: apiTask.submitMethod || (type === 'exam' ? '学生答题后教师批改' : ''),
    gradingMode: type === 'exam' || type === 'homework' ? 'manual' : 'completion',
    maxScore: Number(apiTask.totalScore || paper?.totalScore || 0),
    completed,
    total,
    overdue: 0,
    scoreSetting: apiTask.scoreComponent ? `${apiTask.scoreComponent} · 满分 ${Number(apiTask.totalScore)} 分` : '不计入总评',
    taskStatus: deriveTaskStatusLabel(apiTask),
    statusCode: apiTask.status || 'PUBLISHED',
    startAt: apiTask.startAt,
    deadlineAt: apiTask.deadlineAt,
  }
}

const loadTaskPage = async () => {
  const taskId = Number(route.params.taskId)
  taskContext.value = null
  selectedSubmission.value = null
  submissions.value = []
  if (!taskId) return
  loading.value = true
  try {
    const taskRes = await getTaskDetail(taskId)
    const apiTask = taskRes.data
    const cls = teaching.classes.find(c => c.id === apiTask.classId)
    if (!cls) {
      showTeacherToast?.('该任务不在可管理的教学班范围内')
      return
    }
    const [paperResult, attemptResult, submissionResult, classStudents] = await Promise.all([
      apiTask.taskType === 'EXAM' ? getExamPaperByTask(taskId) : null,
      apiTask.taskType === 'EXAM' ? getExamAttemptsByTask(taskId) : null,
      listTaskSubmissions(taskId),
      getTeachingRoster({ classId: cls.id }),
    ])
    if (taskId !== Number(route.params.taskId)) return
    const paper = paperResult?.data ?? null
    const attempts = (attemptResult?.data ?? []).filter(a => a.submittedAt)
    const taskSubmissions = submissionResult.data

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
    selectedSubmission.value = submissions.value.find(s => s.id === Number(route.query.studentId))
      ?? submissions.value.find(s => s.reviewStatus === 'ungraded' && s.status !== 'missing'
        && (s.attemptId || (nextTask.type === 'homework' && canGrade.value && s.submissionId)))
      ?? submissions.value[0] ?? null
  } catch {
    if (taskId !== Number(route.params.taskId)) return
    taskContext.value = null
    submissions.value = []
    selectedSubmission.value = null
    showTeacherToast?.('任务详情加载失败，请稍后重试')
  } finally {
    if (taskId === Number(route.params.taskId)) loading.value = false
  }
}

const formatDuration = (seconds: number) => {
  const minutes = Math.floor(seconds / 60)
  const restSeconds = seconds % 60
  return minutes ? `${minutes} 分 ${restSeconds} 秒` : `${restSeconds} 秒`
}
const sumMarks = (questions:ExamQuestion[],field:'score'|'maxScore'='score') =>
  questions.reduce((total,q)=>total+Math.round((q[field]??0)*100),0)/100
const getExamTotalScore = (submission: StudentSubmission) => sumMarks(submission.examQuestions)
const getExamMaxScore = (submission: StudentSubmission) => sumMarks(submission.examQuestions,'maxScore') || task.value.maxScore
const getObjectiveScore = (submission: StudentSubmission) => sumMarks(submission.examQuestions.filter(q=>isObjectiveQuestion(q.type)))
const getPendingSubjectiveCount = (submission: StudentSubmission) => submission.examQuestions.filter((question) => !isObjectiveQuestion(question.type) && question.score === undefined).length
const updateExamTotalScore = (submission: StudentSubmission) => {
  submission.score = getExamTotalScore(submission)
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
const suggestionNotice = ref('')
const examNote=ref('')
const generatingExam=ref(false)
const subjectiveOnly=ref(true)
const examPaper=ref<HTMLElement>()
const examDialogue=ref<HTMLElement>()
const subjective=computed(()=>selectedSubmission.value?.examQuestions.filter(q=>!isObjectiveQuestion(q.type))??[])
const examLocked=computed(()=>selectedSubmission.value?.reviewStatus==='graded'||examDesk.value?.state==='CONFIRMED'||!!examDesk.value?.confirmed)
const examEditable=computed(()=>canGrade.value&&examDesk.value?.state!=='PUBLISHED')
const examReason=computed(()=>{
  if(!examEditable.value)return examDesk.value?.state==='PUBLISHED'?'成绩已发布，当前答卷仅供查看。':'当前答卷仅供查看。'
  if(examLocked.value)return '评分已确认，发布前仍可手动修改。'
  if(!examDesk.value?.rubric.enabled)return '智能批改已关闭，可在评分标准中开启。'
  if(['GENERATING','PARSING'].includes(examDesk.value.state))return '正在批改这份答卷，请稍后刷新。'
  if(subjective.value.every(q=>!q.studentAnswer.trim())&&examDesk.value.suggestion.suggestionId)
    return '主观题均未作答，已按空答规则建议 0 分，未调用 AI。'
  return examDesk.value.warning||''
})
function showQuestions(onlySubjective:boolean){
  subjectiveOnly.value=onlySubjective
  if(examPaper.value)examPaper.value.scrollTop=0
}
async function showBasis(){
  showQuestions(true)
  await nextTick()
  examPaper.value?.querySelector('.ai-grading-reason')?.scrollIntoView({block:'nearest'})
}
let adviceVersion = 0

async function loadSuggestion(action:'read'|'generate'|'reject'='read'){
  const sub=selectedSubmission.value
  if(!sub?.attemptId||taskContext.value?.type!=='exam'||!subjective.value.length)return
  const current=examDesk.value
  const teacherNote=examNote.value.trim()
  if(action!=='read'&&(!current||aiExamGradingLoading.value||savingExam.value||!examEditable.value||examLocked.value))return
  if(action==='generate'&&(examReason.value||(current?.suggestion.suggestionId&&!teacherNote)))return
  const version=++adviceVersion
  const route=path(task.value.id,sub.attemptId)
  aiExamGradingLoading.value=true
  generatingExam.value=action==='generate'
  suggestionNotice.value=''
  try{
    const identity={revision:current?.revision,suggestionId:current?.suggestion.suggestionId}
    if(action==='reject')await send(route+'/rejected',{...identity,share:false})
    if(action==='generate')await send(route+'/generate?force='+!!identity.suggestionId,{...identity,teacherNote})
    if(version!==adviceVersion)return
    const desk=await read<Desk>(route)
    if(version!==adviceVersion)return
    examDesk.value=desk
    if(action==='generate'){
      examNote.value=''
      if(examDialogue.value)examDialogue.value.scrollTop=0
    }
    shareExam.value=desk.confirmed?.share??false
    sub.aiReviewed=!!desk.suggestion.suggestionId
    for(const q of sub.examQuestions){
      const a=desk.suggestion.questions?.find(x=>x.questionId===q.id)
      q.advice=a
      q.suggestedScore=a?.score
      q.aiReason=a?[a.comment,a.analysis].join(' '):undefined
    }
  }catch(error){if(version===adviceVersion)suggestionNotice.value=getErrorMessage(error,'未读取到建议，可继续人工评分。')}
  finally{if(version===adviceVersion){aiExamGradingLoading.value=false;generatingExam.value=false}}
}
watch([selectedSubmission,canGrade],()=>{
  adviceVersion++
  examDesk.value=undefined
  shareExam.value=false
  suggestionNotice.value=''
  aiExamGradingLoading.value=false
  generatingExam.value=false
  examNote.value=''
  showQuestions(true)
  if(examDialogue.value)examDialogue.value.scrollTop=0
  void loadSuggestion()
})
function adoptExam(score:boolean,comment:boolean,question?:ExamQuestion) {
  const submission = selectedSubmission.value
  if (!examEditable.value || !submission || savingExam.value || aiExamGradingLoading.value) return
  for(const q of question?[question]:subjective.value){
    if(!q.advice)continue
    if(score){q.score=q.advice.score;q.gradingSource='ai'}
    if(comment)q.comment=q.advice.comment
  }
  if(score)updateExamTotalScore(submission)
}

watch(() => route.params.taskId, () => {
  void loadTaskPage()
})

watch(filteredSubmissions, (students) => {
  if (!students.some((student) => student.id === selectedSubmission.value?.id)) selectedSubmission.value = students[0] ?? null
})

onMounted(loadTaskPage)

const goBack = () => route.query.fromGrades ? router.back() : router.push('/teacher/tasks')
const handleSearch = () => showTeacherToast?.('学生提交筛选已更新')
const handleReset = () => {
  searchKeyword.value = ''
  selectedStatus.value = '全部'
  showTeacherToast?.('筛选条件已重置')
}
const savingExam = ref(false)
const saveExam = async (finish: boolean) => {
  const submission = selectedSubmission.value
  if (!examEditable.value || !submission?.attemptId || savingExam.value || aiExamGradingLoading.value) return
  if (finish && getPendingSubjectiveCount(submission)) {
    showTeacherToast?.('请先完成所有主观题评分，或暂存评分后继续')
    return
  }
  savingExam.value = true
  try {
    if(finish&&examDesk.value){
      await send(path(task.value.id,submission.attemptId)+'/confirmed',{
        revision:examDesk.value.revision,suggestionId:examDesk.value.suggestion.suggestionId,
        examRevision:submission.saveRevision,share:shareExam.value,
        answers:submission.examQuestions.filter(q=>!isObjectiveQuestion(q.type)).map(q=>({questionId:q.id,score:q.score,comment:q.comment})),
      })
      showTeacherToast?.('已完成批改，返回任务中心发布成绩')
      await loadTaskPage()
      selectedSubmission.value=submissions.value.find(s=>s.id===submission.id)??selectedSubmission.value
      return
    }
    const { data } = await gradeExamAttempt(submission.attemptId, {
      finish, revision: submission.saveRevision,
      answers: submission.examQuestions.filter(q => !isObjectiveQuestion(q.type)).map(q => ({
        questionId:q.id, score:q.score, comment:q.comment,
      })),
    })
    submission.saveRevision = data.saveRevision
    submission.score = data.totalScore == null ? undefined : Number(data.totalScore)
    submission.reviewStatus = data.status === 'GRADED' ? 'graded' : 'ungraded'
    if(selectedSubmission.value===submission)await loadSuggestion()
    showTeacherToast?.(finish ? '已完成批改，返回任务中心发布成绩' : '评分已暂存')
  } catch (e) { showTeacherToast?.(getErrorMessage(e,'评分保存失败，请重试')) }
  finally { savingExam.value = false }
}
const savingSubmission = ref(false)
const saveSubmissionScore = async () => {
  const submission = selectedSubmission.value
  const gradedBy = userStore.state.user?.id
  if (!submission || !gradedBy || !taskContext.value || savingSubmission.value || task.value.type === 'exam') return
  if (!canEditSelectedScore.value) return showTeacherToast?.('当前任务暂不能修改成绩')
  const score = submission.score
  if (score == null || !Number.isFinite(score) || score < 0 || score > task.value.maxScore)
    return showTeacherToast?.('请填写有效的任务得分')
  if (!submission.submissionId && submission.status !== 'missing') return showTeacherToast?.('未找到有效提交记录，请刷新')
  savingSubmission.value = true
  try {
    const { data } = submission.submissionId
      ? await gradeSubmission(submission.submissionId, { score, gradedBy, teacherComment: submission.teacherComment })
      : await gradeMissingSubmission(task.value.id, { studentId: submission.id, score, gradedBy })
    submission.submissionId = data.id
    submission.score = data.score
    submission.teacherComment = data.teacherComment
    submission.reviewStatus = 'graded'
    showTeacherToast?.('成绩已保存')
  } catch (error) { showTeacherToast?.(getErrorMessage(error,'成绩保存失败，请重试')) }
  finally { savingSubmission.value = false }
}
</script>

<template>
  <div v-if="taskContext" class="submission-page">
    <div class="submission-topbar">
      <el-button text :icon="ArrowLeft" @click="goBack">{{ route.query.fromGrades ? '返回成绩管理' : '返回任务中心' }}</el-button>
      <span></span>
      <div><strong>{{ task.title }}</strong><em>{{ typeLabels[task.type] }} · {{ task.taskStatus }}</em></div>
      <ReviewBatch v-if="['homework','exam'].includes(task.type)" :key="task.id" :tid="task.id" :editable="canGrade" @pick="pickWork"/>
    </div>

    <el-card class="filter-card"  shadow="never">
      <el-form class="filter-form" label-position="left">
        <el-form-item>
          <el-input v-model="searchKeyword" aria-label="学生姓名或学号" placeholder="搜索姓名 / 学号" :prefix-icon="Search" clearable @keyup.enter="handleSearch" />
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

    <section class="submission-master-detail" :class="{'report-layout':task.type==='homework'||task.type==='exam'}">
      <aside class="submission-student-panel">
        <div class="submission-list-head">
          <div>
            <h2>学生目录</h2>
            <span>{{ task.className }}</span>
            <div v-if="task.type === 'exam'" class="exam-counts">
              <strong>已交 {{ task.completed }} 人</strong> · 未交 {{ Math.max(0,task.total-task.completed) }} 人
            </div>
          </div>
          <strong>{{ filteredSubmissions.length }} 名</strong>
        </div>
        <div v-if="filteredSubmissions.length" class="submission-student-list">
          <button v-for="student in filteredSubmissions" :key="student.id" type="button" class="submission-student-item" :class="{ active: selectedSubmission?.id === student.id }" @click="selectedSubmission = student">
            <span class="submission-student-main"><strong>{{ student.name }}</strong><em :title="student.className">{{ student.studentNo }}</em></span>
            <span class="submission-student-side"><strong v-if="shouldShowDirectoryScore(student)" class="directory-score">{{ student.score ?? 0 }} 分</strong><span class="submission-status" :class="getDirectoryStatus(student).className">{{ getDirectoryStatus(student).label }}</span></span>
          </button>
        </div>
        <div v-else class="submission-list-empty"><strong>暂无符合条件的学生</strong></div>
      </aside>

      <section v-if="selectedSubmission" class="submission-content-panel">
        <header class="submission-profile-head">
          <div class="submission-name"><h2>{{ selectedSubmission.name }}</h2><p>{{ selectedSubmission.studentNo }}</p></div>
          <div class="profile-status-group">
            <el-button-group v-if="filteredSubmissions.length>1"><el-button size="small" @click="move(-1)">上一份</el-button><el-button size="small" @click="move(1)">下一份</el-button></el-button-group>
            <span class="submission-status large" :class="getDirectoryStatus(selectedSubmission).className">{{ getDirectoryStatus(selectedSubmission).label }}</span>
            <span v-if="task.gradingMode === 'manual' && canGrade && getDirectoryStatus(selectedSubmission).value === 'submitted'" class="review-status" :class="selectedSubmission.reviewStatus === 'graded' ? 'is-graded' : 'is-ungraded'">{{ selectedSubmission.reviewStatus === 'graded' ? '已批改' : '待批改' }}</span>
          </div>
        </header>

        <div v-if="taskPhase === 'pending'" class="completion-empty"><strong>任务还未开始</strong><span>当前只能查看发布范围内的学生名单</span></div>
        <div v-else-if="selectedSubmission.status === 'missing'" class="completion-empty"><strong>该学生尚未提交任务</strong><span>{{ task.type === 'exam' ? '发布成绩前请确认缺考处理方式' : canGrade ? (task.gradingMode === 'completion' ? '可按未完成处理或录入分数。' : '截止后可按缺交录入 0 分或调整分数') : '任务进行中，暂无可展示的提交记录' }}</span></div>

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
            <div class="record-panel-head"><h3>文档阅读记录</h3></div>
            <div class="record-metric-grid">
              <p><span>记录时长</span><strong>{{ selectedSubmission.readDurationSeconds ? formatDuration(selectedSubmission.readDurationSeconds) : '暂无时长记录' }}</strong></p>
              <p><span>提交时间</span><strong>{{ selectedSubmission.submittedAt }}</strong></p>
            </div>
          </section>
        </template>

        <template v-else-if="task.type === 'video'">
          <section class="completion-record-panel">
            <h3>视频学习记录</h3>
            <p>提交时间 {{ selectedSubmission.submittedAt }}</p>
            <el-button plain @click="router.push({path:'/teacher/video-study',query:{taskId:route.params.taskId}})">查看本任务视频学习情况</el-button>
          </section>
        </template>

        <template v-else-if="task.type === 'exam'">
          <div class="exam-work" :class="{'has-subjective':subjective.length}">
          <article ref="examPaper" class="exam-paper-sheet">
            <header class="exam-paper-head">
              <div><h3>{{task.related}}</h3>
                <p>客观题 {{getObjectiveScore(selectedSubmission)}} 分 · 全卷满分 {{getExamMaxScore(selectedSubmission)}} 分</p>
              </div>
              <nav v-if="subjective.length && subjective.length!==selectedSubmission.examQuestions.length" aria-label="试题范围">
                <button :aria-pressed="subjectiveOnly" @click="showQuestions(true)">主观题 {{subjective.length}}</button>
                <button :aria-pressed="!subjectiveOnly" @click="showQuestions(false)">全部 {{selectedSubmission.examQuestions.length}}</button>
              </nav>
              <strong v-else-if="!subjective.length">总分 {{getExamTotalScore(selectedSubmission)}}</strong>
            </header>
            <section v-for="(question, index) in selectedSubmission.examQuestions" :key="question.id"
              v-show="!subjectiveOnly||!subjective.length||!isObjectiveQuestion(question.type)" class="exam-question">
              <div class="exam-question-head"><span>第 {{ index + 1 }} 题 · {{ questionTypeLabels[question.type] }}</span><strong>{{ question.maxScore }} 分</strong></div>
              <QuestionStem :stem="question.stem" />
              <div v-if="question.options.length" class="exam-options">
                <div v-for="option in question.options" :key="option" :class="{ 'student-selected': isStudentOption(question, option), 'reference-option': isReferenceOption(question, option) }"><span>{{ option }}</span><em v-if="isStudentOption(question, option)">学生选择</em><em v-if="isReferenceOption(question, option)">正确答案</em></div>
              </div>
              <div class="exam-answer-review">
                <p><span>学生答案</span><strong>{{ displayAnswer(question.type, question.studentAnswer) }}</strong></p>
                <p><span>参考答案</span><strong>{{ displayAnswer(question.type, question.referenceAnswer) }}</strong></p>
                <p><span>{{isObjectiveQuestion(question.type)?'答案解析':'评分要点'}}</span><span>{{ question.analysis }}</span></p>
              </div>
              <div v-if="isObjectiveQuestion(question.type)" class="objective-review-row">
                <div>系统自动判定</div>
                <div class="objective-score-result"><strong :class="question.objectiveResult === 'correct' ? 'is-correct' : 'is-wrong'">{{ question.objectiveResult === 'correct' ? '回答正确' : '回答错误' }}</strong><b>{{ question.score ?? 0 }}</b><em>/ {{ question.maxScore }} 分</em></div>
              </div>
              <template v-else>
                <div v-if="question.aiReason" class="ai-grading-reason"><div><el-icon><MagicStick /></el-icon><strong>建议分 {{ question.suggestedScore }}</strong><el-button v-if="examEditable" :disabled="savingExam||aiExamGradingLoading" size="small" plain @click="adoptExam(true,false,question)">采用建议分</el-button></div><p>{{ question.aiReason }}</p></div>
                <article v-if="question.advice" class="point-review">
                  <b>{{question.advice.basis}}</b>
                  <p v-for="a in question.advice.gradingPoints" :key="a.name"><b>{{a.name}}　{{a.score}} / {{a.maxScore}}</b>　{{a.reason}}　{{a.issue==='无'?'':a.issue}}<br><span v-if="a.evidence">作答依据　“{{a.evidence}}”</span></p>
                  <p v-for="s in [...question.advice.missingPoints,...question.advice.improvements,...question.advice.reviewFlags]" :key="s">{{s}}</p>
                  <el-button v-if="examEditable" :disabled="savingExam||aiExamGradingLoading" link type="primary" @click="adoptExam(false,true,question)">仅采用评语</el-button>
                </article>
                <el-input v-model="question.comment" type="textarea" :rows="2" :maxlength="1000" :disabled="!examEditable || savingExam" :placeholder="examEditable?'给学生的评语（选填）':'暂无评语'" />
                <div class="question-score-editor"><span>教师评分</span><strong v-if="question.gradingSource === 'ai'" class="ai-score-badge">AI建议</strong><el-input class="plain-score-input" :model-value="question.score === undefined ? '' : String(question.score)" inputmode="decimal" maxlength="7" :disabled="!examEditable || savingExam" placeholder="待评分" @input="handleSubjectiveScore(question, String($event), selectedSubmission)" /><em>/ {{ question.maxScore }} 分</em></div>
              </template>
            </section>
          </article>
          <aside class="exam-review" v-if="subjective.length" aria-label="主观题评分">
            <header class="exam-tools">
              <b>{{subjective.every(q=>q.type==='short')?'简答题':'主观题'}}智能批改</b>
              <ReviewTools v-if="examDesk && selectedSubmission.attemptId && !generatingExam" :desk="examDesk"
                :tid="task.id" :id="selectedSubmission.attemptId" :questions="subjective" @refresh="loadSuggestion()"/>
            </header>
            <div class="exam-scores" aria-live="polite">
              <div>AI 建议分<strong>{{examDesk?.suggestion.score??'—'}} <small>/ {{sumMarks(subjective,'maxScore')}}</small></strong></div>
              <div>教师主观题评分<strong>{{getPendingSubjectiveCount(selectedSubmission)?'—':sumMarks(subjective)}} <small>/ {{sumMarks(subjective,'maxScore')}}</small></strong></div>
            </div>
            <div ref="examDialogue" class="exam-discussion">
              <p v-if="suggestionNotice" role="alert">{{suggestionNotice}} <el-button link type="primary" :disabled="aiExamGradingLoading" @click="loadSuggestion()">重新读取</el-button></p>
              <p v-else-if="!examDesk && aiExamGradingLoading" role="status">正在读取评分记录…</p>
              <GradingDialogue v-if="examDesk" v-model="examNote" exam :desk="examDesk" :max="sumMarks(subjective,'maxScore')"
                :reason="examReason" :editable="examEditable" :busy="aiExamGradingLoading||savingExam" :generating="generatingExam"
                @generate="loadSuggestion('generate')" @adopt="adoptExam" @basis="showBasis"/>
              <div v-if="examDesk?.suggestion.suggestionId && examEditable" class="exam-sharing">
                <el-checkbox v-model="shareExam" :disabled="savingExam||aiExamGradingLoading">公开与确认分一致的得分点分值</el-checkbox>
                <el-button v-if="!examLocked" :disabled="savingExam||aiExamGradingLoading" link @click="loadSuggestion('reject')">拒绝建议</el-button>
              </div>
            </div>
            <footer class="exam-paper-footer">
              <div>
                <span v-if="getPendingSubjectiveCount(selectedSubmission)">待评 {{getPendingSubjectiveCount(selectedSubmission)}} 题</span>
                <strong v-else>全卷 {{getExamTotalScore(selectedSubmission)}} / {{getExamMaxScore(selectedSubmission)}}</strong>
              </div>
              <template v-if="examEditable">
                <el-button v-if="!examLocked" :disabled="savingExam||aiExamGradingLoading" @click="saveExam(false)">暂存</el-button>
                <el-button type="primary" :disabled="aiExamGradingLoading" :loading="savingExam" @click="saveExam(true)">{{examLocked?'保存修改':'确认评分'}}</el-button>
              </template>
            </footer>
          </aside>
          </div>
        </template>

        <ReportReview v-else-if="selectedSubmission.submissionId" :key="task.id+'-'+selectedSubmission.submissionId+'-'+deskKey"
          :tid="task.id" :id="selectedSubmission.submissionId" :editable="canGrade"
          :max="task.maxScore" :requirement="task.requirement" :url="resolveAttachmentUrl(selectedSubmission.attachmentUrl)"
          :filename="selectedSubmission.attachmentName" :text="selectedSubmission.homeworkText"
          :initial-score="selectedSubmission.score" :initial-comment="selectedSubmission.teacherComment" @saved="savedReport"/>

        <section v-if="task.type !== 'homework' && task.type !== 'exam' && selectedSubmission.submissionId && (canEditSelectedScore || selectedSubmission.teacherComment)" class="comment-field">
          <label>教师评语</label>
          <el-input v-if="canEditSelectedScore" v-model="selectedSubmission.teacherComment" type="textarea" :rows="3" maxlength="1000" show-word-limit :disabled="savingSubmission" placeholder="填写评语，保存后随成绩发布给学生" />
          <p v-else>{{ selectedSubmission.teacherComment }}</p>
        </section>
        <section v-if="canEditSelectedScore && (task.type !== 'homework'||selectedSubmission.status==='missing') && task.type !== 'exam' && (task.gradingMode === 'completion' || selectedSubmission.status !== 'missing' || task.gradingMode === 'manual')" class="submission-score-section">
          <div><h3>任务得分</h3><span>{{ task.scoreSetting }}</span></div>
          <div class="submission-score-control"><el-input class="plain-score-input" :model-value="selectedSubmission.score === undefined ? '' : String(selectedSubmission.score)" inputmode="decimal" maxlength="7" :placeholder="task.gradingMode === 'manual' ? '待评分' : ''" @input="handleTaskScore(String($event), selectedSubmission)" /><span>/ {{ task.maxScore }} 分</span><el-button type="primary" :loading="savingSubmission" @click="saveSubmissionScore">{{ task.gradingMode === 'manual' ? (selectedSubmission.reviewStatus === 'graded' ? '保存修改' : '完成批改') : '保存成绩' }}</el-button></div>
        </section>
      </section>
      <section v-else class="submission-content-panel submission-empty"><strong>暂无学生提交</strong><span>当前筛选条件下没有可展示的记录</span></section>
    </section>
  </div>
  <section v-else v-loading="loading" class="submission-empty">
    <el-empty v-if="!loading" description="任务不可用或不在当前教学班范围内">
      <el-button @click="goBack">{{ route.query.fromGrades ? '返回成绩管理' : '返回任务中心' }}</el-button>
      <el-button type="primary" @click="loadTaskPage">重新加载</el-button>
    </el-empty>
  </section>
</template>

<style scoped>
.point-review{margin-bottom:12px;padding:12px;border-left:3px solid #38877f;background:#f6faf9;line-height:1.7;color:#2c4657}
.point-review span{color:#176761}

.submission-content-panel{min-width:0;grid-template-columns:minmax(0,1fr)}
.comment-field{display:grid;gap:10px;padding:16px 20px;line-height:1.6;background:#fff}
.comment-field p{white-space:pre-wrap;margin:0}

.exam-answer-review p > strong, .exam-answer-review p > span:last-child { white-space:pre-wrap; overflow-wrap:anywhere; }
.submission-page {
  height: 100%;
  display: flex;
  flex-direction: column;
  padding: 16px 22px;
  box-sizing: border-box;
  background: #f2f6fb;
  color: #14213d;
}

.submission-page > .filter-card, .submission-topbar { flex-shrink: 0; }
.submission-topbar {
  display: flex;
  width: max-content;
  max-width: 100%;
  min-height: 52px;
  align-items: center;
  gap: 16px;
  margin-bottom: 14px;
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
.submission-topbar :deep(.el-button:hover) { color: var(--el-color-primary); }

.filter-card {
  margin-bottom: 14px;
  border: 1px solid #e0e8e9;
  border-radius: 10px;
}

.filter-card :deep(.el-card__body) { padding: 15px 18px; }

.exam-counts { padding-top:8px; color:#406076; font-size:13px; }
.filter-form {
  display: grid;
  grid-template-columns: minmax(220px, 340px) minmax(220px, 268px) auto;
  align-items: center;
  gap: 14px;
}

.filter-form :deep(.el-form-item) { margin-bottom: 0; }
.filter-form :deep(.el-form-item__label) { color: #425b64; font-size: 14px; font-weight: 500; }
.filter-form :deep(.el-input__wrapper),
.filter-form :deep(.el-select__wrapper) { min-height: 34px; border-radius: 6px; }

.filter-actions { display: flex; }
.filter-actions :deep(.el-button) { height: 34px; border-radius: 6px; }
.filter-actions :deep(.el-button--primary),
.submission-score-control :deep(.el-button--primary),
.exam-paper-footer :deep(.el-button--primary) {
  --el-button-bg-color: var(--el-color-primary);
  --el-button-border-color: var(--el-color-primary);
  --el-button-hover-bg-color: var(--el-color-primary-dark-2);
  --el-button-hover-border-color: var(--el-color-primary-dark-2);
}

.submission-master-detail {
  display: grid;
  grid-template-columns: minmax(300px, 350px) minmax(0, 1fr);
  gap: 18px;
  flex: 1 0 310px;
  grid-template-rows: minmax(0, 1fr);
  overflow: hidden;
}

@media(min-width:1151px){
  .submission-master-detail.report-layout{grid-template-columns:clamp(238px,18vw,295px) minmax(0,1fr);gap:14px}
  .report-layout .submission-content-panel{padding:16px;gap:12px}
  .report-layout .submission-content-panel:has(> .work,> .exam-work){grid-template-rows:auto minmax(0,1fr)}
  .report-layout .submission-profile-head{padding-bottom:10px}
  .report-layout .submission-profile-head h2{font-size:18px}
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
.submission-list-head { padding: 16px 18px; border-bottom: 1px solid #e1eaea; }
.submission-list-head h2 { margin: 0 0 5px; font-size: 17px; }
.submission-list-head span { color: #566c73; font-size: 13px; }
.submission-list-head > strong { color: #526871; font-size: 14px; font-weight: 500; white-space: nowrap; }

.submission-student-list { display: grid; grid-auto-rows: max-content; gap: 3px; padding: 8px; overflow-y: auto; }
.submission-student-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 62px;
  padding: 8px 12px;
  border: 1px solid transparent;
  border-radius: 6px;
  background: #fff;
  text-align: left;
  cursor: pointer;
  transition: background 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}
.submission-student-item:hover { background: #f2f7f6; }
.submission-student-item.active { border-color: #8ac7bd; background: #eaf7f4; }
.submission-student-main { display: grid; gap: 6px; min-width: 0; }
.submission-student-main strong,
.submission-student-main em { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.submission-student-main strong { color: #14213d; font-size: 15px; }
.submission-student-main em { color: #546a73; font-size: 13px; font-style: normal; }
.submission-student-side { display: grid; justify-items: end; gap: 6px; }
.directory-score { color: #076f65; font-size: 17px; line-height: 1; }

.submission-status { display: inline-flex; min-width: 56px; min-height: 26px; align-items: center; justify-content: center; padding: 0 8px; border-radius: 5px; font-size: 12px; font-weight: 700; }
.submission-status.large { min-width: 68px; min-height: 30px; }
.submission-status.is-submitted { background: #e8f8f5; color: #076f65; }
.submission-status.is-late { background: #fff5e7; color: #945409; }
.submission-status.is-missing { background: #f1f5f9; color: #64748b; }
.profile-status-group { display: flex; align-items: center; gap: 8px; }
.review-status,
.review-status.is-ungraded,
.review-status.is-graded,

.submission-content-panel { display: grid; grid-auto-rows: max-content; gap: 18px; padding: 22px; overflow-y: auto; }
.submission-name { display:flex; align-items:baseline; gap:10px; flex-wrap:wrap; }
.submission-profile-head { align-items: center; padding-bottom: 18px; border-bottom: 1px solid #edf1f7; }
.submission-profile-head h2 { margin: 5px 0; color: #14213d; font-size: 21px; }
.submission-profile-head p { margin: 0; color: #546a73; font-size: 13px; }

.submission-summary-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.submission-summary-grid p { display: grid; gap: 7px; min-height: 74px; margin: 0; padding: 13px 14px; border: 1px solid #e7edf5; border-radius: 7px; background: #f8fbff; }
.submission-summary-grid span { color: #546a73; font-size: 13px; }
.submission-summary-grid strong { overflow-wrap: anywhere; color: #14213d; font-size: 14px; line-height: 1.5; }

.submission-work-section,
.submission-score-section { padding: 18px; border: 1px solid #e4ebf4; border-radius: 8px; background: #ffffff; }
.submission-section-head { align-items: flex-start; }
.submission-section-head h3,
.submission-score-section h3 { margin: 0 0 5px; color: #14213d; font-size: 16px; }
.submission-section-head span,
.submission-score-section span { color: #546a73; font-size: 13px; }
.submission-section-head :deep(.el-icon) { color: var(--el-color-primary); font-size: 26px; }
.submission-work-content { min-height: 110px; margin: 18px 0; padding: 16px; border-left: 3px solid var(--el-color-primary); background: #f8fbff; color: #334155; line-height: 1.8; }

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
.result-success { background: #e8f8f5; color: #076f65; }
.result-warning { background: #fff5e7; color: #945409; }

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
.tracking-metrics span { display: block; color: #546a73; font-size: 13px; }
.record-metric-grid strong,
.tracking-metrics strong { display: block; margin-top: 8px; color: #14213d; font-size: 19px; line-height: 1.4; }
.checkin-grid p:nth-child(2) strong { font-size: 16px; }

.tracking-panel-head > span { min-width: 64px; color: var(--el-color-primary); font-size: 26px; font-weight: 800; text-align: right; }
.tracking-detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 12px; }
.tracking-segment-card { padding: 14px; border-radius: 7px; background: #f8fbff; }
.tracking-heatmap { margin-top: 12px; padding: 14px; border-radius: 8px; background: #f8fbff; }
.video-heatmap-chart { width: 100%; height: 240px; margin-top: 10px; }

.exam-work { display:grid; grid-template-columns:minmax(0,1fr); min-height:0; border-top:1px solid #dfe7ed; font-size:14px; color:#22394b; font-variant-numeric:tabular-nums; }
.exam-work.has-subjective { grid-template-columns:minmax(0,1.2fr) minmax(335px,1fr); gap:16px; }
.exam-review,.exam-paper-sheet,.exam-discussion { min-width:0; min-height:0; overflow:auto; scrollbar-width:thin; scrollbar-color:#97bab6 transparent; }
.exam-review { display:flex; flex-direction:column; line-height:1.65; }
.exam-review>* { flex-shrink:0; }
.exam-tools,.exam-sharing { display:flex; align-items:center; gap:8px; flex-wrap:wrap; padding:10px 0; }
.exam-tools b { flex:1; }
.exam-sharing { justify-content:space-between; }
.exam-scores { display:grid; grid-template-columns:1fr 1fr; background:#edf6f3; border-radius:7px; padding:8px 14px; font-size:13px; color:#375953; }
.exam-scores>div+div { padding-left:14px; border-left:1px solid #c6ded6; }
.exam-scores strong { display:block; color:#105754; font-size:22px; line-height:1.45; }
.exam-scores small { font-size:13px; color:#526677; }
.exam-review .exam-discussion { min-height:138px; flex:1 1 auto; margin:12px 0; padding-right:8px; }
.exam-discussion p[role=alert] { color:#88470d; margin:0 0 8px; }
.exam-paper-sheet { padding:0 14px; background:#f4f7f9; }
.exam-paper-head { gap:10px; flex-wrap:wrap; padding:12px 0; border-bottom:1px solid #dce5eb; }
.exam-paper-head h3 { font-size:15px; }
.exam-paper-head p { font-size:13px; margin-top:4px; }
.exam-paper-head nav { display:flex; gap:10px; }
.exam-paper-head button { cursor:pointer; background:none; border:0; padding:4px 0; font:inherit; color:#526677; border-bottom:2px solid transparent; }
.exam-paper-head button[aria-pressed=true] { color:#076460; border-color:#14837d; font-weight:600; }
.exam-question { padding:14px; margin:12px 0; background:white; border:1px solid #dce5eb; border-radius:6px; overflow-wrap:anywhere; }
.exam-work .exam-answer-review { padding:10px; }
.exam-work .exam-answer-review p { gap:8px; flex-wrap:wrap; }
.exam-work .exam-answer-review p>span:first-child { width:68px; }
.exam-work .exam-answer-review p>:last-child { min-width:min(146px,100%); }
.exam-work .question-score-editor { flex-wrap:wrap; }
.exam-work .plain-score-input { width:90px; }
.exam-work .objective-review-row { display:flex; flex-wrap:wrap; justify-content:space-between; gap:6px; padding:10px; }
.exam-work .objective-score-result { min-width:0; }
.exam-work .exam-options { grid-template-columns:repeat(auto-fit,minmax(min(190px,100%),1fr)); }
.exam-work .ai-grading-reason > div { flex-wrap:wrap; }
@media(max-width:1150px){
  .exam-work.has-subjective { grid-template-columns:minmax(0,1fr); }
  .exam-paper-sheet { max-height:380px; }
  .exam-review,.exam-review .exam-discussion { overflow:visible; }
}
.exam-question-head span { color: #52637a; font-size: 13px; font-weight: 700; }
.exam-question-head strong { color: #14213d; font-size: 14px; }
.exam-question > h4 { margin: 16px 0; color: #14213d; font-size: 17px; line-height: 1.7; }
.exam-options { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 14px; }
.exam-options > div { display: flex; min-height: 46px; align-items: center; gap: 8px; padding: 10px 13px; border: 1px solid #e2e8f0; border-radius: 7px; color: #42526e; }
.exam-options > div span { flex: 1; }
.exam-options > div em { padding: 2px 6px; border-radius: 4px; background: #f1f5f9; color: #64748b; font-size: 13px; font-style: normal; white-space: nowrap; }
.exam-options > div.reference-option { border-color: #74cfc3; background: #f0fbf9; }
.exam-options > div.student-selected:not(.reference-option) { border-color: #f2b36b; background: #fff8ed; }
.exam-options > div.student-selected.reference-option { box-shadow: 0 0 0 2px rgba(47, 184, 170, 0.13); }
.exam-answer-review { margin: 16px 0 12px; padding: 14px 16px; border-radius: 7px; background: #f8fafc; }
.exam-answer-review p { display: flex; gap: 14px; margin: 6px 0; color: #42526e; line-height: 1.6; }
.exam-answer-review p > span:first-child { width: 112px; flex-shrink: 0; color: #576c82; }
.exam-answer-review p > :last-child { flex:1; min-width:0; }
.exam-answer-review + .el-textarea { margin-top:12px; }
.exam-answer-review p > strong { color: #076f65; }
.question-score-editor { display: flex; align-items: center; justify-content: flex-end; gap: 10px; margin-top: 16px; }
.question-score-editor > span { color: #52637a; font-size: 13px; font-weight: 700; }
.question-score-editor > em { color: #64748b; font-size: 13px; font-style: normal; }
.plain-score-input { width: 150px; }
.plain-score-input :deep(.el-input__wrapper) { min-height: 40px; border-radius: 5px; box-shadow: 0 0 0 1px #d8e2ee inset; }
.plain-score-input :deep(.el-input__inner) { text-align: center; }
.objective-review-row { display: grid; grid-template-columns: minmax(190px, 1fr) auto auto; align-items: center; gap: 16px; margin-top: 16px; padding: 14px 16px; border: 1px solid #e7edf5; border-radius: 7px; background: #fbfdff; }
.objective-review-row > div:first-child { display: grid; gap: 4px; }
.objective-review-row > div:first-child > span { color: #14213d; font-size: 13px; font-weight: 700; }
.objective-review-row > div:first-child > em { color: #546a73; font-size: 13px; font-style: normal; }
.objective-review-switch :deep(.el-radio-button__inner) { min-width: 66px; border-radius: 5px; box-shadow: none; font-weight: 700; }
.objective-review-switch :deep(.el-radio-button:first-child .el-radio-button__inner) { border: 1px solid #d8e2ee; }
.objective-review-switch :deep(.el-radio-button + .el-radio-button .el-radio-button__inner) { margin-left: 8px; border: 1px solid #d8e2ee; }
.objective-review-switch :deep(.el-radio-button.is-active:first-child .el-radio-button__inner) { border-color: var(--el-color-primary); background: var(--el-color-primary); color: #ffffff; }
.objective-review-switch :deep(.el-radio-button.is-active:last-child .el-radio-button__inner) { border-color: #e36a63; background: #e36a63; color: #ffffff; }
.objective-score-result { display: flex; min-width: 190px; align-items: center; justify-content: flex-end; gap: 9px; }
.objective-score-result > strong { padding: 5px 8px; border-radius: 5px; font-size: 12px; }
.objective-score-result > strong.is-correct { background: #e8f8f5; color: #076f65; }
.objective-score-result > strong.is-wrong { background: #fff0ef; color: #d8564f; }
.objective-score-result > b { min-width: 28px; color: #14213d; font-size: 18px; text-align: right; }
.objective-score-result > em { color: #64748b; font-size: 13px; font-style: normal; }
.ai-score-badge { padding: 5px 8px; border-radius: 5px; background: #f1edff; color: #7456c8; font-size: 12px; }
.ai-grading-reason { margin-top: 16px; padding: 14px 16px; border: 1px solid #b9e5df; border-radius: 7px; background: #f5fcfb; }
.ai-grading-reason > div { display: flex; align-items: center; gap: 8px; }
.ai-grading-reason > div :deep(.el-icon) { color: var(--el-color-primary); font-size: 18px; }
.ai-grading-reason > div strong { color: #076f65; font-size: 13px; }
.ai-grading-reason > div em { margin-left: auto; color: #8292a8; font-size: 13px; font-style: normal; }
.ai-grading-reason > p { margin: 10px 0 0; color: #42526e; font-size: 13px; line-height: 1.75; }
.question-score-editor.auto-score > strong { padding: 5px 8px; border-radius: 5px; font-size: 12px; }
.question-score-editor.auto-score > strong.is-correct { background: #e8f8f5; color: #076f65; }
.question-score-editor.auto-score > strong.is-wrong { background: #fff0ef; color: #d8564f; }
.question-score-editor.auto-score > b { min-width: 32px; color: #14213d; font-size: 18px; text-align: right; }
.exam-paper-footer { border-top:1px solid #dfe7ed; padding-top:10px; gap:8px; flex-wrap:wrap; }
.exam-paper-footer > div { flex:1; }
.exam-paper-footer :deep(.el-button) { margin:0; }
.exam-paper-footer strong { font-size:15px; }

.homework-submission-panel { display: grid; gap: 18px; }
.homework-prompt { padding-bottom: 18px; border-bottom: 1px solid #edf1f7; }
.homework-prompt > span { color: #2f8f86; font-size: 12px; font-weight: 700; }
.homework-prompt h3 { margin-top: 7px; font-size: 19px; }
.homework-prompt p { margin: 8px 0 0; color: #64748b; font-size: 13px; }
.homework-text-answer { padding: 16px; border-left: 3px solid var(--el-color-primary); background: #f8fbff; }
.homework-text-answer p { margin: 14px 0 0; color: #334155; line-height: 1.85; }
.attachment-preview { border: 1px solid #e3eaf3; border-radius: 8px; overflow: hidden; }
.attachment-preview-head { min-height: 58px; padding: 8px 10px 8px 16px; border-bottom: 1px solid #e8edf5; background: #f8fbff; }
.attachment-preview-head > span { justify-content: flex-start; min-width: 0; }
.attachment-preview-head :deep(.el-icon) { flex-shrink: 0; color: var(--el-color-primary); font-size: 20px; }
.attachment-preview-head strong { overflow: hidden; color: #334155; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
.document-content-preview { max-width: 760px; min-height: 360px; margin: 22px auto; padding: 34px 42px; border: 1px solid #e8edf5; background: #ffffff; box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06); box-sizing: border-box; }
.document-content-preview h4 { margin: 22px 0 10px; color: #14213d; font-size: 16px; }
.document-content-preview h4:first-child { margin-top: 0; }
.document-content-preview p { margin: 8px 0; color: #42526e; line-height: 1.9; }
.document-content-preview pre { overflow-x: auto; margin: 12px 0; padding: 14px; border-radius: 6px; background: #f5f7fa; color: #334155; font-family: Consolas, monospace; line-height: 1.7; white-space: pre-wrap; }
.attachment-download-link { display: inline-flex; width: 34px; height: 34px; align-items: center; justify-content: center; border: 1px solid #cfe7e4; border-radius: 50%; color: var(--el-color-primary); background: #ffffff; text-decoration: none; }
.attachment-download-link:hover { border-color: var(--el-color-primary); background: #effbf9; }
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
  .submission-page { padding: 18px; display: block; height: auto; }
  .submission-topbar { width: 100%; box-sizing: border-box; }
  .submission-topbar > div { display: grid; gap: 3px; }
  .submission-topbar em { overflow: hidden; text-overflow: ellipsis; }
  .filter-form,
  .submission-master-detail,
  .record-metric-grid,
  .tracking-metrics,
  .tracking-detail-grid,
  .exam-options { grid-template-columns: 1fr; }
  .submission-master-detail { grid-template-rows: auto; overflow: visible; }
  .submission-student-list { max-height: 280px; }
  .submission-content-panel { overflow: visible; }
  .filter-actions,
  .record-panel-head,
  .tracking-panel-head,
  .exam-paper-head,
  .exam-paper-footer,
  .submission-score-section,
  .submission-score-control,
  .submission-progress-detail { align-items: stretch; flex-direction: column; }
  .filter-actions :deep(.el-button) { width: 100%; }
  .objective-review-row { grid-template-columns: 1fr; }
  .objective-score-result { min-width: 0; justify-content: flex-start; }
}
</style>
