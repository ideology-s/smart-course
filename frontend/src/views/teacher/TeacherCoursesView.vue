<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import type { UploadFile, UploadUserFile } from 'element-plus'
import {
  Delete,
  Download,
  Plus,
  Refresh,
  Search,
  Upload,
} from '@element-plus/icons-vue'
import { importCourseOutline } from '../../api/courses'
import { uploadFile } from '../../api/resources'
import { getFoundationOptions } from '../../api/foundation'
import {
  getClasses,
  createClass,
  updateClass,
  deleteClass,
  type TeachingClass,
  type CreateClassRequest,
  type UpdateClassRequest,
} from '../../api/classes'
import { useUserStore } from '../../stores/user'
import { confirmDanger } from '../../utils/confirm'

interface CourseItem {
  id: number
  name: string
  code: string
  department: string
  credit: string
  hours: number
  semester: string
  examType: string
  classes: string[]
  teacher: string
  prerequisite: string
  textbook: string
  coverUrl: string
  resources: number
  tasks: number
}

interface CourseForm {
  name: string
  code: string
  department: string
  credit: string
  hours: number
  semester: string
  examType: string
  classes: string
  teacher: string
  prerequisite: string
  textbook: string
  coverUrl: string
}

const foundationDepartmentOptions = ref<string[]>([])
const usedCourseDepartmentOptions = computed(() => Array.from(new Set(
  courseList.value
    .map((course) => course.department)
    .filter((department) => department && department !== '未设置'),
)))
const departmentOptions = computed(() => ['全部', ...Array.from(new Set([
  ...foundationDepartmentOptions.value,
  ...usedCourseDepartmentOptions.value,
]))])
const semesterOptions = [
  '全部学期',
  '2025-2026学年春季学期',
  '2025-2026学年秋季学期',
  '2024-2025学年春季学期',
  '2024-2025学年秋季学期',
  '2023-2024学年春季学期',
  '2023-2024学年秋季学期',
  '2022-2023学年春季学期',
  '2022-2023学年秋季学期',
  '2021-2022学年春季学期',
  '2021-2022学年秋季学期',
  '2020-2021学年春季学期',
  '2020-2021学年秋季学期',
  '2019-2020学年春季学期',
  '2019-2020学年秋季学期',
]
const examTypeOptions = ['考试', '考查']
const courseDepartmentOptions = computed(() => (
  foundationDepartmentOptions.value.length > 0
    ? foundationDepartmentOptions.value
    : usedCourseDepartmentOptions.value
))

const courseList = ref<CourseItem[]>([])
const loading = ref(false)

const parseCourseInfo = (courseInfoJson: string): Record<string, unknown> => {
  try {
    return JSON.parse(courseInfoJson || '{}')
  } catch {
    return {}
  }
}

const mapClassToCourse = (tc: TeachingClass): CourseItem => {
  const info = parseCourseInfo(tc.courseInfoJson)
  return {
    id: tc.id,
    name: String(info.courseName || tc.className),
    code: String(info.courseCode || ''),
    department: String(info.department || '未设置'),
    credit: String(info.credit || ''),
    hours: Number(info.hours || 0),
    semester: tc.semester,
    examType: String(info.examType || '考查'),
    classes: [tc.className],
    teacher: String(tc.teacherName || info.teacher || ''),
    prerequisite: String(info.prerequisite || ''),
    textbook: String(info.textbook || ''),
    coverUrl: String(info.coverUrl || ''),
    resources: 0,
    tasks: 0,
  }
}

const loadCourses = async () => {
  loading.value = true
  try {
    const res = await getClasses({ page: 1, pageSize: 100 })
    courseList.value = res.data.records.map(mapClassToCourse)
  } catch {
    showTeacherToast?.('加载课程列表失败')
  } finally {
    loading.value = false
  }
}

const loadFoundationOptions = async () => {
  try {
    const res = await getFoundationOptions()
    foundationDepartmentOptions.value = Array.from(new Set([
      ...(res.data.colleges || []),
      ...(res.data.teacherDepartments || []),
    ]))
  } catch {
    foundationDepartmentOptions.value = []
  }
}

onMounted(() => {
  void Promise.all([loadCourses(), loadFoundationOptions()]).then(openInitialCourseAction)
})

const router = useRouter()
const route = useRoute()
const searchKeyword = ref('')
const selectedDepartment = ref('全部')
const selectedSemester = ref('全部学期')
const currentPage = ref(1)
const pageSize = ref(10)
const detailDialogVisible = ref(false)
const createDialogVisible = ref(false)
const detailEditing = ref(false)
const selectedCourse = ref<CourseItem | null>(null)
const selectedCourses = ref<CourseItem[]>([])
const batchDeleting = ref(false)
const outlineFileList = ref<UploadUserFile[]>([])
const coverFileList = ref<UploadUserFile[]>([])
const outlineImporting = ref(false)
const courseImportDialogVisible = ref(false)
const courseImportFileList = ref<UploadUserFile[]>([])

const createEmptyCourseForm = (): CourseForm => ({
  name: '',
  code: '',
  department: '',
  credit: '',
  hours: 48,
  semester: '2025-2026学年春季学期',
  examType: '考查',
  classes: '',
  teacher: '',
  prerequisite: '',
  textbook: '',
  coverUrl: '',
})

