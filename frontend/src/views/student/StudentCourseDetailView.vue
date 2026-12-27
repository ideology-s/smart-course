<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import {
  ArrowLeft,
  Check,
  Clock,
  Document,
  Files,
  Reading,
  VideoPlay,
  Aim,
  List,
} from '@element-plus/icons-vue'
import { getCourseOutline } from '../../api/student'
import { createVideoLog } from '../../api/resources'
import type { CourseOutline } from '../../api/student'

type ContentMode = 'video' | 'ppt' | 'resource'
type VideoItem = CourseOutline['videos'][number]
type ResourceItem = CourseOutline['resources'][number]
type TaskItem = CourseOutline['tasks'][number]

interface CatalogNode {
  id: number | null
  title: string
  videos: VideoItem[]
  ppts: ResourceItem[]
  resources: ResourceItem[]
  tasks: TaskItem[]
}

const route = useRoute()
const loading = ref(true)
const outline = ref<CourseOutline | null>(null)
const activeVideoId = ref<number | null>(null)
const activeResourceId = ref<number | null>(null)
const activeMode = ref<ContentMode>('video')
const resourceVideoElementRef = ref<HTMLVideoElement | null>(null)
const resourceVideoSessionId = ref('')
const resourceVideoLastSecond = ref(0)
const resourceVideoLastFlushAt = ref(0)
const resourceVideoSeekingFromSecond = ref<number | null>(null)
const resourceVideoEnded = ref(false)

const resourceTypeIcons: Record<string, typeof VideoPlay> = {
  VIDEO: VideoPlay,
  PPT: Reading,
  PDF: Document,
  DOC: Files,
  CODE: List,
  LINK: Aim,
}

const resourceTypeLabels: Record<string, string> = {
  VIDEO: '视频',
  PPT: '课件',
  PDF: '文档',
  DOC: '文档',
  CODE: '代码',
  LINK: '链接',
}

async function fetchOutline() {
  const classId = Number(route.params.id || route.params.courseId)
  if (!classId) return
  loading.value = true
  try {
    const res = await getCourseOutline(classId)
    outline.value = res.data
    const lessonId = Number(route.params.lessonId || 0)
    if (lessonId && res.data.videos.some(video => video.id === lessonId)) {
      activeVideoId.value = lessonId
      activeMode.value = 'video'
    } else if (res.data.videos.length > 0) {
      activeVideoId.value = res.data.videos[0].id
      activeMode.value = 'video'
    }
    const firstResource = res.data.resources.find(resource => isPptResource(resource)) ?? res.data.resources[0]
    if (firstResource) {
      activeResourceId.value = firstResource.id
    }
  } catch {
    // handled by interceptor
  } finally {
    loading.value = false
  }
}

const courseName = computed(() => {
  if (!outline.value) return ''
  const info = outline.value.course.courseInfo
  return (info?.courseName as string) || outline.value.course.className
})

const currentVideo = computed(() => {
  if (!outline.value) return null
  return outline.value.videos.find(v => v.id === activeVideoId.value) ?? outline.value.videos[0]
})

const pptResources = computed(() => outline.value?.resources.filter(isPptResource) ?? [])
const currentResource = computed(() => {
  if (!outline.value) return null
  const pool = activeMode.value === 'ppt' ? pptResources.value : outline.value.resources
  return pool.find(resource => resource.id === activeResourceId.value) ?? pool[0] ?? null
})

const contentTabs = computed(() => [
  { mode: 'video' as ContentMode, label: '课程视频', count: outline.value?.videos.length ?? 0, icon: VideoPlay },
  { mode: 'ppt' as ContentMode, label: 'PPT课件', count: pptResources.value.length, icon: Reading },
  { mode: 'resource' as ContentMode, label: '全部资源', count: outline.value?.resources.length ?? 0, icon: Files },
])

