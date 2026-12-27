<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowLeft,
  Calendar,
  Check,
  Clock,
  Document,
  UploadFilled,
} from '@element-plus/icons-vue'
import { getTaskDetail, listTaskSubmissions, submitTask, type TaskSubmission } from '../../api/tasks'
import { createVideoLog, getResourceDetail, getResourcePreview, uploadFile, type CourseResource, type ResourcePreview } from '../../api/resources'
import { getStudentTasks, type StudentTaskSummary } from '../../api/student'
import type { LearningTask } from '../../api/tasks'

type TaskStatus = 'pending' | 'progress' | 'submitted' | 'done' | 'overdue'

interface DisplayTask {
  id: number
  title: string
  course: string
  taskType: string
  status: TaskStatus
  deadline: string
  score?: number
  summary: string
  requirements: string[]
  resources: Array<{ title: string; type: string; size: string }>
  attachments: Array<{ title: string; meta: string }>
  submitMethod: string
  totalScore: number
  allowLateSubmit: boolean
}

const route = useRoute()
const loading = ref(true)
const task = ref<LearningTask | null>(null)
const studentTask = ref<StudentTaskSummary | null>(null)
const currentSubmission = ref<TaskSubmission | null>(null)
const submitting = ref(false)
const submitText = ref('')
const uploadInputRef = ref<HTMLInputElement | null>(null)
const uploadingFile = ref(false)
const uploadedFile = ref<{ fileUrl: string; fileName: string; fileSize: number; mimeType: string } | null>(null)
const linkedResources = ref<CourseResource[]>([])
const taskVideoElementRef = ref<HTMLVideoElement | null>(null)
const taskVideoSessionId = ref('')
const taskVideoLastSecond = ref(0)
const taskVideoLastFlushAt = ref(0)
const taskVideoSeekingFromSecond = ref<number | null>(null)

const taskTypeLabels: Record<string, string> = {
  HOMEWORK: '作业',
  EXAM: '测验',
  READING: '阅读',
  VIDEO: '视频',
  CHECKIN: '签到',
}

const taskMetaPattern = /<!--TASK_META:[\s\S]*?-->/g

function cleanTaskDescription(description?: string | null) {
  return (description || '').replace(taskMetaPattern, '').trim()
}

async function fetchTask() {
  const id = Number(route.params.id)
  if (!id) return
  loading.value = true
  try {
    const res = await getTaskDetail(id)
    task.value = res.data
    await loadTaskResources(res.data)
    try {
      const taskRes = await getStudentTasks()
      studentTask.value = (taskRes.data || []).find((item) => item.id === id) || null
    } catch {
      studentTask.value = null
    }
    await loadCurrentSubmission(id)
  } catch {
    // handled by interceptor
  } finally {
    loading.value = false
  }
}

async function loadCurrentSubmission(taskId: number) {
  const studentId = getCurrentStudentId()
  if (!studentId) {
    currentSubmission.value = null
    return
  }
  try {
    const res = await listTaskSubmissions(taskId)
    const list = Array.isArray(res.data) ? res.data : []
    currentSubmission.value =
      list.find((item) => Number(item.studentId) === studentId) || null
  } catch {
    currentSubmission.value = null
  }
}

const isSubmissionLocked = computed(
  () =>
    currentTask.value?.status === 'submitted' ||
    currentTask.value?.status === 'done' ||
    currentTask.value?.status === 'overdue',
)

const currentTask = computed<DisplayTask | null>(() => {
  if (!task.value) return null
  const t = task.value
  const summary = cleanTaskDescription(t.description)
  const now = new Date()
  const start = t.startAt ? new Date(t.startAt) : null
  const deadline = t.deadlineAt ? new Date(t.deadlineAt) : null
  const studentStatus = studentTask.value?.studentStatus
  let status: TaskStatus = 'pending'
  if (studentStatus === 'GRADED' || t.status === 'CLOSED' || t.status === 'GRADED') {
    status = 'done'
  } else if (studentStatus === 'SUBMITTED') {
    status = 'submitted'
  } else if (studentStatus === 'OVERDUE' || (deadline && deadline < now)) {
    status = 'overdue'
  } else if (!start || start <= now) {
    status = 'progress'
  }

  const requirements = summary
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean)
  const courseInfo = studentTask.value?.courseInfo || {}
  const courseName = String(courseInfo.courseName || studentTask.value?.className || taskTypeLabels[t.taskType] || '课程任务')

  return {
    id: t.id,
    title: t.taskTitle,
    course: courseName,
    taskType: t.taskType,
    status,
    deadline: t.deadlineAt ? t.deadlineAt.replace('T', ' ').substring(0, 16) : '无截止日期',
    summary: summary || '暂无任务说明',
    requirements: requirements.length > 0 ? requirements : ['请按照教师要求完成任务'],
    resources: [],
    attachments: [],
    submitMethod: t.submitMethod,
    totalScore: t.totalScore,
    allowLateSubmit: t.allowLateSubmit,
  }
})
const taskMode = computed(() => {
  const type = task.value?.taskType?.toUpperCase() || ''
  if (type === 'EXAM' || type === 'QUIZ') return 'exam'
  if (type === 'CHECKIN' || type === 'SIGNIN' || type === 'SIGN' || type === 'ATTENDANCE') return 'checkin'
  if (type === 'VIDEO') return 'video'
  if (type === 'READING') return 'reading'
  return 'homework'
})

