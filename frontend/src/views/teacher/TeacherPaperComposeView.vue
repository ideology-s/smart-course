<script setup lang="ts">
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { ArrowDown, ArrowUp, Check, Delete, EditPen, MagicStick, Rank, View } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import PaperComposeNav from '../../components/teacher/PaperComposeNav.vue'
import QuestionEditorFields from '../../components/teacher/QuestionEditorFields.vue'
import { getClasses, type TeachingClass } from '../../api/classes'
import { createQuestion, getQuestions } from '../../api/questions'
import { createExamPaper, deleteExamPaper } from '../../api/exams'

type QuestionType = 'single' | 'multiple' | 'fill' | 'judge' | 'short'
type Difficulty = 'easy' | 'medium' | 'hard'

interface PaperQuestion {
  id: number
  type: QuestionType
  stem: string
  score: number
  difficulty: Difficulty
  options: string[]
  answer: string
  analysis: string
  createdInPaper?: boolean
}

interface BankQuestion extends PaperQuestion {
  course?: string
  chapter?: string
}

const typeMeta: Record<QuestionType, { label: string; color: string }> = {
  single: { label: '单选题', color: '#4f7cff' },
  multiple: { label: '多选题', color: '#22a699' },
  fill: { label: '填空题', color: '#e67e22' },
  judge: { label: '判断题', color: '#16a34a' },
  short: { label: '简答题', color: '#d94688' },
}

const difficultyMeta: Record<Difficulty, string> = {
  easy: '简单',
  medium: '中等',
  hard: '困难',
}

const router = useRouter()
const route = useRoute()
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const props = withDefaults(defineProps<{ composeMode?: 'manual' | 'auto' }>(), {
  composeMode: 'manual',
})
const isAutoCompose = computed(() => props.composeMode === 'auto')

const editingPaper = (() => {
  if (isAutoCompose.value || !route.query.paperId) return null
  try {
    const stored = sessionStorage.getItem('teacher-edit-paper')
    const parsed = stored ? JSON.parse(stored) : null
    return parsed && String(parsed.id) === String(route.query.paperId)
      ? parsed as { id: number; title: string; course: string; questions: PaperQuestion[] }
      : null
  } catch {
    return null
  }
})()

const paperForm = reactive({
  title: editingPaper?.title ?? '新建试卷',
  course: editingPaper?.course ?? '',
  numberingMode: 'continuous',
  groupingMode: 'type',
})

const questions = ref<PaperQuestion[]>(editingPaper
  ? editingPaper.questions.map((question) => ({ ...question, options: [...question.options] }))
  : isAutoCompose.value
    ? []
    : [])

const activeQuestionId = ref(questions.value[0]?.id ?? 0)
const editingQuestionId = ref<number | null>(null)
const editingDraft = ref<PaperQuestion | null>(null)
const editingAnswerChoices = ref<string[]>([])
const editingFillAnswers = ref<string[]>([''])
const editingJudgeAnswer = ref('对')
const editingShortAnswer = ref('')
const isCreatingQuestion = ref(false)
const isEditingPaperTitle = ref(false)
const paperTitleInputRef = ref<HTMLInputElement | null>(null)
const questionBeforeCreateId = ref(1)
const choiceLetters = ['A', 'B', 'C', 'D', 'E', 'F']
const selectedOutlineIds = ref<number[]>([])
const outlineOperationMode = ref(false)
const isPaperPreview = ref(false)
const showPreviewAnswers = ref(false)
const finishDialogVisible = ref(false)
const savedDraftPaperId = ref<number | null>(null)
const saveNewQuestionsToBank = ref(true)
const bankDialogVisible = ref(false)
const bankKeyword = ref('')
const bankQuestions = ref<BankQuestion[]>([])
const classes = ref<TeachingClass[]>([])
const bankSelectedIds = ref<number[]>([])
const autoSelectedCourse = ref('')
const autoSettingsExpanded = ref(true)
const autoQuestionTypes = ref<QuestionType[]>([])
const autoSelectedChapters = ref<string[]>([])
const autoTypeSettings = reactive<Record<QuestionType, { count: number; score: number }>>({
  single: { count: 0, score: 2 },
  multiple: { count: 0, score: 4 },
  fill: { count: 0, score: 4 },
  judge: { count: 0, score: 2 },
  short: { count: 0, score: 10 },
})
const sectionNumbers = ['一', '二', '三', '四', '五', '六', '七', '八']
const activeQuestion = computed(() => questions.value.find((item) => item.id === activeQuestionId.value) ?? null)
const totalScore = computed(() => questions.value.reduce((sum, item) => sum + Number(item.score), 0))
const newPaperQuestions = computed(() => questions.value.filter((item) => item.createdInPaper))
const questionGroups = computed(() => {
  if (paperForm.groupingMode === 'none') {
    return questions.value.length
      ? [{
          type: 'all' as const,
          label: '全部题目',
          items: questions.value,
          score: totalScore.value,
        }]
      : []
  }

  return (Object.keys(typeMeta) as QuestionType[])
    .map((type) => {
      const items = questions.value.filter((question) => question.type === type)
      return {
        type,
        label: typeMeta[type].label,
        items,
        score: items.reduce((sum, item) => sum + Number(item.score), 0),
      }
    })
    .filter((group) => group.items.length)
})
const filteredBankQuestions = computed(() => {
  const keyword = bankKeyword.value.trim().toLowerCase()
  return bankQuestions.value.filter((question) => !keyword
    || [question.stem, question.course ?? '', question.chapter ?? ''].some((value) => value.toLowerCase().includes(keyword)))
})
const autoCourseOptions = computed(() => Array.from(new Set(
  bankQuestions.value.map((question) => question.course).filter((course): course is string => Boolean(course)),
)))
const parseCourseInfo = (cls: TeachingClass) => {
  if (cls.courseInfo) return cls.courseInfo
  try { return JSON.parse(cls.courseInfoJson || '{}') as Record<string, unknown> } catch { return {} }
}
const classCourseName = (cls: TeachingClass) => String(parseCourseInfo(cls).courseName || cls.className)
const paperCourseOptions = computed(() => Array.from(new Set(classes.value.map(classCourseName))))
const autoChapterOptions = computed(() => Array.from(new Set(
  bankQuestions.value
    .filter((question) => question.course === autoSelectedCourse.value)
    .map((question) => question.chapter)
    .filter((chapter): chapter is string => Boolean(chapter)),
)))
const autoAvailableCounts = computed<Record<QuestionType, number>>(() => {
  const counts: Record<QuestionType, number> = {
    single: 0,
    multiple: 0,
    fill: 0,
    judge: 0,
    short: 0,
  }
  if (!autoSelectedCourse.value || !autoSelectedChapters.value.length) return counts

  bankQuestions.value.forEach((question) => {
    if (question.course === autoSelectedCourse.value
      && autoSelectedChapters.value.includes(question.chapter ?? '')) {
      counts[question.type] += 1
    }
  })
  return counts
})
const autoAvailableTotal = computed(() => Object.values(autoAvailableCounts.value)
  .reduce((sum, count) => sum + count, 0))
