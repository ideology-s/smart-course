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
  Share,
  Upload,
} from '@element-plus/icons-vue'
import {
  getClasses,
  getClassDetail,
  createClass as apiCreateClass,
  updateClass as apiUpdateClass,
  deleteClass as apiDeleteClass,
  getClassStudents,
  joinFoundationStudent,
  joinFoundationClassStudents,
  searchAllStudents,
  getImportedClasses,
  type TeachingClass,
  type CreateClassRequest,
  type StudentSearchResult,
} from '../../api/classes'
import { useUserStore } from '../../stores/user'
import { confirmDanger } from '../../utils/confirm'

interface CourseClassItem {
  id: number
  courseName: string
  className: string
  inviteCode: string
  studentCount: number
}

interface SourceClassItem {
  id: number
  foundationClassId?: number
  className: string
  college: string
  major: string
  studentCount: number
}

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')

const loading = ref(false)
const classList = ref<CourseClassItem[]>([])
const selectedCourseName = ref('')
const totalCount = ref(0)

function parseCourseNameFromJson(courseInfoJson: string | null): string {
  if (!courseInfoJson) return '未命名课程'
  try {
    const info = JSON.parse(courseInfoJson)
    return info.courseName || '未命名课程'
  } catch {
    return '未命名课程'
  }
}

function mapTeachingClass(item: TeachingClass): CourseClassItem {
  const courseName = parseCourseNameFromJson(item.courseInfoJson)
  return {
    id: item.id,
    courseName,
    className: item.className === courseName ? '默认班级' : item.className,
    inviteCode: item.inviteCode || '-',
    studentCount: 0, // 由后续 loadStudentCounts 填充
  }
}

async function loadData() {
  loading.value = true
  try {
    const courseId = Number(route.params.courseId)
    const [res, detailRes] = await Promise.all([
      getClasses({ page: 1, pageSize: 1000 }),
      courseId ? getClassDetail(courseId) : Promise.resolve(null),
    ])
    const classes = res.data.records || []
    selectedCourseName.value = detailRes
      ? parseCourseNameFromJson(detailRes.data.courseInfoJson)
      : ''
    const scopedClasses = selectedCourseName.value
      ? classes.filter((item) => parseCourseNameFromJson(item.courseInfoJson) === selectedCourseName.value)
      : classes
    classList.value = scopedClasses.map(mapTeachingClass)
    totalCount.value = scopedClasses.length
    // 异步加载每个班级的学生数
    loadStudentCounts(scopedClasses)
  } catch {
    classList.value = []
    totalCount.value = 0
  } finally {
    loading.value = false
  }
}

async function loadStudentCounts(classes: TeachingClass[]) {
  const counts = await Promise.allSettled(
    classes.map(async (cls) => {
      try {
        const res = await getClassStudents(cls.id, { pageSize: 1 })
        return { id: cls.id, count: res.data.total || 0 }
      } catch {
        return { id: cls.id, count: 0 }
      }
    })
  )
  const countMap: Record<number, number> = {}
  counts.forEach((result) => {
    if (result.status === 'fulfilled') {
      countMap[result.value.id] = result.value.count
    }
  })
  classList.value = classList.value.map((item) => ({
    ...item,
    studentCount: countMap[item.id] ?? 0,
  }))
}

onMounted(loadData)

const studentLibrary = ref<StudentSearchResult[]>([])
const studentLibraryLoading = ref(false)

async function loadStudentLibrary() {
  studentLibraryLoading.value = true
  try {
    const res = await searchAllStudents()
    studentLibrary.value = res.data || []
  } catch {
    studentLibrary.value = []
  } finally {
    studentLibraryLoading.value = false
  }
}

const sourceClassLibrary = ref<SourceClassItem[]>([])
const sourceClassLoading = ref(false)

async function loadSourceClasses() {
  sourceClassLoading.value = true
  try {
    const res = await getImportedClasses()
    const classes = res.data || []
    sourceClassLibrary.value = classes.map((cls: any) => ({
      id: cls.id,
      foundationClassId: cls.foundationClassId || cls.id,
      className: cls.className,
      college: cls.college || '',
      major: cls.major || '',
      studentCount: cls.studentCount || 0,
    }))
  } catch {
    sourceClassLibrary.value = []
  } finally {
    sourceClassLoading.value = false
  }
}

