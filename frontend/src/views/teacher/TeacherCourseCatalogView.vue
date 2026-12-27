<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { UploadFile, UploadUserFile } from 'element-plus'
import {
  Delete,
  Document,
  Edit,
  FolderOpened,
  Plus,
  Refresh,
  Upload,
} from '@element-plus/icons-vue'
import { generateCourseCatalogDraft, type AiCourseCatalogDraft } from '../../api/courses'
import { getKnowledgeGraph, createKnowledgeNode, type KnowledgeNodeRecord } from '../../api/knowledge'
import { getClassDetail, updateClass } from '../../api/classes'
import { getResources, type CourseResource } from '../../api/resources'
import { getTasks, type LearningTask } from '../../api/tasks'
import { confirmDanger } from '../../utils/confirm'

interface CatalogForm {
  title: string
  nodeType: '章' | '节'
  code: string
  parentId: number | null
  published: boolean
}

interface CatalogNode {
  id: number
  parentId: number | null
  courseId: number
  title: string
  nodeType: '章' | '节'
  code: string
  published: boolean
  resources: string[]
  tasks: string[]
  knowledgePoints: string[]
  stats: {
    learners: number
    completionRate: number
    avgDuration: string
    videoHeat: string
  }
}

const route = useRoute()
const router = useRouter()
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')

const courseMap: Record<number, string> = {
  1: 'Python编程与数据分析基础',
  2: '软件工程经济学',
  3: '数据结构',
  4: '人工智能导论',
  5: '数据库系统原理',
}

const catalogNodes = ref<CatalogNode[]>([])

const courseId = computed(() => Number(route.params.courseId || 0))
const courseName = computed(() => String(route.query.name || courseMap[courseId.value] || '未命名课程'))
const currentNodes = computed(() => catalogNodes.value.filter((node) => node.courseId === courseId.value))
const courseResources = ref<CourseResource[]>([])
const courseTasks = ref<LearningTask[]>([])
const courseKnowledgeNodes = ref<KnowledgeNodeRecord[]>([])
const rootNodes = computed(() => currentNodes.value.filter((node) => node.parentId === null))
const selectedNodeId = ref<number | null>(null)
const selectedNodeIds = ref<number[]>([])
const catalogDeleting = ref(false)
const catalogSaving = ref(false)
const outlineImporting = ref(false)
const outlineImportDialogVisible = ref(false)
const outlineFileList = ref<UploadUserFile[]>([])
const selectedOutlineFileName = ref('')
const selectedOutlineFile = ref<File | null>(null)
const nodeDialogVisible = ref(false)
const isEditingDetail = ref(false)
const editableTitle = ref('')
const newKnowledgePoint = ref('')
const knowledgeCandidateOptions = computed(() => courseKnowledgeNodes.value.map((node) => ({
  id: node.id,
  name: node.nodeName,
  chapter: currentNodes.value.find((item) => item.id === node.catalogNodeId)?.title || '整门课程',
})))
const isAddingKnowledgePoint = ref(false)
const nodeForm = reactive<CatalogForm>({
  title: '',
  nodeType: '章',
  code: '',
  parentId: null,
  published: false,
})

const parseCourseInfo = (courseInfoJson: string | null, courseInfo?: Record<string, unknown>) => {
  if (courseInfo) return courseInfo
  if (!courseInfoJson) return {}
  try {
    return JSON.parse(courseInfoJson) as Record<string, unknown>
  } catch {
    return {}
  }
}

const normalizeCatalogNode = (node: Partial<CatalogNode>): CatalogNode => {
  const stats = typeof node.stats === 'object' && node.stats
    ? { ...buildDefaultStats(), ...node.stats }
    : buildDefaultStats()
  return {
    id: Number(node.id),
    parentId: node.parentId == null ? null : Number(node.parentId),
    courseId: courseId.value,
    title: String(node.title || '未命名节点'),
    nodeType: node.nodeType === '节' ? '节' : '章',
    code: String(node.code || ''),
    published: Boolean(node.published),
    resources: Array.isArray(node.resources) ? node.resources.map(String) : [],
    tasks: Array.isArray(node.tasks) ? node.tasks.map(String) : [],
    knowledgePoints: Array.isArray(node.knowledgePoints) ? node.knowledgePoints.map(String) : [],
    stats,
  }
}

