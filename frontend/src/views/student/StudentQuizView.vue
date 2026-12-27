<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Clock, DocumentChecked, Finished, Trophy, Warning } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getExamAttemptsByTask, getExamPaperByTask, submitExamPaper } from '../../api/exams'
import { getTaskDetail } from '../../api/tasks'
import type { ExamAttempt, ExamPaperDetail, ExamQuestion } from '../../api/exams'

type QuestionType = 'single' | 'multiple' | 'blank' | 'short'

interface QuizQuestion {
  id: number
  type: QuestionType
  title: string
  score: number
  knowledge: string
  options?: Array<{ label: string; text: string }>
  correctAnswer?: string
  analysis?: string
}

interface AttemptAnswerRecord {
  questionId: number
  answer: string
  score?: number
  maxScore?: number
  correct?: boolean
  objective?: boolean
}

const route = useRoute()
const router = useRouter()
const currentIndex = ref(0)
const loading = ref(true)
const submitting = ref(false)
const paper = ref<ExamPaperDetail | null>(null)
const questions = ref<QuizQuestion[]>([])
const remainingSeconds = ref(0)
const started = ref(false)
const attempt = ref<ExamAttempt | null>(null)
const gradePublished = ref(false)
const examLimitMinutes = ref<number | null | undefined>(undefined)
let countdownTimer: ReturnType<typeof setInterval> | null = null

const taskId = computed(() => Number(route.params.id ?? 0))
const taskMetaPattern = /<!--TASK_META:(.*?)-->/
const parseExamLimitMinutes = (description?: string | null): number | null | undefined => {
  const matched = (description || '').match(taskMetaPattern)
  if (!matched) return undefined
  try {
    const meta = JSON.parse(matched[1]) as { examLimited?: boolean; examLimitMinutes?: number | null }
    if (meta.examLimited === false) return null
    const minutes = Number(meta.examLimitMinutes)
    return Number.isFinite(minutes) && minutes > 0 ? minutes : undefined
  } catch {
    return undefined
  }
}
const effectiveDurationMinutes = computed<number | null>(() => examLimitMinutes.value === undefined ? (paper.value?.durationMinutes || 30) : examLimitMinutes.value)

const totalScore = computed(() => {
  const questionTotal = questions.value.reduce((sum, q) => sum + q.score, 0)
  return questionTotal || Number(paper.value?.totalScore || 0)
})

const questionTypeCount = computed(() => {
  const map: Record<string, number> = { single: 0, multiple: 0, blank: 0, short: 0 }
  for (const q of questions.value) {
    map[q.type] = (map[q.type] || 0) + 1
  }
  return map
})

const quiz = computed(() => ({
  taskId: String(route.params.id ?? ''),
  title: paper.value?.taskTitle || paper.value?.paperTitle || '课程测验',
  course: paper.value?.courseName || paper.value?.className || '智慧课程',
  chapter: paper.value?.chapterName || '整门课程',
  duration: `${effectiveDurationMinutes.value ?? paper.value?.durationMinutes ?? 30} 分钟`,
  remaining: formatRemainingTime(remainingSeconds.value),
}))

