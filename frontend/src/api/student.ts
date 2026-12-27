import request from './request'

export interface CourseOutline {
  course: {
    id: number
    className: string
    semester: string
    courseInfo: Record<string, unknown>
    status: string
  }
  videos: Array<{
    id: number
    title: string
    description: string
    chapterTitle: string
    fileUrl: string
    fileName: string
    fileSize: number
    durationSeconds: number
    sortOrder: number
    status: string
    catalogNodeId?: number | null
  }>
  resources: Array<{
    id: number
    title: string
    type: string
    fileName: string
    fileSize: number
    fileUrl: string
    durationSeconds?: number
    downloadEnabled: boolean
    sortOrder: number
    catalogNodeId?: number | null
    chapterTitle?: string
  }>
  tasks: Array<{
    id: number
    title: string
    taskType: string
    deadlineAt: string
    totalScore: number
    status: string
    score?: number
    catalogNodeId?: number | null
    chapterTitle?: string
  }>
}

export interface ResourceDetail {
  id: number
  title: string
  type: string
  fileUrl: string
  fileName: string
  fileSize: number
  mimeType: string
  durationSeconds: number
  downloadEnabled: boolean
  watchedSeconds?: number
}

export interface StudentReport {
  totalTasks: number
  completedTasks: number
  completionRate: number
  averageScore: number
  studyHours: number
  totalResources: number
  gradedCount: number
  classCount: number
  generatedAt: string
}

export interface ContinueLearning {
  classId?: number
  videoId?: number
  courseName?: string
  chapterTitle?: string
  lastLearn?: string
  progress?: number
  link?: string
}

export function getMyCourses() {
  return request.get<any, { code: number; data: Array<{
    id: number
    className: string
    semester: string
    courseInfo: Record<string, unknown>
    status: string
    resourceCount: number
    taskCount: number
    completedTasks: number
  }> }>('/api/student/courses')
}

export function getCourseOutline(classId: number) {
  return request.get<any, { code: number; data: CourseOutline }>(`/api/student/courses/${classId}/outline`)
}

export function getResourceDetail(classId: number, resourceId: number) {
  return request.get<any, { code: number; data: ResourceDetail }>(`/api/student/courses/${classId}/resources/${resourceId}`)
}

export function getStudentReport() {
  return request.get<any, { code: number; data: StudentReport }>('/api/student/report')
}

export function getContinueLearning() {
  return request.get<any, { code: number; data: ContinueLearning }>('/api/student/continue-learning')
}

export interface Reminder {
  type: 'GRADE' | 'TASK_DUE' | 'RESOURCE' | 'QA_REPLY'
  title: string
  description: string
  time: string
  link: string
}

export function getStudentReminders() {
  return request.get<any, { code: number; data: Reminder[] }>('/api/student/reminders')
}

export interface StudentContact {
  id: number
  name: string
  userType: string
  className: string
}

export function getStudentContacts() {
  return request.get<any, { code: number; data: StudentContact[] }>('/api/student/contacts')
}

export interface WeeklyOverview {
  weeklyStudyHours: number
  continuousStudyDays: number
  studyDaysThisWeek: number
  generatedAt: string
}

export function getWeeklyOverview() {
  return request.get<any, { code: number; data: WeeklyOverview }>('/api/student/weekly-overview')
}

export interface StudentTaskSummary {
  id: number
  classId: number
  catalogNodeId?: number | null
  paperId?: number | null
  creatorId: number
  taskTitle: string
  taskType: string
  description?: string
  startAt?: string
  deadlineAt: string
  submitMethod?: string
  totalScore: number
  scoreComponent?: string
  allowLateSubmit?: boolean
  status: string
  studentStatus: 'TODO' | 'SUBMITTED' | 'GRADED' | 'OVERDUE'
  score?: number
  objectiveScore?: number
  subjectiveScore?: number
  submittedAt?: string
  chapterTitle?: string
  className?: string
  courseInfo?: Record<string, unknown>
}

export function getStudentTasks() {
  return request.get<any, { code: number; data: StudentTaskSummary[] }>('/api/student/tasks')
}
