<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import type { UploadFile, UploadUserFile } from 'element-plus'
import {
  downloadTeacherStudentImportTemplate,
  exportTeacherStudents,
  getTeachingRoster,
  importTeacherStudents,
  searchAllStudents,
  updateTeacherStudent,
} from '../../api/teacherStudents'
import type { TeacherStudent } from '../../api/teacherStudents'
import { getTeacherStudentStats, type StudentGradeStat } from '../../api/teacherGrades'
import { teaching, scopedClasses, refreshTeaching } from '../../stores/teaching'
import { confirmDanger } from '../../utils/confirm'
import { joinFoundationStudent, removeClassStudent } from '../../api/classes'
import { buildStudentDetailPanels, buildTeacherStudentGradeRoute, type StudentDetailRouteMode } from '../../utils/teacherStudentDetail'
import {
  Delete,
  Download,
  Plus,
  Refresh,
  Search,
  Upload,
} from '@element-plus/icons-vue'

type StudentItem = TeacherStudent

const router = useRouter()

const studentList = ref<StudentItem[]>([])
const selectedStudentStat = ref<StudentGradeStat>()
const enrollmentKey = (student: StudentItem) => `${student.classId}-${student.id}`
const classLabel = (id?: number) => {
  const cls = teaching.classes.find(item => item.id === id)
  return cls ? `${cls.className} · ${cls.semester}` : '未关联教学班'
}
const searchKeyword = ref('')
const selectedMajor = ref('全部')
const currentPage = ref(1)
const pageSize = ref(10)
const isLoading = ref(false)
const detailDialogVisible = ref(false)
const editDialogVisible = ref(false)
const addDialogVisible = ref(false)
const selectedStudent = ref<StudentItem | null>(null)
const selectedStudents = ref<StudentItem[]>([])
const studentImportDialogVisible = ref(false)
const studentImportFileList = ref<UploadUserFile[]>([])

const editForm = reactive({
  name: '',
  studentNo: '',
  email: '',
  school: '',
  college: '',
  className: '',
  major: '',
})

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')

const importClassId = ref<number | undefined>()
let queryVersion = 0
const studentsScope = () => ({
  classId: teaching.classId ?? undefined,
  semester: teaching.semester || undefined,
  keyword: searchKeyword.value.trim() || undefined,
  major: selectedMajor.value === '全部' ? undefined : selectedMajor.value,
})

const majorOptions = computed(() => [
  '全部',
  ...Array.from(new Set(studentList.value.map((student) => student.major).filter(Boolean))),
])

const selectedStudentDetailPanels = computed(() => selectedStudent.value && selectedStudentStat.value
  ? buildStudentDetailPanels(selectedStudent.value, selectedStudentStat.value)
  : { overview: [], reminders: [] })

async function fetchStudents() {
  const version = ++queryVersion
  isLoading.value = true
  try {
    const records = await getTeachingRoster({ classId: teaching.classId ?? undefined, semester: teaching.semester || undefined })
    if (version !== queryVersion) return
    const visible = new Set(scopedClasses.value.map(item => item.id))
    studentList.value = records.filter(student => student.classId && visible.has(student.classId))
    const maxPage = Math.max(1, Math.ceil(filteredStudents.value.length / pageSize.value))
    if (currentPage.value > maxPage) {
      currentPage.value = maxPage
    }
  } catch {
    if (version === queryVersion) {
      studentList.value = []
      showTeacherToast?.('学生名单加载失败，请重试')
    }
  } finally {
    if (version === queryVersion) isLoading.value = false
  }
}

async function refreshRoster() {
  await refreshTeaching().catch(() => showTeacherToast?.('教学班人数刷新失败，请重新加载'))
  await fetchStudents()
}

const filteredStudents = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return studentList.value.filter((student) => {
    const matchesKeyword = !keyword || [student.name, student.studentNo, student.email]
      .some((value) => value?.toLowerCase().includes(keyword))
    const matchesMajor = selectedMajor.value === '全部' || student.major === selectedMajor.value

    return matchesKeyword && matchesMajor
  })
})