const createForm = reactive<CourseForm>(createEmptyCourseForm())
const editForm = reactive<CourseForm>(createEmptyCourseForm())

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const userStore = useUserStore()
const currentTeacherName = computed(() => userStore.state.user?.realName || userStore.state.user?.username || '')

const filteredCourses = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return courseList.value.filter((course) => {
    const matchesKeyword = !keyword || [course.name, course.code, course.teacher, course.department]
      .some((value) => value.toLowerCase().includes(keyword))
    const matchesDepartment = selectedDepartment.value === '全部' || course.department === selectedDepartment.value
    const matchesSemester = selectedSemester.value === '全部学期' || course.semester === selectedSemester.value

    return matchesKeyword && matchesDepartment && matchesSemester
  })
})

const pagedCourses = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredCourses.value.slice(start, start + pageSize.value)
})

watch([searchKeyword, selectedDepartment, selectedSemester], () => {
  currentPage.value = 1
})

watch(filteredCourses, (courses) => {
  const maxPage = Math.max(1, Math.ceil(courses.length / pageSize.value))
  if (currentPage.value > maxPage) {
    currentPage.value = maxPage
  }
})

const handleSearch = () => {
  currentPage.value = 1
  showTeacherToast?.('搜索条件已更新')
}

const handleReset = () => {
  searchKeyword.value = ''
  selectedDepartment.value = '全部'
  selectedSemester.value = '全部学期'
  currentPage.value = 1
  showTeacherToast?.('筛选条件已重置')
}

const splitClasses = (value: string) => {
  return value.split(/[、,，]/).map((item) => item.trim()).filter(Boolean)
}

const patchCourseForm = (target: CourseForm, data: Partial<CourseForm>) => {
  Object.assign(target, {
    ...data,
    credit: data.credit === undefined ? target.credit : String(data.credit),
    hours: Number(data.hours || target.hours || 0),
  })
}

const resetCreateForm = () => {
  Object.assign(createForm, createEmptyCourseForm())
  outlineFileList.value = []
  coverFileList.value = []
}

const openCreateDialog = () => {
  resetCreateForm()
  createForm.teacher = currentTeacherName.value
  createDialogVisible.value = true
}

const clearActionQuery = () => {
  const nextQuery = { ...route.query }
  delete nextQuery.action
  void router.replace({ path: route.path, query: nextQuery })
}

const openInitialCourseAction = () => {
  if (route.query.action !== 'create') return
  openCreateDialog()
  clearActionQuery()
}

watch(() => route.query.action, () => {
  openInitialCourseAction()
})

const excelColumns = [
  '课程名称',
  '课程编号',
  '院系',
  '学分',
  '学时',
  '学期',
  '考核方式',
  '教学班',
  '授课教师',
  '教材',
]