const sideTitle = computed(() => {
  if (taskMode.value === 'checkin') return '签到确认'
  if (taskMode.value === 'reading') return '阅读完成'
  if (taskMode.value === 'video') return '观看完成'
  if (taskMode.value === 'exam') return '测验入口'
  return '提交作业'
})

const primaryActionLabel = computed(() => {
  if (submitting.value) return '提交中...'
  if (taskMode.value === 'checkin') return '确认签到'
  if (taskMode.value === 'reading') return '确认已读'
  if (taskMode.value === 'video') return '确认已观看'
  return currentTask.value ? statusMeta[currentTask.value.status].action : '提交'
})

const firstVideoResource = computed(() => linkedResources.value.find((resource) => resource.resourceType === 'VIDEO'))
const resourcePreviewVisible = ref(false)
const activePreviewResource = ref<CourseResource | null>(null)
const resourcePreviewLoading = ref(false)
const resourcePreviewData = ref<ResourcePreview | null>(null)
const resourcePreviewError = ref('')

const activePreviewResourceUrl = computed(() => resolveResourceUrl(activePreviewResource.value?.fileUrl))

function isOfficeCourseResource(resource?: CourseResource | null) {
  if (!resource) return false
  return ['PPT', 'DOC'].includes(resource.resourceType) || /\.(docx?|pptx?)$/i.test(resource.fileName || '')
}

function isPdfCourseResource(resource?: CourseResource | null) {
  if (!resource) return false
  return resource.resourceType === 'PDF' || resource.mimeType === 'application/pdf' || /\.pdf$/i.test(resource.fileName || '')
}

function isImageCourseResource(resource?: CourseResource | null) {
  if (!resource) return false
  return resource.resourceType === 'IMAGE' || resource.mimeType?.startsWith('image/') || /\.(png|jpe?g|gif|webp|bmp)$/i.test(resource.fileName || '')
}

function isTextCourseResource(resource?: CourseResource | null) {
  if (!resource) return false
  return resource.resourceType === 'CODE' || resource.mimeType?.startsWith('text/') || /\.(txt|md|java|py|js|ts|css|html|json|xml)$/i.test(resource.fileName || '')
}

function isVideoCourseResource(resource?: CourseResource | null) {
  if (!resource) return false
  return resource.resourceType === 'VIDEO' || resource.mimeType?.startsWith('video/') || /\.(mp4|webm|mov)$/i.test(resource.fileName || '')
}

const canRenderPreviewFrame = computed(() => !!activePreviewResourceUrl.value && (isPdfCourseResource(activePreviewResource.value) || isTextCourseResource(activePreviewResource.value)))
const canRenderPreviewOffice = computed(() => !!resourcePreviewData.value && ['DOCX', 'PPTX'].includes(resourcePreviewData.value.previewType))

const resourcePreviewMessage = computed(() => {
  const resource = activePreviewResource.value
  if (!resource?.fileUrl) return '该资源暂未上传文件'
  if (resourcePreviewLoading.value) return '正在生成 Office 在线预览'
  if (resourcePreviewError.value) return resourcePreviewError.value
  if (isOfficeCourseResource(resource)) return resourcePreviewData.value?.message || '当前 Office 文件暂无可渲染内容，可下载查看'
  return '当前资源暂不支持内嵌预览，可下载查看'
})

async function loadCourseResourceOfficePreview(resource = activePreviewResource.value) {
  resourcePreviewData.value = null
  resourcePreviewError.value = ''
  if (!resource || !isOfficeCourseResource(resource)) return
  resourcePreviewLoading.value = true
  try {
    const res = await getResourcePreview(resource.id)
    resourcePreviewData.value = res.data
    if (!['DOCX', 'PPTX'].includes(res.data.previewType)) {
      resourcePreviewError.value = res.data.message || '当前 Office 文件暂无可渲染内容，可下载查看'
    }
  } catch {
    resourcePreviewError.value = 'Office 在线预览生成失败，请下载查看'
  } finally {
    resourcePreviewLoading.value = false
  }
}


function openActivePreviewOriginal() {
  if (!activePreviewResourceUrl.value) return
  window.open(activePreviewResourceUrl.value, '_blank', 'noreferrer')
}
function openLinkedResourcePreview(resource: CourseResource) {
  activePreviewResource.value = resource
  resourcePreviewData.value = null
  resourcePreviewError.value = ''
  resourcePreviewVisible.value = true
  void loadCourseResourceOfficePreview(resource)
}

function parseTaskResourceIds(raw?: string | null) {
  if (!raw) return []
  try {
    const value = JSON.parse(raw)
    if (Array.isArray(value)) {
      return value.map((item) => Number(item)).filter(Number.isFinite)
    }
  } catch {
    return raw.split(',').map((item) => Number(item.trim())).filter(Number.isFinite)
  }
  return []
}

async function loadTaskResources(taskData: LearningTask) {
  const ids = parseTaskResourceIds(taskData.resourceIdsJson)
  if (!ids.length) {
    linkedResources.value = []
    resetTaskVideoTracking()
    return
  }
  const results = await Promise.allSettled(ids.map((id) => getResourceDetail(id)))
  linkedResources.value = results
    .filter((result): result is PromiseFulfilledResult<{ code: number; data: CourseResource }> => result.status === 'fulfilled')
    .map((result) => result.value.data)
  resetTaskVideoTracking()
}

