<script setup lang="ts">
import { computed, inject, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { useRoute, useRouter } from 'vue-router'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import KnowledgeTagInput from '../../components/teacher/KnowledgeTagInput.vue'
import type { UploadFile, UploadUserFile } from 'element-plus'
import {
  Close,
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
  uploadAndCreateResource as apiUploadAndCreateResource,
  updateResource as apiUpdateResource,
  deleteResource as apiDeleteResource,
  getResourceTracking,
  getResourcePreview,
  type ResourcePreview,
  type ResourceTracking,
} from '../../api/resources'
import { getClasses, type TeachingClass } from '../../api/classes'
import { extractResourceKnowledge } from '../../api/ai'
import { getKnowledgeGraph, createKnowledgeNode } from '../../api/knowledge'
import { confirmDanger } from '../../utils/confirm'
import { useUserStore } from '../../stores/user'

type ResourceType = 'PDF' | 'PPT' | 'WORD' | 'VIDEO' | 'IMAGE' | 'LINK' | 'CODE'
type ResourceStatus = 'published' | 'draft' | 'processing' | 'failed'
type PreviewMode = 'document' | 'video' | 'link' | 'image' | 'code'

interface CatalogOption {
  id: number
  courseId: number
  label: string
  type: '章' | '节'
}

interface CourseOption {
  id: number
  name: string
  classIds: number[]
  classes: string[]
  catalogNodes: CatalogOption[]
}

interface TeachingResource {
  id: number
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
  knowledgePoints: string[]
  taskRefs: number
  status: ResourceStatus
  previewMode: PreviewMode
  previewStatus: 'READY' | 'PROCESSING' | 'FAILED'
  downloadEnabled: boolean
  uploadTime: string
  description: string
  stats: {
    learners: number
    completionRate: number
    avgDuration: string
    heatHint: string
  }
}

interface KnowledgeTagOption {
  id: number
  name: string
  chapter?: string
}

interface ResourceForm {
  courseId: number | null
  catalogId: number | null
  title: string
  description: string
  type: ResourceType
  visibleScope: string[]
  downloadEnabled: boolean
  knowledgeText: string
  linkUrl: string
}

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const userStore = useUserStore()
const router = useRouter()
const route = useRoute()

// ── 对接后端 API：状态 ──
const loading = ref(false)
const resources = ref<TeachingResource[]>([])
const courses = ref<CourseOption[]>([])
const totalCount = ref(0)
const knowledgeNodeNameMap = ref<Record<number, string>>({})
const knowledgeOptionsByCourse = ref<Record<number, KnowledgeTagOption[]>>({})

// 后端 CourseResource → 前端 TeachingResource 映射
function parseCourseInfo(courseInfoJson: string | null, courseInfo?: Record<string, unknown>) {
  if (courseInfo && Object.keys(courseInfo).length) return courseInfo
  if (!courseInfoJson) return {}
  try {
    return JSON.parse(courseInfoJson) as Record<string, unknown>
  } catch {
    return {}
  }
}

function resolveCourseName(cls: TeachingClass, info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)) {
  return String(info.courseName || cls.className || '未命名课程')
}

function readCatalogOptions(info: Record<string, unknown>, courseId: number): CatalogOption[] {
  const nodes = Array.isArray(info.catalogNodes) ? info.catalogNodes : []
  return nodes.map((node: any) => {
    const title = String(node.title || node.name || '未命名目录').trim()
    return {
      id: Number(node.id),
      courseId,
      label: title,
      type: (node.nodeType === '节' ? '节' : '章') as CatalogOption['type'],
    }
  }).filter((node) => Number.isFinite(node.id))
}