const catalogNodes = computed<CatalogNode[]>(() => {
  if (!outline.value) return []
  const rawNodes = Array.isArray(outline.value.course.courseInfo?.catalogNodes)
    ? outline.value.course.courseInfo.catalogNodes as Array<{ id?: number; title?: string }>
    : []
  const nodes = rawNodes.map((node, index) => ({
    id: node.id ?? null,
    title: node.title || `第 ${index + 1} 章`,
    videos: [] as VideoItem[],
    ppts: [] as ResourceItem[],
    resources: [] as ResourceItem[],
    tasks: [] as TaskItem[],
  }))
  const fallback: CatalogNode = {
    id: null,
    title: '整门课程',
    videos: [],
    ppts: [],
    resources: [],
    tasks: [],
  }

  const findNode = (catalogNodeId?: number | null, chapterTitle?: string | null) => {
    const byId = catalogNodeId == null ? undefined : nodes.find(node => node.id === catalogNodeId)
    if (byId) return byId
    const normalizedChapter = (chapterTitle || '').trim()
    if (normalizedChapter) {
      const byTitle = nodes.find(node => node.title === normalizedChapter || normalizedChapter.includes(node.title) || node.title.includes(normalizedChapter))
      if (byTitle) return byTitle
    }
    return fallback
  }

  for (const video of outline.value.videos) {
    findNode(video.catalogNodeId, video.chapterTitle).videos.push(video)
  }
  for (const resource of outline.value.resources) {
    const node = findNode(resource.catalogNodeId, resource.chapterTitle)
    if (isPptResource(resource)) node.ppts.push(resource)
    else node.resources.push(resource)
  }
  for (const task of outline.value.tasks) {
    findNode(task.catalogNodeId, task.chapterTitle).tasks.push(task)
  }

  const visibleNodes = nodes.filter(node => node.videos.length || node.ppts.length || node.resources.length || node.tasks.length)
  if (fallback.videos.length || fallback.ppts.length || fallback.resources.length || fallback.tasks.length) {
    visibleNodes.push(fallback)
  }
  return visibleNodes
})

function isPptResource(resource: ResourceItem): boolean {
  return resource.type === 'PPT' || /\.(ppt|pptx)$/i.test(resource.fileName || '')
}