function resolveResourceUrl(url?: string) {
  if (!url) return ''
  if (/^(blob:|data:|https?:\/\/)/i.test(url)) return url
  const normalizedUrl = url.startsWith('/') ? url : `/${url}`
  const apiBase = import.meta.env.VITE_API_BASE_URL || ''
  const uploadBase = apiBase || 'http://127.0.0.1:8080'
  if (normalizedUrl.startsWith('/uploads/')) return `${uploadBase.replace(/\/$/, '')}${normalizedUrl}`
  return apiBase ? `${apiBase.replace(/\/$/, '')}${normalizedUrl}` : normalizedUrl
}

function resourceTitle(resource: CourseResource) {
  return resource.resourceTitle || resource.fileName || `资源 #${resource.id}`
}

function resourceTypeName(resource: CourseResource) {
  const typeMap: Record<string, string> = {
    VIDEO: '视频资源',
    PDF: 'PDF 文档',
    PPT: '课件',
    DOC: '文档',
    IMAGE: '图片',
  }
  return typeMap[resource.resourceType] || resource.resourceType || '课程资源'
}

const taskAttachments = computed(() => linkedResources.value.filter((resource) => {
  if (taskMode.value === 'video' && resource.resourceType === 'VIDEO') return false
  return true
}))
function buildSubmitText() {
  const text = submitText.value.trim()
  const now = new Date().toLocaleString()
  if (taskMode.value === 'checkin') return text || `已签到，签到时间：${now}`
  if (taskMode.value === 'reading') return text || '已完成阅读任务'
  if (taskMode.value === 'video') return text || '已完成视频观看任务'
  return text || undefined
}
const statusMeta = {
  pending: { label: '待完成', className: 'warning', action: '提交作业' },
  progress: { label: '进行中', className: 'primary', action: '继续作答' },
  submitted: { label: '已提交', className: 'primary', action: '查看提交' },
  done: { label: '已完成', className: 'success', action: '查看批阅' },
  overdue: { label: '已逾期', className: 'danger', action: '申请补交' },
}

const isSubmitDisabled = computed(() =>
  submitting.value || currentTask.value?.status === 'submitted' || currentTask.value?.status === 'done'
)

function getCurrentStudentId() {
  const rawUser = localStorage.getItem('user')
  if (!rawUser) return 0
  try {
    const user = JSON.parse(rawUser)
    return Number(user.id || user.userId || 0)
  } catch {
    return 0
  }
}

function resetTaskVideoTracking() {
  const resource = firstVideoResource.value
  taskVideoSessionId.value = resource ? `task-resource-${resource.id}-${Date.now()}-${Math.random().toString(16).slice(2)}` : ''
  taskVideoLastSecond.value = 0
  taskVideoLastFlushAt.value = 0
  taskVideoSeekingFromSecond.value = null
}

async function flushTaskVideoLog(actionType: string, endSecond?: number) {
  const resource = firstVideoResource.value
  const video = taskVideoElementRef.value
  const studentId = getCurrentStudentId()
  if (!resource || !video || !studentId) return
  if (!taskVideoSessionId.value) resetTaskVideoTracking()
  const current = Math.max(0, Math.floor(endSecond ?? (video.currentTime || 0)))
  const start = actionType === 'SEEK' ? current : Math.max(0, Math.floor(taskVideoLastSecond.value))
  const end = Math.max(start, current)
  const watchedSeconds = actionType === 'SEEK' ? 0 : Math.max(0, end - start)
  if (watchedSeconds === 0 && !['SEEK', 'END'].includes(actionType)) return
  taskVideoLastSecond.value = current
  taskVideoLastFlushAt.value = Date.now()
  try {
    await createVideoLog({
      resourceId: resource.id,
      studentId,
      playStartSecond: start,
      playEndSecond: end,
      watchedSeconds,
      actionType,
      clientSessionId: taskVideoSessionId.value,
    })
  } catch {
    // 学习追踪失败不影响学生继续完成任务。
  }
}

async function flushTaskVideoSeekLog(actionType: 'SEEK' | 'REPLAY', startSecond: number, endSecond: number, currentSecond: number) {
  const resource = firstVideoResource.value
  const studentId = getCurrentStudentId()
  if (!resource || !studentId) return
  if (!taskVideoSessionId.value) resetTaskVideoTracking()
  taskVideoLastSecond.value = Math.max(0, Math.floor(currentSecond))
  taskVideoLastFlushAt.value = Date.now()
  try {
    await createVideoLog({
      resourceId: resource.id,
      studentId,
      playStartSecond: Math.max(0, Math.floor(startSecond)),
      playEndSecond: Math.max(0, Math.floor(endSecond)),
      watchedSeconds: 0,
      actionType,
      clientSessionId: taskVideoSessionId.value,
    })
  } catch {
    // 学习追踪失败不影响学生继续完成任务。
  }
}
function handleTaskVideoPlay() {
  const video = taskVideoElementRef.value
  if (!video) return
  if (!taskVideoSessionId.value) resetTaskVideoTracking()
  taskVideoLastSecond.value = Math.floor(video.currentTime || 0)
  taskVideoLastFlushAt.value = Date.now()
}