const pagedStudents = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredStudents.value.slice(start, start + pageSize.value)
})

watch([searchKeyword, selectedMajor], () => {
  currentPage.value = 1
})

watch(filteredStudents, (students) => {
  const maxPage = Math.max(1, Math.ceil(students.length / pageSize.value))
  if (currentPage.value > maxPage) {
    currentPage.value = maxPage
  }
})

const handleSearch = async () => {
  currentPage.value = 1
  await fetchStudents()
}

const handleReset = async () => {
  searchKeyword.value = ''
  selectedMajor.value = '全部'
  currentPage.value = 1
  await fetchStudents()
}

const goStudentGradeRoute = (mode: StudentDetailRouteMode) => {
  if (!selectedStudent.value) return
  detailDialogVisible.value = false
  void router.push(buildTeacherStudentGradeRoute(selectedStudent.value, mode))
}

// ── 从学生库添加（替换原来的"新增学生"） ──
const allStudents = ref<TeacherStudent[]>([])
const addClassOptions = computed(() => teaching.classes.filter(item => item.status !== 'ARCHIVED'))
const addSelectedClassId = ref<number | null>(null)
const addSelectedStudents = ref<TeacherStudent[]>([])
const addStudentSearchKeyword = ref('')
const addStudentLoading = ref(false)
const addStudentSubmitting = ref(false)

const filteredAddStudents = computed(() => {
  const keyword = addStudentSearchKeyword.value.trim().toLowerCase()
  if (!keyword) return allStudents.value
  return allStudents.value.filter((s) =>
    [s.name, s.studentNo, s.email, s.school, s.college, s.major].some((v) => v?.toLowerCase().includes(keyword))
  )
})

const openAddDialog = async () => {
  addSelectedStudents.value = []
  addStudentSearchKeyword.value = ''
  addSelectedClassId.value = addClassOptions.value.some(item => item.id === teaching.classId) ? teaching.classId : null
  addStudentLoading.value = true
  try {
    const studentsRes = await searchAllStudents()
    allStudents.value = studentsRes.data || []
    addDialogVisible.value = true
  } catch {
    allStudents.value = []
    showTeacherToast?.('加载学生数据失败，请确认后端已启动')
  } finally {
    addStudentLoading.value = false
  }
}

const submitAddStudentsToClass = async () => {
  if (addStudentSubmitting.value) return
  const targetId = addSelectedClassId.value
  if (!targetId) {
    showTeacherToast?.('请选择目标班级')
    return
  }
  if (!addSelectedStudents.value.length) {
    showTeacherToast?.('请选择要加入的学生')
    return
  }
  addStudentSubmitting.value = true
  let successCount = 0
  for (const student of addSelectedStudents.value) {
    try {
      await joinFoundationStudent(targetId, student.foundationStudentId ?? student.id)
      successCount++
    } catch {
      // 单个失败不影响其他
    }
  }
  addStudentSubmitting.value = false
  addDialogVisible.value = false
  showTeacherToast?.(`已加入 ${successCount} 名学生，失败 ${addSelectedStudents.value.length - successCount} 名`)
  if (successCount > 0) await refreshRoster()
}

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


const exportStudents = async () => {
  const response = await exportTeacherStudents(studentsScope())
  downloadBlobResponse(response, 'students.csv')
  showTeacherToast?.('学生列表导出已开始下载')
}

const downloadStudentImportTemplate = async () => {
  const response = await downloadTeacherStudentImportTemplate()
  downloadBlobResponse(response, 'student-import-template.csv')
}

const openStudentImportDialog = () => {
  importClassId.value = addClassOptions.value.some(item => item.id === teaching.classId) ? teaching.classId ?? undefined : undefined
  studentImportFileList.value = []
  studentImportDialogVisible.value = true
}

