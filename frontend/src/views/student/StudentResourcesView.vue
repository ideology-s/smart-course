<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import {
  Collection,
  Download,
  Files,
  FolderOpened,
  Loading as LoadingIcon,
  Reading,
  Search,
  Document,
  VideoPlay
} from '@element-plus/icons-vue'
import { createVideoLog, getResourcePreview, getResources } from '../../api/resources'
import type { CourseResource as ApiResource, ResourcePreview } from '../../api/resources'
import { useUserStore } from '../../stores/user'

type ResourceType = 'all' | 'ppt' | 'doc' | 'code' | 'video'

interface DisplayResource {
  id: number
  title: string
  course: string
  chapter: string
  type: Exclude<ResourceType, 'all'>
  teacher: string
  size: string
  uploadTime: string
  description: string
  fileUrl: string
  fileName: string
  durationSeconds: number
  resourceType: string
  mimeType: string
  previewStatus: string
}

const userStore = useUserStore()
const activeType = ref<ResourceType>('all')
const activeCourse = ref('全部课程')
const searchText = ref('')
const loading = ref(true)
const resources = ref<DisplayResource[]>([])

const typeFilters = [
  { label: '全部资料', value: 'all' },
  { label: 'PPT 课件', value: 'ppt' },
  { label: '文档资料', value: 'doc' },
  { label: '代码附件', value: 'code' },
  { label: '视频资源', value: 'video' },
] as const

const courses = ref<string[]>(['全部课程'])

const resourceTypeMap: Record<string, Exclude<ResourceType, 'all'>> = {
  PPT: 'ppt',
  PDF: 'doc',
  DOC: 'doc',
  CODE: 'code',
  LINK: 'doc',
  VIDEO: 'video',
}

function formatFileSize(bytes: number): string {
  if (!bytes) return ''
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
}

function resolveResourceUrl(url?: string): string {
  if (!url) return ''
  const apiBase = import.meta.env.VITE_API_BASE_URL || ''
  const withApiBase = (path: string) => apiBase ? `${apiBase.replace(/\/$/, '')}${path}` : path
  const withCurrentOrigin = (path: string) => `${window.location.origin}${path}`
  const withBackendOrigin = (path: string) => apiBase ? withApiBase(path) : withCurrentOrigin(path)
  if (/^(blob:|data:)/i.test(url)) return url
  if (/^https?:\/\//i.test(url)) {
    try {
      const parsed = new URL(url)
      if (parsed.pathname.startsWith('/uploads/')) return withBackendOrigin(`${parsed.pathname}${parsed.search}${parsed.hash}`)
    } catch {
      return url
    }
    return url
  }
  const normalizedUrl = url.startsWith('/') ? url : `/${url}`
  if (normalizedUrl.startsWith('/uploads/')) return withBackendOrigin(normalizedUrl)
  return withApiBase(normalizedUrl)
}

function mapResource(r: ApiResource): DisplayResource {
  return {
    id: r.id,
    title: r.resourceTitle,
    course: r.className || `班级 ${r.classId}`,
    chapter: '',
    type: resourceTypeMap[r.resourceType] || 'doc',
    teacher: r.uploaderName || `教师 ${r.uploaderId}`,
    size: r.fileSize ? formatFileSize(r.fileSize) : (r.durationSeconds ? `${Math.floor(r.durationSeconds / 60)}:${String(r.durationSeconds % 60).padStart(2, '0')}` : ''),
    uploadTime: r.createdAt ? r.createdAt.replace('T', ' ').substring(0, 16) : '',
    description: r.fileName || '',
    fileUrl: resolveResourceUrl(r.fileUrl),
    fileName: r.fileName || '',
    durationSeconds: r.durationSeconds || 0,
    resourceType: r.resourceType || '',
    mimeType: r.mimeType || '',
    previewStatus: r.previewStatus || 'READY',
  }
}

async function fetchResources() {
  loading.value = true
  try {
    const res = await getResources({ pageSize: 100 })
    resources.value = res.data.records.map(mapResource)
    const courseSet = new Set(resources.value.map((r) => r.course))
    courses.value = ['全部课程', ...courseSet]
  } catch {
    // handled by interceptor
  } finally {
    loading.value = false
  }
}