function handleTaskVideoTimeUpdate() {
  const video = taskVideoElementRef.value
  if (!video || Date.now() - taskVideoLastFlushAt.value < 10000) return
  void flushTaskVideoLog('PLAY')
}

function handleTaskVideoSeeking() {
  const video = taskVideoElementRef.value
  if (!video) return
  taskVideoSeekingFromSecond.value = Math.floor(taskVideoLastSecond.value || video.currentTime || 0)
}

function handleTaskVideoSeeked() {
  const video = taskVideoElementRef.value
  if (!video) return
  const nextSecond = Math.floor(video.currentTime || 0)
  const fromSecond = taskVideoSeekingFromSecond.value
  if (fromSecond != null && Math.abs(nextSecond - fromSecond) > 2) {
    if (nextSecond > fromSecond) {
      void flushTaskVideoSeekLog('SEEK', fromSecond, nextSecond, nextSecond)
    } else {
      void flushTaskVideoSeekLog('REPLAY', nextSecond, fromSecond, nextSecond)
    }
  } else {
    taskVideoLastSecond.value = nextSecond
  }
  taskVideoSeekingFromSecond.value = null
}

function handleTaskVideoPause() {
  void flushTaskVideoLog('PAUSE')
}

function handleTaskVideoEnded() {
  void flushTaskVideoLog('END')
}


function formatFileSize(bytes: number) {
  if (!bytes) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

function openFilePicker() {
  uploadInputRef.value?.click()
}

async function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return

  uploadingFile.value = true
  try {
    const res = await uploadFile(file)
    uploadedFile.value = res.data
    ElMessage.success('文件上传成功')
  } catch {
    // handled by interceptor
  } finally {
    uploadingFile.value = false
    input.value = ''
  }
}

function removeUploadedFile() {
  uploadedFile.value = null
}

function formatSubmittedTime(value: string) {
  if (!value) return ''
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return value
  return d.toLocaleString('zh-CN')
}

function enableResubmit() {
  // 进入"未提交"前的临时态：清空当前提交摘要，露出提交表单
  currentSubmission.value = null
}
async function handleSubmit() {
  if (!task.value) return
  if (taskMode.value === 'exam') return
  if (currentTask.value?.status === 'submitted' || currentTask.value?.status === 'done') {
    ElMessage.info('任务已提交，无需重复提交')
    return
  }
  if (taskMode.value === 'homework' && !submitText.value.trim() && !uploadedFile.value) {
    ElMessage.warning('请上传文件或填写提交内容')
    return
  }

  const studentId = getCurrentStudentId()
  if (!studentId) {
    ElMessage.warning('请先登录后再提交')
    return
  }

  submitting.value = true
  try {
    await submitTask(task.value.id, {
      studentId,
      submitText: buildSubmitText(),
      submitFileUrl: uploadedFile.value?.fileUrl,
      submitFileName: uploadedFile.value?.fileName,
    })
    ElMessage.success('提交成功')
    submitText.value = ''
    uploadedFile.value = null
    await fetchTask()
  } catch {
    // handled by interceptor
  } finally {
    submitting.value = false
  }
}
onUnmounted(() => {
  void flushTaskVideoLog('PAUSE')
})
onMounted(fetchTask)
</script>

