import request from './request'

export interface KnowledgeNodeRecord {
  id: number
  courseId: number
  catalogNodeId?: number | null
  nodeName: string
  nodeCode?: string
  description?: string
  difficulty?: string
  level: number
  parentId?: number | null
  sourceType?: string
  status?: string
}

export interface KnowledgeEdgeRecord {
  id: number
  sourceNodeId: number
  targetNodeId: number
  relationType: string
  weight?: number
  sourceType?: string
}

export interface KnowledgeGraphData {
  nodes: KnowledgeNodeRecord[]
  edges: KnowledgeEdgeRecord[]
}

export interface AiKnowledgeGraphDraftNode {
  name: string
  code: string
  description: string
  difficulty: '入门' | '基础' | '进阶' | '综合'
  level: number
  parentCode?: string | null
}

export interface AiKnowledgeGraphDraftEdge {
  sourceCode: string
  targetCode: string
  relationType: 'CONTAINS' | 'PREREQUISITE' | 'RELATED'
  weight?: number
}

export interface AiKnowledgeGraphDraft {
  nodes: AiKnowledgeGraphDraftNode[]
  edges: AiKnowledgeGraphDraftEdge[]
}

export function getKnowledgeGraph(courseId?: number) {
  return request.get<any, { code: number; data: KnowledgeGraphData }>('/api/knowledge/graph', {
    params: courseId ? { courseId } : undefined,
  })
}

export function createKnowledgeNode(data: {
  courseId: number
  catalogNodeId?: number
  nodeName: string
  nodeCode?: string
  description?: string
  difficulty: string
  level: number
  parentId?: number
}) {
  return request.post<any, { code: number; data: KnowledgeNodeRecord }>('/api/knowledge/nodes', data)
}

export function updateKnowledgeNode(nodeId: number, data: {
  courseId?: number
  catalogNodeId?: number
  nodeName?: string
  nodeCode?: string
  description?: string
  difficulty?: string
  level?: number
  parentId?: number
}) {
  return request.put<any, { code: number; data: KnowledgeNodeRecord }>(`/api/knowledge/nodes/${nodeId}`, data)
}

export function deleteKnowledgeNode(nodeId: number) {
  return request.delete<any, { code: number }>(`/api/knowledge/nodes/${nodeId}`)
}

export function createKnowledgeEdge(data: {
  sourceNodeId: number
  targetNodeId: number
  relationType: string
  weight?: number
}) {
  return request.post<any, { code: number; data: KnowledgeEdgeRecord }>('/api/knowledge/edges', data)
}

export function updateKnowledgeEdge(edgeId: number, data: {
  relationType?: string
  weight?: number
}) {
  return request.put<any, { code: number; data: KnowledgeEdgeRecord }>(`/api/knowledge/edges/${edgeId}`, data)
}

export function deleteKnowledgeEdge(edgeId: number) {
  return request.delete<any, { code: number }>(`/api/knowledge/edges/${edgeId}`)
}

export interface TeacherCourse {
  id: number
  courseName: string
  className: string
  semester: string
}

export function getTeacherCourses() {
  return request.get<any, { code: number; data: TeacherCourse[] }>('/api/knowledge/courses')
}

export function generateKnowledgeGraphDraft(courseId: number) {
  return request.post<any, { code: number; data: AiKnowledgeGraphDraft }>(
    '/api/ai/knowledge-graph-draft',
    { courseId },
    { skipGlobalErrorMessage: true },
  )
}