const escapeXml = (value: string | number) => String(value)
  .replace(/&/g, '&amp;')
  .replace(/</g, '&lt;')
  .replace(/>/g, '&gt;')
  .replace(/"/g, '&quot;')

const buildCourseExcelRows = (courses: CourseItem[]) => courses.map((course) => [
  course.name,
  course.code,
  course.department,
  course.credit,
  course.hours,
  course.semester,
  course.examType,
  course.classes.join('、'),
  course.teacher,
  course.textbook,
])

const buildExcelXml = (rows: Array<Array<string | number>>) => {
  const tableRows = [excelColumns, ...rows]
    .map((row) => `<Row>${row.map((cell) => `<Cell><Data ss:Type="String">${escapeXml(cell)}</Data></Cell>`).join('')}</Row>`)
    .join('')

  return `<?xml version="1.0"?><?mso-application progid="Excel.Sheet"?><Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:o="urn:schemas-microsoft-com:office:office" xmlns:x="urn:schemas-microsoft-com:office:excel" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet"><Worksheet ss:Name="课程列表"><Table>${tableRows}</Table></Worksheet></Workbook>`
}

const downloadTextFile = (content: string, filename: string, type: string) => {
  const blob = new Blob([content], { type })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

const exportCourses = () => {
  downloadTextFile(
    buildExcelXml(buildCourseExcelRows(filteredCourses.value)),
    '课程管理列表.xls',
    'application/vnd.ms-excel;charset=utf-8',
  )
  showTeacherToast?.(`已导出 ${filteredCourses.value.length} 门课程`)
}

const downloadImportTemplate = () => {
  downloadTextFile(
    buildExcelXml([]),
    '课程批量导入模板.xls',
    'application/vnd.ms-excel;charset=utf-8',
  )
}

const openCourseImportDialog = () => {
  courseImportFileList.value = []
  courseImportDialogVisible.value = true
}

const parseCsvLine = (line: string) => {
  const values: string[] = []
  let current = ''
  let quoted = false

  for (let index = 0; index < line.length; index += 1) {
    const char = line[index]
    if (char === '"' && line[index + 1] === '"') {
      current += '"'
      index += 1
    } else if (char === '"') {
      quoted = !quoted
    } else if (char === ',' && !quoted) {
      values.push(current.trim())
      current = ''
    } else {
      current += char
    }
  }
  values.push(current.trim())
  return values
}

const parseCourseTableText = (content: string) => {
  const trimmed = content.replace(/^\uFEFF/, '').trim()
  if (!trimmed) return []

  if (trimmed.startsWith('<?xml') || trimmed.includes('<Workbook')) {
    const documentXml = new DOMParser().parseFromString(trimmed, 'text/xml')
    const rows = Array.from(documentXml.getElementsByTagName('Row'))
    return rows.map((row) => Array.from(row.getElementsByTagName('Data')).map((cell) => cell.textContent?.trim() || ''))
  }

  return trimmed.split(/\r?\n/).map(parseCsvLine)
}

const rowsToCourses = (rows: string[][]) => {
  const [headers = [], ...dataRows] = rows
  const headerIndex = new Map(headers.map((header, index) => [header, index]))
  const read = (row: string[], label: string) => row[headerIndex.get(label) ?? -1]?.trim() || ''
  const nextStartId = Math.max(0, ...courseList.value.map((course) => course.id)) + 1

  return dataRows
    .filter((row) => row.some((cell) => cell.trim()))
    .map((row, index): CourseItem => ({
      id: nextStartId + index,
      name: read(row, '课程名称'),
      code: read(row, '课程编号'),
      department: read(row, '院系') || '未设置',
      credit: read(row, '学分'),
      hours: Number(read(row, '学时') || 0),
      semester: read(row, '学期'),
      examType: read(row, '考核方式') || '考查',
      classes: splitClasses(read(row, '教学班')),
      teacher: read(row, '授课教师'),
      prerequisite: '',
      textbook: read(row, '教材'),
      coverUrl: '',
      resources: 0,
      tasks: 0,
    }))
    .filter((course) => course.name && course.code)
}

const handleCourseImportFileChange = (uploadFile: UploadFile) => {
  if (!uploadFile.raw) return
  const reader = new FileReader()
  reader.onload = () => {
    try {
      const rows = parseCourseTableText(String(reader.result || ''))
      const importedCourses = rowsToCourses(rows)
      if (!importedCourses.length) {
        showTeacherToast?.('未识别到有效课程，请检查导入模板格式')
        return
      }
      courseList.value.unshift(...importedCourses)
      courseImportDialogVisible.value = false
      courseImportFileList.value = []
      currentPage.value = 1
      showTeacherToast?.(`已导入 ${importedCourses.length} 门课程`)
    } catch {
      showTeacherToast?.('导入失败，请使用课程批量导入模板')
    }
  }
  reader.readAsText(uploadFile.raw, 'utf-8')
}

const handleSelectionChange = (rows: CourseItem[]) => {
  selectedCourses.value = rows
}

const openDetail = (course: CourseItem) => {
  selectedCourse.value = course
  coverFileList.value = []
  patchCourseForm(editForm, {
    name: course.name,
    code: course.code,
    department: course.department,
    credit: course.credit,
    hours: course.hours,
    semester: course.semester,
    examType: course.examType,
    classes: course.classes.join('、'),
    teacher: course.teacher,
    prerequisite: course.prerequisite,
    textbook: course.textbook,
    coverUrl: course.coverUrl,
  })
  detailEditing.value = false
  detailDialogVisible.value = true
}

const openClassManager = (course: CourseItem) => {
  router.push({ name: 'teacher-course-classes', params: { courseId: course.id } })
}

const openCourseCatalog = (course: CourseItem) => {
  router.push({ name: 'teacher-course-catalog', params: { courseId: course.id }, query: { name: course.name } })
}

const openEditFromDetail = () => {
  if (!selectedCourse.value) return

  detailEditing.value = true
}

const showClassManageHint = () => {
  if (detailEditing.value) {
    showTeacherToast?.('教学班请到教学班管理中修改')
  }
}

const cancelDetailEdit = () => {
  if (selectedCourse.value) {
    openDetail(selectedCourse.value)
  }
}

const saveEdit = async () => {
  if (!selectedCourse.value) return

  try {
    const coverFile = coverFileList.value[0]?.raw
    const uploadedCover = coverFile ? (await uploadFile(coverFile)).data.fileUrl : editForm.coverUrl
    const request: UpdateClassRequest = {
      className: splitClasses(editForm.classes)[0] || '默认班级',
      semester: editForm.semester,
      courseName: editForm.name.trim(),
      courseCode: editForm.code.trim() || undefined,
      department: editForm.department || undefined,
      credit: Number(editForm.credit) || undefined,
      hours: Number(editForm.hours) || undefined,
      examType: editForm.examType || undefined,
      teacher: editForm.teacher.trim() || undefined,
      prerequisite: editForm.prerequisite.trim() || undefined,
      textbook: editForm.textbook.trim() || undefined,
      courseDescription: editForm.textbook.trim() || undefined,
      coverUrl: uploadedCover || undefined,
    }
    await updateClass(selectedCourse.value.id, request)
    detailEditing.value = false
    detailDialogVisible.value = true
    showTeacherToast?.('课程信息已保存')
    await loadCourses()
  } catch {
    showTeacherToast?.('保存失败，请重试')
  }
}

const normalizeOutlineResult = (data: Record<string, unknown>): Partial<CourseForm> => {
  const classes = data.classes

  return {
    name: String(data.courseName || data.name || ''),
    code: String(data.courseCode || data.code || ''),
    teacher: String(data.courseTeacher || data.teacher || ''),
    semester: String(data.semester || ''),
    department: String(data.department || ''),
    credit: data.credit === undefined ? '' : String(data.credit),
    hours: Number(data.hours || 48),
    examType: String(data.examType || '考查'),
    classes: Array.isArray(classes) ? classes.join('、') : String(classes || ''),
    prerequisite: String(data.prerequisite || ''),
    textbook: String(data.textbook || ''),
    coverUrl: String(data.coverUrl || ''),
  }
}

const handleCoverFileChange = (uploadFile: UploadFile) => {
  if (!uploadFile.raw) return

  if (createForm.coverUrl.startsWith('blob:')) {
    URL.revokeObjectURL(createForm.coverUrl)
  }
  createForm.coverUrl = URL.createObjectURL(uploadFile.raw)
  coverFileList.value = [uploadFile]
}

const handleDetailCoverFileChange = (uploadFile: UploadFile) => {
  if (!uploadFile.raw) return

  if (editForm.coverUrl.startsWith('blob:')) {
    URL.revokeObjectURL(editForm.coverUrl)
  }
  editForm.coverUrl = URL.createObjectURL(uploadFile.raw)
  coverFileList.value = [uploadFile]
}

const handleOutlineFileChange = async (uploadFile: UploadFile) => {
  if (!uploadFile.raw) return

  outlineImporting.value = true
  try {
    const res = await importCourseOutline(uploadFile.raw)
    patchCourseForm(createForm, normalizeOutlineResult(res.data as Record<string, unknown>))
    showTeacherToast?.('课程大纲已提交，识别结果已填充')
  } catch {
    showTeacherToast?.('课程大纲提交接口已预留，后续接入 AI 后自动填充')
  } finally {
    outlineImporting.value = false
  }
}

const saveCreate = async () => {
  const requiredFields = [
    createForm.name,
    createForm.code,
    createForm.teacher,
    createForm.semester,
    createForm.credit,
    createForm.hours,
    createForm.examType,
  ]

  if (requiredFields.some((value) => !String(value).trim())) {
    showTeacherToast?.('请先补全课程必填信息')
    return
  }

  const userJson = localStorage.getItem('user')
  const userId = userJson ? JSON.parse(userJson).id : 1

  const request: CreateClassRequest = {
    teacherId: userId,
    className: createForm.classes ? splitClasses(createForm.classes)[0] || '默认班级' : '默认班级',
    semester: createForm.semester,
    courseName: createForm.name.trim(),
    courseCode: createForm.code.trim() || undefined,
    department: createForm.department || undefined,
    credit: Number(createForm.credit) || undefined,
    hours: Number(createForm.hours) || undefined,
    examType: createForm.examType || undefined,
    teacher: createForm.teacher.trim() || undefined,
    prerequisite: createForm.prerequisite.trim() || undefined,
    textbook: createForm.textbook.trim() || undefined,
    courseDescription: createForm.textbook.trim() || undefined,
  }

  try {
    const coverFile = coverFileList.value[0]?.raw
    if (coverFile) {
      request.coverUrl = (await uploadFile(coverFile)).data.fileUrl
    } else if (createForm.coverUrl && !createForm.coverUrl.startsWith('blob:')) {
      request.coverUrl = createForm.coverUrl
    }
    await createClass(request)
    createDialogVisible.value = false
    currentPage.value = 1
    showTeacherToast?.('课程已新增')
    await loadCourses()
  } catch {
    showTeacherToast?.('创建课程失败，请重试')
  }
}

const handleDelete = async (course: CourseItem) => {
  try {
    await deleteClass(course.id)
    selectedCourses.value = selectedCourses.value.filter((item) => item.id !== course.id)
    showTeacherToast?.(`${course.name}已删除`)
    await loadCourses()
  } catch {
    showTeacherToast?.('删除失败，请重试')
  }
}

const handleBatchDelete = async () => {
  if (!selectedCourses.value.length) return

  const coursesToDelete = [...selectedCourses.value]
  batchDeleting.value = true
  try {
    const results = await Promise.allSettled(
      coursesToDelete.map((course) => deleteClass(course.id))
    )
    const successCount = results.filter((result) => result.status === 'fulfilled').length
    const failedCount = coursesToDelete.length - successCount
    selectedCourses.value = []
    await loadCourses()
    showTeacherToast?.(
      failedCount
        ? `已删除 ${successCount} 门，${failedCount} 门删除失败`
        : `已批量删除 ${successCount} 门课程`
    )
  } finally {
    batchDeleting.value = false
  }
}
</script>

<template>
  <div class="course-page">
    <h1 class="page-title">课程管理</h1>

    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="课程信息">
          <el-input
            v-model="searchKeyword"
            class="course-search"
            placeholder="搜索课程名称 / 课程编号 / 教师"
            :prefix-icon="Search"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="院系">
          <el-select v-model="selectedDepartment" class="course-filter">
            <el-option v-for="option in departmentOptions" :key="option" :label="option" :value="option" />
          </el-select>
        </el-form-item>
        <el-form-item label="学期">
          <el-select v-model="selectedSemester" class="course-filter">
            <el-option v-for="option in semesterOptions" :key="option" :label="option" :value="option" />
          </el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="table-toolbar">
        <el-button type="primary" :icon="Plus" @click="openCreateDialog">新增课程</el-button>
        <el-button :icon="Upload" @click="openCourseImportDialog">批量导入</el-button>
        <el-button :icon="Download" @click="exportCourses">导出</el-button>
        <el-button
          plain
          type="danger"
          :icon="Delete"
          :disabled="!selectedCourses.length || batchDeleting"
          :loading="batchDeleting"
          @click="confirmDanger(
            `确认删除选中的 ${selectedCourses.length} 门课程吗？删除后无法恢复。`,
            handleBatchDelete,
            '批量删除课程',
          )"
        >
          批量删除{{ selectedCourses.length ? ` (${selectedCourses.length})` : '' }}
        </el-button>
      </div>

      <el-table
        v-loading="loading"
        class="course-table"
        :data="pagedCourses"
        row-key="id"
        empty-text="暂无课程数据"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="54" align="center" />
        <el-table-column prop="name" label="课程名称" min-width="220" />
        <el-table-column prop="code" label="课程编号" min-width="150" />
        <el-table-column prop="department" label="院系" min-width="180" />
        <el-table-column prop="credit" label="学分" min-width="90" align="center" />
        <el-table-column prop="hours" label="学时" min-width="90" align="center" />
        <el-table-column prop="semester" label="学期" min-width="120" align="center" />
        <el-table-column prop="examType" label="考核方式" min-width="110" align="center" />
        <el-table-column label="教学班" min-width="220">
          <template #default="{ row }">
            {{ row.classes.join('、') }}
          </template>
        </el-table-column>
        <el-table-column prop="teacher" label="授课教师" min-width="120" align="center" />
        <el-table-column label="操作" min-width="320" align="center" fixed="right">
          <template #default="{ row }">
            <div class="table-actions course-row-actions">
              <el-button plain type="primary" size="small" @click="openDetail(row)">详情</el-button>
              <el-button plain type="primary" size="small" @click="openClassManager(row)">教学班管理</el-button>
              <el-button plain type="primary" size="small" @click="openCourseCatalog(row)">课程目录</el-button>
              <el-button
                plain
                type="danger"
                size="small"
                @click="confirmDanger(
                  `确认删除课程“${row.name}”吗？删除后无法恢复。`,
                  () => handleDelete(row),
                  '删除课程',
                )"
              >
                删除
              </el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="course-pagination">
        <span class="total-text">共 {{ filteredCourses.length }} 条</span>
        <el-config-provider :locale="zhCn">
          <el-pagination
            v-model:current-page="currentPage"
            v-model:page-size="pageSize"
            background
            layout="sizes, prev, pager, next, jumper"
            :total="filteredCourses.length"
            :page-sizes="[5, 10, 20, 50]"
          />
        </el-config-provider>
      </div>
    </el-card>

    <el-dialog
      v-model="detailDialogVisible"
      :title="detailEditing ? '编辑课程' : '课程详情'"
      width="960px"
      class="course-form-dialog"
    >
      <el-form v-if="selectedCourse" class="create-course-form detail-course-form" :model="editForm" label-width="96px">
        <el-form-item label="课程名称" required>
          <el-input v-model="editForm.name" :disabled="!detailEditing" placeholder="请输入课程名称" />
        </el-form-item>
        <el-form-item label="课程编号" required>
          <el-input v-model="editForm.code" :disabled="!detailEditing" placeholder="请输入课程编号" />
        </el-form-item>
        <el-form-item label="课程教师" required>
          <el-input v-model="editForm.teacher" :disabled="!detailEditing" placeholder="请输入授课教师" />
        </el-form-item>
        <div class="form-inline-row">
          <el-form-item label="选择学期" required>
            <el-select v-model="editForm.semester" class="semester-select" :disabled="!detailEditing" placeholder="请选择学期">
              <el-option v-for="option in semesterOptions.slice(1)" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
          <el-form-item label="开课院系">
            <el-select v-model="editForm.department" class="compact-select" :disabled="!detailEditing" clearable placeholder="可选">
              <el-option v-for="option in courseDepartmentOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
        </div>
        <div class="form-inline-row">
          <el-form-item label="学分" required>
            <el-input v-model="editForm.credit" class="compact-input" :disabled="!detailEditing" placeholder="例如 2.5" />
          </el-form-item>
          <el-form-item label="学时" required>
            <el-input v-model.number="editForm.hours" class="compact-input" :disabled="!detailEditing" placeholder="例如 48" />
          </el-form-item>
        </div>
        <div class="form-inline-row detail-info-row">
          <el-form-item label="考核方式" required>
            <el-select v-model="editForm.examType" class="compact-select" :disabled="!detailEditing" placeholder="请选择考核方式">
              <el-option v-for="option in examTypeOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
          <el-form-item label="教材">
            <el-input v-model="editForm.textbook" class="detail-wide-input" :disabled="!detailEditing" placeholder="未设置" />
          </el-form-item>
        </div>
        <el-form-item label="教学班">
          <el-input
            v-model="editForm.classes"
            class="locked-class-input"
            :disabled="!detailEditing"
            :readonly="detailEditing"
            placeholder="请到教学班管理中修改"
            @click="showClassManageHint"
            @focus="showClassManageHint"
          />
        </el-form-item>
        <el-form-item label="课程封面">
          <div class="cover-field">
            <div class="cover-preview">
              <img v-if="editForm.coverUrl" :src="editForm.coverUrl" alt="课程封面" />
              <div v-else class="cover-placeholder" aria-hidden="true">
                <span class="cover-ruler"></span>
                <span class="cover-book"></span>
                <span class="cover-pencil"></span>
                <span class="cover-glasses"></span>
              </div>
            </div>
            <div class="cover-side">
              <el-upload
                v-if="detailEditing"
                v-model:file-list="coverFileList"
                :auto-upload="false"
                :limit="1"
                :on-change="handleDetailCoverFileChange"
                accept=".jpg,.jpeg,.png,.gif"
              >
                <el-button link type="primary" :icon="Upload">修改封面</el-button>
              </el-upload>
              <p>支持 jpg/jpeg/gif/png 格式，建议单张图片不超过 4M</p>
              <p>课程封面图最佳尺寸：800*480</p>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-actions create-dialog-actions">
          <template v-if="detailEditing">
            <el-button @click="cancelDetailEdit">取消</el-button>
            <el-button type="primary" @click="saveEdit">保存</el-button>
          </template>
          <template v-else>
            <el-button type="primary" @click="openEditFromDetail">编辑</el-button>
            <el-button @click="detailDialogVisible = false">关闭</el-button>
          </template>
        </div>
      </template>
    </el-dialog>
    <el-dialog v-model="courseImportDialogVisible" title="批量导入课程" width="680px" class="course-form-dialog">
      <div class="course-import-panel">
        <div class="import-panel-heading">
          <div>
            <strong>使用课程导入模板</strong>
            <p>导入字段与课程管理列表一致，并在最后一列补充教材。请保留表头后再填写课程数据。</p>
          </div>
          <el-button :icon="Download" @click="downloadImportTemplate">下载导入模板</el-button>
        </div>
        <el-upload
          v-model:file-list="courseImportFileList"
          drag
          :auto-upload="false"
          :limit="1"
          :on-change="handleCourseImportFileChange"
          accept=".xls,.xml,.csv"
        >
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div class="el-upload__text">拖拽 Excel 文件到此处，或点击选择文件</div>
          <template #tip>
            <div class="el-upload__tip">支持 xls/xml/csv，字段需与导入模板保持一致。</div>
          </template>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="courseImportDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="createDialogVisible" title="新建课程" width="960px" class="course-form-dialog">
      <el-form class="create-course-form" :model="createForm" label-width="96px">
        <el-form-item label="课程名称" required>
          <el-input v-model="createForm.name" placeholder="请输入课程名称" />
        </el-form-item>
        <el-form-item label="课程编号" required>
          <el-input v-model="createForm.code" placeholder="请输入课程编号" />
        </el-form-item>
        <el-form-item label="课程教师" required>
          <el-input v-model="createForm.teacher" disabled placeholder="当前登录教师" />
        </el-form-item>
        <div class="form-inline-row">
          <el-form-item label="选择学期" required>
            <el-select v-model="createForm.semester" class="semester-select" placeholder="请选择学期">
              <el-option v-for="option in semesterOptions.slice(1)" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
          <el-form-item label="开课院系">
            <el-select v-model="createForm.department" class="compact-select" clearable placeholder="可选">
              <el-option v-for="option in courseDepartmentOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
        </div>
        <div class="form-inline-row">
          <el-form-item label="学分" required>
            <el-input v-model="createForm.credit" class="compact-input" placeholder="例如 2.5" />
          </el-form-item>
          <el-form-item label="学时" required>
            <el-input v-model.number="createForm.hours" class="compact-input" placeholder="例如 48" />
          </el-form-item>
          <el-form-item label="考核方式" required>
            <el-select v-model="createForm.examType" class="compact-select" placeholder="请选择考核方式">
              <el-option v-for="option in examTypeOptions" :key="option" :label="option" :value="option" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="课程封面">
          <div class="cover-field">
            <div class="cover-preview">
              <img v-if="createForm.coverUrl" :src="createForm.coverUrl" alt="课程封面" />
              <div v-else class="cover-placeholder" aria-hidden="true">
                <span class="cover-ruler"></span>
                <span class="cover-book"></span>
                <span class="cover-pencil"></span>
                <span class="cover-glasses"></span>
              </div>
            </div>
            <div class="cover-side">
              <el-upload
                v-model:file-list="coverFileList"
                :auto-upload="false"
                :limit="1"
                :on-change="handleCoverFileChange"
                accept=".jpg,.jpeg,.png,.gif"
              >
                <el-button link type="primary" :icon="Upload">修改封面</el-button>
              </el-upload>
              <p>支持 jpg/jpeg/gif/png 格式，建议单张图片不超过 4M</p>
              <p>课程封面图最佳尺寸：800*480</p>
            </div>
          </div>
        </el-form-item>
        <el-form-item label=" ">
          <div class="outline-import-panel">
            <div>
              <strong>从课程大纲导入</strong>
              <p>上传大纲文件后，后续 AI 接口可自动识别并回填课程信息。</p>
            </div>
            <el-upload
              v-model:file-list="outlineFileList"
              :auto-upload="false"
              :limit="1"
              :on-change="handleOutlineFileChange"
              accept=".doc,.docx,.pdf,.txt,.md"
            >
              <el-button :icon="Upload" :loading="outlineImporting">提交文件</el-button>
            </el-upload>
          </div>
        </el-form-item>

      </el-form>
      <template #footer>
        <div class="dialog-actions create-dialog-actions">
          <el-button @click="createDialogVisible = false">取消</el-button>
          <el-button type="primary" @click="saveCreate">完成</el-button>
        </div>
      </template>
    </el-dialog>




  </div>