const loadCatalogNodes = async () => {
  if (!courseId.value) return
  try {
    const [classResult, resourceResult, taskResult, knowledgeResult] = await Promise.allSettled([
      getClassDetail(courseId.value),
      getResources({ page: 1, pageSize: 1000, classId: courseId.value }),
      getTasks({ page: 1, pageSize: 1000, classId: courseId.value }),
      getKnowledgeGraph(courseId.value),
    ])

    if (classResult.status === 'rejected') throw classResult.reason

    const info = parseCourseInfo(classResult.value.data.courseInfoJson, classResult.value.data.courseInfo)
    const storedNodes = Array.isArray(info.catalogNodes)
      ? (info.catalogNodes as Partial<CatalogNode>[]).map(normalizeCatalogNode).filter((node) => Number.isFinite(node.id))
      : []

    courseResources.value = resourceResult.status === 'fulfilled' ? resourceResult.value.data.records : []
    courseTasks.value = taskResult.status === 'fulfilled' ? taskResult.value.data.records : []
    courseKnowledgeNodes.value = knowledgeResult.status === 'fulfilled' ? knowledgeResult.value.data.nodes : []

    catalogNodes.value = [
      ...catalogNodes.value.filter((node) => node.courseId !== courseId.value),
      ...storedNodes,
    ]
    selectedNodeId.value = currentNodes.value.find((node) => node.id === selectedNodeId.value)?.id ?? currentNodes.value[0]?.id ?? null
  } catch {
    showTeacherToast?.('课程目录加载失败，请刷新重试')
  }
}

const persistCatalogNodes = () => updateClass(courseId.value, {
  catalogNodes: currentNodes.value.map((node) => ({ ...node })) as unknown as Record<string, unknown>[],
})

onMounted(loadCatalogNodes)

const selectedNode = computed(() => {
  const fallback = currentNodes.value[0] ?? null
  if (!selectedNodeId.value) return fallback
  return currentNodes.value.find((node) => node.id === selectedNodeId.value) ?? fallback
})

const chapterOptions = computed(() => currentNodes.value.filter((node) => node.nodeType === '章'))
const childNodes = (parentId: number) => currentNodes.value.filter((node) => node.parentId === parentId)

const nextChapterNumber = computed(() => {
  const numbers = rootNodes.value
    .map((node) => Number(node.code.match(/^\d+/)?.[0]))
    .filter((value) => Number.isFinite(value))
  return Math.max(0, ...numbers) + 1
})

const selectedParentChapter = computed(() => chapterOptions.value.find((node) => node.id === nodeForm.parentId))

const nextSectionNumber = computed(() => {
  if (!selectedParentChapter.value) return 1
  const numbers = childNodes(selectedParentChapter.value.id)
    .map((node) => Number(node.code.split('.')[1]))
    .filter((value) => Number.isFinite(value))
  return Math.max(0, ...numbers) + 1
})

const generatedNodeCode = computed(() => {
  if (nodeForm.nodeType === '章') return String(nextChapterNumber.value)
  if (!selectedParentChapter.value) return ''
  const chapterCode = selectedParentChapter.value.code.match(/^\d+/)?.[0] ?? selectedParentChapter.value.code
  return `${chapterCode}.${nextSectionNumber.value}`
})

const chineseNumber = (value: number) => {
  const digits = ['零', '一', '二', '三', '四', '五', '六', '七', '八', '九']
  if (value < 10) return digits[value]
  if (value < 20) return `十${value % 10 ? digits[value % 10] : ''}`
  if (value < 100) return `${digits[Math.floor(value / 10)]}十${value % 10 ? digits[value % 10] : ''}`
  return String(value)
}

const selectNode = (node: CatalogNode) => {
  selectedNodeId.value = node.id
  isEditingDetail.value = false
  newKnowledgePoint.value = ''
}

const isNodeSelected = (nodeId: number) => selectedNodeIds.value.includes(nodeId)

const descendantNodes = (nodeId: number) => {
  const result: CatalogNode[] = []
  const queue = currentNodes.value.filter((node) => node.parentId === nodeId)
  while (queue.length) {
    const node = queue.shift()
    if (!node) continue
    result.push(node)
    queue.push(...currentNodes.value.filter((item) => item.parentId === node.id))
  }
  return result
}

const cascadeNodeIds = (nodeId: number) => [nodeId, ...descendantNodes(nodeId).map((node) => node.id)]

const toggleNodeSelection = (nodeId: number, checked: boolean) => {
  const ids = cascadeNodeIds(nodeId)
  selectedNodeIds.value = checked
    ? Array.from(new Set([...selectedNodeIds.value, ...ids]))
    : selectedNodeIds.value.filter((id) => !ids.includes(id))
}

const handleNodeSelectionChange = (nodeId: number, checked: string | number | boolean) => {
  toggleNodeSelection(nodeId, Boolean(checked))
}

const nextNodeId = () => Math.max(0, ...catalogNodes.value.map((node) => node.id)) + 1

const uniqueList = (items: string[]) => Array.from(new Set(items.map((item) => item.trim()).filter(Boolean)))

const resourceLabel = (resource: CourseResource) => resource.resourceTitle || resource.fileName || `资源 #${resource.id}`
const taskLabel = (task: LearningTask) => task.taskTitle || `任务 #${task.id}`
const nodeIdSet = (nodes: CatalogNode[]) => new Set(nodes.map((node) => node.id))

const buildDefaultStats = () => ({
  learners: 0,
  completionRate: 0,
  avgDuration: '0 分钟',
  videoHeat: '暂无视频学习数据',
})