const courseName = computed(() => {
  return selectedCourseName.value || classList.value[0]?.courseName || '未命名课程'
})
const searchKeyword = ref('')
const currentPage = ref(1)
const pageSize = ref(10)
const selectedClasses = ref<CourseClassItem[]>([])
const createDialogVisible = ref(false)
const classNameSavingId = ref<number | null>(null)
const classNameBeforeEdit = new Map<number, string>()
const addStudentDialogVisible = ref(false)
const addMode = ref('manual')
const selectedCourseClass = ref<CourseClassItem | null>(null)
const selectedLibraryStudents = ref<StudentSearchResult[]>([])
const selectedSourceClasses = ref<SourceClassItem[]>([])
const importFileList = ref<UploadUserFile[]>([])
const selectedImportFileName = ref('')
const studentLibraryPage = ref(1)
const studentLibraryPageSize = ref(5)
const sourceClassPage = ref(1)
const sourceClassPageSize = ref(5)

const createForm = reactive({
  courseName: '',
  className: '',
})

const libraryFilters = reactive({
  college: '',
  major: '',
  keyword: '',
})

const sourceClassKeyword = ref('')
const collegeOptions = computed(() => Array.from(new Set(studentLibrary.value.map((student) => student.college).filter(Boolean))))
const majorOptions = computed(() => Array.from(new Set(studentLibrary.value.map((student) => student.major).filter(Boolean))))

const filteredClasses = computed(() => {
  const keyword = searchKeyword.value.trim().toLowerCase()

  return classList.value.filter((item) => {
    return !keyword || [item.className, item.courseName, item.inviteCode]
      .some((value) => value.toLowerCase().includes(keyword))
  })
})

const pagedClasses = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredClasses.value.slice(start, start + pageSize.value)
})

const filteredStudentLibrary = computed(() => {
  const keyword = libraryFilters.keyword.trim().toLowerCase()

  return studentLibrary.value.filter((student) => {
    const matchesCollege = !libraryFilters.college || student.college === libraryFilters.college
    const matchesMajor = !libraryFilters.major || student.major === libraryFilters.major
    const matchesKeyword = !keyword || [student.name, student.studentNo, student.school, student.college, student.major]
      .some((value) => value.toLowerCase().includes(keyword))

    return matchesCollege && matchesMajor && matchesKeyword
  })
})

const filteredSourceClasses = computed(() => {
  const keyword = sourceClassKeyword.value.trim().toLowerCase()
  return sourceClassLibrary.value.filter((item) => !keyword || [item.className, item.college, item.major]
    .some((value) => value.toLowerCase().includes(keyword)))
})

const pagedStudentLibrary = computed(() => {
  const start = (studentLibraryPage.value - 1) * studentLibraryPageSize.value
  return filteredStudentLibrary.value.slice(start, start + studentLibraryPageSize.value)
})

const pagedSourceClasses = computed(() => {
  const start = (sourceClassPage.value - 1) * sourceClassPageSize.value
  return filteredSourceClasses.value.slice(start, start + sourceClassPageSize.value)
})

watch(searchKeyword, () => {
  currentPage.value = 1
})

watch(filteredClasses, (classes) => {
  const maxPage = Math.max(1, Math.ceil(classes.length / pageSize.value))
  if (currentPage.value > maxPage) {
    currentPage.value = maxPage
  }
})

watch([() => libraryFilters.college, () => libraryFilters.major, () => libraryFilters.keyword], () => {
  studentLibraryPage.value = 1
})

watch(filteredStudentLibrary, (students) => {
  const maxPage = Math.max(1, Math.ceil(students.length / studentLibraryPageSize.value))
  if (studentLibraryPage.value > maxPage) {
    studentLibraryPage.value = maxPage
  }
})

watch(sourceClassKeyword, () => {
  sourceClassPage.value = 1
})

watch(studentLibraryPageSize, () => {
  studentLibraryPage.value = 1
})

watch(sourceClassPageSize, () => {
  sourceClassPage.value = 1
})

watch(filteredSourceClasses, (classes) => {
  const maxPage = Math.max(1, Math.ceil(classes.length / sourceClassPageSize.value))
  if (sourceClassPage.value > maxPage) {
    sourceClassPage.value = maxPage
  }
})