const autoTotalQuestionCount = computed(() => autoQuestionTypes.value
  .reduce((sum, type) => sum + autoTypeSettings[type].count, 0))
const autoTotalScore = computed(() => autoQuestionTypes.value
  .reduce((sum, type) => sum + autoTypeSettings[type].count * autoTypeSettings[type].score, 0))

const normalizeAutoTypeCounts = () => {
  const counts = autoAvailableCounts.value
  ;(Object.keys(autoTypeSettings) as QuestionType[]).forEach((type) => {
    if (!autoQuestionTypes.value.includes(type)) {
      autoTypeSettings[type].count = 0
      return
    }
    const available = counts[type]
    if (available === 0) {
      autoTypeSettings[type].count = 0
    } else if (autoTypeSettings[type].count > available) {
      autoTypeSettings[type].count = available
    } else if (autoTypeSettings[type].count < 1) {
      autoTypeSettings[type].count = 1
    }
  })
}

watch([autoAvailableCounts, autoQuestionTypes], normalizeAutoTypeCounts, { deep: true })

const questionNumber = (id: number) => {
  const question = questions.value.find((item) => item.id === id)
  if (!question) return 0
  if (paperForm.numberingMode === 'type') {
    return questions.value.filter((item) => item.type === question.type).findIndex((item) => item.id === id) + 1
  }
  return questions.value.findIndex((item) => item.id === id) + 1
}
const getSectionNumber = (index: number) => sectionNumbers[index] ?? String(index + 1)
const getTypeLabel = (type: QuestionType) => typeMeta[type].label
const getDifficultyLabel = (difficulty: Difficulty) => difficultyMeta[difficulty]
const getOutlineStem = (stem: string) => {
  const container = document.createElement('div')
  container.innerHTML = stem
  return (container.textContent ?? '').replace(/\s+/g, ' ').trim() || '未填写题目内容'
}

const startPaperTitleEdit = () => {
  if (isPaperPreview.value || isEditingPaperTitle.value) return
  discardCurrentEdit()
  isEditingPaperTitle.value = true
  nextTick(() => {
    paperTitleInputRef.value?.focus()
    paperTitleInputRef.value?.select()
  })
}

const finishPaperTitleEdit = () => {
  paperForm.title = paperForm.title.trim() || '新建试卷'
  isEditingPaperTitle.value = false
}

const handleAutoCourseChange = () => {
  paperForm.course = autoSelectedCourse.value
  autoSelectedChapters.value = []
}

const updateAutoTypeSetting = (type: QuestionType, field: 'count' | 'score', value: string | number) => {
  if (field === 'count') {
    const available = autoAvailableCounts.value[type]
    autoTypeSettings[type].count = available === 0
      ? 0
      : Math.min(available, Math.max(1, Math.round(Number(value) || 1)))
    return
  }
  autoTypeSettings[type].score = Math.min(100, Math.max(1, Math.round(Number(value) || 1)))
}

const generateQuestionsAutomatically = () => {
  discardCurrentEdit()
  loadBankQuestions()
  if (!autoSelectedCourse.value) {
    showTeacherToast?.('请先选择选题课程')
    return
  }
  if (!autoSelectedChapters.value.length) {
    showTeacherToast?.('请至少选择一个选题章节')
    return
  }
  if (!autoQuestionTypes.value.length) {
    showTeacherToast?.('请至少选择一种题型')
    return
  }

  const generated: PaperQuestion[] = []
  const shortages: string[] = []
  let nextId = 1

  autoQuestionTypes.value.forEach((type) => {
    const setting = autoTypeSettings[type]
    const candidates = bankQuestions.value.filter((question) => question.course === autoSelectedCourse.value
      && question.type === type
      && autoSelectedChapters.value.includes(question.chapter ?? ''))
    const selected = candidates.slice(0, setting.count)
    if (selected.length < setting.count) {
      shortages.push(`${typeMeta[type].label}仅找到${selected.length}/${setting.count}题`)
    }
    selected.forEach((question) => {
      generated.push({
        id: nextId++,
        type: question.type,
        stem: question.stem,
        score: setting.score,
        difficulty: question.difficulty,
        options: [...question.options],
        answer: question.answer,
        analysis: question.analysis,
      })
    })
  })

  if (!generated.length) {
    showTeacherToast?.('题库中没有符合当前条件的题目')
    return
  }

  questions.value = generated
  activeQuestionId.value = questions.value[0]?.id ?? 0
  selectedOutlineIds.value = []
  showTeacherToast?.(shortages.length
    ? `已生成 ${generated.length} 题；${shortages.join('，')}`
    : `已按设置生成 ${generated.length} 道题`)
}

const startQuestionEdit = (question: PaperQuestion, creating = false) => {
  editingQuestionId.value = question.id
  editingDraft.value = {
    ...question,
    options: question.options.map((option, index) => option.replace(new RegExp(`^${choiceLetters[index]}[.、]\\s*`), '')),
  }
  editingAnswerChoices.value = question.answer.split('').filter((item) => /^[A-Z]$/.test(item))
  editingFillAnswers.value = question.type === 'fill' ? question.answer.split(/[;；]/).filter(Boolean) : ['']
  editingJudgeAnswer.value = question.type === 'judge' ? question.answer : '对'
  editingShortAnswer.value = question.type === 'short' ? question.answer : ''
  isCreatingQuestion.value = creating
}

const addQuestion = (type: QuestionType) => {
  discardCurrentEdit()
  const id = Math.max(0, ...questions.value.map((item) => item.id)) + 1
  const isChoice = type === 'single' || type === 'multiple'
  questionBeforeCreateId.value = activeQuestionId.value
  const question: PaperQuestion = {
    id,
    type,
    stem: '',
    score: type === 'short' ? 10 : 5,
    difficulty: 'easy',
    options: isChoice ? ['选项一', '选项二', '选项三', '选项四'] : [],
    answer: type === 'judge' ? '对' : '',
    analysis: '',
    createdInPaper: true,
  }
  questions.value.push(question)
  activeQuestionId.value = id
  startQuestionEdit(question, true)
}

