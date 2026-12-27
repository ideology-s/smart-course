<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as echarts from 'echarts'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import {
  Delete,
  Download,
  MagicStick,
  Refresh,
  Plus,
  Search,
  Upload,
} from '@element-plus/icons-vue'
import { getTeacherClassAnalysis, getTeacherClassStats, getTeacherStudentStats, getTeacherCourseStats, getTeacherCourseGradeSettings, saveTeacherCourseGradeSettings, generateStudentLearningRecommendation, exportTeacherGradeReport } from '../../api/teacherGrades'
import type { ClassGradeStat, StudentGradeStat, CourseGradeStat, GradeComponentScore, AbilityNodeStat, LearningRecommendation } from '../../api/teacherGrades'

type ActiveTab = 'course' | 'class' | 'overview' | 'student'
type RiskLevel = 'normal' | 'watch' | 'risk'

interface CourseStat {
  id: number
  name: string
  code: string
  averageScore: number
  highestScore: number
  lowestScore: number
  examType: string
  department: string
  semester: string
  classCount: number
  studentCount: number
  taskCount: number
  updatedAt: string
}

interface GradeWeight {
  label: string
  value: number
  color: string
}

interface GradeSegment {
  label: string
  min: number
  max: number
  count: number
  color: string
}

interface SubmissionStat {
  title: string
  submitted: number
  total: number
  rate: number
  averageScore: number
}

interface ClassSelector {
  label: string
  value: string
}

interface ClassStat {
  id: number
  name: string
  courseName?: string
  studentCount: number
  averageScore: number
  passRate: number
  completionRate: number
  examAverage: number
  reportAverage: number
  weakPoints: string[]
  riskCount: number
}

interface StudentStat {
  id: number
  name: string
  studentNo: string
  className: string
  completionRate: number
  completedTasks: number
  totalTasks: number
  averageScore: number
  currentScore: number
  predictedScore: number
  activeWeight: number
  components: GradeComponentScore[]
  taskScores: TaskScore[]
  examScore: number
  reportScore: number
  videoCompletion: number
  weakPoints: string[]
  abilityNodes: AbilityNodeStat[]
  risk: RiskLevel
  trend: number[]
  lowTasks: string[]
}
interface TaskScore {
  id?: number
  title: string
  type: string
  score: number
  rawScore?: number
  totalScore?: number
  average: number
  status: string
  gradedAt?: string
}

interface StudentScorePart {
  label: string
  score: number
  weightedScore: number
  weight: number
  color: string
  method: string
  relatedTasks: string[]
  note: string
}

interface AbilityNode {
  label: string
  score: number
  status: 'strong' | 'steady' | 'weak' | 'empty'
  hasData: boolean
  source: string
  related: string
  action: string
  color: string
}

const emptyCourseStat: CourseStat = {
  id: 0,
  name: '',
  code: '',
  averageScore: 0,
  highestScore: 0,
  lowestScore: 0,
  examType: '',
  department: '',
  semester: '',
  classCount: 0,
  studentCount: 0,
  taskCount: 0,
  updatedAt: '',
}

const courseStats = ref<CourseStat[]>([])

const gradeWeightColors = ['#3b82f6', '#2fb8aa', '#f59e0b', '#e11d48', '#8b5cf6', '#06b6d4', '#84cc16', '#f97316']

const gradeWeights = ref<GradeWeight[]>([])

const taskSubmissionStats = ref<SubmissionStat[]>([])

const departmentOptions = computed(() => ['全部', ...Array.from(new Set(courseStats.value.map((course) => course.department).filter(Boolean)))])
const semesterOptions = computed(() => ['全部', ...Array.from(new Set(courseStats.value.map((course) => course.semester).filter(Boolean)))])
const classOptions = ['全部', '软件2301班', '软件2302班', '计科2301班']

const classStats = ref<ClassStat[]>([])

const students = ref<StudentStat[]>([])

const fallbackTaskScores: Record<number, TaskScore[]> = {
  1: [
    { title: '第1章课程导入测验', type: '测验', score: 92, average: 84, status: '已评分' },
    { title: '变量与类型章节报告', type: '报告', score: 94, average: 82, status: '已评分' },
    { title: '第3章循环结构测验', type: '测验', score: 88, average: 78, status: '已评分' },
  ],
  2: [
    { title: '第1章课程导入测验', type: '测验', score: 82, average: 84, status: '已评分' },
    { title: '变量与类型章节报告', type: '报告', score: 81, average: 82, status: '已评分' },
    { title: '第3章循环结构测验', type: '测验', score: 62, average: 78, status: '已评分' },
  ],
  3: [
    { title: '第1章课程导入测验', type: '测验', score: 70, average: 84, status: '已评分' },
    { title: 'Python环境搭建视频学习', type: '视频', score: 39, average: 86, status: '自动记录' },
    { title: '线性表顺序存储项目实践', type: '项目', score: 55, average: 79, status: '已评分' },
  ],
  4: [
    { title: '第1章课程导入测验', type: '测验', score: 84, average: 84, status: '已评分' },
    { title: '变量与类型章节报告', type: '报告', score: 86, average: 82, status: '已评分' },
    { title: '第3章循环结构测验', type: '测验', score: 80, average: 78, status: '已评分' },
  ],
  5: [
    { title: '课程导引阅读', type: '阅读', score: 90, average: 86, status: '已评分' },
    { title: '复杂度分析练习', type: '作业', score: 78, average: 81, status: '已评分' },
    { title: '项目可行性分析报告', type: '报告', score: 87, average: 83, status: '已评分' },
  ],
}

const gradeSegmentColors = ['#2fb8aa', '#3b82f6', '#f59e0b', '#ef7c2d', '#e11d48', '#8b5cf6', '#06b6d4', '#84cc16']
const defaultGradeSegments: GradeSegment[] = [
  { label: '优秀', min: 90, max: 100, count: 0, color: gradeSegmentColors[0] },
  { label: '良好', min: 80, max: 89, count: 0, color: gradeSegmentColors[1] },
  { label: '中等', min: 70, max: 79, count: 0, color: gradeSegmentColors[2] },
  { label: '及格', min: 60, max: 69, count: 0, color: gradeSegmentColors[3] },
  { label: '不及格', min: 0, max: 59, count: 0, color: gradeSegmentColors[4] },
]
const gradeSegments = ref<GradeSegment[]>(defaultGradeSegments.map((item) => ({ ...item })))
const distribution = computed(() => gradeSegments.value.map((item) => ({ ...item })))
const hasGradeWeights = computed(() => gradeWeights.value.some((item) => item.value > 0))
const hasGradeDistribution = computed(() => distribution.value.some((item) => item.count > 0))
const hasTaskStats = computed(() => taskSubmissionStats.value.length > 0)


const activeTab = ref<ActiveTab>('course')
const searchKeyword = ref('')
const selectedCourse = ref('')
const selectedDepartment = ref('全部')
const selectedSemester = ref('全部')
const selectedCourseId = ref(0)
const selectedClass = ref('全部')
const selectedVisibleClasses = ref(['全部'])
const selectedComponentClasses = ref(['全部'])
const selectedScoreRange = ref('全部')
const studentSearchKeyword = ref('')
const selectedStudentRisk = ref('全部')
const selectedWeakPoint = ref('全部')
const weightDialogVisible = ref(false)
const segmentDialogVisible = ref(false)
const gradeMaintenanceDialogVisible = ref(false)
const maintenanceClass = ref('全部')
const selectedCourses = ref<CourseStat[]>([])
const currentPage = ref(1)
const pageSize = ref(10)
const selectedStudent = ref<StudentStat | null>(null)
const selectedOverviewStudents = ref<StudentStat[]>([])
const learningRecommendations = ref<Record<number, LearningRecommendation>>({})
const recommendationLoadingStudentId = ref<number | null>(null)
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const router = useRouter()
const route = useRoute()
const openKnowledgePoint = (name: string) => {
  router.push({
    name: 'teacher-knowledge-graph',
    query: { course: selectedCourseRecord.value.name, node: name },
  })
}

const classFilterOptions = computed(() => classOptions)
const scoreRangeOptions = ['全部', '90分以上', '80-89分', '60-79分', '60分以下']
const riskFilterOptions = [
  { label: '全部', value: '全部' },
  { label: '预警', value: 'warning' },
  { label: '正常', value: 'normal' },
  { label: '需关注', value: 'watch' },
  { label: '高风险', value: 'risk' },
]
const weakPointOptions = computed(() => ['全部', ...Array.from(new Set(students.value.flatMap((student) => student.weakPoints)))])
const selectedCourseRecord = computed(() => courseStats.value.find((course) => course.id === selectedCourseId.value) ?? courseStats.value[0] ?? emptyCourseStat)
const selectedCourseClassStats = computed(() => classStats.value.filter((item) => item.courseName === selectedCourseRecord.value?.name))
const classSelectorOptions = computed<ClassSelector[]>(() => [
  { label: '全部班级', value: '全部' },
  ...selectedCourseClassStats.value.map((item) => ({ label: item.name, value: item.name })),
])
const weightTotal = computed(() => gradeWeights.value.reduce((sum, item) => sum + Number(item.value || 0), 0))
const weightRemaining = computed(() => Math.max(0, 100 - weightTotal.value))

const withWeightColors = (items: Array<{ label: string; value: number }>) => items.map((item, index) => ({
  label: item.label,
  value: Number(item.value || 0),
  color: gradeWeightColors[index % gradeWeightColors.length],
}))
const withSegmentColors = (items: Array<{ label: string; min: number; max: number; count?: number }>) => items.map((item, index) => ({
  label: item.label,
  min: Number(item.min || 0),
  max: Number(item.max || 0),
  count: Number(item.count || 0),
  color: gradeSegmentColors[index % gradeSegmentColors.length],
}))
const weightPayload = () => gradeWeights.value.map((item) => ({ label: item.label.trim(), value: Number(item.value || 0) }))
const segmentPayload = () => gradeSegments.value.map((item) => ({ label: item.label.trim(), min: Number(item.min || 0), max: Number(item.max || 0), count: 0 }))

async function loadCourseGradeSettings(courseName = selectedCourseRecord.value.name) {
  try {
    const response = await getTeacherCourseGradeSettings(courseName)
    gradeWeights.value = withWeightColors(response.data.weights || [])
    gradeSegments.value = withSegmentColors(response.data.distribution || [])
  } catch {
    gradeWeights.value = []
    gradeSegments.value = defaultGradeSegments.map((item) => ({ ...item }))
  }
}
const weightPreviewItems = computed<GradeWeight[]>(() => [
  ...gradeWeights.value.map((item) => ({ ...item, value: Number(item.value || 0) })),
  ...(gradeWeights.value.length && weightRemaining.value > 0 ? [{ label: '待分配', value: weightRemaining.value, color: '#cbd5e1' }] : []),
])
const maintenanceStudents = computed(() => {
  if (maintenanceClass.value === '全部') return students.value
  return students.value.filter((student) => student.className === maintenanceClass.value)
})

const selectedClassStats = computed(() => {
  if (selectedVisibleClasses.value.includes('全部')) return selectedCourseClassStats.value
  return selectedCourseClassStats.value.filter((item) => selectedVisibleClasses.value.includes(item.name))
})

const componentClassOptions = computed<ClassSelector[]>(() => [
  { label: '全部已选班级', value: '全部' },
  ...selectedClassStats.value.map((item) => ({ label: item.name, value: item.name })),
])

const componentAverageStats = ref<Array<{ label: string; value: number; color: string }>>([])

const filteredStudents = computed(() => {
  const keyword = studentSearchKeyword.value.trim().toLowerCase()

  return students.value.filter((student) => {
    const matchesKeyword = !keyword || [student.name, student.studentNo]
      .some((value) => value.toLowerCase().includes(keyword))
    const matchesClass = selectedClass.value === '全部' || student.className === selectedClass.value
    const totalScore = getWeightedTotal(student)
    const matchesScore = selectedScoreRange.value === '全部'
      || (selectedScoreRange.value === '90分以上' && totalScore >= 90)
      || (selectedScoreRange.value === '80-89分' && totalScore >= 80 && totalScore < 90)
      || (selectedScoreRange.value === '60-79分' && totalScore >= 60 && totalScore < 80)
      || (selectedScoreRange.value === '60分以下' && totalScore < 60)

    const matchesRisk = selectedStudentRisk.value === '全部'
      || (selectedStudentRisk.value === 'warning' ? student.risk !== 'normal' : student.risk === selectedStudentRisk.value)

    return matchesKeyword && matchesClass && matchesScore && matchesRisk
  })
})

const filteredCourses = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return courseStats.value.filter((course) => {
    const matchesKeyword = !keyword || [course.name, course.code].some((value) => value.toLowerCase().includes(keyword))
    const matchesDepartment = selectedDepartment.value === '全部' || course.department === selectedDepartment.value
    const matchesSemester = selectedSemester.value === '全部' || course.semester === selectedSemester.value

    return matchesKeyword && matchesDepartment && matchesSemester
  })
})

const pagedCourses = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredCourses.value.slice(start, start + pageSize.value)
})

const pagedStudents = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredStudents.value.slice(start, start + pageSize.value)
})

const selectedStudentTasks = computed<TaskScore[]>(() => selectedStudent.value ? (selectedStudent.value.taskScores?.length ? selectedStudent.value.taskScores : fallbackTaskScores[selectedStudent.value.id] ?? []) : [])
const selectedStudentRecommendation = computed(() => selectedStudent.value ? learningRecommendations.value[selectedStudent.value.id] : undefined)
const selectedStudentClassId = computed(() => {
  const student = selectedStudent.value
  if (!student) return undefined
  return classStats.value.find((item) => item.name === student.className)?.id
})
const selectedStudentAbilityNodes = computed<AbilityNodeStat[]>(() => selectedStudent.value ? selectedStudent.value.abilityNodes || [] : [])
const abilityTrendText = (node: AbilityNodeStat) => {
  const delta = Math.abs(Number(node.trendDelta || 0)).toFixed(1)
  if (node.trend === 'up') return `上升 ${delta}`
  if (node.trend === 'down') return `下降 ${delta}`
  return '稳定'
}
const abilityMetricText = (value?: number) => `${Math.round(Number(value || 0))}%`

const selectedStudentScoreParts = computed<StudentScorePart[]>(() => {
  const student = selectedStudent.value
  if (!student) return []
  if (student.components?.length) {
    return student.components.map((component, index) => ({
      label: component.label,
      score: Number(component.score || 0),
      weightedScore: Number(component.weightedScore || 0),
      weight: Number(component.weight || 0),
      color: gradeWeightColors[index % gradeWeightColors.length],
      method: component.active ? `已激活 · 关联 ${component.taskCount} 个任务` : '未激活 · 暂无绑定任务',
      relatedTasks: component.active ? [`${component.earned}/${component.possible} 分`] : ['暂无绑定任务'],
      note: component.active
        ? '项内按关联任务得分总和 / 任务满分总和折算为百分制，再按总评占比贡献。'
        : '该成绩项保留在总评结构中，但未绑定任务，不参与当前成绩。',
    }))
  }
  return [
    { label: '综合成绩', score: getWeightedTotal(student), weightedScore: getWeightedTotal(student), weight: 100, color: gradeWeightColors[0], method: '来自学生成绩统计接口', relatedTasks: ['后端暂未返回细分成绩项'], note: '当前仅展示真实综合成绩；需要细分到测验、作业、报告、资源学习时，请先在成绩占比中绑定对应任务。' },
  ]
})

