import request from './request'

export interface ExamQuestion {
  id: number
  questionType: string
  stem: string
  optionsJson: string
  answerJson?: string
  analysis?: string
  difficulty: string
  score: number
  questionScore: number
  sortOrder: number
}

export interface ExamPaperDetail {
  id: number
  classId: number | null
  taskId?: number
  taskTitle?: string
  catalogNodeId?: number | null
  className?: string
  courseName?: string
  chapterName?: string
  paperTitle: string
  generateType: string
  totalScore: number
  durationMinutes: number
  questions: ExamQuestion[]
}

export interface CreatePaperPayload {
  classId: number
  paperTitle: string
  totalScore: number
  durationMinutes: number
  generateType: 'MANUAL' | 'RANDOM' | 'DRAFT'
  questions: Array<{ id: number; questionScore: number; sortOrder: number }>
  createdBy: number
}

export function getExamPapers(classId?: number) {
  return request.get<any, { code: number; data: ExamPaperDetail[] }>('/api/papers', { params: { classId } })
}

export function createExamPaper(data: CreatePaperPayload) {
  return request.post<any, { code: number; data: ExamPaperDetail }>('/api/papers', data)
}

export function deleteExamPaper(id: number) {
  return request.delete<any, { code: number }>(`/api/papers/${id}`)
}

export interface ExamAnswerPayload {
  questionId: number
  answer: string
}

export function getExamPaperByTask(taskId: number) {
  return request.get<any, { code: number; data: ExamPaperDetail }>(`/api/tasks/${taskId}/exam-paper`)
}


export interface ExamAttempt {
  id: number
  taskId: number
  paperId: number
  studentId: number
  answerJson: string
  startedAt: string
  submittedAt: string
  objectiveScore: number
  subjectiveScore: number
  totalScore: number
  status: string
}

export function getExamAttemptsByTask(taskId: number) {
  return request.get<any, { code: number; data: ExamAttempt[] }>(`/api/tasks/${taskId}/exam-attempts`)
}
export function submitExamPaper(paperId: number, data: { taskId: number; studentId: number; answers: ExamAnswerPayload[] }) {
  return request.post<any, { code: number; data: unknown }>(`/api/exam-papers/${paperId}/attempts`, data)
}

export interface GradeExamAttemptPayload {
  objectiveScore: number
  subjectiveScore: number
  totalScore: number
  answers: Array<{ questionId: number; answer: string; score?: number; maxScore: number; correct?: boolean; objective: boolean }>
}

export function gradeExamAttempt(attemptId: number, data: GradeExamAttemptPayload) {
  return request.put<any, { code: number; data: ExamAttempt }>(`/api/exam-attempts/${attemptId}/grade`, data, { skipGlobalErrorMessage: true })
}

export interface AiExamGradingQuestion {
  questionId: number
  score: number
  maxScore?: number
  comment?: string
  analysis?: string
}

export interface AiExamGradingResult {
  questions: AiExamGradingQuestion[]
  overallComment?: string
}

export function aiGradeExamAttempt(attemptId: number) {
  return request.post<any, { code: number; data: AiExamGradingResult }>(`/api/exam-attempts/${attemptId}/ai-grade`, {}, { skipGlobalErrorMessage: true })
}
