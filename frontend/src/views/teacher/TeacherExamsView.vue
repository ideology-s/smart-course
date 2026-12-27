<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import QuestionEditorFields from '../../components/teacher/QuestionEditorFields.vue'
import KnowledgeTagInput from '../../components/teacher/KnowledgeTagInput.vue'
import { confirmDanger } from '../../utils/confirm'
import {
  Delete,
  Document,
  Download,
  MagicStick,
  Plus,
  Refresh,
  Search,
  Upload,
} from '@element-plus/icons-vue'
import {
  addKnowledgeNode,
  findKnowledgeIdsByNames,
  knowledgeNames,
  listKnowledgeNodes,
} from '../../stores/knowledgeHub'
import {
  getQuestions,
  createQuestion,
  updateQuestion,
  deleteQuestion as deleteQuestionApi,
} from '../../api/questions'
import { getPapers, createPaper, generateAiPaper, deletePaper as deletePaperApi } from '../../api/papers'
import { getClasses, type TeachingClass } from '../../api/classes'
import { useUserStore } from '../../stores/user'

type ActiveTab = 'questions' | 'papers'
type QuestionType = 'single' | 'multiple' | 'fill' | 'judge' | 'short'
type Difficulty = 'easy' | 'medium' | 'hard'
type PaperStatus = 'draft' | 'ready' | 'published'

interface QuestionItem {
  id: number
  stem: string
  type: QuestionType
  course: string
  chapter: string
  knowledge: string[]
  knowledgeNodeIds?: number[]
  difficulty: Difficulty
  score: number
  usageCount: number
  successRate: number
  updatedAt: string
  options: string[]
  answer: string
  analysis: string
}

interface PaperItem {
  id: number
  title: string
  course: string
  status: PaperStatus
  totalScore: number
  questionCount: number
  createdAt: string
  questions: QuestionItem[]
}

const typeMeta: Record<QuestionType, { label: string; className: string }> = {
  single: { label: '单选题', className: 'type-single' },
  multiple: { label: '多选题', className: 'type-multiple' },
  fill: { label: '填空题', className: 'type-fill' },
  judge: { label: '判断题', className: 'type-judge' },
  short: { label: '简答题', className: 'type-short' },
}

const difficultyMeta: Record<Difficulty, { label: string; className: string }> = {
  easy: { label: '简单', className: 'difficulty-easy' },
  medium: { label: '中等', className: 'difficulty-medium' },
  hard: { label: '困难', className: 'difficulty-hard' },
}

const paperStatusMeta: Record<PaperStatus, { label: string; className: string }> = {
  draft: { label: '草稿', className: 'status-draft' },
  ready: { label: '可发布', className: 'status-ready' },
  published: { label: '已发布', className: 'status-published' },
}

const courseOptions = ref<string[]>(['全部'])
const chapterOptions = ref<string[]>(['全部'])
const classes = ref<TeachingClass[]>([])

// 从后端加载课程列表
async function loadClasses() {
  try {
    const res = await getClasses({ page: 1, pageSize: 100 })
    classes.value = res.data?.records || []
    const courseNames = classes.value.map((cls) => {
      const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
      return (info.courseName as string) || cls.className
    })
    courseOptions.value = ['全部', ...new Set(courseNames)]
  } catch {
    courseOptions.value = ['全部']
  }
}

function parseCourseInfo(json: string, courseInfo?: Record<string, unknown>): Record<string, unknown> {
  if (courseInfo) return courseInfo
  try {
    return JSON.parse(json || '{}')
  } catch {
    return {}
  }
}

// 根据选中的课程更新章节选项
function updateChapterOptions(courseName: string) {
  if (courseName === '全部') {
    chapterOptions.value = ['全部']
    return
  }
  const cls = classes.value.find((c) => {
    const info = parseCourseInfo(c.courseInfoJson, c.courseInfo)
    return (info.courseName || c.className) === courseName
  })
  if (cls) {
    const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
    const nodes = Array.isArray(info.catalogNodes) ? info.catalogNodes as Array<{ title?: string }> : []
    const chapters = nodes.map((node) => node.title).filter((title): title is string => Boolean(title))
    if (chapters.length > 0) {
      chapterOptions.value = ['全部', ...chapters]
    } else {
      chapterOptions.value = ['全部']
    }
  } else {
    chapterOptions.value = ['全部']
  }
}
const typeOptions: Array<{ label: string; value: QuestionType | '全部' }> = [
  { label: '全部', value: '全部' },
  ...Object.entries(typeMeta).map(([value, meta]) => ({ label: meta.label, value: value as QuestionType })),
]
const difficultyOptions: Array<{ label: string; value: Difficulty | '全部' }> = [
  { label: '全部', value: '全部' },
  ...Object.entries(difficultyMeta).map(([value, meta]) => ({ label: meta.label, value: value as Difficulty })),
]
const paperStatusOptions: Array<{ label: string; value: PaperStatus | '全部' }> = [
  { label: '全部', value: '全部' },
  ...Object.entries(paperStatusMeta).map(([value, meta]) => ({ label: meta.label, value: value as PaperStatus })),
]

const questions = ref<QuestionItem[]>([])
const loading = ref(false)
const userStore = useUserStore()
const currentUser = computed(() => userStore.state.user)

