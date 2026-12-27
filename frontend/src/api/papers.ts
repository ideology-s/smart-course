import request from './request'

export interface PaperItem {
  id: number
  classId: number
  paperTitle: string
  generateType: string
  totalScore: number
  durationMinutes: number
  createdBy: number
  createdAt: string
  updatedAt: string
  questions: PaperQuestionDto[]
}

export interface PaperQuestionDto {
  id: number
  stem: string
  questionType: string
  difficulty: string
  score: number
  questionScore: number
  sortOrder: number
  optionsJson: string
  answerJson: string
  analysis: string
}

export function getPapers(params?: { classId?: number }) {
  return request.get<any, { code: number; data: PaperItem[] }>('/api/papers', { params })
}

export function createPaper(data: {
  classId: number
  paperTitle: string
  totalScore: number
  durationMinutes?: number
  generateType?: string
  questions: { id: number; questionScore?: number; sortOrder?: number }[]
  createdBy: number
}) {
  return request.post<any, { code: number; data: { id: number } }>('/api/papers', data)
}

export function generateAiPaper(data: {
  classId: number
  paperTitle: string
  totalScore: number
  durationMinutes: number
  questionTypeCounts: Record<string, number>
  difficultyRatios: Record<string, number>
  knowledgeNodeIds: number[]
  createdBy: number
}) {
  return request.post<any, { code: number; data: { id: number } }>(
    '/api/papers/ai-generate',
    data,
    { skipGlobalErrorMessage: true },
  )
}

export function deletePaper(id: number) {
  return request.delete<any, { code: number }>(`/api/papers/${id}`)
}