const handleSearch = () => {
  currentPage.value = 1
  showTeacherToast?.('搜索条件已更新')
}

const handleReset = () => {
  searchKeyword.value = ''
  currentPage.value = 1
  showTeacherToast?.('筛选条件已重置')
}

const openCreateDialog = () => {
  createForm.courseName = courseName.value
  createForm.className = ''
  createDialogVisible.value = true
}

const confirmCreateClass = async () => {
  const className = createForm.className.trim()
  if (!className) {
    showTeacherToast?.('请输入班级名称')
    return
  }

  try {
    const payload: CreateClassRequest = {
      teacherId: userStore.state.user?.id ?? 0,
      className,
      semester: '',
      courseName: courseName.value,
    }
    await apiCreateClass(payload)
    createDialogVisible.value = false
    showTeacherToast?.('已新建教学班')
    await loadData()
  } catch {
    showTeacherToast?.('创建失败，请重试')
  }
}

const handleSelectionChange = (rows: CourseClassItem[]) => {
  selectedClasses.value = rows
}

const handleBatchDelete = async () => {
  if (!selectedClasses.value.length) return

  let successCount = 0
  for (const item of selectedClasses.value) {
    try {
      await apiDeleteClass(item.id)
      successCount++
    } catch {
      // 单个失败不影响其他
    }
  }
  showTeacherToast?.(`已删除 ${successCount} 个教学班`)
  selectedClasses.value = []
  await loadData()
}

const resetAddStudentState = () => {
  addMode.value = 'library'
  selectedLibraryStudents.value = []
  selectedSourceClasses.value = []
  selectedImportFileName.value = ''
  importFileList.value = []
  libraryFilters.college = ''
  libraryFilters.major = ''
  libraryFilters.keyword = ''
  sourceClassKeyword.value = ''
}

const openAddStudentDialog = (item: CourseClassItem) => {
  selectedCourseClass.value = item
  resetAddStudentState()
  addStudentDialogVisible.value = true
  loadStudentLibrary()
  loadSourceClasses()
}

const handleStudentLibrarySelection = (rows: StudentSearchResult[]) => {
  selectedLibraryStudents.value = rows
}

const handleSourceClassSelection = (rows: SourceClassItem[]) => {
  selectedSourceClasses.value = rows
}

const handleImportFileChange = (uploadFile: UploadFile) => {
  selectedImportFileName.value = uploadFile.name
  importFileList.value = [{ name: uploadFile.name, url: '' }]
}

const confirmAddStudents = async () => {
  if (!selectedCourseClass.value) return

  if (addMode.value === 'library') {
    if (!selectedLibraryStudents.value.length) {
      showTeacherToast?.('请先选择学生')
      return
    }
    let successCount = 0
    for (const student of selectedLibraryStudents.value) {
      try {
        await joinFoundationStudent(selectedCourseClass.value.id, student.foundationStudentId ?? student.id)
        successCount++
      } catch {
        // 单个失败不影响其他
      }
    }
    showTeacherToast?.(`已添加 ${successCount} 名学生到班级`)
    addStudentDialogVisible.value = false
    await loadData()
    return
  }

  if (addMode.value === 'classLibrary') {
    if (!selectedSourceClasses.value.length) {
      showTeacherToast?.('请先选择班级')
      return
    }
    let totalAdded = 0
    let totalSkipped = 0
    for (const sourceClass of selectedSourceClasses.value) {
      try {
        const res = await joinFoundationClassStudents(
          selectedCourseClass.value.id,
          sourceClass.foundationClassId ?? sourceClass.id,
        )
        totalAdded += res.data.addedCount || 0
        totalSkipped += res.data.skippedCount || 0
      } catch {
        // 单个班级失败不影响其他
      }
    }
    showTeacherToast?.(`已从班级库添加 ${totalAdded} 名学生${totalSkipped ? `，跳过 ${totalSkipped} 名已存在学生` : ''}`)
    addStudentDialogVisible.value = false
    await loadData()
    return
  }

  if (!selectedImportFileName.value) {
    showTeacherToast?.('请先选择导入文件')
    return
  }
  addStudentDialogVisible.value = false
  showTeacherToast?.('批量导入文件已提交')
}