const extractMinutes = (duration: string) => Number(duration.match(/\d+/)?.[0] ?? 0)

const buildAggregateStats = (nodes: CatalogNode[]) => {
  if (!nodes.length) return buildDefaultStats()
  const learners = Math.max(...nodes.map((node) => node.stats.learners))
  const completionRate = Math.round(
    nodes.reduce((total, node) => total + node.stats.completionRate, 0) / nodes.length,
  )
  const totalDuration = nodes.reduce((total, node) => total + extractMinutes(node.stats.avgDuration), 0)
  const heatNotes = uniqueList(nodes.map((node) => node.stats.videoHeat)).slice(0, 2)
  return {
    learners,
    completionRate,
    avgDuration: `${totalDuration} 分钟`,
    videoHeat: heatNotes.length ? heatNotes.join('；') : '暂无视频学习数据',
  }
}

const selectedDetail = computed(() => {
  if (!selectedNode.value) return null
  const nodes = selectedNode.value.nodeType === '章'
    ? [selectedNode.value, ...descendantNodes(selectedNode.value.id)]
    : [selectedNode.value]
  const ids = nodeIdSet(nodes)
  const linkedResources = courseResources.value
    .filter((resource) => resource.catalogNodeId != null && ids.has(Number(resource.catalogNodeId)))
    .map(resourceLabel)
  const linkedTasks = courseTasks.value
    .filter((task) => task.catalogNodeId != null && ids.has(Number(task.catalogNodeId)))
    .map(taskLabel)
  const linkedKnowledgePoints = courseKnowledgeNodes.value
    .filter((node) => node.catalogNodeId != null && ids.has(Number(node.catalogNodeId)))
    .map((node) => node.nodeName)

  return {
    ...selectedNode.value,
    published: nodes.every((node) => node.published),
    resources: uniqueList([...nodes.flatMap((node) => node.resources), ...linkedResources]),
    tasks: uniqueList([...nodes.flatMap((node) => node.tasks), ...linkedTasks]),
    knowledgePoints: uniqueList([...nodes.flatMap((node) => node.knowledgePoints), ...linkedKnowledgePoints]),
    stats: buildAggregateStats(nodes),
  }
})
const resetNodeForm = () => {
  Object.assign(nodeForm, {
    title: '',
    nodeType: '章',
    code: '',
    parentId: null,
    published: false,
  })
}

const openCreateNodeDialog = () => {
  resetNodeForm()
  nodeDialogVisible.value = true
}

const saveNode = async () => {
  const nodeName = nodeForm.title.trim()
  if (!nodeName) {
    showTeacherToast?.('请输入节点名称')
    return
  }
  if (nodeForm.nodeType === '节' && !selectedParentChapter.value) {
    showTeacherToast?.('请选择父级章节')
    return
  }

  const code = generatedNodeCode.value
  const title = nodeForm.nodeType === '章'
    ? `第${code}章 ${nodeName}`
    : `${code} 第${chineseNumber(nextSectionNumber.value)}节 ${nodeName}`

  const newNode: CatalogNode = {
    id: nextNodeId(),
    parentId: nodeForm.nodeType === '章' ? null : nodeForm.parentId,
    courseId: courseId.value,
    title,
    nodeType: nodeForm.nodeType,
    code,
    published: nodeForm.published,
    resources: [],
    tasks: [],
    knowledgePoints: [],
    stats: buildDefaultStats(),
  }
  catalogNodes.value.push(newNode)
  selectedNodeId.value = newNode.id
  catalogSaving.value = true
  try {
    await persistCatalogNodes()
    nodeDialogVisible.value = false
    showTeacherToast?.('章节节点已新增')
  } catch {
    catalogNodes.value = catalogNodes.value.filter((node) => node.id !== newNode.id)
    selectedNodeId.value = currentNodes.value[0]?.id ?? null
    showTeacherToast?.('章节节点保存失败，请重试')
  } finally {
    catalogSaving.value = false
  }
}

const startInlineEdit = () => {
  if (!selectedNode.value) return
  editableTitle.value = selectedNode.value.title
  newKnowledgePoint.value = ''
  isEditingDetail.value = true
}

const cancelInlineEdit = () => {
  isEditingDetail.value = false
  editableTitle.value = ''
  newKnowledgePoint.value = ''
}

const saveInlineEdit = async () => {
  if (!selectedNode.value) return
  const title = editableTitle.value.trim()
  if (!title) {
    showTeacherToast?.('请输入节点名称')
    return
  }
  const targetNode = selectedNode.value
  const previousTitle = targetNode.title
  targetNode.title = title
  catalogSaving.value = true
  try {
    await persistCatalogNodes()
    isEditingDetail.value = false
    showTeacherToast?.('节点信息已更新')
  } catch {
    targetNode.title = previousTitle
    showTeacherToast?.('节点信息保存失败，请重试')
  } finally {
    catalogSaving.value = false
  }
}