const clampAbilityScore = (value: number | undefined) => Math.max(0, Math.min(100, Math.round(Number(value || 0))))
const abilityStatusOf = (score: number, hasData = true): AbilityNode['status'] => !hasData ? 'empty' : score >= 85 ? 'strong' : score >= 70 ? 'steady' : 'weak'
const findComponentByKeywords = (student: StudentStat, keywords: string[]) => {
  const normalizedKeywords = keywords.map((item) => item.toLowerCase())
  return student.components?.find((component) => {
    const label = String(component.label || '').toLowerCase()
    return normalizedKeywords.some((keyword) => label.includes(keyword))
  })
}
const componentAbilitySeed = (
  student: StudentStat,
  keywords: string[],
  fallbackScore: number | undefined,
  fallbackHasData: boolean,
) => {
  const component = findComponentByKeywords(student, keywords)
  if (component) {
    return {
      score: Number(component.score || 0),
      hasData: Boolean(component.active || component.taskCount > 0 || component.possible > 0),
      related: component.active ? `${component.earned}/${component.possible} 分 · ${component.taskCount} 个绑定任务` : '该成绩项暂无已评分任务',
    }
  }
  return {
    score: Number(fallbackScore || 0),
    hasData: fallbackHasData,
    related: fallbackHasData ? '来自课程统计数据' : '暂无真实数据源',
  }
}

const selectedStudentAbilityMap = computed<AbilityNode[]>(() => {
  const student = selectedStudent.value
  if (!student) return []
  const knowledge = componentAbilitySeed(student, ['测验', '考试', 'quiz', 'exam'], undefined, false)
  const taskExecution = componentAbilitySeed(student, ['作业', '任务', '阅读', 'homework', 'task'], student.completionRate, student.totalTasks > 0)
  const practice = componentAbilitySeed(student, ['报告', '项目', '实践', 'report', 'project'], undefined, false)
  const resource = componentAbilitySeed(student, ['视频', '资源', 'video', 'resource'], undefined, false)
  const activeComponentScores = student.components
    .filter((component) => component.active && component.possible > 0)
    .map((component) => Number(component.score || 0))
  const stabilityScore = activeComponentScores.length
    ? 100 - Math.min(100, Math.max(...activeComponentScores) - Math.min(...activeComponentScores))
    : undefined
  const abilitySeeds = [
    {
      label: '知识理解',
      score: knowledge.score,
      hasData: knowledge.hasData,
      source: '测验/考试成绩',
      related: knowledge.related,
      action: '优先回看低分测验对应章节，并完成错题订正。',
      color: '#3b82f6',
    },
    {
      label: '任务执行',
      score: taskExecution.score,
      hasData: taskExecution.hasData,
      source: '任务提交与完成率',
      related: taskExecution.related,
      action: '补齐未完成任务，保持每周稳定提交节奏。',
      color: '#2fb8aa',
    },
    {
      label: '实践应用',
      score: practice.score,
      hasData: practice.hasData,
      source: '报告/项目评分',
      related: practice.related,
      action: '针对报告批注和项目薄弱环节做二次完善。',
      color: '#f59e0b',
    },
    {
      label: '资源学习',
      score: resource.score,
      hasData: resource.hasData,
      source: '视频与资源学习记录',
      related: resource.related,
      action: '补看未完成资源，并结合随堂测验检查吸收情况。',
      color: '#8b5cf6',
    },
    {
      label: '学习稳定性',
      score: stabilityScore,
      hasData: activeComponentScores.length >= 2,
      source: '成绩项波动情况',
      related: activeComponentScores.length >= 2 ? `${activeComponentScores.length} 个真实成绩项参与计算` : '暂无足够成绩项计算稳定性',
      action: '关注成绩波动较大的任务，固定复盘周期。',
      color: '#06b6d4',
    },
  ]
  return abilitySeeds.map((item) => {
    const score = clampAbilityScore(item.score)
    return { ...item, score, status: abilityStatusOf(score, item.hasData) }
  })
})

const selectedStudentAbilitySummary = computed(() => {
  const nodes = selectedStudentAbilityMap.value.filter((node) => node.hasData)
  if (!nodes.length) return { weakCount: 0, average: 0, weakest: undefined as AbilityNode | undefined }
  const weakNodes = nodes.filter((node) => node.status === 'weak')
  const weakest = [...nodes].sort((a, b) => a.score - b.score)[0]
  return {
    weakCount: weakNodes.length,
    average: Math.round(nodes.reduce((total, node) => total + node.score, 0) / nodes.length),
    weakest,
  }
})

const studentScoreColumns = computed<Array<{ label: string; weight: number }>>(() => {
  const labels = gradeWeights.value.length
    ? gradeWeights.value.map((item) => ({ label: item.label, weight: Number(item.value || 0) }))
    : Array.from(new Map(students.value.flatMap((student) => student.components || []).map((item) => [item.label, { label: item.label, weight: Number(item.weight || 0) }])).values())
  return labels.length ? labels : [
    { label: '测验', weight: 35 },
    { label: '作业', weight: 25 },
    { label: '报告/项目', weight: 30 },
    { label: '视频学习', weight: 10 },
  ]
})

const getComponentScore = (student: StudentStat, label: string) => student.components?.find((item) => item.label === label)
const getWeightedScore = (student: StudentStat, label: string, weight: number) => {
  const component = getComponentScore(student, label)
  if (component) return Math.round(Number(component.weightedScore || 0))
  const fallback = label === '测验' ? student.examScore : label === '作业' ? student.completionRate : label === '报告/项目' ? student.reportScore : student.videoCompletion
  return Math.round(Number(fallback || 0) * weight / 100)
}
const getWeightedTotal = (student: StudentStat) => Math.round(Number(student.currentScore || student.averageScore || 0))
const updateWeightedScore = (_student: StudentStat, _label: string, _weight: number, _value: number | undefined) => {
  showTeacherToast?.('当前成绩由已绑定任务实时计算，请到任务批改或成绩占比中调整')
}
const finishScoreEdit = (student: StudentStat) => {
  showTeacherToast?.(`${student.name}的成绩已更新`)
}
const blurScoreInput = (event: KeyboardEvent) => {
  const target = event.target
  if (target instanceof HTMLInputElement) target.blur()
}
const selectScoreInput = (event: FocusEvent) => {
  const target = event.target
  if (target instanceof HTMLInputElement) target.select()
}

const formatRelatedTasks = (tasks: string[]) => tasks.join('、')

watch([searchKeyword, selectedDepartment, selectedSemester, selectedClass, selectedScoreRange, studentSearchKeyword, selectedStudentRisk, selectedWeakPoint], () => {
  currentPage.value = 1
})

watch([filteredCourses, filteredStudents], () => {
  const total = activeTab.value === 'course' ? filteredCourses.value.length : activeTab.value === 'overview' ? filteredStudents.value.length : filteredStudents.value.length
  const maxPage = Math.max(1, Math.ceil(total / pageSize.value))
  if (currentPage.value > maxPage) currentPage.value = maxPage
})

watch([filteredStudents, activeTab], () => {
  if (activeTab.value !== 'student') return
  if (!filteredStudents.value.length) {
    selectedStudent.value = null
    return
  }

  const hasSelectedStudent = selectedStudent.value
    ? filteredStudents.value.some((student) => student.id === selectedStudent.value?.id)
    : false
  if (!hasSelectedStudent) selectedStudent.value = filteredStudents.value[0]
})

const getRiskMeta = (risk: RiskLevel) => {
  const map = {
    normal: { label: '正常', className: 'risk-normal' },
    watch: { label: '需关注', className: 'risk-watch' },
    risk: { label: '高风险', className: 'risk-high' },
  }
  return map[risk]
}


type ChartInstance = ReturnType<typeof echarts.init>
const weightPieRef = ref<HTMLDivElement | null>(null)
const weightDialogPieRef = ref<HTMLDivElement | null>(null)
const scorePieRef = ref<HTMLDivElement | null>(null)
const classAverageChartRef = ref<HTMLDivElement | null>(null)
const componentAverageChartRef = ref<HTMLDivElement | null>(null)
const taskSubmitChartRef = ref<HTMLDivElement | null>(null)
const taskAverageChartRef = ref<HTMLDivElement | null>(null)
const studentScorePieRef = ref<HTMLDivElement | null>(null)
const studentTaskLineChartRef = ref<HTMLDivElement | null>(null)
let weightPieChart: ChartInstance | null = null
let weightDialogPieChart: ChartInstance | null = null
let scorePieChart: ChartInstance | null = null
let classAverageChart: ChartInstance | null = null
let componentAverageChart: ChartInstance | null = null
let taskSubmitChart: ChartInstance | null = null
let taskAverageChart: ChartInstance | null = null
let studentScorePieChart: ChartInstance | null = null
let studentTaskLineChart: ChartInstance | null = null

const ensureChart = (target: HTMLDivElement | null, current: ChartInstance | null) => {
  if (!target) return null

  if (current) {
    if (current.getDom() === target) return current
    current.dispose()
  }

  return echarts.getInstanceByDom(target) ?? echarts.init(target)
}

const commonChartText = {
  color: '#64748b',
  fontSize: 12,
  fontFamily: 'Inter, "Microsoft YaHei", Arial, sans-serif',
}

const renderWeightDialogChart = () => {
  if (!weightDialogVisible.value) return

  weightDialogPieChart = ensureChart(weightDialogPieRef.value, weightDialogPieChart)
  weightDialogPieChart?.setOption({
    color: weightPreviewItems.value.map((item) => item.color),
    tooltip: { trigger: 'item', formatter: '{b}: {c}% ({d}%)' },
    series: [{
      name: '成绩占比',
      type: 'pie',
      radius: '64%',
      center: ['50%', '50%'],
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#ffffff', borderWidth: 2, shadowBlur: 18, shadowColor: 'rgba(15, 23, 42, 0.12)' },
      label: { show: false },
      labelLine: { show: false },
      data: weightPreviewItems.value.map((item) => ({ name: item.label || '未命名项', value: Number(item.value || 0) })),
    }],
  }, true)
}