function isVideoResource(resource: ResourceItem | null): boolean {
  return !!resource && (resource.type === 'VIDEO' || /\.(mp4|webm|ogg|mov|m4v)$/i.test(resource.fileName || resource.fileUrl || ''))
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

function resetResourceVideoTracking() {
  const resource = currentResource.value
  resourceVideoSessionId.value = resource && isVideoResource(resource) ? 'course-resource-' + resource.id + '-' + Date.now() + '-' + Math.random().toString(16).slice(2) : ''
  resourceVideoLastSecond.value = 0
  resourceVideoLastFlushAt.value = 0
  resourceVideoSeekingFromSecond.value = null
  resourceVideoEnded.value = false
}

async function flushResourceVideoLog(actionType: string, endSecond?: number) {
  const resource = currentResource.value
  const video = resourceVideoElementRef.value
  const studentId = getCurrentStudentId()
  if (!resource || !isVideoResource(resource) || !video || !studentId) return
  if (!resourceVideoSessionId.value) resetResourceVideoTracking()
  const current = Math.max(0, Math.floor(endSecond ?? (video.currentTime || 0)))
  const start = actionType === 'SEEK' ? current : Math.max(0, Math.floor(resourceVideoLastSecond.value))
  const end = Math.max(start, current)
  const watchedSeconds = actionType === 'SEEK' ? 0 : Math.max(0, end - start)
  if (watchedSeconds === 0 && !['SEEK', 'END'].includes(actionType)) return
  resourceVideoLastSecond.value = current
  resourceVideoLastFlushAt.value = Date.now()
  if (actionType !== 'END') {
    resourceVideoEnded.value = false
  }
  try {
    await createVideoLog({
      resourceId: resource.id,
      studentId,
      playStartSecond: start,
      playEndSecond: end,
      watchedSeconds,
      actionType,
      clientSessionId: resourceVideoSessionId.value,
    })
  } catch {
    // 学习追踪失败不影响继续播放。
  }
}


async function flushResourceVideoSeekLog(actionType: 'SEEK' | 'REPLAY', startSecond: number, endSecond: number, currentSecond: number) {
  const resource = currentResource.value
  const studentId = getCurrentStudentId()
  if (!resource || !isVideoResource(resource) || !studentId) return
  if (!resourceVideoSessionId.value) resetResourceVideoTracking()
  resourceVideoLastSecond.value = Math.max(0, Math.floor(currentSecond))
  resourceVideoLastFlushAt.value = Date.now()
  resourceVideoEnded.value = false
  try {
    await createVideoLog({
      resourceId: resource.id,
      studentId,
      playStartSecond: Math.max(0, Math.floor(startSecond)),
      playEndSecond: Math.max(0, Math.floor(endSecond)),
      watchedSeconds: 0,
      actionType,
      clientSessionId: resourceVideoSessionId.value,
    })
  } catch {
    // 学习追踪失败不影响继续播放。
  }
}
function handleResourceVideoPlay() {
  const video = resourceVideoElementRef.value
  if (!video) return
  if (!resourceVideoSessionId.value) resetResourceVideoTracking()
  resourceVideoLastSecond.value = Math.floor(video.currentTime || 0)
  resourceVideoLastFlushAt.value = Date.now()
  resourceVideoEnded.value = false
}

function handleResourceVideoTimeUpdate() {
  const video = resourceVideoElementRef.value
  if (!video || Date.now() - resourceVideoLastFlushAt.value < 10000) return
  void flushResourceVideoLog('PLAY')
}

function handleResourceVideoSeeking() {
  const video = resourceVideoElementRef.value
  if (!video) return
  resourceVideoSeekingFromSecond.value = Math.floor(resourceVideoLastSecond.value || video.currentTime || 0)
}

function handleResourceVideoSeeked() {
  const video = resourceVideoElementRef.value
  if (!video) return
  const nextSecond = Math.floor(video.currentTime || 0)
  const fromSecond = resourceVideoSeekingFromSecond.value
  if (fromSecond != null && Math.abs(nextSecond - fromSecond) > 2) {
    if (nextSecond > fromSecond) {
      void flushResourceVideoSeekLog('SEEK', fromSecond, nextSecond, nextSecond)
    } else {
      void flushResourceVideoSeekLog('REPLAY', nextSecond, fromSecond, nextSecond)
    }
  } else {
    resourceVideoLastSecond.value = nextSecond
  }
  resourceVideoSeekingFromSecond.value = null
  resourceVideoEnded.value = false
}

function handleResourceVideoPause() {
  if (resourceVideoElementRef.value?.ended || resourceVideoEnded.value) return
  void flushResourceVideoLog('PAUSE')
}

function handleResourceVideoEnded() {
  resourceVideoEnded.value = true
  void flushResourceVideoLog('END')
}

function selectVideo(video: VideoItem) {
  if (isVideoResource(currentResource.value)) void flushResourceVideoLog('PAUSE')
  activeMode.value = 'video'
  activeVideoId.value = video.id
}

function selectResource(resource: ResourceItem) {
  const current = currentResource.value
  if (current && isVideoResource(current) && current.id !== resource.id) void flushResourceVideoLog('PAUSE')
  activeMode.value = isPptResource(resource) ? 'ppt' : 'resource'
  activeResourceId.value = resource.id
  resetResourceVideoTracking()
}
function switchMode(mode: ContentMode) {
  if (activeMode.value !== mode && isVideoResource(currentResource.value)) void flushResourceVideoLog('PAUSE')
  activeMode.value = mode
  if (mode === 'video' && !currentVideo.value && outline.value?.videos[0]) {
    activeVideoId.value = outline.value.videos[0].id
  }
  if (mode === 'ppt' && pptResources.value.length > 0 && !pptResources.value.some(resource => resource.id === activeResourceId.value)) {
    activeResourceId.value = pptResources.value[0].id
  }
  if (mode === 'resource' && outline.value?.resources.length && !outline.value.resources.some(resource => resource.id === activeResourceId.value)) {
    activeResourceId.value = outline.value.resources[0].id
  }
}

function openResource(resource: ResourceItem | null) {
  if (!resource?.fileUrl || isVideoResource(resource)) return
  window.open(resolveResourceUrl(resource.fileUrl), '_blank', 'noopener,noreferrer')
}
function formatDuration(seconds: number | null): string {
  if (!seconds) return ''
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${m}:${String(s).padStart(2, '0')}`
}

function formatSize(bytes: number | null): string {
  if (!bytes) return ''
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
}

function statusLabel(status: string): string {
  switch (status) {
    case 'completed': return '已完成'
    case 'in-progress': return '学习中'
    case 'overdue': return '已逾期'
    default: return '待学习'
  }
}

function statusClass(status: string): string {
  switch (status) {
    case 'completed': return 'done'
    case 'in-progress': return 'learning'
    case 'overdue': return 'overdue'
    default: return 'todo'
  }
}

onMounted(fetchOutline)
watch(() => [route.params.id, route.params.courseId, route.params.lessonId], fetchOutline)
watch(() => activeResourceId.value, resetResourceVideoTracking)
onUnmounted(() => {
  void flushResourceVideoLog('PAUSE')
})
</script>

<template>
  <section v-if="loading" class="wenshu-lesson-container">
    <div style="padding: 60px 0; text-align: center; color: var(--text-secondary);">加载中...</div>
  </section>

  <section v-else-if="outline" class="wenshu-lesson-container">
    <header class="lesson-header modern-card">
      <div class="header-left">
        <RouterLink class="back-btn" to="/student/courses">
          <el-icon><ArrowLeft /></el-icon> 返回课程列表
        </RouterLink>
        <div class="divider"></div>
        <div class="course-meta">
          <h1 class="course-title">{{ courseName }}</h1>
          <span class="teacher-name">{{ outline.course.semester }}</span>
        </div>
      </div>

      <div class="header-right">
        <div class="progress-info">
          <span class="progress-label">视频</span>
          <span class="progress-val">{{ outline.videos.length }}</span>
        </div>
        <div class="progress-info">
          <span class="progress-label">资源</span>
          <span class="progress-val">{{ outline.resources.length }}</span>
        </div>
      </div>
    </header>

    <div class="lesson-layout-grid">
      <main class="lesson-main-area modern-card">
        <div class="toolbar-area">
          <div class="segmented-control" role="tablist" aria-label="课程内容切换">
            <button
              v-for="tab in contentTabs"
              :key="tab.mode"
              class="segment-btn"
              :class="{ 'is-active': activeMode === tab.mode }"
              type="button"
              @click="switchMode(tab.mode)"
            >
              <el-icon><component :is="tab.icon" /></el-icon>
              <span>{{ tab.label }}</span>
              <em>{{ tab.count }}</em>
            </button>
          </div>
        </div>

        <section v-if="activeMode === 'video' && currentVideo" class="content-panel video-panel">
          <div class="premium-video-stage">
            <div class="glass-play-btn">
              <el-icon><VideoPlay /></el-icon>
            </div>
            <div class="video-overlay-bottom">
              <h2 class="video-overlay-title">{{ currentVideo.title }}</h2>
              <p class="video-overlay-meta">
                <el-icon><Clock /></el-icon>
                <span v-if="currentVideo.durationSeconds">{{ formatDuration(currentVideo.durationSeconds) }}</span>
                <span v-if="currentVideo.chapterTitle"> · {{ currentVideo.chapterTitle }}</span>
              </p>
            </div>
          </div>

          <div class="current-lesson-info">
            <div class="info-text">
              <h2 class="lesson-title">{{ currentVideo.title }}</h2>
              <p class="lesson-desc">{{ currentVideo.description || currentVideo.fileName || '暂无描述' }}</p>
            </div>
            <div class="info-status">
              <div class="status-chip" :class="statusClass(currentVideo.status)">
                <el-icon v-if="currentVideo.status === 'completed'"><Check /></el-icon>
                <el-icon v-else-if="currentVideo.status === 'in-progress'"><Clock /></el-icon>
                <span>{{ statusLabel(currentVideo.status) }}</span>
              </div>
            </div>
          </div>
        </section>

        <section v-else-if="activeMode === 'video'" class="content-panel empty-content">
          <el-icon><VideoPlay /></el-icon>
          <p>暂无课程视频</p>
        </section>

        <section v-else-if="currentResource" class="content-panel resource-panel">
          <div v-if="isVideoResource(currentResource)" class="resource-video-stage">
            <video
              ref="resourceVideoElementRef"
              class="resource-video-player"
              :key="currentResource.id"
              :src="resolveResourceUrl(currentResource.fileUrl)"
              controls
              playsinline
              preload="metadata"
              @play="handleResourceVideoPlay"
              @timeupdate="handleResourceVideoTimeUpdate"
              @seeking="handleResourceVideoSeeking"
              @seeked="handleResourceVideoSeeked"
              @pause="handleResourceVideoPause"
              @ended="handleResourceVideoEnded"
            ></video>
          </div>
          <div v-else class="resource-stage">
            <div class="resource-file-icon">
              <el-icon><component :is="resourceTypeIcons[currentResource.type] || Document" /></el-icon>
            </div>
            <div class="resource-stage-copy">
              <span>{{ resourceTypeLabels[currentResource.type] || currentResource.type }}</span>
              <h2>{{ currentResource.title }}</h2>
              <p>{{ currentResource.fileName || '暂无文件名' }}</p>
            </div>
            <button class="resource-open-btn" type="button" :disabled="!currentResource.fileUrl" @click="openResource(currentResource)">
              打开资源
            </button>
          </div>

          <div class="resource-detail-grid">
            <div class="detail-cell">
              <span>所属章节</span>
              <strong>{{ currentResource.chapterTitle || '整门课程' }}</strong>
            </div>
            <div class="detail-cell">
              <span>文件大小</span>
              <strong>{{ formatSize(currentResource.fileSize) || '未知' }}</strong>
            </div>
            <div class="detail-cell">
              <span>资源类型</span>
              <strong>{{ resourceTypeLabels[currentResource.type] || currentResource.type }}</strong>
            </div>
          </div>
        </section>

        <section v-else class="content-panel empty-content">
          <el-icon><Document /></el-icon>
          <p>{{ activeMode === 'ppt' ? '暂无 PPT 课件' : '暂无课程资源' }}</p>
        </section>

        <section v-if="outline.tasks.length > 0" class="tasks-panel">
          <div class="panel-title-row">
            <h3>课程任务</h3>
            <span>{{ outline.tasks.length }} 项</span>
          </div>
          <RouterLink v-for="task in outline.tasks" :key="task.id" class="task-row" :to="`/student/tasks/${task.id}`">
            <div class="task-info">
              <strong>{{ task.title }}</strong>
              <span>{{ task.taskType }} · {{ task.deadlineAt ? task.deadlineAt.replace('T', ' ').substring(0, 16) : '无截止日期' }}</span>
            </div>
            <div class="task-status">
              <span :class="'status-' + task.status">{{ statusLabel(task.status) }}</span>
              <span v-if="task.score != null" class="task-score">{{ task.score }}分</span>
            </div>
          </RouterLink>
        </section>
      </main>

      <aside class="catalog-sidebar modern-card">
        <div class="catalog-header">
          <div>
            <h2 class="catalog-title">课程目录</h2>
            <p class="catalog-subtitle">按章节查看视频、课件和任务</p>
          </div>
          <span class="catalog-count">共 {{ catalogNodes.length }} 章</span>
        </div>

        <div class="catalog-scroll-area">
          <div v-if="catalogNodes.length === 0" class="catalog-empty">
            暂无课程目录
          </div>

          <div v-for="node in catalogNodes" :key="node.id ?? node.title" class="chapter-group">
            <div class="chapter-heading">
              <h3 class="chapter-title">{{ node.title }}</h3>
              <span>{{ node.videos.length + node.ppts.length + node.resources.length + node.tasks.length }} 项</span>
            </div>

            <div class="lesson-list">
              <button
                v-for="video in node.videos"
                :key="`video-${video.id}`"
                class="lesson-item"
                :class="{ 'is-active': activeMode === 'video' && video.id === activeVideoId }"
                type="button"
                @click="selectVideo(video)"
              >
                <div class="lesson-icon-box video-icon">
                  <el-icon><VideoPlay /></el-icon>
                </div>
                <div class="lesson-meta">
                  <strong class="lesson-name">{{ video.title }}</strong>
                  <span class="lesson-duration">
                    <span v-if="video.durationSeconds"><el-icon><Clock /></el-icon> {{ formatDuration(video.durationSeconds) }}</span>
                    <span v-else>课程视频</span>
                  </span>
                </div>
                <div class="lesson-status-icon">
                  <el-icon v-if="video.status === 'completed'" class="icon-success"><Check /></el-icon>
                  <div v-else-if="video.status === 'in-progress'" class="learning-dot"></div>
                </div>
              </button>

              <button
                v-for="resource in node.ppts"
                :key="`ppt-${resource.id}`"
                class="lesson-item"
                :class="{ 'is-active': activeMode === 'ppt' && resource.id === activeResourceId }"
                type="button"
                @click="selectResource(resource)"
              >
                <div class="lesson-icon-box ppt-icon">
                  <el-icon><Reading /></el-icon>
                </div>
                <div class="lesson-meta">
                  <strong class="lesson-name">{{ resource.title }}</strong>
                  <span class="lesson-duration">PPT课件 · {{ formatSize(resource.fileSize) || '未知大小' }}</span>
                </div>
              </button>

              <button
                v-for="resource in node.resources"
                :key="`resource-${resource.id}`"
                class="lesson-item"
                :class="{ 'is-active': activeMode === 'resource' && resource.id === activeResourceId }"
                type="button"
                @click="selectResource(resource)"
              >
                <div class="lesson-icon-box resource-icon">
                  <el-icon><component :is="resourceTypeIcons[resource.type] || Document" /></el-icon>
                </div>
                <div class="lesson-meta">
                  <strong class="lesson-name">{{ resource.title }}</strong>
                  <span class="lesson-duration">{{ resourceTypeLabels[resource.type] || resource.type }} · {{ formatSize(resource.fileSize) || '未知大小' }}</span>
                </div>
              </button>

              <RouterLink
                v-for="task in node.tasks"
                :key="`task-${task.id}`"
                class="lesson-item"
                :to="`/student/tasks/${task.id}`"
              >
                <div class="lesson-icon-box task-icon">
                  <el-icon><List /></el-icon>
                </div>
                <div class="lesson-meta">
                  <strong class="lesson-name">{{ task.title }}</strong>
                  <span class="lesson-duration">{{ task.taskType }} · {{ statusLabel(task.status) }}</span>
                </div>
              </RouterLink>
            </div>
          </div>
        </div>
      </aside>
    </div>
  </section>

  <section v-else class="wenshu-lesson-container">
    <div style="padding: 60px 0; text-align: center; color: var(--text-secondary);">课程不存在</div>
  </section>
</template>

<style scoped>
/* =========== 全局锁死原生滚动 =========== */
:global(body) {
  margin: 0; padding: 0; overflow: hidden; 
}

/* =========== 核心设计系统变量 =========== */
.wenshu-lesson-container {
  --primary-color: #1A62FF;
  --primary-hover: #0D50E6;
  --success-color: #00C48C;
  --warning-color: #FF7D00;
  --danger-color: #F53F3F;
  --text-main: #1D2129;
  --text-regular: #4E5969;
  --text-secondary: #86909C;
  --border-light: #F2F3F5;
  --bg-white: #FFFFFF;
  --bg-page: transparent;
  --card-shadow: 0 4px 20px rgba(0, 0, 0, 0.03);

  width: 100%;
  height: 100%; 
  display: flex;
  flex-direction: column;
  gap: 20px;
  overflow: hidden; /* 防止内部溢出挤大容器 */
}

/* 基础卡片规范 */
.modern-card {
  background: var(--bg-white);
  border-radius: 20px;
  box-shadow: var(--card-shadow);
  border: 1px solid var(--border-light);
}

/* =========== 1. 顶部导航区 =========== */
.lesson-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px 28px;
  flex-shrink: 0;
}

.header-left { display: flex; align-items: center; gap: 20px; }
.back-btn {
  display: flex; align-items: center; gap: 6px;
  color: var(--text-secondary); font-size: 14px; font-weight: 600;
  text-decoration: none; padding: 8px 12px; border-radius: 8px;
  background: #F7F8FA; transition: 0.3s;
}
.back-btn:hover { background: #F0F4FF; color: var(--primary-color); }

.divider { width: 1px; height: 24px; background: var(--border-light); }
.course-meta { display: flex; flex-direction: column; gap: 4px; }
.course-title { margin: 0; font-size: 18px; font-weight: 700; color: var(--text-main); }
.teacher-name { font-size: 12px; color: var(--text-secondary); }

.header-right { display: flex; flex-direction: column; align-items: flex-end; gap: 8px; width: 200px; }
.progress-info { display: flex; justify-content: space-between; width: 100%; font-size: 13px; font-weight: 600; }
.progress-label { color: var(--text-secondary); }
.progress-val { color: var(--primary-color); }
.course-progress-bar { width: 100%; }

/* =========== 2. 主体布局 =========== */
.lesson-layout-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 360px;
  gap: 20px;
  flex: 1;
  overflow: hidden; /* 保证内部不会撑破这个容器 */
}

/* --- 左侧主区 (禁止整体滚动，完全依赖弹性布局) --- */
.lesson-main-area {
  display: flex;
  flex-direction: column;
  overflow: hidden; /* 锁死左侧卡片的滚动条 */
}

.toolbar-area {
  padding: 16px 24px;
  border-bottom: 1px solid var(--border-light);
  flex-shrink: 0;
}

.segmented-control {
  display: inline-flex; background: #F2F3F5; padding: 4px; border-radius: 12px;
}
.segment-btn {
  border: none; background: transparent; padding: 8px 24px; border-radius: 8px;
  font-size: 14px; font-weight: 600; color: var(--text-regular); cursor: pointer;
  display: flex; align-items: center; gap: 6px; transition: 0.3s;
}
.segment-btn em {
  min-width: 20px;
  padding: 1px 6px;
  border-radius: 999px;
  background: rgba(134, 144, 156, 0.14);
  color: var(--text-secondary);
  font-style: normal;
  font-size: 12px;
}
.segment-btn:hover { color: var(--text-main); }
.segment-btn.is-active {
  background: var(--bg-white); color: var(--primary-color);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
}
.segment-btn.is-active em { background: #E8F0FF; color: var(--primary-color); }

.content-panel {
  flex: 1; /* 占据剩余全部空间 */
  padding: 24px;
  display: flex;
  flex-direction: column;
  gap: 20px;
  overflow: hidden; /* 防止内部内容溢出 */
}

.video-panel {}

.premium-video-stage {
  width: 100%;
  flex: 1; /* 播放器占据面板内除标题外的所有空间 */
  min-height: 0; /* 关键：允许 Flex 子项在需要时缩小，而不是撑开父容器 */
  background: linear-gradient(135deg, #0F172A 0%, #1E1B4B 100%);
  border-radius: 16px;
  position: relative;
  display: flex; align-items: center; justify-content: center;
  overflow: hidden;
  box-shadow: 0 10px 30px rgba(0,0,0,0.1);
}

.glass-play-btn {
  width: 80px; height: 80px; border-radius: 50%;
  background: rgba(255, 255, 255, 0.1); backdrop-filter: blur(8px);
  border: 1px solid rgba(255, 255, 255, 0.2);
  display: flex; align-items: center; justify-content: center;
  color: white; font-size: 36px; cursor: pointer; transition: 0.3s;
  z-index: 2;
}
.glass-play-btn:hover { background: rgba(255, 255, 255, 0.2); transform: scale(1.05); }

.video-overlay-bottom {
  position: absolute; bottom: 0; left: 0; right: 0;
  padding: 40px 24px 20px;
  background: linear-gradient(to top, rgba(0,0,0,0.8), transparent);
  color: white; z-index: 1;
}
.video-overlay-title { margin: 0 0 6px 0; font-size: 18px; font-weight: 600; }
.video-overlay-meta { margin: 0; font-size: 13px; color: rgba(255,255,255,0.7); display: flex; align-items: center; gap: 6px; }

/* 当前课时详情 */
.current-lesson-info {
  display: flex; justify-content: space-between; align-items: flex-start; gap: 20px;
  flex-shrink: 0; /* 防止底部文字区域被视频压缩 */
}
.info-text { flex: 1; }
.lesson-title { margin: 0 0 8px 0; font-size: 20px; font-weight: 700; color: var(--text-main); }
.lesson-desc { margin: 0; font-size: 14px; color: var(--text-regular); line-height: 1.6; }

.status-chip {
  display: flex; align-items: center; gap: 6px; padding: 6px 14px;
  border-radius: 8px; font-size: 13px; font-weight: 600;
}
.status-chip.done { background: #E6FFF7; color: var(--success-color); }
.status-chip.learning { background: #F0F4FF; color: var(--primary-color); }
.status-chip.todo { background: #F2F3F5; color: var(--text-secondary); }

.resource-panel {
  justify-content: space-between;
}

.resource-video-stage {
  flex: 1;
  min-height: 320px;
  border-radius: 16px;
  overflow: hidden;
  background: #0f172a;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.1);
}

.resource-video-player {
  display: block;
  width: 100%;
  height: 100%;
  min-height: 320px;
  max-height: min(62vh, 620px);
  background: #0f172a;
  object-fit: contain;
}

.resource-stage {
  flex: 1;
  min-height: 260px;
  display: grid;
  grid-template-columns: 88px minmax(0, 1fr) auto;
  align-items: center;
  gap: 24px;
  padding: 32px;
  border-radius: 16px;
  background:
    linear-gradient(135deg, rgba(26, 98, 255, 0.08), rgba(0, 196, 140, 0.08)),
    #F7F8FA;
}

.resource-file-icon {
  width: 88px;
  height: 88px;
  border-radius: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-white);
  color: var(--primary-color);
  font-size: 42px;
  box-shadow: 0 8px 18px rgba(29, 33, 41, 0.06);
}

.resource-stage-copy {
  min-width: 0;
}

.resource-stage-copy span {
  display: inline-flex;
  margin-bottom: 10px;
  color: var(--primary-color);
  font-size: 13px;
  font-weight: 700;
}

.resource-stage-copy h2 {
  margin: 0 0 8px;
  color: var(--text-main);
  font-size: 22px;
  font-weight: 800;
}

.resource-stage-copy p {
  margin: 0;
  color: var(--text-secondary);
  font-size: 14px;
  overflow-wrap: anywhere;
}

.resource-open-btn {
  border: none;
  border-radius: 10px;
  padding: 10px 18px;
  background: var(--primary-color);
  color: white;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
  transition: background 0.2s, transform 0.2s;
}

.resource-open-btn:hover:not(:disabled) {
  background: var(--primary-hover);
  transform: translateY(-1px);
}

.resource-open-btn:disabled {
  cursor: not-allowed;
  background: #C9CDD4;
}

.resource-detail-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  flex-shrink: 0;
}

.detail-cell {
  padding: 16px;
  border-radius: 12px;
  background: #F7F8FA;
}

.detail-cell span {
  display: block;
  margin-bottom: 6px;
  color: var(--text-secondary);
  font-size: 12px;
}

.detail-cell strong {
  color: var(--text-main);
  font-size: 14px;
  overflow-wrap: anywhere;
}

.empty-content {
  align-items: center;
  justify-content: center;
  color: var(--text-secondary);
}

.empty-content .el-icon {
  margin-bottom: 8px;
  font-size: 36px;
  color: #C9CDD4;
}

.empty-content p {
  margin: 0;
  font-size: 14px;
}

/* 课程简介面板 (内容较多，允许内部滚动) */
.intro-panel { 
  flex: 1; 
  padding: 32px 24px; 
  overflow-y: auto; 
}
.intro-panel::-webkit-scrollbar { width: 5px; }
.intro-panel::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.section-title { margin: 0 0 16px 0; font-size: 20px; font-weight: 700; color: var(--text-main); }
.intro-desc { font-size: 15px; color: var(--text-regular); line-height: 1.8; margin-bottom: 32px; }

.intro-cards-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 16px; }
.intro-card { padding: 20px; border-radius: 16px; display: flex; flex-direction: column; gap: 8px; }
.card-icon { font-size: 24px; margin-bottom: 4px; }
.primary-light { background: #F0F4FF; }
.primary-light .card-icon { color: var(--primary-color); }
.warning-light { background: #FFF7E8; }
.warning-light .card-icon { color: var(--warning-color); }
.success-light { background: #E6FFF7; }
.success-light .card-icon { color: var(--success-color); }
.intro-card strong { font-size: 15px; color: var(--text-main); }
.intro-card span { font-size: 13px; color: var(--text-regular); line-height: 1.5; }


/* --- 右侧目录区 --- */
.catalog-sidebar {
  display: flex; flex-direction: column; overflow: hidden;
}

.catalog-header {
  padding: 20px 24px; border-bottom: 1px solid var(--border-light);
  display: flex; justify-content: space-between; align-items: center;
  flex-shrink: 0;
}
.catalog-title { margin: 0; font-size: 16px; font-weight: 700; color: var(--text-main); }
.catalog-subtitle { margin: 4px 0 0; color: var(--text-secondary); font-size: 12px; }
.catalog-count { font-size: 12px; color: var(--text-secondary); background: #F2F3F5; padding: 2px 8px; border-radius: 10px; }

.section-divider {
  padding: 12px 0 8px;
  margin-top: 8px;
  border-top: 1px solid var(--border-light);
}
.section-divider span {
  font-size: 13px; font-weight: 600; color: var(--text-secondary);
}

.catalog-scroll-area {
  flex: 1; overflow-y: auto; padding: 16px;
}
.catalog-scroll-area::-webkit-scrollbar { width: 5px; }
.catalog-scroll-area::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.chapter-group { margin-bottom: 24px; }
.chapter-group:last-child { margin-bottom: 0; }
.chapter-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 0 4px 10px;
}
.chapter-title { margin: 0; font-size: 14px; font-weight: 700; color: var(--text-main); }
.chapter-heading span { flex-shrink: 0; color: var(--text-secondary); font-size: 12px; }

.lesson-list { display: flex; flex-direction: column; gap: 6px; }

.lesson-item {
  display: flex; align-items: center; gap: 12px; padding: 12px;
  border-radius: 12px; text-decoration: none; transition: 0.2s;
  background: transparent; border: 1px solid transparent;
  width: 100%;
  color: inherit;
  cursor: pointer;
  font: inherit;
  text-align: left;
}
.lesson-item:hover { background: #F7F8FA; }
.lesson-item.is-active { background: #F0F4FF; border-color: #DCE5FF; }

.lesson-icon-box {
  width: 32px; height: 32px; border-radius: 8px; background: #F2F3F5;
  color: var(--text-secondary); display: flex; align-items: center; justify-content: center; font-size: 16px; flex-shrink: 0;
}
.lesson-item.is-active .lesson-icon-box { background: var(--primary-color); color: white; }
.ppt-icon { background: #FFF7E8; color: var(--warning-color); }
.resource-icon { background: #F2F3F5; color: var(--text-secondary); }
.task-icon { background: #E6FFF7; color: var(--success-color); }

.lesson-meta { flex: 1; display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.lesson-name { font-size: 13px; font-weight: 600; color: var(--text-main); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.lesson-item.is-active .lesson-name { color: var(--primary-color); }
.lesson-duration { font-size: 11px; color: var(--text-secondary); display: flex; align-items: center; gap: 4px; }

.lesson-status-icon { width: 20px; display: flex; justify-content: center; }
.icon-success { color: var(--success-color); font-size: 16px; font-weight: bold; }
.learning-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--primary-color); }
.catalog-empty {
  padding: 32px 12px;
  color: var(--text-secondary);
  font-size: 14px;
  text-align: center;
}

/* =========== 任务列表 =========== */
.tasks-panel { border-top: 1px solid var(--border-light); padding: 20px 24px 24px; }
.panel-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.panel-title-row h3 { margin: 0; font-size: 16px; font-weight: 700; color: var(--text-main); }
.panel-title-row span { color: var(--text-secondary); font-size: 12px; }
.task-row {
  display: flex; align-items: center; justify-content: space-between;
  padding: 14px 16px; border-radius: 10px; margin-bottom: 8px;
  background: #F7F8FA; transition: 0.2s;
  color: inherit;
  text-decoration: none;
}
.task-row:hover { background: #F0F4FF; }
.task-info { display: flex; flex-direction: column; gap: 4px; }
.task-info strong { font-size: 14px; color: var(--text-main); }
.task-info span { font-size: 12px; color: var(--text-secondary); }
.task-status { display: flex; align-items: center; gap: 8px; font-size: 13px; font-weight: 600; }
.status-completed { color: var(--success-color); }
.status-in-progress { color: var(--primary-color); }
.status-overdue { color: var(--danger-color); }
.status-todo { color: var(--text-secondary); }
.task-score { color: var(--warning-color); font-size: 14px; }

/* =========== 响应式 =========== */
@media (max-width: 1024px) {
  .lesson-layout-grid { grid-template-columns: 1fr; }
  .catalog-sidebar { max-height: 400px; flex: none; }
}

@media (max-width: 768px) {
  .lesson-header { flex-direction: column; align-items: stretch; gap: 16px; }
  .header-right { width: 100%; align-items: flex-start; }
  .intro-cards-grid { grid-template-columns: 1fr; }
  .current-lesson-info { flex-direction: column; }
  .toolbar-area { overflow-x: auto; }
  .segmented-control { min-width: max-content; }
  .resource-stage { grid-template-columns: 1fr; text-align: center; justify-items: center; }
  .resource-detail-grid { grid-template-columns: 1fr; }
  .task-row { align-items: flex-start; flex-direction: column; gap: 10px; }
}
</style>