const addKnowledgePoint = async () => {
  if (!selectedNode.value) return
  const value = newKnowledgePoint.value.trim()
  if (!value) return

  const targetNode = selectedNode.value
  const previousPoints = [...targetNode.knowledgePoints]
  const existingLinked = courseKnowledgeNodes.value.some(
    (node) => node.nodeName === value && Number(node.catalogNodeId) === targetNode.id,
  )

  if (!targetNode.knowledgePoints.includes(value)) targetNode.knowledgePoints.push(value)
  catalogSaving.value = true
  try {
    if (!existingLinked) {
      const response = await createKnowledgeNode({
        courseId: courseId.value,
        catalogNodeId: targetNode.id,
        nodeName: value,
        nodeCode: targetNode.code + '-KP-' + (targetNode.knowledgePoints.length),
        description: targetNode.title + '中的课程知识点。',
        difficulty: '基础',
        level: 1,
      })
      courseKnowledgeNodes.value.push(response.data)
    }
    await persistCatalogNodes()
    newKnowledgePoint.value = ''
    isAddingKnowledgePoint.value = false
    showTeacherToast?.('知识点已加入课程知识点中心，并关联当前目录')
  } catch {
    targetNode.knowledgePoints = previousPoints
    showTeacherToast?.('知识点关联失败，请重试')
  } finally {
    catalogSaving.value = false
  }
}

const showKnowledgePointInput = () => {
  isAddingKnowledgePoint.value = true
}

const removeKnowledgePoint = async (point: string) => {
  if (!selectedNode.value) return
  const targets = selectedNode.value.nodeType === '章'
    ? [selectedNode.value, ...descendantNodes(selectedNode.value.id)]
    : [selectedNode.value]
  const previousValues = new Map(targets.map((node) => [node.id, [...node.knowledgePoints]]))
  targets.forEach((node) => {
    node.knowledgePoints = node.knowledgePoints.filter((item) => item !== point)
  })
  try {
    await persistCatalogNodes()
  } catch {
    targets.forEach((node) => {
      node.knowledgePoints = previousValues.get(node.id) ?? []
    })
    showTeacherToast?.('移除知识点关联失败，请重试')
  }
}

const toggleSelectedPublishStatus = async () => {
  if (!selectedNode.value) return
  const nextStatus = !selectedDetail.value?.published
  const ids = new Set(cascadeNodeIds(selectedNode.value.id))
  const previousStatuses = new Map(currentNodes.value.map((node) => [node.id, node.published]))
  catalogNodes.value.forEach((node) => {
    if (ids.has(node.id)) node.published = nextStatus
  })
  catalogSaving.value = true
  try {
    await persistCatalogNodes()
    showTeacherToast?.(nextStatus ? '节点已发布' : '已撤销发布')
  } catch {
    catalogNodes.value.forEach((node) => {
      if (previousStatuses.has(node.id)) node.published = previousStatuses.get(node.id) ?? false
    })
    showTeacherToast?.('发布状态保存失败，请重试')
  } finally {
    catalogSaving.value = false
  }
}

const openOutlineImportDialog = () => {
  outlineFileList.value = []
  selectedOutlineFileName.value = ''
  selectedOutlineFile.value = null
  outlineImportDialogVisible.value = true
}

const handleOutlineFileChange = (uploadFile: UploadFile) => {
  selectedOutlineFileName.value = uploadFile.name
  selectedOutlineFile.value = uploadFile.raw ?? null
  outlineFileList.value = [{ name: uploadFile.name, url: '' }]
}

const buildImportedCatalogNodes = (draft: AiCourseCatalogDraft): CatalogNode[] => {
  const codeToId = new Map<string, number>()
  let nextId = nextNodeId()
  draft.nodes.forEach((node) => {
    codeToId.set(node.code, nextId)
    nextId += 1
  })

  return draft.nodes.map((node): CatalogNode => ({
    id: codeToId.get(node.code) ?? nextNodeId(),
    parentId: node.parentCode ? (codeToId.get(node.parentCode) ?? null) : null,
    courseId: courseId.value,
    title: node.title,
    nodeType: node.nodeType,
    code: node.code,
    published: false,
    resources: [],
    tasks: [],
    knowledgePoints: uniqueList(node.knowledgePoints ?? []),
    stats: buildDefaultStats(),
  }))
}