const resourceTypeMeta = {
  ppt: { label: 'PPT', icon: Reading, colorClass: 'bg-blue' },
  doc: { label: '文档', icon: Files, colorClass: 'bg-green' },
  code: { label: '代码', icon: Collection, colorClass: 'bg-orange' },
  video: { label: '视频', icon: VideoPlay, colorClass: 'bg-purple' },
}

const filteredResources = computed(() => {
  const keyword = searchText.value.trim()
  return resources.value.filter((resource) => {
    const matchesType = activeType.value === 'all' || resource.type === activeType.value
    const matchesCourse = activeCourse.value === '全部课程' || resource.course === activeCourse.value
    const matchesSearch =
      keyword === '' ||
      resource.title.includes(keyword) ||
      resource.course.includes(keyword) ||
      resource.description.includes(keyword)
    return matchesType && matchesCourse && matchesSearch
  })
})

const resourceStats = computed(() => ({
  total: resources.value.length,
  ppt: resources.value.filter((item) => item.type === 'ppt').length,
}))

const latestResources = computed(() => resources.value.slice(0, 3))

function handleDownload(resource: DisplayResource) {
  if (!resource.fileUrl) return
  const link = document.createElement('a')
  link.href = resource.fileUrl
  link.target = '_blank'
  link.download = resource.description || resource.title
  document.body.appendChild(link)
  link.click()
  link.remove()
}


const documentDialogVisible = ref(false)
const activeDocumentResource = ref<DisplayResource | null>(null)
const documentPreviewLoading = ref(false)
const documentPreview = ref<ResourcePreview | null>(null)
const documentPreviewError = ref('')

const activeDocumentUrl = computed(() => activeDocumentResource.value?.fileUrl || '')

function isOfficeResource(resource?: DisplayResource | null) {
  if (!resource) return false
  return ['PPT', 'DOC'].includes(resource.resourceType) || /\.(docx?|pptx?)$/i.test(resource.fileName)
}

function isPdfResource(resource?: DisplayResource | null) {
  if (!resource) return false
  return resource.resourceType === 'PDF' || resource.mimeType === 'application/pdf' || /\.pdf$/i.test(resource.fileName)
}

function isImageResource(resource?: DisplayResource | null) {
  if (!resource) return false
  return resource.resourceType === 'IMAGE' || resource.mimeType.startsWith('image/') || /\.(png|jpe?g|gif|webp|bmp)$/i.test(resource.fileName)
}

function isTextResource(resource?: DisplayResource | null) {
  if (!resource) return false
  return resource.resourceType === 'CODE' || resource.mimeType.startsWith('text/') || /\.(txt|md|java|py|js|ts|css|html|json|xml)$/i.test(resource.fileName)
}

const canRenderDocumentFrame = computed(() => {
  const resource = activeDocumentResource.value
  return !!activeDocumentUrl.value && (isPdfResource(resource) || isTextResource(resource))
})

const canRenderDocumentOfficePreview = computed(() => {
  const preview = documentPreview.value
  return !!preview && (preview.previewType === 'DOCX' || preview.previewType === 'PPTX')
})

const documentPreviewMessage = computed(() => {
  const resource = activeDocumentResource.value
  if (!resource?.fileUrl) return '该资源暂未上传文件'
  if (documentPreviewLoading.value) return '正在生成 Office 在线预览'
  if (documentPreviewError.value) return documentPreviewError.value
  if (isOfficeResource(resource)) return documentPreview.value?.message || '当前 Office 文件暂无可渲染内容，可下载查看'
  return '当前资源暂不支持内嵌预览，可下载查看'
})

async function loadDocumentOfficePreview(resource = activeDocumentResource.value) {
  documentPreview.value = null
  documentPreviewError.value = ''
  if (!resource || !isOfficeResource(resource)) return
  documentPreviewLoading.value = true
  try {
    const res = await getResourcePreview(resource.id)
    documentPreview.value = res.data
    if (!['DOCX', 'PPTX'].includes(res.data.previewType)) {
      documentPreviewError.value = res.data.message || '当前 Office 文件暂无可渲染内容，可下载查看'
    }
  } catch {
    documentPreviewError.value = 'Office 在线预览生成失败，请下载查看'
  } finally {
    documentPreviewLoading.value = false
  }
}