const handleShareInvite = async (item: CourseClassItem) => {
  const message = `${item.courseName} - ${item.className} 课程邀请码：${item.inviteCode}`
  try {
    await navigator.clipboard?.writeText(message)
    showTeacherToast?.('邀请码已复制，可分享给学生加入课程')
  } catch {
    showTeacherToast?.(`课程邀请码：${item.inviteCode}`)
  }
}

const beginClassNameEdit = (item: CourseClassItem) => {
  if (!classNameBeforeEdit.has(item.id)) {
    classNameBeforeEdit.set(item.id, item.className)
  }
}

const saveClassName = async (item: CourseClassItem) => {
  const previousClassName = classNameBeforeEdit.get(item.id) ?? item.className
  const nextClassName = item.className.trim()
  classNameBeforeEdit.delete(item.id)

  if (!nextClassName) {
    item.className = previousClassName
    showTeacherToast?.('班级名称不能为空')
    return
  }
  if (nextClassName === previousClassName || classNameSavingId.value !== null) {
    item.className = nextClassName
    return
  }

  classNameSavingId.value = item.id
  try {
    await apiUpdateClass(item.id, { className: nextClassName })
    showTeacherToast?.('班级名称已保存')
    await loadData()
  } catch {
    item.className = previousClassName
    showTeacherToast?.('班级名称保存失败，请重试')
  } finally {
    classNameSavingId.value = null
  }
}
const handleDelete = async (item: CourseClassItem) => {
  try {
    await apiDeleteClass(item.id)
    selectedClasses.value = selectedClasses.value.filter((classItem) => classItem.id !== item.id)
    showTeacherToast?.(`${item.className}已删除`)
    await loadData()
  } catch {
    showTeacherToast?.('删除失败，请重试')
  }
}

const goBack = () => {
  router.push({ name: 'teacher-courses' })
}

const goCourseHome = () => {
  router.push({ name: 'teacher-courses' })
}
</script>