<template>
  <section v-if="loading" class="task-detail-page">
    <div class="detail-header">
      <RouterLink class="back-link" to="/student/tasks">
        <el-icon><ArrowLeft /></el-icon>
        返回任务中心
      </RouterLink>
      <div style="padding: 40px 0; text-align: center; color: var(--text-secondary);">
        <p>加载中...</p>
      </div>
    </div>
  </section>

  <section v-else-if="currentTask" class="task-detail-page">
    <div class="detail-header">
      <RouterLink class="back-link" to="/student/tasks">
        <el-icon><ArrowLeft /></el-icon>
        返回任务中心
      </RouterLink>
      <div class="title-row">
        <div>
          <p class="eyebrow">{{ currentTask.course }} · {{ currentTask.taskType }}</p>
          <h1>{{ currentTask.title }}</h1>
        </div>
        <span class="status-chip" :class="statusMeta[currentTask.status].className">
          {{ statusMeta[currentTask.status].label }}
        </span>
      </div>
      <div class="header-meta">
        <span><el-icon><Calendar /></el-icon> 截止时间：{{ currentTask.deadline }}</span>
        <span v-if="currentTask.totalScore"><el-icon><Check /></el-icon> 总分：{{ currentTask.totalScore }}</span>
        <span v-if="currentTask.allowLateSubmit"><el-icon><Clock /></el-icon> 允许迟交</span>
      </div>
    </div>

    <div class="detail-grid">
      <main class="detail-main">
        <article class="content-card">
          <div class="card-title">
            <el-icon><Document /></el-icon>
            <h2>任务说明</h2>
          </div>
          <p class="summary">{{ currentTask.summary }}</p>
          <ul class="requirement-list">
            <li v-for="item in currentTask.requirements" :key="item">
              <span class="dot"></span>
              {{ item }}
            </li>
          </ul>
          <section v-if="taskAttachments.length" class="task-attachment-section">
            <h3>任务附件</h3>
            <div class="task-attachment-list">
              <button v-for="resource in taskAttachments" :key="resource.id" class="task-attachment-card" type="button" @click="openLinkedResourcePreview(resource)">
                <el-icon><Document /></el-icon>
                <span><strong>{{ resourceTitle(resource) }}</strong><em>{{ resourceTypeName(resource) }} · {{ formatFileSize(resource.fileSize) }}</em></span>
              </button>
            </div>
          </section>
        </article>
      </main>

      <aside class="detail-side">
        <article class="submit-card">
          <div class="card-title">
            <el-icon><UploadFilled /></el-icon>
            <h2>{{ sideTitle }}</h2>
          </div>

          <template v-if="taskMode === 'exam'">
            <div class="task-action-panel">
              <strong>进入测验后按试卷要求作答</strong>
              <span>提交后需等待教师发布成绩，成绩发布前不计入成绩分析。</span>
            </div>
            <RouterLink class="primary-action primary-link primary" :to="`/student/tasks/${currentTask.id}/quiz`">
              进入测验
            </RouterLink>
          </template>

          <template v-else-if="taskMode === 'checkin'">
            <div class="task-action-panel">
              <strong>当前任务为签到</strong>
              <span>点击确认后会记录你的签到提交时间。</span>
            </div>
            <button class="primary-action success" type="button" :disabled="isSubmitDisabled" @click="handleSubmit">
              {{ primaryActionLabel }}
            </button>
          </template>

          <template v-else-if="taskMode === 'reading'">
            <div class="linked-resource-list">
              <button
                v-for="resource in linkedResources"
                :key="resource.id"
                class="linked-resource-card"
                type="button"
                @click="openLinkedResourcePreview(resource)"
              >
                <strong>{{ resourceTitle(resource) }}</strong>
                <span>{{ resourceTypeName(resource) }} · {{ formatFileSize(resource.fileSize) }}</span>
              </button>
              <div v-if="!linkedResources.length" class="task-action-panel">
                <strong>暂无关联资源</strong>
                <span>请按教师在任务说明中的要求完成阅读。</span>
              </div>
            </div>
            <el-input v-model="submitText" type="textarea" :rows="3" placeholder="可填写阅读备注（选填）" />
            <button class="primary-action success" type="button" :disabled="isSubmitDisabled" @click="handleSubmit">
              {{ primaryActionLabel }}
            </button>
          </template>

          <template v-else-if="taskMode === 'video'">
            <video
              v-if="firstVideoResource"
              ref="taskVideoElementRef"
              class="task-video-player"
              :src="resolveResourceUrl(firstVideoResource.fileUrl)"
              controls
              playsinline
              preload="metadata"
              @play="handleTaskVideoPlay"
              @timeupdate="handleTaskVideoTimeUpdate"
              @seeking="handleTaskVideoSeeking"
              @seeked="handleTaskVideoSeeked"
              @pause="handleTaskVideoPause"
              @ended="handleTaskVideoEnded"
            ></video>
            <div v-else class="task-action-panel">
              <strong>暂无可播放视频</strong>
              <span>请按教师在任务说明中的要求完成观看。</span>
            </div>
            <div v-if="linkedResources.length" class="linked-resource-list compact">
              <button
                v-for="resource in linkedResources"
                :key="resource.id"
                class="linked-resource-card"
                type="button"
                @click="openLinkedResourcePreview(resource)"
              >
                <strong>{{ resourceTitle(resource) }}</strong>
                <span>{{ resourceTypeName(resource) }} · {{ formatFileSize(resource.fileSize) }}</span>
              </button>
            </div>
            <el-input v-model="submitText" type="textarea" :rows="3" placeholder="可填写观看备注（选填）" />
            <button class="primary-action success" type="button" :disabled="isSubmitDisabled" @click="handleSubmit">
              {{ primaryActionLabel }}
            </button>
          </template>

          <template v-else>
            <template v-if="currentSubmission">
              <div class="submitted-summary">
                <div class="submitted-summary-head">
                  <el-icon><Check /></el-icon>
                  <span>已提交</span>
                  <span class="submitted-time" v-if="currentSubmission.submitAt">
                    {{ formatSubmittedTime(currentSubmission.submitAt) }}
                  </span>
                </div>
                <div v-if="currentSubmission.submitFileUrl" class="submitted-file-row">
                  <el-icon><Document /></el-icon>
                  <a
                    :href="resolveResourceUrl(currentSubmission.submitFileUrl)"
                    target="_blank"
                    rel="noreferrer"
                  >
                    {{ currentSubmission.submitFileName || '查看已提交附件' }}
                  </a>
                </div>
                <div
                  v-if="currentSubmission.submitText"
                  class="submitted-text"
                >{{ currentSubmission.submitText }}</div>
                <div v-if="currentSubmission.teacherComment" class="submitted-feedback">
                  <strong>教师批语：</strong>
                  <span>{{ currentSubmission.teacherComment }}</span>
                </div>
              </div>
              <button
                v-if="isSubmissionLocked && currentTask.status !== 'overdue'"
                class="primary-action"
                :class="statusMeta[currentTask.status].className"
                type="button"
                @click="enableResubmit"
              >
                重新提交
              </button>
            </template>
            <template v-else>
              <input
                ref="uploadInputRef"
                class="hidden-file-input"
                type="file"
                accept=".py,.doc,.docx,.pdf,.zip,.ppt,.pptx,.xls,.xlsx,.png,.jpg,.jpeg"
                @change="handleFileChange"
              />
              <button class="upload-box" type="button" :disabled="uploadingFile" @click="openFilePicker">
                <el-icon><UploadFilled /></el-icon>
                <strong>{{ uploadingFile ? '上传中...' : '点击选择文件' }}</strong>
                <span>支持作业文档、压缩包、课件和图片</span>
              </button>
              <div v-if="uploadedFile" class="uploaded-file-card">
                <div>
                  <strong>{{ uploadedFile.fileName }}</strong>
                  <span>{{ formatFileSize(uploadedFile.fileSize) }} · {{ uploadedFile.fileUrl }}</span>
                </div>
                <button type="button" @click="removeUploadedFile">移除</button>
              </div>
              <el-input
                v-model="submitText"
                type="textarea"
                :rows="4"
                placeholder="输入提交内容（可与附件一起提交）"
                style="margin-top: 12px;"
              />
              <button
                class="primary-action"
                :class="statusMeta[currentTask.status].className"
                type="button"
                :disabled="isSubmitDisabled"
                @click="handleSubmit"
              >
                {{ primaryActionLabel }}
              </button>
            </template>
          </template>
        </article>
      </aside>
    </div>
  </section>

  <section v-else class="task-detail-page">
    <div class="detail-header">
      <RouterLink class="back-link" to="/student/tasks">
        <el-icon><ArrowLeft /></el-icon>
        返回任务中心
      </RouterLink>
      <div style="padding: 40px 0; text-align: center; color: var(--text-secondary);">
        <p>任务不存在</p>
      </div>
    </div>
  </section>
  <el-dialog
    v-model="resourcePreviewVisible"
    :title="activePreviewResource ? resourceTitle(activePreviewResource) : '资源预览'"
    width="960px"
    class="task-resource-preview-dialog"
  >
    <section v-if="activePreviewResource" class="task-resource-preview-stage">
      <video
        v-if="isVideoCourseResource(activePreviewResource) && activePreviewResourceUrl"
        class="task-resource-video-preview"
        :src="activePreviewResourceUrl"
        controls
        playsinline
        preload="metadata"
      />
      <img
        v-else-if="isImageCourseResource(activePreviewResource) && activePreviewResourceUrl"
        class="task-resource-image-preview"
        :src="activePreviewResourceUrl"
        :alt="resourceTitle(activePreviewResource)"
      />
      <iframe
        v-else-if="canRenderPreviewFrame"
        class="task-resource-frame"
        :src="activePreviewResourceUrl"
        :title="resourceTitle(activePreviewResource)"
      />
      <div v-else-if="resourcePreviewLoading" class="task-resource-placeholder">
        <el-icon><Document /></el-icon>
        <strong>{{ activePreviewResource.fileName }}</strong>
        <span>正在生成 Office 在线预览</span>
      </div>
      <div v-else-if="canRenderPreviewOffice" class="task-office-preview">
        <article v-if="resourcePreviewData?.previewType === 'DOCX'" class="task-word-page">
          <h2>{{ resourcePreviewData.title || resourceTitle(activePreviewResource) }}</h2>
          <p v-for="(paragraph, index) in resourcePreviewData.paragraphs" :key="`${paragraph}-${index}`">{{ paragraph }}</p>
        </article>
        <div v-else class="task-ppt-deck">
          <article v-for="slide in resourcePreviewData?.slides" :key="slide.number" class="task-ppt-slide">
            <div class="task-ppt-number">{{ slide.number }}</div>
            <h2>{{ slide.title }}</h2>
            <ul>
              <li v-for="(line, index) in slide.lines.slice(1)" :key="`${slide.number}-${index}`">{{ line }}</li>
            </ul>
          </article>
        </div>
      </div>
      <div v-else class="task-resource-placeholder">
        <el-icon><Document /></el-icon>
        <strong>{{ activePreviewResource.fileName }}</strong>
        <span>{{ resourcePreviewMessage }}</span>
      </div>
    </section>
    <template #footer>
      <el-button @click="resourcePreviewVisible = false">关闭</el-button>
      <el-button type="primary" :icon="Document" :disabled="!activePreviewResourceUrl" @click="openActivePreviewOriginal">打开原文件</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.task-detail-page {
  --primary-color: #1a62ff;
  --success-color: #00c48c;
  --warning-color: #ff7d00;
  --danger-color: #f53f3f;
  --text-main: #1d2129;
  --text-regular: #4e5969;
  --text-secondary: #86909c;
  --border-light: #f2f3f5;
  --bg-white: #ffffff;
  --bg-soft: #f7f8fa;
  --card-shadow: 0 4px 16px rgba(0, 0, 0, 0.03);

  display: flex;
  flex-direction: column;
  gap: 20px;
  color: var(--text-main);
}

