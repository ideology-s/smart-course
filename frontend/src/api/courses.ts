import request from './request'

export interface CourseOutlineImportResult {
  courseName?: string
  name?: string
  courseCode?: string
  code?: string
  courseTeacher?: string
  teacher?: string
  semester?: string
  credit?: string | number
  hours?: string | number
  examType?: string
  department?: string
  classes?: string[] | string
  prerequisite?: string
  textbook?: string
  coverUrl?: string
}

export interface AiCourseCatalogDraftNode {
  title: string
  nodeType: '章' | '节'
  code: string
  parentCode?: string | null
  knowledgePoints: string[]
}

export interface AiCourseCatalogDraft {
  nodes: AiCourseCatalogDraftNode[]
}

export function importCourseOutline(file: File) {
  const formData = new FormData()
  formData.append('file', file)

  return request.post<any, { code: number; data: CourseOutlineImportResult }>(
    '/api/courses/outline/import',
    formData,
    {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
    },
  )
}

export function generateCourseCatalogDraft(courseId: number, file: File) {
  const formData = new FormData()
  formData.append('courseId', String(courseId))
  formData.append('file', file)

  return request.post<any, { code: number; data: AiCourseCatalogDraft }>(
    '/api/ai/course-catalog-draft',
    formData,
    {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
      skipGlobalErrorMessage: true,
    },
  )
}