const saveQuestionEdit = () => {
  const draft = editingDraft.value
  if (!draft || editingQuestionId.value === null) return
  if (!draft.stem.trim()) {
    showTeacherToast?.('请输入题目内容')
    return
  }
  if ((draft.type === 'single' || draft.type === 'multiple') && !editingAnswerChoices.value.length) {
    showTeacherToast?.('请设置正确答案')
    return
  }
  const nonChoiceAnswer = draft.type === 'fill'
    ? editingFillAnswers.value.map((item) => item.trim()).filter(Boolean).join(';')
    : draft.type === 'judge'
      ? editingJudgeAnswer.value
      : editingShortAnswer.value.trim()
  if (draft.type !== 'single' && draft.type !== 'multiple' && !nonChoiceAnswer) {
    showTeacherToast?.('请输入参考答案')
    return
  }
  const target = questions.value.find((item) => item.id === editingQuestionId.value)
  if (!target) return
  const options = draft.type === 'single' || draft.type === 'multiple'
    ? draft.options.map((option, index) => `${choiceLetters[index]}. ${option.trim()}`)
    : []
  Object.assign(target, {
    ...draft,
    stem: draft.stem.trim(),
    options,
    answer: draft.type === 'single' || draft.type === 'multiple'
      ? editingAnswerChoices.value.slice().sort().join('')
      : nonChoiceAnswer,
    analysis: draft.analysis.trim() || '暂无答案解析。',
  })
  editingQuestionId.value = null
  editingDraft.value = null
  editingAnswerChoices.value = []
  editingFillAnswers.value = ['']
  editingJudgeAnswer.value = '对'
  editingShortAnswer.value = ''
  isCreatingQuestion.value = false
  showTeacherToast?.('题目已保存')
}

const cancelQuestionEdit = () => {
  if (isCreatingQuestion.value && editingQuestionId.value !== null) {
    questions.value = questions.value.filter((item) => item.id !== editingQuestionId.value)
    activeQuestionId.value = questions.value.some((item) => item.id === questionBeforeCreateId.value)
      ? questionBeforeCreateId.value
      : questions.value[0]?.id ?? 0
  }
  editingQuestionId.value = null
  editingDraft.value = null
  editingAnswerChoices.value = []
  editingFillAnswers.value = ['']
  editingJudgeAnswer.value = '对'
  editingShortAnswer.value = ''
  isCreatingQuestion.value = false
}

const discardCurrentEdit = () => {
  if (editingQuestionId.value !== null) cancelQuestionEdit()
}

const selectQuestion = (id: number) => {
  if (editingQuestionId.value !== null) discardCurrentEdit()
  if (questions.value.some((item) => item.id === id)) activeQuestionId.value = id
}

const toggleOutlineQuestion = (id: number, checked: boolean) => {
  discardCurrentEdit()
  if (!questions.value.some((item) => item.id === id)) return
  selectedOutlineIds.value = checked
    ? Array.from(new Set([...selectedOutlineIds.value, id]))
    : selectedOutlineIds.value.filter((item) => item !== id)
}

const toggleOutlineGroup = (items: PaperQuestion[], checked: boolean) => {
  discardCurrentEdit()
  const existingIds = new Set(questions.value.map((item) => item.id))
  const ids = items.map((item) => item.id).filter((id) => existingIds.has(id))
  selectedOutlineIds.value = checked
    ? Array.from(new Set([...selectedOutlineIds.value, ...ids]))
    : selectedOutlineIds.value.filter((id) => !ids.includes(id))
}

const isOutlineGroupSelected = (items: PaperQuestion[]) => items.length > 0
  && items.every((item) => selectedOutlineIds.value.includes(item.id))

const batchDeleteQuestions = () => {
  discardCurrentEdit()
  if (!selectedOutlineIds.value.length) return
  questions.value = questions.value.filter((item) => !selectedOutlineIds.value.includes(item.id))
  selectedOutlineIds.value = []
  activeQuestionId.value = questions.value[0]?.id ?? 0
  showTeacherToast?.('已批量移除题目')
}

const exitOutlineOperation = () => {
  discardCurrentEdit()
  selectedOutlineIds.value = []
  outlineOperationMode.value = false
}

const enterOutlineOperation = () => {
  discardCurrentEdit()
  outlineOperationMode.value = true
}

const loadBankQuestions = async () => {
  try {
    const response = await getQuestions({ page: 1, pageSize: 999 })
    bankQuestions.value = (response.data.records || []).map((question) => {
      const cls = classes.value.find((item) => item.id === question.classId)
      const info = cls ? parseCourseInfo(cls) : {}
      const nodes = Array.isArray(info.catalogNodes) ? info.catalogNodes as Array<{ id?: number; title?: string }> : []
      let options: string[] = []
      let answer = ''
      try { options = JSON.parse(question.optionsJson || '[]') } catch { options = [] }
      try { answer = JSON.parse(question.answerJson || '""') } catch { answer = '' }
      const typeMap: Record<string, QuestionType> = {
        SINGLE: 'single', MULTIPLE: 'multiple', FILL: 'fill', SHORT: 'short',
      }
      const difficultyMap: Record<string, Difficulty> = {
        EASY: 'easy', MEDIUM: 'medium', HARD: 'hard',
      }
      return {
        id: question.id,
        type: typeMap[question.questionType] || 'single',
        stem: question.stem,
        score: Number(question.score),
        difficulty: difficultyMap[question.difficulty] || 'easy',
        options,
        answer,
        analysis: question.analysis || '',
        course: String(info.courseName || cls?.className || ''),
        chapter: nodes.find((node) => node.id === question.catalogNodeId)?.title || '整门课程',
      }
    })
  } catch {
    bankQuestions.value = []
  }
}

onMounted(async () => {
  try {
    const response = await getClasses({ page: 1, pageSize: 100 })
    classes.value = response.data.records || []
    if (!paperForm.course) paperForm.course = paperCourseOptions.value[0] ?? ''
  } finally {
    await loadBankQuestions()
  }
})

const openBankDialog = () => {
  discardCurrentEdit()
  void loadBankQuestions()
  bankSelectedIds.value = []
  bankKeyword.value = ''
  bankDialogVisible.value = true
}

const handleBankSelectionChange = (rows: BankQuestion[]) => {
  bankSelectedIds.value = rows.map((row) => row.id)
}

const addQuestionsFromBank = () => {
  const selected = bankQuestions.value.filter((question) => bankSelectedIds.value.includes(question.id))
  selected.forEach((question) => {
    if (questions.value.some((item) => item.id === question.id)) return
    questions.value.push({
      id: question.id,
      type: question.type,
      stem: question.stem,
      score: question.score,
      difficulty: question.difficulty,
      options: [...question.options],
      answer: question.answer,
      analysis: question.analysis,
    })
  })
  activeQuestionId.value = questions.value.at(-1)?.id ?? activeQuestionId.value
  bankDialogVisible.value = false
  showTeacherToast?.(`已从题库加入 ${selected.length} 道题`)
}

const handleSmartImport = () => {
  discardCurrentEdit()
  showTeacherToast?.('智能导入功能待接入题目文件')
}