// 类型映射：前端 ⇄ 后端
const qTypeToBackend: Record<string, string> = {
  single: 'SINGLE',
  multiple: 'MULTIPLE',
  fill: 'FILL',
  judge: 'SINGLE',
  short: 'SHORT',
}
const qTypeToFrontend: Record<string, QuestionType> = {
  SINGLE: 'single',
  MULTIPLE: 'multiple',
  FILL: 'fill',
  SHORT: 'short',
}
const diffToBackend: Record<string, string> = {
  easy: 'EASY',
  medium: 'MEDIUM',
  hard: 'HARD',
}
const diffToFrontend: Record<string, Difficulty> = {
  EASY: 'easy',
  MEDIUM: 'medium',
  HARD: 'hard',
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

// 将后端 QuestionDto 转为前端 QuestionItem
function dtoToQuestionItem(dto: any): QuestionItem {
  let options: string[] = []
  let answer = ''
  try {
    if (dto.optionsJson) options = JSON.parse(dto.optionsJson)
  } catch { /* ignore */ }
  try {
    if (dto.answerJson) {
      const parsed = JSON.parse(dto.answerJson)
      answer = typeof parsed === 'string' ? parsed : String(parsed)
    }
  } catch { /* ignore */ }

  const cls = classes.value.find((item) => item.id === dto.classId)
  const info = cls ? parseCourseInfo(cls.courseInfoJson, cls.courseInfo) : {}
  const nodes = Array.isArray(info.catalogNodes) ? info.catalogNodes as Array<{ id?: number; title?: string }> : []
  return {
    id: dto.id,
    stem: dto.stem,
    type: qTypeToFrontend[dto.questionType] || 'single',
    course: String(info.courseName || cls?.className || ''),
    chapter: nodes.find((node) => node.id === dto.catalogNodeId)?.title || '整门课程',
    knowledge: [],
    knowledgeNodeIds: [],
    difficulty: diffToFrontend[dto.difficulty] || 'easy',
    score: Number(dto.score) || 0,
    usageCount: Number(dto.usageCount) || 0,
    successRate: Number(dto.successRate) || 0,
    updatedAt: formatDateTime(dto.updatedAt),
    options,
    answer,
    analysis: dto.analysis || '',
  }
}

async function loadQuestions() {
  loading.value = true
  try {
    const res = await getQuestions({ page: 1, pageSize: 999 })
    questions.value = (res.data.records || []).map((dto) => dtoToQuestionItem(dto))
  } catch {
    questions.value = []
  } finally {
    loading.value = false
  }
}

async function loadPapers() {
  loading.value = true
  try {
    const res = await getPapers()
    papers.value = (res.data || []).map((dto) => {
      const items: QuestionItem[] = (dto.questions || []).map((q) => ({
        id: q.id,
        stem: q.stem,
        type: qTypeToFrontend[q.questionType] || 'single',
        course: (() => {
          const cls = classes.value.find((item) => item.id === dto.classId)
          const info = cls ? parseCourseInfo(cls.courseInfoJson, cls.courseInfo) : {}
          return String(info.courseName || cls?.className || '')
        })(),
        chapter: '',
        knowledge: [],
        knowledgeNodeIds: [],
        difficulty: diffToFrontend[q.difficulty] || 'easy',
        score: Number(q.questionScore || q.score || 0),
        usageCount: 0,
        successRate: 0,
        updatedAt: '',
        options: (() => { try { return JSON.parse(q.optionsJson || '[]') } catch { return [] } })(),
        answer: (() => { try { return JSON.parse(q.answerJson || '""') } catch { return '' } })(),
        analysis: q.analysis || '',
      }))
      return {
        id: dto.id,
        title: dto.paperTitle,
        course: (() => {
          const cls = classes.value.find((item) => item.id === dto.classId)
          const info = cls ? parseCourseInfo(cls.courseInfoJson, cls.courseInfo) : {}
          return String(info.courseName || cls?.className || '')
        })(),
        status: dto.generateType === 'MANUAL' || dto.generateType === 'AI' ? 'ready' as PaperStatus : 'draft' as PaperStatus,
        totalScore: Number(dto.totalScore),
        questionCount: items.length,
        createdAt: formatDateTime(dto.createdAt),
        questions: items,
      }
    })
  } catch {
    papers.value = []
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  await loadClasses()
  await Promise.all([loadQuestions(), loadPapers()])
})

const papers = ref<PaperItem[]>([])

const route = useRoute()
const activeTab = ref<ActiveTab>(route.query.tab === 'papers' ? 'papers' : 'questions')
const searchKeyword = ref('')
const selectedCourse = ref('全部')
const selectedChapter = ref('全部')
const selectedType = ref<QuestionType | '全部'>('全部')
const selectedDifficulty = ref<Difficulty | '全部'>('全部')
const selectedPaperStatus = ref<PaperStatus | '全部'>('全部')
const currentPage = ref(1)
const paperCurrentPage = ref(1)
const pageSize = ref(10)
const selectedQuestions = ref<QuestionItem[]>([])
const selectedPapers = ref<PaperItem[]>([])
const basketQuestions = ref<QuestionItem[]>([])
const activeQuestion = ref<QuestionItem | null>(null)
const activePaper = ref<PaperItem | null>(null)
const questionDialogVisible = ref(false)
const questionDetailVisible = ref(false)
const paperDialogVisible = ref(false)
const aiPaperDialogVisible = ref(false)
const paperDetailVisible = ref(false)
const aiPaperGenerating = ref(false)
const questionDialogMode = ref<'create' | 'edit'>('create')
const previewAnswer = reactive({
  single: '',
  multiple: [] as string[],
  judge: '',
  text: '',
})
const previewFillAnswers = ref<string[]>([''])
const paperPreviewShowAnswers = ref(false)

const questionForm = reactive({
  stem: '',
  type: 'single' as QuestionType,
  course: '',
  chapter: '',
  knowledgeNodeIds: [] as number[],
  difficulty: 'easy' as Difficulty,
  score: 5,
  options: ['', '', '', ''],
  answerChoices: [] as string[],
  fillAnswers: [''],
  judgeAnswer: '对',
  shortAnswer: '',
  analysis: '',
})

const questionTypeOptions = typeOptions.filter((option): option is { label: string; value: QuestionType } => option.value !== '全部')
const choiceLetters = ['A', 'B', 'C', 'D', 'E', 'F']

const questionKnowledgeOptions = computed(() => {
  const scoped = listKnowledgeNodes(questionForm.course, questionForm.chapter)
  return scoped.length ? scoped : listKnowledgeNodes(questionForm.course)
})
const questionKnowledgeSuggestions = computed(() => questionKnowledgeOptions.value.map((node) => ({
  id: node.id,
  name: node.name,
  chapter: node.chapter,
})))

const resolveQuestionKnowledgeTags = (tags: string[]) => {
  if (!questionForm.course) return []
  const selectedClass = classes.value.find((item) => {
    const info = parseCourseInfo(item.courseInfoJson, item.courseInfo)
    return String(info.courseName || item.className) === questionForm.course
  })
  const catalogNodeId = questionChapterNodes.value.find((node) => node.title === questionForm.chapter)?.id
  const ids: number[] = []

  tags.forEach((tag) => {
    const name = tag.trim()
    if (!name) return
    const existing = listKnowledgeNodes(questionForm.course).find((node) => node.name === name)
    const node = existing ?? addKnowledgeNode({
      courseId: selectedClass?.id ?? 0,
      courseName: questionForm.course,
      catalogNodeId,
      chapter: questionForm.chapter || '整门课程',
      name,
      code: `MANUAL-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      description: `由题目「${questionForm.stem.replace(/<[^>]+>/g, '').slice(0, 24) || '未命名题目'}」手动添加`,
      difficulty: '基础',
      parentId: undefined,
      sourceType: 'MANUAL',
      status: 'CONFIRMED',
    })
    if (!ids.includes(node.id)) ids.push(node.id)
  })

  return ids
}

const questionKnowledgeTags = computed({
  get: () => knowledgeNames(questionForm.knowledgeNodeIds),
  set: (tags: string[]) => { questionForm.knowledgeNodeIds = resolveQuestionKnowledgeTags(tags) },
})
const questionChapterNodes = computed(() => {
  const cls = classes.value.find((item) => {
    const info = parseCourseInfo(item.courseInfoJson, item.courseInfo)
    return String(info.courseName || item.className) === questionForm.course
  })
  const nodes = cls ? parseCourseInfo(cls.courseInfoJson, cls.courseInfo).catalogNodes : []
  return Array.isArray(nodes) ? nodes as Array<{ id: number; title: string }> : []
})

const paperForm = reactive({
  title: '',
  course: '',
})

const aiPaperForm = reactive({
  title: '',
  classId: undefined as number | undefined,
  generateType: 'KNOWLEDGE_BASED',
  totalScore: 100,
  durationMinutes: 60,
  singleCount: 6,
  multipleCount: 2,
  fillCount: 4,
  shortCount: 2,
  easyRatio: 40,
  mediumRatio: 40,
  hardRatio: 20,
  knowledgeNodeIds: [] as number[],
})

const aiPaperCourseOptions = computed(() => classes.value.map((cls) => {
  const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
  return {
    id: cls.id,
    label: String(info.courseName || cls.className),
    subtitle: cls.className,
  }
}))
const selectedAiPaperClass = computed(() => classes.value.find((cls) => cls.id === aiPaperForm.classId))
const selectedAiPaperCourseName = computed(() => {
  const cls = selectedAiPaperClass.value
  if (!cls) return ''
  const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
  return String(info.courseName || cls.className)
})
const aiPaperKnowledgeOptions = computed(() => listKnowledgeNodes(selectedAiPaperCourseName.value).map((node) => ({
  id: node.id,
  label: node.name,
  chapter: node.chapter,
})))
const aiPaperQuestionTotal = computed(() => aiPaperForm.singleCount + aiPaperForm.multipleCount + aiPaperForm.fillCount + aiPaperForm.shortCount)
const aiPaperDifficultyTotal = computed(() => aiPaperForm.easyRatio + aiPaperForm.mediumRatio + aiPaperForm.hardRatio)

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const router = useRouter()

const filteredQuestions = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return questions.value.filter((question) => {
    const matchesKeyword = !keyword || [question.stem, question.course, question.chapter, ...question.knowledge]
      .some((value) => value.toLowerCase().includes(keyword))
    const matchesCourse = selectedCourse.value === '全部' || question.course === selectedCourse.value
    const matchesChapter = selectedChapter.value === '全部' || question.chapter === selectedChapter.value
    const matchesType = selectedType.value === '全部' || question.type === selectedType.value
    const matchesDifficulty = selectedDifficulty.value === '全部' || question.difficulty === selectedDifficulty.value

    return matchesKeyword && matchesCourse && matchesChapter && matchesType && matchesDifficulty
  })
})

const filteredPapers = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return papers.value.filter((paper) => {
    const matchesKeyword = !keyword || [paper.title, paper.course]
      .some((value) => value.toLowerCase().includes(keyword))
    const matchesCourse = selectedCourse.value === '全部' || paper.course === selectedCourse.value
    const matchesStatus = selectedPaperStatus.value === '全部' || paper.status === selectedPaperStatus.value

    return matchesKeyword && matchesCourse && matchesStatus
  })
})

const pagedQuestions = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredQuestions.value.slice(start, start + pageSize.value)
})

const pagedPapers = computed(() => {
  const start = (paperCurrentPage.value - 1) * pageSize.value
  return filteredPapers.value.slice(start, start + pageSize.value)
})

const basketTotalScore = computed(() => basketQuestions.value.reduce((sum, question) => sum + Number(question.score), 0))
const basketTypeText = computed(() => {
  const counts = basketQuestions.value.reduce<Record<QuestionType, number>>((acc, question) => {
    acc[question.type] += 1
    return acc
  }, { single: 0, multiple: 0, fill: 0, judge: 0, short: 0 })

  return Object.entries(counts)
    .filter(([, count]) => count > 0)
    .map(([type, count]) => `${typeMeta[type as QuestionType].label}${count}`)
    .join(' / ') || '暂未选题'
})


const sectionNumbers = ['一', '二', '三', '四', '五', '六', '七', '八']
const activePaperTotalScore = computed(() => activePaper.value?.questions
  .reduce((sum, question) => sum + Number(question.score), 0) ?? 0)
const activePaperQuestionGroups = computed(() => {
  const paper = activePaper.value
  if (!paper) return []
  return (Object.keys(typeMeta) as QuestionType[])
    .map((type) => {
      const items = paper.questions.filter((question) => question.type === type)
      return {
        type,
        label: typeMeta[type].label,
        items,
        score: items.reduce((sum, question) => sum + Number(question.score), 0),
      }
    })
    .filter((group) => group.items.length)
})

watch([searchKeyword, selectedCourse, selectedChapter, selectedType, selectedDifficulty], () => {
  currentPage.value = 1
})

watch([searchKeyword, selectedCourse, selectedPaperStatus], () => {
  paperCurrentPage.value = 1
})

// 监听课程选择变化，更新章节选项
watch(selectedCourse, (newCourse) => {
  updateChapterOptions(newCourse)
  selectedChapter.value = '全部'
})

watch(filteredQuestions, (items) => {
  const maxPage = Math.max(1, Math.ceil(items.length / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})

watch(filteredPapers, (items) => {
  const maxPage = Math.max(1, Math.ceil(items.length / pageSize.value))
  if (paperCurrentPage.value > maxPage) paperCurrentPage.value = maxPage
})

const getTypeMeta = (type: QuestionType) => typeMeta[type]
const getDifficultyMeta = (difficulty: Difficulty) => difficultyMeta[difficulty]
const getPaperStatusMeta = (status: PaperStatus) => paperStatusMeta[status]
const getPaperTypes = (paper: PaperItem) => (Object.keys(typeMeta) as QuestionType[])
  .filter((type) => paper.questions.some((question) => question.type === type))
  .map((type) => typeMeta[type].label)
const isQuestionInBasket = (question: QuestionItem) => basketQuestions.value.some((item) => item.id === question.id)
const getOptionLetter = (index: number) => choiceLetters[index] ?? String.fromCharCode(65 + index)
const getSectionNumber = (index: number) => sectionNumbers[index] ?? String(index + 1)
const getPaperQuestionNumber = (paper: PaperItem, questionId: number) => paper.questions.findIndex((question) => question.id === questionId) + 1
const switchQuestionType = (type: QuestionType) => {
  questionForm.type = type
  if (type === 'single') {
    questionForm.answerChoices = questionForm.answerChoices.length ? [questionForm.answerChoices[0]] : []
  }
  if ((type === 'single' || type === 'multiple') && questionForm.options.length < 2) {
    questionForm.options = ['', '', '', '']
  }
  if (type === 'fill' && !questionForm.fillAnswers.length) {
    questionForm.fillAnswers = ['']
  }
}

const getQuestionAnswer = () => {
  if (questionForm.type === 'single') return questionForm.answerChoices[0] || '待设置'
  if (questionForm.type === 'multiple') return questionForm.answerChoices.join('') || '待设置'
  if (questionForm.type === 'fill') return questionForm.fillAnswers.map((item) => item.trim()).filter(Boolean).join(';') || '待设置'
  if (questionForm.type === 'judge') return questionForm.judgeAnswer
  return questionForm.shortAnswer.trim() || '待设置'
}

const getQuestionOptions = () => {
  if (questionForm.type === 'single' || questionForm.type === 'multiple') {
    return questionForm.options.map((item, index) => {
      const value = item.trim()
      return value.startsWith(`${getOptionLetter(index)}.`) || value.startsWith(`${getOptionLetter(index)}、`) ? value : `${getOptionLetter(index)}. ${value}`
    }).filter((item) => item.replace(/^[A-Z][.、]\s*/, '').trim())
  }
  if (questionForm.type === 'judge') return ['A. 对', 'B. 错']
  return []
}

const handleSearch = () => {
  currentPage.value = 1
  paperCurrentPage.value = 1
  showTeacherToast?.('题库筛选条件已更新')
}

const handleReset = () => {
  searchKeyword.value = ''
  selectedCourse.value = '全部'
  selectedChapter.value = '全部'
  selectedType.value = '全部'
  selectedDifficulty.value = '全部'
  selectedPaperStatus.value = '全部'
  currentPage.value = 1
  paperCurrentPage.value = 1
  showTeacherToast?.('题库筛选条件已重置')
}

const switchTab = (tab: ActiveTab) => {
  activeTab.value = tab
  selectedQuestions.value = []
  selectedPapers.value = []
}

const resetQuestionForm = () => {
  Object.assign(questionForm, {
    stem: '',
    type: 'single',
    course: courseOptions.value[1] ?? '',
    chapter: '',
    knowledgeNodeIds: [],
    difficulty: 'easy',
    score: 5,
    options: ['', '', '', ''],
    answerChoices: [],
    fillAnswers: [''],
    judgeAnswer: '对',
    shortAnswer: '',
    analysis: '',
  })
}

const openCreateQuestion = () => {
  questionDialogMode.value = 'create'
  activeQuestion.value = null
  resetQuestionForm()
  questionDialogVisible.value = true
}

const openEditQuestion = (question: QuestionItem) => {
  questionDialogMode.value = 'edit'
  activeQuestion.value = question
  questionDetailVisible.value = false
  const answerLetters = question.answer.split('').filter((item) => /^[A-Z]$/.test(item))
  const optionTexts = question.options.length
    ? question.options.map((item, index) => item.replace(new RegExp(`^${getOptionLetter(index)}[.、]\\s*`), ''))
    : ['', '', '', '']
  Object.assign(questionForm, {
    stem: question.stem,
    type: question.type,
    course: question.course,
    chapter: question.chapter,
    knowledgeNodeIds: question.knowledgeNodeIds?.length
      ? [...question.knowledgeNodeIds]
      : findKnowledgeIdsByNames(question.course, question.knowledge),
    difficulty: question.difficulty,
    score: question.score,
    options: optionTexts.length >= 2 ? optionTexts : ['', '', '', ''],
    answerChoices: question.type === 'single' || question.type === 'multiple' ? answerLetters : [],
    fillAnswers: question.type === 'fill' ? question.answer.split(/[;；]/).filter(Boolean) : [''],
    judgeAnswer: question.type === 'judge' ? question.answer : '对',
    shortAnswer: question.type === 'short' ? question.answer : '',
    analysis: question.analysis,
  })
  questionDialogVisible.value = true
}

const openQuestionDetail = (question: QuestionItem) => {
  activeQuestion.value = question
  previewAnswer.single = ''
  previewAnswer.multiple = []
  previewAnswer.judge = ''
  previewAnswer.text = ''
  previewFillAnswers.value = Array.from(
    { length: Math.max(1, question.answer.split(/[;；]/).filter(Boolean).length) },
    () => '',
  )
  questionDetailVisible.value = true
}

const buildQuestionFromForm = (): QuestionItem => ({
  id: Date.now(),
  stem: questionForm.stem.trim() || '未命名题目',
  type: questionForm.type,
  course: questionForm.course,
  chapter: questionForm.chapter,
  knowledgeNodeIds: [...questionForm.knowledgeNodeIds],
  knowledge: knowledgeNames(questionForm.knowledgeNodeIds),
  difficulty: questionForm.difficulty,
  score: Number(questionForm.score) || 0,
  usageCount: 0,
  successRate: 0,
  updatedAt: formatDateTime(new Date().toISOString()),
  options: getQuestionOptions(),
  answer: getQuestionAnswer(),
  analysis: questionForm.analysis.trim() || '暂无解析',
})

const saveQuestion = async () => {
  const payload = buildQuestionFromForm()
  const typeBackend = qTypeToBackend[payload.type] || 'SINGLE'
  const diffBackend = diffToBackend[payload.difficulty] || 'EASY'
  const selectedClass = classes.value.find((cls) => {
    const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
    return String(info.courseName || cls.className) === payload.course
  })
  if (!selectedClass) {
    showTeacherToast?.('请选择有效的所属课程')
    return
  }
  const catalogNodeId = questionChapterNodes.value.find((node) => node.title === payload.chapter)?.id ?? null
  const createdBy = currentUser.value?.id || 1

  try {
    if (questionDialogMode.value === 'edit' && activeQuestion.value) {
      await updateQuestion(activeQuestion.value.id, {
        catalogNodeId,
        questionType: typeBackend,
        stem: payload.stem,
        options: payload.options,
        answer: payload.answer,
        analysis: payload.analysis,
        difficulty: diffBackend,
        score: payload.score,
        knowledgeNodeIds: payload.knowledgeNodeIds ?? [],
      })
      showTeacherToast?.('题目已保存')
    } else {
      await createQuestion({
        classId: selectedClass.id,
        catalogNodeId,
        questionType: typeBackend,
        stem: payload.stem,
        options: payload.options,
        answer: payload.answer,
        analysis: payload.analysis,
        difficulty: diffBackend,
        score: payload.score,
        knowledgeNodeIds: payload.knowledgeNodeIds ?? [],
        createdBy,
      })
      showTeacherToast?.('题目已新增')
    }
    questionDialogVisible.value = false
    await loadQuestions()
  } catch {
    showTeacherToast?.('操作失败，请重试')
  }
}

const deleteQuestion = async (question: QuestionItem) => {
  try {
    await deleteQuestionApi(question.id)
    basketQuestions.value = basketQuestions.value.filter((item) => item.id !== question.id)
    showTeacherToast?.('题目已删除')
    await loadQuestions()
  } catch {
    showTeacherToast?.('删除失败，请重试')
  }
}

const handleQuestionSelectionChange = (rows: QuestionItem[]) => {
  selectedQuestions.value = rows
}

const handlePaperSelectionChange = (rows: PaperItem[]) => {
  selectedPapers.value = rows
}

const addSelectedToBasket = () => {
  let count = 0
  selectedQuestions.value.forEach((question) => {
    if (!isQuestionInBasket(question)) {
      basketQuestions.value.push(question)
      count += 1
    }
  })
  showTeacherToast?.(`已加入 ${count} 道题`)
}

const removeFromBasket = (question: QuestionItem) => {
  basketQuestions.value = basketQuestions.value.filter((item) => item.id !== question.id)
}

const moveBasketQuestion = (index: number, offset: number) => {
  const targetIndex = index + offset
  if (targetIndex < 0 || targetIndex >= basketQuestions.value.length) return
  const next = [...basketQuestions.value]
  const [item] = next.splice(index, 1)
  next.splice(targetIndex, 0, item)
  basketQuestions.value = next
}

const clearBasket = () => {
  basketQuestions.value = []
  showTeacherToast?.('组卷篮已清空')
}

const openPaperDialog = () => {
  router.push('/teacher/exams/compose')
}

const openAiPaperDialog = () => {
  const firstClass = classes.value[0]
  aiPaperForm.classId = aiPaperForm.classId ?? firstClass?.id
  aiPaperForm.title = aiPaperForm.title || `${selectedAiPaperCourseName.value || '课程'} AI 智能测试卷`
  aiPaperForm.knowledgeNodeIds = []
  aiPaperDialogVisible.value = true
}

const handleAiPaperCourseChange = () => {
  aiPaperForm.knowledgeNodeIds = []
  aiPaperForm.title = `${selectedAiPaperCourseName.value || '课程'} AI 智能测试卷`
}

const submitAiPaper = async () => {
  if (!aiPaperForm.classId) {
    showTeacherToast?.('请选择组卷课程')
    return
  }
  if (aiPaperQuestionTotal.value <= 0) {
    showTeacherToast?.('请至少设置 1 道题')
    return
  }
  if (aiPaperDifficultyTotal.value !== 100) {
    showTeacherToast?.('难度比例合计需要等于 100%')
    return
  }

  aiPaperGenerating.value = true
  try {
    await generateAiPaper({
      classId: aiPaperForm.classId,
      paperTitle: aiPaperForm.title.trim() || `${selectedAiPaperCourseName.value || '课程'} AI 智能测试卷`,
      totalScore: Number(aiPaperForm.totalScore) || 100,
      durationMinutes: Number(aiPaperForm.durationMinutes) || 60,
      questionTypeCounts: {
        single: Number(aiPaperForm.singleCount) || 0,
        multiple: Number(aiPaperForm.multipleCount) || 0,
        fill: Number(aiPaperForm.fillCount) || 0,
        short: Number(aiPaperForm.shortCount) || 0,
      },
      difficultyRatios: {
        easy: Number(aiPaperForm.easyRatio) / 100,
        medium: Number(aiPaperForm.mediumRatio) / 100,
        hard: Number(aiPaperForm.hardRatio) / 100,
      },
      knowledgeNodeIds: [...aiPaperForm.knowledgeNodeIds],
      createdBy: currentUser.value?.id || 1,
    })
    aiPaperDialogVisible.value = false
    activeTab.value = 'papers'
    paperCurrentPage.value = 1
    showTeacherToast?.('AI 组卷完成，已生成试卷')
    await loadPapers()
} catch (error: unknown) {
    const backendMessage =
      (error as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      (error as { message?: string })?.message ||
      'AI 组卷失败，请检查工作流配置或题库数量'
    showTeacherToast?.(backendMessage)
  } finally {
    aiPaperGenerating.value = false
  }
}

const savePaper = async () => {
  const selected = basketQuestions.value.map((question) => ({ ...question }))
  const totalScore = basketTotalScore.value
  const selectedClass = classes.value.find((cls) => {
    const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
    return String(info.courseName || cls.className) === paperForm.course
  })
  if (!selectedClass) {
    showTeacherToast?.('请选择有效的所属课程')
    return
  }
  const createdBy = currentUser.value?.id || 1

  try {
    await createPaper({
      classId: selectedClass.id,
      paperTitle: paperForm.title.trim() || '未命名试卷',
      totalScore,
      generateType: 'MANUAL',
      questions: selected.map((q, idx) => ({
        id: q.id,
        questionScore: q.score,
        sortOrder: idx + 1,
      })),
      createdBy,
    })
    paperDialogVisible.value = false
    activeTab.value = 'papers'
    paperCurrentPage.value = 1
    showTeacherToast?.('试卷已保存到题库组卷')
    await loadPapers()
  } catch {
    showTeacherToast?.('保存试卷失败，请重试')
  }
}

const openPaperDetail = (paper: PaperItem) => {
  activePaper.value = paper
  paperPreviewShowAnswers.value = false
  paperDetailVisible.value = true
}

const editPaper = (paper: PaperItem) => {
  paperDetailVisible.value = false
  router.push({ path: '/teacher/exams/compose', query: { paperId: String(paper.id) } })
}

const publishPaper = (paper: PaperItem) => {
  router.push({ path: '/teacher/tasks', query: { action: 'publish-paper', paperId: String(paper.id) } })
}

const deletePaper = async (paper: PaperItem) => {
  try {
    await deletePaperApi(paper.id)
    selectedPapers.value = selectedPapers.value.filter((item) => item.id !== paper.id)
    showTeacherToast?.('试卷已删除')
    await loadPapers()
  } catch {
    showTeacherToast?.('删除失败，请重试')
  }
}

const batchDeleteQuestions = async () => {
  const ids = [...selectedQuestions.value]
  try {
    for (const question of ids) {
      await deleteQuestionApi(question.id)
    }
    basketQuestions.value = basketQuestions.value.filter((item) => !ids.some((q) => q.id === item.id))
    showTeacherToast?.(`已删除 ${ids.length} 道题`)
    selectedQuestions.value = []
    await loadQuestions()
  } catch {
    showTeacherToast?.('批量删除失败，请重试')
  }
}

const batchDeletePapers = async () => {
  const ids = [...selectedPapers.value]
  try {
    for (const paper of ids) {
      await deletePaperApi(paper.id)
    }
    showTeacherToast?.(`已删除 ${ids.length} 张试卷`)
    selectedPapers.value = []
    await loadPapers()
  } catch {
    showTeacherToast?.('批量删除失败，请重试')
  }
}

const exportQuestions = () => {
  showTeacherToast?.(`已导出 ${filteredQuestions.value.length} 道题目`)
}

const openImport = () => {
  showTeacherToast?.('批量导入模板待接入')
}

const openSmartPaper = () => {
  router.push('/teacher/exams/compose/auto')
}
</script>

<template>
  <div class="exam-page">
    <h1 class="page-title">题库组卷</h1>

    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item :label="activeTab === 'questions' ? '题目信息' : '试卷信息'">
          <el-input
            v-model="searchKeyword"
            :placeholder="activeTab === 'questions' ? '搜索题干 / 解析关键词' : '搜索试卷名称 / 课程 / 班级'"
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
        <template v-if="activeTab === 'questions'">
          <el-form-item label="章节">
            <el-select v-model="selectedChapter">
              <el-option v-for="option in chapterOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
          <el-form-item label="题型">
            <el-select v-model="selectedType">
              <el-option v-for="option in typeOptions" :key="option.value" :label="option.label" :value="option.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="难度">
            <el-select v-model="selectedDifficulty">
              <el-option v-for="option in difficultyOptions" :key="option.value" :label="option.label" :value="option.value" />
            </el-select>
          </el-form-item>
        </template>
        <el-form-item v-else label="状态">
          <el-select v-model="selectedPaperStatus">
            <el-option v-for="option in paperStatusOptions" :key="option.value" :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="table-card" shadow="never">

      <template v-if="activeTab === 'questions'">
        <div class="table-toolbar">
          <div class="toolbar-actions">
            <el-button type="primary" :icon="Plus" @click="openCreateQuestion">新增题目</el-button>
            <el-button :icon="Upload" @click="openImport">批量导入</el-button>
            <el-button :icon="Document" :disabled="!selectedQuestions.length" @click="addSelectedToBasket">加入组卷</el-button>
            <el-button :icon="Download" @click="exportQuestions">导出</el-button>
            <el-button plain type="danger" :icon="Delete" :disabled="!selectedQuestions.length" @click="confirmDanger(
              `确认删除选中的 ${selectedQuestions.length} 道题目吗？删除后无法恢复。`,
              batchDeleteQuestions,
              '批量删除题目',
            )">批量删除</el-button>
          </div>
          <div class="toolbar-tabs" aria-label="题库组卷视图切换">
            <button type="button" class="active" @click="switchTab('questions')">题库管理</button>
            <button type="button" @click="switchTab('papers')">题库组卷</button>
          </div>
        </div>

        <el-table class="exam-table" :data="pagedQuestions" row-key="id" empty-text="暂无题目数据" @selection-change="handleQuestionSelectionChange">
          <el-table-column type="selection" width="54" align="center" />
          <el-table-column label="题目内容" min-width="260">
            <template #default="{ row }">
              <div class="question-cell" v-html="row.stem"></div>
            </template>
          </el-table-column>
          <el-table-column label="题型" width="112" align="center">
            <template #default="{ row }"><span class="type-tag" :class="getTypeMeta(row.type).className">{{ getTypeMeta(row.type).label }}</span></template>
          </el-table-column>
          <el-table-column prop="course" label="所属课程" min-width="190" />
          <el-table-column prop="chapter" label="章节" min-width="150" />
          <el-table-column label="难度" width="92" align="center">
            <template #default="{ row }"><span class="difficulty-tag" :class="getDifficultyMeta(row.difficulty).className">{{ getDifficultyMeta(row.difficulty).label }}</span></template>
          </el-table-column>
          <el-table-column label="引用数" width="96" align="center">
            <template #default="{ row }">{{ row.usageCount }} 次</template>
          </el-table-column>
          <el-table-column label="成功率" width="96" align="center">
            <template #default="{ row }"><span class="success-rate-text">{{ row.successRate }}%</span></template>
          </el-table-column>
          <el-table-column prop="updatedAt" label="更新时间" min-width="145" />
          <el-table-column label="操作" min-width="200" align="center" fixed="right">
            <template #default="{ row }">
              <div class="table-actions">
                <el-button plain type="primary" size="small" @click="openQuestionDetail(row)">预览</el-button>
                <el-button plain type="primary" size="small" @click="openEditQuestion(row)">编辑</el-button>
                <el-button plain type="danger" size="small" @click="confirmDanger(
                  `确认删除题目“${row.title}”吗？删除后无法恢复。`,
                  () => deleteQuestion(row),
                  '删除题目',
                )">删除</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>

        <div class="exam-pagination">
          <span class="total-text">共 {{ filteredQuestions.length }} 条</span>
          <el-config-provider :locale="zhCn">
            <el-pagination v-model:current-page="currentPage" v-model:page-size="pageSize" background layout="sizes, prev, pager, next, jumper" :total="filteredQuestions.length" :page-sizes="[5, 10, 20, 50]" />
          </el-config-provider>
        </div>
      </template>

      <template v-else>
        <div class="table-toolbar">
          <div class="toolbar-actions">
            <el-button type="primary" :icon="Plus" @click="openPaperDialog">手动组卷</el-button>
            <el-button :icon="Document" @click="openSmartPaper">自动组卷</el-button>
            <el-button class="ai-paper-button" :icon="MagicStick" @click="openAiPaperDialog">AI组卷</el-button>
            <el-button :icon="Download" @click="showTeacherToast?.(`已导出 ${filteredPapers.length} 张试卷`)">导出</el-button>
            <el-button plain type="danger" :icon="Delete" :disabled="!selectedPapers.length" @click="confirmDanger(
              `确认删除选中的 ${selectedPapers.length} 张试卷吗？删除后无法恢复。`,
              batchDeletePapers,
              '批量删除试卷',
            )">批量删除</el-button>
          </div>
          <div class="toolbar-tabs" aria-label="题库组卷视图切换">
            <button type="button" @click="switchTab('questions')">题库管理</button>
            <button type="button" class="active" @click="switchTab('papers')">题库组卷</button>
          </div>
        </div>

        <el-table class="exam-table" :data="pagedPapers" row-key="id" empty-text="暂无试卷数据" @selection-change="handlePaperSelectionChange">
          <el-table-column type="selection" width="54" align="center" />
          <el-table-column label="试卷名称" min-width="260">
            <template #default="{ row }">
              <div class="question-cell">
                <strong>{{ row.title }}</strong>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="questionCount" label="题目数" width="100" align="center" />
          <el-table-column prop="totalScore" label="总分" width="90" align="center" />
          <el-table-column prop="course" label="所属课程" min-width="210" />
          <el-table-column label="题型" min-width="190">
            <template #default="{ row }">
              <div class="paper-type-list">
                <span v-for="type in getPaperTypes(row)" :key="type">{{ type }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }"><span class="status-tag" :class="getPaperStatusMeta(row.status).className">{{ getPaperStatusMeta(row.status).label }}</span></template>
          </el-table-column>
          <el-table-column prop="createdAt" label="创建时间" min-width="150" />
          <el-table-column label="操作" min-width="210" align="center" fixed="right">
            <template #default="{ row }">
              <div class="table-actions">
                <el-button plain type="primary" size="small" @click="openPaperDetail(row)">预览</el-button>
                <el-button plain type="primary" size="small" :disabled="row.status === 'published'" @click="publishPaper(row)">发布</el-button>
                <el-button plain type="danger" size="small" @click="confirmDanger(
                  `确认删除试卷“${row.title}”吗？删除后无法恢复。`,
                  () => deletePaper(row),
                  '删除试卷',
                )">删除</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>

        <div class="exam-pagination">
          <span class="total-text">共 {{ filteredPapers.length }} 条</span>
          <el-config-provider :locale="zhCn">
            <el-pagination v-model:current-page="paperCurrentPage" v-model:page-size="pageSize" background layout="sizes, prev, pager, next, jumper" :total="filteredPapers.length" :page-sizes="[5, 10, 20, 50]" />
          </el-config-provider>
        </div>
      </template>
    </el-card>

    <el-dialog v-model="questionDialogVisible" :title="questionDialogMode === 'create' ? '新增题目' : '编辑题目'" width="980px" class="exam-dialog question-editor-dialog">
      <div class="question-editor-body">
        <div class="question-editor-tabs">
          <span>题型</span>
          <button v-for="option in questionTypeOptions" :key="option.value" type="button" :class="{ active: questionForm.type === option.value }" @click="switchQuestionType(option.value)">{{ option.label }}</button>
        </div>
        <el-form class="question-editor-form" label-position="top">
          <div class="question-scope-line scope-two-fields">
            <el-form-item label="所属课程"><el-select v-model="questionForm.course" @change="questionForm.chapter = ''"><el-option v-for="option in courseOptions.slice(1)" :key="option" :label="option" :value="option" /></el-select></el-form-item>
            <el-form-item label="章节"><el-select v-model="questionForm.chapter" clearable placeholder="整门课程"><el-option v-for="node in questionChapterNodes" :key="node.id" :label="node.title" :value="node.title" /></el-select></el-form-item>
          </div>
          <section class="editor-section">
            <QuestionEditorFields
              :type="questionForm.type"
              v-model:stem="questionForm.stem"
              v-model:difficulty="questionForm.difficulty"
              v-model:score="questionForm.score"
              v-model:options="questionForm.options"
              v-model:answer-choices="questionForm.answerChoices"
              v-model:fill-answers="questionForm.fillAnswers"
              v-model:judge-answer="questionForm.judgeAnswer"
              v-model:short-answer="questionForm.shortAnswer"
              v-model:analysis="questionForm.analysis"
            />
          </section>
          <div class="question-extra-grid"><el-form-item label="关联知识点"><KnowledgeTagInput v-model="questionKnowledgeTags" :suggestions="questionKnowledgeSuggestions" placeholder="输入知识点后回车，例如：高斯算法" hint="可手动添加知识点，创建后会与当前章节和题目建立关联。" /></el-form-item></div>
          <div class="editor-actions-inline">
            <el-button @click="questionDialogVisible = false">取消</el-button>
            <el-button type="primary" @click="saveQuestion"><span v-if="questionDialogMode === 'create'">创建</span><span v-else>保存</span></el-button>
          </div>
        </el-form>
      </div>
    </el-dialog>

    <el-dialog v-model="paperDialogVisible" title="手动组卷" width="980px" class="exam-dialog">
      <div class="paper-compose">
        <el-form class="paper-form" label-width="82px">
          <el-form-item label="试卷名称"><el-input v-model="paperForm.title" /></el-form-item>
          <el-form-item label="所属课程"><el-select v-model="paperForm.course"><el-option v-for="option in courseOptions.slice(1)" :key="option" :label="option" :value="option" /></el-select></el-form-item>
        </el-form>
        <div class="basket-panel">
          <div class="basket-head">
            <strong>组卷篮</strong>
            <span>{{ basketTypeText }}，共 {{ basketQuestions.length }} 题，{{ basketTotalScore }} 分</span>
            <el-button text type="danger" :disabled="!basketQuestions.length" @click="clearBasket">清空</el-button>
          </div>
          <el-table class="basket-table" :data="basketQuestions" row-key="id" empty-text="请先从题库加入题目">
            <el-table-column type="index" label="序号" width="70" align="center" />
            <el-table-column label="题目" min-width="290"><template #default="{ row }"><div class="basket-question"><div v-html="row.stem"></div><span>{{ getTypeMeta(row.type).label }} / {{ getDifficultyMeta(row.difficulty).label }}</span></div></template></el-table-column>
            <el-table-column prop="score" label="分值" width="96" align="center" />
            <el-table-column label="排序" width="120" align="center"><template #default="{ $index }"><el-button text size="small" @click="moveBasketQuestion($index, -1)">上移</el-button><el-button text size="small" @click="moveBasketQuestion($index, 1)">下移</el-button></template></el-table-column>
            <el-table-column label="操作" width="90" align="center"><template #default="{ row }"><el-button text type="danger" size="small" @click="removeFromBasket(row)">移除</el-button></template></el-table-column>
          </el-table>
        </div>
      </div>
      <template #footer>
        <el-button @click="paperDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!basketQuestions.length" @click="savePaper">保存试卷</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="aiPaperDialogVisible" title="生成试卷" width="920px" class="exam-dialog ai-paper-dialog">
      <el-form class="ai-paper-form" label-position="top">
        <div class="ai-paper-grid">
          <el-form-item label="试卷名称">
            <el-input v-model="aiPaperForm.title" placeholder="例如：Python 基础 AI 智能测试卷" />
          </el-form-item>
          <el-form-item label="课程">
            <el-select v-model="aiPaperForm.classId" placeholder="请选择课程" @change="handleAiPaperCourseChange">
              <el-option v-for="option in aiPaperCourseOptions" :key="option.id" :label="option.label" :value="option.id">
                <div class="ai-course-option"><strong>{{ option.label }}</strong><span>{{ option.subtitle }}</span></div>
              </el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="生成方式">
            <el-select v-model="aiPaperForm.generateType">
              <el-option label="按知识点智能组卷" value="KNOWLEDGE_BASED" />
              <el-option label="难度均衡组卷" value="DIFFICULTY_BALANCED" />
              <el-option label="随机优选组卷" value="RANDOM_OPTIMIZED" />
            </el-select>
          </el-form-item>
          <el-form-item label="题目总数">
            <el-input-number :model-value="aiPaperQuestionTotal" :min="0" disabled controls-position="right" />
          </el-form-item>
          <el-form-item label="时长（分钟）">
            <el-input-number v-model="aiPaperForm.durationMinutes" :min="10" :max="240" controls-position="right" />
          </el-form-item>
          <el-form-item label="总分">
            <el-input-number v-model="aiPaperForm.totalScore" :min="10" :max="200" controls-position="right" />
          </el-form-item>
        </div>

        <section class="ai-paper-section">
          <div class="ai-section-title">
            <strong>题目类型</strong>
            <span>按题型设置数量，AI 会从当前课程题库中优先挑选高覆盖题目。</span>
          </div>
          <div class="ai-type-grid">
            <label><span>单选题</span><el-input-number v-model="aiPaperForm.singleCount" :min="0" :max="50" controls-position="right" /></label>
            <label><span>多选题</span><el-input-number v-model="aiPaperForm.multipleCount" :min="0" :max="50" controls-position="right" /></label>
            <label><span>填空题</span><el-input-number v-model="aiPaperForm.fillCount" :min="0" :max="50" controls-position="right" /></label>
            <label><span>简答题</span><el-input-number v-model="aiPaperForm.shortCount" :min="0" :max="50" controls-position="right" /></label>
          </div>
        </section>

        <section class="ai-paper-section">
          <div class="ai-section-title">
            <strong>难度比例</strong>
            <span :class="{ 'is-warning': aiPaperDifficultyTotal !== 100 }">当前合计 {{ aiPaperDifficultyTotal }}%，需要等于 100%。</span>
          </div>
          <div class="ai-type-grid difficulty-ratio-grid">
            <label><span>简单</span><el-input-number v-model="aiPaperForm.easyRatio" :min="0" :max="100" controls-position="right" /><em>%</em></label>
            <label><span>中等</span><el-input-number v-model="aiPaperForm.mediumRatio" :min="0" :max="100" controls-position="right" /><em>%</em></label>
            <label><span>困难</span><el-input-number v-model="aiPaperForm.hardRatio" :min="0" :max="100" controls-position="right" /><em>%</em></label>
          </div>
        </section>

        <section class="ai-paper-section">
          <div class="ai-section-title">
            <strong>知识点</strong>
            <span>不选则按整门课程组卷；选择后会优先从关联知识点题目中挑选。</span>
          </div>
          <el-select v-model="aiPaperForm.knowledgeNodeIds" multiple filterable collapse-tags collapse-tags-tooltip clearable placeholder="请选择知识点范围">
            <el-option v-for="option in aiPaperKnowledgeOptions" :key="option.id" :label="option.label" :value="option.id">
              <div class="ai-course-option"><strong>{{ option.label }}</strong><span>{{ option.chapter }}</span></div>
            </el-option>
          </el-select>
          <p class="ai-paper-empty-hint" v-if="!aiPaperKnowledgeOptions.length">当前课程还没有可选知识点，也可以先按整门课程组卷。</p>
        </section>
      </el-form>
      <template #footer>
        <el-button @click="aiPaperDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="aiPaperGenerating" :disabled="aiPaperQuestionTotal <= 0 || aiPaperDifficultyTotal !== 100" @click="submitAiPaper">生成试卷</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="questionDetailVisible" title="学生端预览" width="760px" class="exam-detail-dialog student-preview-dialog">
      <div v-if="activeQuestion" class="student-question-preview">
        <header class="student-question-head">
          <div><span class="preview-index">第 1 题</span><span class="type-tag" :class="getTypeMeta(activeQuestion.type).className">{{ getTypeMeta(activeQuestion.type).label }}</span></div>
          <strong>{{ activeQuestion.score }} 分</strong>
        </header>
        <div class="student-question-stem" v-html="activeQuestion.stem"></div>
        <el-radio-group v-if="activeQuestion.type === 'single'" v-model="previewAnswer.single" class="student-option-list">
          <el-radio v-for="option in activeQuestion.options" :key="option" :value="option" border>{{ option }}</el-radio>
        </el-radio-group>
        <el-checkbox-group v-else-if="activeQuestion.type === 'multiple'" v-model="previewAnswer.multiple" class="student-option-list">
          <el-checkbox v-for="option in activeQuestion.options" :key="option" :value="option" border>{{ option }}</el-checkbox>
        </el-checkbox-group>
        <el-radio-group v-else-if="activeQuestion.type === 'judge'" v-model="previewAnswer.judge" class="student-option-list">
          <el-radio value="对" border>A. 对</el-radio>
          <el-radio value="错" border>B. 错</el-radio>
        </el-radio-group>
        <div v-else-if="activeQuestion.type === 'fill'" class="student-fill-list">
          <el-input v-for="(_, index) in previewFillAnswers" :key="index" v-model="previewFillAnswers[index]" :placeholder="`请输入第 ${index + 1} 空答案`">
            <template #prepend>第 {{ index + 1 }} 空</template>
          </el-input>
        </div>
        <el-input v-else v-model="previewAnswer.text" type="textarea" :rows="6" placeholder="请在此输入答案" />
        <div class="student-preview-note">预览模式 · 作答内容不会保存或提交</div>
      </div>
      <template #footer>
        <el-button @click="questionDetailVisible = false">关闭预览</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="paperDetailVisible" title="预览试卷" width="1180px" class="exam-detail-dialog paper-preview-dialog">
      <article v-if="activePaper" class="paper-preview-sheet paper-preview-sheet-dialog">
        <header class="paper-preview-header">
          <div>
            <h2>{{ activePaper.title }}</h2>
            <p>所属课程 {{ activePaper.course || '未设置' }} · 总题量 {{ activePaper.questionCount }}，总分值 {{ activePaperTotalScore }}</p>
          </div>
          <el-checkbox v-model="paperPreviewShowAnswers">显示答案</el-checkbox>
        </header>
        <section v-for="(group, groupIndex) in activePaperQuestionGroups" :key="group.type" class="paper-preview-group">
          <h3>{{ getSectionNumber(groupIndex) }}、{{ group.label }}（共{{ group.items.length }}题，{{ group.score }}分）</h3>
          <div v-for="question in group.items" :key="question.id" class="paper-preview-question">
            <div class="paper-preview-stem">
              <strong>{{ getPaperQuestionNumber(activePaper, question.id) }}.</strong>
              <div v-html="question.stem"></div>
              <em>（{{ question.score }}分）</em>
            </div>
            <div v-if="question.options.length" class="paper-preview-options">
              <span v-for="option in question.options" :key="option">{{ option }}</span>
            </div>
            <div v-if="paperPreviewShowAnswers" class="paper-preview-answer">
              <p><span>参考答案</span><strong>{{ question.answer || '暂无' }}</strong></p>
              <p><span>答案解析</span>{{ question.analysis || '暂无答案解析。' }}</p>
            </div>
          </div>
        </section>
        <el-empty v-if="!activePaper.questions.length" description="试卷中还没有题目" />
      </article>
      <template #footer>
        <el-button @click="paperDetailVisible = false">关闭</el-button>
        <el-button type="primary" @click="activePaper && editPaper(activePaper)">修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.exam-page {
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
  grid-template-columns: minmax(280px, 1.2fr) minmax(190px, 0.8fr) minmax(170px, 0.7fr) minmax(150px, 0.65fr) minmax(140px, 0.6fr) auto;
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
.exam-dialog :deep(.el-button--primary),
.exam-detail-dialog :deep(.el-button--primary),
.exam-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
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

.toolbar-tabs {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  flex: 1;
  min-height: 44px;
}

.toolbar-tabs button {
  height: 36px;
  padding: 0 18px;
  border: 1px solid #dce4f0;
  border-radius: 6px;
  background: #ffffff;
  color: #64748b;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s ease;
}

.toolbar-tabs button.active {
  border-color: #2fb8aa;
  background: #eaf7f5;
  color: #147c73;
}
.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 22px 24px;
  border-bottom: 1px solid #edf1f7;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.table-toolbar :deep(.el-button) {
  padding: 0 20px;
}

.table-toolbar :deep(.ai-paper-button) {
  border-color: #bdeee8;
  background: #eafaf8;
  color: #147c73;
}

.table-toolbar :deep(.ai-paper-button:hover) {
  border-color: #2fb8aa;
  background: #dff7f4;
  color: #0f6f67;
}
.exam-table {
  width: 100%;
  min-width: 1480px;
}

.exam-table :deep(.el-table__header th) {
  height: 56px;
  color: #14213d;
  background: #fbfcff;
  font-size: 14px;
  font-weight: 700;
}

.exam-table :deep(.el-table__row) {
  height: 64px;
}

.exam-table :deep(.el-table__cell) {
  color: #14213d;
  border-color: #edf1f7;
}

.question-cell,
.basket-question {
  display: flex;
  flex-direction: column;
  gap: 5px;
  max-width: 100%;
  overflow: hidden;
}

.question-cell :deep(p),
.basket-question :deep(p) {
  margin: 0;
  color: #14213d;
  font-size: 15px;
  line-height: 1.45;
  word-break: break-word;
  overflow-wrap: break-word;
}

.question-cell :deep(img),
.basket-question :deep(img) {
  max-width: 100%;
  height: auto;
  border-radius: 4px;
}

.question-cell span,
.basket-question span {
  color: #64748b;
  font-size: 12px;
  flex-shrink: 0;
}

.paper-type-list { display: flex; gap: 6px; flex-wrap: wrap; }
.paper-type-list span {
  padding: 3px 7px;
  border-radius: 4px;
  background: #eef4ff;
  color: #4f7cff;
  font-size: 12px;
}

.ai-paper-form {
  display: grid;
  gap: 18px;
}

.ai-paper-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px 18px;
}

.ai-paper-form :deep(.el-form-item) {
  margin-bottom: 0;
}

.ai-paper-form :deep(.el-form-item__label) {
  color: #14213d;
  font-weight: 700;
}

.ai-paper-form :deep(.el-select),
.ai-paper-form :deep(.el-input-number),
.ai-paper-form :deep(.el-input) {
  width: 100%;
}

.ai-paper-section {
  display: grid;
  gap: 12px;
  padding: 16px;
  border: 1px solid #edf1f7;
  border-radius: 8px;
  background: #fbfcff;
}

.ai-section-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.ai-section-title strong {
  color: #14213d;
  font-size: 15px;
}

.ai-section-title span {
  color: #64748b;
  font-size: 12px;
}

.ai-section-title span.is-warning {
  color: #c2410c;
  font-weight: 700;
}

.ai-type-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.difficulty-ratio-grid {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.ai-type-grid label {
  display: grid;
  grid-template-columns: minmax(52px, auto) minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  color: #42526e;
  font-size: 13px;
  font-weight: 700;
}

.ai-type-grid label em {
  color: #64748b;
  font-style: normal;
}

.ai-course-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.ai-course-option strong {
  color: #14213d;
  font-weight: 700;
}

.ai-course-option span {
  color: #94a3b8;
  font-size: 12px;
}

.ai-paper-empty-hint {
  margin: 0;
  color: #94a3b8;
  font-size: 12px;
}

.knowledge-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.knowledge-list span {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 8px;
  border: 1px solid #bdeee8;
  border-radius: 5px;
  background: #eafaf8;
  color: #13877d;
  font-size: 12px;
  font-weight: 700;
}

.type-tag,
.difficulty-tag,
.status-tag {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 66px;
  height: 26px;
  padding: 0 10px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 700;
}

.type-single { background: #eff6ff; color: #2563eb; }
.type-multiple { background: #eaf7f5; color: #147c73; }
.type-fill { background: #fff7ed; color: #c2410c; }
.type-judge { background: #f0fdf4; color: #15803d; }
.type-short { background: #fdf2f8; color: #be185d; }

.difficulty-easy { background: #ecfdf5; color: #047857; }
.difficulty-medium { background: #fff7ed; color: #c2410c; }
.difficulty-hard { background: #fff1f2; color: #e11d48; }

.success-rate-text {
  color: #147c73;
  font-weight: 700;
}

.status-draft { background: #f1f5f9; color: #64748b; }
.status-ready { background: #eaf7f5; color: #147c73; }
.status-published { background: #eff6ff; color: #1d4ed8; }

.table-actions {
  display: flex;
  justify-content: center;
  gap: 8px;
}

.table-actions :deep(.el-button) {
  min-width: 52px;
  height: 32px;
  margin-left: 0;
  border-radius: 5px;
  font-weight: 700;
}

.exam-pagination {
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

.exam-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: #2fb8aa;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.exam-pagination :deep(.el-select__wrapper),
.exam-pagination :deep(.el-input__wrapper) {
  height: 36px;
  min-height: 36px;
}

.question-form,
.paper-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

.question-form :deep(.el-form-item:nth-child(7)),
.question-form :deep(.el-form-item:nth-child(8)),
.question-form :deep(.el-form-item:nth-child(10)),
.paper-form :deep(.el-form-item:first-child) {
  grid-column: 1 / -1;
}

.question-form :deep(.el-input__wrapper),
.question-form :deep(.el-select__wrapper),
.question-form :deep(.el-textarea__inner),
.paper-form :deep(.el-input__wrapper),
.paper-form :deep(.el-select__wrapper) {
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.form-unit {
  margin-left: 8px;
  color: #64748b;
  font-size: 13px;
}

.question-editor-body {
  display: flex;
  flex-direction: column;
  gap: 22px;
}

.question-editor-tabs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
  padding: 16px 18px;
  border: 1px solid #edf1f7;
  border-radius: 10px;
  background: #fbfcff;
}

.question-editor-tabs span {
  margin-right: 6px;
  color: #64748b;
  font-size: 14px;
  font-weight: 700;
}

.question-editor-tabs button {
  min-width: 88px;
  height: 38px;
  border: 1px solid #d7deec;
  border-radius: 999px;
  background: #ffffff;
  color: #42526e;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s ease;
}

.question-editor-tabs button.active {
  border-color: #5f7cff;
  background: #6380ff;
  color: #ffffff;
  box-shadow: 0 8px 18px rgba(95, 124, 255, 0.22);
}

.question-editor-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.question-scope-line {
  display: grid;
  grid-template-columns: minmax(180px, 1fr) minmax(160px, 0.9fr) minmax(130px, 0.6fr) 120px;
  gap: 16px;
}

.scope-two-fields {
  grid-template-columns: minmax(220px, 1fr) minmax(200px, 1fr);
}

.question-editor-form :deep(.el-form-item) {
  margin-bottom: 0;
}

.question-editor-form :deep(.el-form-item__label) {
  color: #14213d;
  font-size: 14px;
  font-weight: 700;
}

.question-editor-form :deep(.el-input__wrapper),
.question-editor-form :deep(.el-select__wrapper),
.question-editor-form :deep(.el-textarea__inner) {
  border-radius: 6px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.editor-section {
  padding: 22px;
  border: 1px solid #edf1f7;
  border-radius: 10px;
  background: #ffffff;
}

.editor-section h3 {
  margin: 0 0 18px;
  color: #14213d;
  font-size: 16px;
  font-weight: 700;
}

.question-editor-shell {
  overflow: hidden;
  border: 1px solid #dce4f0;
  border-radius: 7px;
  background: #ffffff;
  --w-e-textarea-bg-color: #ffffff;
  --w-e-textarea-color: #14213d;
  --w-e-toolbar-bg-color: #fbfcff;
  --w-e-toolbar-color: #42526e;
  --w-e-toolbar-border-color: #dce4f0;
}

.question-editor-toolbar {
  border-bottom: 1px solid #dce4f0;
  position: relative;
  z-index: 2;
}

.question-editor-content {
  height: 210px;
  overflow-y: auto;
}

.choice-editor-list,
.fill-answer-list,
.judge-answer-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 20px;
}

.choice-editor-row,
.fill-answer-row {
  display: grid;
  grid-template-columns: 42px 1fr auto;
  align-items: center;
  gap: 12px;
}

.choice-letter {
  width: 38px;
  height: 38px;
  border: 1px solid #dce4f0;
  border-radius: 50%;
  background: #ffffff;
  color: #42526e;
  font-size: 15px;
  font-weight: 700;
  cursor: pointer;
}

.choice-letter.active,
.judge-answer-list button.active {
  border-color: #6380ff;
  background: #6380ff;
  color: #ffffff;
}

.choice-remove,
.link-add {
  border: 0;
  background: transparent;
  color: #3b82f6;
  font-weight: 700;
  cursor: pointer;
}

.choice-remove {
  color: #ef4444;
}

.link-add {
  align-self: flex-start;
  padding: 4px 0;
  font-size: 14px;
}

.fill-answer-row span {
  color: #42526e;
  font-weight: 700;
}

.judge-answer-list {
  flex-direction: row;
}

.judge-answer-list button {
  min-width: 86px;
  height: 42px;
  border: 1px solid #dce4f0;
  border-radius: 999px;
  background: #ffffff;
  color: #42526e;
  font-weight: 700;
  cursor: pointer;
}

.short-answer-input,
.analysis-input,
.answer-summary {
  margin-top: 20px;
}

.answer-summary {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid #edf1f7;
  border-radius: 8px;
  background: #fbfcff;
}

.answer-summary span {
  color: #64748b;
  font-weight: 700;
}

.answer-summary strong {
  color: #14213d;
  font-size: 16px;
}

.answer-summary em,
.question-tip {
  color: #94a3b8;
  font-size: 13px;
  font-style: normal;
}

.question-extra-grid {
  display: grid;
  grid-template-columns: minmax(320px, 1fr);
  gap: 16px;
}

.editor-actions-inline {
  display: flex;
  justify-content: flex-end;
  gap: 14px;
  padding-top: 4px;
}

.editor-actions-inline :deep(.el-button) {
  min-width: 88px;
  height: 44px;
  border-radius: 6px;
  font-weight: 700;
}

.paper-compose {
  display: grid;
  grid-template-columns: minmax(260px, 0.7fr) minmax(420px, 1.3fr);
  gap: 20px;
}

.paper-form {
  display: block;
}

.basket-panel {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
}

.basket-head {
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border-bottom: 1px solid #edf1f7;
  background: #fbfcff;
}

.basket-head strong {
  color: #14213d;
  font-size: 15px;
}

.basket-head span {
  min-width: 0;
  color: #64748b;
  font-size: 13px;
}

.basket-table :deep(.el-table__header th) {
  background: #fbfcff;
  color: #14213d;
  font-weight: 700;
}

.student-question-preview {
  min-height: 380px;
  padding: 8px 8px 2px;
}

.student-question-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 18px;
  border-bottom: 1px solid #edf1f7;
}

.student-question-head > div {
  display: flex;
  align-items: center;
  gap: 12px;
}

.student-question-head > strong {
  color: #6380ff;
  font-size: 16px;
}

.preview-index {
  color: #14213d;
  font-size: 16px;
  font-weight: 700;
}

.student-question-stem {
  padding: 28px 2px 20px;
  color: #14213d;
  font-size: 17px;
  font-weight: 600;
  line-height: 1.8;
}

.student-question-stem :deep(p) {
  margin: 0 0 10px;
}

.student-question-stem :deep(img) {
  max-width: 100%;
  height: auto;
}

.student-option-list {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 12px;
}

.student-option-list :deep(.el-radio),
.student-option-list :deep(.el-checkbox) {
  width: 100%;
  min-height: 48px;
  height: auto;
  margin: 0;
  padding: 12px 16px;
  border-radius: 8px;
}

.student-option-list :deep(.el-radio.is-bordered.is-checked),
.student-option-list :deep(.el-checkbox.is-bordered.is-checked) {
  border-color: #6380ff;
  background: #f4f6ff;
}

.student-fill-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.student-preview-note {
  margin-top: 28px;
  padding: 12px 14px;
  border-radius: 7px;
  background: #f8fafc;
  color: #94a3b8;
  font-size: 13px;
  text-align: center;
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

.detail-section-main,
.paper-question-list {
  grid-column: 1 / -1;
}

.detail-section h3,
.paper-question-list h3 {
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

.paper-preview-dialog :deep(.el-dialog__body) {
  max-height: 72vh;
  overflow-y: auto;
  background: #f4f7fb;
}

.paper-preview-sheet-dialog {
  width: 100%;
  min-height: 520px;
}

.paper-preview-sheet {
  padding: 32px 42px 44px;
  border: 1px solid #e8edf5;
  border-radius: 10px;
  background: #ffffff;
  color: #14213d;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.05);
  box-sizing: border-box;
}

.paper-preview-sheet > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding-bottom: 22px;
  border-bottom: 1px solid #e8edf5;
}

.paper-preview-sheet h2 { margin: 0 0 8px; font-size: 24px; }
.paper-preview-sheet > header p { margin: 0; color: #64748b; }
.paper-preview-group { margin-top: 26px; }
.paper-preview-group h3 { margin: 0 0 18px; font-size: 17px; }
.paper-preview-question { margin: 0 0 28px; }

.paper-preview-stem {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  line-height: 1.7;
}

.paper-preview-stem > strong,
.paper-preview-stem > em { flex-shrink: 0; }
.paper-preview-stem > div { flex: 1; }
.paper-preview-stem > div :deep(p) { margin: 0; }
.paper-preview-stem > div :deep(img) { max-width: 100%; height: auto; }
.paper-preview-stem > em { color: #64748b; font-style: normal; }

.paper-preview-options {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px 18px;
  margin: 12px 0 0 24px;
  color: #42526e;
}

.paper-preview-answer {
  margin: 16px 0 0 24px;
  padding: 14px 16px;
  border-radius: 7px;
  background: #f7fafc;
}

.paper-preview-answer p { display: flex; gap: 16px; margin: 5px 0; color: #42526e; line-height: 1.6; }
.paper-preview-answer p span { width: 66px; flex-shrink: 0; color: #94a3b8; }
.paper-preview-answer p strong { color: #2fb8aa; }
.paper-question-list {
  padding: 18px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
}

.paper-question-row {
  display: grid;
  grid-template-columns: 28px 1fr auto;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  border-bottom: 1px solid #edf1f7;
}

.paper-question-row:last-child {
  border-bottom: 0;
}

.paper-question-row span {
  color: #64748b;
  font-weight: 700;
}

.paper-question-row strong {
  color: #14213d;
  font-size: 14px;
}

.paper-question-row em {
  color: #64748b;
  font-style: normal;
  font-size: 12px;
}

:global(.exam-dialog .el-dialog),
:global(.exam-detail-dialog .el-dialog) {
  border-radius: 8px;
}

:global(.exam-dialog .el-dialog__header),
:global(.exam-detail-dialog .el-dialog__header) {
  padding: 20px 24px 14px;
  border-bottom: 1px solid #edf1f7;
  color: #14213d;
  font-weight: 700;
}

:global(.exam-dialog .el-dialog__body),
:global(.exam-detail-dialog .el-dialog__body) {
  padding: 22px 24px;
}

:global(.exam-dialog .el-dialog__footer),
:global(.exam-detail-dialog .el-dialog__footer) {
  padding: 12px 24px 20px;
}

@media (max-width: 1480px) {
  .filter-form {
    grid-template-columns: repeat(3, minmax(180px, 1fr));
  }

  .table-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }

  .toolbar-tabs {
    justify-content: flex-start;
  }
}

@media (max-width: 900px) {
  .exam-page { padding: 18px; }
  .filter-form,
  .question-form,
  .question-scope-line,
  .paper-form,
  .paper-compose,
  .ai-paper-grid,
  .ai-type-grid,
  .difficulty-ratio-grid,
  .detail-dialog-content,
  .paper-detail,
  .detail-info-grid {
    grid-template-columns: 1fr;
  }

  .toolbar-actions,
  .toolbar-tabs,
  .ai-section-title,
  .exam-pagination {
    align-items: stretch;
    flex-direction: column;
  }

  .toolbar-actions :deep(.el-button),
  .toolbar-tabs button,
  .filter-actions :deep(.el-button) {
    width: 100%;
    justify-content: center;
  }

  .filter-actions {
    width: 100%;
    flex-direction: column;
  }
}
</style>