function openDocumentPreview(resource: DisplayResource) {
  activeDocumentResource.value = resource
  documentPreview.value = null
  documentPreviewError.value = ''
  documentDialogVisible.value = true
  void loadDocumentOfficePreview(resource)
}
const videoDialogVisible = ref(false)
const activeVideoResource = ref<DisplayResource | null>(null)
const videoElementRef = ref<HTMLVideoElement | null>(null)
const videoSessionId = ref(`resource-${Date.now()}-${Math.random().toString(16).slice(2)}`)
const lastVideoSecond = ref(0)
const lastFlushAt = ref(0)
const seekingFromSecond = ref<number | null>(null)

function currentStudentId() {
  const id = userStore.state.user?.id
  return typeof id === 'number' ? id : Number(id || 0)
}

async function flushVideoLog(actionType: string, endSecond?: number) {
  const resource = activeVideoResource.value
  const video = videoElementRef.value
  const studentId = currentStudentId()
  if (!resource || !video || !studentId) return
  const current = Math.max(0, Math.floor(endSecond ?? (video.currentTime || 0)))
  const start = actionType === 'SEEK' ? current : Math.max(0, Math.floor(lastVideoSecond.value))
  const end = Math.max(start, current)
  const watchedSeconds = actionType === 'SEEK' ? 0 : Math.max(0, end - start)
  if (watchedSeconds === 0 && !['SEEK', 'END'].includes(actionType)) return
  lastVideoSecond.value = current
  lastFlushAt.value = Date.now()
  try {
    await createVideoLog({
      resourceId: resource.id,
      studentId,
      playStartSecond: start,
      playEndSecond: end,
      watchedSeconds,
      actionType,
      clientSessionId: videoSessionId.value,
    })
  } catch {
    // 观看日志不打断学生播放。
  }
}

async function flushVideoSeekLog(actionType: 'SEEK' | 'REPLAY', startSecond: number, endSecond: number, currentSecond: number) {
  const resource = activeVideoResource.value
  const studentId = currentStudentId()
  if (!resource || !studentId) return
  lastVideoSecond.value = Math.max(0, Math.floor(currentSecond))
  lastFlushAt.value = Date.now()
  try {
    await createVideoLog({
      resourceId: resource.id,
      studentId,
      playStartSecond: Math.max(0, Math.floor(startSecond)),
      playEndSecond: Math.max(0, Math.floor(endSecond)),
      watchedSeconds: 0,
      actionType,
      clientSessionId: videoSessionId.value,
    })
  } catch {
    // 观看日志不打断学生播放。
  }
}
function openResource(resource: DisplayResource) {
  if (resource.type !== 'video') {
    openDocumentPreview(resource)
    return
  }
  if (!resource.fileUrl) return
  activeVideoResource.value = resource
  videoSessionId.value = `resource-${resource.id}-${Date.now()}-${Math.random().toString(16).slice(2)}`
  lastVideoSecond.value = 0
  lastFlushAt.value = 0
  seekingFromSecond.value = null
  videoDialogVisible.value = true
  nextTick(() => {
    const video = videoElementRef.value
    if (video) video.currentTime = 0
  })
}

function handleVideoPlay() {
  const video = videoElementRef.value
  if (!video) return
  lastVideoSecond.value = Math.floor(video.currentTime || 0)
  lastFlushAt.value = Date.now()
}

function handleVideoTimeUpdate() {
  const video = videoElementRef.value
  if (!video || Date.now() - lastFlushAt.value < 10000) return
  void flushVideoLog('PLAY')
}

function handleVideoSeeking() {
  const video = videoElementRef.value
  if (!video) return
  seekingFromSecond.value = Math.floor(lastVideoSecond.value || video.currentTime || 0)
}

function handleVideoSeeked() {
  const video = videoElementRef.value
  if (!video) return
  const nextSecond = Math.floor(video.currentTime || 0)
  const fromSecond = seekingFromSecond.value
  if (fromSecond != null && Math.abs(nextSecond - fromSecond) > 2) {
    if (nextSecond > fromSecond) {
      void flushVideoSeekLog('SEEK', fromSecond, nextSecond, nextSecond)
    } else {
      void flushVideoSeekLog('REPLAY', nextSecond, fromSecond, nextSecond)
    }
  } else {
    lastVideoSecond.value = nextSecond
  }
  seekingFromSecond.value = null
}