const togglePaperPreview = () => {
  discardCurrentEdit()
  isPaperPreview.value = !isPaperPreview.value
  if (isPaperPreview.value) showPreviewAnswers.value = false
}

const scrollToPreviewQuestion = (id: number) => {
  activeQuestionId.value = id
  const target = document.getElementById(`paper-preview-question-${id}`)
  if (!target) return
  const top = target.getBoundingClientRect().top + window.scrollY - 24
  window.scrollTo({ top, behavior: 'smooth' })
}

const removeQuestion = () => {
  const index = questions.value.findIndex((item) => item.id === activeQuestionId.value)
  if (index < 0) return
  questions.value.splice(index, 1)
  activeQuestionId.value = questions.value[Math.min(index, questions.value.length - 1)]?.id ?? 0
  showTeacherToast?.('题目已从试卷中移除')
}

const moveQuestion = (offset: number) => {
  const index = questions.value.findIndex((item) => item.id === activeQuestionId.value)
  const target = index + offset
  if (index < 0 || target < 0 || target >= questions.value.length) return
  const next = [...questions.value]
  const [item] = next.splice(index, 1)
  next.splice(target, 0, item)
  questions.value = next
}

const saveDraft = async () => {
  discardCurrentEdit()
  const saved = await persistPaper('DRAFT')
  if (saved) showTeacherToast?.(`“${paperForm.title}”草稿已保存，共 ${questions.value.length} 题`)
}

const openFinishDialog = () => {
  discardCurrentEdit()
  saveNewQuestionsToBank.value = newPaperQuestions.value.length > 0
  finishDialogVisible.value = true
}

async function persistPaper(generateType: 'DRAFT' | 'MANUAL') {
  const selectedClass = classes.value.find((cls) => classCourseName(cls) === paperForm.course)
  if (!selectedClass) {
    showTeacherToast?.('请选择有效的所属课程')
    return false
  }
  if (!questions.value.length) {
    showTeacherToast?.('请至少添加一道题目')
    return false
  }

  try {
    const userJson = localStorage.getItem('user')
    const createdBy = userJson ? Number(JSON.parse(userJson).id) || 1 : 1
    const typeMap: Record<QuestionType, string> = {
      single: 'SINGLE', multiple: 'MULTIPLE', fill: 'FILL', judge: 'SINGLE', short: 'SHORT',
    }
    const difficultyMap: Record<Difficulty, string> = {
      easy: 'EASY', medium: 'MEDIUM', hard: 'HARD',
    }
    for (const question of newPaperQuestions.value) {
      const response = await createQuestion({
        classId: selectedClass.id,
        questionType: typeMap[question.type],
        stem: question.stem,
        options: question.options,
        answer: question.answer,
        analysis: question.analysis,
        difficulty: difficultyMap[question.difficulty],
        score: question.score,
        knowledgeNodeIds: [],
        createdBy,
      })
      question.id = response.data.id
      question.createdInPaper = false
    }
    if (savedDraftPaperId.value) {
      await deleteExamPaper(savedDraftPaperId.value)
      savedDraftPaperId.value = null
    }
    const response = await createExamPaper({
      classId: selectedClass.id,
      paperTitle: paperForm.title.trim() || '未命名试卷',
      totalScore: totalScore.value,
      durationMinutes: 60,
      generateType,
      questions: questions.value.map((question, index) => ({
        id: question.id,
        questionScore: question.score,
        sortOrder: index + 1,
      })),
      createdBy,
    })
    if (generateType === 'DRAFT') savedDraftPaperId.value = response.data.id
    return true
  } catch {
    showTeacherToast?.(generateType === 'DRAFT' ? '草稿保存失败，请重试' : '试卷保存失败，请重试')
    return false
  }
}

const finishCompose = async () => {
  const saved = await persistPaper('MANUAL')
  if (saved) {
    finishDialogVisible.value = false
    showTeacherToast?.('试卷已保存到题库组卷')
    router.push({ path: '/teacher/exams', query: { tab: 'papers' } })
  }
}
</script>