const confirmOutlineImport = async () => {
  if (!selectedOutlineFile.value || !selectedOutlineFileName.value) {
    showTeacherToast?.('请先选择大纲文件')
    return
  }

  const previousNodes = [...catalogNodes.value]
  outlineImporting.value = true
  try {
    const response = await generateCourseCatalogDraft(courseId.value, selectedOutlineFile.value)
    const importedNodes = buildImportedCatalogNodes(response.data)
    if (!importedNodes.length) {
      showTeacherToast?.('未识别到有效目录，请更换文件后重试')
      return
    }

    catalogNodes.value.push(...importedNodes)
    selectedNodeId.value = importedNodes[0]?.id ?? null
    await persistCatalogNodes()
    outlineImportDialogVisible.value = false
    outlineFileList.value = []
    selectedOutlineFile.value = null
    selectedOutlineFileName.value = ''
    showTeacherToast?.(`已识别并导入 ${importedNodes.length} 个目录节点`)
  } catch (error: unknown) {
    catalogNodes.value = previousNodes
    const status = (error as { response?: { status?: number } })?.response?.status
    if (status === 404) {
      showTeacherToast?.('AI 目录识别接口未生效，请重启后端服务后重试')
      return
    }
    const backendMessage =
      (error as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      (error as { message?: string })?.message ||
      '大纲导入失败，请重试'
    showTeacherToast?.(backendMessage)
  } finally {
    outlineImporting.value = false
  }
}

const handleBatchPublish = async () => {
  if (!selectedNodeIds.value.length) return
  const ids = collectCascadeIds(selectedNodeIds.value)
  const previousStatuses = new Map(currentNodes.value.map((node) => [node.id, node.published]))
  catalogNodes.value.forEach((node) => {
    if (ids.has(node.id)) node.published = true
  })
  catalogSaving.value = true
  try {
    await persistCatalogNodes()
    showTeacherToast?.(`已发布 ${ids.size} 个节点`)
  } catch {
    catalogNodes.value.forEach((node) => {
      if (previousStatuses.has(node.id)) node.published = previousStatuses.get(node.id) ?? false
    })
    showTeacherToast?.('批量发布失败，请重试')
  } finally {
    catalogSaving.value = false
  }
}

const collectCascadeIds = (nodeIds: number[]) => {
  const ids = new Set(nodeIds)
  let changed = true
  while (changed) {
    changed = false
    catalogNodes.value.forEach((node) => {
      if (node.parentId && ids.has(node.parentId) && !ids.has(node.id)) {
        ids.add(node.id)
        changed = true
      }
    })
  }
  return ids
}

const handleBatchDelete = async () => {
  if (!selectedNodeIds.value.length) return
  const previousNodes = [...catalogNodes.value]
  const previousSelectedIds = [...selectedNodeIds.value]
  const deleteIds = collectCascadeIds(selectedNodeIds.value)
  const deletedSelected = selectedNode.value ? deleteIds.has(selectedNode.value.id) : false
  catalogNodes.value = catalogNodes.value.filter((node) => !deleteIds.has(node.id))
  selectedNodeIds.value = []
  if (deletedSelected) selectedNodeId.value = currentNodes.value[0]?.id ?? null
  catalogDeleting.value = true
  try {
    await persistCatalogNodes()
    showTeacherToast?.(`已删除 ${deleteIds.size} 个节点`)
  } catch {
    catalogNodes.value = previousNodes
    selectedNodeIds.value = previousSelectedIds
    showTeacherToast?.('目录节点删除失败，请重试')
  } finally {
    catalogDeleting.value = false
  }
}

const goBackCourses = () => {
  router.push({ name: 'teacher-courses' })
}

const goCourseHome = () => {
  router.push({ name: 'teacher-courses' })
}
</script>

<template>
  <div class="course-catalog-page">
    <div class="page-heading">
      <button type="button" class="breadcrumb-link" @click="goBackCourses">课程管理</button>
      <span>/</span>
      <button type="button" class="breadcrumb-title" @click="goCourseHome">{{ courseName }}</button>
      <span>/</span>
      <h1 class="page-title">课程目录</h1>
    </div>

    <el-card class="catalog-toolbar-card" shadow="never">
      <div class="catalog-toolbar">
        <el-button type="primary" :icon="Upload" @click="openOutlineImportDialog">从大纲导入</el-button>
        <el-button :icon="Plus" @click="openCreateNodeDialog">新增章节</el-button>
        <el-button :icon="Refresh" :disabled="!selectedNodeIds.length || catalogSaving" :loading="catalogSaving" @click="handleBatchPublish">
          批量发布{{ selectedNodeIds.length ? ` (${selectedNodeIds.length})` : '' }}
        </el-button>
        <el-button
          plain
          type="danger"
          :icon="Delete"
          :disabled="!selectedNodeIds.length || catalogDeleting"
          :loading="catalogDeleting"
          @click="confirmDanger(
            `确认删除选中的 ${selectedNodeIds.length} 个目录节点吗？其子节点也会一起删除。`,
            handleBatchDelete,
            '批量删除目录节点',
          )"
        >
          批量删除{{ selectedNodeIds.length ? ` (${selectedNodeIds.length})` : '' }}
        </el-button>
      </div>
    </el-card>

    <div class="catalog-workspace">
      <el-card class="catalog-tree-card" shadow="never">
        <div class="panel-title-row">
          <h2>目录树</h2>
          <span>共 {{ currentNodes.length }} 个节点</span>
        </div>

        <div class="catalog-tree">
          <section v-for="chapter in rootNodes" :key="chapter.id" class="chapter-group">
            <button
              type="button"
              class="tree-node chapter-node"
              :class="{ active: selectedNode?.id === chapter.id }"
              @click="selectNode(chapter)"
            >
              <span class="node-main">
                <el-checkbox class="node-checkbox" :model-value="isNodeSelected(chapter.id)" @change="handleNodeSelectionChange(chapter.id, $event)" @click.stop />
                <el-icon><FolderOpened /></el-icon>
                <strong>{{ chapter.title }}</strong>
              </span>
              <span class="node-status" :class="chapter.published ? 'published' : 'draft'">
                {{ chapter.published ? '已发布' : '未发布' }}
              </span>
            </button>

            <div class="lesson-list">
              <button
                v-for="lesson in childNodes(chapter.id)"
                :key="lesson.id"
                type="button"
                class="tree-node lesson-node"
                :class="{ active: selectedNode?.id === lesson.id }"
                @click="selectNode(lesson)"
              >
                <span class="node-main">
                  <el-checkbox class="node-checkbox" :model-value="isNodeSelected(lesson.id)" @change="handleNodeSelectionChange(lesson.id, $event)" @click.stop />
                  <el-icon><Document /></el-icon>
                  <span>{{ lesson.title }}</span>
                </span>
                <span class="node-status" :class="lesson.published ? 'published' : 'draft'">
                  {{ lesson.published ? '已发布' : '未发布' }}
                </span>
              </button>
            </div>
          </section>
        </div>
      </el-card>

      <el-card class="catalog-detail-card" shadow="never">
        <template v-if="selectedDetail">
          <div class="detail-header">
            <div class="detail-title-area">
              <span class="detail-eyebrow">当前节点</span>
              <el-input v-if="isEditingDetail" v-model="editableTitle" class="detail-title-input" />
              <h2 v-else>{{ selectedDetail.title }}</h2>
            </div>
            <div class="detail-actions">
              <template v-if="isEditingDetail">
                <el-button @click="cancelInlineEdit">取消</el-button>
                <el-button type="primary" :loading="catalogSaving" @click="saveInlineEdit">保存</el-button>
              </template>
              <template v-else>
                <el-button :icon="Edit" @click="startInlineEdit">编辑节点</el-button>
                <el-button :type="selectedDetail.published ? 'warning' : 'primary'" :loading="catalogSaving" @click="toggleSelectedPublishStatus">
                  {{ selectedDetail.published ? '撤销发布' : '发布' }}
                </el-button>
              </template>
            </div>
          </div>
          <section class="detail-section">
            <h3>关联资源</h3>
            <div class="tag-list">
              <span v-for="item in selectedDetail.resources" :key="item">{{ item }}</span>
              <span v-if="!selectedDetail.resources.length" class="empty-tag">暂无关联资源</span>
            </div>
          </section>
          <section class="detail-section">
            <h3>关联任务</h3>
            <div class="tag-list task-list">
              <span v-for="item in selectedDetail.tasks" :key="item">{{ item }}</span>
              <span v-if="!selectedDetail.tasks.length" class="empty-tag">暂无关联任务</span>
            </div>
          </section>
          <section class="detail-section">
            <div class="section-title-row">
              <h3>关联知识点</h3>
              <el-button
                v-if="isEditingDetail && !isAddingKnowledgePoint"
                plain
                type="primary"
                size="small"
                :icon="Plus"
                @click="showKnowledgePointInput"
              >
                添加
              </el-button>
            </div>
            <div class="knowledge-list">
              <el-tag
                v-for="item in selectedDetail.knowledgePoints"
                :key="item"
                :closable="isEditingDetail"
                disable-transitions
                @close="removeKnowledgePoint(item)"
              >
                {{ item }}
              </el-tag>
              <span v-if="!selectedDetail.knowledgePoints.length && !isEditingDetail" class="empty-tag">暂无关联知识点</span>
            </div>
            <div v-if="isEditingDetail && isAddingKnowledgePoint" class="knowledge-add-row">
              <el-select
                v-model="newKnowledgePoint"
                filterable
                allow-create
                default-first-option
                size="small"
                placeholder="选择已有知识点或输入新知识点"
              >
                <el-option v-for="node in knowledgeCandidateOptions" :key="node.id" :label="node.name + ' · ' + node.chapter" :value="node.name" />
              </el-select>
              <el-button size="small" type="primary" :loading="catalogSaving" @click="addKnowledgePoint">添加</el-button>
              <el-button size="small" @click="isAddingKnowledgePoint = false">取消</el-button>
            </div>
          </section>

          <section class="detail-section">
            <h3>学习统计</h3>
            <div class="stats-grid">
              <article>
                <span>学习人数</span>
                <strong>{{ selectedDetail.stats.learners }}</strong>
                <em>人</em>
              </article>
              <article>
                <span>完成率</span>
                <strong>{{ selectedDetail.stats.completionRate }}</strong>
                <em>%</em>
              </article>
              <article>
                <span>平均学习时长</span>
                <strong>{{ selectedDetail.stats.avgDuration }}</strong>
              </article>
            </div>
            <p class="heat-note">视频热力提示：{{ selectedDetail.stats.videoHeat }}</p>
          </section>
        </template>

        <div v-else class="empty-detail">
          <el-icon><Document /></el-icon>
          <p>当前课程还没有目录节点</p>
        </div>
      </el-card>
    </div>

    <el-dialog v-model="outlineImportDialogVisible" title="从大纲导入" width="560px" class="catalog-form-dialog">
      <div class="catalog-import-panel">
        <strong>上传课程大纲文件</strong>
        <p>上传后会调用 AI 识别章节结构，并生成可继续手动调整的课程目录。</p>
        <el-upload
          v-model:file-list="outlineFileList"
          drag
          :auto-upload="false"
          :limit="1"
          accept=".doc,.docx,.pdf,.txt,.md"
          :on-change="handleOutlineFileChange"
        >
          <el-icon class="upload-icon"><Upload /></el-icon>
          <div class="el-upload__text">拖拽文件到此处，或点击选择文件</div>
          <template #tip>
            <div class="el-upload__tip">支持 doc/docx/pdf/txt/md，识别后会追加到当前课程目录。</div>
          </template>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="outlineImportDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="outlineImporting" @click="confirmOutlineImport">导入</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="nodeDialogVisible"
      title="新增章节"
      width="620px"
      class="catalog-form-dialog"
    >
      <el-form class="catalog-form" label-width="86px">
        <el-form-item label="节点名称" required>
          <el-input v-model="nodeForm.title" placeholder="请输入节点名称" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="节点类型" required>
            <el-select v-model="nodeForm.nodeType" placeholder="请选择节点类型">
              <el-option label="章" value="章" />
              <el-option label="节" value="节" />
            </el-select>
          </el-form-item>
          <el-form-item label="父级章节">
            <el-select v-model="nodeForm.parentId" clearable :disabled="nodeForm.nodeType === '章'" placeholder="请选择父级章节">
              <el-option v-for="chapter in chapterOptions" :key="chapter.id" :label="chapter.title" :value="chapter.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="目录编号">
            <el-input :model-value="generatedNodeCode" disabled placeholder="选择父级章节后自动生成" />
          </el-form-item>
          <el-form-item label="发布状态">
            <el-switch v-model="nodeForm.published" active-text="已发布" inactive-text="未发布" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="nodeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="catalogSaving" @click="saveNode">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.course-catalog-page {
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