const scheduleRenderWeightDialogChart = () => nextTick(() => {
  renderWeightDialogChart()
  weightDialogPieChart?.resize()
})
const renderStudentCharts = () => {
  if (activeTab.value !== 'student' || !selectedStudent.value) return

  const parts = selectedStudentScoreParts.value
  const tasks = selectedStudentTasks.value

  studentScorePieChart = ensureChart(studentScorePieRef.value, studentScorePieChart)
  studentScorePieChart?.setOption({
    color: parts.map((part) => part.color),
    tooltip: {
      trigger: 'item',
      formatter: (params: any) => {
        const part = parts[params.dataIndex]
        return `${part.label}<br/>得分：${part.score}分<br/>占比：${part.weight}%<br/>${part.method}`
      },
    },
    graphic: [{
      type: 'group',
      left: 'center',
      top: 'center',
      children: [
        { type: 'text', style: { text: String(selectedStudent.value.averageScore), fill: '#14213d', fontSize: 34, fontWeight: 800, textAlign: 'center' }, left: 'center', top: -22 },
        { type: 'text', style: { text: '总评', fill: '#64748b', fontSize: 12, fontWeight: 700, textAlign: 'center' }, left: 'center', top: 18 },
      ],
    }],
    series: [{
      name: '成绩构成',
      type: 'pie',
      radius: ['48%', '72%'],
      center: ['50%', '50%'],
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#ffffff', borderWidth: 2, shadowBlur: 16, shadowColor: 'rgba(15, 23, 42, 0.10)' },
      label: { show: false },
      labelLine: { show: false },
      data: parts.map((part) => ({ name: part.label, value: part.weight })),
    }],
  }, true)

  studentTaskLineChart = ensureChart(studentTaskLineChartRef.value, studentTaskLineChart)
  studentTaskLineChart?.setOption({
    color: ['#2563eb'],
    grid: { top: 44, right: 46, bottom: 68, left: 58 },
    tooltip: {
      trigger: 'axis',
      formatter: (params: any) => {
        const task = tasks[params?.[0]?.dataIndex ?? 0]
        return `${task.title}<br/>得分：${task.score}<br/>班级均分：${task.average}<br/>状态：${task.status}`
      },
    },
    xAxis: {
      type: 'category',
      boundaryGap: true,
      data: tasks.map((task) => task.title),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#d8e2ef' } },
      axisLabel: { ...commonChartText, interval: 0, width: 120, overflow: 'break', lineHeight: 16, margin: 14 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      interval: 20,
      axisLabel: commonChartText,
      splitLine: { lineStyle: { color: '#eef4fb' } },
    },
    series: [{
      name: '任务得分',
      type: 'line',
      data: tasks.map((task) => task.score),
      smooth: true,
      symbol: 'circle',
      symbolSize: 11,
      lineStyle: { color: '#2563eb', width: 3 },
      itemStyle: { color: '#2563eb', borderColor: '#ffffff', borderWidth: 3, shadowBlur: 8, shadowColor: 'rgba(37, 99, 235, 0.25)' },
      areaStyle: { color: 'rgba(37, 99, 235, 0.08)' },
      label: { show: true, position: 'top', color: '#1d4ed8', fontWeight: 800 },
    }],
  }, true)

}

const scheduleRenderStudentCharts = () => nextTick(() => {
  window.requestAnimationFrame(() => {
    renderStudentCharts()
    studentScorePieChart?.resize()
    studentTaskLineChart?.resize()
  })
})

const renderGradeCharts = () => {
  if (activeTab.value !== 'class') return

  weightPieChart = ensureChart(weightPieRef.value, weightPieChart)
  scorePieChart = ensureChart(scorePieRef.value, scorePieChart)
  classAverageChart = ensureChart(classAverageChartRef.value, classAverageChart)
  componentAverageChart = ensureChart(componentAverageChartRef.value, componentAverageChart)
  taskSubmitChart = ensureChart(taskSubmitChartRef.value, taskSubmitChart)
  taskAverageChart = ensureChart(taskAverageChartRef.value, taskAverageChart)

  weightPieChart?.setOption({
    color: gradeWeights.value.map((item) => item.color),
    tooltip: { trigger: 'item', formatter: '{b}: {c}% ({d}%)' },
    series: [{
      name: '总成绩占比',
      type: 'pie',
      radius: '66%',
      center: ['50%', '50%'],
      minShowLabelAngle: 4,
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#ffffff', borderWidth: 2, shadowBlur: 18, shadowColor: 'rgba(15, 23, 42, 0.12)' },
      label: { show: true, formatter: '{b}', position: 'outside', color: '#64748b', fontSize: 12, width: 72, overflow: 'truncate' },
      labelLine: { show: true, length: 12, length2: 8, lineStyle: { width: 1.2 } },
      labelLayout: { hideOverlap: true },
      data: gradeWeights.value.map((item) => ({ name: item.label, value: item.value })),
    }],
  }, true)

  scorePieChart?.setOption({
    color: distribution.value.map((item) => item.color),
    tooltip: {
      trigger: 'item',
      formatter: (params: any) => {
        const item = distribution.value[params.dataIndex]
        return `${item.label}<br/>分数段：${item.min}-${item.max}分<br/>人数：${item.count}人 (${params.percent}%)`
      },
    },
    series: [{
      name: '成绩分布',
      type: 'pie',
      radius: '66%',
      center: ['50%', '50%'],
      minShowLabelAngle: 4,
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#ffffff', borderWidth: 2, shadowBlur: 18, shadowColor: 'rgba(15, 23, 42, 0.12)' },
      label: { show: true, formatter: '{b}', position: 'outside', color: '#64748b', fontSize: 12, width: 72, overflow: 'truncate' },
      labelLine: { show: true, length: 12, length2: 8, lineStyle: { width: 1.2 } },
      labelLayout: { hideOverlap: true },
      data: distribution.value.map((item) => ({ name: item.label, value: item.count })),
    }],
  }, true)

  classAverageChart?.setOption({
    grid: { top: 28, right: 22, bottom: 58, left: 48 },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    xAxis: {
      type: 'category',
      data: selectedClassStats.value.map((item) => item.name),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#dce4f0' } },
      axisLabel: { ...commonChartText, rotate: 24 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      interval: 20,
      splitLine: { lineStyle: { color: '#eef4fb' } },
      axisLabel: commonChartText,
    },
    series: [{
      name: '班级平均分',
      type: 'bar',
      data: selectedClassStats.value.map((item) => item.averageScore),
      barWidth: 42,
      itemStyle: { color: '#d99a2b', borderRadius: [4, 4, 0, 0] },
      label: { show: true, position: 'top', color: '#14213d', fontWeight: 800 },
    }],
  }, true)

  componentAverageChart?.setOption({
    color: componentAverageStats.value.map((item) => item.color),
    grid: { top: 28, right: 22, bottom: 58, left: 48 },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (params: any) => {
        const item = componentAverageStats.value[params?.[0]?.dataIndex ?? 0]
        return `${item.label}<br/>平均分：${item.value}`
      },
    },
    xAxis: {
      type: 'category',
      data: componentAverageStats.value.map((item) => item.label),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#dce4f0' } },
      axisLabel: { ...commonChartText, rotate: 18 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      interval: 20,
      splitLine: { lineStyle: { color: '#eef4fb' } },
      axisLabel: commonChartText,
    },
    series: [{
      name: '部分平均分',
      type: 'bar',
      data: componentAverageStats.value.map((item) => ({ value: item.value, itemStyle: { color: item.color } })),
      barWidth: 42,
      itemStyle: { borderRadius: [4, 4, 0, 0] },
      label: { show: true, position: 'top', color: '#14213d', fontWeight: 800 },
    }],
  }, true)

  taskSubmitChart?.setOption({
    color: ['#3b82f6'],
    grid: { top: 34, right: 32, bottom: 62, left: 72 },
    tooltip: {
      trigger: 'axis',
      formatter: (params: any) => {
        const dataIndex = params?.[0]?.dataIndex ?? 0
        const item = taskSubmissionStats.value[dataIndex]
        return `${item.title}<br/>提交率：${item.rate}%<br/>提交人数：${item.submitted}/${item.total}`
      },
    },
    xAxis: {
      type: 'category',
      boundaryGap: true,
      data: taskSubmissionStats.value.map((item) => item.title),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#dce4f0' } },
      axisLabel: { ...commonChartText, rotate: 24 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      interval: 20,
      axisLabel: { ...commonChartText, formatter: '{value}%' },
      splitLine: { lineStyle: { color: '#eef4fb' } },
    },
    series: [{
      name: '提交率',
      type: 'line',
      data: taskSubmissionStats.value.map((item) => item.rate),
      smooth: true,
      symbol: 'circle',
      symbolSize: 11,
      lineStyle: { color: '#3b82f6', width: 3 },
      itemStyle: { color: '#3b82f6', borderColor: '#ffffff', borderWidth: 2 },
      areaStyle: { color: 'rgba(59, 130, 246, 0.08)' },
      label: {
        show: true,
        position: 'top',
        color: '#2563eb',
        fontWeight: 800,
        formatter: (params: any) => `${taskSubmissionStats.value[params.dataIndex].rate}%`,
      },
    }],
  }, true)

  taskAverageChart?.setOption({
    color: ['#d99a2b'],
    grid: { top: 28, right: 22, bottom: 62, left: 48 },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (params: any) => {
        const item = taskSubmissionStats.value[params?.[0]?.dataIndex ?? 0]
        return `${item.title}<br/>平均得分：${item.averageScore}`
      },
    },
    xAxis: {
      type: 'category',
      data: taskSubmissionStats.value.map((item) => item.title),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#dce4f0' } },
      axisLabel: { ...commonChartText, rotate: 24 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      interval: 20,
      axisLabel: commonChartText,
      splitLine: { lineStyle: { color: '#eef4fb' } },
    },
    series: [{
      name: '任务平均得分',
      type: 'bar',
      data: taskSubmissionStats.value.map((item) => item.averageScore),
      barWidth: 34,
      itemStyle: { color: '#d99a2b', borderRadius: [4, 4, 0, 0] },
      label: { show: true, position: 'top', color: '#14213d', fontWeight: 800 },
    }],
  }, true)
}
const resizeGradeCharts = () => {
  weightPieChart?.resize()
  weightDialogPieChart?.resize()
  scorePieChart?.resize()
  classAverageChart?.resize()
  componentAverageChart?.resize()
  taskSubmitChart?.resize()
  taskAverageChart?.resize()
  studentScorePieChart?.resize()
  studentTaskLineChart?.resize()
}

const disposeGradeCharts = () => {
  weightPieChart?.dispose()
  weightDialogPieChart?.dispose()
  scorePieChart?.dispose()
  classAverageChart?.dispose()
  componentAverageChart?.dispose()
  taskSubmitChart?.dispose()
  taskAverageChart?.dispose()
  studentScorePieChart?.dispose()
  studentTaskLineChart?.dispose()
  weightPieChart = null
  weightDialogPieChart = null
  scorePieChart = null
  classAverageChart = null
  componentAverageChart = null
  taskSubmitChart = null
  taskAverageChart = null
  studentScorePieChart = null
  studentTaskLineChart = null
}

const scheduleRenderGradeCharts = () => nextTick(() => {
  window.requestAnimationFrame(() => {
    window.requestAnimationFrame(() => {
      renderGradeCharts()
      resizeGradeCharts()
    })
  })
})

const handleSearch = () => {
  showTeacherToast?.(activeTab.value === 'overview' ? '成绩速览筛选条件已更新' : '成绩分析筛选条件已更新')
}

const handleReset = () => {
  searchKeyword.value = ''
  studentSearchKeyword.value = ''
  selectedClass.value = '全部'
  selectedDepartment.value = '全部'
  selectedSemester.value = '全部'
  selectedScoreRange.value = '全部'
  selectedStudentRisk.value = '全部'
  selectedWeakPoint.value = '全部'
  currentPage.value = 1
  showTeacherToast?.('成绩分析筛选条件已重置')
}

const switchTab = (tab: ActiveTab, className?: string) => {
  activeTab.value = tab
  currentPage.value = 1
  if (className) {
    selectedClass.value = className
    selectedVisibleClasses.value = [className]
    return
  }

  if (tab === 'overview') {
    selectedClass.value = '全部'
    selectedScoreRange.value = '全部'
    selectedStudentRisk.value = '全部'
    selectedWeakPoint.value = '全部'
    studentSearchKeyword.value = ''
  }
}

const openCourseClassAnalysis = (course: CourseStat) => {
  selectedCourseId.value = course.id
  selectedCourse.value = course.name
  selectedClass.value = '全部'
  selectedVisibleClasses.value = ['全部']
  selectedComponentClasses.value = ['全部']
  activeTab.value = 'class'
}

const openWeightSetting = (course: CourseStat) => {
  selectedCourseId.value = course.id
  selectedCourse.value = course.name
  void loadCourseGradeSettings(course.name).then(scheduleRenderWeightDialogChart)
  weightDialogVisible.value = true
}

const openSegmentSetting = (course: CourseStat) => {
  selectedCourseId.value = course.id
  selectedCourse.value = course.name
  void loadCourseGradeSettings(course.name)
  segmentDialogVisible.value = true
}

const openCourseGradeOverview = (course: CourseStat) => {
  selectedCourseId.value = course.id
  selectedCourse.value = course.name
  selectedClass.value = '全部'
  selectedScoreRange.value = '全部'
  searchKeyword.value = ''
  studentSearchKeyword.value = ''
  selectedStudentRisk.value = '全部'
  selectedWeakPoint.value = '全部'
  selectedVisibleClasses.value = ['全部']
  currentPage.value = 1
  activeTab.value = 'overview'
}

const clearActionQuery = () => {
  const nextQuery = { ...route.query }
  delete nextQuery.action
  void router.replace({ path: route.path, query: nextQuery })
}

const openGradeRiskOverview = () => {
  const course = selectedCourseRecord.value
  if (course.id) {
    selectedCourseId.value = course.id
    selectedCourse.value = course.name
  }
  selectedClass.value = '全部'
  selectedScoreRange.value = '全部'
  searchKeyword.value = ''
  studentSearchKeyword.value = ''
  selectedStudentRisk.value = 'warning'
  selectedWeakPoint.value = '全部'
  selectedVisibleClasses.value = ['全部']
  currentPage.value = 1
  activeTab.value = 'overview'
}

const openInitialGradeAction = () => {
  if (route.query.action !== 'risk') return
  openGradeRiskOverview()
  clearActionQuery()
}

const openCourseStudents = () => {
  openCourseGradeOverview(selectedCourseRecord.value)
}

const openClassStudents = (className: string) => {
  selectedClass.value = className
  selectedScoreRange.value = '全部'
  searchKeyword.value = ''
  studentSearchKeyword.value = ''
  selectedStudentRisk.value = '全部'
  selectedWeakPoint.value = '全部'
  selectedVisibleClasses.value = [className]
  currentPage.value = 1
  activeTab.value = 'overview'
}

const handleStudentSelectionChange = (rows: StudentStat[]) => {
  selectedOverviewStudents.value = rows
}

const openSelectedStudentDetail = () => {
  const target = selectedOverviewStudents.value[0] ?? filteredStudents.value[0]
  if (!target) {
    showTeacherToast?.('请先选择学生')
    return
  }
  openStudentDetail(target)
}
const openStudentDetail = (student: StudentStat) => {
  selectedStudent.value = student
  activeTab.value = 'student'
  scheduleRenderStudentCharts()
}

const queryString = (value: unknown) => Array.isArray(value) ? String(value[0] || '') : String(value || '')
const queryNumber = (value: unknown) => {
  const parsed = Number(queryString(value))
  return Number.isFinite(parsed) && parsed > 0 ? parsed : undefined
}

const selectCourseByClassName = (className: string) => {
  const classStat = classStats.value.find((item) => item.name === className)
  const course = courseStats.value.find((item) => item.name === classStat?.courseName)
  if (!course) return
  selectedCourseId.value = course.id
  selectedCourse.value = course.name
}

const openRouteStudentTarget = () => {
  const tab = queryString(route.query.tab)
  if (tab !== 'overview' && tab !== 'student') return false

  const studentId = queryNumber(route.query.studentId)
  const studentNo = queryString(route.query.studentNo)
  const className = queryString(route.query.className)
  const target = students.value.find((student) => student.id === studentId)
    ?? students.value.find((student) => student.studentNo === studentNo && (!className || student.className === className))
  const targetClassName = target?.className || className

  if (targetClassName) {
    selectedClass.value = targetClassName
    selectedVisibleClasses.value = [targetClassName]
    selectCourseByClassName(targetClassName)
  } else {
    selectedClass.value = '全部'
    selectedVisibleClasses.value = ['全部']
  }
  selectedScoreRange.value = '全部'
  searchKeyword.value = ''
  studentSearchKeyword.value = target?.studentNo || studentNo
  selectedStudentRisk.value = '全部'
  selectedWeakPoint.value = '全部'
  currentPage.value = 1

  if (tab === 'student' && target) {
    openStudentDetail(target)
  } else {
    activeTab.value = 'overview'
  }
  return true
}

const openInitialGradeRoute = () => {
  if (openRouteStudentTarget()) return
  openInitialGradeAction()
}

watch(() => [route.query.action, route.query.tab, route.query.studentId, route.query.studentNo, route.query.className], () => {
  openInitialGradeRoute()
})

const generateLearningRecommendation = async () => {
  if (!selectedStudent.value) return
  const classId = selectedStudentClassId.value
  if (!classId) {
    showTeacherToast?.('未找到该学生所属班级，暂无法生成推荐')
    return
  }
  recommendationLoadingStudentId.value = selectedStudent.value.id
  try {
    const response = await generateStudentLearningRecommendation({
      classId,
      studentId: selectedStudent.value.id,
    })
    learningRecommendations.value = {
      ...learningRecommendations.value,
      [selectedStudent.value.id]: normalizeLearningRecommendation(response.data),
    }
    showTeacherToast?.('AI 学习推荐已生成')
  } catch {
    showTeacherToast?.('AI 学习推荐生成失败，请检查工作流配置')
  } finally {
    recommendationLoadingStudentId.value = null
  }
}

const normalizeLearningRecommendation = (value: Partial<LearningRecommendation> | null | undefined): LearningRecommendation => ({
  summary: String(value?.summary || '暂未生成学习概述'),
  priority: String(value?.priority || '建议结合成绩构成、低分任务和薄弱知识点安排复习。'),
  weakPoints: Array.isArray(value?.weakPoints) ? value.weakPoints.map(String) : [],
  resources: Array.isArray(value?.resources) ? value.resources.map((item) => ({
    resourceId: item.resourceId,
    title: String(item.title || '推荐资源'),
    type: item.type ? String(item.type) : undefined,
    reason: String(item.reason || '与当前薄弱点相关'),
  })) : [],
  tasks: Array.isArray(value?.tasks) ? value.tasks.map((item) => ({
    taskId: item.taskId,
    title: String(item.title || '建议任务'),
    reason: String(item.reason || '建议复习或订正'),
  })) : [],
  actions: Array.isArray(value?.actions) ? value.actions.map(String) : [],
})

const downloadBlobResponse = (response: { data: Blob; headers?: Record<string, string> }, fallbackFilename: string) => {
  const disposition = response.headers?.['content-disposition'] || response.headers?.['Content-Disposition'] || ''
  const filenameMatch = /filename\*=UTF-8''([^;]+)|filename="?([^";]+)"?/i.exec(disposition)
  const filename = filenameMatch?.[1] ? decodeURIComponent(filenameMatch[1]) : filenameMatch?.[2] || fallbackFilename
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

const exportStudentGrades = async () => {
  const classId = selectedClass.value === '全部'
    ? undefined
    : classStats.value.find((item) => item.name === selectedClass.value)?.id
  const studentId = selectedOverviewStudents.value.length === 1 ? selectedOverviewStudents.value[0].id : undefined
  const response = await exportTeacherGradeReport({
    courseName: selectedCourseRecord.value.name || undefined,
    classId,
    studentId,
  })
  downloadBlobResponse(response, 'teacher-grade-report.csv')
  showTeacherToast?.(`已导出 ${studentId ? '选中学生' : filteredStudents.value.length + ' 名学生'}成绩`)
}

const handleCourseSelectionChange = (rows: CourseStat[]) => {
  selectedCourses.value = rows
}

const exportGrades = async () => {
  const count = selectedCourses.value.length
  if (!count) return
  for (const course of selectedCourses.value) {
    const response = await exportTeacherGradeReport({ courseName: course.name })
    downloadBlobResponse(response, `${course.name || 'course'}-grade-report.csv`)
  }
  showTeacherToast?.(`已批量导出 ${count} 门课程成绩数据`)
}

const publishGrades = () => {
  const count = selectedCourses.value.length
  if (!count) return
  showTeacherToast?.(`已批量发布 ${count} 门课程成绩`)
}

const addWeightItem = () => {
  const index = gradeWeights.value.length
  gradeWeights.value.push({
    label: `自定义项${index + 1}`,
    value: 0,
    color: gradeWeightColors[index % gradeWeightColors.length],
  })
  scheduleRenderWeightDialogChart()
}

const removeWeightItem = (index: number) => {
  if (gradeWeights.value.length <= 1) return
  gradeWeights.value.splice(index, 1)
  scheduleRenderWeightDialogChart()
}

const handleWeightValueChange = (index: number) => {
  const current = gradeWeights.value[index]
  if (!current) return

  const otherTotal = gradeWeights.value.reduce((sum, item, itemIndex) => (
    itemIndex === index ? sum : sum + Number(item.value || 0)
  ), 0)
  const maxValue = Math.max(0, 100 - otherTotal)

  if (Number(current.value || 0) > maxValue) {
    current.value = maxValue
    showTeacherToast?.(`成绩占比合计不能超过 100%，已将「${current.label || '当前项'}」调整为 ${maxValue}%`)
  }

  scheduleRenderWeightDialogChart()
}

const saveGradeMaintenance = () => {
  gradeMaintenanceDialogVisible.value = false
  showTeacherToast?.(`已保存 ${selectedCourse.value} 的手动成绩维护数据`)
}

const addSegmentItem = () => {
  const index = gradeSegments.value.length
  gradeSegments.value.push({
    label: `自定义分段${index + 1}`,
    min: 0,
    max: 0,
    count: 0,
    color: gradeSegmentColors[index % gradeSegmentColors.length],
  })
}

const removeSegmentItem = (index: number) => {
  if (gradeSegments.value.length <= 1) return
  gradeSegments.value.splice(index, 1)
}

const updateSegmentBoundary = (segment: GradeSegment, key: 'min' | 'max', value: string | number) => {
  const nextValue = Number(value)
  segment[key] = Math.max(0, Math.min(100, Number.isFinite(nextValue) ? Math.round(nextValue) : 0))
}

const resetSegmentSettings = () => {
  gradeSegments.value = defaultGradeSegments.map((item) => ({ ...item }))
  scheduleRenderGradeCharts()
}

const saveSegmentSettings = async () => {
  gradeSegments.value = gradeSegments.value.map((item, index) => ({
    ...item,
    label: item.label.trim() || `分段${index + 1}`,
    min: Math.min(item.min, item.max),
    max: Math.max(item.min, item.max),
    color: item.color || gradeSegmentColors[index % gradeSegmentColors.length],
  }))
  try {
    await saveTeacherCourseGradeSettings(selectedCourseRecord.value.name, {
      weights: weightPayload(),
      distribution: segmentPayload(),
    })
    segmentDialogVisible.value = false
    if (activeTab.value === 'class') await loadClassAnalysis()
    else scheduleRenderGradeCharts()
    showTeacherToast?.('成绩分段设置已保存')
  } catch {
    showTeacherToast?.('成绩分段设置保存失败，请稍后重试')
  }
}

const saveWeightSettings = async () => {
  try {
    await saveTeacherCourseGradeSettings(selectedCourseRecord.value.name, {
      weights: weightPayload(),
      distribution: segmentPayload(),
    })
    weightDialogVisible.value = false
    if (activeTab.value === 'class') await loadClassAnalysis()
    else scheduleRenderGradeCharts()
    if (!gradeWeights.value.length) {
      showTeacherToast?.('成绩占比已保存，当前为未设置')
      return
    }
    if (weightTotal.value === 100) {
      showTeacherToast?.('成绩占比已保存')
      return
    }
    showTeacherToast?.(weightTotal.value < 100
      ? `成绩占比已保存，当前总占比为 ${weightTotal.value}%，待分配 ${weightRemaining.value}%`
      : `成绩占比已保存，当前总占比为 ${weightTotal.value}%，已超出 ${weightTotal.value - 100}%`)
  } catch {
    showTeacherToast?.('成绩占比保存失败，请稍后重试')
  }
}

const handleVisibleClassChange = (values: string[]) => {
  if (!values.length) {
    selectedVisibleClasses.value = ['全部']
    selectedComponentClasses.value = ['全部']
    return
  }
  const last = values[values.length - 1]
  if (last === '全部') {
    selectedVisibleClasses.value = ['全部']
  } else {
    selectedVisibleClasses.value = values.filter((value) => value !== '全部')
  }
  selectedComponentClasses.value = ['全部']
}

const handleComponentClassChange = (values: string[]) => {
  if (!values.length || values[values.length - 1] === '全部') {
    selectedComponentClasses.value = ['全部']
    return
  }
  selectedComponentClasses.value = values.filter((value) => value !== '全部')
}

void riskFilterOptions
void getRiskMeta
void weakPointOptions
void maintenanceStudents
void saveGradeMaintenance
watch([activeTab, selectedVisibleClasses, selectedComponentClasses], () => {
  scheduleRenderGradeCharts()
  scheduleRenderStudentCharts()
}, { deep: true })

watch([activeTab, selectedVisibleClasses, selectedComponentClasses], () => {
  void loadClassAnalysis()
}, { deep: true })

watch([selectedStudent, selectedStudentScoreParts, selectedStudentTasks], () => {
  scheduleRenderStudentCharts()
}, { deep: true })

watch(gradeWeights, () => {
  scheduleRenderGradeCharts()
  scheduleRenderWeightDialogChart()
}, { deep: true })

watch(weightDialogVisible, (visible) => {
  if (visible) scheduleRenderWeightDialogChart()
})

const loadingClassStats = ref(false)
const loadingStudentStats = ref(false)
const loadingClassAnalysis = ref(false)

async function loadClassAnalysis() {
  if (activeTab.value !== 'class' || !selectedCourseRecord.value) return
  loadingClassAnalysis.value = true
  try {
    const classIds = selectedVisibleClasses.value.includes('全部')
      ? undefined
      : selectedCourseClassStats.value
          .filter((item) => selectedVisibleClasses.value.includes(item.name))
          .map((item) => item.id)
    const response = await getTeacherClassAnalysis(selectedCourseRecord.value.name, classIds)
    const componentClassIds = selectedComponentClasses.value.includes('全部')
      ? classIds
      : selectedCourseClassStats.value
          .filter((item) => selectedComponentClasses.value.includes(item.name))
          .map((item) => item.id)
    const componentResponse = selectedComponentClasses.value.includes('全部')
      ? response
      : await getTeacherClassAnalysis(selectedCourseRecord.value.name, componentClassIds)
    gradeWeights.value = withWeightColors(response.data.weights || [])
    gradeSegments.value = withSegmentColors(response.data.distribution || [])
    taskSubmissionStats.value = response.data.tasks || []
    componentAverageStats.value = (componentResponse.data.components || []).map((item, index) => ({
      label: item.label,
      value: item.value,
      color: gradeWeightColors[index % gradeWeightColors.length],
    }))
  } catch {
    gradeWeights.value = []
    gradeSegments.value = defaultGradeSegments.map((item) => ({ ...item, count: 0 }))
    taskSubmissionStats.value = []
    componentAverageStats.value = []
    showTeacherToast?.('班级分析数据加载失败，请刷新重试')
  } finally {
    loadingClassAnalysis.value = false
    scheduleRenderGradeCharts()
  }
}

async function loadClassStats() {
  loadingClassStats.value = true
  try {
    const res = await getTeacherClassStats()
    classStats.value = (res.data || []).map((item: ClassGradeStat) => ({
        id: item.id,
        name: item.name,
        courseName: item.courseName,
        studentCount: item.studentCount,
        averageScore: item.averageScore,
        passRate: item.passRate,
        completionRate: item.completionRate,
        examAverage: 0,
        reportAverage: 0,
        weakPoints: [],
        riskCount: 0,
      }))
  } catch {
    classStats.value = []
  } finally {
    loadingClassStats.value = false
  }
}

async function loadStudentStats() {
  loadingStudentStats.value = true
  try {
    const res = await getTeacherStudentStats()
    if (res.data && res.data.length > 0) {
      students.value = res.data.map((item: StudentGradeStat) => ({
        id: item.id,
        name: item.name,
        studentNo: item.studentNo,
        className: item.className,
        completionRate: item.completionRate,
        completedTasks: item.completedTasks,
        totalTasks: item.totalTasks,
        averageScore: item.averageScore,
        currentScore: item.currentScore ?? item.averageScore,
        predictedScore: item.predictedScore ?? 0,
        activeWeight: item.activeWeight ?? 0,
        components: item.componentScores || [],
        taskScores: item.taskScores || [],
        examScore: 0,
        reportScore: 0,
        videoCompletion: 0,
        weakPoints: item.weakPoints || [],
        abilityNodes: item.abilityNodes || [],
        risk: item.risk as RiskLevel,
        trend: [],
        lowTasks: [],
      }))
    }
  } catch {
    students.value = []
    selectedStudent.value = null
  } finally {
    loadingStudentStats.value = false
  }
}

async function loadCourseStats() {
  try {
    const res = await getTeacherCourseStats()
    if (res.data && res.data.length > 0) {
      courseStats.value = res.data.map((item: CourseGradeStat) => ({
        id: item.id,
        name: item.name,
        code: item.code || '',
        averageScore: item.averageScore,
        highestScore: item.highestScore,
        lowestScore: item.lowestScore,
        examType: item.examType || '',
        department: item.department || '',
        semester: item.semester || '',
        classCount: item.classCount,
        studentCount: item.studentCount,
        taskCount: item.taskCount,
        updatedAt: item.updatedAt ? item.updatedAt.replace('T', ' ').substring(0, 16) : '',
      }))
    }
  } catch {
    courseStats.value = []
  }
}

onMounted(() => {
  void Promise.all([
    loadClassStats(),
    loadStudentStats(),
    loadCourseStats(),
  ]).then(openInitialGradeRoute)
  scheduleRenderGradeCharts()
  scheduleRenderStudentCharts()
  window.addEventListener('resize', resizeGradeCharts)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeGradeCharts)
  disposeGradeCharts()
})
</script>

<template>
  <div :class="['grade-page', { 'student-detail-page': activeTab === 'student' }]">
    <h1 v-if="activeTab === 'course'" class="page-title">成绩分析</h1>
    <div v-else class="page-title breadcrumb-title">
      <button type="button" @click="switchTab('course')">成绩分析</button>
      <span>/</span>
      <strong>{{ selectedCourseRecord.name }}</strong>
    </div>

    <nav v-if="activeTab !== 'course'" class="course-section-nav" aria-label="课程成绩页面导航">
      <button type="button" class="course-list-link" @click="switchTab('course')">
        <span aria-hidden="true">←</span>
        课程列表
      </button>
      <span class="course-nav-divider" aria-hidden="true"></span>
      <button
        type="button"
        :class="{ active: activeTab === 'overview' }"
        :aria-current="activeTab === 'overview' ? 'page' : undefined"
        @click="openCourseStudents"
      >
        成绩速览
      </button>
      <button
        type="button"
        :class="{ active: activeTab === 'class' }"
        :aria-current="activeTab === 'class' ? 'page' : undefined"
        @click="openCourseClassAnalysis(selectedCourseRecord)"
      >
        班级分析
      </button>
      <span v-if="activeTab === 'student'" class="course-nav-current" aria-current="page">
        学生详情
        <em>{{ selectedStudent?.name }}</em>
      </span>
    </nav>

    <el-card v-if="activeTab === 'course'" class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="课程信息">
          <el-input v-model="searchKeyword" placeholder="搜索课程名称 / 课程编号" :prefix-icon="Search" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="院系">
          <el-select v-model="selectedDepartment"><el-option v-for="option in departmentOptions" :key="option" :label="option" :value="option" /></el-select>
        </el-form-item>
        <el-form-item label="学期">
          <el-select v-model="selectedSemester"><el-option v-for="option in semesterOptions" :key="option" :label="option" :value="option" /></el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card v-else-if="activeTab === 'overview' || activeTab === 'student'" class="filter-card" shadow="never">
      <el-form class="filter-form overview-filter-form" label-position="top">
        <el-form-item label="学生信息">
          <el-input v-model="studentSearchKeyword" placeholder="搜索姓名 / 学号" :prefix-icon="Search" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="班级">
          <el-select v-model="selectedClass"><el-option v-for="option in classFilterOptions" :key="option" :label="option" :value="option" /></el-select>
        </el-form-item>
        <el-form-item label="成绩区间">
          <el-select v-model="selectedScoreRange"><el-option v-for="option in scoreRangeOptions" :key="option" :label="option" :value="option" /></el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card :class="['table-card', { 'student-analysis-shell': activeTab === 'student' }]" shadow="never">
      <div v-if="activeTab === 'course'" class="table-toolbar grade-toolbar">
        <div class="toolbar-left">
          <el-button :icon="Download" :disabled="!selectedCourses.length" @click="exportGrades">批量导出</el-button>
          <el-button type="primary" :icon="Upload" :disabled="!selectedCourses.length" @click="publishGrades">批量发布</el-button>
        </div>
      </div>

      <template v-if="activeTab === 'course'">
        <el-table class="grade-table" :data="pagedCourses" row-key="id" empty-text="暂无课程成绩数据" @selection-change="handleCourseSelectionChange">
          <el-table-column type="selection" width="54" align="center" />
          <el-table-column prop="name" label="课程名称" min-width="240" />
          <el-table-column prop="code" label="课程编号" min-width="140" />
          <el-table-column prop="semester" label="学期" min-width="130" />
          <el-table-column prop="department" label="开课院系" min-width="180" />
          <el-table-column prop="averageScore" label="课程平均分" width="120" align="center" />
          <el-table-column prop="highestScore" label="最高分" width="90" align="center" />
          <el-table-column prop="lowestScore" label="最低分" width="90" align="center" />
          <el-table-column prop="examType" label="考核方式" width="110" align="center" />
          <el-table-column prop="classCount" label="班级数" width="90" align="center" />
          <el-table-column prop="studentCount" label="学生数" width="100" align="center" />
          <el-table-column prop="taskCount" label="任务数" width="90" align="center" />
          <el-table-column prop="updatedAt" label="更新时间" min-width="150" />
          <el-table-column label="操作" min-width="430" align="center" fixed="right">
            <template #default="{ row }">
              <div class="table-actions">
                <el-button plain type="primary" size="small" @click="openCourseClassAnalysis(row)">班级分析</el-button>
                <el-button plain type="primary" size="small" @click="openCourseGradeOverview(row)">成绩速览</el-button>
                <el-button plain type="primary" size="small" @click="openWeightSetting(row)">占比设置</el-button>
                <el-button plain type="primary" size="small" @click="openSegmentSetting(row)">分段设置</el-button>
              </div>
            </template>
          </el-table-column>
        </el-table>
        <div class="grade-pagination">
          <span class="total-text">共 {{ filteredCourses.length }} 条</span>
          <el-config-provider :locale="zhCn"><el-pagination v-model:current-page="currentPage" v-model:page-size="pageSize" background layout="sizes, prev, pager, next, jumper" :total="filteredCourses.length" :page-sizes="[5, 10, 20, 50]" /></el-config-provider>
        </div>
      </template>

      <template v-else-if="activeTab === 'class'">
        <section class="class-analysis-header">
          <div><h2>{{ selectedCourseRecord.name }}</h2><p>{{ selectedCourseRecord.code }} / {{ selectedCourseRecord.examType }} / 默认展示全部班级</p></div>
          <el-checkbox-group v-model="selectedVisibleClasses" class="class-selector" @change="handleVisibleClassChange">
            <el-checkbox-button v-for="item in classSelectorOptions" :key="item.value" :label="item.value">{{ item.label }}</el-checkbox-button>
          </el-checkbox-group>
        </section>

        <section class="weight-section">
          <div class="weight-card"><div class="section-head"><h2>总成绩占比</h2><span>用于课程总评计算</span></div><div v-if="hasGradeWeights" class="pie-layout"><div ref="weightPieRef" class="echart-box pie-box"></div><div class="legend-list"><p v-for="item in gradeWeights" :key="item.label"><i :style="{ background: item.color }"></i><span>{{ item.label }}</span><strong>{{ item.value }}%</strong></p></div></div><el-empty v-else description="暂无计分任务数据" :image-size="72" /></div>
          <div class="weight-card"><div class="section-head"><h2>成绩分布</h2><el-button plain type="primary" size="small" @click="openSegmentSetting(selectedCourseRecord)">分段设置</el-button></div><div v-if="hasGradeDistribution" class="pie-layout"><div ref="scorePieRef" class="echart-box pie-box"></div><div class="legend-list grade-segment-legend"><p v-for="item in distribution" :key="item.label"><i :style="{ background: item.color }"></i><span>{{ item.label }}</span><em>{{ item.min }}-{{ item.max }} 分</em><strong>{{ item.count }}</strong></p></div></div><el-empty v-else description="暂无已评分学生数据" :image-size="72" /></div>
        </section>
        <section class="class-chart-grid"><div class="chart-panel submission-panel"><div class="section-head"><h2>任务提交率</h2><span>鼠标悬浮查看提交人数</span></div><div v-if="hasTaskStats" ref="taskSubmitChartRef" class="echart-box chart-box"></div><el-empty v-else description="暂无任务提交数据" :image-size="72" /></div><div class="chart-panel"><div class="section-head"><h2>任务平均得分</h2><span>按任务统计平均分</span></div><div v-if="hasTaskStats" ref="taskAverageChartRef" class="echart-box chart-box"></div><el-empty v-else description="暂无任务评分数据" :image-size="72" /></div></section>
        <section class="class-chart-grid"><div class="chart-panel"><div class="section-head"><h2>各班平均分</h2><span>当前已选班级</span></div><div ref="classAverageChartRef" class="echart-box chart-box"></div></div><div class="chart-panel"><div class="section-head"><h2>各部分平均分</h2><el-select v-model="selectedComponentClasses" class="component-class-select" multiple collapse-tags collapse-tags-tooltip size="small" @change="handleComponentClassChange"><el-option v-for="item in componentClassOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></div><div ref="componentAverageChartRef" class="echart-box chart-box"></div></div></section>
        <section class="table-section"><div class="section-head table-head"><h2>班级成绩对比</h2><span>在这里进入某个班级的成绩速览</span></div><el-table class="grade-table" :data="selectedClassStats" row-key="id" empty-text="暂无班级成绩数据"><el-table-column prop="name" label="班级" min-width="150" /><el-table-column prop="studentCount" label="学生数" width="90" align="center" /><el-table-column prop="averageScore" label="平均分" width="100" align="center" /><el-table-column prop="passRate" label="及格率" width="110" align="center"><template #default="{ row }">{{ row.passRate }}%</template></el-table-column><el-table-column prop="completionRate" label="任务完成率" width="130" align="center"><template #default="{ row }">{{ row.completionRate }}%</template></el-table-column><el-table-column prop="examAverage" label="测验均分" width="110" align="center" /><el-table-column prop="reportAverage" label="报告均分" width="110" align="center" /><el-table-column label="薄弱知识点" min-width="220"><template #default="{ row }"><div class="tag-list knowledge-link-list"><span v-for="item in row.weakPoints" :key="item" @click="openKnowledgePoint(item)">{{ item }}</span></div></template></el-table-column><el-table-column prop="riskCount" label="预警人数" width="100" align="center" /><el-table-column label="操作" width="190" align="center" fixed="right"><template #default="{ row }"><el-button plain type="primary" size="small" @click="openClassStudents(row.name)">成绩速览</el-button></template></el-table-column></el-table></section>
      </template>

      <template v-else-if="activeTab === 'overview'">
        <div class="table-toolbar grade-toolbar"><div class="toolbar-left"><el-button :icon="Download" @click="exportStudentGrades">批量导出</el-button><el-button type="primary" @click="openSelectedStudentDetail">成绩详情</el-button></div></div>
        <el-table class="grade-table overview-grade-table" :data="pagedStudents" row-key="id" empty-text="暂无学生成绩数据" @selection-change="handleStudentSelectionChange">
          <el-table-column type="selection" width="54" align="center" />
          <el-table-column prop="name" label="姓名" min-width="110" />
          <el-table-column prop="className" label="班级" min-width="130" />
          <el-table-column prop="studentNo" label="学号" min-width="130" />
          <el-table-column v-for="column in studentScoreColumns" :key="column.label" :label="column.label + '（' + column.weight + '%）'" min-width="145" align="center">
            <template #default="{ row }">
              <div class="hover-score-editor" title="悬停后可修改成绩">
                <span class="weighted-score">{{ getWeightedScore(row, column.label, column.weight) }}</span>
                <el-input
                  class="score-text-input"
                  :model-value="String(getWeightedScore(row, column.label, column.weight))"
                  size="small"
                  inputmode="numeric"
                  @input="updateWeightedScore(row, column.label, column.weight, Number($event || 0))"
                  @focus="selectScoreInput"
                  @change="finishScoreEdit(row)"
                  @keyup.enter="blurScoreInput"
                />
              </div>
            </template>
          </el-table-column>
          <el-table-column label="总分" width="100" align="center"><template #default="{ row }"><strong class="total-score">{{ getWeightedTotal(row) }}</strong></template></el-table-column>

        </el-table>
        <div class="grade-pagination"><span class="total-text">共 {{ filteredStudents.length }} 条</span><el-config-provider :locale="zhCn"><el-pagination v-model:current-page="currentPage" v-model:page-size="pageSize" background layout="sizes, prev, pager, next, jumper" :total="filteredStudents.length" :page-sizes="[5, 10, 20, 50]" /></el-config-provider></div>
      </template>

      <template v-else-if="activeTab === 'student'">
        <section class="student-master-detail">
          <aside class="student-list-panel">
            <div class="student-list-head">
              <div>
                <h2>学生目录</h2>
                <span>{{ selectedClass === '全部' ? '全部班级' : selectedClass }}</span>
              </div>
              <strong>{{ filteredStudents.length }} 名</strong>
            </div>
            <div v-if="filteredStudents.length" class="student-list">
              <button
                v-for="student in filteredStudents"
                :key="student.id"
                type="button"
                class="student-list-item compact-student-item"
                :class="{ active: selectedStudent?.id === student.id }"
                @click="openStudentDetail(student)"
              >

                <span class="student-list-main">
                  <strong>{{ student.name }}</strong>
                  <em>{{ student.studentNo }} / {{ student.className }}</em>
                </span>
                <span class="student-list-side"><b>{{ getWeightedTotal(student) }}</b></span>
              </button>
            </div>
            <div v-else class="student-list-empty"><strong>暂无符合条件的学生</strong><span>调整筛选条件后可继续查看</span></div>
          </aside>

          <section v-if="selectedStudent" class="student-profile-panel unified-detail-card">

            <section class="detail-panel score-source-panel"><div class="section-head"><h2>成绩构成</h2><span>按课程成绩占比汇总，中心数值为总评 {{ getWeightedTotal(selectedStudent) }}</span></div><div class="score-source-layout"><div class="student-score-pie-wrap"><div ref="studentScorePieRef" class="student-score-pie"></div><div class="score-pie-legend"><p v-for="part in selectedStudentScoreParts" :key="part.label"><i :style="{ background: part.color }"></i><span>{{ part.label }}</span><strong>{{ part.weightedScore }} 分</strong><em>折算后</em></p></div></div><div class="score-source-list"><article v-for="part in selectedStudentScoreParts" :key="part.label" class="score-source-card"><header><span :style="{ background: part.color }"></span><strong>{{ part.label }}</strong><em>{{ part.method }}</em></header><p>{{ part.note }}</p><dl><div><dt>真实分数</dt><dd>{{ part.score }} 分</dd></div><div><dt>折算贡献</dt><dd>{{ part.weightedScore }} 分（占比 {{ part.weight }}%）</dd></div></dl><div><b>关联任务/作业</b><span>{{ formatRelatedTasks(part.relatedTasks) }}</span></div></article></div></div></section>
            <section class="detail-panel task-line-panel"><div class="section-head"><h2>每次任务成绩折线</h2><span>{{ selectedStudentTasks.length }} 次任务评分</span></div><div v-if="selectedStudentTasks.length" ref="studentTaskLineChartRef" class="task-line-chart"></div><p v-else class="empty-note">暂无任务成绩记录</p></section>
            <section class="detail-panel ability-map-panel">
              <div class="section-head">
                <h2>动态能力图谱构建</h2>
                <span>基于成绩构成、任务完成和学习行为实时更新能力评分</span>
              </div>
              <div class="ability-map-layout">
                <div class="ability-core">
                  <span>综合能力</span>
                  <strong>{{ selectedStudentAbilitySummary.average }}</strong>
                  <em>{{ selectedStudentAbilitySummary.weakCount }} 项需提升</em>
                </div>
                <div class="ability-node-list">
                  <article
                    v-for="node in selectedStudentAbilityMap"
                    :key="node.label"
                    class="ability-node-card"
                    :class="`is-${node.status}`"
                  >
                    <header>
                      <div>
                        <strong>{{ node.label }}</strong>
                        <span>{{ node.source }}</span>
                      </div>
                      <b>{{ node.hasData ? node.score : '--' }}</b>
                    </header>
                    <div class="ability-progress-track">
                      <i :style="{ width: `${node.hasData ? node.score : 0}%`, background: node.color }"></i>
                    </div>
                    <p>{{ node.related }}</p>
                    <em>{{ node.action }}</em>
                  </article>
                </div>
              </div>
              <div class="ability-focus-row">
                <strong>重点提升</strong>
                <span v-if="selectedStudentAbilitySummary.weakest">
                  {{ selectedStudentAbilitySummary.weakest.label }} 当前 {{ selectedStudentAbilitySummary.weakest.score }} 分，建议结合低分任务和课程资源优先补强。
                </span>
                <span v-else>暂无能力评分数据，完成更多任务后将自动更新。</span>
              </div>
            </section>
            <section class="detail-panel ai-panel learning-recommendation-panel">
              <div class="section-head ai-recommendation-head">
                <div>
                  <h2>AI 学习建议</h2>
                  <span>基于成绩构成、任务成绩、课程资源和薄弱知识点生成</span>
                </div>
                <el-button
                  type="primary"
                  plain
                  :icon="MagicStick"
                  :loading="recommendationLoadingStudentId === selectedStudent.id"
                  @click="generateLearningRecommendation"
                >
                  {{ selectedStudentRecommendation ? '重新生成' : '生成推荐' }}
                </el-button>
              </div>
              <template v-if="selectedStudentRecommendation">
                <article class="recommendation-summary">
                  <strong>{{ selectedStudentRecommendation.summary }}</strong>
                  <p>{{ selectedStudentRecommendation.priority }}</p>
                </article>
                <div v-if="selectedStudentRecommendation.weakPoints.length" class="recommendation-tags">
                  <span v-for="item in selectedStudentRecommendation.weakPoints" :key="item">{{ item }}</span>
                </div>
                <div class="recommendation-grid">
                  <section>
                    <h3>推荐资源</h3>
                    <article v-for="resource in selectedStudentRecommendation.resources" :key="`${resource.resourceId || resource.title}`">
                      <strong>{{ resource.title }}</strong>
                      <em>{{ resource.type || 'RESOURCE' }}</em>
                      <p>{{ resource.reason }}</p>
                    </article>
                    <p v-if="!selectedStudentRecommendation.resources.length" class="empty-note">暂无匹配资源推荐</p>
                  </section>
                  <section>
                    <h3>建议任务</h3>
                    <article v-for="task in selectedStudentRecommendation.tasks" :key="`${task.taskId || task.title}`">
                      <strong>{{ task.title }}</strong>
                      <p>{{ task.reason }}</p>
                    </article>
                    <p v-if="!selectedStudentRecommendation.tasks.length" class="empty-note">暂无任务订正建议</p>
                  </section>
                </div>
                <ol v-if="selectedStudentRecommendation.actions.length" class="recommendation-actions">
                  <li v-for="action in selectedStudentRecommendation.actions" :key="action">{{ action }}</li>
                </ol>
              </template>
              <template v-else>
                <p>建议优先复习 {{ selectedStudent.weakPoints.join('、') || '当前低分任务涉及知识点' }}，结合上方关联任务回看错题、报告批注和课程资料。</p>
                <p v-if="selectedStudent.videoCompletion < 70">视频学习完成率偏低，建议补看课程重点片段并完成随堂测验。</p>
                <p v-if="selectedStudent.lowTasks.length">低分任务：{{ selectedStudent.lowTasks.join('、') }}，建议安排一次针对性订正。</p>
              </template>
            </section>
            <section class="detail-panel ability-map-panel ability-evidence-panel">
              <div class="section-head">
                <h2>能力证据明细</h2>
                <span>{{ selectedStudentAbilityNodes.length }} 个能力节点 · 成绩、行为、及时性综合评估</span>
              </div>
              <div v-if="selectedStudentAbilityNodes.length" class="ability-node-list">
                <article v-for="node in selectedStudentAbilityNodes" :key="node.id" class="ability-node-card" :class="`is-${node.status}`">
                  <div class="ability-card-head">
                    <div>
                      <strong>{{ node.name }}</strong>
                      <span>关联 {{ node.taskCount }} 条证据 · L{{ node.level }} · 权重 {{ node.evidenceWeight || node.taskCount }}</span>
                    </div>
                    <b>{{ node.mastery }}%</b>
                  </div>
                  <em><i :style="{ width: `${Math.min(100, Math.max(0, node.mastery))}%` }"></i></em>
                  <div class="ability-metric-grid">
                    <span>成绩 <strong>{{ abilityMetricText(node.scoreMastery) }}</strong></span>
                    <span>行为 <strong>{{ abilityMetricText(node.behaviorMastery) }}</strong></span>
                    <span>及时 <strong>{{ abilityMetricText(node.timelinessMastery) }}</strong></span>
                    <span :class="`trend-${node.trend || 'stable'}`">趋势 <strong>{{ abilityTrendText(node) }}</strong></span>
                  </div>
                  <p>{{ node.relatedTasks?.length ? node.relatedTasks.join('、') : '暂无关联任务明细' }}</p>
                  <small>{{ node.ruleSummary || '综合任务成绩、学习行为与提交及时性生成能力评分。' }}</small>
                </article>
              </div>
              <p v-else class="empty-note">暂无能力评价数据，发布并评分任务后会自动生成能力图谱</p>
            </section>
          </section>
          <section v-else class="student-profile-panel student-empty-panel"><strong>暂无学生数据</strong><span>当前筛选下没有可展示的学生</span></section>
        </section>
      </template>
    </el-card>

    <el-dialog v-model="segmentDialogVisible" title="成绩分段设置" width="860px" class="segment-dialog">
      <div class="segment-setting">
        <header class="weight-setting-head">
          <div>
            <strong>{{ selectedCourseRecord.name }}</strong>
            <p>设置成绩分布饼图的分数段，可新增自定义词条。</p>
          </div>
          <el-button plain type="primary" :icon="Refresh" @click="resetSegmentSettings">恢复默认</el-button>
        </header>
        <div class="segment-setting-list">
          <div class="segment-setting-row segment-setting-row-head">
            <span>颜色</span>
            <span>词条</span>
            <span>最低分</span>
            <span>最高分</span>
            <span>当前人数</span>
            <span>操作</span>
          </div>
          <div v-for="(item, index) in gradeSegments" :key="`${item.label}-${index}`" class="segment-setting-row">
            <span class="weight-color" :style="{ background: item.color }"></span>
            <el-input v-model="item.label" placeholder="分段名称" />
            <el-input :model-value="String(item.min)" inputmode="numeric" @input="updateSegmentBoundary(item, 'min', $event)" />
            <el-input :model-value="String(item.max)" inputmode="numeric" @input="updateSegmentBoundary(item, 'max', $event)" />
            <strong>{{ item.count }} 人</strong>
            <el-button text :icon="Delete" :disabled="gradeSegments.length <= 1" @click="removeSegmentItem(index)" />
          </div>
        </div>
        <el-button plain type="primary" :icon="Plus" class="segment-add-btn" @click="addSegmentItem">新增词条</el-button>
      </div>
      <template #footer><el-button @click="segmentDialogVisible = false">取消</el-button><el-button type="primary" @click="saveSegmentSettings">保存</el-button></template>
    </el-dialog>
    <el-dialog v-model="weightDialogVisible" title="成绩占比设置" width="920px" class="weight-dialog">
      <div class="weight-setting"><header class="weight-setting-head"><div><strong>{{ selectedCourseRecord.name }}</strong><p>配置课程总评构成，左侧调整占比，右侧实时预览饼状图。</p></div><span :class="['weight-total', { warning: gradeWeights.length > 0 && weightTotal !== 100 }]">{{ gradeWeights.length ? `合计 ${weightTotal}%` : '未设置' }}</span></header><div class="weight-setting-layout"><section class="weight-editor-panel"><div class="weight-editor-title"><h3>占比项目</h3><el-button plain type="primary" :icon="Plus" @click="addWeightItem">新增词条</el-button></div><div v-if="!gradeWeights.length" class="weight-empty-state">未设置成绩占比</div><div class="weight-setting-list"><div v-for="(item, index) in gradeWeights" :key="`${item.label}-${index}`" class="weight-setting-row"><span class="weight-color" :style="{ background: item.color }"></span><el-input v-model="item.label" placeholder="项目名称" /><el-input-number v-model="item.value" :min="0" :max="100" :step="5" controls-position="right" @change="handleWeightValueChange(index)" /><em>%</em><el-button text :icon="Delete" :disabled="gradeWeights.length <= 1" @click="removeWeightItem(index)" /></div></div></section><section class="weight-preview-panel"><div ref="weightDialogPieRef" class="weight-dialog-pie"></div><div class="legend-list weight-preview-legend"><p v-for="item in weightPreviewItems" :key="item.label"><i :style="{ background: item.color }"></i><span>{{ item.label }}</span><strong>{{ item.value }}%</strong></p></div></section></div></div>
      <template #footer><el-button @click="weightDialogVisible = false">取消</el-button><el-button type="primary" @click="saveWeightSettings">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.grade-page {
  min-height: 100%;
  padding: 28px 32px 60px;
  background: #eef3f9;
  box-sizing: border-box;
}