.detail-header,
.content-card,
.submit-card,
.feedback-card {
  background: var(--bg-white);
  border: 1px solid var(--border-light);
  border-radius: 18px;
  box-shadow: var(--card-shadow);
}

.detail-header {
  padding: 24px 28px;
}

.back-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 18px;
  color: var(--text-regular);
  font-size: 14px;
  text-decoration: none;
}

.title-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
}

.eyebrow {
  margin: 0 0 8px;
  color: var(--primary-color);
  font-size: 13px;
  font-weight: 600;
}

h1,
h2,
h3,
p {
  margin: 0;
}

h1 {
  font-size: 26px;
  line-height: 1.25;
}

.status-chip {
  flex-shrink: 0;
  padding: 7px 12px;
  border-radius: 999px;
  font-size: 13px;
  font-weight: 700;
}

.status-chip.warning,
.primary-action.warning {
  color: #ffffff;
  background: var(--warning-color);
}

.status-chip.primary,
.primary-action.primary {
  color: #ffffff;
  background: var(--primary-color);
}

.status-chip.success,
.primary-action.success {
  color: #ffffff;
  background: var(--success-color);
}

.status-chip.danger,
.primary-action.danger {
  color: #ffffff;
  background: var(--danger-color);
}

.header-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  margin-top: 18px;
  color: var(--text-secondary);
  font-size: 13px;
}