function handleVideoPause() {
  void flushVideoLog('PAUSE')
}

function handleVideoEnded() {
  void flushVideoLog('END')
}

function handleVideoDialogClosed() {
  void flushVideoLog('PAUSE')
  activeVideoResource.value = null
}

onUnmounted(() => {
  void flushVideoLog('PAUSE')
})
onMounted(fetchResources)
</script>

<template>
  <section class="wenshu-resource-container">
    
    <header class="resource-dashboard">
      <div class="dashboard-intro">
        <h1 class="page-title">课程资源库</h1>
        <p class="page-desc">获取教师上传的最新课件、实验文档与拓展学习视频。</p>
      </div>

      <div class="stats-grid">
        <div class="stat-card">
          <div class="stat-icon primary-light"><el-icon><FolderOpened /></el-icon></div>
          <div class="stat-info">
            <span class="stat-val">{{ resourceStats.total }}</span>
            <span class="stat-lbl">全部资料</span>
          </div>
        </div>
        <div class="stat-card">
          <div class="stat-icon blue-light"><el-icon><Reading /></el-icon></div>
          <div class="stat-info">
            <span class="stat-val">{{ resourceStats.ppt }}</span>
            <span class="stat-lbl">课件总量</span>
          </div>
        </div>
      </div>
    </header>

    <div class="resource-toolbar">
      <div class="segmented-control" aria-label="资源类型筛选">
        <button
          v-for="type in typeFilters"
          :key="type.value"
          type="button"
          class="segment-btn"
          :class="{ 'is-active': activeType === type.value }"
          @click="activeType = type.value"
        >
          {{ type.label }}
        </button>
      </div>

      <el-input v-model="searchText" class="capsule-search" placeholder="搜索资料名称、课程或章节" clearable>
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
    </div>

    <div class="resource-content-layout">
      
      <main class="resource-list-wrapper">
        <div v-if="loading" class="loading-state">
          <el-icon class="is-loading" :size="20"><LoadingIcon /></el-icon>
          <span class="loading-text">资料加载中…</span>
        </div>
        <template v-else>
          <article
            v-for="resource in filteredResources"
            :key="resource.id"
            class="modern-resource-card"
          >
          <div class="resource-icon-box" :class="resourceTypeMeta[resource.type].colorClass">
            <el-icon :size="24"><component :is="resourceTypeMeta[resource.type].icon" /></el-icon>
          </div>

          <div class="resource-main-content">
            <div class="resource-title-row">
              <h2 class="resource-title">{{ resource.title }}</h2>
              <span class="type-badge">{{ resourceTypeMeta[resource.type].label }}</span>
            </div>
            
            <p class="resource-desc">{{ resource.description }}</p>
            
            <div class="resource-meta-row">
              <span class="meta-item">{{ resource.course }}</span>
              <span v-if="resource.chapter" class="divider">/</span>
              <span v-if="resource.chapter" class="meta-item">{{ resource.chapter }}</span>
              <span class="divider">/</span>
              <span class="meta-item"><el-icon><Document /></el-icon> {{ resource.size }}</span>
              <span class="divider">/</span>
              <span class="meta-item">{{ resource.uploadTime }} 更新</span>
            </div>
          </div>

          <div class="resource-action-area">
            <div class="teacher-info">
              <span>上传者</span>
              <strong>{{ resource.teacher }}</strong>
            </div>
            <button class="action-btn ghost" type="button" @click="openResource(resource)">
              <el-icon><component :is="resource.type === 'video' ? VideoPlay : Download" /></el-icon> {{ resource.type === 'video' ? '开始学习' : '在线预览' }}
            </button>
          </div>
        </article>

          <div v-if="filteredResources.length === 0" class="empty-state">
            <img src="https://api.dicebear.com/7.x/shapes/svg?seed=emptyFile&backgroundColor=f4f6f9" alt="Empty" class="empty-img"/>
            <h3 class="empty-title">没有找到相关资料</h3>
            <p class="empty-desc">换个关键词或取消类型筛选试试看。</p>
          </div>
        </template>
      </main>

      <aside class="resource-sidebar">
        
        <section class="modern-card side-panel">
          <h3 class="panel-heading">课程筛选</h3>
          <div class="course-pill-list">
            <button
              v-for="course in courses"
              :key="course"
              type="button"
              class="course-pill"
              :class="{ 'is-active': activeCourse === course }"
              @click="activeCourse = course"
            >
              {{ course }}
            </button>
          </div>
        </section>

        <section class="modern-card side-panel">
          <h3 class="panel-heading">最近上传</h3>
          <div class="latest-timeline">
            <div v-for="resource in latestResources" :key="resource.id" class="latest-item">
              <div class="latest-icon" :class="resourceTypeMeta[resource.type].colorClass">
                <el-icon><component :is="resourceTypeMeta[resource.type].icon" /></el-icon>
              </div>
              <div class="latest-info">
                <strong>{{ resource.title }}</strong>
                <p>{{ resource.uploadTime.split(' ')[0] }} · {{ resource.course }}</p>
              </div>
            </div>
          </div>
        </section>

      </aside>
    </div>

    <el-dialog
      v-model="documentDialogVisible"
      :title="activeDocumentResource?.title || '资源预览'"
      width="960px"
      class="student-resource-preview-dialog"
    >
      <section v-if="activeDocumentResource" class="student-preview-stage">
        <img
          v-if="isImageResource(activeDocumentResource) && activeDocumentUrl"
          class="student-image-preview"
          :src="activeDocumentUrl"
          :alt="activeDocumentResource.title"
        />
        <iframe
          v-else-if="canRenderDocumentFrame"
          class="student-resource-frame"
          :src="activeDocumentUrl"
          :title="activeDocumentResource.title"
        />
        <div v-else-if="documentPreviewLoading" class="student-doc-placeholder">
          <el-icon><Document /></el-icon>
          <strong>{{ activeDocumentResource.fileName }}</strong>
          <span>正在生成 Office 在线预览</span>
        </div>
        <div v-else-if="canRenderDocumentOfficePreview" class="student-office-preview">
          <article v-if="documentPreview?.previewType === 'DOCX'" class="student-word-page">
            <h2>{{ documentPreview.title || activeDocumentResource.title }}</h2>
            <p v-for="(paragraph, index) in documentPreview.paragraphs" :key="`${paragraph}-${index}`">{{ paragraph }}</p>
          </article>
          <div v-else class="student-ppt-deck">
            <article v-for="slide in documentPreview?.slides" :key="slide.number" class="student-ppt-slide">
              <div class="student-ppt-number">{{ slide.number }}</div>
              <h2>{{ slide.title }}</h2>
              <ul>
                <li v-for="(line, index) in slide.lines.slice(1)" :key="`${slide.number}-${index}`">{{ line }}</li>
              </ul>
            </article>
          </div>
        </div>
        <div v-else class="student-doc-placeholder">
          <el-icon><Document /></el-icon>
          <strong>{{ activeDocumentResource.fileName }}</strong>
          <span>{{ documentPreviewMessage }}</span>
        </div>
      </section>
      <template #footer>
        <el-button @click="documentDialogVisible = false">关闭</el-button>
        <el-button type="primary" :icon="Download" :disabled="!activeDocumentResource?.fileUrl" @click="activeDocumentResource && handleDownload(activeDocumentResource)">下载资源</el-button>
      </template>
    </el-dialog>
    <el-dialog
      v-model="videoDialogVisible"
      :title="activeVideoResource?.title || '视频学习'"
      width="960px"
      class="student-video-dialog"
      @closed="handleVideoDialogClosed"
    >
      <div v-if="activeVideoResource" class="video-learning-panel">
        <video
          ref="videoElementRef"
          class="learning-video"
          :src="activeVideoResource.fileUrl"
          controls
          playsinline
          preload="metadata"
          @play="handleVideoPlay"
          @timeupdate="handleVideoTimeUpdate"
          @seeking="handleVideoSeeking"
          @seeked="handleVideoSeeked"
          @pause="handleVideoPause"
          @ended="handleVideoEnded"
        />
        <div class="video-learning-meta">
          <span>{{ activeVideoResource.course }}</span>
          <span>{{ activeVideoResource.fileName }}</span>
        </div>
      </div>
    </el-dialog>
  </section>