const importCredentials = ref<Array<{ studentNo: string; initialPassword: string }>>([])
const credentialsVisible = ref(false)
const handleStudentImportFileChange = async (uploadFile: UploadFile) => {
  if (!uploadFile.raw) return
  try {
    const res = await importTeacherStudents(uploadFile.raw, importClassId.value)
    importCredentials.value = res.data.initialPasswords ?? []
    credentialsVisible.value = importCredentials.value.length > 0
    studentImportDialogVisible.value = false
    studentImportFileList.value = []
    currentPage.value = 1
    await refreshRoster()
    const errors = res.data.errors?.length ? `，跳过 ${res.data.skippedCount} 条：${res.data.errors.slice(0, 3).join('；')}` : ''
    showTeacherToast?.(`已导入 ${res.data.successCount} 名学生${errors}`)
  } catch {
    studentImportFileList.value = []
  }
}
const handleSelectionChange = (rows: StudentItem[]) => {
  selectedStudents.value = rows
}

const openDetail = async (student: StudentItem) => {
  if (!student.classId) return
  selectedStudent.value = student
  selectedStudentStat.value = undefined
  detailDialogVisible.value = true
  try {
    const response = await getTeacherStudentStats(student.classId)
    if (selectedStudent.value && enrollmentKey(selectedStudent.value) === enrollmentKey(student)) {
      selectedStudentStat.value = response.data.find(item => item.id === student.id && item.classId === student.classId)
    }
  } catch {
    showTeacherToast?.('该班学习统计加载失败，请稍后重试')
  }
}

const openEdit = (student: StudentItem) => {
  selectedStudent.value = student
  Object.assign(editForm, {
    name: student.name,
    studentNo: student.studentNo,
    email: student.email,
    school: student.school,
    college: student.college,
    className: classLabel(student.classId),
    major: student.major,
  })
  editDialogVisible.value = true
}

const saveEdit = async () => {
  if (selectedStudent.value) {
    await updateTeacherStudent(selectedStudent.value.id, {
      name: editForm.name,
      email: editForm.email,
      school: editForm.school,
      college: editForm.college,
      major: editForm.major,
    })
    await fetchStudents()
  }
  editDialogVisible.value = false
  showTeacherToast?.('学生信息已保存')
}

const handleDelete = async (student: StudentItem) => {
  if (!student.classId) return
  await removeClassStudent(student.classId, student.id)
  await refreshRoster()
  showTeacherToast?.('已移出该教学班')
}

const handleBatchDelete = async () => {
  if (!selectedStudents.value.length) return

  const rows = selectedStudents.value.filter(row => row.classId)
  const results = await Promise.allSettled(rows.map(row => removeClassStudent(row.classId!, row.id)))
  const done = results.filter(result => result.status === 'fulfilled').length
  selectedStudents.value = []
  await refreshRoster()
  showTeacherToast?.(`已移出 ${done} 条选课记录，失败 ${rows.length - done} 条`)
}

onMounted(fetchStudents)
</script>