<template>
  <div class="course-class-page">
    <div class="page-heading">
      <button type="button" class="breadcrumb-link" @click="goBack">课程管理</button>
      <span>/</span>
      <button type="button" class="breadcrumb-title" @click="goCourseHome">{{ courseName }}</button>
      <span>/</span>
      <h1 class="page-title">教学班管理</h1>
    </div>

    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="教学班信息">
          <el-input
            v-model="searchKeyword"
            class="class-search"
            placeholder="搜索班级名称 / 课程邀请码"
            :prefix-icon="Search"
            clearable
            @keyup.enter="handleSearch"
          />
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="handleSearch">搜索</el-button>
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="table-toolbar">
        <el-button type="primary" :icon="Plus" @click="openCreateDialog" :disabled="loading">新建班级</el-button>
        <el-button
          plain
          type="danger"
          :icon="Delete"
          :disabled="!selectedClasses.length || loading"
          @click="confirmDanger(
            `确认删除选中的 ${selectedClasses.length} 个教学班吗？删除后无法恢复。`,
            handleBatchDelete,
            '批量删除教学班',
          )"
        >
          批量删除{{ selectedClasses.length ? ` (${selectedClasses.length})` : '' }}
        </el-button>
      </div>

      <el-table
        class="class-table"
        :data="pagedClasses"
        row-key="id"
        v-loading="loading"
        element-loading-text="正在加载教学班..."
        empty-text="暂无教学班数据"
        @selection-change="handleSelectionChange"
      >
        <el-table-column type="selection" width="54" align="center" />
        <el-table-column label="班级名称" min-width="260">
          <template #default="{ row }">
            <el-input
              v-model="row.className"
              class="class-name-input"
              maxlength="40"
              :disabled="classNameSavingId !== null && classNameSavingId !== row.id"
              @focus="beginClassNameEdit(row)"
              @blur="saveClassName(row)"
              @keyup.enter="$event.currentTarget.blur()"
            />
          </template>
        </el-table-column>
        <el-table-column prop="courseName" label="课程名称" min-width="220" />
        <el-table-column prop="inviteCode" label="课程邀请码" min-width="160" align="center" />
        <el-table-column prop="studentCount" label="学生人数" min-width="110" align="center">
          <template #default="{ row }">{{ row.studentCount }} 人</template>
        </el-table-column>
        <el-table-column label="操作" min-width="300" align="center" fixed="right">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button plain type="primary" size="small" :icon="Plus" @click="openAddStudentDialog(row)">添加学生</el-button>
              <el-button plain type="primary" size="small" :icon="Share" @click="handleShareInvite(row)">分享邀请码</el-button>
              <el-button plain type="danger" size="small" :icon="Delete" @click="confirmDanger(
                `确认删除教学班“${row.className}”吗？学生将无法再通过该邀请码加入。`,
                () => handleDelete(row),
                '删除教学班',
              )">
                删除
              </el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="class-pagination">
        <span class="total-text">共 {{ totalCount }} 条</span>
        <el-config-provider :locale="zhCn">
          <el-pagination
            v-model:current-page="currentPage"
            v-model:page-size="pageSize"
            background
            layout="sizes, prev, pager, next, jumper"
            :total="totalCount"
            :page-sizes="[5, 10, 20, 50]"
            @current-change="() => {}"
            @size-change="() => {}"
          />
        </el-config-provider>
      </div>
    </el-card>

    <el-dialog v-model="createDialogVisible" title="新建班级" width="520px" class="class-create-dialog">
      <el-form class="dialog-form" label-position="top">
        <el-form-item label="课程名称">
          <el-input v-model="createForm.courseName" disabled />
        </el-form-item>
        <el-form-item label="班级名称" required>
          <el-input v-model="createForm.className" placeholder="请输入班级名称" maxlength="40" clearable @keyup.enter="confirmCreateClass" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="createDialogVisible = false">取消</el-button>
          <el-button type="primary" @click="confirmCreateClass">完成</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="addStudentDialogVisible" title="添加学生" width="980px" class="add-student-dialog">
      <div class="add-student-body">
        <div v-if="selectedCourseClass" class="target-class-line">
          <span>添加至</span>
          <strong>{{ selectedCourseClass.courseName }} / {{ selectedCourseClass.className }}</strong>
        </div>

        <el-tabs v-model="addMode" class="student-add-tabs">
          <el-tab-pane label="从学生库添加" name="library">
            <div class="student-source-toolbar">
              <el-select v-model="libraryFilters.college" placeholder="选择院系" clearable>
                <el-option v-for="option in collegeOptions" :key="option" :label="option" :value="option" />
              </el-select>
              <el-select v-model="libraryFilters.major" placeholder="选择专业" clearable>
                <el-option v-for="option in majorOptions" :key="option" :label="option" :value="option" />
              </el-select>
              <el-input v-model="libraryFilters.keyword" class="source-search" placeholder="查找姓名 / 学号" :prefix-icon="Search" clearable />
            </div>
            <p class="source-count">全部学生 共 {{ filteredStudentLibrary.length }} 个</p>
            <el-table
              class="source-table"
              :data="pagedStudentLibrary"
              row-key="id"
              max-height="330"
              v-loading="studentLibraryLoading"
              empty-text="暂无学生数据"
              @selection-change="handleStudentLibrarySelection"
            >
              <el-table-column type="selection" width="54" align="center" />
              <el-table-column prop="name" label="姓名" min-width="120" />
              <el-table-column prop="studentNo" label="学号/工号" min-width="150" />
              <el-table-column prop="school" label="学校" min-width="190" />
              <el-table-column prop="college" label="院系" min-width="190" />
              <el-table-column prop="major" label="专业" min-width="160" />
            </el-table>
            <div class="source-pagination">
              <span class="total-text">共 {{ filteredStudentLibrary.length }} 条</span>
              <el-config-provider :locale="zhCn">
                <el-pagination
                  v-model:current-page="studentLibraryPage"
                  v-model:page-size="studentLibraryPageSize"
                  background
                  layout="sizes, prev, pager, next, jumper"
                  :total="filteredStudentLibrary.length"
                  :page-sizes="[5, 10, 20]"
                />
              </el-config-provider>
            </div>
          </el-tab-pane>

          <el-tab-pane label="从班级库添加" name="classLibrary">
            <div class="student-source-toolbar source-toolbar-single">
              <el-input v-model="sourceClassKeyword" class="source-search" placeholder="查找班级名称 / 院系 / 专业" :prefix-icon="Search" clearable />
            </div>
            <p class="source-count">全部班级 共 {{ filteredSourceClasses.length }} 个</p>
            <el-table
              class="source-table"
              :data="pagedSourceClasses"
              row-key="id"
              max-height="330"
              v-loading="sourceClassLoading"
              empty-text="暂无班级数据"
              @selection-change="handleSourceClassSelection"
            >
              <el-table-column type="selection" width="54" align="center" />
              <el-table-column prop="className" label="班级" min-width="170" />
              <el-table-column prop="college" label="院系" min-width="220" />
              <el-table-column prop="major" label="专业" min-width="180" />
              <el-table-column prop="studentCount" label="学生人数" min-width="120" align="center">
                <template #default="{ row }">{{ row.studentCount }} 人</template>
              </el-table-column>
            </el-table>
            <div class="source-pagination">
              <span class="total-text">共 {{ filteredSourceClasses.length }} 条</span>
              <el-config-provider :locale="zhCn">
                <el-pagination
                  v-model:current-page="sourceClassPage"
                  v-model:page-size="sourceClassPageSize"
                  background
                  layout="sizes, prev, pager, next, jumper"
                  :total="filteredSourceClasses.length"
                  :page-sizes="[5, 10, 20]"
                />
              </el-config-provider>
            </div>
          </el-tab-pane>

          <el-tab-pane label="批量导入" name="import">
            <div class="import-panel">
              <div class="import-copy">
                <strong>批量导入学生</strong>
                <p>支持上传学生名单文件，后续接入接口后会自动解析并加入当前课程班级。</p>
                <el-button :icon="Download" @click="showTeacherToast?.('学生导入模板暂未配置')">下载模板</el-button>
              </div>
              <el-upload
                v-model:file-list="importFileList"
                drag
                :auto-upload="false"
                :limit="1"
                :on-change="handleImportFileChange"
                accept=".xlsx,.xls,.csv"
              >
                <el-icon class="upload-icon"><Upload /></el-icon>
                <div class="el-upload__text">拖拽文件到此处，或点击上传</div>
                <template #tip>
                  <div class="el-upload__tip">支持 xlsx / xls / csv 文件</div>
                </template>
              </el-upload>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>

      <template #footer>
        <div class="dialog-actions">
          <el-button @click="addStudentDialogVisible = false">取消</el-button>
          <el-button type="primary" @click="confirmAddStudents">添加</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.course-class-page {
  min-height: calc(100vh - 56px);
  padding: 24px 28px 28px;
  background: #f2f6fb;
  box-sizing: border-box;
  color: #14213d;
}