function mapCourseResource(item: any, classMap: Record<number, CourseOption>): TeachingResource {
  const type = normalizeResourceType(item.resourceType, item.fileName, item.mimeType)
  const dateStr = item.createdAt ? item.createdAt.substring(0, 16).replace('T', ' ') : ''
  const knowledgePoints = parseKnowledgeIds(item.knowledgeNodeIdsJson)
  const course = classMap[item.classId]
  const catalog = course?.catalogNodes.find((node) => node.id === item.catalogNodeId)
  return {
    id: item.id,
    title: item.resourceTitle || '',
    fileName: item.fileName || '未上传文件',
    fileUrl: item.fileUrl || '',
    mimeType: item.mimeType || '',
    type,
    classId: item.classId ?? 0,
    courseId: course?.id ?? item.classId ?? 0,
    courseName: course?.name || item.courseName || item.className || `班级 #${item.classId}`,
    catalogId: item.catalogNodeId ?? null,
    catalogName: catalog?.label || '整门课程共享',
    visibleScope: '全部教学班',
    uploader: `用户 #${item.uploaderId}`,
    fileSize: formatSizeFromBytes(item.fileSize),
    duration: item.durationSeconds ? formatDuration(item.durationSeconds) : '',
    knowledgePoints,
    taskRefs: 0,
    status: item.previewStatus === 'READY' ? 'published' : 'draft',
    previewMode: previewModeByType(type),
    previewStatus: item.previewStatus || 'READY',
    downloadEnabled: item.downloadEnabled !== false,
    uploadTime: dateStr,
    description: '',
    stats: { learners: 0, completionRate: 0, avgDuration: '-', heatHint: '暂无可用的学习统计数据。' },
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

function parseKnowledgeIds(jsonStr: string | null): string[] {
  if (!jsonStr) return []
  try {
    const ids = JSON.parse(jsonStr)
    return Array.isArray(ids)
      ? ids.map((id: unknown) => knowledgeNodeNameMap.value[Number(id)] || `知识点 #${id}`)
      : []
  } catch {
    return []
  }
}

function formatDuration(seconds: number): string {
  if (!seconds) return ''
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${m}:${s.toString().padStart(2, '0')}`
}

// ── 加载课程列表 ──
async function loadClasses() {
  try {
    const res = await getClasses({ pageSize: 1000 })
    const grouped = new Map<string, CourseOption>()

    ;(res.data.records || []).forEach((cls: TeachingClass) => {
      const info = parseCourseInfo(cls.courseInfoJson, cls.courseInfo)
      const name = resolveCourseName(cls, info)
      const existing = grouped.get(name)
      if (existing) {
        existing.classIds.push(cls.id)
        if (!existing.classes.includes(cls.className)) existing.classes.push(cls.className)
        readCatalogOptions(info, existing.id).forEach((node) => {
          if (!existing.catalogNodes.some((item) => item.id === node.id)) existing.catalogNodes.push(node)
        })
        return
      }

      grouped.set(name, {
        id: cls.id,
        name,
        classIds: [cls.id],
        classes: ['全部教学班', cls.className].filter(Boolean),
        catalogNodes: readCatalogOptions(info, cls.id),
      })
    })

    courses.value = Array.from(grouped.values())
    catalogOptions.value = courses.value.flatMap((course) => course.catalogNodes)
  } catch {
    courses.value = []
    catalogOptions.value = []
  }
}


const rememberKnowledgeNode = (courseId: number, node: { id: number; nodeName: string; catalogNodeId?: number | null }) => {
  knowledgeNodeNameMap.value[node.id] = node.nodeName
  const catalog = catalogOptions.value.find((item) => item.id === node.catalogNodeId)
  const option = { id: node.id, name: node.nodeName, chapter: catalog?.label }
  const existing = knowledgeOptionsByCourse.value[courseId] ?? []
  knowledgeOptionsByCourse.value[courseId] = existing.some((item) => item.id === node.id)
    ? existing.map((item) => item.id === node.id ? option : item)
    : [...existing, option]
}

async function loadKnowledgeOptions() {
  knowledgeNodeNameMap.value = {}
  knowledgeOptionsByCourse.value = {}
  await Promise.all(courses.value.map(async (course) => {
    try {
      const graph = await getKnowledgeGraph(course.id)
      graph.data.nodes.forEach((node) => rememberKnowledgeNode(course.id, node))
    } catch {
      knowledgeOptionsByCourse.value[course.id] = knowledgeOptionsByCourse.value[course.id] ?? []
    }
  }))
}
// ── 加载资源列表 ──
async function loadResources() {
  loading.value = true
  try {
    const params: Record<string, any> = { page: currentPage.value, pageSize: pageSize.value }
    const classMap: Record<number, CourseOption> = {}
    courses.value.forEach((course) => {
      course.classIds.forEach((classId) => { classMap[classId] = course })
    })
    if (selectedType.value !== '全部类型') params.resourceType = selectedType.value
    if (keyword.value.trim()) params.keyword = keyword.value.trim()

    const res = await getResources(params)
    const pageResult = res.data
    let mappedResources = (pageResult.records || []).map((item: any) => mapCourseResource(item, classMap))
    if (selectedCourseId.value !== '全部课程') {
      const selectedCourse = courses.value.find((course) => course.id === selectedCourseId.value)
      if (selectedCourse) mappedResources = mappedResources.filter((item) => selectedCourse.classIds.includes(item.classId))
    }
    if (selectedCatalogId.value !== '全部目录') {
      mappedResources = mappedResources.filter((item) => item.catalogId === selectedCatalogId.value)
    }
    resources.value = mappedResources
    totalCount.value = mappedResources.length
  } catch {
    resources.value = []
    totalCount.value = 0
  } finally {
    loading.value = false
  }
}

// ── 初始化 ──
onMounted(async () => {
  await loadClasses()
  await loadKnowledgeOptions()
  await loadResources()
  openInitialResourceAction()
})

const catalogOptions = ref<CatalogOption[]>([])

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
const selectedCourseId = ref<number | '全部课程'>('全部课程')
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
  courseId: null,
  catalogId: null,
  title: '',
  description: '',
  type: 'PDF',
  visibleScope: ['全部教学班'],
  downloadEnabled: true,
  knowledgeText: '',
  linkUrl: '',
})

const resourceForm = reactive<ResourceForm>(createEmptyForm())
const editForm = reactive<ResourceForm>(createEmptyForm())

const filteredCatalogOptions = computed(() => {
  if (!resourceForm.courseId) return []
  return catalogOptions.value.filter((item) => item.courseId === resourceForm.courseId)
})

const filteredEditCatalogOptions = computed(() => {
  if (!editForm.courseId) return []
  return catalogOptions.value.filter((item) => item.courseId === editForm.courseId)
})

const courseClassOptions = computed(() => courses.value.find((item) => item.id === resourceForm.courseId)?.classes ?? ['全部教学班'])
const editClassOptions = computed(() => courses.value.find((item) => item.id === editForm.courseId)?.classes ?? ['全部教学班'])

const catalogFilterOptions = computed(() => {
  if (selectedCourseId.value === '全部课程') return catalogOptions.value
  return catalogOptions.value.filter((item) => item.courseId === selectedCourseId.value)
})

const filteredResources = computed(() => {
  return resources.value
})

const pagedResources = computed(() => {
  return resources.value
})

watch([keyword, selectedCourseId, selectedCatalogId, selectedType], () => {
  currentPage.value = 1
  loadResources()
})

watch(selectedCourseId, () => {
  selectedCatalogId.value = '全部目录'
})

watch(() => resourceForm.courseId, () => {
  resourceForm.catalogId = null
  resourceForm.visibleScope = ['全部教学班']
})

watch(() => editForm.courseId, () => {
  editForm.catalogId = null
  editForm.visibleScope = ['全部教学班']
})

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

const parseVisibleScope = (scope: string) => {
  if (!scope || scope === '全部教学班') return ['全部教学班']
  return scope.split(/[、,，]/).map((item) => item.trim()).filter(Boolean)
}

const normalizeScopeSelection = (scopes: string[]) => {
  if (!scopes.length) return ['全部教学班']
  const last = scopes[scopes.length - 1]
  if (last === '全部教学班') return ['全部教学班']
  return scopes.filter((item) => item !== '全部教学班')
}

const hasResourceFile = (resource: TeachingResource | null) => !!resource && resource.fileName !== '未上传文件'
const localPreviewUrls = new Set<string>()

const revokeLocalFileUrl = (url?: string) => {
  if (!url || !localPreviewUrls.has(url)) return
  URL.revokeObjectURL(url)
  localPreviewUrls.delete(url)
}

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
const buildEmptyHeatmap = (durationText?: string) => {
  const totalMinutes = durationText && /^\d+:\d{2}$/.test(durationText)
    ? Number(durationText.split(':')[0]) + Math.ceil(Number(durationText.split(':')[1]) / 60)
    : 40
  const step = Math.max(1, Math.ceil(totalMinutes / 8))
  return Array.from({ length: 8 }, (_, index) => ({
    label: `${String(index * step).padStart(2, '0')}:00-${String((index + 1) * step).padStart(2, '0')}:00`,
    watchIntensity: 0,
    replayIntensity: 0,
    skipIntensity: 0,
  }))
}

const formatHeatmapSecond = (second: number) => {
  const safeSecond = Math.max(0, Math.round(second))
  const minute = Math.floor(safeSecond / 60)
  const sec = safeSecond % 60
  return `${String(minute).padStart(2, '0')}:${String(sec).padStart(2, '0')}`
}

const heatmapSegmentCount = (duration: number) => {
  if (duration <= 0) return 8
  const targetSeconds = duration <= 180 ? 10 : duration <= 600 ? 30 : 300
  return Math.max(1, Math.min(24, Math.ceil(duration / targetSeconds)))
}

const isSingleWholeVideoHeatmap = (tracking: ResourceTracking) => {
  const item = tracking.heatmap?.[0]
  if (!item || tracking.heatmap.length !== 1 || !tracking.durationSeconds) return false
  const span = Math.max(0, (item.endSecond || 0) - (item.startSecond || 0))
  return span === 0 || span >= tracking.durationSeconds * 0.8
}

const buildSummaryHeatmap = (tracking: ResourceTracking) => {
  const duration = Math.max(0, tracking.durationSeconds || 0)
  if (!duration) return buildEmptyHeatmap()
  const segmentCount = heatmapSegmentCount(duration)
  const segmentLength = duration / segmentCount
  const watchedEnd = Math.min(duration, Math.max(0, tracking.averageWatchedSeconds || Math.round(duration * (tracking.averageCompletionRate || 0) / 100)))
  return Array.from({ length: segmentCount }, (_, index) => {
    const start = index * segmentLength
    const end = index === segmentCount - 1 ? duration : (index + 1) * segmentLength
    const overlap = Math.max(0, Math.min(end, watchedEnd) - start)
    const intensity = Math.min(100, Math.round(overlap * 100 / Math.max(1, end - start)))
    return {
      label: `${formatHeatmapSecond(start)}-${formatHeatmapSecond(end)}`,
      watchIntensity: intensity,
      replayIntensity: 0,
      skipIntensity: 0,
    }
  })
}

const normalizeTrackingHeatmap = (tracking: ResourceTracking, resource: TeachingResource) => {
  if (isSingleWholeVideoHeatmap(tracking) && (tracking.averageCompletionRate || 0) < 100) {
    return buildSummaryHeatmap(tracking)
  }
  return (tracking.heatmap?.length ? tracking.heatmap : buildEmptyHeatmap(resource.duration)).map((item) => ({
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
      heatmap: buildEmptyHeatmap(),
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
      heatmap: buildEmptyHeatmap(resource.duration),
    }
  }
  return {
    totalDuration: formatTrackingDuration(tracking.totalWatchedSeconds),
    avgDuration: formatTrackingDuration(tracking.averageWatchedSeconds),
    completionRate: tracking.averageCompletionRate || 0,
    skippedSegments: tracking.skippedSegments?.length ? tracking.skippedSegments.map(segmentLabel) : ['暂无明显跳过片段'],
    repeatedSegments: tracking.repeatedSegments?.length ? tracking.repeatedSegments.map(segmentLabel) : ['暂无明显重复观看片段'],
    heatmap: normalizeTrackingHeatmap(tracking, resource),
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
    resource.stats.learners = res.data.learnerCount
    resource.stats.completionRate = res.data.averageCompletionRate
    resource.stats.avgDuration = formatTrackingDuration(res.data.averageWatchedSeconds)
    resource.stats.heatHint = res.data.learnerCount > 0 ? `来自 ${res.data.learnerCount} 名学生的播放行为统计。` : '暂无可用的学习统计数据。'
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
  localPreviewUrls.forEach((url) => URL.revokeObjectURL(url))
  localPreviewUrls.clear()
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

const readVideoDurationSeconds = (file: File): Promise<number | undefined> => new Promise((resolve) => {
  const video = document.createElement('video')
  const objectUrl = URL.createObjectURL(file)
  const cleanup = () => {
    URL.revokeObjectURL(objectUrl)
    video.removeAttribute('src')
    video.load()
  }
  video.preload = 'metadata'
  video.onloadedmetadata = () => {
    const duration = Number.isFinite(video.duration) ? Math.ceil(video.duration) : undefined
    cleanup()
    resolve(duration && duration > 0 ? duration : undefined)
  }
  video.onerror = () => {
    cleanup()
    resolve(undefined)
  }
  video.src = objectUrl
})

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

const splitKnowledgeText = (text: string) => text
  .split(/[、,，;；\n]/)
  .map((item) => item.trim())
  .filter(Boolean)

const mergeKnowledgeText = (current: string, candidates: string[]) => {
  const merged = Array.from(new Set([...splitKnowledgeText(current), ...candidates.map((item) => item.trim()).filter(Boolean)]))
  return merged.join('，')
}

const resourceKnowledgeTags = computed({
  get: () => splitKnowledgeText(resourceForm.knowledgeText),
  set: (tags: string[]) => { resourceForm.knowledgeText = tags.join('，') },
})

const editKnowledgeTags = computed({
  get: () => splitKnowledgeText(editForm.knowledgeText),
  set: (tags: string[]) => { editForm.knowledgeText = tags.join('，') },
})

const resourceKnowledgeSuggestions = computed(() => resourceForm.courseId ? knowledgeOptionsByCourse.value[resourceForm.courseId] ?? [] : [])
const editKnowledgeSuggestions = computed(() => editForm.courseId ? knowledgeOptionsByCourse.value[editForm.courseId] ?? [] : [])
const makeFallbackKnowledgeCandidates = (form: ResourceForm, resource?: TeachingResource | null) => {
  const source = [form.title, resource?.fileName, form.description]
    .filter(Boolean)
    .join(' ')
    .replace(/\.[a-z0-9]+$/i, '')
  const tokens = source
    .split(/[\s,，、;；：:《》“”"'()（）\[\]【】_-]+/)
    .map((item) => item.trim())
    .filter((item) => item.length >= 2 && !/^\d+$/.test(item))
  return Array.from(new Set(tokens)).slice(0, 5)
}

const resolveKnowledgeNodeIds = async (form: ResourceForm) => {
  if (!form.courseId) return []
  const items = splitKnowledgeText(form.knowledgeText)
  if (!items.length) return []

  const ids = new Set<number>()
  const names = items.filter((item) => {
    if (/^\d+$/.test(item)) {
      ids.add(Number(item))
      return false
    }
    const match = item.match(/^知识点\s*#\s*(\d+)$/)
    if (match) {
      ids.add(Number(match[1]))
      return false
    }
    return true
  })

  if (!names.length) return Array.from(ids)

  const graphRes = await getKnowledgeGraph(form.courseId)
  const byName = new Map(graphRes.data.nodes.map((node) => [node.nodeName, node.id]))
  for (const name of names) {
    const existingId = byName.get(name)
    if (existingId) {
      ids.add(existingId)
      continue
    }
    const created = await createKnowledgeNode({
      courseId: form.courseId,
      catalogNodeId: form.catalogId ?? undefined,
      nodeName: name,
      difficulty: '基础',
      level: 1,
    })
    ids.add(created.data.id)
    byName.set(name, created.data.id)
    rememberKnowledgeNode(form.courseId, created.data)
  }

  return Array.from(ids)
}

const recognizeKnowledgeForForm = async (form: ResourceForm, resource?: TeachingResource | null) => {
  if (!form.courseId) {
    showTeacherToast?.('请先选择所属课程')
    return
  }

  aiRecognizing.value = true
  try {
    if (resource?.id) await extractResourceKnowledge(resource.id)
    const graphRes = await getKnowledgeGraph(form.courseId)
    const source = [form.title, form.description, resource?.fileName].filter(Boolean).join(' ').toLowerCase()
    let candidates = graphRes.data.nodes
      .filter((node) => source.includes(node.nodeName.toLowerCase()))
      .map((node) => node.nodeName)
      .slice(0, 6)

    if (!candidates.length) {
      candidates = makeFallbackKnowledgeCandidates(form, resource)
    }

    if (!candidates.length) {
      showTeacherToast?.('暂未识别到明确知识点，可手动补充')
      return
    }

    form.knowledgeText = mergeKnowledgeText(form.knowledgeText, candidates)
    showTeacherToast?.('已识别知识点，可继续手动调整后保存')
  } catch (e) {
    console.error('AI识别知识点失败:', e)
    showTeacherToast?.('AI识别失败，可先手动填写知识点')
  } finally {
    aiRecognizing.value = false
  }
}
const saveResource = async (_publishNow = false) => {
  if (!resourceForm.courseId || !resourceForm.title.trim()) {
    showTeacherToast?.('请先选择课程并填写资源标题')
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
    const userId = userStore.state.user?.id ?? 0
    if (!userId) {
      showTeacherToast?.('请先登录')
      return
    }
    const knowledgeNodeIds = await resolveKnowledgeNodeIds(resourceForm)
    const resourceType = resourceForm.type === 'WORD' ? 'DOC' : resourceForm.type
    const durationSeconds = await getVideoDurationSeconds(file, resourceForm.type)
    await apiCreateResource({
      file,
      classId: resourceForm.courseId,
      catalogNodeId: resourceForm.catalogId,
      uploaderId: userId,
      resourceTitle: resourceForm.title.trim(),
      resourceType,
      durationSeconds,
      knowledgeNodeIds,
      downloadEnabled: resourceForm.downloadEnabled,
    })
    uploadDialogVisible.value = false
    showTeacherToast?.('资源已上传')
    await loadResources()
  } catch (e) {
    console.error('资源上传失败:', e)
    showTeacherToast?.(getRequestErrorMessage(e, '资源上传失败，请重试'))
  }
}

const saveBatchResources = async () => {
  if (batchFileList.value.length === 0) {
    showTeacherToast?.('请先选择要批量上传的文件')
    return
  }
  let successCount = 0
  for (const file of batchFileList.value) {
    try {
      const type = inferTypeByFile(file.name || '')
      const raw = file.raw instanceof File ? file.raw : null
      if (raw && raw.size > 0) {
        const resourceType = type === 'WORD' ? 'DOC' : type
        const durationSeconds = await getVideoDurationSeconds(raw, type)
        await apiUploadAndCreateResource({
          file: raw,
          classId: selectedCourseId.value !== '全部课程' ? (selectedCourseId.value as number) : 1,
          uploaderId: userStore.state.user?.id ?? 0,
          resourceTitle: (file.name || '未命名资源').replace(/\.[^.]+$/, ''),
          resourceType,
          durationSeconds,
          downloadEnabled: true,
        })
        successCount++
      }
    } catch {
      // 单个文件失败不影响其他文件
    }
  }
  batchDialogVisible.value = false
  showTeacherToast?.(`已批量上传 ${successCount} 个资源${successCount < batchFileList.value.length ? `，${batchFileList.value.length - successCount} 个失败` : ''}`)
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
    description: resource.description,
    type: resource.type,
    visibleScope: parseVisibleScope(resource.visibleScope),
    downloadEnabled: resource.downloadEnabled,
    knowledgeText: resource.knowledgePoints.join('，'),
    linkUrl: resource.type === 'LINK' ? resource.fileName : '',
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
  if (!activeResource.value || !editForm.courseId || !editForm.title.trim()) return
  try {
    const knowledgeNodeIds = await resolveKnowledgeNodeIds(editForm)
    // 如果有新文件，使用 createResource 重新上传并创建；否则仅更新信息
    const file = getSelectedRawFile(editUploadFileList.value)
    if (file) {
      if (file.size <= 0) {
        showTeacherToast?.('文件不能为空')
        return
      }
      const resourceType = editForm.type === 'WORD' ? 'DOC' : editForm.type
      const durationSeconds = await getVideoDurationSeconds(file, editForm.type)
      await apiCreateResource({
        file,
        classId: editForm.courseId,
        catalogNodeId: editForm.catalogId,
        uploaderId: userStore.state.user?.id ?? 0,
        resourceTitle: editForm.title.trim(),
        resourceType,
        durationSeconds,
        knowledgeNodeIds,
        downloadEnabled: editForm.downloadEnabled,
      })
      // 删除旧资源
      await apiDeleteResource(activeResource.value.id)
    } else {
      // 仅更新资源元信息（PUT /api/resources/{id}）
      await apiUpdateResource(activeResource.value.id, {
        resourceTitle: editForm.title.trim(),
        resourceType: editForm.type === 'WORD' ? 'DOC' : editForm.type,
        catalogNodeId: editForm.catalogId,
        knowledgeNodeIds,
        downloadEnabled: editForm.downloadEnabled,
      })
    }
    editUploadFileList.value = []
    detailEditing.value = false
    editDialogVisible.value = false
    showTeacherToast?.('资源信息已更新')
    await loadResources()
  } catch (e) {
    showTeacherToast?.(getRequestErrorMessage(e, '更新资源失败，请重试'))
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

const removeActiveResourceFile = () => {
  if (!activeResource.value) return
  revokeLocalFileUrl(activeResource.value.fileUrl)
  Object.assign(activeResource.value, {
    fileName: '未上传文件',
    fileUrl: '',
    mimeType: '',
    fileSize: '未上传',
    previewStatus: 'FAILED' as const,
  })
  editUploadFileList.value = []
  showTeacherToast?.('资源文件已移除')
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

const deleteResource = async (resource: TeachingResource) => {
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
  for (const item of selectedRows.value) {
    try {
      await apiDeleteResource(item.id)
      successCount++
    } catch {
      // 单个失败不影响其他
    }
  }
  selectedRows.value = []
  showTeacherToast?.(`已删除 ${successCount} 个资源${successCount < selectedRows.value.length ? `，${selectedRows.value.length - successCount} 个失败` : ''}`)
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
    item.knowledgePoints.join('、'),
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
  selectedCourseId.value = '全部课程'
  selectedCatalogId.value = '全部目录'
  selectedType.value = '全部类型'
}
</script>
<template>
  <div class="resource-page">
    <h1 class="page-title">教学资源</h1>


    <el-card class="filter-card" shadow="never">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="资源信息">
          <el-input v-model="keyword" class="resource-search" placeholder="搜索资源名称 / 文件名 / 上传者" clearable>
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
        </el-form-item>
        <el-form-item label="所属课程">
          <el-select v-model="selectedCourseId" class="resource-filter">
            <el-option label="全部课程" value="全部课程" />
            <el-option v-for="course in courses" :key="course.id" :label="course.name" :value="course.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="课程目录">
          <el-select v-model="selectedCatalogId" class="resource-filter">
            <el-option label="全部目录" value="全部目录" />
            <el-option v-for="node in catalogFilterOptions" :key="node.id" :label="node.label" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="selectedType" class="resource-filter">
            <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search">搜索</el-button>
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
        row-key="id"
        v-loading="loading"
        element-loading-text="正在加载资源..."
        empty-text="暂无资源数据"
        @selection-change="selectedRows = $event"
      >
        <el-table-column type="selection" width="54" align="center" />
        <el-table-column label="资源名称" min-width="220">
          <template #default="{ row }">
            <div class="resource-title-cell">
              <strong>{{ row.title }}</strong>
              <p>{{ row.fileName }}</p>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="92">
          <template #default="{ row }">
            <span class="type-chip" :class="getTypeMeta(row.type).className">{{ getTypeMeta(row.type).label }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="courseName" label="所属课程" min-width="190" />
        <el-table-column label="关联目录" min-width="190">
          <template #default="{ row }">
            <span :class="{ muted: row.catalogName === '未关联目录' }">{{ row.catalogName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="visibleScope" label="可见范围" width="120" />
        <el-table-column label="知识点" min-width="170">
          <template #default="{ row }">
            <div class="knowledge-mini-list">
              <span v-for="point in row.knowledgePoints.slice(0, 2)" :key="point">{{ point }}</span>
              <span v-if="row.knowledgePoints.length > 2">+{{ row.knowledgePoints.length - 2 }}</span>
              <span v-if="!row.knowledgePoints.length" class="muted">未关联</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="uploadTime" label="上传时间" width="150" />
        <el-table-column label="操作" min-width="260" align="center" fixed="right">
          <template #default="{ row }">
            <div class="table-actions">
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
            @current-change="loadResources"
            @size-change="loadResources"
          />
        </el-config-provider>
      </div>
    </el-card>

    <el-dialog v-model="uploadDialogVisible" title="上传资源" width="720px" class="resource-dialog">
      <el-form class="resource-form" label-width="92px">
        <el-form-item label="所属课程" required>
          <el-select v-model="resourceForm.courseId" placeholder="请选择课程">
            <el-option v-for="course in courses" :key="course.id" :label="course.name" :value="course.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="课程目录">
          <el-select v-model="resourceForm.catalogId" placeholder="不选择则归属整门课程" clearable>
            <el-option v-for="node in filteredCatalogOptions" :key="node.id" :label="node.label" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="资源标题" required><el-input v-model="resourceForm.title" placeholder="请输入资源标题" /></el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="resourceForm.type">
            <el-option v-for="item in typeOptions.slice(1)" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="resourceForm.type === 'LINK'" label="资源链接"><el-input v-model="resourceForm.linkUrl" placeholder="请输入外部链接地址" /></el-form-item>
        <el-form-item label="可见范围">
          <el-select v-model="resourceForm.visibleScope" multiple collapse-tags collapse-tags-tooltip @change="resourceForm.visibleScope = normalizeScopeSelection(resourceForm.visibleScope)">
            <el-option v-for="item in courseClassOptions" :key="item" :label="item" :value="item">
              <div class="scope-option">
                <el-checkbox :model-value="resourceForm.visibleScope.includes(item)" />
                <span>{{ item }}</span>
              </div>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="知识点" class="form-full-row"><KnowledgeTagInput v-model="resourceKnowledgeTags" :suggestions="resourceKnowledgeSuggestions" placeholder="输入知识点后回车，例如：傅里叶算法" hint="可手动添加知识点，保存后会与当前章节和资源建立关联。" /></el-form-item>
        <el-form-item label="资源说明"><el-input v-model="resourceForm.description" type="textarea" :rows="3" placeholder="补充资源用途、学习建议或注意事项" /></el-form-item>
        <el-form-item label="允许下载"><el-switch v-model="resourceForm.downloadEnabled" active-text="允许" inactive-text="仅预览" /></el-form-item>
      </el-form>
      <div class="resource-import-panel upload-file-section">
        <strong>上传课程资源文件</strong>
        <p>课程目录可不选，不选时作为整门课程共享资源；资源提交后可在详情中使用 AI 识别知识点。</p>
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
          <div>拖拽文件到此处，或点击选择文件</div>
          <template #tip><p class="upload-tip">支持 PDF/PPT/Word/视频/图片/链接资源，视频上传后可生成学习进度统计。</p></template>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="uploadDialogVisible = false">取消</el-button>
        <el-button @click="saveResource(false)">保存草稿</el-button>
        <el-button type="primary" @click="saveResource(true)">上传并发布</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="batchDialogVisible" title="批量上传资源" width="620px" class="resource-dialog">
      <div class="resource-import-panel">
        <strong>批量上传课程资源</strong>
        <p>批量上传会先保存为未发布资源，默认归入 Python 课程，后续可批量补充目录和可见范围。</p>
        <el-upload v-model:file-list="batchFileList" drag multiple :auto-upload="false">
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div>拖拽多个文件到此处，或点击选择文件</div>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="batchDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveBatchResources">导入</el-button>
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
        <el-form-item label="所属课程" required>
          <el-select v-model="editForm.courseId" :disabled="!detailEditing">
            <el-option v-for="course in courses" :key="course.id" :label="course.name" :value="course.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="课程目录">
          <el-select v-model="editForm.catalogId" placeholder="不选择则归属整门课程" clearable :disabled="!detailEditing">
            <el-option v-for="node in filteredEditCatalogOptions" :key="node.id" :label="node.label" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="资源标题" required><el-input v-model="editForm.title" :readonly="!detailEditing" /></el-form-item>
        <el-form-item label="资源类型">
          <el-select v-model="editForm.type" :disabled="!detailEditing">
            <el-option v-for="item in typeOptions.slice(1)" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="可见范围">
          <el-select v-model="editForm.visibleScope" multiple collapse-tags collapse-tags-tooltip :disabled="!detailEditing" @change="editForm.visibleScope = normalizeScopeSelection(editForm.visibleScope)">
            <el-option v-for="item in editClassOptions" :key="item" :label="item" :value="item">
              <div class="scope-option">
                <el-checkbox :model-value="editForm.visibleScope.includes(item)" />
                <span>{{ item }}</span>
              </div>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="知识点" class="form-full-row"><div class="knowledge-input-row"><KnowledgeTagInput v-model="editKnowledgeTags" :suggestions="editKnowledgeSuggestions" :disabled="!detailEditing" placeholder="输入知识点后回车，例如：高斯算法" hint="保存后会更新该资源与当前章节的知识点关联。" /><el-button :loading="aiRecognizing" :disabled="!detailEditing" @click="recognizeKnowledgeForForm(editForm, activeResource)">AI识别</el-button></div></el-form-item>
        <el-form-item label="资源说明"><el-input v-model="editForm.description" type="textarea" :rows="3" :readonly="!detailEditing" /></el-form-item>
        <el-form-item label="允许下载"><el-switch v-model="editForm.downloadEnabled" active-text="允许" inactive-text="仅预览" :disabled="!detailEditing" /></el-form-item>
      </el-form>

      <div v-if="activeResource" class="resource-file-summary detail-file-section">
        <div class="detail-file-header">
          <strong>资源文件</strong>
        </div>
        <div class="current-file-line">
          <template v-if="hasResourceFile(activeResource)">
            <span>{{ activeResource.fileName }} · {{ getTypeMeta(activeResource.type).label }} · {{ activeResource.fileSize }}</span>
            <el-button v-if="detailEditing" text :icon="Close" class="file-remove-btn" @click="removeActiveResourceFile" />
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
          <div>{{ hasResourceFile(activeResource) ? '拖拽或点击替换文件' : '拖拽或点击提交文件' }}</div>
          <template #tip><p class="upload-tip">不选择文件时仅保存资源信息。</p></template>
        </el-upload>
      </div>

      <template #footer>
        <template v-if="detailEditing">
          <el-button @click="cancelDetailEditing">取消</el-button>
          <el-button type="primary" @click="saveEditResource">保存</el-button>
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
            <span>{{ videoTrackingDetail.completionRate }}%</span>
          </div>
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
          <div class="tracking-heatmap">
            <div class="heatmap-title">
              <h4>学习热力图</h4>
              <span>横轴为视频时间片，颜色表示行为热度强弱</span>
            </div>
            <div ref="videoHeatmapChartRef" class="video-heatmap-chart" aria-label="视频时间轴学习热力图"></div>
          </div>
        </section>
      </div>
      <template #footer>
        <el-button v-if="activeResource?.type === 'VIDEO'" @click="toggleVideoTracking">
          {{ videoTrackingVisible ? '隐藏学习追踪' : '学习追踪' }}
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
  grid-template-columns: minmax(260px, 1.2fr) minmax(200px, 0.9fr) minmax(220px, 0.9fr) minmax(180px, 0.8fr) auto;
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

.resource-table {
  width: 100%;
  min-width: 1280px;
}

.resource-table :deep(.el-table__header th) {
  height: 56px;
  color: #14213d;
  background: #fbfcff;
  font-weight: 700;
}

.resource-table :deep(.el-table__row) {
  height: 64px;
}

.resource-title-cell strong {
  display: block;
  color: #14213d;
  font-weight: 700;
}

.resource-title-cell p {
  margin: 4px 0 0;
  color: #64748b;
  font-size: 12px;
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
  color: #14213d;
  font-size: 15px;
}

.resource-pagination :deep(.el-pagination) {
  --el-pagination-font-size: 14px;
  --el-pagination-button-width: 36px;
  --el-pagination-button-height: 36px;
  --el-pagination-button-bg-color: #ffffff;
  --el-pagination-hover-color: #2fb8aa;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.resource-pagination :deep(.el-pagination.is-background .el-pager li.is-active) {
  --el-pagination-bg-color: #2fb8aa;
  background-color: #2fb8aa;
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
  color: #14213d;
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
  color: #14213d;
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
  color: #2fb8aa;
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
  color: #14213d;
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
  background: linear-gradient(135deg, #14213d, #1f3a5f);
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
  color: #14213d;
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
  color: #2fb8aa;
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
  color: #14213d;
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
  background: color-mix(in srgb, #2fb8aa var(--heat), #dbeafe);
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

.legend-normal { background: #2fb8aa; }
.legend-repeated { background: #2fb8aa; outline: 2px solid #147c73; }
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
:global(.resource-preview-dialog .el-dialog__header) { padding: 20px 24px 14px; border-bottom: 1px solid #edf1f7; color: #14213d; font-weight: 700; }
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