<template>
  <div class="student-page">
    <h1 class="page-title">学生管理</h1>

    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="学生信息">
          <el-input
            v-model="searchKeyword"
            class="student-search"
            placeholder="搜索姓名 / 学号 / 邮箱"
            :prefix-icon="Search"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <el-form-item label="专业">
          <el-select v-model="selectedMajor" class="student-filter">
            <el-option v-for="option in majorOptions" :key="option" :label="option" :value="option" />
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
        <el-button type="primary" :icon="Plus" @click="openAddDialog">新增学生</el-button>
        <el-button :icon="Upload" @click="openStudentImportDialog">批量导入</el-button>
        <el-button :icon="Download" @click="exportStudents">导出</el-button>
        <el-button
          plain
          type="danger"
          :icon="Delete"
          :disabled="!selectedStudents.length"
          @click="confirmDanger(
            `确认从对应教学班移除选中的 ${selectedStudents.length} 条选课记录吗？`,
            handleBatchDelete,
            '批量移除学生',
          )"
        >
          批量移出{{ selectedStudents.length ? ` (${selectedStudents.length})` : '' }}
        </el-button>
      </div>

        <el-table
        class="student-table"
        :data="pagedStudents"
        v-loading="isLoading"
        :row-key="enrollmentKey"
        empty-text="暂无学生数据"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="54" align="center" />
        <el-table-column prop="name" label="姓名" min-width="120" />
        <el-table-column prop="studentNo" label="学号" min-width="140" />
        <el-table-column label="教学班 · 学期" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">{{ classLabel(row.classId) }}</template>
        </el-table-column>
        <el-table-column prop="major" label="专业" min-width="125" show-overflow-tooltip />
        <el-table-column prop="email" label="邮箱" min-width="155" show-overflow-tooltip />
        <el-table-column label="操作" min-width="190" align="center" fixed="right">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button plain type="primary" size="small" @click="openDetail(row)">详情</el-button>
              <el-button plain type="primary" size="small" @click="openEdit(row)">编辑</el-button>
              <el-button plain type="danger" size="small" @click="confirmDanger(
                `确认将学生“${row.name}”移出“${classLabel(row.classId)}”吗？`,
                () => handleDelete(row),
                '移除学生',
              )">移出</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="student-pagination">
        <span class="total-text">{{ new Set(filteredStudents.map(row => row.id)).size }} 名学生 · {{ filteredStudents.length }} 条选课记录</span>
        <el-config-provider :locale="zhCn">
          <el-pagination
            v-model:current-page="currentPage"
            v-model:page-size="pageSize"
            background
            layout="sizes, prev, pager, next, jumper"
            :total="filteredStudents.length"
            :page-sizes="[5, 10, 20, 50]"
          />
        </el-config-provider>
      </div>
    </el-card>

    <el-dialog v-model="credentialsVisible" title="新账号初始密码" width="580px"
      :close-on-click-modal="false" :close-on-press-escape="false" destroy-on-close @closed="importCredentials = []">
      <p>初始密码仅显示一次，请单独发给学生本人并提醒登录后改密。</p>
      <el-table :data="importCredentials" max-height="360">
        <el-table-column prop="studentNo" label="学号" width="175" />
        <el-table-column prop="initialPassword" label="初始密码" />
      </el-table>
      <template #footer><el-button type="primary" @click="credentialsVisible = false">已妥善保存，关闭</el-button></template>
    </el-dialog>
    <el-dialog v-model="studentImportDialogVisible" title="批量导入学生" width="680px" class="student-detail-dialog">
      <div class="excel-import-panel">
        <div class="import-panel-heading">
            <p>请按 CSV 模板填写，保留表头。</p>
          <el-button :icon="Download" @click="downloadStudentImportTemplate">下载导入模板</el-button>
        </div>
        <el-select v-model="importClassId" filterable clearable placeholder="选择教学班，留空则按 CSV 班名匹配">
          <el-option v-for="item in addClassOptions" :key="item.id" :value="item.id" :label="classLabel(item.id)" />
        </el-select>
        <el-upload
          v-model:file-list="studentImportFileList"
          drag
          :auto-upload="false"
          :limit="1"
          :on-change="handleStudentImportFileChange"
          accept=".csv"
        >
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div class="el-upload__text">拖放或点击选择 CSV 文件，选定后立即导入</div>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="studentImportDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="detailDialogVisible" title="学生详情" width="680px" class="student-detail-dialog">
      <div v-if="selectedStudent" class="detail-dialog-content">
        <section class="detail-section detail-section-main">
          <h3>基础信息</h3>
          <div class="detail-info-grid">
            <p><span>姓名</span>{{ selectedStudent.name }}</p>
            <p><span>学号</span>{{ selectedStudent.studentNo }}</p>
            <p><span>邮箱</span>{{ selectedStudent.email }}</p>
            <p><span>学校</span>{{ selectedStudent.school }}</p>
            <p><span>学院</span>{{ selectedStudent.college }}</p>
            <p><span>专业</span>{{ selectedStudent.major }}</p>
            <p><span>教学班</span>{{ classLabel(selectedStudent.classId) }}</p>
          </div>
        </section>
        <section class="detail-section">
          <h3>学习概况</h3>
          <p v-if="!selectedStudentStat">暂无该班学习统计</p>
          <p v-for="item in selectedStudentDetailPanels.overview" :key="item.label">
            <span>{{ item.label }}</span>{{ item.value }}
          </p>
        </section>
        <section class="detail-section">
          <h3>当前提醒</h3>
          <p v-for="reminder in selectedStudentDetailPanels.reminders" :key="reminder">{{ reminder }}</p>
        </section>
      </div>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="goStudentGradeRoute('record')">查看学习记录</el-button>
          <el-button type="primary" @click="goStudentGradeRoute('analysis')">去成绩分析</el-button>
          <el-button @click="detailDialogVisible = false">关闭</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="editDialogVisible" title="编辑学生" width="520px">
      <el-form class="edit-form" :model="editForm" label-width="82px">
        <el-form-item label="姓名">
          <el-input v-model="editForm.name" />
        </el-form-item>
        <el-form-item label="学号">
          <el-input v-model="editForm.studentNo" readonly />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="editForm.email" />
        </el-form-item>
        <el-form-item label="学校">
          <el-input v-model="editForm.school" />
        </el-form-item>
        <el-form-item label="学院">
          <el-input v-model="editForm.college" />
        </el-form-item>
        <el-form-item label="班级">
          <el-input v-model="editForm.className" readonly />
        </el-form-item>
        <el-form-item label="专业">
          <el-select v-model="editForm.major" class="form-select">
            <el-option v-for="option in majorOptions.slice(1)" :key="option" :label="option" :value="option" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="addDialogVisible" title="从学生库添加" width="760px">
      <div class="add-student-picker">
        <div class="picker-toolbar">
          <div class="picker-class-select">
            <label>目标班级</label>
            <el-select v-model="addSelectedClassId" placeholder="请选择班级" class="class-picker-select">
              <el-option v-for="cls in addClassOptions" :key="cls.id" :label="classLabel(cls.id)" :value="cls.id" />
            </el-select>
          </div>
          <div class="picker-search">
            <label>搜索学生</label>
            <el-input v-model="addStudentSearchKeyword" placeholder="按姓名/学号/邮箱搜索" clearable :prefix-icon="Search" />
          </div>
        </div>

        <el-table
          :data="filteredAddStudents"
          v-loading="addStudentLoading"
          row-key="id"
          max-height="400"
          empty-text="暂无学生数据"
          @selection-change="addSelectedStudents = $event"
        >
          <el-table-column type="selection" width="50" align="center" />
          <el-table-column prop="name" label="姓名" min-width="110" />
          <el-table-column prop="studentNo" label="学号" min-width="130" />
          <el-table-column prop="email" label="邮箱" min-width="180" />
          <el-table-column prop="college" label="学院" min-width="150" />
          <el-table-column prop="major" label="专业" min-width="120" />
        </el-table>
        <div class="picker-footer-info">
          <span>已选 {{ addSelectedStudents.length }} 名学生</span>
          <span>共 {{ filteredAddStudents.length }} 条</span>
        </div>
      </div>
      <template #footer>
        <el-button @click="addDialogVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!addSelectedClassId || !addSelectedStudents.length" :loading="addStudentSubmitting" @click="submitAddStudentsToClass">
          加入班级
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.student-page {
  min-height: calc(100vh - 56px);
  padding: 24px 28px 28px;
  background: #f5f7f8;
  box-sizing: border-box;
  color: #20363e;
}