</template>

<style scoped>
.course-page {
  min-height: calc(100vh - 56px);
  padding: 24px 28px 28px;
  background: #f2f6fb;
  box-sizing: border-box;
  color: #14213d;
}

.page-title {
  margin: 0 0 20px;
  color: #14213d;
  font-size: 24px;
  font-weight: 700;
  line-height: 1.2;
  letter-spacing: 0;
}

.filter-card,
.table-card {
  border: 1px solid #e9eef6;
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.filter-card {
  margin-bottom: 22px;
}

.filter-card :deep(.el-card__body) {
  padding: 26px 28px;
}

.filter-form {
  display: grid;
  grid-template-columns: minmax(260px, 1.2fr) minmax(200px, 0.9fr) minmax(220px, 0.9fr) auto;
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

.course-search,
.course-filter {
  width: 100%;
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
.dialog-actions :deep(.el-button--primary),
.course-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
  --el-button-bg-color: #2fb8aa;
  --el-button-border-color: #2fb8aa;
  --el-button-hover-bg-color: #26a79a;
  --el-button-hover-border-color: #26a79a;
  background-color: #2fb8aa;
  border-color: #2fb8aa;
}

.table-card {
  overflow: hidden;
}

.table-card :deep(.el-card__body) {
  padding: 0;
  overflow-x: auto;
}

.table-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 16px;
  padding: 22px 24px;
  border-bottom: 1px solid #edf1f7;
}

.table-toolbar :deep(.el-button) {
  padding: 0 20px;
}

.course-table {
  width: 100%;
  min-width: 1280px;
}

.course-table :deep(.el-table__header th) {
  height: 56px;
  color: #14213d;
  background: #fbfcff;
  font-size: 15px;
  font-weight: 700;
}

.course-table :deep(.el-table__row) {
  height: 64px;
}

.course-table :deep(.el-table__cell) {
  color: #14213d;
  border-color: #edf1f7;
}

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

.course-pagination {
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

.course-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: #2fb8aa;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.course-pagination :deep(.el-select__wrapper),
.course-pagination :deep(.el-input__wrapper) {
  height: 36px;
  min-height: 36px;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.create-course-form {
  padding: 12px 34px 0 8px;
}

.create-course-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.form-inline-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 18px 28px;
}

.form-inline-row:nth-of-type(2) {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.detail-info-row,
.detail-course-form .form-inline-row:nth-of-type(2) {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.detail-wide-input {
  width: 100%;
}

.locked-class-input :deep(.el-input__wrapper) {
  cursor: pointer;
}

.locked-class-input :deep(.el-input__inner) {
  cursor: pointer;
}

.form-inline-row :deep(.el-form-item) {
  min-width: 0;
}

.create-course-form :deep(.el-form-item__label) {
  color: #334155;
  font-size: 15px;
  font-weight: 700;
}

.create-course-form :deep(.el-input__wrapper),
.create-course-form :deep(.el-select__wrapper) {
  min-height: 46px;
  border-radius: 4px;
  box-shadow: 0 0 0 1px #dfe6ef inset;
}

.create-course-form :deep(.el-input__wrapper.is-focus),
.create-course-form :deep(.el-select__wrapper.is-focused) {
  box-shadow: 0 0 0 1px #8fc5ef inset;
}

.detail-course-form :deep(.is-disabled .el-input__wrapper),
.detail-course-form :deep(.el-select.is-disabled .el-select__wrapper) {
  background: #f8fafc;
  box-shadow: 0 0 0 1px #e6edf3 inset;
}

.detail-course-form :deep(.is-disabled .el-input__inner),
.detail-course-form :deep(.el-select.is-disabled .el-select__placeholder) {
  color: #334155;
  -webkit-text-fill-color: #334155;
}


.semester-select {
  width: 360px;
  max-width: 100%;
}

.compact-input,
.compact-select,
.compact-input-number {
  width: 240px;
  max-width: 100%;
}

.cover-field {
  display: flex;
  align-items: center;
  gap: 28px;
}

.cover-preview {
  width: 220px;
  height: 132px;
  flex: 0 0 220px;
  overflow: hidden;
  border-radius: 2px;
  background: #2f72df;
}

.cover-preview img {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: cover;
}

.cover-placeholder {
  position: relative;
  width: 100%;
  height: 100%;
  background: linear-gradient(135deg, #2569d6 0%, #3d8af0 100%);
  overflow: hidden;
}

.cover-placeholder span {
  position: absolute;
  display: block;
}

.cover-book {
  right: 34px;
  top: 32px;
  width: 78px;
  height: 78px;
  border-radius: 8px 14px 10px 8px;
  background: #bfe5ff;
  box-shadow: -42px 8px 0 #9ad1ff;
  transform: rotate(-16deg);
}

.cover-book::before,
.cover-book::after {
  content: "";
  position: absolute;
  left: 18px;
  right: 14px;
  height: 4px;
  border-radius: 999px;
  background: rgba(39, 95, 162, 0.3);
}

.cover-book::before {
  top: 24px;
}

.cover-book::after {
  top: 40px;
}

.cover-pencil {
  left: 106px;
  top: 30px;
  width: 96px;
  height: 8px;
  border-radius: 999px;
  background: #ffd84d;
  box-shadow: 78px 0 0 -2px #ef7777;
  transform: rotate(-22deg);
}

.cover-ruler {
  left: 42px;
  top: 58px;
  width: 54px;
  height: 54px;
  border-left: 12px solid #91c9ff;
  border-bottom: 12px solid #91c9ff;
  transform: rotate(42deg);
}

.cover-glasses {
  right: 54px;
  bottom: 28px;
  width: 34px;
  height: 34px;
  border: 6px solid #e7c23d;
  border-radius: 50%;
  box-shadow: 34px -6px 0 -6px #2f72df, 44px -6px 0 0 #e7c23d;
  transform: rotate(-18deg);
}

.cover-side {
  min-width: 0;
  color: #9aa5b5;
  font-size: 13px;
  line-height: 1.7;
}

.cover-side :deep(.el-button) {
  margin-bottom: 8px;
  padding: 0;
  font-weight: 700;
}

.cover-side p {
  margin: 0;
}

.course-import-panel {
  padding: 2px 0 4px;
}

.import-panel-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.course-import-panel strong {
  display: block;
  margin-bottom: 8px;
  color: #14213d;
  font-size: 16px;
}

.course-import-panel p {
  margin: 0;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}

.course-import-panel :deep(.el-upload-dragger) {
  border-radius: 8px;
  background: #f8fbff;
}

.upload-icon {
  margin-bottom: 8px;
  color: #2fb8aa;
  font-size: 32px;
}
.outline-import-panel {
  width: 100%;
  min-height: 66px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 10px 18px;
  border: 1px solid #dbeafe;
  border-radius: 8px;
  background: #f8fbff;
  box-sizing: border-box;
}

.outline-import-panel strong {
  display: block;
  margin-bottom: 4px;
  color: #14213d;
  font-size: 15px;
}

.outline-import-panel p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.5;
}

.create-dialog-actions {
  padding: 4px 20px 0;
}

.course-row-actions {
  min-width: 220px;
}

.edit-form {
  padding: 4px 8px 0 0;
}

.form-select {
  width: 100%;
}

@media (max-width: 1280px) {
  .filter-form {
    grid-template-columns: repeat(2, minmax(220px, 1fr));
  }

  .filter-actions {
    justify-content: flex-start;
  }
}

@media (max-width: 760px) {
  .course-page {
    padding: 18px;
  }

  .filter-form {
    grid-template-columns: 1fr;
  }

  .table-toolbar,
  .course-pagination {
    align-items: flex-start;
    flex-direction: column;
  }

  .table-toolbar {
    padding: 18px;
  }

  .table-toolbar :deep(.el-button),
  .filter-actions :deep(.el-button) {
    width: 100%;
    justify-content: center;
  }

  .filter-actions {
    width: 100%;
    flex-direction: column;
  }

  .course-pagination :deep(.el-pagination) {
    justify-content: flex-start;
  }


  .dialog-actions {
    flex-direction: column;
  }

  .dialog-actions :deep(.el-button) {
    width: 100%;
    margin-left: 0;
  }

  :global(.course-detail-dialog),
  :global(.course-form-dialog) {
    width: calc(100vw - 32px);
  }

  .create-course-form {
    padding: 16px 0 0;
  }

  .create-course-form :deep(.el-form-item) {
    display: block;
  }

  .create-course-form :deep(.el-form-item__label) {
    justify-content: flex-start;
    width: auto !important;
    margin-bottom: 8px;
  }

  .create-course-form :deep(.el-form-item__content) {
    margin-left: 0 !important;
  }

  .form-inline-row,
  .form-inline-row:nth-of-type(2) {
    grid-template-columns: 1fr;
    gap: 0;
  }


  .cover-field,
  .course-import-panel {
  padding: 2px 0 4px;
}

.import-panel-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.course-import-panel strong {
  display: block;
  margin-bottom: 8px;
  color: #14213d;
  font-size: 16px;
}

.course-import-panel p {
  margin: 0;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}

.course-import-panel :deep(.el-upload-dragger) {
  border-radius: 8px;
  background: #f8fbff;
}

.upload-icon {
  margin-bottom: 8px;
  color: #2fb8aa;
  font-size: 32px;
}
.outline-import-panel {
    align-items: flex-start;
    flex-direction: column;
  }

  .cover-preview {
    width: 100%;
    max-width: 220px;
  }
}
</style>