function formatRemainingTime(seconds: number): string {
  if (seconds <= 0) return '00:00'
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}`
}

function startCountdown() {
  if (countdownTimer) clearInterval(countdownTimer)
  if (!effectiveDurationMinutes.value) {
    remainingSeconds.value = 0
    return
  }
  remainingSeconds.value = effectiveDurationMinutes.value * 60
  countdownTimer = setInterval(() => {
    if (remainingSeconds.value > 0) {
      remainingSeconds.value--
    } else {
      clearInterval(countdownTimer!)
      ElMessage.warning('考试时间已到，自动提交')
      handleSubmit(true)
    }
  }, 1000)
}

onBeforeUnmount(() => {
  if (countdownTimer) clearInterval(countdownTimer)
})

const singleAnswers = ref<Record<number, string>>({})
const multipleAnswers = ref<Record<number, string[]>>({})
const textAnswers = ref<Record<number, string>>({})
const attemptAnswerMap = computed(() => new Map(parseAttemptAnswerRecords(attempt.value?.answerJson).map((item) => [item.questionId, item])))

const currentQuestion = computed(() => questions.value[currentIndex.value])
const answeredCount = computed(() => questions.value.filter((question) => isAnswered(question)).length)
const progress = computed(() => questions.value.length === 0 ? 0 : Math.round((answeredCount.value / questions.value.length) * 100))

const questionTypeLabel = {
  single: '单选题',
  multiple: '多选题',
  blank: '填空题',
  short: '简答题',
}

const apiQuestionTypeMap: Record<string, QuestionType> = {
  SINGLE: 'single',
  MULTIPLE: 'multiple',
  FILL: 'blank',
  SHORT: 'short',
  CODING: 'short',
}

function parseOptions(optionsJson: string) {
  if (!optionsJson) return []
  try {
    const raw = JSON.parse(optionsJson)
    if (!Array.isArray(raw)) return []
    return raw.map((item: unknown, index: number) => {
      if (typeof item === 'string') {
        const match = plainText(item).match(/^([A-Z])[\.、]?\s*(.*)$/)
        return {
          label: match?.[1] || String.fromCharCode(65 + index),
          text: match?.[2] || item,
        }
      }
      if (item && typeof item === 'object') {
        const option = item as Record<string, unknown>
        return {
          label: String(option.label || String.fromCharCode(65 + index)),
          text: String(option.text || option.value || ''),
        }
      }
      return { label: String.fromCharCode(65 + index), text: String(item) }
    })
  } catch {
    return []
  }
}

function plainText(value: string): string {
  return value.replace(/<[^>]*>/g, '').replace(/&nbsp;/g, ' ').trim()
}

function parseAttemptAnswerRecords(answerJson?: string): AttemptAnswerRecord[] {
  if (!answerJson) return []
  try {
    const parsed = JSON.parse(answerJson)
    if (!Array.isArray(parsed)) return []
    return parsed.map((item: unknown) => {
      const record = item && typeof item === 'object' ? item as Record<string, unknown> : {}
      return {
        questionId: Number(record.questionId || 0),
        answer: String(record.answer ?? ''),
        score: record.score === undefined || record.score === null ? undefined : Number(record.score),
        maxScore: record.maxScore === undefined || record.maxScore === null ? undefined : Number(record.maxScore),
        correct: typeof record.correct === 'boolean' ? record.correct : undefined,
        objective: typeof record.objective === 'boolean' ? record.objective : undefined,
      }
    }).filter((item) => item.questionId > 0)
  } catch {
    return []
  }
}

function applyAttemptAnswers(source: ExamAttempt | null = attempt.value) {
  const records = parseAttemptAnswerRecords(source?.answerJson)
  for (const record of records) {
    const question = questions.value.find((item) => item.id === record.questionId)
    if (!question) continue
    if (question.type === 'single') singleAnswers.value[question.id] = record.answer
    else if (question.type === 'multiple') multipleAnswers.value[question.id] = record.answer ? record.answer.split('') : []
    else textAnswers.value[question.id] = record.answer
  }
}

function getAnswerRecord(question: QuizQuestion): AttemptAnswerRecord | undefined {
  return attemptAnswerMap.value.get(question.id)
}

function getQuestionEarnedScore(question: QuizQuestion): number {
  const record = getAnswerRecord(question)
  if (record?.score !== undefined && Number.isFinite(record.score)) return record.score
  const studentAnswer = getStudentAnswer(question)
  if (!studentAnswer) return 0
  if (question.type === 'short') return 0
  return isAnswerCorrect(question, studentAnswer) ? question.score : 0
}

function isReviewCorrect(question: QuizQuestion): boolean {
  const record = getAnswerRecord(question)
  if (record?.correct !== undefined) return record.correct
  return isAnswerCorrect(question, getStudentAnswer(question))
}

function reviewFlagText(question: QuizQuestion): string {
  const studentAnswer = getStudentAnswer(question)
  const earned = getQuestionEarnedScore(question)
  if (!studentAnswer) return '未答 · 0 分'
  if (question.type === 'short' && getAnswerRecord(question)?.score === undefined) return `待批 · ${earned} 分`
  return `${isReviewCorrect(question) ? '答对' : '答错'} · ${earned} 分`
}
function parseCorrectAnswer(answerJson?: string): string {
  if (!answerJson) return ''
  try {
    const parsed = JSON.parse(answerJson)
    if (Array.isArray(parsed)) return parsed.join(' / ')
    if (parsed && typeof parsed === 'object') {
      return Object.entries(parsed)
        .map(([key, value]) => `${key}. ${value}`)
        .join(' / ')
    }
    return String(parsed ?? '')
  } catch {
    return answerJson
  }
}

function isAnswerCorrect(question: QuizQuestion, studentAnswer: string): boolean {
  if (!question.correctAnswer) return false
  const normalize = (value: string) => value.replace(/\s+/g, '').toLowerCase()
  const correct = normalize(question.correctAnswer)
  const student = normalize(studentAnswer)
  if (!student) return false
  if (question.type === 'single') {
    return correct === student
  }
  if (question.type === 'multiple') {
    const correctSorted = correct.split('').sort().join('')
    const studentSorted = student.split('').sort().join('')
    return correctSorted === studentSorted
  }
  if (question.type === 'blank') {
    const accepted = question.correctAnswer.split(/\s*\/\s*/).map(normalize)
    return accepted.includes(student)
  }
  return correct === student
}

function getStudentAnswer(question: QuizQuestion): string {
  if (question.type === 'single') return singleAnswers.value[question.id] || ''
  if (question.type === 'multiple') return (multipleAnswers.value[question.id] || []).join('')
  return textAnswers.value[question.id] || ''
}

function mapQuestion(question: ExamQuestion): QuizQuestion {
  const type = apiQuestionTypeMap[question.questionType] || 'short'
  return {
    id: question.id,
    type,
    title: question.stem,
    score: Number(question.questionScore || question.score || 0),
    knowledge: question.difficulty || '综合知识点',
    options: parseOptions(question.optionsJson),
    correctAnswer: parseCorrectAnswer(question.answerJson),
    analysis: question.analysis || '',
  }
}

function isAnswered(question: QuizQuestion) {
  if (question.type === 'single') return Boolean(singleAnswers.value[question.id])
  if (question.type === 'multiple') return (multipleAnswers.value[question.id] ?? []).length > 0
  return Boolean((textAnswers.value[question.id] ?? '').trim())
}

function toggleMultiple(questionId: number, option: string) {
  const selected = multipleAnswers.value[questionId] ?? []
  multipleAnswers.value[questionId] = selected.includes(option)
    ? selected.filter((item) => item !== option)
    : [...selected, option]
}

function goPrevious() {
  currentIndex.value = Math.max(0, currentIndex.value - 1)
}

function goNext() {
  currentIndex.value = Math.min(questions.value.length - 1, currentIndex.value + 1)
}

function getCurrentStudentId() {
  const rawUser = localStorage.getItem('user')
  if (!rawUser) return 0
  try {
    const user = JSON.parse(rawUser)
    return Number(user.id || user.userId || 0)
  } catch {
    return 0
  }
}

function buildAnswers() {
  return questions.value.map((question) => {
    let answer = ''
    if (question.type === 'single') answer = singleAnswers.value[question.id] || ''
    else if (question.type === 'multiple') answer = (multipleAnswers.value[question.id] || []).join('')
    else answer = textAnswers.value[question.id] || ''
    return { questionId: question.id, answer }
  })
}

async function handleSubmit(_eventOrForce?: Event | boolean) {
  if (!paper.value || !taskId.value) return
  const studentId = getCurrentStudentId()
  if (!studentId) {
    ElMessage.warning('请先登录后再提交')
    return
  }
  if (answeredCount.value < questions.value.length) {
    ElMessage.info('未作答题目将按 0 分提交')
  }

  submitting.value = true
  try {
    const res = await submitExamPaper(paper.value.id, {
      taskId: taskId.value,
      studentId,
      answers: buildAnswers(),
    })
    if (countdownTimer) {
      clearInterval(countdownTimer)
      countdownTimer = null
    }
    const data = res?.data as ExamAttempt | undefined
    attempt.value = data ?? {
      id: 0,
      taskId: taskId.value,
      paperId: paper.value.id,
      studentId,
      answerJson: '',
      startedAt: '',
      submittedAt: new Date().toISOString(),
      objectiveScore: 0,
      subjectiveScore: 0,
      totalScore: 0,
      status: 'SUBMITTED',
    }
    applyAttemptAnswers(attempt.value)
    started.value = false
    ElMessage.success('测验已提交')
  } catch {
    // handled by interceptor
  } finally {
    submitting.value = false
  }
}

function startQuiz() {
  started.value = true
  startCountdown()
}

function backToTasks() {
  router.push('/student/tasks')
}

async function fetchExamPaper() {
  if (!taskId.value) return
  loading.value = true
  try {
    try {
      const taskRes = await getTaskDetail(taskId.value)
      gradePublished.value = taskRes.data.status === 'GRADED'
      examLimitMinutes.value = parseExamLimitMinutes(taskRes.data.description)
    } catch {
      gradePublished.value = false
      examLimitMinutes.value = undefined
    }

    // 先查看是否已有作答记录，避免重复提交并直接展示历史结果
    try {
      const attemptsRes = await getExamAttemptsByTask(taskId.value)
      const existing = (attemptsRes.data || [])
        .filter((item) => item.studentId === getCurrentStudentId())
        .sort((a, b) => (b.submittedAt || '').localeCompare(a.submittedAt || ''))[0]
      if (existing) {
        attempt.value = existing
        started.value = false
      }
    } catch {
      // 忽略错误，继续加载试卷
    }

    const res = await getExamPaperByTask(taskId.value)
    paper.value = res.data
    questions.value = res.data.questions.map(mapQuestion)
    applyAttemptAnswers(attempt.value)
    currentIndex.value = 0
    if (!attempt.value) {
      started.value = false
    }
  } catch {
    paper.value = null
    questions.value = []
  } finally {
    loading.value = false
  }
}

onMounted(fetchExamPaper)
</script>

<template>
  <section class="quiz-page">
    <header class="quiz-header">
      <RouterLink class="back-link" :to="`/student/tasks`">
        <el-icon><ArrowLeft /></el-icon>
        返回任务中心
      </RouterLink>
      <div class="quiz-title">
        <h1>{{ quiz.title }}</h1>
        <p>{{ quiz.course }} / {{ quiz.chapter }}</p>
      </div>
      <div v-if="started && effectiveDurationMinutes" class="timer-box">
        <el-icon><Clock /></el-icon>
        <span>{{ quiz.remaining }}</span>
      </div>
      <div v-else class="timer-box placeholder">
        <el-icon><Clock /></el-icon>
        <span>{{ quiz.duration }}</span>
      </div>
    </header>

    <div v-if="started && !attempt" class="quiz-meta">
      <div class="meta-card">
        <el-icon><DocumentChecked /></el-icon>
        <span>共 {{ questions.length }} 题</span>
      </div>
      <div class="meta-card">
        <el-icon><Finished /></el-icon>
        <span>已答 {{ answeredCount }} 题</span>
      </div>
      <div class="meta-card">
        <el-icon><Warning /></el-icon>
        <span>{{ effectiveDurationMinutes ? '限时 ' + quiz.duration : '不限时作答' }}</span>
      </div>
      <div class="progress-card">
        <span>答题进度</span>
        <el-progress :percentage="progress" :show-text="false" color="#1a62ff" />
        <strong>{{ progress }}%</strong>
      </div>
    </div>

    <div v-if="loading" class="quiz-empty">加载试卷中...</div>

    <div v-else-if="!paper" class="quiz-empty">当前任务暂无可作答试卷</div>

    <!-- 答题结果页 -->
    <div v-else-if="attempt" class="result-wrapper">
      <div class="result-panel">
        <div class="result-hero">
          <div class="trophy-icon">
            <el-icon><Trophy /></el-icon>
          </div>
          <h1>测验已提交</h1>
          <p class="result-subtitle">{{ quiz.title }}</p>
          <div v-if="gradePublished" class="score-display">
            <span class="score-value">{{ attempt.totalScore ?? 0 }}</span>
            <span class="score-total">/ {{ totalScore }} 分</span>
          </div>
          <div v-else class="score-display waiting-score">
            <span>等待老师发布成绩</span>
          </div>
          <div class="result-actions">
            <button class="primary-btn" type="button" @click="backToTasks">返回任务中心</button>
          </div>
        </div>

        <div class="result-detail">
          <h2>{{ gradePublished ? '成绩明细' : '提交信息' }}</h2>
          <div v-if="gradePublished" class="detail-grid">
            <div class="detail-item">
              <span class="detail-label">客观题得分</span>
              <strong class="detail-value">{{ attempt.objectiveScore ?? 0 }}</strong>
            </div>
            <div class="detail-item">
              <span class="detail-label">主观题得分</span>
              <strong class="detail-value">{{ attempt.subjectiveScore ?? 0 }}</strong>
            </div>
            <div class="detail-item">
              <span class="detail-label">试卷总分</span>
              <strong class="detail-value">{{ totalScore }}</strong>
            </div>
            <div class="detail-item">
              <span class="detail-label">提交时间</span>
              <strong class="detail-value">{{ (attempt.submittedAt || '').replace('T', ' ').substring(0, 16) || '已记录' }}</strong>
            </div>
          </div>
          <div v-else class="detail-grid">
            <div class="detail-item">
              <span class="detail-label">发布状态</span>
              <strong class="detail-value waiting-detail">等待老师发布</strong>
            </div>
            <div class="detail-item">
              <span class="detail-label">提交时间</span>
              <strong class="detail-value">{{ (attempt.submittedAt || '').replace('T', ' ').substring(0, 16) || '已记录' }}</strong>
            </div>
            <div class="detail-item">
              <span class="detail-label">答题题数</span>
              <strong class="detail-value">{{ questions.length }} 题</strong>
            </div>
          </div>
        </div>
      </div>

      <div v-if="gradePublished" class="review-card">
        <h2>答题回顾</h2>
        <p class="review-desc">展示每道题的标准答案与你的作答，便于复盘。</p>
        <div class="review-list">
          <article
            v-for="(question, index) in questions"
            :key="question.id"
            class="review-item"
            :class="{ 'is-correct': isReviewCorrect(question), 'is-wrong': !isReviewCorrect(question) }"
          >
            <header class="review-head">
              <span class="review-index">第 {{ index + 1 }} 题</span>
              <span class="review-type">{{ questionTypeLabel[question.type] }}</span>
              <span class="review-score">{{ getQuestionEarnedScore(question) }} / {{ question.score }} 分</span>
              <span class="review-flag">
                {{ reviewFlagText(question) }}
              </span>
            </header>
            <p class="review-stem" v-html="question.title"></p>
            <div v-if="question.type === 'single' || question.type === 'multiple'" class="review-options">
              <span
                v-for="option in question.options"
                :key="option.label"
                class="review-option"
                :class="{
                  'is-correct-option': (question.correctAnswer || '').toUpperCase().includes(option.label),
                  'is-student-option': getStudentAnswer(question).toUpperCase().includes(option.label),
                }"
              >
                <strong>{{ option.label }}.</strong> <span v-html="option.text"></span>
              </span>
            </div>
            <div class="review-answers">
              <div class="review-row">
                <span class="row-label">你的作答</span>
                <strong>{{ getStudentAnswer(question) || '（未作答）' }}</strong>
              </div>
              <div class="review-row">
                <span class="row-label">参考答案</span>
                <strong class="correct-text">{{ question.correctAnswer || '待教师批改' }}</strong>
              </div>
              <div v-if="question.analysis" class="review-row">
                <span class="row-label">答案解析</span>
                <span class="analysis-text">{{ question.analysis }}</span>
              </div>
            </div>
          </article>
        </div>
      </div>
    </div>

    <!-- 开始测验确认面板 -->
    <div v-else-if="!started" class="start-panel">
      <div class="start-card">
        <div class="start-icon">
          <el-icon><DocumentChecked /></el-icon>
        </div>
        <h1>准备开始测验</h1>
        <p class="start-desc">请确认以下信息，点击「开始答题」后将立即开始计时。</p>

        <div class="info-grid">
          <div class="info-item">
            <span class="info-label">试卷名称</span>
            <strong>{{ quiz.title }}</strong>
          </div>
          <div class="info-item">
            <span class="info-label">题目数量</span>
            <strong>共 {{ questions.length }} 题</strong>
          </div>
          <div class="info-item">
            <span class="info-label">考试时长</span>
            <strong>{{ quiz.duration }}</strong>
          </div>
          <div class="info-item">
            <span class="info-label">试卷总分</span>
            <strong>{{ totalScore }} 分</strong>
          </div>
        </div>

        <div v-if="questions.length > 0" class="type-summary">
          <span v-if="questionTypeCount.single">单选题 {{ questionTypeCount.single }} 题</span>
          <span v-if="questionTypeCount.multiple">多选题 {{ questionTypeCount.multiple }} 题</span>
          <span v-if="questionTypeCount.blank">填空题 {{ questionTypeCount.blank }} 题</span>
          <span v-if="questionTypeCount.short">简答题 {{ questionTypeCount.short }} 题</span>
        </div>

        <div class="notice-list">
          <p><el-icon><Warning /></el-icon> 开考后系统将自动计时，超时将自动提交。</p>
          <p><el-icon><Warning /></el-icon> 请确保网络稳定，中途退出可能影响答题结果。</p>
        </div>

        <div class="start-actions">
          <RouterLink class="ghost-btn" :to="`/student/tasks`">取消</RouterLink>
          <button class="primary-btn" type="button" :disabled="questions.length === 0" @click="startQuiz">开始答题</button>
        </div>
      </div>
    </div>

    <!-- 答题主界面 -->
    <div v-else-if="currentQuestion" class="quiz-layout">
      <main class="question-panel">
        <div class="question-head">
          <div>
            <span class="question-type">{{ questionTypeLabel[currentQuestion.type] }}</span>
            <h2 v-html="`${currentIndex + 1}. ${currentQuestion.title}`"></h2>
          </div>
          <span class="score-chip">{{ currentQuestion.score }} 分</span>
        </div>

        <div v-if="currentQuestion.type === 'single'" class="option-list">
          <button
            v-for="option in currentQuestion.options"
            :key="option.label"
            type="button"
            class="option-row"
            :class="{ 'is-selected': singleAnswers[currentQuestion.id] === option.label }"
            @click="singleAnswers[currentQuestion.id] = option.label"
          >
            <span>{{ option.label }}</span>
            <strong v-html="option.text"></strong>
          </button>
        </div>

        <div v-else-if="currentQuestion.type === 'multiple'" class="option-list">
          <button
            v-for="option in currentQuestion.options"
            :key="option.label"
            type="button"
            class="option-row"
            :class="{ 'is-selected': (multipleAnswers[currentQuestion.id] ?? []).includes(option.label) }"
            @click="toggleMultiple(currentQuestion.id, option.label)"
          >
            <span>{{ option.label }}</span>
            <strong v-html="option.text"></strong>
          </button>
        </div>

        <div v-else-if="currentQuestion.type === 'blank'" class="text-answer">
          <el-input v-model="textAnswers[currentQuestion.id]" placeholder="请输入答案" size="large" />
        </div>

        <div v-else class="text-answer">
          <el-input
            v-model="textAnswers[currentQuestion.id]"
            type="textarea"
            :rows="8"
            placeholder="请输入作答内容"
          />
        </div>

        <div class="question-actions">
          <button class="ghost-btn" type="button" :disabled="currentIndex === 0" @click="goPrevious">上一题</button>
          <button v-if="currentIndex < questions.length - 1" class="primary-btn" type="button" @click="goNext">下一题</button>
          <button v-else class="submit-btn" type="button" :disabled="submitting" @click="handleSubmit">{{ submitting ? '提交中...' : '提交试卷' }}</button>
        </div>
      </main>

      <aside class="answer-card">
        <h2>答题卡</h2>
        <p>点击题号可快速切换题目。</p>
        <div class="answer-grid">
          <button
            v-for="(question, index) in questions"
            :key="question.id"
            type="button"
            class="answer-index"
            :class="{ 'is-active': index === currentIndex, 'is-done': isAnswered(question) }"
            @click="currentIndex = index"
          >
            {{ index + 1 }}
          </button>
        </div>
        <div class="legend-list">
          <span><i class="dot active"></i>当前</span>
          <span><i class="dot done"></i>已答</span>
          <span><i class="dot todo"></i>未答</span>
        </div>
      </aside>
    </div>

    <div v-else class="quiz-empty">当前任务暂无可作答试卷</div>
  </section>
</template>

<style scoped>
.quiz-page {
  --primary-color: #1a62ff;
  --success-color: #00c48c;
  --warning-color: #ff7d00;
  --text-main: #1d2129;
  --text-regular: #4e5969;
  --text-secondary: #86909c;
  --border-light: #f2f3f5;
  --bg-white: #ffffff;
  --bg-soft: #f7f8fa;
  --card-shadow: 0 4px 16px rgba(0, 0, 0, 0.03);

  display: flex;
  flex-direction: column;
  gap: 18px;
  color: var(--text-main);
}

.quiz-header,
.meta-card,
.progress-card,
.question-panel,
.answer-card {
  border: 1px solid var(--border-light);
  border-radius: 16px;
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
}

.quiz-header {
  display: grid;
  grid-template-columns: 150px minmax(0, 1fr) 120px;
  align-items: center;
  gap: 16px;
  padding: 20px 24px;
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 13px;
  text-decoration: none;
}

.back-link:hover {
  color: var(--primary-color);
}

h1,
h2,
p {
  margin: 0;
}

.quiz-title h1 {
  font-size: 22px;
  text-align: center;
}

.quiz-title p {
  margin-top: 6px;
  color: var(--text-secondary);
  font-size: 13px;
  text-align: center;
}

.timer-box {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 38px;
  border-radius: 12px;
  color: var(--warning-color);
  background: #fff7e8;
  font-weight: 800;
}

.quiz-meta {
  display: grid;
  grid-template-columns: repeat(3, 150px) minmax(260px, 1fr);
  gap: 14px;
}

.meta-card,
.progress-card {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 16px;
  color: var(--text-regular);
  font-size: 14px;
}

.meta-card .el-icon {
  color: var(--primary-color);
}

.progress-card .el-progress {
  flex: 1;
}

.progress-card strong {
  color: var(--primary-color);
}


.quiz-empty {
  display: grid;
  min-height: 260px;
  place-items: center;
  border: 1px solid var(--border-light);
  border-radius: 16px;
  color: var(--text-secondary);
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
  font-weight: 700;
}
.quiz-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 280px;
  gap: 18px;
}

.question-panel {
  padding: 26px;
}

.question-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
}

.question-type,
.score-chip {
  display: inline-flex;
  align-items: center;
  width: fit-content;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 800;
}

.question-type {
  margin-bottom: 12px;
  padding: 4px 10px;
  color: var(--primary-color);
  background: #eef3ff;
}

.question-head h2 {
  font-size: 20px;
  line-height: 1.55;
}

.score-chip {
  flex-shrink: 0;
  padding: 6px 10px;
  color: var(--warning-color);
  background: #fff7e8;
}

.option-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 26px;
}

.option-row {
  display: flex;
  align-items: center;
  gap: 14px;
  min-height: 54px;
  padding: 12px 16px;
  border: 1px solid #e5e6eb;
  border-radius: 12px;
  color: var(--text-main);
  background: #ffffff;
  text-align: left;
  cursor: pointer;
}

.option-row span {
  width: 30px;
  height: 30px;
  display: grid;
  place-items: center;
  flex-shrink: 0;
  border-radius: 50%;
  color: var(--text-secondary);
  background: var(--bg-soft);
  font-weight: 800;
}

.option-row strong {
  font-size: 15px;
  font-weight: 600;
}

.option-row.is-selected {
  border-color: #bdd0ff;
  background: #f6f8ff;
}

.option-row.is-selected span {
  color: #ffffff;
  background: var(--primary-color);
}

.text-answer {
  margin-top: 26px;
}

.question-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 28px;
}

.ghost-btn,
.primary-btn,
.submit-btn {
  min-width: 96px;
  height: 40px;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 800;
  cursor: pointer;
}

.ghost-btn {
  border: 1px solid #dce5ff;
  color: var(--primary-color);
  background: #ffffff;
}

.ghost-btn:disabled {
  color: #c9cdd4;
  border-color: #edf0f5;
  cursor: not-allowed;
}

.primary-btn,
.submit-btn {
  border: none;
  color: #ffffff;
  background: var(--primary-color);
}

.submit-btn {
  background: var(--success-color);
}

.answer-card {
  align-self: start;
  padding: 20px;
}

.answer-card h2 {
  font-size: 18px;
}

.answer-card p {
  margin-top: 6px;
  color: var(--text-secondary);
  font-size: 13px;
}

.answer-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 10px;
  margin-top: 18px;
}

.answer-index {
  height: 38px;
  border: 1px solid #e5e6eb;
  border-radius: 10px;
  color: var(--text-regular);
  background: #ffffff;
  font-weight: 800;
  cursor: pointer;
}

.answer-index.is-done {
  color: var(--success-color);
  border-color: #bff3df;
  background: #effdf8;
}

.answer-index.is-active {
  color: #ffffff;
  border-color: var(--primary-color);
  background: var(--primary-color);
}

.legend-list {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 18px;
  color: var(--text-secondary);
  font-size: 12px;
}

.legend-list span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.dot.active {
  background: var(--primary-color);
}

.dot.done {
  background: var(--success-color);
}

.dot.todo {
  background: #c9cdd4;
}

@media (max-width: 1120px) {
  
.quiz-empty {
  display: grid;
  min-height: 260px;
  place-items: center;
  border: 1px solid var(--border-light);
  border-radius: 16px;
  color: var(--text-secondary);
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
  font-weight: 700;
}
.quiz-layout {
    grid-template-columns: 1fr;
  }

  .quiz-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .quiz-header,
  .quiz-meta {
    grid-template-columns: 1fr;
  }

  .quiz-title h1,
  .quiz-title p {
    text-align: left;
  }

  .question-head {
    flex-direction: column;
  }
}

/* ========== 开始确认面板 ========== */
.timer-box.placeholder {
  color: var(--text-regular);
  background: var(--bg-soft);
}

.start-panel {
  display: grid;
  place-items: center;
  padding: 20px 0;
}

.start-card {
  width: min(640px, 100%);
  padding: 36px 40px;
  border: 1px solid var(--border-light);
  border-radius: 18px;
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
  text-align: center;
}

.start-icon {
  width: 72px;
  height: 72px;
  display: grid;
  place-items: center;
  margin: 0 auto 16px;
  border-radius: 50%;
  color: #ffffff;
  background: linear-gradient(135deg, #1a62ff, #4f8bff);
  font-size: 32px;
  box-shadow: 0 8px 20px rgba(26, 98, 255, 0.25);
}

.start-card h1 {
  font-size: 24px;
  margin-bottom: 8px;
}

.start-desc {
  color: var(--text-secondary);
  font-size: 14px;
  margin-bottom: 28px;
}

.info-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 20px;
}

.info-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px;
  border-radius: 12px;
  background: var(--bg-soft);
  text-align: left;
}

.info-label {
  color: var(--text-secondary);
  font-size: 12px;
}

.info-item strong {
  color: var(--text-main);
  font-size: 16px;
}

.type-summary {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
  margin-bottom: 22px;
  color: var(--primary-color);
  font-size: 13px;
  font-weight: 600;
}

.type-summary span {
  padding: 5px 12px;
  border-radius: 999px;
  background: #eef3ff;
}

.notice-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 16px;
  border-radius: 12px;
  background: #fff7e8;
  margin-bottom: 28px;
  text-align: left;
}

.notice-list p {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--warning-color);
  font-size: 13px;
}

.start-actions {
  display: flex;
  justify-content: center;
  gap: 12px;
}

.start-actions .ghost-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  text-decoration: none;
}

/* ========== 结果展示面板 ========== */
.result-wrapper {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.result-panel {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 18px;
  align-items: start;
}

.result-hero {
  padding: 48px 32px;
  border: 1px solid var(--border-light);
  border-radius: 20px;
  background: linear-gradient(135deg, #f0f4ff, #ffffff);
  box-shadow: var(--card-shadow);
  text-align: center;
}

.trophy-icon {
  width: 88px;
  height: 88px;
  display: grid;
  place-items: center;
  margin: 0 auto 18px;
  border-radius: 50%;
  color: #ffffff;
  background: linear-gradient(135deg, #ffb547, #ff7d00);
  font-size: 40px;
  box-shadow: 0 12px 24px rgba(255, 125, 0, 0.25);
}

.result-hero h1 {
  font-size: 26px;
  margin-bottom: 6px;
}

.result-subtitle {
  color: var(--text-secondary);
  font-size: 14px;
  margin-bottom: 24px;
}

.score-display {
  display: inline-flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 32px;
}

.score-value {
  font-size: 64px;
  font-weight: 800;
  color: var(--primary-color);
  line-height: 1;
}

.waiting-score { color: var(--primary-color); font-size: 18px; font-weight: 800; }
.waiting-detail { color: var(--primary-color); }

.score-total {
  font-size: 18px;
  color: var(--text-secondary);
  font-weight: 600;
}

.result-actions {
  display: flex;
  justify-content: center;
  gap: 12px;
}

.result-detail {
  padding: 24px;
  border: 1px solid var(--border-light);
  border-radius: 18px;
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
}

.result-detail h2 {
  font-size: 18px;
  margin-bottom: 18px;
}

.detail-grid {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.detail-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  border-radius: 12px;
  background: var(--bg-soft);
}

.detail-label {
  color: var(--text-secondary);
  font-size: 13px;
}

.detail-value {
  color: var(--text-main);
  font-size: 16px;
  font-weight: 700;
}

@media (max-width: 900px) {
  .result-panel {
    grid-template-columns: 1fr;
  }

  .info-grid {
    grid-template-columns: 1fr;
  }
}

/* ========== 答题回顾 ========== */
.review-card {
  padding: 28px;
  border: 1px solid var(--border-light);
  border-radius: 18px;
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
}

.review-card h2 {
  font-size: 20px;
  margin-bottom: 6px;
}

.review-desc {
  color: var(--text-secondary);
  font-size: 13px;
  margin-bottom: 22px;
}

.review-list {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.review-item {
  padding: 22px;
  border: 1px solid var(--border-light);
  border-radius: 14px;
  background: var(--bg-soft);
}

.review-item.is-correct {
  border-color: #bff3df;
  background: #effdf8;
}

.review-item.is-wrong {
  border-color: #ffd6cf;
  background: #fff5f3;
}

.review-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.review-index,
.review-type,
.review-score,
.review-flag {
  display: inline-flex;
  align-items: center;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.review-index {
  padding: 4px 10px;
  color: #ffffff;
  background: var(--primary-color);
}

.review-type {
  padding: 4px 10px;
  color: var(--primary-color);
  background: #ffffff;
}

.review-score {
  padding: 4px 10px;
  color: var(--warning-color);
  background: #fff7e8;
}

.review-flag {
  padding: 4px 10px;
}

.review-item.is-correct .review-flag {
  color: #ffffff;
  background: var(--success-color);
}

.review-item.is-wrong .review-flag {
  color: #ffffff;
  background: var(--danger-color);
}

.review-stem {
  margin-bottom: 14px;
  color: var(--text-main);
  font-size: 15px;
  line-height: 1.6;
  font-weight: 600;
}

.review-options {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 14px;
}

.review-option {
  padding: 8px 12px;
  border-radius: 8px;
  color: var(--text-regular);
  background: #ffffff;
  font-size: 13px;
}

.review-option.is-correct-option {
  color: var(--success-color);
  background: #e6fff7;
}

.review-option.is-student-option {
  border: 1px solid var(--primary-color);
  color: var(--primary-color);
  background: #eef3ff;
}

.review-answers {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 14px;
  border-top: 1px dashed var(--border-light);
}

.review-row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 10px;
  font-size: 13px;
}

.row-label {
  flex-shrink: 0;
  width: 80px;
  color: var(--text-secondary);
}

.review-row strong {
  color: var(--text-main);
}

.review-row .correct-text {
  color: var(--success-color);
}

.analysis-text {
  flex: 1;
  color: var(--text-regular);
  line-height: 1.6;
}
</style>