.header-meta span,
.card-title {
  display: flex;
  align-items: center;
  gap: 8px;
}

.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 360px;
  gap: 20px;
}

.detail-main,
.detail-side {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.task-attachment-section {
  margin-top: 22px;
  padding-top: 20px;
  border-top: 1px solid var(--border-light);
}

.task-attachment-section h3 {
  margin: 0 0 12px;
  color: var(--text-main);
  font-size: 15px;
}

.task-attachment-list {
  display: grid;
  gap: 10px;
}

.task-attachment-card {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 56px;
  padding: 10px 12px;
  border: 1px solid var(--border-light);
  border-radius: 10px;
  font: inherit;
  text-align: left;
  cursor: pointer;
  color: var(--text-main);
  background: #f8fbff;
  text-decoration: none;
}

.task-attachment-card:hover {
  border-color: var(--primary-color);
  background: #f0fbf9;
}

.task-attachment-card .el-icon {
  flex-shrink: 0;
  color: var(--primary-color);
  font-size: 20px;
}

.task-attachment-card span {
  display: grid;
  min-width: 0;
  gap: 4px;
}

.task-attachment-card strong,
.task-attachment-card em {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-attachment-card strong {
  font-size: 14px;
}

.task-attachment-card em {
  color: var(--text-secondary);
  font-size: 12px;
  font-style: normal;
}
.content-card,
.submit-card,
.feedback-card {
  padding: 24px;
}

.card-title {
  margin-bottom: 18px;
}

.card-title h2 {
  font-size: 18px;
}

.card-title .el-icon {
  color: var(--primary-color);
}

.summary {
  color: var(--text-regular);
  font-size: 14px;
  line-height: 1.8;
}

.requirement-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin: 22px 0 0;
  padding: 0;
  list-style: none;
}

.requirement-list li {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  color: var(--text-main);
  font-size: 14px;
}

.dot {
  width: 8px;
  height: 8px;
  flex-shrink: 0;
  margin-top: 6px;
  border-radius: 50%;
  background: var(--primary-color);
}

.resource-list,
.attachment-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.resource-item,
.attachment-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px;
  border-radius: 12px;
  background: var(--bg-soft);
}

.resource-icon {
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  flex-shrink: 0;
  border-radius: 12px;
  color: var(--primary-color);
  background: #eef3ff;
}

.resource-item h3,
.attachment-item h3 {
  color: var(--text-main);
  font-size: 14px;
}

.resource-item p,
.attachment-item p,
.feedback-card p {
  margin-top: 4px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
}

.icon-btn {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  margin-left: auto;
  border: 1px solid #e5e6eb;
  border-radius: 10px;
  color: var(--text-regular);
  background: #ffffff;
  cursor: pointer;
}

.hidden-file-input {
  display: none;
}
.upload-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 150px;
  width: 100%;
  border: 1px dashed #c9d8ff;
  border-radius: 14px;
  color: var(--primary-color);
  background: #f7f9ff;
  cursor: pointer;
  transition: all 0.2s ease;
}

.upload-box:hover {
  border-color: var(--primary-color);
  background: #f0f4ff;
}

.upload-box:disabled {
  cursor: not-allowed;
  opacity: 0.75;
}

.upload-box .el-icon {
  margin-bottom: 10px;
  font-size: 32px;
}

.upload-box strong {
  color: var(--text-main);
  font-size: 15px;
}

.upload-box span {
  margin-top: 6px;
  color: var(--text-secondary);
  font-size: 12px;
}


.uploaded-file-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 12px;
  padding: 12px;
  border-radius: 12px;
  background: var(--bg-soft);
}

.uploaded-file-card div {
  min-width: 0;
}

.uploaded-file-card strong,
.uploaded-file-card span {
  display: block;
}

.uploaded-file-card strong {
  overflow: hidden;
  color: var(--text-main);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.uploaded-file-card span {
  margin-top: 4px;
  overflow: hidden;
  color: var(--text-secondary);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.uploaded-file-card button {
  flex-shrink: 0;
  border: none;
  color: var(--danger-color);
  background: transparent;
  cursor: pointer;
  font-weight: 700;
}

.task-action-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 16px;
  border: 1px solid #e5e6eb;
  border-radius: 12px;
  width: 100%;
  font: inherit;
  text-align: left;
  cursor: pointer;
  background: var(--bg-soft);
}

.task-action-panel strong {
  color: var(--text-main);
  font-size: 14px;
}

.task-action-panel span {
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
}

.linked-resource-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 12px;
}

