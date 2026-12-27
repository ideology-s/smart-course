import request from './request'

export interface QuestionDto {
  id: number
  classId: number
  catalogNodeId?: number | null
  questionType: string
  stem: string
  optionsJson: string
  answerJson: string
  analysis: string
  difficulty: string
  score: number
  codingLanguage: string
  status: string
  createdBy: number
  createdAt: string
  updatedAt: string
  usageCount?: number
  successRate?: number
}

export interface PageResult<T> {
  records: T[]
  page: number
  pageSize: number
  total: number
}

export function getQuestions(params?: {
  classId?: number
  questionType?: string
  difficulty?: string
  page?: number
  pageSize?: number
}) {
  return request.get<any, { code: number; data: PageResult<QuestionDto> }>('/api/questions', { params })
}

export function getQuestion(id: number) {
  return request.get<any, { code: number; data: QuestionDto }>(`/api/questions/${id}`)
}

export function createQuestion(data: {
  classId: number
  catalogNodeId?: number | null
  questionType: string
  stem: string
  options?: string[]
  answer?: string
  analysis?: string
  difficulty: string
  score: number
  codingLanguage?: string
  knowledgeNodeIds?: number[]
  createdBy: number
}) {
  return request.post<any, { code: number; data: QuestionDto }>('/api/questions', data)
}

export function updateQuestion(id: number, data: {
  catalogNodeId?: number | null
  questionType?: string
  stem?: string
  options?: string[]
  answer?: string
  analysis?: string
  difficulty?: string
  score?: number
  codingLanguage?: string
  knowledgeNodeIds?: number[]
}) {
  return request.put<any, { code: number; data: QuestionDto }>(`/api/questions/${id}`, data)
}

export function deleteQuestion(id: number) {
  return request.delete<any, { code: number }>(`/api/questions/${id}`)
}