.page-title {
  margin: 0 0 16px;
  color: #20363e;
  font-size: 22px;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 0;
}

.filter-card,
.table-card {
  border: 1px solid #e0e8e9;
  border-radius: 10px;
  box-shadow: none;
}

.filter-card {
  margin-bottom: 16px;
}

.filter-card :deep(.el-card__body) {
  padding: 26px 28px;
}

.filter-form {
  display: grid;
  grid-template-columns: minmax(260px, 1fr) minmax(200px, .7fr) auto;
  align-items: end;
  gap: 18px 24px;
}

.filter-form :deep(.el-form-item) {
  margin-bottom: 0;
}

.filter-form :deep(.el-form-item__label) {
  color: #20363e;
  font-size: 14px;
  font-weight: 700;
}

.filter-form :deep(.el-input__wrapper),
.filter-form :deep(.el-select__wrapper) {
  min-height: 44px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.student-search,
.student-filter {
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
.student-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
  --el-button-bg-color: var(--el-color-primary);
  --el-button-border-color: var(--el-color-primary);
  --el-button-hover-bg-color: var(--el-color-primary-dark-2);
  --el-button-hover-border-color: var(--el-color-primary-dark-2);
  background-color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}

.excel-import-panel {
  padding: 2px 0 4px;
}

.import-panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.excel-import-panel p {
  margin: 0;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}

.excel-import-panel :deep(.el-upload-dragger) {
  border-radius: 8px;
  background: #f8fbff;
}

.upload-icon {
  margin-bottom: 8px;
  color: var(--el-color-primary);
  font-size: 32px;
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

.student-table {
  width: 100%;
  min-width: 1280px;
}

.student-table :deep(.el-table__header th) {
  height: 56px;
  color: #20363e;
  background: #fbfcff;
  font-size: 15px;
  font-weight: 700;
}

.student-table :deep(.el-table__row) {
  height: 64px;
}

.student-table :deep(.el-table__cell) {
  color: #20363e;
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

.student-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 24px 26px 26px;
  border-top: 1px solid #edf1f7;
}

.total-text {
  flex-shrink: 0;
  color: #20363e;
  font-size: 15px;
}

.student-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: var(--el-color-primary);
  flex-wrap: wrap;
  justify-content: flex-end;
}

.student-pagination :deep(.el-select__wrapper),
.student-pagination :deep(.el-input__wrapper) {
  height: 36px;
  min-height: 36px;
}

.detail-dialog-content {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.detail-section {
  padding: 16px 18px;
  border: 1px solid #e6edf3;
  border-radius: 8px;
  background: #ffffff;
}

.detail-section-main {
  grid-column: 1 / -1;
  background: #fbfcff;
}

.detail-section h3 {
  margin: 0 0 12px;
  color: #1e293b;
  font-size: 15px;
  font-weight: 700;
}

.detail-section p {
  margin: 0 0 8px;
  color: #475569;
  font-size: 14px;
  line-height: 1.55;
}

.detail-section p:last-child {
  margin-bottom: 0;
}

.detail-section span {
  display: inline-block;
  min-width: 86px;
  color: #64748b;
}

.detail-info-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 18px;
}

.detail-info-grid p {
  min-width: 0;
  margin: 0;
  word-break: break-word;
}

.detail-info-grid span {
  display: block;
  min-width: 0;
  margin-bottom: 3px;
  font-size: 13px;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.edit-form {
  padding: 4px 8px 0 0;
}

/* ── 从学生库添加对话框 ── */
.add-student-picker {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.picker-toolbar {
  display: flex;
  gap: 16px;
  align-items: flex-end;
}
.picker-class-select {
  flex: 0 0 240px;
}
.picker-class-select label,
.picker-search label {
  display: block;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #374151;
}
.class-picker-select { width: 100%; }
.picker-search { flex: 1; }
.picker-footer-info {
  display: flex;
  justify-content: space-between;
  color: #6b7280;
  font-size: 13px;
  padding: 0 4px;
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
  .student-page {
    padding: 18px;
  }

  .filter-form {
    grid-template-columns: 1fr;
  }

  .table-toolbar,
  .student-pagination {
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

  .student-pagination :deep(.el-pagination) {
    justify-content: flex-start;
  }

  .detail-dialog-content,
  .detail-info-grid {
    grid-template-columns: 1fr;
  }

  .dialog-actions {
    flex-direction: column;
  }

  .dialog-actions :deep(.el-button) {
    width: 100%;
    margin-left: 0;
  }

  :global(.student-detail-dialog) {
    width: calc(100vw - 32px);
  }
}
</style>
