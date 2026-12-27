import request from './request'

export interface ClassGradeStat {
  id: number
  name: string
  courseName?: string
  studentCount: number
  taskCount: number
  averageScore: number
  completionRate: number
  passRate: number
}

export interface GradeChartWeight {
  label: string
  value: number
}

export interface GradeDistributionItem {
  label: string
  min: number
  max: number
  count: number
}

export interface TaskGradeChartStat {
  title: string
  submitted: number
  total: number
  rate: number
  averageScore: number
}

export interface GradeComponentScore {
  label: string
  weight: number
  active: boolean
  taskCount: number
  score: number
  weightedScore: number
  earned: number
  possible: number
}

export interface StudentTaskScore {
  title: string
  type: string
  score: number
  average: number
  status: string
}

export interface ClassAnalysisData {
  weights: GradeChartWeight[]
  distribution: GradeDistributionItem[]
  tasks: TaskGradeChartStat[]
  components: GradeChartWeight[]
}

export interface TaskScoreStat {
  id: number
  title: string
  type: string
  score: number
  rawScore: number
  totalScore: number
  average: number
  status: string
  gradedAt?: string
}

export interface AbilityNodeStat {
  id: number
  name: string
  mastery: number
  scoreMastery?: number
  behaviorMastery?: number
  timelinessMastery?: number
  taskCount: number
  evidenceWeight?: number
  level: number
  status: 'strong' | 'stable' | 'watch' | 'weak'
  trend?: 'up' | 'down' | 'stable'
  trendDelta?: number
  ruleSummary?: string
  relatedTasks: string[]
  evidenceDetails?: string[]
}
export interface StudentGradeStat {
  id: number
  name: string
  studentNo: string
  className: string
  averageScore: number
  completionRate: number
  completedTasks: number
  totalTasks: number
  risk: 'normal' | 'watch' | 'risk'
  currentScore?: number
  predictedScore?: number
  activeWeight?: number
  componentScores?: GradeComponentScore[]
  taskScores?: TaskScoreStat[]
  abilityNodes?: AbilityNodeStat[]
  weakPoints?: string[]
}

export interface LearningRecommendationResource {
  resourceId?: number
  title: string
  type?: string
  reason: string
}

export interface LearningRecommendationTask {
  taskId?: number
  title: string
  reason: string
}

export interface LearningRecommendation {
  summary: string
  priority: string
  weakPoints: string[]
  resources: LearningRecommendationResource[]
  tasks: LearningRecommendationTask[]
  actions: string[]
}

export interface CourseGradeStat {
  id: number
  name: string
  code?: string
  department?: string
  semester?: string
  examType?: string
  updatedAt?: string
  classCount: number
  studentCount: number
  taskCount: number
  averageScore: number
  highestScore: number
  lowestScore: number
}

export function getTeacherClassStats() {
  return request.get<any, { code: number; data: ClassGradeStat[] }>('/api/teacher/grades/class-stats')
}

export function getTeacherStudentStats(classId?: number) {
  return request.get<any, { code: number; data: StudentGradeStat[] }>('/api/teacher/grades/student-stats', {
    params: classId ? { classId } : undefined,
  })
}

export function generateStudentLearningRecommendation(data: { classId: number; studentId: number }) {
  return request.post<any, { code: number; data: LearningRecommendation }>('/api/teacher/grades/student-recommendations', data)
}

export function getTeacherCourseStats() {
  return request.get<any, { code: number; data: CourseGradeStat[] }>('/api/teacher/grades/course-stats')
}

export function getTeacherClassAnalysis(courseName: string, classIds?: number[]) {
  return request.get<any, { code: number; data: ClassAnalysisData }>('/api/teacher/grades/class-analysis', {
    params: {
      courseName,
      classIds: classIds?.length ? classIds.join(',') : undefined,
    },
  })
}

export interface CourseGradeSettingsPayload {
  weights: GradeChartWeight[]
  distribution: GradeDistributionItem[]
}

export function getTeacherCourseGradeSettings(courseName: string) {
  return request.get<any, { code: number; data: CourseGradeSettingsPayload }>('/api/teacher/grades/course-settings', {
    params: { courseName },
  })
}

export function saveTeacherCourseGradeSettings(courseName: string, data: CourseGradeSettingsPayload) {
  return request.put<any, { code: number; data: CourseGradeSettingsPayload }>('/api/teacher/grades/course-settings', data, {
    params: { courseName },
  })
}
export function exportTeacherGradeReport(params?: { courseName?: string; classId?: number; studentId?: number }) {
  return request.get('/api/teacher/grades/export', {
    params,
    responseType: 'blob',
  }) as Promise<any>
}