.page-title {
  margin: 0 0 20px;
  color: #14213d;
  font-size: 26px;
  font-weight: 800;
}

.breadcrumb-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.breadcrumb-title button {
  padding: 0;
  border: 0;
  background: transparent;
  color: #2fb8aa;
  font: inherit;
  font-weight: 800;
  cursor: pointer;
}

.breadcrumb-title span {
  color: #94a3b8;
  font-weight: 700;
}

.breadcrumb-title strong {
  color: #14213d;
  font-weight: 800;
}

.course-section-nav {
  flex: 0 0 auto;
  width: fit-content;
  max-width: 100%;
  min-height: 48px;
  display: flex;
  align-items: center;
  gap: 4px;
  margin: -4px 0 18px;
  padding: 6px;
  border: 1px solid #e3eaf3;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 6px 18px rgba(36, 58, 95, 0.05);
  box-sizing: border-box;
  overflow-x: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.course-section-nav::-webkit-scrollbar {
  display: none;
}

.course-section-nav button,
.course-nav-current {
  height: 36px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 0 16px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #475569;
  font: inherit;
  font-size: 14px;
  font-weight: 700;
  white-space: nowrap;
}

.course-section-nav button {
  cursor: pointer;
  transition: color 0.18s ease, background 0.18s ease;
}

.course-section-nav button:hover {
  background: #f4f8fb;
  color: #147c73;
}

.course-section-nav button.active,
.course-nav-current {
  background: #eaf7f5;
  color: #147c73;
}

.course-section-nav .course-list-link {
  color: #64748b;
}

.course-nav-divider {
  width: 1px;
  height: 22px;
  flex: 0 0 1px;
  margin: 0 4px;
  background: #e2e8f0;
}

.course-nav-current em {
  color: #0f766e;
  font-style: normal;
}

.filter-card,
.table-card {
  border: 1px solid #e9eef6;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 10px 28px rgba(36, 58, 95, 0.06);
}

.overview-filter-form {
  grid-template-columns: minmax(320px, 1.35fr) minmax(220px, 0.9fr) minmax(220px, 0.9fr) auto;
}

.weighted-score,
.total-score {
  color: #14213d;
  font-weight: 800;
}

.score-text-input {
  width: 78px;
}

.score-text-input :deep(.el-input__wrapper) {
  height: 30px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dfe7f3 inset;
}

.score-text-input :deep(.el-input__inner) {
  text-align: center;
  font-weight: 700;
}

.hover-score-editor {
  width: 100%;
  min-height: 32px;
  display: grid;
  place-items: center;
  cursor: text;
}

.hover-score-editor .score-text-input {
  display: none;
}

.hover-score-editor:hover .weighted-score,
.hover-score-editor:focus-within .weighted-score {
  display: none;
}

.hover-score-editor:hover .score-text-input,
.hover-score-editor:focus-within .score-text-input {
  display: block;
}

.compact-actions {
  justify-content: center;
}

.detail-only-panel {
  max-width: none;
}
.student-analysis-shell {
  border: 0;
  background: transparent;
  box-shadow: none;
  overflow: visible;
}

.student-detail-page {
  height: calc(100vh - 56px);
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.student-detail-page > .page-title,
.student-detail-page > .filter-card {
  flex: 0 0 auto;
}

.student-detail-page > .student-analysis-shell {
  min-height: 0;
  flex: 1 1 auto;
}

.student-analysis-shell :deep(.el-card__body) {
  height: 100%;
  min-height: 0;
  box-sizing: border-box;
  padding: 0;
  overflow: visible;
}

.filter-card {
  margin-bottom: 22px;
}

.filter-card :deep(.el-card__body) {
  padding: 26px 28px;
}

.filter-form {
  display: grid;
  grid-template-columns: minmax(320px, 1.3fr) minmax(220px, 0.9fr) minmax(200px, 0.8fr) auto;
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
.grade-detail-dialog :deep(.el-button--primary),
.grade-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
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

.table-card {
  overflow: hidden;
}

.table-card.student-analysis-shell {
  overflow: visible;
}

.table-card.student-analysis-shell :deep(.el-card__body) {
  overflow: visible;
}

.table-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  padding: 22px 24px;
  border-bottom: 1px solid #edf1f7;
}

.toolbar-left {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}

.table-toolbar :deep(.el-button) {
  padding: 0 20px;
}

.analysis-tabs {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.analysis-tabs button {
  height: 44px;
  padding: 0 18px;
  border: 1px solid #dce4f0;
  border-radius: 5px;
  background: #ffffff;
  color: #64748b;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}

.analysis-tabs button.active {
  border-color: #2fb8aa;
  background: #eaf7f5;
  color: #147c73;
}

.overview-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(160px, 1fr));
  gap: 16px;
  padding: 22px 24px 0;
}

.overview-item {
  min-height: 92px;
  padding: 16px 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #fbfdff;
}

.overview-item span,
.overview-item em {
  display: block;
  color: #64748b;
  font-size: 13px;
  font-style: normal;
}

.overview-item strong {
  display: block;
  margin: 8px 0 6px;
  color: #14213d;
  font-size: 30px;
  line-height: 1;
}

.overview-item.warning strong {
  color: #e11d48;
}

.course-layout {
  display: grid;
  grid-template-columns: minmax(260px, 1fr) minmax(260px, 1fr) minmax(260px, 1fr);
  gap: 16px;
  padding: 22px 24px;
}

.chart-panel,
.table-section,
.course-list-section,
.class-analysis-header,
.weight-card,
.class-card,
.detail-panel {
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
}

.chart-panel {
  padding: 18px;
}

.course-list-section {
  margin: 22px 24px 24px;
  overflow: hidden;
}

.class-analysis-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin: 22px 24px 0;
  padding: 18px 20px;
}
.grade-maintenance-dialog :deep(.el-dialog) {
  border-radius: 8px;
}

.grade-maintenance-dialog :deep(.el-dialog__body) {
  padding: 18px 24px 8px;
}

.maintenance-setting {
  display: grid;
  gap: 16px;
}

.maintenance-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 16px 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #f8fbff;
}

