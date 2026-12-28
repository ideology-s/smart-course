<script setup lang="ts">
import { computed, inject, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { useRoute, useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import KnowledgeScopeHint from '../../components/teacher/KnowledgeScopeHint.vue'
import KnowledgeTagInput from '../../components/teacher/KnowledgeTagInput.vue'
import type { UploadFile, UploadUserFile } from 'element-plus'
import {
  Delete,
  Document,
  Download,
  Edit,
  Plus,
  Refresh,
  Search,
  Upload,
  VideoPlay,
} from '@element-plus/icons-vue'
import {
  getResources,
  createResource as apiCreateResource,
  updateResource as apiUpdateResource,
  deleteResource as apiDeleteResource,
  getResourceTracking,
  getResourcePreview,
  type ResourcePreview,
  type ResourceTracking,
} from '../../api/resources'
import { teaching, scopedClasses } from '../../stores/teaching'
import type { CourseResource } from '../../api/resources'
import { getVideos, updateVideoKnowledge, type CourseVideo } from '../../api/videos'
import {
  useCourseKnowledge, changedKnowledgeIds, parseKnowledgeIds, queryKnowledgeIds, matchesKnowledge,
} from '../../stores/knowledgeHub'
import { confirmDanger } from '../../utils/confirm'
import { useUserStore } from '../../stores/user'

type ResourceType = 'PDF' | 'PPT' | 'WORD' | 'VIDEO' | 'IMAGE' | 'LINK' | 'CODE'
type PreviewMode = 'document' | 'video' | 'link' | 'image' | 'code'

interface TeachingResource {
  id: number
  key: string
  standaloneVideo: boolean
  title: string
  fileName: string
  fileUrl?: string
  mimeType?: string
  type: ResourceType
  classId: number
  courseId: number
  courseName: string
  catalogId: number | null
  catalogName: string
  visibleScope: string
  uploader: string
  fileSize: string
  duration: string
  knowledgeNodeIds: number[]
  previewMode: PreviewMode
  previewStatus: string
  downloadEnabled: boolean
  uploadTime: string
}

interface ResourceForm {
  courseId: number | null
  catalogId: number | null
  title: string
  type: ResourceType
  visibleScope: number[]
  downloadEnabled: boolean
  knowledgeNodeIds: number[]
}

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const userStore = useUserStore()
const router = useRouter()
const route = useRoute()

// ── 对接后端 API：状态 ──
const loading = ref(false)
const resources = ref<TeachingResource[]>([])
const saving = ref(false)
const batchClassId = ref<number>()
const uploadClasses = computed(() => teaching.classes.filter(cls => cls.status !== 'ARCHIVED'))
const selectedUploadClass = () => uploadClasses.value.find(cls => cls.id === teaching.classId)?.id
const classLabel = (id: number) => {
  const cls = teaching.classes.find(item => item.id === id)
  return cls ? [cls.className, cls.semester].filter(Boolean).join(' · ') : '未关联教学班'
}
const { confirmed, knowledgeNames, refreshKnowledge, validKnowledge } = useCourseKnowledge()
const batchKnowledge = ref<number[]>([])
const selectedKnowledge = ref<number[]>([])
watch(() => route.query.knowledgeNodeId, value => { selectedKnowledge.value = queryKnowledgeIds(value) }, { immediate: true })

function mapCourseResource(item: CourseResource | CourseVideo): TeachingResource {
  const standaloneVideo = 'title' in item
  const resource = 'resourceTitle' in item ? item : undefined
  const type = normalizeResourceType(resource?.resourceType ?? 'VIDEO', item.fileName || '', item.mimeType || '')
  const dateStr = item.createdAt ? item.createdAt.substring(0, 16).replace('T', ' ') : ''
  const catalog = catalogOptions.value.find(node => node.id === resource?.catalogNodeId)
  return {
    id: item.id,
    key: (standaloneVideo ? 'video:' : 'resource:') + item.id,
    standaloneVideo,
    title: (standaloneVideo ? item.title : item.resourceTitle) || '',
    fileName: item.fileName || '未上传文件',
    fileUrl: item.fileUrl || '',
    mimeType: item.mimeType || '',
    type,
    classId: item.classId,
    courseId: teaching.course!.id,
    courseName: teaching.course!.courseName,
    catalogId: resource?.catalogNodeId ?? null,
    catalogName: (standaloneVideo ? item.chapterTitle : catalog?.label) || '未关联目录',
    visibleScope: classLabel(item.classId),
    uploader: resource?.uploaderName || (item.uploaderId === userStore.state.user?.id ? userStore.state.user?.realName || '本人' : '未注明'),
    fileSize: formatSizeFromBytes(item.fileSize),
    duration: item.durationSeconds ? formatDuration(item.durationSeconds) : '',
    knowledgeNodeIds: parseKnowledgeIds(item.knowledgeNodeIdsJson),
    previewMode: previewModeByType(type),
    previewStatus: resource?.previewStatus || 'READY',
    downloadEnabled: !!resource && resource.downloadEnabled !== false,
    uploadTime: dateStr,
  }
}

function normalizeResourceType(backendType: string, fileName = '', mimeType = ''): ResourceType {
  const lowerName = fileName.toLowerCase()
  const lowerMime = mimeType.toLowerCase()
  if (lowerMime === 'application/pdf' || lowerName.endsWith('.pdf')) return 'PDF'
  if (lowerName.endsWith('.ppt') || lowerName.endsWith('.pptx')) return 'PPT'
  if (lowerName.endsWith('.doc') || lowerName.endsWith('.docx')) return 'WORD'
  if (lowerMime.startsWith('image/') || /\.(png|jpe?g|gif|webp|bmp)$/i.test(fileName)) return 'IMAGE'
  if (lowerMime.startsWith('video/') || /\.(mp4|mov|webm)$/i.test(fileName)) return 'VIDEO'
  const map: Record<string, ResourceType> = {
    VIDEO: 'VIDEO', PDF: 'PDF', PPT: 'PPT', DOC: 'WORD', WORD: 'WORD',
    LINK: 'LINK', IMAGE: 'IMAGE', CODE: 'CODE',
  }
  return map[backendType] || 'PDF'
}

function formatDuration(seconds: number): string {
  if (!seconds) return ''
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${m}:${s.toString().padStart(2, '0')}`
}

// ── 加载资源列表 ──
async function loadResources() {
  loading.value = true
  try {
    const classId = teaching.classId ?? undefined
    const [res, videos] = await Promise.all([
      getResources({ classId, pageSize: 1000 }),
      getVideos(classId).catch(() => {
        showTeacherToast?.('独立课程视频加载失败，请刷新重试')
        return { data: [] }
      }),
      refreshKnowledge(),
    ])
    const allowed = new Set(scopedClasses.value.map(cls => cls.id))
    resources.value = [...res.data.records, ...videos.data].filter(item => allowed.has(item.classId)).map(mapCourseResource)
  } catch {
    resources.value = []
    showTeacherToast?.('资源加载失败，请刷新重试')
  } finally {
    loading.value = false
  }
}

// ── 初始化 ──
onMounted(async () => {
  await loadResources()
  openInitialResourceAction()
})

const catalogOptions = computed(() => teaching.course?.catalogNodes.map(node => ({ id: node.id, label: node.title })) ?? [])

const typeOptions: Array<{ label: string; value: ResourceType | '全部类型' }> = [
  { label: '全部类型', value: '全部类型' },
  { label: 'PDF 文档', value: 'PDF' },
  { label: 'PPT 课件', value: 'PPT' },
  { label: 'Word 文档', value: 'WORD' },
  { label: '课程视频', value: 'VIDEO' },
  { label: '图片素材', value: 'IMAGE' },
  { label: '链接资源', value: 'LINK' },
  { label: '代码附件', value: 'CODE' },
]

// resources 数据由 API 加载，见 loadResources()

const keyword = ref('')
const selectedCatalogId = ref<number | '全部目录'>('全部目录')
const selectedType = ref<ResourceType | '全部类型'>('全部类型')
const currentPage = ref(1)
const pageSize = ref(10)
const selectedRows = ref<TeachingResource[]>([])
const uploadDialogVisible = ref(false)
const editDialogVisible = ref(false)
const detailEditing = ref(false)
const previewDrawerVisible = ref(false)
const videoTrackingVisible = ref(false)
const videoPreviewError = ref('')
const videoTrackingLoading = ref(false)
const videoTrackingError = ref('')
const officePreviewLoading = ref(false)
const officePreview = ref<ResourcePreview | null>(null)
const officePreviewError = ref('')
const rawVideoTracking = ref<ResourceTracking | null>(null)
const activeResource = ref<TeachingResource | null>(null)
const uploadFileList = ref<UploadUserFile[]>([])
const aiRecognizing = ref(false)
const editUploadFileList = ref<UploadUserFile[]>([])
const batchFileList = ref<UploadUserFile[]>([])
const batchDialogVisible = ref(false)
type ChartInstance = ReturnType<typeof echarts.init>
const videoHeatmapChartRef = ref<HTMLDivElement | null>(null)
let videoHeatmapChart: ChartInstance | null = null

const renderVideoHeatmapChart = () => {
  const detail = videoTrackingDetail.value
  if (!detail || !videoTrackingVisible.value || !videoHeatmapChartRef.value) return
  videoHeatmapChart ??= echarts.init(videoHeatmapChartRef.value)
  const timeLabels = detail.heatmap.map((item) => item.label)
  const metricLabels = ['观看热度', '重复观看', '跳过强度']
  const matrixData = detail.heatmap.flatMap((item, index) => [
    [index, 0, item.watchIntensity],
    [index, 1, item.replayIntensity],
    [index, 2, item.skipIntensity],
  ])

  videoHeatmapChart.setOption({
    grid: { top: 24, right: 88, bottom: 48, left: 72 },
    tooltip: {
      position: 'top',
      formatter: (params: any) => {
        const value = Array.isArray(params.data) ? params.data : params.data?.value
        const timeIndex = value?.[0] ?? 0
        const metricIndex = value?.[1] ?? 0
        const heatValue = value?.[2] ?? 0
        return `${timeLabels[timeIndex]}<br/>${metricLabels[metricIndex]}：${heatValue}%`
      },
    },
    xAxis: {
      type: 'category',
      data: timeLabels,
      splitArea: { show: true },
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#d9e2ef' } },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'category',
      data: metricLabels,
      splitArea: { show: true },
      axisTick: { show: false },
      axisLine: { lineStyle: { color: '#d9e2ef' } },
      axisLabel: { color: '#475569', fontSize: 12 },
    },
    visualMap: {
      min: 0,
      max: 100,
      calculable: true,
      orient: 'vertical',
      right: 12,
      top: 'middle',
      itemWidth: 12,
      itemHeight: 120,
      text: ['高', '低'],
      textGap: 8,
      textStyle: { color: '#64748b', fontSize: 12 },
      inRange: { color: ['#ffffcc', '#ffeda0', '#fed976', '#feb24c', '#fd8d3c', '#f03b20', '#bd0026'] },
    },
    series: [{
      name: '学习热度',
      type: 'heatmap',
      data: matrixData,
      itemStyle: {
        borderColor: '#ffffff',
        borderWidth: 2,
      },
      emphasis: {
        itemStyle: {
          borderColor: '#334155',
          borderWidth: 1,
          shadowBlur: 8,
          shadowColor: 'rgba(15, 23, 42, 0.18)',
        },
      },
    }],
  }, true)
}
const scheduleVideoHeatmapRender = () => nextTick(() => {
  renderVideoHeatmapChart()
  resizeVideoHeatmapChart()
})
const resizeVideoHeatmapChart = () => videoHeatmapChart?.resize()
const disposeVideoHeatmapChart = () => {
  videoHeatmapChart?.dispose()
  videoHeatmapChart = null
}

const createEmptyForm = (): ResourceForm => ({
  courseId: teaching.course?.id ?? null,
  catalogId: null,
  title: '',
  type: 'PDF',
  visibleScope: uploadClasses.value.filter(cls => cls.id === teaching.classId).map(cls => cls.id),
  downloadEnabled: true,
  knowledgeNodeIds: [],
})

const resourceForm = reactive<ResourceForm>(createEmptyForm())
const editForm = reactive<ResourceForm>(createEmptyForm())

const filteredResources = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  return resources.value.filter(item =>
    (selectedCatalogId.value === '全部目录' || item.catalogId === selectedCatalogId.value)
    && (selectedType.value === '全部类型' || item.type === selectedType.value)
    && matchesKnowledge(item.knowledgeNodeIds, selectedKnowledge.value)
    && [item.title, item.fileName, item.uploader, ...knowledgeNames(item.knowledgeNodeIds)].some(value => value.toLowerCase().includes(query)))
})
const totalCount = computed(() => filteredResources.value.length)
const pagedResources = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredResources.value.slice(start, start + pageSize.value)
})
watch([keyword, selectedCatalogId, selectedKnowledge, selectedType, pageSize], () => { currentPage.value = 1 })
watch(totalCount, total => { currentPage.value = Math.min(currentPage.value, Math.max(1, Math.ceil(total / pageSize.value))) })

const typeMeta: Record<ResourceType, { label: string; className: string }> = {
  PDF: { label: 'PDF', className: 'type-doc' },
  PPT: { label: 'PPT', className: 'type-ppt' },
  WORD: { label: 'Word', className: 'type-doc' },
  VIDEO: { label: '视频', className: 'type-video' },
  IMAGE: { label: '图片', className: 'type-image' },
  LINK: { label: '链接', className: 'type-link' },
  CODE: { label: '代码', className: 'type-code' },
}


const getTypeMeta = (type: ResourceType) => typeMeta[type]
const resetForm = (target: ResourceForm) => {
  Object.assign(target, createEmptyForm())
}

const hasResourceFile = (resource: TeachingResource | null) => !!resource && resource.fileName !== '未上传文件'
const resolveResourceUrl = (url?: string) => {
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

const activeResourceUrl = computed(() => {
  const resource = activeResource.value
  if (!resource) return ''
  const rawUrl = resource.type === 'LINK' ? resource.fileUrl || (/^https?:\/\//i.test(resource.fileName) ? resource.fileName : '') : resource.fileUrl
  return resolveResourceUrl(rawUrl)
})

const canAccessActiveResource = computed(() => !!activeResourceUrl.value && hasResourceFile(activeResource.value))
const canRenderActiveVideo = computed(() => {
  const resource = activeResource.value
  return !!resource && resource.previewMode === 'video' && canAccessActiveResource.value && resource.previewStatus === 'READY' && !videoPreviewError.value
})
const isPdfResource = (resource?: TeachingResource | null) => !!resource && (resource.type === 'PDF' || resource.mimeType === 'application/pdf' || /\.pdf$/i.test(resource.fileName))
const canRenderPdfFrame = computed(() => {
  const resource = activeResource.value
  return !!resource && isPdfResource(resource) && !!activeResourceUrl.value && resource.previewStatus === 'READY'
})

const canRenderDocumentFrame = computed(() => {
  const resource = activeResource.value
  if (!resource || !activeResourceUrl.value || resource.previewStatus !== 'READY') return false
  return !isPdfResource(resource) && (resource.type === 'CODE' || resource.mimeType?.startsWith('text/'))
})
const isOfficeResource = (resource?: TeachingResource | null) => !!resource && ['PPT', 'WORD'].includes(resource.type) && !isPdfResource(resource)
const canRenderOfficePreview = computed(() => {
  const preview = officePreview.value
  return !!preview && (preview.previewType === 'DOCX' || preview.previewType === 'PPTX')
})
const previewFallbackMessage = computed(() => {
  const resource = activeResource.value
  if (videoPreviewError.value) return videoPreviewError.value
  if (!resource || !hasResourceFile(resource)) return '该资源暂未上传文件'
  if (resource.previewStatus === 'PROCESSING') return '正在生成预览'
  if (!activeResourceUrl.value) return '该资源只有文件名，缺少可访问文件地址，请在详情中上传或替换文件'
  if (officePreviewLoading.value) return '正在生成 Office 在线预览'
  if (officePreviewError.value) return officePreviewError.value
  if (isOfficeResource(resource)) return officePreview.value?.message || '当前 Office 文件暂无可渲染内容，可下载查看'
  return '当前文件类型暂不支持在线预览，可下载查看'
})

const formatTrackingDuration = (seconds: number) => {
  if (!seconds || seconds <= 0) return '-'
  const hour = Math.floor(seconds / 3600)
  const minute = Math.floor((seconds % 3600) / 60)
  const sec = seconds % 60
  if (hour > 0) return `${hour}小时${minute.toString().padStart(2, '0')}分`
  return `${minute}:${sec.toString().padStart(2, '0')}`
}

const segmentLabel = (segment: { label?: string; intensity?: number }) => {
  const label = segment.label || '未知片段'
  return segment.intensity ? `${label} · ${segment.intensity} 次` : label
}
const normalizeTrackingHeatmap = (tracking: ResourceTracking) => {
  return (tracking.heatmap ?? []).map(item => ({
    label: item.label,
    watchIntensity: item.watchIntensity || 0,
    replayIntensity: item.replayIntensity || 0,
    skipIntensity: item.skipIntensity || 0,
  }))
}

const videoTrackingHint = computed(() => {
  const tracking = rawVideoTracking.value
  if (videoTrackingLoading.value) return '正在同步学习统计数据...'
  if (videoTrackingError.value) return videoTrackingError.value
  if (!tracking || tracking.learnerCount === 0) return '暂无可用的学习统计数据。'
  return `来自 ${tracking.learnerCount} 名学生的播放行为统计。`
})

const videoTrackingDetail = computed(() => {
  const resource = activeResource.value
  if (!resource || resource.type !== 'VIDEO') {
    return {
      totalDuration: '-',
      avgDuration: '-',
      completionRate: 0,
      skippedSegments: ['暂无明显跳过片段'],
      repeatedSegments: ['暂无明显重复观看片段'],
      heatmap: [],
    }
  }
  const tracking = rawVideoTracking.value
  if (!tracking) {
    return {
      totalDuration: '-',
      avgDuration: '-',
      completionRate: 0,
      skippedSegments: ['暂无明显跳过片段'],
      repeatedSegments: ['暂无明显重复观看片段'],
      heatmap: [],
    }
  }
  return {
    totalDuration: formatTrackingDuration(tracking.totalWatchedSeconds),
    avgDuration: formatTrackingDuration(tracking.averageWatchedSeconds),
    completionRate: tracking.averageCompletionRate || 0,
    skippedSegments: tracking.skippedSegments?.length ? tracking.skippedSegments.map(segmentLabel) : ['暂无明显跳过片段'],
    repeatedSegments: tracking.repeatedSegments?.length ? tracking.repeatedSegments.map(segmentLabel) : ['暂无明显重复观看片段'],
    heatmap: normalizeTrackingHeatmap(tracking),
  }
})

async function loadVideoTracking(resource = activeResource.value) {
  if (!resource || resource.type !== 'VIDEO') {
    rawVideoTracking.value = null
    return
  }
  videoTrackingLoading.value = true
  videoTrackingError.value = ''
  try {
    const res = await getResourceTracking(resource.id)
    rawVideoTracking.value = res.data
  } catch {
    rawVideoTracking.value = null
    videoTrackingError.value = '学习追踪数据暂不可用，请确认后端已重启到最新代码。'
  } finally {
    videoTrackingLoading.value = false
  }
}


async function loadOfficePreview(resource = activeResource.value) {
  officePreview.value = null
  officePreviewError.value = ''
  if (!resource || !isOfficeResource(resource)) return
  officePreviewLoading.value = true
  try {
    const res = await getResourcePreview(resource.id)
    officePreview.value = res.data
    if (!['DOCX', 'PPTX'].includes(res.data.previewType)) {
      officePreviewError.value = res.data.message || '当前 Office 文件暂无可渲染内容，可下载查看'
    }
  } catch {
    officePreviewError.value = 'Office 在线预览生成失败，请下载查看'
  } finally {
    officePreviewLoading.value = false
  }
}
const toggleVideoTracking = async () => {
  const video=activeResource.value
  if(video?.type==='VIDEO'){
    await router.push({path:'/teacher/video-study',query:{classId:video.classId,asset:(video.standaloneVideo?'VIDEO:':'RESOURCE:')+video.id}})
    return
  }
  videoTrackingVisible.value = !videoTrackingVisible.value
  if (videoTrackingVisible.value) {
    await loadVideoTracking()
    scheduleVideoHeatmapRender()
  }
}
watch([previewDrawerVisible, videoTrackingVisible, activeResource], () => {
  if (previewDrawerVisible.value && videoTrackingVisible.value && activeResource.value?.type === 'VIDEO') {
    scheduleVideoHeatmapRender()
  } else {
    disposeVideoHeatmapChart()
  }
})

watch(videoTrackingDetail, () => {
  scheduleVideoHeatmapRender()
})
const handleVideoPreviewLoaded = () => {
  videoPreviewError.value = ''
}

const handleVideoPreviewError = () => {
  videoPreviewError.value = '视频无法播放。请确认后端文件可访问，或将视频转码为浏览器支持的 H.264/AAC MP4 后重新上传'
}

onUnmounted(() => {
  disposeVideoHeatmapChart()
})

const formatSizeFromBytes = (size: number) => {
  if (!size) return '0 KB'
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / (1024 * 1024)).toFixed(1)} MB`
}

const inferTypeByFile = (fileName: string): ResourceType => {
  const lower = fileName.toLowerCase()
  if (lower.endsWith('.mp4') || lower.endsWith('.mov') || lower.endsWith('.webm')) return 'VIDEO'
  if (lower.endsWith('.ppt') || lower.endsWith('.pptx')) return 'PPT'
  if (lower.endsWith('.doc') || lower.endsWith('.docx')) return 'WORD'
  if (lower.endsWith('.png') || lower.endsWith('.jpg') || lower.endsWith('.jpeg') || lower.endsWith('.gif')) return 'IMAGE'
  if (lower.endsWith('.zip') || lower.endsWith('.py') || lower.endsWith('.java')) return 'CODE'
  return 'PDF'
}

const previewModeByType = (type: ResourceType): PreviewMode => {
  if (type === 'VIDEO') return 'video'
  if (type === 'IMAGE') return 'image'
  if (type === 'LINK') return 'link'
  if (type === 'CODE') return 'code'
  return 'document'
}
const openUploadDialog = () => {
  resetForm(resourceForm)
  uploadFileList.value = []
  uploadDialogVisible.value = true
}

const clearActionQuery = () => {
  const nextQuery = { ...route.query }
  delete nextQuery.action
  void router.replace({ path: route.path, query: nextQuery })
}

const openInitialResourceAction = () => {
  if (route.query.action !== 'upload') return
  openUploadDialog()
  clearActionQuery()
}

watch(() => route.query.action, () => {
  openInitialResourceAction()
})

const openBatchDialog = () => {
  batchClassId.value = selectedUploadClass()
  batchKnowledge.value = []
  batchFileList.value = []
  batchDialogVisible.value = true
}

const handleUploadFileChange = (file: UploadFile) => {
  uploadFileList.value = file ? [file] : []
  if (!resourceForm.title && file.name) resourceForm.title = file.name.replace(/\.[^.]+$/, '')
  resourceForm.type = inferTypeByFile(file.name || '')
}

const handleUploadFileRemove = () => {
  uploadFileList.value = []
}


const handleEditFileChange = (file: UploadFile) => {
  editUploadFileList.value = file ? [file] : []
  if (!editForm.title && file.name) editForm.title = file.name.replace(/\.[^.]+$/, '')
  editForm.type = inferTypeByFile(file.name || '')
}

const handleEditFileRemove = () => {
  editUploadFileList.value = []
}

const getSelectedRawFile = (files: UploadUserFile[]) => {
  const raw = files[0]?.raw
  return raw instanceof File ? raw : null
}

import { readVideoDurationSeconds } from '../../components/video/metadata'
const getVideoDurationSeconds = async (file: File, type: ResourceType) => {
  if (type !== 'VIDEO') return undefined
  return readVideoDurationSeconds(file)
}

const getRequestErrorMessage = (error: unknown, fallback: string) => {
  const responseMessage = (error as { response?: { data?: { message?: string } } })?.response?.data?.message
  if (responseMessage) return responseMessage
  const errorMessage = error instanceof Error ? error.message : ''
  return errorMessage || fallback
}

const recognizeKnowledgeForForm = async (form: ResourceForm, resource?: TeachingResource | null) => {
  if (!form.courseId) {
    showTeacherToast?.('课程暂不可用，请刷新重试')
    return
  }

  if (aiRecognizing.value) return
  aiRecognizing.value = true
  try {
    await refreshKnowledge()
    const source = [form.title, resource?.fileName].filter(Boolean).join(' ').toLowerCase()
    const eligible = confirmed.value.filter(node => !form.catalogId || node.catalogNodeId === form.catalogId)
    const candidates = eligible.filter(node => source.includes(node.nodeName.toLowerCase())
      && eligible.filter(other => other.nodeName === node.nodeName).length === 1).map(node => node.id).slice(0, 6)

    if (!candidates.length) {
      showTeacherToast?.('暂未识别到明确知识点，可手动补充')
      return
    }

    form.knowledgeNodeIds = [...new Set([...form.knowledgeNodeIds, ...candidates])]
    showTeacherToast?.('已按标题和文件名匹配课程图谱，请确认后保存')
  } catch (e) {
    console.error('按标题匹配知识点失败:', e)
    showTeacherToast?.('按标题匹配失败，可先手动填写知识点')
  } finally {
    aiRecognizing.value = false
  }
}
const saveResource = async () => {
  if (saving.value) return
  if (!resourceForm.courseId || !resourceForm.title.trim() || !resourceForm.visibleScope.length) {
    showTeacherToast?.('请选择目标教学班并填写资源标题')
    return
  }
  const file = getSelectedRawFile(uploadFileList.value)
  if (!file) {
    showTeacherToast?.('请先选择要上传的文件')
    return
  }
  if (file.size <= 0) {
    showTeacherToast?.('文件不能为空')
    return
  }

  try {
    saving.value = true
    const userId = userStore.state.user?.id
    if (!userId) {
      showTeacherToast?.('请先登录')
      return
    }
    const knowledgeNodeIds = [...resourceForm.knowledgeNodeIds]
    const resourceType = resourceForm.type === 'WORD' ? 'DOC' : resourceForm.type
    const durationSeconds = await getVideoDurationSeconds(file, resourceForm.type)
    const ids = [...new Set(resourceForm.visibleScope)]
    const results = await Promise.allSettled(ids.map(classId => apiCreateResource({
      file, classId, uploaderId: userId, catalogNodeId: resourceForm.catalogId,
      resourceTitle: resourceForm.title.trim(), resourceType, durationSeconds, knowledgeNodeIds,
      downloadEnabled: resourceForm.downloadEnabled,
    })))
    const failed = ids.filter((_, i) => results[i]?.status === 'rejected')
    if (failed.length) {
      resourceForm.visibleScope = failed
      showTeacherToast?.(`已上传到 ${ids.length - failed.length} 个教学班，保留 ${failed.length} 个失败班级供重试`)
      await loadResources()
      return
    }
    uploadDialogVisible.value = false
    showTeacherToast?.('资源已上传')
    await loadResources()
  } catch (e) {
    console.error('资源上传失败:', e)
    showTeacherToast?.(getRequestErrorMessage(e, '资源上传失败，请重试'))
  } finally {
    saving.value = false
  }
}

const saveBatchResources = async () => {
  if (batchFileList.value.length === 0) {
    showTeacherToast?.('请先选择要批量上传的文件')
    return
  }
  if (saving.value) return
  const classId = batchClassId.value
  const uploaderId = userStore.state.user?.id
  if (!classId || !uploaderId) {
    showTeacherToast?.('请先选择目标教学班')
    return
  }
  saving.value = true
  const failed: UploadUserFile[] = []
  let successCount = 0
  for (const file of batchFileList.value) {
    try {
      const type = inferTypeByFile(file.name || '')
      const raw = file.raw instanceof File ? file.raw : null
      if (raw && raw.size > 0) {
        const resourceType = type === 'WORD' ? 'DOC' : type
        const durationSeconds = await getVideoDurationSeconds(raw, type)
        await apiCreateResource({
          knowledgeNodeIds: batchKnowledge.value,
          file: raw,
          classId, uploaderId,
          resourceTitle: (file.name || '未命名资源').replace(/\.[^.]+$/, ''),
          resourceType,
          durationSeconds,
          downloadEnabled: true,
        })
        successCount++
      } else failed.push(file)
    } catch {
      failed.push(file)
    }
  }
  saving.value = false
  batchFileList.value = failed
  batchDialogVisible.value = failed.length > 0
  showTeacherToast?.(`已上传 ${successCount} 个资源${failed.length ? `，保留 ${failed.length} 个失败文件供重试` : ''}`)
  await loadResources()
}

const openPreview = (resource: TeachingResource) => {
  activeResource.value = resource
  videoTrackingVisible.value = false
  rawVideoTracking.value = null
  videoTrackingError.value = ''
  videoPreviewError.value = ''
  officePreview.value = null
  officePreviewError.value = ''
  previewDrawerVisible.value = true
  void loadOfficePreview(resource)
}

const fillEditForm = (resource: TeachingResource) => {
  Object.assign(editForm, {
    courseId: resource.courseId,
    catalogId: resource.catalogId,
    title: resource.title,
    type: resource.type,
    visibleScope: [resource.classId],
    downloadEnabled: resource.downloadEnabled,
    knowledgeNodeIds: [...resource.knowledgeNodeIds],
  })
}

const openDetailDialog = (resource: TeachingResource) => {
  activeResource.value = resource
  fillEditForm(resource)
  editUploadFileList.value = []
  detailEditing.value = false
  editDialogVisible.value = true
}

const saveEditResource = async () => {
  const uploaderId = userStore.state.user?.id
  if (saving.value || !activeResource.value || !editForm.courseId || !uploaderId) return
  if (!editForm.title.trim()) {
    showTeacherToast?.('请填写资源标题')
    return
  }
  saving.value = true
  try {
    const knowledgeNodeIds = [...editForm.knowledgeNodeIds]
    // 如果有新文件，使用 createResource 重新上传并创建；否则仅更新信息
    const file = getSelectedRawFile(editUploadFileList.value)
    if (file) {
      if (validKnowledge(knowledgeNodeIds).length !== knowledgeNodeIds.length) {
        showTeacherToast?.('另存新资源前，请移除已停用或待核对的知识点')
        return
      }
      if (file.size <= 0) {
        showTeacherToast?.('文件不能为空')
        return
      }
      const resourceType = editForm.type === 'WORD' ? 'DOC' : editForm.type
      const durationSeconds = await getVideoDurationSeconds(file, editForm.type)
      await apiCreateResource({
        file,
        classId: activeResource.value.classId,
        catalogNodeId: editForm.catalogId,
        uploaderId,
        resourceTitle: editForm.title.trim(),
        resourceType,
        durationSeconds,
        knowledgeNodeIds,
        downloadEnabled: editForm.downloadEnabled,
      })
    } else {
      // 仅更新资源元信息（PUT /api/resources/{id}）
      await apiUpdateResource(activeResource.value.id, {
        resourceTitle: editForm.title.trim(),
        resourceType: editForm.type === 'WORD' ? 'DOC' : editForm.type,
        catalogNodeId: editForm.catalogId,
        knowledgeNodeIds: changedKnowledgeIds(activeResource.value.knowledgeNodeIds, knowledgeNodeIds),
        downloadEnabled: editForm.downloadEnabled,
      })
    }
    editUploadFileList.value = []
    detailEditing.value = false
    editDialogVisible.value = false
    showTeacherToast?.(file ? '已另存为新资源，原资源保持不变' : '资源信息已更新')
    await loadResources()
  } catch (e) {
    showTeacherToast?.(getRequestErrorMessage(e, '更新资源失败，请重试'))
  } finally {
    saving.value = false
  }
}
const cancelDetailEditing = () => {
  if (activeResource.value) fillEditForm(activeResource.value)
  editUploadFileList.value = []
  detailEditing.value = false
}

const closeDetailDialog = () => {
  editDialogVisible.value = false
  editUploadFileList.value = []
  detailEditing.value = false
}

const downloadActiveResource = () => {
  const resource = activeResource.value
  if (!hasResourceFile(resource)) {
    showTeacherToast?.('该资源暂未上传文件')
    return
  }
  if (!resource?.downloadEnabled) {
    showTeacherToast?.('该资源仅允许在线查看')
    return
  }
  if (!activeResourceUrl.value) {
    showTeacherToast?.('该资源缺少可访问文件地址')
    return
  }

  const link = document.createElement('a')
  link.href = activeResourceUrl.value
  link.target = '_blank'
  if (resource.type !== 'LINK') link.download = resource.fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
}

const downloadResource = (resource: TeachingResource) => {
  videoTrackingVisible.value = false
  rawVideoTracking.value = null
  videoTrackingError.value = ''
  videoPreviewError.value = ''
  activeResource.value = resource
  downloadActiveResource()
}

// Older standalone videos have their own ID space and cannot be sent to /resources/{id}.
const videoTarget = ref<TeachingResource>()
const videoTags = ref<number[]>([])
const videoDialogVisible = ref(false)
const isResource = (item: TeachingResource) => !item.standaloneVideo
function editVideoTags(item: TeachingResource) {
  videoTarget.value = item
  videoTags.value = [...item.knowledgeNodeIds]
  videoDialogVisible.value = true
}
async function saveVideoTags() {
  if (saving.value || !videoTarget.value) return
  saving.value = true
  try {
    await updateVideoKnowledge(videoTarget.value.id, videoTags.value)
    videoDialogVisible.value = false
    await loadResources()
  } catch {
    showTeacherToast?.('视频知识点更新失败，请重试')
  } finally {
    saving.value = false
  }
}

const deleteResource = async (resource: TeachingResource) => {
  if (!isResource(resource)) return
  try {
    await apiDeleteResource(resource.id)
    selectedRows.value = selectedRows.value.filter((item) => item.id !== resource.id)
    showTeacherToast?.('资源已删除')
    await loadResources()
  } catch (e) {
    showTeacherToast?.(getRequestErrorMessage(e, '删除资源失败'))
  }
}

const batchDelete = async () => {
  if (!selectedRows.value.length) {
    showTeacherToast?.('请先选择资源')
    return
  }
  let successCount = 0
  for (const item of selectedRows.value.filter(isResource)) {
    try {
      await apiDeleteResource(item.id)
      successCount++
    } catch {
      // 单个失败不影响其他
    }
  }
  const failedCount = selectedRows.value.length - successCount
  selectedRows.value = []
  showTeacherToast?.(`已删除 ${successCount} 个资源${failedCount ? `，${failedCount} 个失败` : ''}`)
  await loadResources()
}
const exportResources = () => {
  const headers = ['资源名称', '文件名', '类型', '所属课程', '关联目录', '可见范围', '知识点', '允许下载', '上传者', '上传时间']
  const rows = filteredResources.value.map((item) => [
    item.title,
    item.fileName,
    typeMeta[item.type].label,
    item.courseName,
    item.catalogName,
    item.visibleScope,
    knowledgeNames(item.knowledgeNodeIds).join('、'),
    item.downloadEnabled ? '是' : '否',
    item.uploader,
    item.uploadTime,
  ])
  const csv = [headers, ...rows].map((row) => row.map((cell) => `"${String(cell).replace(/"/g, '""')}"`).join(',')).join('\n')
  const blob = new Blob([`\ufeff${csv}`], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = '教学资源清单.csv'
  link.click()
  URL.revokeObjectURL(url)
  showTeacherToast?.('资源清单已导出')
}

const resetFilters = () => {
  keyword.value = ''
  selectedCatalogId.value = '全部目录'
  selectedKnowledge.value = []
  selectedType.value = '全部类型'
}
</script>
<template>
  <div class="resource-page">
    <h1 class="page-title">教学资源</h1>


    <KnowledgeScopeHint v-if="route.query.knowledgeNodeId && selectedKnowledge.length" />
    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="资源信息">
          <el-input v-model="keyword" class="resource-search" placeholder="搜索资源名称 / 文件名 / 上传者" clearable>
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
        </el-form-item>
        <el-form-item label="课程目录">
          <el-select v-model="selectedCatalogId" class="resource-filter">
            <el-option label="全部目录" value="全部目录" />
            <el-option v-for="node in catalogOptions" :key="node.id" :label="node.label" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点（匹配任一）">
          <KnowledgeTagInput v-model="selectedKnowledge" compact :chapter-id="typeof selectedCatalogId === 'number' ? selectedCatalogId : null" />
        </el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="selectedType" class="resource-filter">
            <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :loading="loading" @click="loadResources">刷新</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card class="table-card" shadow="never">
      <div class="table-toolbar">
        <el-button type="primary" :icon="Plus" @click="openUploadDialog" :disabled="loading">上传资源</el-button>
        <el-button :icon="Upload" @click="openBatchDialog" :disabled="loading">批量上传</el-button>
        <el-button :icon="Download" @click="exportResources">导出</el-button>
        <el-button
          plain
          type="danger"
          :icon="Delete"
          :disabled="!selectedRows.length || loading"
          @click="confirmDanger(
            `确认删除选中的 ${selectedRows.length} 个资源吗？删除后无法恢复。`,
            batchDelete,
            '批量删除资源',
          )"
        >
          批量删除{{ selectedRows.length ? ` (${selectedRows.length})` : '' }}
        </el-button>
      </div>

      <el-table
        class="resource-table"
        :data="pagedResources"
        row-key="key"
        v-loading="loading"
        element-loading-text="正在加载资源..."
        empty-text="暂无资源数据"
        @selection-change="selectedRows = $event"
      >
        <el-table-column type="selection" :selectable="isResource" width="54" align="center" />
        <el-table-column label="资源名称" min-width="220">
          <template #default="{ row }">
            <div class="resource-title-cell" :title="row.fileName">
              <strong>{{ row.title }}</strong>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="92">
          <template #default="{ row }">
            <span class="type-chip" :class="getTypeMeta(row.type).className">{{ getTypeMeta(row.type).label }}</span>
          </template>
        </el-table-column>
        <el-table-column label="关联目录" min-width="190">
          <template #default="{ row }">
            <span :class="{ muted: row.catalogName === '未关联目录' }">{{ row.catalogName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="visibleScope" label="教学班 · 学期" min-width="180" />
        <el-table-column label="知识点" min-width="170">
          <template #default="{ row }">
            <div class="knowledge-mini-list">
              <span v-for="(point, i) in knowledgeNames(row.knowledgeNodeIds.slice(0, 2))" :key="row.knowledgeNodeIds[i]">{{ point }}</span>
              <span v-if="row.knowledgeNodeIds.length > 2">+{{ row.knowledgeNodeIds.length - 2 }}</span>
              <span v-if="!row.knowledgeNodeIds.length" class="muted">未关联</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="uploadTime" label="上传时间" width="150" />
        <el-table-column label="操作" min-width="260" align="center" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.standaloneVideo" plain type="primary" size="small" @click="editVideoTags(row)">管理视频知识点</el-button>
            <div v-else class="table-actions">
              <el-button plain type="primary" size="small" @click="openPreview(row)">预览</el-button>
              <el-button plain type="primary" size="small" @click="openDetailDialog(row)">详情</el-button>
              <el-button plain type="primary" size="small" @click="downloadResource(row)">下载</el-button>
              <el-button plain type="danger" size="small" @click="confirmDanger(
                `确认删除资源“${row.title}”吗？删除后无法恢复。`,
                () => deleteResource(row),
                '删除资源',
              )">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="resource-pagination">
        <span class="total-text">共 {{ totalCount }} 条</span>
        <el-config-provider :locale="zhCn">
          <el-pagination
            v-model:current-page="currentPage"
            v-model:page-size="pageSize"
            background
            layout="sizes, prev, pager, next, jumper"
            :total="totalCount"
            :page-sizes="[5, 10, 20, 50]"
          />
        </el-config-provider>
      </div>
    </el-card>

    <el-dialog v-model="videoDialogVisible" title="管理视频知识点" width="min(600px, 94vw)">
      <p>{{ videoTarget?.title }} · {{ videoTarget?.visibleScope }}</p>
      <KnowledgeTagInput v-model="videoTags" />
      <template #footer>
        <el-button @click="videoDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveVideoTags">保存</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="uploadDialogVisible" title="上传资源" width="720px" class="resource-dialog">
      <el-form class="resource-form" label-width="92px">
        <el-form-item label="课程目录">
          <el-select v-model="resourceForm.catalogId" placeholder="可选关联章节" clearable>
            <el-option v-for="node in catalogOptions" :key="node.id" :label="node.label" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="资源标题" required><el-input v-model="resourceForm.title" placeholder="请输入资源标题" /></el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="resourceForm.type">
            <el-option v-for="item in typeOptions.slice(1).filter(t => t.value !== 'LINK')" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标教学班" required>
          <el-select v-model="resourceForm.visibleScope" multiple filterable collapse-tags collapse-tags-tooltip placeholder="选择一个或多个教学班">
            <el-option v-for="cls in uploadClasses" :key="cls.id" :label="classLabel(cls.id)" :value="cls.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点" class="form-full-row"><KnowledgeTagInput v-model="resourceForm.knowledgeNodeIds" :chapter-id="resourceForm.catalogId" /></el-form-item>
        <el-form-item label="允许下载"><el-switch v-model="resourceForm.downloadEnabled" active-text="允许" inactive-text="仅预览" /></el-form-item>
      </el-form>
      <div class="resource-import-panel upload-file-section">
        <strong>上传课程资源文件</strong>
        <p>所选教学班将各收到一份文件。</p>
        <el-upload
          v-model:file-list="uploadFileList"
          class="resource-uploader"
          drag
          :auto-upload="false"
          :limit="1"
          :on-change="handleUploadFileChange"
          :on-remove="handleUploadFileRemove"
        >
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div>拖放或点击选择文件</div>
          <template #tip><p class="upload-tip">支持 PDF、PPT、Word、视频、图片和代码。</p></template>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="uploadDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveResource">上传并发布</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="batchDialogVisible" title="批量上传资源" width="620px" class="resource-dialog">
      <div class="resource-import-panel">
        <strong>批量上传课程资源</strong>
        <el-select v-model="batchClassId" filterable placeholder="请选择目标教学班">
          <el-option v-for="cls in uploadClasses" :key="cls.id" :label="classLabel(cls.id)" :value="cls.id" />
        </el-select>
        <KnowledgeTagInput v-model="batchKnowledge" placeholder="为本批资源选择知识点（可选）" />
        <el-upload v-model:file-list="batchFileList" drag multiple :auto-upload="false">
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div>拖拽多个文件到此处，或点击选择文件</div>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="batchDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveBatchResources">导入</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="editDialogVisible"
      :title="detailEditing ? '编辑资源' : '资源详情'"
      width="720px"
      class="resource-dialog"
      @closed="detailEditing = false"
    >
      <el-form class="resource-form" label-width="92px">
        <el-form-item label="课程目录">
          <el-select v-model="editForm.catalogId" placeholder="可选关联章节" clearable :disabled="!detailEditing">
            <el-option v-for="node in catalogOptions" :key="node.id" :label="node.label" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="资源标题" required><el-input v-model="editForm.title" :readonly="!detailEditing" /></el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="editForm.type" :disabled="!detailEditing">
            <el-option v-for="item in typeOptions.slice(1).filter(t => t.value !== 'LINK')" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="教学班">{{ activeResource?.visibleScope }}</el-form-item>
        <el-form-item label="知识点" class="form-full-row"><div class="knowledge-input-row"><KnowledgeTagInput v-model="editForm.knowledgeNodeIds" :chapter-id="editForm.catalogId" :disabled="!detailEditing" /><el-button :loading="aiRecognizing" :disabled="!detailEditing" @click="recognizeKnowledgeForForm(editForm, activeResource)">按标题匹配</el-button></div></el-form-item>
        <el-form-item label="允许下载"><el-switch v-model="editForm.downloadEnabled" active-text="允许" inactive-text="仅预览" :disabled="!detailEditing" /></el-form-item>
      </el-form>

      <div v-if="activeResource" class="resource-file-summary detail-file-section">
        <div class="detail-file-header">
          <strong>资源文件</strong>
        </div>
        <div class="current-file-line">
          <template v-if="hasResourceFile(activeResource)">
            <span>{{ activeResource.fileName }} · {{ getTypeMeta(activeResource.type).label }} · {{ activeResource.fileSize }}</span>
          </template>
          <span v-else class="muted">暂未上传文件</span>
          <el-button v-if="!detailEditing" :icon="Download" :disabled="!canAccessActiveResource || !activeResource.downloadEnabled" @click="downloadActiveResource">下载文件</el-button>
        </div>
        <el-upload
          v-if="detailEditing"
          v-model:file-list="editUploadFileList"
          class="resource-uploader detail-uploader"
          drag
          :auto-upload="false"
          :limit="1"
          :on-change="handleEditFileChange"
          :on-remove="handleEditFileRemove"
        >
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div>拖拽或点击另存为新资源</div>
          <template #tip><p class="upload-tip">不选文件只改信息。上传新文件会另存，原任务仍使用原文件。</p></template>
        </el-upload>
      </div>

      <template #footer>
        <template v-if="detailEditing">
          <el-button @click="cancelDetailEditing">取消</el-button>
          <el-button type="primary" :loading="saving" @click="saveEditResource">{{ editUploadFileList.length ? '另存新资源' : '保存' }}</el-button>
        </template>
        <template v-else>
          <el-button @click="closeDetailDialog">关闭</el-button>
          <el-button type="primary" :icon="Edit" @click="detailEditing = true">编辑</el-button>
        </template>
      </template>
    </el-dialog>
    <el-dialog v-model="previewDrawerVisible" title="查看资源" :width="activeResource?.type === 'VIDEO' && videoTrackingVisible ? '1500px' : '960px'" class="resource-preview-dialog">
      <div v-if="activeResource" class="preview-layout" :class="{ 'with-tracking': activeResource.type === 'VIDEO' && videoTrackingVisible }">
        <section class="preview-stage" :class="activeResource.previewMode">
          <video
            v-if="canRenderActiveVideo"
            class="resource-video-preview"
            :key="activeResourceUrl"
            :src="activeResourceUrl"
            controls
            playsinline
            preload="metadata"
            @loadedmetadata="handleVideoPreviewLoaded"
            @error="handleVideoPreviewError"
          />
          <img
            v-else-if="activeResource.previewMode === 'image' && canAccessActiveResource && activeResource.previewStatus === 'READY'"
            class="resource-image-preview"
            :src="activeResourceUrl"
            :alt="activeResource.title"
          />
          <iframe
            v-else-if="activeResource.previewMode === 'link' && canAccessActiveResource"
            class="resource-frame"
            :src="activeResourceUrl"
            :title="activeResource.title"
          />
          <div v-else-if="officePreviewLoading" class="doc-placeholder">
            <el-icon><Document /></el-icon>
            <strong>{{ activeResource.fileName }}</strong>
            <span>正在生成 Office 在线预览</span>
          </div>
          <div v-else-if="canRenderOfficePreview" class="office-preview">
            <article v-if="officePreview?.previewType === 'DOCX'" class="word-preview-page">
              <h2>{{ officePreview.title || activeResource.title }}</h2>
              <p v-for="(paragraph, index) in officePreview.paragraphs" :key="`${paragraph}-${index}`">{{ paragraph }}</p>
            </article>
            <div v-else class="ppt-preview-deck">
              <article v-for="slide in officePreview?.slides" :key="slide.number" class="ppt-preview-slide">
                <div class="ppt-slide-number">{{ slide.number }}</div>
                <h2>{{ slide.title }}</h2>
                <ul>
                  <li v-for="(line, index) in slide.lines.slice(1)" :key="`${slide.number}-${index}`">{{ line }}</li>
                </ul>
              </article>
            </div>
          </div>
          <object
            v-else-if="canRenderPdfFrame"
            :key="activeResourceUrl"
            class="resource-frame resource-pdf-preview"
            :data="activeResourceUrl"
            type="application/pdf"
            :aria-label="activeResource.title"
          >
            <iframe
              class="resource-frame"
              :src="activeResourceUrl"
              :title="activeResource.title"
            />
          </object>
          <iframe
            v-else-if="canRenderDocumentFrame"
            :key="activeResourceUrl"
            class="resource-frame"
            :src="activeResourceUrl"
            :title="activeResource.title"
          />
          <div v-else class="doc-placeholder">
            <el-icon><component :is="activeResource.previewMode === 'video' ? VideoPlay : Document" /></el-icon>
            <strong>{{ activeResource.fileName }}</strong>
            <span>{{ previewFallbackMessage }}</span>
          </div>
        </section>
        <section v-if="activeResource.type === 'VIDEO' && videoTrackingVisible" class="video-tracking-panel">
          <div class="tracking-panel-head">
            <div>
              <h3>视频学习追踪</h3>
              <p>{{ videoTrackingHint }}</p>
            </div>
            <span v-if="rawVideoTracking?.learnerCount">{{ videoTrackingDetail.completionRate }}%</span>
          </div>
          <template v-if="rawVideoTracking?.learnerCount">
          <div class="tracking-metrics">
            <div>
              <span>播放总时长</span>
              <strong>{{ videoTrackingDetail.totalDuration }}</strong>
            </div>
            <div>
              <span>平均播放时长</span>
              <strong>{{ videoTrackingDetail.avgDuration }}</strong>
            </div>
            <div>
              <span>平均观看完成率</span>
              <strong>{{ videoTrackingDetail.completionRate }}%</strong>
            </div>
          </div>
          <div class="tracking-detail-grid">
            <div class="tracking-segment-card">
              <h4>跳过片段</h4>
              <p v-for="segment in videoTrackingDetail.skippedSegments" :key="segment">{{ segment }}</p>
            </div>
            <div class="tracking-segment-card">
              <h4>重复观看片段</h4>
              <p v-for="segment in videoTrackingDetail.repeatedSegments" :key="segment">{{ segment }}</p>
            </div>
          </div>
          <div v-if="videoTrackingDetail.heatmap.length" class="tracking-heatmap">
            <div class="heatmap-title">
              <h4>学习热力图</h4>
              <span>横轴为视频时间片，颜色表示行为热度强弱</span>
            </div>
            <div ref="videoHeatmapChartRef" class="video-heatmap-chart" aria-label="视频时间轴学习热力图"></div>
          </div>
          </template>
        </section>
      </div>
      <template #footer>
        <el-button v-if="activeResource?.type === 'VIDEO'" @click="toggleVideoTracking">
          查看视频分析
        </el-button>
        <el-button @click="previewDrawerVisible = false">关闭</el-button>
        <el-button type="primary" :icon="Download" :disabled="!canAccessActiveResource || !activeResource?.downloadEnabled" @click="downloadActiveResource">
          {{ activeResource?.type === 'LINK' ? '打开资源' : '下载资源' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
<style scoped>
.resource-page {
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
  grid-template-columns: minmax(200px, 1.2fr) repeat(2, minmax(150px, 1fr)) minmax(122px, .7fr) auto;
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
.filter-form :deep(.el-select__wrapper),
.resource-form :deep(.el-input__wrapper),
.resource-form :deep(.el-select__wrapper),
.resource-form :deep(.el-textarea__inner) {
  min-height: 44px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.resource-search,
.resource-filter {
  width: 100%;
}

.filter-actions {
  display: flex;
  gap: 12px;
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
.resource-dialog :deep(.el-button--primary),
.preview-actions :deep(.el-button--primary) {
  --el-button-bg-color: var(--el-color-primary);
  --el-button-border-color: var(--el-color-primary);
  --el-button-hover-bg-color: var(--el-color-primary-dark-2);
  --el-button-hover-border-color: var(--el-color-primary-dark-2);
  background-color: var(--el-color-primary);
  border-color: var(--el-color-primary);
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

.resource-table {
  width: 100%;
  min-width: 0;
}

.resource-table :deep(.el-table__header th) {
  height: 56px;
  color: #20363e;
  background: #fbfcff;
  font-weight: 700;
}

.resource-table :deep(.el-table__row) {
  height: 56px;
}

.resource-title-cell strong {
  display: block;
  color: #20363e;
  font-weight: 600;
  overflow-wrap: anywhere;
}

.type-chip,
.status-chip,
.preview-status,
.knowledge-mini-list span,
.knowledge-list span,
.empty-tag {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 9px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}

.type-doc { color: #2563eb; background: #eff6ff; border: 1px solid #bfdbfe; }
.type-ppt { color: #d97706; background: #fff7ed; border: 1px solid #fed7aa; }
.type-video { color: #7c3aed; background: #f5f3ff; border: 1px solid #ddd6fe; }
.type-image { color: #0f766e; background: #ecfdf5; border: 1px solid #bbf7d0; }
.type-link { color: #0f766e; background: #f0fdfa; border: 1px solid #99f6e4; }
.type-code { color: #475569; background: #f8fafc; border: 1px solid #dbe3ee; }
.knowledge-mini-list,
.knowledge-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.knowledge-mini-list span,
.knowledge-list span {
  color: #0f8f7f;
  background: #f0fdfa;
  border: 1px solid #bdeee6;
}

.empty-tag,
.muted {
  color: #94a3b8 !important;
}

.table-actions {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 8px;
}
.table-actions :deep(.el-button + .el-button) { margin-left: 0; }
.resource-pagination {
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

.resource-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: var(--el-color-primary);
  flex-wrap: wrap;
  justify-content: flex-end;
}

.resource-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
  --el-pagination-bg-color: var(--el-color-primary);
  background-color: var(--el-color-primary);
}

.resource-pagination :deep(.el-select__wrapper),
.resource-pagination :deep(.el-input__wrapper) {
  height: 36px;
  min-height: 36px;
}

.resource-import-panel {
  padding: 2px 0 18px;
}

.resource-import-panel strong {
  display: block;
  margin-bottom: 8px;
  color: #20363e;
  font-size: 16px;
}

.resource-import-panel p,
.upload-tip {
  margin: 0 0 14px;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}


.upload-file-section {
  margin-top: 4px;
  padding-top: 18px;
  border-top: 1px solid #edf1f7;
}

.resource-file-summary {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin: 2px 0 0;
  padding: 16px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fbff;
}

.detail-file-header strong,
.resource-file-summary strong {
  display: block;
  color: #20363e;
  font-size: 16px;
}

.current-file-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 34px;
  color: #64748b;
  font-size: 13px;
}

.file-remove-btn {
  width: 24px;
  height: 24px;
  padding: 0;
  color: #94a3b8;
}

.detail-uploader {
  width: 100%;
}

.detail-uploader :deep(.el-upload),
.detail-uploader :deep(.el-upload-dragger) {
  width: 100%;
}

.resource-uploader.compact :deep(.el-upload-dragger) {
  padding: 22px 16px;
}
.resource-import-panel :deep(.el-upload-dragger) {
  border-radius: 8px;
  background: #f8fbff;
}

.upload-icon {
  margin-bottom: 8px;
  color: var(--el-color-primary);
  font-size: 32px;
}

.resource-form {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

.resource-form :deep(.el-form-item) {
  margin-bottom: 18px;
}

.resource-form :deep(.el-form-item:nth-last-child(-n + 3)),
.resource-form :deep(.form-full-row) {
  grid-column: 1 / -1;
}

.knowledge-input-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: start;
  gap: 10px;
  width: 100%;
}

.knowledge-input-row :deep(.el-button) {
  height: 44px;
}
.preview-layout {
  display: flex;
  flex-direction: column;
  gap: 16px;
  color: #20363e;
}


.preview-layout.with-tracking {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: stretch;
}

.preview-layout.with-tracking .preview-stage,
.preview-layout.with-tracking .resource-frame,
.preview-layout.with-tracking .resource-video-preview,
.preview-layout.with-tracking .resource-image-preview,
.preview-layout.with-tracking .doc-placeholder {
  min-height: 520px;
  height: 520px;
}

.preview-layout.with-tracking .video-tracking-panel {
  box-sizing: border-box;
  height: 520px;
  max-height: 520px;
  overflow-y: auto;
}

.preview-stage {
  min-height: 520px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fbff;
  overflow: hidden;
}

.resource-frame,
.resource-video-preview,
.resource-image-preview {
  display: block;
  width: 100%;
  height: min(70vh, 620px);
  min-height: 520px;
  border: 0;
  background: #ffffff;
}

.resource-video-preview {
  background: #0f172a;
  object-fit: contain;
}

.resource-image-preview {
  padding: 16px;
  box-sizing: border-box;
  object-fit: contain;
}
.video-placeholder,
.doc-placeholder {
  height: 520px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: #64748b;
}

.video-placeholder {
  color: #e2e8f0;
  background: linear-gradient(135deg, #20363e, #1f3a5f);
}

.video-placeholder .el-icon,
.doc-placeholder .el-icon {
  font-size: 46px;
}

.video-placeholder strong,
.doc-placeholder strong {
  color: inherit;
  font-size: 18px;
}

.video-tracking-panel {
  padding: 18px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
}

.tracking-panel-head,
.heatmap-title {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.tracking-panel-head h3,
.tracking-segment-card h4,
.heatmap-title h4 {
  margin: 0;
  color: #20363e;
  font-size: 16px;
}

.tracking-panel-head p,
.heatmap-title span,
.tracking-segment-card p {
  margin: 6px 0 0;
  color: #64748b;
  font-size: 13px;
  line-height: 1.6;
}

.tracking-panel-head > span {
  min-width: 64px;
  color: var(--el-color-primary);
  font-size: 26px;
  font-weight: 800;
  text-align: right;
}

.tracking-metrics {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-top: 16px;
}

.tracking-metrics div,
.tracking-segment-card {
  padding: 14px;
  border-radius: 8px;
  background: #f8fbff;
}

.tracking-metrics span {
  display: block;
  color: #64748b;
  font-size: 12px;
}

.tracking-metrics strong {
  display: block;
  margin-top: 8px;
  color: #20363e;
  font-size: 22px;
}

.tracking-detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-top: 12px;
}


.video-heatmap-chart {
  width: 100%;
  height: 240px;
  margin-top: 10px;
}
.tracking-heatmap {
  margin-top: 12px;
  padding: 14px;
  border-radius: 8px;
  background: #f8fbff;
}

.timeline-heatmap {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 4px;
  margin-top: 16px;
  padding: 8px;
  border-radius: 8px;
  background: #edf4f8;
}

.timeline-segment {
  position: relative;
  height: 34px;
  border-radius: 5px;
  background: color-mix(in srgb, var(--el-color-primary) var(--heat), #dbeafe);
  cursor: help;
}

.timeline-segment.is-repeated {
  outline: 2px solid #147c73;
  outline-offset: -2px;
}

.timeline-segment.is-skipped {
  background: repeating-linear-gradient(135deg, #d9e7ef 0 6px, #edf4f8 6px 12px);
}

.timeline-labels,
.timeline-legend {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 4px;
  margin-top: 8px;
  color: #64748b;
  font-size: 11px;
  text-align: center;
}

.timeline-legend {
  display: flex;
  justify-content: flex-end;
  gap: 14px;
  margin-top: 12px;
  font-size: 12px;
}

.timeline-legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.timeline-legend i {
  width: 20px;
  height: 10px;
  border-radius: 3px;
}

.legend-normal { background: var(--el-color-primary); }
.legend-repeated { background: var(--el-color-primary); outline: 2px solid #147c73; }
.legend-skipped { background: repeating-linear-gradient(135deg, #d9e7ef 0 4px, #edf4f8 4px 8px); }
.learning-stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  margin: 14px 0;
}

.learning-stats div {
  padding: 16px;
  border-radius: 8px;
  background: #f8fafc;
}

.learning-stats span {
  display: block;
  color: #64748b;
  font-size: 13px;
}

.learning-stats strong {
  display: block;
  margin-top: 8px;
  font-size: 24px;
}

.preview-actions {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}

:global(.resource-dialog .el-dialog) { border-radius: 8px; }
:global(.resource-dialog .el-dialog__header) { padding: 20px 24px 14px; border-bottom: 1px solid #edf1f7; }
:global(.resource-dialog .el-dialog__body) { padding: 22px 24px; }
:global(.resource-dialog .el-dialog__footer) { padding: 12px 24px 20px; }
:global(.resource-preview-dialog .el-dialog) { max-width: calc(100vw - 48px); border-radius: 8px; }
:global(.resource-preview-dialog .el-dialog__header) { padding: 20px 24px 14px; border-bottom: 1px solid #edf1f7; color: #20363e; font-weight: 700; }
:global(.resource-preview-dialog .el-dialog__body) { padding: 22px 24px; background: #f8fbff; }
:global(.resource-preview-dialog .el-dialog__footer) { padding: 12px 24px 20px; }

@media (max-width: 1400px) {
  .filter-form { grid-template-columns: repeat(3, minmax(180px, 1fr)); }
}

@media (max-width: 900px) {
  .resource-page { padding: 18px; }
  .preview-layout.with-tracking,
  .filter-form,
  .resource-form,
  .info-grid,
  .learning-stats,
  .tracking-metrics,
  .tracking-detail-grid { grid-template-columns: 1fr; }

  .office-preview { padding: 14px; min-height: 420px; }
  .word-preview-page,
  .ppt-preview-slide { padding: 20px; }
  .resource-pagination,
  .preview-title-row,
  .tracking-panel-head,
  .heatmap-title { align-items: flex-start; flex-direction: column; }
}
</style>