<template>
  <div class="compose-page">
    <header class="compose-page-head">
      <PaperComposeNav :active="isAutoCompose ? 'auto' : 'manual'" />
      <div class="head-actions">
        <el-button :icon="View" @click="togglePaperPreview">{{ isPaperPreview ? '退出预览' : '预览试卷' }}</el-button>
        <el-button @click="saveDraft">保存草稿</el-button>
        <el-button type="primary" :icon="Check" @click="openFinishDialog">完成组卷</el-button>
      </div>
    </header>

    <section v-if="!isPaperPreview" class="paper-settings">
      <div class="paper-title-line">
        <div class="paper-title-editor" @dblclick="startPaperTitleEdit">
          <input
            v-if="isEditingPaperTitle"
            ref="paperTitleInputRef"
            v-model="paperForm.title"
            class="paper-title-input"
            aria-label="试卷名称"
            maxlength="50"
            @blur="finishPaperTitleEdit"
            @keyup.enter="finishPaperTitleEdit"
          />
          <h2 v-else class="paper-title-display">{{ paperForm.title }}</h2>
        </div>
        <span>{{ questions.length }} 题 · {{ totalScore }} 分</span>
      </div>
      <div class="setting-grid">
        <template v-if="!isAutoCompose">
          <label>所属课程</label>
          <el-select v-model="paperForm.course" placeholder="请选择所属课程" @change="discardCurrentEdit">
            <el-option v-for="course in paperCourseOptions" :key="course" :label="course" :value="course" />
          </el-select>
        </template>
        <label>题目序号</label>
        <el-radio-group v-model="paperForm.numberingMode" @change="discardCurrentEdit">
          <el-radio value="continuous">连续编号</el-radio>
          <el-radio value="type">按题型编号</el-radio>
        </el-radio-group>
        <label>题型设置</label>
        <el-radio-group v-model="paperForm.groupingMode" @change="discardCurrentEdit">
          <el-radio value="type">按题型归类</el-radio>
          <el-radio value="none">不按题型归类</el-radio>
        </el-radio-group>
      </div>
    </section>

    <div v-if="!isPaperPreview" class="compose-workspace">
      <aside class="question-outline">
        <div class="outline-summary">
          <span>题量 {{ questions.length }} · 总分 {{ totalScore }}</span>
          <el-button v-if="outlineOperationMode" text type="primary" @click="exitOutlineOperation">退出操作</el-button>
          <el-button v-else text type="primary" @click="enterOutlineOperation">批量操作</el-button>
        </div>
        <div v-if="outlineOperationMode" class="outline-batch-actions">
          <el-button round size="small" :disabled="!selectedOutlineIds.length" @click="batchDeleteQuestions">批量删除</el-button>
        </div>
        <div v-if="questionGroups.length" class="outline-groups">
          <section v-for="(group, groupIndex) in questionGroups" :key="group.type" class="outline-group">
            <header>
              <div>
                <el-checkbox
                  v-if="outlineOperationMode"
                  :model-value="isOutlineGroupSelected(group.items)"
                  @change="toggleOutlineGroup(group.items, Boolean($event))"
                />
                <strong>{{ getSectionNumber(groupIndex) }}、{{ group.label }}</strong>
              </div>
              <span>共{{ group.items.length }}题，{{ group.score }}分</span>
            </header>
            <button v-if="group.type !== 'all'" class="type-note" type="button">设置题型说明</button>
            <div
              v-for="question in group.items"
              :key="question.id"
              class="outline-question"
              :class="{ active: activeQuestionId === question.id, 'without-checkbox': !outlineOperationMode }"
            >
              <el-checkbox
                v-if="outlineOperationMode"
                :model-value="selectedOutlineIds.includes(question.id)"
                @change="toggleOutlineQuestion(question.id, Boolean($event))"
              />
              <button type="button" @click="selectQuestion(question.id)">
                <span class="outline-question-main">
                  <strong>{{ questionNumber(question.id) }}</strong>
                  <span>{{ getOutlineStem(question.stem) }}</span>
                </span>
                <em>{{ question.score }}分</em>
              </button>
            </div>
          </section>
        </div>
        <el-empty v-else description="还没有题目" :image-size="80" />
      </aside>

      <main class="question-stage">
        <section v-if="!isAutoCompose" class="add-question-bar">
          <div class="add-bar-title"><strong>添加题目</strong><span>选择题型后在当前试卷末尾新增</span></div>
          <div class="type-buttons">
            <el-button v-for="(meta, type) in typeMeta" :key="type" round @click="addQuestion(type)">{{ meta.label }}</el-button>
          </div>
          <div class="add-bar-links">
            <el-button text type="primary" @click="handleSmartImport">智能导入</el-button>
            <el-button text type="primary" @click="openBankDialog">从题库选题</el-button>
          </div>
        </section>

        <section v-else class="auto-rule-panel">
          <div class="auto-rule-head">
            <div>
              <strong>自动组卷设置</strong>
              <span>先选择课程和章节，再为每种题型设置题数与分值</span>
            </div>
            <div class="auto-rule-head-actions">
              <span class="auto-rule-total">预计 {{ autoTotalQuestionCount }} 题 · {{ autoTotalScore }} 分</span>
              <el-button
                text
                :icon="autoSettingsExpanded ? ArrowUp : ArrowDown"
                @click="autoSettingsExpanded = !autoSettingsExpanded"
              >
                {{ autoSettingsExpanded ? '收起' : '展开' }}
              </el-button>
            </div>
          </div>

          <div v-show="autoSettingsExpanded" class="auto-rule-body">
            <div class="auto-scope-row">
              <div class="auto-field">
                <label>选题课程</label>
                <el-select v-model="autoSelectedCourse" placeholder="请选择题目所属课程" @change="handleAutoCourseChange">
                  <el-option v-for="course in autoCourseOptions" :key="course" :label="course" :value="course" />
                </el-select>
              </div>
              <div class="auto-field">
                <label>选题章节</label>
                <el-select
                  v-model="autoSelectedChapters"
                  multiple
                  collapse-tags
                  collapse-tags-tooltip
                  :disabled="!autoSelectedCourse"
                  :placeholder="autoSelectedCourse ? '请选择题目所属章节' : '请先选择课程'"
                >
                  <el-option v-for="chapter in autoChapterOptions" :key="chapter" :label="chapter" :value="chapter" />
                </el-select>
              </div>
            </div>

            <div class="auto-rule-section">
              <label>选择题型</label>
              <el-checkbox-group v-model="autoQuestionTypes" class="auto-type-selector">
                <el-checkbox-button v-for="(meta, type) in typeMeta" :key="type" :value="type">
                  <span class="auto-type-option">
                    {{ meta.label }}
                    <em>{{ autoAvailableCounts[type] }}</em>
                  </span>
                </el-checkbox-button>
              </el-checkbox-group>
            </div>

            <div v-if="autoQuestionTypes.length" class="auto-type-settings">
              <div class="auto-type-setting-head">
                <span>题型</span>
                <span>题库可用</span>
                <span>题目数量</span>
                <span>每题分值</span>
                <span>小计</span>
              </div>
              <div v-for="type in autoQuestionTypes" :key="type" class="auto-type-setting-row">
                <strong>{{ typeMeta[type].label }}</strong>
                <span class="auto-available-count">
                  {{ autoAvailableCounts[type] }} 题
                </span>
                <el-input
                  :model-value="String(autoTypeSettings[type].count)"
                  inputmode="numeric"
                  @input="updateAutoTypeSetting(type, 'count', $event)"
                />
                <el-input
                  :model-value="String(autoTypeSettings[type].score)"
                  inputmode="numeric"
                  @input="updateAutoTypeSetting(type, 'score', $event)"
                />
                <span>{{ autoTypeSettings[type].count * autoTypeSettings[type].score }} 分</span>
              </div>
            </div>
            <el-empty v-else description="请先选择需要生成的题型" :image-size="54" />

            <div class="auto-rule-footer">
              <span>
                当前范围共 {{ autoAvailableTotal }} 道题；系统将按各题型配置依次抽取。
              </span>
              <el-button type="primary" :icon="MagicStick" @click="generateQuestionsAutomatically">生成试卷</el-button>
            </div>
          </div>
        </section>

        <section v-if="activeQuestion" class="question-preview-panel">
          <header class="question-preview-head">
            <div>
              <strong>{{ questionNumber(activeQuestion.id) }}</strong>
              <span>{{ typeMeta[activeQuestion.type].label }}</span>
              <span>{{ difficultyMeta[editingDraft?.difficulty ?? activeQuestion.difficulty] }}</span>
              <em v-if="editingQuestionId === activeQuestion.id">正在编辑</em>
            </div>
            <div v-if="editingQuestionId !== activeQuestion.id" class="question-actions">
              <strong class="question-score">{{ activeQuestion.score }} 分</strong>
              <el-button text type="primary" :icon="EditPen" @click="startQuestionEdit(activeQuestion)">编辑</el-button>
              <el-button text :icon="Rank" @click="moveQuestion(-1)">上移</el-button>
              <el-button text :icon="Rank" @click="moveQuestion(1)">下移</el-button>
              <el-button text type="danger" :icon="Delete" @click="removeQuestion">删除</el-button>
            </div>
          </header>
          <div v-if="editingQuestionId === activeQuestion.id && editingDraft" class="question-edit-form">
            <el-form label-position="top">
              <QuestionEditorFields
                :type="editingDraft.type"
                v-model:stem="editingDraft.stem"
                v-model:difficulty="editingDraft.difficulty"
                v-model:score="editingDraft.score"
                v-model:options="editingDraft.options"
                v-model:answer-choices="editingAnswerChoices"
                v-model:fill-answers="editingFillAnswers"
                v-model:judge-answer="editingJudgeAnswer"
                v-model:short-answer="editingShortAnswer"
                v-model:analysis="editingDraft.analysis"
              />
            </el-form>
            <div class="question-edit-actions">
              <el-button @click="cancelQuestionEdit">取消</el-button>
              <el-button type="primary" :icon="Check" @click="saveQuestionEdit">保存题目</el-button>
            </div>
          </div>
          <div v-else class="question-content">
            <div class="preview-question-stem" v-html="activeQuestion.stem"></div>
            <div v-if="activeQuestion.options.length" class="preview-options">
              <div v-for="option in activeQuestion.options" :key="option">{{ option }}</div>
            </div>
            <div class="answer-block">
              <p><span>参考答案</span><strong>{{ activeQuestion.answer }}</strong></p>
              <p><span>答案解析</span>{{ activeQuestion.analysis }}</p>
              <p><span>题目难度</span>{{ difficultyMeta[activeQuestion.difficulty] }}</p>
            </div>
          </div>
        </section>
        <el-empty v-else class="question-preview-panel" description="请先添加一道题目" />
      </main>
    </div>

    <div v-if="isPaperPreview" class="paper-preview-workspace">
      <aside class="paper-preview-outline">
        <div class="preview-outline-summary">题量 {{ questions.length }} · 总分 {{ totalScore }}</div>
        <section v-for="(group, groupIndex) in questionGroups" :key="group.type" class="preview-outline-group">
          <h3>{{ getSectionNumber(groupIndex) }}、{{ group.label }} <span>共{{ group.items.length }}题，{{ group.score }}分</span></h3>
          <button
            v-for="question in group.items"
            :key="question.id"
            type="button"
            :class="{ active: activeQuestionId === question.id }"
            @click="scrollToPreviewQuestion(question.id)"
          >
            <strong>{{ questionNumber(question.id) }}</strong>
            <span>{{ getOutlineStem(question.stem) }}</span>
            <em>{{ question.score }}分</em>
          </button>
        </section>
      </aside>
      <article class="paper-preview-sheet">
        <header class="paper-preview-header">
          <div>
            <h2>{{ paperForm.title }}</h2>
            <p>总题量 {{ questions.length }}，总分值 {{ totalScore }}</p>
          </div>
          <el-checkbox v-model="showPreviewAnswers">显示答案</el-checkbox>
        </header>
        <section v-for="(group, groupIndex) in questionGroups" :key="group.type" class="paper-preview-group">
          <h3>{{ getSectionNumber(groupIndex) }}、{{ group.label }}（共{{ group.items.length }}题，{{ group.score }}分）</h3>
          <div
            v-for="question in group.items"
            :id="`paper-preview-question-${question.id}`"
            :key="question.id"
            class="paper-preview-question"
          >
            <div class="paper-preview-stem">
              <strong>{{ questionNumber(question.id) }}.</strong>
              <div v-html="question.stem"></div>
              <em>（{{ question.score }}分）</em>
            </div>
            <div v-if="question.options.length" class="paper-preview-options">
              <span v-for="option in question.options" :key="option">{{ option }}</span>
            </div>
            <div v-if="showPreviewAnswers" class="paper-preview-answer">
              <p><span>参考答案</span><strong>{{ question.answer }}</strong></p>
              <p><span>答案解析</span>{{ question.analysis }}</p>
            </div>
          </div>
        </section>

        <el-empty v-if="!questions.length" description="试卷中还没有题目" />
      </article>
    </div>

    <el-dialog v-model="finishDialogVisible" title="完成组卷" width="520px" class="finish-compose-dialog">
      <div class="finish-summary">
        <strong>{{ paperForm.title }}</strong>
        <span>共 {{ questions.length }} 题 · 满分 {{ totalScore }} 分</span>
      </div>
      <el-checkbox v-model="saveNewQuestionsToBank" disabled class="save-to-bank-checkbox">
        <template v-if="newPaperQuestions.length">
          本次新建的 {{ newPaperQuestions.length }} 道题将同步加入题库
        </template>
        <template v-else>本次没有新建题目，无需同步到题库</template>
      </el-checkbox>
      <p class="finish-hint">从题库选择的题目不会重复保存；新题可在题库中继续编辑课程、章节等信息。</p>
      <template #footer>
        <el-button @click="finishDialogVisible = false">取消</el-button>
        <el-button type="primary" :icon="Check" @click="finishCompose">确认完成</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="bankDialogVisible" title="从题库选择" width="920px" class="bank-question-dialog">
      <div class="bank-dialog-toolbar">
        <el-input v-model="bankKeyword" clearable placeholder="搜索题目内容 / 课程 / 章节" />
        <span>已选择 {{ bankSelectedIds.length }} 题</span>
      </div>
      <el-table :data="filteredBankQuestions" row-key="id" max-height="480" empty-text="题库中暂无题目" @selection-change="handleBankSelectionChange">
        <el-table-column type="selection" width="52" />
        <el-table-column label="题目内容" min-width="330">
          <template #default="{ row }"><div class="bank-question-stem" v-html="row.stem"></div></template>
        </el-table-column>
        <el-table-column label="题型" width="100" align="center">
          <template #default="{ row }">{{ getTypeLabel(row.type) }}</template>
        </el-table-column>
        <el-table-column prop="course" label="所属课程" min-width="180" />
        <el-table-column label="难度" width="90" align="center">
          <template #default="{ row }">{{ getDifficultyLabel(row.difficulty) }}</template>
        </el-table-column>
        <el-table-column prop="score" label="分值" width="76" align="center" />
      </el-table>
      <template #footer>
        <el-button @click="bankDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!bankSelectedIds.length" @click="addQuestionsFromBank">加入试卷</el-button>
      </template>
    </el-dialog>

  </div>