.maintenance-head strong {
  display: block;
  margin-bottom: 6px;
  color: #14213d;
  font-size: 18px;
}

.maintenance-head p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
}

.maintenance-class-select {
  width: 180px;
  flex-shrink: 0;
}

.maintenance-table {
  border: 1px solid #edf1f7;
  border-radius: 8px;
}

.maintenance-table :deep(.el-input-number) {
  width: 104px;
}

.segment-dialog :deep(.el-dialog) {
  border-radius: 8px;
}

.segment-dialog :deep(.el-dialog__body) {
  padding: 18px 24px 8px;
}

.segment-setting {
  display: grid;
  gap: 16px;
}

.segment-setting .weight-setting-head :deep(.el-button) {
  height: 34px;
  border-radius: 5px;
  font-weight: 700;
}

.segment-setting-list {
  display: grid;
  gap: 10px;
  padding: 12px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
}

.segment-setting-row {
  display: grid;
  grid-template-columns: 44px minmax(160px, 1fr) 110px 110px 92px 42px;
  align-items: center;
  gap: 10px;
  min-height: 46px;
  padding: 8px 10px;
  border: 1px solid #edf2f7;
  border-radius: 7px;
  background: #fbfdff;
}

.segment-setting-row-head {
  min-height: 34px;
  border: 0;
  background: transparent;
  color: #64748b;
  font-size: 13px;
  font-weight: 800;
}