.linked-resource-list.compact {
  margin-top: 12px;
}

.linked-resource-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px;
  border: 1px solid #e5e6eb;
  border-radius: 12px;
  width: 100%;
  font: inherit;
  text-align: left;
  cursor: pointer;
  color: inherit;
  background: #ffffff;
  text-decoration: none;
}

.linked-resource-card:hover {
  border-color: var(--primary-color);
}

.linked-resource-card strong {
  overflow: hidden;
  color: var(--text-main);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.linked-resource-card span {
  color: var(--text-secondary);
  font-size: 12px;
}


.task-resource-preview-stage {
  min-height: 520px;
  border: 1px solid var(--border-light);
  border-radius: 12px;
  overflow: hidden;
  background: #f8fbff;
}

.task-resource-frame,
.task-resource-video-preview,
.task-resource-image-preview {
  display: block;
  width: 100%;
  height: min(70vh, 620px);
  min-height: 520px;
  border: 0;
  background: #ffffff;
}

.task-resource-video-preview {
  background: #0f172a;
  object-fit: contain;
}

.task-resource-image-preview {
  padding: 16px;
  box-sizing: border-box;
  object-fit: contain;
}

.task-office-preview {
  height: min(70vh, 620px);
  min-height: 520px;
  overflow-y: auto;
  padding: 24px;
  box-sizing: border-box;
  background: #eef3f8;
}

.task-word-page,
.task-ppt-slide {
  max-width: 760px;
  margin: 0 auto 18px;
  padding: 28px 32px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.06);
}

.task-word-page h2,
.task-ppt-slide h2 {
  margin: 0 0 18px;
  color: var(--text-main);
  font-size: 22px;
  line-height: 1.35;
}

.task-word-page p {
  margin: 0 0 12px;
  color: var(--text-regular);
  font-size: 15px;
  line-height: 1.85;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.task-ppt-deck {
  display: grid;
  gap: 18px;
}

.task-ppt-slide {
  position: relative;
  min-height: 300px;
}

.task-ppt-number {
  position: absolute;
  top: 18px;
  right: 22px;
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: #eff6ff;
  color: var(--primary-color);
  font-weight: 800;
}

.task-ppt-slide ul {
  display: grid;
  gap: 10px;
  margin: 0;
  padding-left: 20px;
  color: var(--text-regular);
  font-size: 15px;
  line-height: 1.7;
}

.task-resource-placeholder {
  min-height: 520px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 24px;
  text-align: center;
  color: var(--text-secondary);
}

.task-resource-placeholder .el-icon {
  font-size: 46px;
  color: var(--primary-color);
}

.task-resource-placeholder strong {
  max-width: 100%;
  overflow-wrap: anywhere;
  color: var(--text-main);
  font-size: 18px;
}

:global(.task-resource-preview-dialog .el-dialog) {
  max-width: calc(100vw - 32px);
  border-radius: 12px;
}

:global(.task-resource-preview-dialog .el-dialog__body) {
  padding: 18px 20px;
  background: #f8fbff;
}
.task-video-player {
  width: 100%;
  margin-bottom: 12px;
  border-radius: 12px;
  background: #0f172a;
}

.primary-link {
  display: grid;
  place-items: center;
  color: #ffffff;
  text-decoration: none;
}

/* 已提交内容摘要 */
.submitted-summary {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
  border-radius: 12px;
  background: var(--bg-soft);
  border: 1px solid var(--border-light);
}
.submitted-summary-head {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--success-color);
  font-size: 14px;
  font-weight: 600;
}
.submitted-summary-head .submitted-time {
  margin-left: auto;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 400;
}
.submitted-file-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--text-regular);
  word-break: break-all;
}
.submitted-file-row a {
  color: var(--primary-color);
  text-decoration: none;
}
.submitted-file-row a:hover { text-decoration: underline; }
.submitted-text {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 13px;
  line-height: 1.6;
  color: var(--text-regular);
  background: #ffffff;
  border: 1px solid var(--border-light);
  border-radius: 8px;
  padding: 10px 12px;
}
.submitted-feedback {
  font-size: 13px;
  color: var(--text-regular);
  background: #fffbe6;
  border-radius: 8px;
  padding: 10px 12px;
  border: 1px solid #ffe58f;
}
.primary-action {
  width: 100%;
  height: 42px;
  margin: 16px 0;
  border: none;
  border-radius: 12px;
  font-size: 15px;
  font-weight: 700;
  cursor: pointer;
}

.attachment-item {
  align-items: flex-start;
}

.attachment-item .el-icon {
  margin-top: 2px;
  color: var(--primary-color);
}

.feedback-card {
  background: linear-gradient(135deg, #ffffff, #f8fbff);
}

.feedback-card .card-title .el-icon {
  color: var(--warning-color);
}

@media (max-width: 1100px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .task-office-preview { padding: 14px; min-height: 420px; }
  .task-word-page,
  .task-ppt-slide { padding: 20px; }
  .task-resource-frame,
  .task-resource-video-preview,
  .task-resource-image-preview,
  .task-resource-placeholder { min-height: 420px; }
  .detail-header,
  .content-card,
  .submit-card,
  .feedback-card {
    padding: 18px;
  }

  .title-row {
    flex-direction: column;
  }

  h1 {
    font-size: 22px;
  }
}
</style>