</template>

<style scoped>
/* =========== 核心设计系统变量 (全站绝对统一) =========== */
.wenshu-resource-container {
  --primary-color: #1A62FF;
  --primary-hover: #0D50E6;
  --success-color: #00C48C;
  --warning-color: #FF7D00;
  --purple-color: #7B61FF;
  --text-main: #1D2129;
  --text-regular: #4E5969;
  --text-secondary: #86909C;
  --border-light: #F2F3F5;
  --bg-white: #FFFFFF;
  --card-shadow: 0 4px 20px rgba(0, 0, 0, 0.03);
  --card-hover-shadow: 0 10px 30px rgba(0, 0, 0, 0.06);

  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
}

/* =========== 1. 顶部数据看板区 =========== */
.resource-dashboard {
  background: var(--bg-white);
  border-radius: 20px;
  padding: 24px 32px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: var(--card-shadow);
  border: 1px solid var(--border-light);
  gap: 24px;
}

.dashboard-intro { flex: 1; }
.page-title { margin: 0 0 8px 0; font-size: 22px; font-weight: 700; color: var(--text-main); }
.page-desc { margin: 0; font-size: 14px; color: var(--text-secondary); line-height: 1.5; }

.stats-grid { display: flex; gap: 16px; }
.stat-card {
  display: flex; align-items: center; gap: 12px;
  padding: 16px 20px; background: #F7F8FA; border-radius: 16px;
  min-width: 130px; border: 1px solid transparent; transition: 0.3s;
}
.stat-card:hover {
  background: var(--bg-white); border-color: #E5E6EB; box-shadow: 0 4px 12px rgba(0,0,0,0.03);
}