.segment-setting-row strong {
  color: #14213d;
  font-size: 13px;
  white-space: nowrap;
}

.segment-setting-row :deep(.el-input__wrapper) {
  height: 32px;
  border-radius: 5px;
}

.segment-setting-row :deep(.el-input__inner) {
  text-align: center;
  font-weight: 700;
}

.segment-setting-row :deep(.el-button) {
  width: 30px;
  height: 30px;
  padding: 0;
}

.segment-add-btn {
  justify-self: start;
  height: 36px;
  border-radius: 5px;
  font-weight: 700;
}
.weight-dialog :deep(.el-dialog) {
  border-radius: 8px;
}

.weight-dialog :deep(.el-dialog__body) {
  padding: 18px 24px 6px;
}

.weight-setting {
  display: grid;
  gap: 18px;
}

.weight-setting-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 18px;
  padding: 16px 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #f8fbff;
}

.weight-setting-head strong {
  display: block;
  margin-bottom: 6px;
  color: #14213d;
  font-size: 18px;
}

.weight-setting-head p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
}

.weight-total {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 92px;
  height: 36px;
  padding: 0 14px;
  border-radius: 6px;
  background: #eaf7f5;
  color: #147c73;
  font-size: 15px;
  font-weight: 800;
}

.weight-total.warning {
  background: #fff7ed;
  color: #c2410c;
}

.weight-setting-layout {
  display: grid;
  grid-template-columns: minmax(360px, 1fr) minmax(320px, 0.92fr);
  gap: 18px;
  align-items: stretch;
}

.weight-editor-panel,
.weight-preview-panel {
  min-height: 360px;
  padding: 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
}

.weight-editor-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.weight-editor-title h3 {
  margin: 0;
  color: #14213d;
  font-size: 16px;
}

.weight-editor-title :deep(.el-button) {
  height: 34px;
  border-radius: 5px;
  font-weight: 700;
}

.weight-setting-list {
  display: grid;
  gap: 12px;
}

.weight-empty-state {
  min-height: 96px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px dashed #d8e2ef;
  border-radius: 7px;
  color: #64748b;
  font-weight: 700;
}

.weight-setting-row {
  display: grid;
  grid-template-columns: 12px minmax(120px, 1fr) 124px 18px 32px;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid #edf2f7;
  border-radius: 7px;
  background: #fbfdff;
}

.weight-color {
  width: 12px;
  height: 12px;
  border-radius: 3px;
}

.weight-setting-row :deep(.el-input__wrapper),
.weight-setting-row :deep(.el-input-number) {
  width: 100%;
}