.page-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 20px;
  color: #64748b;
}

.page-title,
.breadcrumb-title,
.breadcrumb-link {
  margin: 0;
  border: 0;
  padding: 0;
  background: transparent;
  font-size: 24px;
  font-weight: 700;
  line-height: 1.2;
  letter-spacing: 0;
}

.page-title,
.breadcrumb-title {
  color: #14213d;
}

.breadcrumb-link {
  color: #2fb8aa;
  cursor: pointer;
}

.breadcrumb-title {
  cursor: pointer;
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
  grid-template-columns: minmax(260px, 1fr) auto;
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
.dialog-form :deep(.el-input__wrapper),
.manual-student-form :deep(.el-input__wrapper),
.student-source-toolbar :deep(.el-input__wrapper),
.student-source-toolbar :deep(.el-select__wrapper) {
  min-height: 44px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.class-search {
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
.class-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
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

.class-table {
  width: 100%;
  min-width: 1180px;
}

.class-table :deep(.el-table__header th),
.source-table :deep(.el-table__header th) {
  height: 56px;
  color: #14213d;
  background: #fbfcff;
  font-size: 15px;
  font-weight: 700;
}

.class-table :deep(.el-table__row) {
  height: 64px;
}

.class-table :deep(.el-table__cell),
.source-table :deep(.el-table__cell) {
  color: #14213d;
  border-color: #edf1f7;
}

.class-name-input {
  max-width: 240px;
}

.class-name-input :deep(.el-input__wrapper) {
  min-height: 38px;
  border-radius: 6px;
  background: #f5f7fa;
  box-shadow: 0 0 0 1px transparent inset;
  transition: background-color 0.2s ease, box-shadow 0.2s ease;
}

.class-name-input:hover :deep(.el-input__wrapper),
.class-name-input :deep(.el-input__wrapper.is-focus) {
  background: #ffffff;
  box-shadow: 0 0 0 1px #2fb8aa inset;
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

.class-pagination {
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

.class-pagination :deep(.el-pagination),
.source-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: #2fb8aa;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.class-pagination :deep(.el-select__wrapper),
.class-pagination :deep(.el-input__wrapper) {
  height: 36px;
  min-height: 36px;
}

.dialog-form {
  padding: 12px 8px 0;
}

.dialog-form :deep(.el-form-item__label),
.manual-student-form :deep(.el-form-item__label) {
  color: #334155;
  font-size: 14px;
  font-weight: 700;
}

.dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}

.dialog-actions :deep(.el-button) {
  min-width: 82px;
  height: 38px;
  border-radius: 5px;
  font-weight: 700;
}

.add-student-body {
  min-height: 500px;
}

.target-class-line {
  margin: 0 0 12px;
  padding: 12px 16px;
  display: flex;
  gap: 8px;
  border: 1px solid #dbeafe;
  border-radius: 6px;
  background: #f8fbff;
  color: #64748b;
  font-size: 14px;
}

.target-class-line strong {
  color: #14213d;
}

.student-add-tabs :deep(.el-tabs__header) {
  margin-bottom: 18px;
}

.student-add-tabs :deep(.el-tabs__item) {
  height: 46px;
  padding: 0 34px;
  color: #64748b;
  font-size: 16px;
  font-weight: 700;
}

.student-add-tabs :deep(.el-tabs__item.is-active) {
  color: #2b84d6;
}

.manual-student-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px 24px;
  padding-right: 8px;
}

.manual-student-form :deep(.el-form-item:last-child) {
  grid-column: 1 / -1;
}

.student-source-toolbar {
  display: grid;
  grid-template-columns: 220px 220px minmax(240px, 1fr);
  gap: 18px;
  align-items: center;
  margin-bottom: 18px;
}

.source-toolbar-single {
  grid-template-columns: minmax(280px, 420px);
}

.source-search {
  width: 100%;
}

.source-count {
  margin: 0 0 12px;
  color: #8a97a8;
  font-size: 14px;
}

.source-table {
  width: 100%;
}

.import-panel {
  display: grid;
  grid-template-columns: 280px minmax(0, 1fr);
  gap: 26px;
  align-items: stretch;
}

.import-copy {
  padding: 20px;
  border: 1px solid #e6edf3;
  border-radius: 8px;
  background: #f8fbff;
}

.import-copy strong {
  display: block;
  margin-bottom: 10px;
  color: #14213d;
  font-size: 16px;
}

.import-copy p {
  margin: 0 0 18px;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}

.upload-icon {
  color: #2fb8aa;
  font-size: 34px;
}

:global(.class-create-dialog .el-dialog__header),
:global(.add-student-dialog .el-dialog__header) {
  padding: 22px 26px 18px;
  border-bottom: 1px solid #eef2f7;
}

:global(.class-create-dialog .el-dialog__body),
:global(.add-student-dialog .el-dialog__body) {
  padding: 22px 26px;
}

:global(.class-create-dialog .el-dialog__footer),
:global(.add-student-dialog .el-dialog__footer) {
  padding: 0 26px 24px;
}

@media (max-width: 760px) {
  .course-class-page {
    padding: 18px;
  }

  .page-heading {
    align-items: flex-start;
    flex-direction: column;
  }

  .filter-form,
  .manual-student-form,
  .student-source-toolbar,
  .source-toolbar-single,
  .import-panel {
    grid-template-columns: 1fr;
  }

  .table-toolbar,
  .class-pagination {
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

  .filter-actions,
  .dialog-actions {
    width: 100%;
    flex-direction: column;
  }

  .dialog-actions :deep(.el-button) {
    width: 100%;
    margin-left: 0;
  }

  .class-pagination :deep(.el-pagination),
.source-pagination :deep(.el-pagination) {
    justify-content: flex-start;
  }

  :global(.class-create-dialog),
  :global(.add-student-dialog) {
    width: calc(100vw - 32px);
  }
}
</style>