</template>

<style scoped>
.compose-page {
  min-height: calc(100vh - 56px);
  padding: 22px 28px 32px;
  background: #f2f6fb;
  color: #14213d;
  box-sizing: border-box;
}

.compose-page-head,
.head-actions,
.paper-title-line,
.outline-summary,
.question-preview-head,
.question-actions {
  display: flex;
  align-items: center;
}

.compose-page-head {
  justify-content: space-between;
  margin-bottom: 18px;
}

.head-actions { gap: 12px; }
.head-actions :deep(.el-button) { min-width: 98px; height: 40px; font-weight: 700; }
.head-actions :deep(.el-button--primary) { background: #2fb8aa; border-color: #2fb8aa; }

.paper-settings,
.question-outline,
.add-question-bar,
.auto-rule-panel,
.question-preview-panel {
  border: 1px solid #e8edf5;
  border-radius: 10px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.05);
}

.paper-settings {
  margin-bottom: 20px;
  padding: 24px 28px 20px;
}

.paper-title-line {
  justify-content: space-between;
  gap: 24px;
  margin-bottom: 20px;
}

.paper-title-editor { width: min(520px, 100%); min-height: 38px; }
.paper-title-display {
  display: flex;
  min-height: 38px;
  align-items: center;
  margin: 0;
  color: #14213d;
  cursor: text;
  font-size: 20px;
  font-weight: 700;
}
.paper-title-input {
  width: 100%;
  height: 38px;
  padding: 0 12px;
  border: 1px solid #67b9ff;
  border-radius: 6px;
  outline: none;
  color: #14213d;
  font: inherit;
  font-size: 20px;
  font-weight: 700;
  box-shadow: 0 0 0 2px rgba(64, 158, 255, 0.12);
  box-sizing: border-box;
}
.paper-title-line > span { color: #64748b; font-size: 14px; }

.setting-grid {
  display: grid;
  grid-template-columns: 86px minmax(180px, 1fr) 86px minmax(180px, 1fr) 86px minmax(180px, 1fr);
  align-items: center;
  gap: 14px 18px;
}

.setting-grid > label { color: #42526e; font-size: 14px; font-weight: 700; }
.setting-grid :deep(.el-select), .setting-grid :deep(.el-input-number) { width: 100%; }
.setting-grid :deep(.el-select__wrapper), .setting-grid :deep(.el-input__wrapper) { min-height: 38px; }

.compose-workspace {
  display: grid;
  grid-template-columns: 330px minmax(0, 1fr);
  align-items: stretch;
  gap: 20px;
  min-height: 590px;
}

.question-outline { overflow: hidden; }
.outline-summary { justify-content: space-between; padding: 20px; border-bottom: 1px solid #edf1f7; }
.outline-summary span { color: #64748b; font-size: 15px; }
.outline-batch-actions { display: flex; gap: 10px; padding: 14px 20px 4px; }
.outline-groups { padding-bottom: 18px; }
.outline-group header { display: flex; justify-content: space-between; padding: 18px 20px 10px; }
.outline-group header > div { display: flex; align-items: center; gap: 10px; }
.outline-group header strong { font-size: 15px; }
.outline-group header span { color: #64748b; font-size: 12px; }

.type-note {
  margin: 0 20px 8px;
  padding: 0;
  border: 0;
  background: transparent;
  color: #94a3b8;
  font-size: 12px;
  cursor: pointer;
}

.outline-question {
  display: grid;
  grid-template-columns: 34px minmax(0, 1fr);
  align-items: center;
  width: 100%;
  padding: 0 20px;
  background: #ffffff;
  color: #42526e;
}

.outline-question.without-checkbox {
  grid-template-columns: minmax(0, 1fr);
}

.outline-question:hover { background: #f7f9fd; }
.outline-question.active { background: #eef4ff; color: #4f7cff; }
.outline-question > button {
  display: flex;
  min-width: 0;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 12px 0;
  border: 0;
  background: transparent;
  color: inherit;
  text-align: left;
}
.outline-question-main { display: flex; min-width: 0; align-items: center; gap: 7px; }
.outline-question-main > strong { flex-shrink: 0; font-size: 14px; font-weight: 500; }
.outline-question-main > span {
  overflow: hidden;
  color: #64748b;
  font-size: 12px;
  line-height: 1.4;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.outline-question.active .outline-question-main > span { color: #4f7cff; }
.outline-question em { font-style: normal; }

.paper-preview-workspace {
  display: grid;
  grid-template-columns: 330px minmax(0, 1fr);
  align-items: stretch;
  gap: 20px;
}

.paper-preview-outline,
.paper-preview-sheet {
  border: 1px solid #e8edf5;
  border-radius: 10px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.05);
}

.paper-preview-outline {
  min-height: 520px;
  height: 100%;
  overflow: hidden;
  box-sizing: border-box;
}

.preview-outline-summary {
  padding: 20px;
  border-bottom: 1px solid #edf1f7;
  color: #64748b;
  font-size: 14px;
}

.preview-outline-group { padding: 18px 0 8px; }

.preview-outline-group h3 {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  margin: 0;
  padding: 0 20px 10px;
  font-size: 14px;
}

.preview-outline-group h3 span {
  flex-shrink: 0;
  color: #64748b;
  font-size: 12px;
  font-weight: 400;
}

.preview-outline-group button {
  display: grid;
  width: 100%;
  grid-template-columns: 20px minmax(0, 1fr) auto;
  align-items: center;
  gap: 7px;
  padding: 11px 20px;
  border: 0;
  background: transparent;
  color: #42526e;
  cursor: pointer;
  text-align: left;
}

.preview-outline-group button:hover { background: #f7f9fd; }
.preview-outline-group button.active { background: #eef4ff; color: #4f7cff; }
.preview-outline-group button strong { font-size: 13px; font-weight: 500; }
.preview-outline-group button span { overflow: hidden; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.preview-outline-group button em { font-size: 12px; font-style: normal; }

.paper-preview-sheet {
  min-height: 520px;
  padding: 32px 42px 44px;
  color: #14213d;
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
.paper-preview-question { margin: 0 0 28px; scroll-margin-top: 20px; }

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

.finish-summary {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 16px;
  border-radius: 8px;
  background: #f7fafc;
}

.finish-summary strong { color: #14213d; font-size: 16px; }
.finish-summary span { color: #64748b; font-size: 13px; }
.save-to-bank-checkbox { margin-top: 20px; }
.finish-hint { margin: 9px 0 0 24px; color: #94a3b8; font-size: 12px; line-height: 1.6; }

.bank-dialog-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 16px;
}

.bank-dialog-toolbar :deep(.el-input) { max-width: 440px; }
.bank-dialog-toolbar span { color: #64748b; font-size: 13px; }
.bank-question-stem { color: #14213d; line-height: 1.55; }
.bank-question-stem :deep(p) { margin: 0; }

.question-stage {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 18px;
}

.add-question-bar {
  display: flex;
  align-items: center;
  gap: 22px;
  min-height: 82px;
  padding: 14px 22px;
  box-sizing: border-box;
}

.add-bar-title { display: flex; min-width: 138px; flex-direction: column; gap: 4px; }
.add-bar-title strong { font-size: 16px; }
.add-bar-title span { color: #94a3b8; font-size: 12px; }
.type-buttons { display: flex; flex: 1; gap: 10px; flex-wrap: wrap; }
.type-buttons :deep(.el-button) { min-width: 82px; margin: 0; }
.add-bar-links { display: flex; flex-shrink: 0; }

.auto-rule-panel { padding: 20px 22px; }

.auto-rule-head,
.auto-rule-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
}

.auto-rule-head {
  padding-bottom: 16px;
  border-bottom: 1px solid #edf1f7;
}

.auto-rule-head > div { display: flex; flex-direction: column; gap: 4px; }
.auto-rule-head strong { font-size: 16px; }
.auto-rule-head > div span { color: #94a3b8; font-size: 12px; }
.auto-rule-total { color: #2f8f86; font-size: 14px; font-weight: 700; }
.auto-rule-head .auto-rule-head-actions { align-items: center; flex-direction: row; gap: 8px; }
.auto-rule-head-actions :deep(.el-button) { margin: 0; color: #64748b; }

.auto-rule-body { padding-top: 2px; }

.auto-scope-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
  margin-top: 16px;
}

.auto-field {
  display: grid;
  grid-template-columns: 84px minmax(0, 1fr);
  align-items: center;
  gap: 14px;
}

.auto-field > label { color: #42526e; font-size: 13px; font-weight: 700; }
.auto-field :deep(.el-select) { width: 100%; }

.auto-rule-section {
  display: grid;
  grid-template-columns: 84px minmax(0, 1fr);
  align-items: center;
  gap: 16px;
  margin-top: 16px;
}

.auto-rule-section > label { color: #42526e; font-size: 13px; font-weight: 700; }
.auto-rule-section :deep(.el-select) { width: 100%; }
.auto-type-selector { display: flex; flex-wrap: wrap; }
.auto-type-option { display: inline-flex; align-items: center; gap: 6px; }
.auto-type-option em {
  min-width: 18px;
  padding: 1px 5px;
  border-radius: 9px;
  background: rgba(100, 116, 139, 0.12);
  font-size: 11px;
  font-style: normal;
  line-height: 16px;
}
.auto-type-selector :deep(.is-checked) .auto-type-option em { background: rgba(255, 255, 255, 0.24); }

.auto-type-settings {
  margin-top: 18px;
  overflow: hidden;
  border: 1px solid #e6ebf3;
  border-radius: 8px;
}

.auto-type-setting-head,
.auto-type-setting-row {
  display: grid;
  grid-template-columns: minmax(105px, 1fr) 130px 140px 140px 90px;
  align-items: center;
  gap: 14px;
  padding: 11px 16px;
}

.auto-type-setting-head {
  background: #f7f9fc;
  color: #64748b;
  font-size: 12px;
}

.auto-type-setting-row + .auto-type-setting-row { border-top: 1px solid #edf1f7; }
.auto-type-setting-row strong { font-size: 14px; }
.auto-type-setting-row > span { color: #2f8f86; font-size: 13px; font-weight: 700; }
.auto-available-count { display: flex; align-items: center; gap: 7px; }
.auto-type-setting-row :deep(.el-input) { width: 100%; }
.auto-type-setting-row :deep(.el-input__inner) { text-align: center; }

.auto-rule-footer {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid #edf1f7;
}

.auto-rule-footer > span { color: #94a3b8; font-size: 12px; }
.auto-rule-footer :deep(.el-button--primary) { min-width: 112px; background: #2fb8aa; border-color: #2fb8aa; }

.question-preview-panel {
  min-height: 380px;
  overflow: hidden;
}

.question-preview-head {
  justify-content: space-between;
  gap: 20px;
  padding: 18px 24px;
  border-bottom: 1px solid #edf1f7;
}

.question-preview-head > div:first-child { display: flex; align-items: center; gap: 10px; }
.question-preview-head > div:first-child strong { color: #4f7cff; font-size: 22px; }
.question-preview-head > div:first-child span { padding: 5px 9px; border-radius: 5px; background: #f2f5fa; color: #64748b; font-size: 12px; }
.question-preview-head > div:first-child em {
  padding: 5px 9px;
  border-radius: 5px;
  background: #eaf7f5;
  color: #147c73;
  font-size: 12px;
  font-style: normal;
  font-weight: 700;
}
.question-actions { gap: 6px; color: #64748b; }
.question-score { margin-right: 8px; color: #14213d; font-size: 14px; }

.question-edit-form {
  padding: 28px 38px 30px;
}

.question-edit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  padding-top: 4px;
}

.question-edit-actions :deep(.el-button) {
  min-width: 96px;
  height: 40px;
  font-weight: 700;
}

.question-edit-actions :deep(.el-button--primary) {
  background: #2fb8aa;
  border-color: #2fb8aa;
}

.question-content { padding: 34px 38px; }
.preview-question-stem { margin: 0 0 26px; color: #14213d; font-size: 19px; font-weight: 700; line-height: 1.7; }
.preview-question-stem :deep(p) { margin: 0 0 10px; }
.preview-question-stem :deep(img) { max-width: 100%; height: auto; }
.preview-options { display: grid; grid-template-columns: 1fr 1fr; gap: 12px 18px; margin-bottom: 30px; }
.preview-options div { padding: 13px 16px; border: 1px solid #e2e8f0; border-radius: 8px; color: #42526e; }

.answer-block {
  padding: 18px 20px;
  border-radius: 8px;
  background: #f8fafc;
}

.answer-block p { display: flex; gap: 18px; margin: 8px 0; color: #42526e; line-height: 1.6; }
.answer-block span { width: 74px; flex-shrink: 0; color: #94a3b8; font-weight: 700; }
.answer-block strong { color: #2fb8aa; }

@media (max-width: 1250px) {
  .setting-grid { grid-template-columns: 86px 1fr 86px 1fr; }
  .add-question-bar { align-items: flex-start; flex-wrap: wrap; }
  .add-bar-links { margin-left: auto; }
  .auto-rule-head { align-items: flex-start; flex-direction: column; }
}

@media (max-width: 850px) {
  .compose-page { padding: 18px; }
  .compose-page-head, .paper-title-line { align-items: flex-start; flex-direction: column; }
  .setting-grid, .compose-workspace, .paper-preview-workspace { grid-template-columns: 1fr; }
  .setting-grid > label { margin-top: 6px; }
  .question-outline { max-height: 420px; overflow-y: auto; }
  .paper-preview-outline { min-height: auto; max-height: 360px; overflow-y: auto; }
  .paper-preview-sheet { padding: 24px 20px 32px; }
  .paper-preview-sheet > header { align-items: flex-start; flex-direction: column; }
  .paper-preview-options { grid-template-columns: 1fr; }
  .preview-options { grid-template-columns: 1fr; }
  .question-preview-head { align-items: flex-start; flex-direction: column; }
  .auto-rule-section { grid-template-columns: 1fr; gap: 8px; }
  .auto-scope-row { grid-template-columns: 1fr; }
  .auto-field { grid-template-columns: 1fr; gap: 8px; }
  .auto-type-setting-head { display: none; }
  .auto-type-setting-row { grid-template-columns: 1fr 1fr; }
  .auto-rule-footer { align-items: flex-start; flex-direction: column; }
}
</style>