.weight-setting-row em {
  color: #64748b;
  font-style: normal;
  font-weight: 700;
}

.weight-setting-row :deep(.el-button) {
  width: 30px;
  height: 30px;
  padding: 0;
}

.weight-dialog-pie {
  height: 250px;
}

.weight-preview-legend {
  margin-top: 8px;
}

.weight-preview-legend .muted {
  color: #64748b;
}
.class-analysis-header h2 {
  margin: 0 0 6px;
  color: #14213d;
  font-size: 18px;
  font-weight: 700;
}

.class-analysis-header p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
}

.class-selector {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}

.class-selector :deep(.el-checkbox-button__inner) {
  border-radius: 6px;
  font-weight: 700;
}

.weight-section {
  display: grid;
  grid-template-columns: repeat(2, minmax(280px, 1fr));
  gap: 16px;
  padding: 22px 24px 0;
}

.weight-card {
  min-height: 286px;
  padding: 18px;
}

.weight-card .section-head :deep(.el-button) {
  height: 32px;
  border-radius: 5px;
  font-weight: 700;
}

.pie-layout {
  display: grid;
  grid-template-columns: minmax(260px, 360px) minmax(190px, 1fr);
  align-items: center;
  gap: 26px;
  min-height: 224px;
}

.echart-box {
  width: 100%;
  min-width: 0;
}

.pie-box {
  height: 240px;
}

.chart-box {
  height: 240px;
  margin-top: 12px;
}

.donut-layout {
  display: grid;
  grid-template-columns: 156px 1fr;
  align-items: center;
  gap: 20px;
}

.donut-chart {
  position: relative;
  width: 148px;
  aspect-ratio: 1;
  display: grid;
  place-items: center;
  border-radius: 50%;
}

.donut-chart::after {
  position: absolute;
  inset: 34px;
  border-radius: 50%;
  background: #ffffff;
  content: '';
}

.donut-chart span {
  position: relative;
  z-index: 1;
  color: #14213d;
  font-size: 24px;
  font-weight: 800;
}

.legend-list {
  display: grid;
  align-content: center;
  justify-content: start;
  gap: 12px;
}

.legend-list p {
  display: grid;
  grid-template-columns: 10px 72px 56px;
  align-items: center;
  gap: 10px;
  min-height: 24px;
  margin: 0;
  color: #64748b;
  font-size: 13px;
  white-space: nowrap;
}

.legend-list i {
  width: 10px;
  height: 10px;
  border-radius: 3px;
}

.legend-list strong {
  color: #14213d;
  text-align: right;
}

.grade-segment-legend p {
  grid-template-columns: 10px 58px 88px 44px;
}

.grade-segment-legend em {
  color: #94a3b8;
  font-style: normal;
  font-weight: 700;
}

.class-chart-grid {
  display: grid;
  grid-template-columns: minmax(280px, 0.8fr) minmax(420px, 1.2fr);
  gap: 16px;
  padding: 22px 24px;
}

.class-score-bars {
  display: grid;
  gap: 16px;
  padding: 10px 0;
}

.score-bar-row {
  display: grid;
  grid-template-columns: 96px 1fr 40px;
  align-items: center;
  gap: 12px;
  color: #14213d;
  font-size: 13px;
  font-weight: 700;
}

.combo-chart {
  height: 250px;
  display: grid;
  grid-template-columns: repeat(5, minmax(68px, 1fr));
  align-items: end;
  gap: 16px;
  padding: 10px 4px 0;
}

.combo-line {
  position: absolute;
  left: 4px;
  right: 4px;
  top: 40px;
  height: 170px;
  width: calc(100% - 8px);
  pointer-events: none;
}

.combo-line polyline {
  fill: none;
  stroke: #3b82f6;
  stroke-width: 2.4;
  stroke-linecap: round;
  stroke-linejoin: round;
  vector-effect: non-scaling-stroke;
}

.combo-column {
  position: relative;
  z-index: 1;
  height: 100%;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.combo-column strong {
  color: #14213d;
  font-size: 13px;
}

.combo-column span {
  max-width: 72px;
  min-height: 32px;
  color: #64748b;
  font-size: 12px;
  line-height: 1.35;
  text-align: center;
}

.combo-plot {
  position: relative;
  width: 52px;
  height: 170px;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  border-bottom: 1px solid #dce4f0;
}

.combo-plot i {
  width: 28px;
  min-height: 16px;
  border-radius: 999px 999px 4px 4px;
  background: linear-gradient(180deg, #58cbbb, #2fb8aa);
}

.combo-plot b {
  position: absolute;
  left: 50%;
  z-index: 1;
  transform: translateX(-50%);
  padding: 2px 6px;
  border-radius: 999px;
  background: #eff6ff;
  color: #2563eb;
  font-size: 11px;
  white-space: nowrap;
}

.section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.section-head h2 {
  margin: 0;
  color: #14213d;
  font-size: 16px;
  font-weight: 700;
}

.section-head span {
  color: #64748b;
  font-size: 12px;
}
.component-class-select {
  width: 210px;
}

.component-class-select :deep(.el-select__wrapper) {
  min-height: 32px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.distribution-chart,
.weak-list {
  display: grid;
  gap: 14px;
}

.distribution-row,
.weak-item {
  display: grid;
  grid-template-columns: 62px 1fr 44px;
  align-items: center;
  gap: 10px;
  color: #14213d;
  font-size: 13px;
  font-weight: 700;
}

.bar-track {
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: #eef3f8;
}

.bar-track i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #2fb8aa;
}

.trend-chart,
.mini-trend {
  height: 210px;
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  align-items: end;
  gap: 14px;
  padding-top: 10px;
}

.trend-column {
  height: 100%;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.trend-column strong {
  color: #14213d;
  font-size: 14px;
}

.trend-column i {
  width: 26px;
  min-height: 16px;
  border-radius: 999px 999px 4px 4px;
  background: linear-gradient(180deg, #58cbbb, #2fb8aa);
}

.trend-column span {
  max-width: 72px;
  color: #64748b;
  font-size: 12px;
  text-align: center;
}

.table-section {
  margin: 0 24px 24px;
  overflow: hidden;
}

.table-head {
  margin: 0;
  padding: 18px 20px;
  border-bottom: 1px solid #edf1f7;
}

.grade-table {
  width: 100%;
  min-width: 1180px;
}

.grade-table :deep(.el-table__header th) {
  height: 56px;
  color: #14213d;
  background: #fbfcff;
  font-size: 14px;
  font-weight: 700;
}

.grade-table :deep(.el-table__row) {
  height: 64px;
}

.grade-table :deep(.el-table__cell) {
  color: #14213d;
  border-color: #edf1f7;
}

.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.tag-list span {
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

.knowledge-link-list span {
  cursor: pointer;
}

.knowledge-link-list span:hover {
  border-color: #37b8ac;
  background: #dff7f4;
}


.student-overview-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(160px, 1fr));
  gap: 16px;
  padding: 22px 24px 0;
}

.student-overview-card {
  min-height: 92px;
  padding: 16px 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #fbfdff;
  box-sizing: border-box;
}

.student-overview-card span,
.student-overview-card em {
  display: block;
  color: #64748b;
  font-size: 13px;
  font-style: normal;
}

.student-overview-card strong {
  display: block;
  margin: 8px 0 6px;
  color: #14213d;
  font-size: 30px;
  line-height: 1;
}

.student-overview-card.warning strong {
  color: #e11d48;
}

.student-filter-panel {
  margin: 16px 24px 0;
  padding: 18px 20px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
}

.student-filter-form {
  display: grid;
  grid-template-columns: minmax(260px, 1.35fr) minmax(150px, 0.75fr) minmax(150px, 0.75fr) minmax(150px, 0.75fr) minmax(180px, 0.8fr) auto;
  align-items: end;
  gap: 14px 16px;
}

.student-filter-form :deep(.el-form-item) {
  margin-bottom: 0;
}

.student-filter-form :deep(.el-form-item__label) {
  color: #14213d;
  font-size: 13px;
  font-weight: 700;
}

.student-filter-form :deep(.el-input__wrapper),
.student-filter-form :deep(.el-select__wrapper) {
  min-height: 40px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.student-filter-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}

.student-filter-actions :deep(.el-button) {
  height: 40px;
  border-radius: 5px;
  font-weight: 700;
  white-space: nowrap;
}

.student-master-detail {
  height: 100%;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(300px, 360px) minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
  margin: 0;
  overflow: hidden;
}

.student-list-panel,
.student-profile-panel {
  min-width: 0;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
}

.student-list-panel {
  min-height: 0;
  overflow: hidden;
}

.student-list-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 18px 18px 14px;
  border-bottom: 1px solid #edf1f7;
}

.student-list-head h2 {
  margin: 0 0 5px;
  color: #14213d;
  font-size: 16px;
}

.student-list-head span,
.student-list-head strong {
  color: #64748b;
  font-size: 12px;
  font-weight: 700;
}

.student-list {
  display: grid;
  grid-auto-rows: max-content;
  align-content: start;
  gap: 8px;
  min-height: 0;
  padding: 10px;
  overflow-x: hidden;
  overflow-y: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.student-list::-webkit-scrollbar {
  display: none;
}

.student-list-item {
  width: 100%;
  min-height: 60px;
  display: grid;
  grid-template-columns: 40px minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid #edf2f7;
  border-radius: 8px;
  background: #fbfdff;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.18s ease, background 0.18s ease, box-shadow 0.18s ease;
}

.student-list-item:hover,
.student-list-item.active {
  border-color: #2fb8aa;
  background: #f0fbf9;
  box-shadow: 0 8px 18px rgba(47, 184, 170, 0.12);
}

.student-avatar,
.student-profile-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  border-radius: 8px;
  background: #dff7f4;
  color: #147c73;
  font-weight: 800;
}

.student-avatar {
  width: 40px;
  height: 40px;
  font-size: 16px;
}

.student-list-main {
  min-width: 0;
  display: grid;
  gap: 6px;
}

.student-list-main strong,
.student-list-main em {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.student-list-main strong {
  color: #14213d;
  font-size: 15px;
}

.student-list-main em {
  color: #64748b;
  font-size: 12px;
  font-style: normal;
}

.student-list-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.student-list-tags i {
  display: inline-flex;
  align-items: center;
  min-height: 22px;
  padding: 0 7px;
  border-radius: 5px;
  background: #eaf7f5;
  color: #147c73;
  font-size: 11px;
  font-style: normal;
  font-weight: 700;
}

.student-list-side {
  display: grid;
  justify-items: end;
  gap: 8px;
}

.student-list-side b {
  color: #14213d;
  font-size: 24px;
  line-height: 1;
}

.student-list-side .risk-tag {
  min-width: 58px;
  height: 24px;
  padding: 0 8px;
}

.student-list-empty,
.student-empty-panel {
  min-height: 320px;
  display: grid;
  place-items: center;
  align-content: center;
  gap: 8px;
  padding: 28px;
  text-align: center;
}

.student-list-empty strong,
.student-empty-panel strong {
  color: #14213d;
  font-size: 16px;
}

.student-list-empty span,
.student-empty-panel span {
  color: #64748b;
  font-size: 13px;
}

.student-profile-panel {
  min-height: 0;
  display: grid;
  gap: 16px;
  padding: 0;
  border: 0;
  background: transparent;
  overflow-x: hidden;
  overflow-y: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.student-profile-panel::-webkit-scrollbar {
  display: none;
}

.student-profile-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
}

.student-profile-identity {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 12px;
}

.student-profile-avatar {
  width: 52px;
  height: 52px;
  font-size: 20px;
}

.student-profile-identity h2 {
  margin: 0 0 5px;
  color: #14213d;
  font-size: 22px;
}

.student-profile-identity p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
}

.student-profile-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 10px;
}

.student-profile-actions :deep(.el-button) {
  height: 36px;
  margin-left: 0;
  border-radius: 5px;
  font-weight: 700;
}

.student-score-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  min-height: 112px;
  padding: 18px 20px;
  border-radius: 8px;
  border: 1px solid #d8f3ef;
  background: #f0fbf9;
  box-sizing: border-box;
}

.student-score-hero span {
  display: block;
  margin-bottom: 8px;
  color: #147c73;
  font-size: 13px;
  font-weight: 800;
}

.student-score-hero strong {
  color: #14213d;
  font-size: 46px;
  line-height: 1;
}

.student-score-hero p {
  margin: 0;
  color: #475569;
  font-size: 14px;
  font-weight: 700;
  text-align: right;
}

.student-score-hero.risk-watch {
  border-color: #fed7aa;
  background: #fff7ed;
}

.student-score-hero.risk-high {
  border-color: #fecdd3;
  background: #fff1f2;
}

