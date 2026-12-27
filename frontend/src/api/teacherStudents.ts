import request from './request'
import type { PageResult } from './classes'

export interface TeacherStudent {
  id: number
  foundationStudentId?: number
  boundUserId?: number | null
  name: string
  studentNo: string
  email: string
  school: string
  college: string
  classId?: number
  className: string
  major: string
  joinedAt?: string
  status?: string
  lastLogin: string
}

export interface TeacherStudentQuery {
  page?: number
  pageSize?: number
  keyword?: string
  classId?: number
  major?: string
}

export interface UpdateTeacherStudentRequest {
  name?: string
  email?: string
  school?: string
  college?: string
  major?: string
}

export interface CreateTeacherStudentRequest {
  name: string
  studentNo: string
  email?: string
  school?: string
  college?: string
  major?: string
  classId?: number
  password?: string
}

export function createTeacherStudent(data: CreateTeacherStudentRequest) {
  return request.post<any, { code: number; data: TeacherStudent }>('/api/teacher/students', data)
}

export function getTeacherStudents(params?: TeacherStudentQuery) {
  return request.get<any, { code: number; data: PageResult<TeacherStudent> }>('/api/teacher/students', { params })
}

export function getTeacherStudent(studentId: number) {
  return request.get<any, { code: number; data: TeacherStudent }>(`/api/teacher/students/${studentId}`)
}

export function updateTeacherStudent(studentId: number, data: UpdateTeacherStudentRequest) {
  return request.put<any, { code: number; data: TeacherStudent }>(`/api/teacher/students/${studentId}`, data)
}

export function deleteTeacherStudent(studentId: number) {
  return request.delete<any, { code: number }>(`/api/teacher/students/${studentId}`)
}

export function searchAllStudents(keyword?: string) {
  return request.get<any, { code: number; data: TeacherStudent[] }>('/api/teacher/students/search-all', {
    params: { keyword: keyword || '' },
  })
}
export interface ImportTeacherStudentsResult {
  successCount: number
  skippedCount: number
  errors: string[]
}

export function exportTeacherStudents(params?: TeacherStudentQuery) {
  return request.get('/api/teacher/students/export', {
    params,
    responseType: 'blob',
  }) as Promise<any>
}

export function downloadTeacherStudentImportTemplate() {
  return request.get('/api/teacher/students/import-template', {
    responseType: 'blob',
  }) as Promise<any>
}

export function importTeacherStudents(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return request.post<any, { code: number; data: ImportTeacherStudentsResult }>('/api/teacher/students/import', formData)
}