.catalog-toolbar-card,
.catalog-tree-card,
.catalog-detail-card {
  border: 1px solid #e9eef6;
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(36, 58, 95, 0.06);
}

.catalog-toolbar-card {
  margin-bottom: 22px;
}

.catalog-toolbar-card :deep(.el-card__body) {
  padding: 22px 24px;
}

.catalog-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
}

.catalog-toolbar :deep(.el-button),
.detail-header :deep(.el-button) {
  height: 40px;
  border-radius: 5px;
  font-weight: 700;
}

.catalog-toolbar :deep(.el-button--primary),
.detail-header :deep(.el-button--primary) {
  --el-button-bg-color: #2fb8aa;
  --el-button-border-color: #2fb8aa;
  --el-button-hover-bg-color: #26a79a;
  --el-button-hover-border-color: #26a79a;
}

.catalog-workspace {
  display: grid;
  grid-template-columns: 420px minmax(0, 1fr);
  gap: 22px;
  align-items: stretch;
}

.catalog-tree-card,
.catalog-detail-card {
  height: 100%;
  overflow: hidden;
}

.catalog-tree-card :deep(.el-card__body),
.catalog-detail-card :deep(.el-card__body) {
  padding: 0;
}

.panel-title-row {
  height: 64px;
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #edf1f7;
}