.student-detail-columns {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.compact-trend {
  height: 150px;
}

.task-score-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.task-score-card {
  min-height: 126px;
  display: grid;
  gap: 12px;
  padding: 14px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #f8fbff;
  box-sizing: border-box;
}

.task-score-card div {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.task-score-card strong {
  color: #14213d;
  font-size: 14px;
  line-height: 1.45;
}

.task-score-card span,
.task-score-card small {
  flex-shrink: 0;
  color: #64748b;
  font-size: 12px;
  font-weight: 700;
}

.task-score-card p {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin: 0;
}

.task-score-card b {
  color: #2fb8aa;
  font-size: 30px;
  line-height: 1;
}

.task-score-card em {
  color: #64748b;
  font-size: 12px;
  font-style: normal;
}
.student-table-section {
  margin-top: 16px;
}

.student-detail-grid {
  grid-template-columns: repeat(5, 1fr);
}

.detail-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 16px;
}

.detail-split h3 {
  margin: 0 0 10px;
  color: #14213d;
  font-size: 14px;
}

.low-task-list {
  display: grid;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.low-task-list li,
.empty-note {
  margin: 0;
  padding: 10px 12px;
  border-radius: 6px;
  background: #f8fbff;
  color: #475569;
  font-size: 13px;
}

.detail-tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.detail-tag-list span {
  display: inline-flex;
  align-items: center;
  height: 26px;
  padding: 0 10px;
  border: 1px solid #bdeee8;
  border-radius: 5px;
  background: #eafaf8;
  color: #13877d;
  font-size: 12px;
  font-weight: 700;
}

.video-behavior-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.video-behavior-grid article {
  min-height: 72px;
  padding: 14px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #f8fbff;
  box-sizing: border-box;
}

.video-behavior-grid span {
  display: block;
  margin-bottom: 8px;
  color: #64748b;
  font-size: 12px;
}

.video-behavior-grid strong {
  color: #14213d;
  font-size: 18px;
  line-height: 1.3;
}

.student-command-panel,
.student-operation-panel {
  margin: 0 0 16px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.student-command-panel .student-filter-form {
  padding: 18px 20px;
  grid-template-columns: minmax(260px, 1.45fr) minmax(150px, 0.8fr) minmax(150px, 0.8fr) minmax(150px, 0.8fr) minmax(180px, 0.85fr) auto;
}

.student-operation-bar {
  min-height: 78px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 18px 20px;
  background: #ffffff;
}

.student-operation-bar strong {
  display: block;
  margin-bottom: 6px;
  color: #14213d;
  font-size: 16px;
}

.student-operation-bar span {
  color: #64748b;
  font-size: 13px;
}

.student-operation-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 12px;
}

.student-operation-actions :deep(.el-button) {
  height: 40px;
  min-width: 102px;
  margin-left: 0;
  border-radius: 5px;
  font-weight: 700;
}

.student-profile-head.compact {
  padding: 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.score-source-layout {
  display: grid;
  grid-template-columns: minmax(260px, 320px) minmax(0, 1fr);
  gap: 18px;
  align-items: stretch;
}

.student-score-pie-wrap {
  min-height: 320px;
  display: grid;
  align-content: center;
  justify-items: center;
  gap: 18px;
  padding: 18px;
  border: 1px solid #edf2f7;
  border-radius: 8px;
  background: #fbfdff;
}

.student-score-pie {
  width: 100%;
  max-width: 240px;
  height: 240px;
}

.score-pie-legend {
  width: 100%;
  display: grid;
  gap: 10px;
}

.score-pie-legend p {
  display: grid;
  grid-template-columns: 10px minmax(64px, 1fr) 54px 48px;
  align-items: center;
  gap: 8px;
  margin: 0;
  color: #64748b;
  font-size: 12px;
}

.score-pie-legend i {
  width: 10px;
  height: 10px;
  border-radius: 3px;
}

.score-pie-legend strong {
  color: #14213d;
}

.score-pie-legend em {
  color: #94a3b8;
  font-style: normal;
}

.score-source-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.score-source-card {
  min-height: 154px;
  display: grid;
  align-content: start;
  gap: 10px;
  padding: 14px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
}

.score-source-card header {
  display: grid;
  grid-template-columns: 10px auto 1fr;
  align-items: center;
  gap: 8px;
}

.score-source-card header span {
  width: 10px;
  height: 10px;
  border-radius: 3px;
}

.score-source-card header strong {
  color: #14213d;
  font-size: 15px;
}

.score-source-card header em {
  justify-self: end;
  padding: 3px 7px;
  border-radius: 5px;
  background: #eef6ff;
  color: #2563eb;
  font-size: 11px;
  font-style: normal;
  font-weight: 700;
}

.score-source-card p,
.score-source-card div,
.score-source-card dl {
  margin: 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.55;
}

.score-source-card dl {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.score-source-card dl div,
.score-source-card > div {
  display: grid;
  gap: 4px;
  padding: 10px;
  border-radius: 6px;
  background: #f8fbff;
}

.score-source-card dt,
.score-source-card b {
  color: #14213d;
  font-size: 12px;
  font-weight: 800;
}

.score-source-card dd {
  margin: 0;
  color: #147c73;
  font-weight: 800;
}

.task-line-chart {
  display: grid;
  gap: 12px;
}

.task-line-chart {
  width: 100%;
  height: 300px;
}

.ability-map-layout {
  display: grid;
  grid-template-columns: 180px minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
}

.ability-core {
  display: grid;
  place-items: center;
  align-content: center;
  gap: 8px;
  min-height: 220px;
  border-radius: 10px;
  background: radial-gradient(circle at 50% 34%, #eaf7f5 0, #f8fbff 62%);
  border: 1px solid #d6f1ed;
}

.ability-core span {
  color: #147c73;
  font-size: 13px;
  font-weight: 700;
}

.ability-core strong {
  color: #14213d;
  font-size: 42px;
  line-height: 1;
}

.ability-core em {
  color: #64748b;
  font-size: 12px;
  font-style: normal;
}

.ability-node-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.ability-node-card {
  display: grid;
  gap: 10px;
  padding: 14px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #f8fbff;
}

.ability-node-card header {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.ability-node-card header div {
  display: grid;
  gap: 3px;
}

.ability-node-card strong {
  color: #14213d;
  font-size: 15px;
}

.ability-node-card header span {
  color: #64748b;
  font-size: 12px;
}

.ability-node-card b {
  color: #14213d;
  font-size: 24px;
  line-height: 1;
}

.ability-progress-track {
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: #e6edf5;
}

.ability-progress-track i {
  display: block;
  height: 100%;
  border-radius: inherit;
}

.ability-node-card p {
  margin: 0;
  color: #475569;
  font-size: 13px;
  line-height: 1.5;
}

.ability-node-card > em {
  color: #64748b;
  font-size: 12px;
  font-style: normal;
  line-height: 1.5;
}

.ability-node-card.is-weak {
  border-color: #fed7aa;
  background: #fff7ed;
}

.ability-node-card.is-weak b,
.ability-node-card.is-weak > em {
  color: #c2410c;
}

.ability-node-card.is-strong {
  border-color: #bdeee8;
  background: #f0fbf9;
}

.ability-node-card.is-empty {
  border-color: #e6edf5;
  background: #f8fafc;
}

.ability-node-card.is-empty b,
.ability-node-card.is-empty > em {
  color: #94a3b8;
}

.ability-focus-row {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 8px;
  background: #fff7ed;
  color: #9a3412;
  font-size: 13px;
}

.ability-focus-row strong {
  flex-shrink: 0;
  color: #c2410c;
}


.student-master-detail {
  align-items: stretch;
}

.student-list-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.student-list {
  flex: 1;
}

.compact-student-item {
  grid-template-columns: minmax(0, 1fr) auto;
  min-height: 64px;
  padding: 8px 10px;
}

.compact-student-item .student-list-main {
  gap: 3px;
}

.compact-student-item .student-list-side b {
  font-size: 21px;
}

.unified-detail-card {
  gap: 0;
  padding: 18px;
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.unified-detail-card .detail-panel {
  padding: 18px 0;
  border: 0;
  border-radius: 0;
  background: transparent;
}

.unified-detail-card .detail-panel:first-child {
  padding-top: 0;
}

.unified-detail-card .detail-panel + .detail-panel {
  border-top: 1px solid #edf1f7;
}

.unified-detail-card .score-source-card,
.unified-detail-card .student-score-pie-wrap {
  background: #f8fbff;
}
@media (max-width: 1280px) {
  .student-command-panel .student-filter-form,
  .score-source-layout,
  .score-source-list,
  .ability-map-layout {
    grid-template-columns: 1fr;
  }

  .student-operation-bar {
    align-items: flex-start;
    flex-direction: column;
  }
}

@media (max-width: 900px) {
  .student-command-panel,
  .student-operation-panel {
    margin-bottom: 14px;
  }

  .student-operation-actions,
  .student-operation-actions :deep(.el-button) {
    width: 100%;
  }
}
.class-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(240px, 1fr));
  gap: 16px;
  padding: 22px 24px;
}

.class-card {
  padding: 18px;
}

.class-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.class-card-head h2 {
  margin: 0 0 6px;
  color: #14213d;
  font-size: 17px;
}

.class-card-head span {
  color: #64748b;
  font-size: 13px;
}

.class-card-head strong {
  color: #2fb8aa;
  font-size: 32px;
  line-height: 1;
}

.class-metrics {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 10px;
  margin-bottom: 14px;
}

.class-metrics p {
  margin: 0;
  padding: 12px;
  border-radius: 6px;
  background: #f8fbff;
}

.class-metrics span {
  display: block;
  margin-bottom: 6px;
  color: #64748b;
  font-size: 12px;
}

.class-metrics strong {
  color: #14213d;
  font-size: 18px;
}

.class-card :deep(.el-button) {
  width: 100%;
  height: 38px;
  margin-top: 14px;
  border-radius: 5px;
  font-weight: 700;
}

.risk-tag {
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

.risk-normal { background: #eaf7f5; color: #147c73; }
.risk-watch { background: #fff7ed; color: #c2410c; }
.risk-high { background: #fff1f2; color: #e11d48; }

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

.grade-pagination {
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

.grade-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: #2fb8aa;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.student-detail {
  display: grid;
  gap: 16px;
}

.detail-summary {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 18px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fbff;
}

.detail-summary h2 {
  margin: 0 0 6px;
  color: #14213d;
  font-size: 20px;
}

.detail-summary p {
  margin: 0;
  color: #64748b;
}

.detail-summary strong {
  color: #2fb8aa;
  font-size: 36px;
  line-height: 1;
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
}

.detail-grid article {
  padding: 14px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
}

.detail-grid span {
  display: block;
  margin-bottom: 8px;
  color: #64748b;
  font-size: 12px;
}

.detail-grid strong {
  color: #14213d;
  font-size: 22px;
}

.detail-panel {
  padding: 18px;
}

.mini-trend {
  height: 160px;
}

.detail-table {
  width: 100%;
}

.ability-evidence-panel .ability-node-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.ability-evidence-panel .ability-node-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px 14px;
  padding: 16px;
  border: 1px solid #e4ebf4;
  border-radius: 8px;
  background: #f8fbff;
}

.ability-evidence-panel .ability-node-card strong,
.ability-evidence-panel .ability-node-card span,
.ability-evidence-panel .ability-node-card p {
  overflow-wrap: anywhere;
}

.ability-evidence-panel .ability-node-card strong { color: #14213d; font-size: 15px; }
.ability-evidence-panel .ability-node-card span { display: block; margin-top: 5px; color: #64748b; font-size: 12px; }
.ability-evidence-panel .ability-node-card b { color: #14213d; font-size: 22px; }
.ability-evidence-panel .ability-node-card em { grid-column: 1 / -1; height: 8px; overflow: hidden; border-radius: 999px; background: #e8edf5; }
.ability-evidence-panel .ability-node-card i { display: block; height: 100%; border-radius: inherit; background: #2fb8aa; }
.ability-evidence-panel .ability-node-card p { grid-column: 1 / -1; margin: 0; color: #64748b; font-size: 12px; line-height: 1.6; }
.ability-evidence-panel .ability-node-card.is-weak i { background: #e11d48; }
.ability-evidence-panel .ability-node-card.is-watch i { background: #f59e0b; }
.ability-evidence-panel .ability-node-card.is-stable i { background: #3b82f6; }
.ability-evidence-panel .ability-node-card.is-strong i { background: #2fb8aa; }
.task-line-chart.compact { height: 240px; }
.ai-panel p {
  margin: 8px 0;
  color: #475569;
  line-height: 1.7;
}

.ai-recommendation-head {
  align-items: center;
}

.ai-recommendation-head > div {
  display: grid;
  gap: 4px;
}

.ai-recommendation-head :deep(.el-button) {
  border-color: #bdeee8;
  color: #147c73;
  font-weight: 700;
}

.recommendation-summary {
  display: grid;
  gap: 8px;
  padding: 14px 16px;
  border: 1px solid #bdeee8;
  border-radius: 8px;
  background: #f0fbf9;
}

.recommendation-summary strong {
  color: #147c73;
  font-size: 15px;
}

.recommendation-summary p {
  margin: 0;
}

.recommendation-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}

.recommendation-tags span {
  display: inline-flex;
  align-items: center;
  min-height: 26px;
  padding: 0 9px;
  border-radius: 6px;
  background: #eaf7f5;
  color: #147c73;
  font-size: 12px;
  font-weight: 700;
}

.recommendation-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin-top: 14px;
}

.recommendation-grid section {
  display: grid;
  align-content: start;
  gap: 10px;
  padding: 14px;
  border: 1px solid #edf1f7;
  border-radius: 8px;
  background: #f8fbff;
}

.recommendation-grid h3 {
  margin: 0;
  color: #14213d;
  font-size: 14px;
}

.recommendation-grid article {
  display: grid;
  gap: 5px;
  padding: 10px 0;
  border-top: 1px solid #e6edf5;
}

.recommendation-grid article:first-of-type {
  border-top: 0;
}

.recommendation-grid article strong {
  color: #14213d;
  font-size: 14px;
}

.recommendation-grid article em {
  width: fit-content;
  padding: 2px 7px;
  border-radius: 5px;
  background: #eef4ff;
  color: #4f7cff;
  font-size: 11px;
  font-style: normal;
  font-weight: 700;
}

.recommendation-grid article p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.6;
}

.recommendation-actions {
  display: grid;
  gap: 8px;
  margin: 14px 0 0;
  padding-left: 22px;
  color: #475569;
  line-height: 1.7;
}

.recommendation-actions li::marker {
  color: #2fb8aa;
  font-weight: 800;
}


@media (max-width: 1280px) {
  .student-detail-page {
    height: auto;
    min-height: 100%;
    overflow: visible;
  }

  .student-detail-page > .student-analysis-shell {
    flex: 0 0 auto;
  }

  .student-detail-page .student-analysis-shell :deep(.el-card__body),
  .student-master-detail,
  .student-list-panel {
    height: auto;
  }

  .student-master-detail {
    grid-template-columns: 1fr;
    overflow: visible;
  }

  .student-list {
    max-height: 420px;
  }

  .student-profile-panel {
    overflow: visible;
  }

  .task-score-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 900px) {
  .student-overview-grid,
  .student-filter-form,
  .student-detail-columns,
  .task-score-grid,
  .video-behavior-grid {
    grid-template-columns: 1fr;
  }

  .student-master-detail {
    margin: 16px 16px 20px;
  }

  .student-profile-head,
  .student-score-hero {
    align-items: flex-start;
    flex-direction: column;
  }

  .student-score-hero p {
    text-align: left;
  }

  .student-profile-actions,
  .student-profile-actions :deep(.el-button) {
    width: 100%;
  }
}
@media (max-width: 1480px) {
  .filter-form {
    grid-template-columns: repeat(3, minmax(180px, 1fr));
  }

  .course-layout,
  .class-grid,
  .class-chart-grid {
    grid-template-columns: 1fr;
  }

  .weight-section,
  .weight-setting-layout,
  .pie-layout,
  .detail-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}

@media (max-width: 900px) {
  .grade-page {
    padding: 18px;
  }

  .filter-form,
  .weight-section,
  .weight-setting-layout,
  .pie-layout,
  .detail-grid {
    grid-template-columns: 1fr;
  }

  .table-toolbar,
  .class-analysis-header,
  .filter-actions,
  .grade-pagination {
    align-items: stretch;
    flex-direction: column;
  }

  .analysis-tabs,
  .table-toolbar :deep(.el-button),
  .filter-actions :deep(.el-button) {
    width: 100%;
  }

  .analysis-tabs button {
    flex: 1;
  }
}
.ability-card-head {
  display: flex;
  grid-column: 1 / -1;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.ability-card-head div {
  min-width: 0;
}

.ability-metric-grid {
  grid-column: 1 / -1;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}

.ability-metric-grid span {
  margin-top: 0;
  padding: 8px 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid #e7edf5;
  color: #64748b;
  font-size: 12px;
}

.ability-metric-grid strong {
  display: block;
  margin-top: 3px;
  color: #14213d;
  font-size: 14px;
}

.ability-metric-grid .trend-up strong { color: #147c73; }
.ability-metric-grid .trend-down strong { color: #e11d48; }
.ability-metric-grid .trend-stable strong { color: #2563eb; }

.ability-node-card small {
  grid-column: 1 / -1;
  color: #64748b;
  font-size: 12px;
  line-height: 1.6;
}

@media (max-width: 900px) {
  .ability-metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