.stat-icon {
  width: 40px; height: 40px; border-radius: 12px;
  display: flex; align-items: center; justify-content: center; font-size: 20px;
}
.primary-light { background: #F0F4FF; color: var(--primary-color); }
.blue-light { background: #E8F4FF; color: #0E73FF; }
.warning-light { background: #FFF7E8; color: var(--warning-color); }

.stat-info { display: flex; flex-direction: column; }
.stat-val { font-size: 24px; font-weight: 800; color: var(--text-main); line-height: 1; margin-bottom: 4px; }
.stat-lbl { font-size: 12px; color: var(--text-secondary); }

/* =========== 2. 工具栏 =========== */
.resource-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
}

.segmented-control {
  display: flex; background: #F2F3F5; padding: 4px; border-radius: 14px; overflow-x: auto;
}
.segment-btn {
  border: none; background: transparent; padding: 8px 20px; border-radius: 10px;
  font-size: 14px; font-weight: 500; color: var(--text-regular); cursor: pointer; transition: 0.3s;
  white-space: nowrap;
}
.segment-btn:hover { color: var(--text-main); }
.segment-btn.is-active {
  background: var(--bg-white); color: var(--primary-color); font-weight: 600;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
}

.capsule-search { width: 280px; }
.capsule-search :deep(.el-input__wrapper) {
  border-radius: 20px; background-color: var(--bg-white); box-shadow: none;
  border: 1px solid var(--border-light); height: 40px; padding: 0 16px; transition: 0.3s;
}
.capsule-search :deep(.el-input__wrapper.is-focus) {
  border-color: var(--primary-color); box-shadow: 0 0 0 3px rgba(26, 98, 255, 0.1);
}

/* =========== 3. 主体内容布局 =========== */
.resource-content-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 20px;
  flex: 1;
  overflow: hidden;
}

/* 左侧卡片列表 */
.resource-list-wrapper {
  display: flex; flex-direction: column; gap: 16px;
  overflow-y: auto; padding-right: 6px; padding-bottom: 20px;
}
.resource-list-wrapper::-webkit-scrollbar { width: 5px; }
.resource-list-wrapper::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.modern-resource-card {
  display: flex; align-items: center; gap: 20px;
  background: var(--bg-white); border-radius: 16px; padding: 20px 24px;
  box-shadow: var(--card-shadow); border: 1px solid var(--border-light);
  transition: all 0.25s; position: relative;
}
.modern-resource-card:hover {
  transform: translateY(-2px); box-shadow: var(--card-hover-shadow); border-color: #E5E6EB;
}

/* 类型图标 */
.resource-icon-box {
  width: 56px; height: 56px; border-radius: 14px;
  display: flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.bg-blue { background: linear-gradient(135deg, #F0F4FF, #D6E4FF); color: var(--primary-color); }
.bg-green { background: linear-gradient(135deg, #E6FFF7, #A3FFE0); color: var(--success-color); }
.bg-purple { background: linear-gradient(135deg, #F6F3FF, #E8E3FF); color: var(--purple-color); }
.bg-orange { background: linear-gradient(135deg, #FFF7E8, #FFE6C2); color: var(--warning-color); }

/* 中间内容 */
.resource-main-content { flex: 1; display: flex; flex-direction: column; justify-content: center; }

.resource-title-row { display: flex; align-items: center; gap: 10px; margin-bottom: 6px; }
.resource-title { margin: 0; font-size: 16px; font-weight: 600; color: var(--text-main); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 400px; }

.type-badge { font-size: 11px; padding: 2px 8px; border-radius: 6px; font-weight: 600; background: #F2F3F5; color: var(--text-regular); }
.resource-desc { margin: 0 0 10px 0; font-size: 13px; color: var(--text-regular); line-height: 1.5; }

.resource-meta-row { display: flex; align-items: center; gap: 8px; font-size: 12px; color: var(--text-secondary); }
.resource-meta-row .divider { color: #E5E6EB; }
.meta-item { display: flex; align-items: center; gap: 4px; }

/* 右侧操作 */
.resource-action-area { display: flex; align-items: center; gap: 24px; flex-shrink: 0; }
.teacher-info { display: flex; flex-direction: column; align-items: flex-end; gap: 4px; }
.teacher-info span { font-size: 11px; color: var(--text-secondary); }
.teacher-info strong { font-size: 14px; color: var(--text-main); font-weight: 600; }

.action-btn.ghost {
  background: #F0F4FF; color: var(--primary-color); border: none;
  padding: 10px 18px; border-radius: 10px; font-size: 13px; font-weight: 600;
  cursor: pointer; display: flex; align-items: center; gap: 6px; transition: 0.3s;
}
.action-btn.ghost:hover { background: #E0EAFF; color: var(--primary-hover); transform: translateY(-1px); }

/* 加载状态 */
.loading-state {
  flex: 1;
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 260px;
  color: var(--text-secondary);
  font-size: 14px;
}
.loading-state .el-icon {
  color: var(--primary-color);
}
.loading-text {
  letter-spacing: 0.5px;
}

/* 空状态 */
.empty-state {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center;
  background: var(--bg-white); border-radius: 20px; min-height: 260px; border: 1px solid var(--border-light);
}
.empty-img { width: 100px; height: 100px; margin-bottom: 12px; opacity: 0.8; }
.empty-title { margin: 0 0 8px 0; font-size: 16px; color: var(--text-main); }
.empty-desc { margin: 0; font-size: 13px; color: var(--text-secondary); }

/* =========== 4. 右侧边栏 =========== */
.resource-sidebar {
  display: flex; flex-direction: column; gap: 20px; overflow-y: auto; padding-right: 4px; padding-bottom: 20px;
}
.resource-sidebar::-webkit-scrollbar { width: 4px; }
.resource-sidebar::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.modern-card.side-panel {
  background: var(--bg-white); border-radius: 16px; padding: 24px;
  box-shadow: var(--card-shadow); border: 1px solid var(--border-light);
}

.panel-heading { margin: 0 0 16px 0; font-size: 16px; font-weight: 700; color: var(--text-main); }

/* 课程标签筛选 */
.course-pill-list { display: flex; flex-wrap: wrap; gap: 10px; }
.course-pill {
  padding: 8px 14px; border: 1px solid var(--border-light); border-radius: 8px;
  background: #F7F8FA; color: var(--text-regular); font-size: 13px; font-weight: 500;
  cursor: pointer; transition: 0.25s; text-align: left; flex-grow: 1;
}
.course-pill:hover { background: var(--bg-white); border-color: #DCE5FF; color: var(--primary-color); }
.course-pill.is-active { background: #F0F4FF; color: var(--primary-color); border-color: transparent; font-weight: 600; }

/* 最近上传时间线 */
.latest-timeline { display: flex; flex-direction: column; gap: 16px; }
.latest-item { display: flex; align-items: center; gap: 12px; padding: 8px 0; border-bottom: 1px solid #F7F8FA; }
.latest-item:last-child { border-bottom: none; padding-bottom: 0; }

.latest-icon {
  width: 36px; height: 36px; border-radius: 10px; display: flex; align-items: center; justify-content: center; font-size: 16px;
}
.latest-info { display: flex; flex-direction: column; gap: 4px; }
.latest-info strong { font-size: 13px; color: var(--text-main); line-height: 1.3; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.latest-info p { margin: 0; font-size: 11px; color: var(--text-secondary); }

/* =========== 响应式 =========== */
@media (max-width: 1024px) {
  .resource-content-layout { grid-template-columns: 1fr; }
  .resource-sidebar { flex-direction: row; flex-wrap: wrap; }
  .side-panel { flex: 1; min-width: 300px; }
}

@media (max-width: 768px) {
  .resource-dashboard { flex-direction: column; align-items: stretch; gap: 16px; }
  .stats-grid { overflow-x: auto; }
  .resource-toolbar { flex-direction: column; align-items: stretch; }
  .capsule-search { width: 100%; }
  .segmented-control { overflow-x: auto; }
  .modern-resource-card { flex-direction: column; align-items: stretch; gap: 16px; }
  .resource-action-area { flex-direction: row; justify-content: space-between; }
  .resource-icon-box { display: none; /* 移动端隐藏大图标以节省空间 */ }
  .student-office-preview { padding: 14px; min-height: 420px; }
  .student-word-page,
  .student-ppt-slide { padding: 20px; }
  .student-resource-frame,
  .student-image-preview,
  .student-doc-placeholder { min-height: 420px; }}



.student-preview-stage {
  min-height: 520px;
  border: 1px solid var(--border-light);
  border-radius: 12px;
  overflow: hidden;
  background: #f8fbff;
}

.student-resource-frame,
.student-image-preview {
  display: block;
  width: 100%;
  height: min(70vh, 620px);
  min-height: 520px;
  border: 0;
  background: #ffffff;
}

.student-image-preview {
  padding: 16px;
  box-sizing: border-box;
  object-fit: contain;
}

.student-office-preview {
  height: min(70vh, 620px);
  min-height: 520px;
  overflow-y: auto;
  padding: 24px;
  box-sizing: border-box;
  background: #eef3f8;
}

.student-word-page,
.student-ppt-slide {
  max-width: 760px;
  margin: 0 auto 18px;
  padding: 28px 32px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.06);
}

.student-word-page h2,
.student-ppt-slide h2 {
  margin: 0 0 18px;
  color: var(--text-main);
  font-size: 22px;
  line-height: 1.35;
}

.student-word-page p {
  margin: 0 0 12px;
  color: var(--text-regular);
  font-size: 15px;
  line-height: 1.85;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.student-ppt-deck {
  display: grid;
  gap: 18px;
}

.student-ppt-slide {
  position: relative;
  min-height: 300px;
}

.student-ppt-number {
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

.student-ppt-slide ul {
  display: grid;
  gap: 10px;
  margin: 0;
  padding-left: 20px;
  color: var(--text-regular);
  font-size: 15px;
  line-height: 1.7;
}

.student-doc-placeholder {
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

.student-doc-placeholder .el-icon {
  font-size: 46px;
  color: var(--primary-color);
}

.student-doc-placeholder strong {
  max-width: 100%;
  overflow-wrap: anywhere;
  color: var(--text-main);
  font-size: 18px;
}

:global(.student-resource-preview-dialog .el-dialog) {
  max-width: calc(100vw - 32px);
  border-radius: 12px;
}

:global(.student-resource-preview-dialog .el-dialog__body) {
  padding: 18px 20px;
  background: #f8fbff;
}
.video-learning-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.learning-video {
  width: 100%;
  max-height: 62vh;
  border-radius: 12px;
  background: #0f172a;
  object-fit: contain;
}

.video-learning-meta {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  color: var(--text-secondary);
  font-size: 13px;
}

:global(.student-video-dialog .el-dialog) {
  border-radius: 12px;
}
</style>