.panel-title-row h2 {
  margin: 0;
  color: #14213d;
  font-size: 18px;
}

.panel-title-row span {
  color: #64748b;
  font-size: 14px;
}

.catalog-tree {
  padding: 18px 18px 22px;
}

.chapter-group + .chapter-group {
  margin-top: 14px;
}

.tree-node {
  width: 100%;
  min-height: 44px;
  border: 1px solid transparent;
  border-radius: 6px;
  padding: 0 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  background: transparent;
  color: #334155;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.tree-node:hover,
.tree-node.active {
  border-color: #c7ece8;
  background: #f0fdfa;
}

.chapter-node {
  font-weight: 700;
}

.lesson-list {
  margin: 8px 0 0 22px;
  padding-left: 14px;
  border-left: 1px solid #e2e8f0;
}

.node-main {
  min-width: 0;
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.node-checkbox {
  flex: 0 0 auto;
  height: 18px;
  margin-right: 2px;
}

.node-checkbox :deep(.el-checkbox__label) {
  display: none;
}

.node-main strong,
.node-main span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-main .el-icon {
  flex: 0 0 auto;
  color: #2fb8aa;
}

.node-status {
  flex: 0 0 auto;
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
}

.node-status.published {
  color: #0f8f7f;
  background: #e7fbf7;
}

.node-status.draft {
  color: #8a6d1d;
  background: #fff7d6;
}

.detail-header {
  min-height: 86px;
  padding: 20px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  border-bottom: 1px solid #edf1f7;
}

.detail-title-area {
  min-width: 0;
  flex: 1;
}

.detail-actions {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.detail-title-input {
  max-width: 520px;
  margin-top: 6px;
}

.detail-title-input :deep(.el-input__wrapper) {
  min-height: 40px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dbe3ee inset;
}

.detail-eyebrow {
  color: #64748b;
  font-size: 13px;
  font-weight: 700;
}

.detail-header h2 {
  margin: 6px 0 0;
  color: #14213d;
  font-size: 22px;
  line-height: 1.25;
}

.detail-section {
  margin: 18px 24px;
  padding: 18px;
  border: 1px solid #e6edf3;
  border-radius: 8px;
  background: #ffffff;
}

.detail-section h3 {
  margin: 0 0 14px;
  color: #14213d;
  font-size: 16px;
}
.section-title-row {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 10px;
  margin-bottom: 14px;
}

.section-title-row h3 {
  margin: 0;
}

.section-title-row :deep(.el-button) {
  height: 28px;
  padding: 0 10px;
  border-radius: 5px;
}

.stats-grid {
  display: grid;
  gap: 14px;
}

.tag-list,
.knowledge-list {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.tag-list span,
.knowledge-list span {
  min-height: 30px;
  padding: 5px 10px;
  border: 1px solid #dbeafe;
  border-radius: 5px;
  background: #f8fbff;
  color: #475569;
  font-size: 13px;
  box-sizing: border-box;
}

.knowledge-list span {
  border-color: #c7ece8;
  background: #f0fdfa;
  color: #0f766e;
  font-weight: 700;
}

.knowledge-list :deep(.el-tag) {
  min-height: 30px;
  padding: 5px 10px;
  border-color: #c7ece8;
  border-radius: 5px;
  background: #f0fdfa;
  color: #0f766e;
  font-size: 13px;
  font-weight: 700;
}

.knowledge-add-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.knowledge-add-row :deep(.el-input) {
  width: 160px;
}

.empty-tag {
  color: #94a3b8 !important;
  background: #f8fafc !important;
  border-color: #e2e8f0 !important;
  font-weight: 500 !important;
}

.stats-grid {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.stats-grid article {
  min-height: 82px;
  padding: 14px;
  border-radius: 8px;
  background: #f8fafc;
  box-sizing: border-box;
}

.stats-grid span {
  display: block;
  margin-bottom: 8px;
  color: #64748b;
  font-size: 13px;
}

.stats-grid strong {
  color: #14213d;
  font-size: 26px;
  line-height: 1;
}

.stats-grid em {
  margin-left: 4px;
  color: #64748b;
  font-style: normal;
}

.heat-note {
  margin: 14px 0 0;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}

.empty-detail {
  min-height: 420px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: 12px;
  color: #94a3b8;
}

.empty-detail .el-icon {
  font-size: 42px;
}

.catalog-import-panel {
  padding: 4px 0 2px;
}

.catalog-import-panel strong {
  display: block;
  margin-bottom: 8px;
  color: #14213d;
  font-size: 16px;
}

.catalog-import-panel p {
  margin: 0 0 16px;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
}

.catalog-import-panel :deep(.el-upload-dragger) {
  border-radius: 8px;
  background: #f8fbff;
}

.upload-icon {
  margin-bottom: 8px;
  color: #2fb8aa;
  font-size: 32px;
}

.catalog-form :deep(.el-input__wrapper),
.catalog-form :deep(.el-textarea__inner),
.catalog-form :deep(.el-select__wrapper) {
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dbe3ee inset;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 18px;
}

:global(.catalog-form-dialog .el-dialog) {
  border-radius: 8px;
}

:global(.catalog-form-dialog .el-dialog__header) {
  padding: 20px 24px 14px;
  margin-right: 0;
  border-bottom: 1px solid #edf1f7;
}

:global(.catalog-form-dialog .el-dialog__body) {
  padding: 20px 24px;
}

:global(.catalog-form-dialog .el-dialog__footer) {
  padding: 0 24px 20px;
}

:global(.catalog-form-dialog .el-button--primary) {
  --el-button-bg-color: #2fb8aa;
  --el-button-border-color: #2fb8aa;
  --el-button-hover-bg-color: #26a79a;
  --el-button-hover-border-color: #26a79a;
}
@media (max-width: 1180px) {
  .catalog-workspace {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 760px) {
  .course-catalog-page {
    padding: 18px;
  }

  .page-heading,
  .detail-header,
  .catalog-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }

  .stats-grid {
    grid-template-columns: 1fr;
  }

  .catalog-toolbar :deep(.el-button),
  .detail-header :deep(.el-button) {
    width: 100%;
    justify-content: center;
  }
}
</style>
