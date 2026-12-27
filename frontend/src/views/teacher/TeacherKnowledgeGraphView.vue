<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { MagicStick, Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  createKnowledgeEdge,
  createKnowledgeNode,
  deleteKnowledgeNode,
  generateKnowledgeGraphDraft,
  getKnowledgeGraph,
  getTeacherCourses,
  updateKnowledgeNode,
  type AiKnowledgeGraphDraft,
  type KnowledgeEdgeRecord,
  type KnowledgeNodeRecord,
  type TeacherCourse,
} from '../../api/knowledge'
import { associationsForNode } from '../../stores/knowledgeHub'
import { confirmDanger } from '../../utils/confirm'

interface GraphNode {
  id: string
  rawId: number
  name: string
  code: string
  description: string
  difficulty: '入门' | '基础' | '进阶' | '综合'
  chapter: string
  level: number
  category: number
  symbolSize: number
  prerequisites: string[]
  resourceCount: number
  questionCount: number
  taskCount: number
}

interface GraphEdge {
  source: string
  target: string
  relation: string
  value: number
}

const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const router = useRouter()
const route = useRoute()
const chartRef = ref<HTMLDivElement | null>(null)
const loading = ref(false)
const selectedCourse = ref('')
const selectedChapter = ref('全部章节')
const keyword = ref('')
const appliedKeyword = ref('')
const graphNodes = ref<GraphNode[]>([])
const graphEdges = ref<GraphEdge[]>([])
const selectedNodeId = ref('')
const detailVisible = ref(false)
const detailTab = ref('relations')
const nodeDialogVisible = ref(false)
const editDialogVisible = ref(false)
const editForm = ref({
  id: 0,
  name: '',
  code: '',
  chapter: '',
  difficulty: '基础' as GraphNode['difficulty'],
  description: '',
})
const aiGenerating = ref(false)
const courseGraphs = ref<Record<string, { nodes: GraphNode[]; edges: GraphEdge[] }>>({})
const nodeForm = ref({
  name: '',
  code: '',
  chapter: '第1章',
  difficulty: '基础' as GraphNode['difficulty'],
  description: '',
  parentId: '',
})
const graphZoom = ref(1)
let chart: echarts.ECharts | null = null

const teacherCourses = ref<TeacherCourse[]>([])
const courseOptions = computed(() => teacherCourses.value.map((c) => ({ label: c.courseName, value: c.id })))
const courseIdMap = computed(() => {
  const map: Record<string, number> = {}
  teacherCourses.value.forEach((c) => {
    map[c.courseName] = c.id
  })
  return map
})
const categoryColors = ['#2fb8aa', '#4f7ff0', '#f3a11a', '#8b5cf6', '#ef5b79', '#38a3c7']
const relationMeta: Record<string, string> = {
  PREREQUISITE: '前置',
  PRECEDES: '前置',
  CONTAINS: '包含',
  RELATED: '关联',
  APPLIES_TO: '应用',
}

const loadTeacherCourses = async () => {
  try {
    const response = await getTeacherCourses()
    teacherCourses.value = response.data
  } catch {
    showTeacherToast?.('获取课程列表失败')
  }
}

const chapterOptions = computed(() => ['全部章节', ...Array.from(new Set(graphNodes.value.map((node) => node.chapter)))])
const filteredNodes = computed(() => {
  const query = appliedKeyword.value.trim().toLowerCase()
  return graphNodes.value.filter((node) => {
    const chapterMatched = selectedChapter.value === '全部章节' || node.chapter === selectedChapter.value
    const keywordMatched = !query || [node.name, node.code, node.description].some((value) => value.toLowerCase().includes(query))
    return chapterMatched && keywordMatched
  })
})
const filteredEdges = computed(() => {
  const ids = new Set(filteredNodes.value.map((node) => node.id))
  return graphEdges.value.filter((edge) => ids.has(edge.source) && ids.has(edge.target))
})
const graphStats = computed(() => ({
  nodes: filteredNodes.value.length,
  edges: filteredEdges.value.length,
  resources: filteredNodes.value.reduce((sum, node) => sum + node.resourceCount, 0),
  questions: filteredNodes.value.reduce((sum, node) => sum + node.questionCount, 0),
}))
const courseGraphReady = computed(() => graphNodes.value.length > 0)
const activeNode = computed(() => graphNodes.value.find((node) => node.id === selectedNodeId.value) ?? null)
const relatedKnowledge = computed(() => {
  if (!activeNode.value) return []
  return graphEdges.value
    .filter((edge) => edge.source === activeNode.value?.id || edge.target === activeNode.value?.id)
    .map((edge) => {
      const outgoing = edge.source === activeNode.value?.id
      const targetId = outgoing ? edge.target : edge.source
      return {
        id: targetId,
        name: graphNodes.value.find((node) => node.id === targetId)?.name ?? '未知知识点',
        relation: outgoing ? edge.relation : `${edge.relation}来源`,
      }
    })
})

const detailResources = computed(() => {
  if (!activeNode.value) return []
  return associationsForNode(activeNode.value.rawId)
    .filter((item) => item.entityType === 'resource')
    .map((item) => ({ title: item.title, meta: `${item.chapter} · 教学资源` }))
})
const detailQuestions = computed(() => {
  if (!activeNode.value) return []
  return associationsForNode(activeNode.value.rawId)
    .filter((item) => item.entityType === 'question')
    .map((item) => ({ title: item.title, meta: `${item.chapter} · 题库` }))
})
const detailTasks = computed(() => {
  if (!activeNode.value) return []
  return associationsForNode(activeNode.value.rawId)
    .filter((item) => item.entityType === 'task')
    .map((item) => ({ title: item.title, meta: `${item.chapter} · 学习任务` }))
})
const saveAiDraft = async (draft: AiKnowledgeGraphDraft) => {
  const createdIds = new Map<string, number>()
  const courseId = courseIdMap.value[selectedCourse.value]
  const sortedNodes = [...draft.nodes].sort((a, b) => a.level - b.level)

  for (const node of sortedNodes) {
    const parentId = node.parentCode ? createdIds.get(node.parentCode) : undefined
    const response = await createKnowledgeNode({
      courseId,
      nodeName: node.name,
      nodeCode: node.code,
      description: node.description,
      difficulty: node.difficulty,
      level: node.level,
      parentId,
    })
    createdIds.set(node.code, response.data.id)
  }

  for (const edge of draft.edges) {
    const sourceId = createdIds.get(edge.sourceCode)
    const targetId = createdIds.get(edge.targetCode)
    if (!sourceId || !targetId) {
      continue
    }

    await createKnowledgeEdge({
      sourceNodeId: sourceId,
      targetNodeId: targetId,
      relationType: edge.relationType,
      weight: edge.weight ?? 1,
    })
  }
}
const isCourseReady = (course: string) => Boolean(courseGraphs.value[course]?.nodes.length)
const saveCourseGraph = () => {
  courseGraphs.value[selectedCourse.value] = {
    nodes: graphNodes.value.map((node) => ({ ...node, prerequisites: [...node.prerequisites] })),
    edges: graphEdges.value.map((edge) => ({ ...edge })),
  }
}

const escapeHtml = (value: string) => value
  .replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
  .replaceAll('"', '&quot;').replaceAll("'", '&#039;')

const buildTooltip = (node: GraphNode) => {
  const prerequisites = node.prerequisites.length ? node.prerequisites.join('、') : '无前置知识'
  return `
    <div style="width:300px;padding:4px 3px 2px;font-family:Inter,'PingFang SC','Microsoft YaHei',sans-serif">
      <div style="display:flex;align-items:flex-start;justify-content:space-between;gap:14px;margin-bottom:10px">
        <div><strong style="display:block;color:#14213d;font-size:16px;line-height:1.35">${escapeHtml(node.name)}</strong>
        <span style="color:#94a3b8;font-size:11px">${escapeHtml(node.code)} · ${escapeHtml(node.chapter)}</span></div>
        <span style="flex:none;padding:3px 8px;border-radius:5px;background:#eaf7f5;color:#147c73;font-size:11px;font-weight:700">${escapeHtml(node.difficulty)}</span>
      </div>
      <p style="margin:0 0 10px;color:#475569;font-size:12px;line-height:1.65">${escapeHtml(node.description)}</p>
      <div style="padding:8px 10px;border-radius:6px;background:#f5f8fc;color:#64748b;font-size:12px;line-height:1.5">
        <b style="color:#14213d">前置知识：</b>${escapeHtml(prerequisites)}
      </div>
      <div style="display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-top:10px;text-align:center">
        <span style="padding:7px 4px;border-radius:6px;background:#f0fbf9;color:#147c73"><b style="display:block;font-size:15px">${node.resourceCount}</b><i style="font-size:11px;font-style:normal">关联资源</i></span>
        <span style="padding:7px 4px;border-radius:6px;background:#eef5ff;color:#2563eb"><b style="display:block;font-size:15px">${node.questionCount}</b><i style="font-size:11px;font-style:normal">关联题目</i></span>
        <span style="padding:7px 4px;border-radius:6px;background:#fff7e8;color:#c27803"><b style="display:block;font-size:15px">${node.taskCount}</b><i style="font-size:11px;font-style:normal">学习任务</i></span>
      </div>
      <div style="margin-top:9px;color:#2b9f94;font-size:11px;text-align:center;font-weight:700">点击节点查看具体关联内容</div>
    </div>`
}

const mapApiGraph = (nodes: KnowledgeNodeRecord[], edges: KnowledgeEdgeRecord[]) => {
  const names = new Map(nodes.map((node) => [node.id, node.nodeName]))
  const chapters = Array.from(new Set(nodes.map((node) => `第${Math.max(1, node.level)}层知识点`)))
  graphNodes.value = nodes.map((node) => {
    const chapter = `第${Math.max(1, node.level)}层知识点`
    const prerequisites = edges
      .filter((edge) => edge.targetNodeId === node.id && ['PREREQUISITE', 'PRECEDES'].includes(edge.relationType))
      .map((edge) => names.get(edge.sourceNodeId))
      .filter((name): name is string => Boolean(name))
    const associations = associationsForNode(node.id)
    return {
      id: String(node.id), rawId: node.id, name: node.nodeName,
      code: node.nodeCode || `KN-${node.id}`,
      description: node.description || '暂未补充知识点简介。',
      difficulty: (['入门', '基础', '进阶', '综合'].includes(node.difficulty || '') ? node.difficulty : '基础') as GraphNode['difficulty'],
      chapter, level: node.level, category: chapters.indexOf(chapter),
      symbolSize: node.level <= 1 ? 66 : 50, prerequisites,
      resourceCount: associations.filter((item) => item.entityType === 'resource').length,
      questionCount: associations.filter((item) => item.entityType === 'question').length,
      taskCount: associations.filter((item) => item.entityType === 'task').length,
    }
  })
  graphEdges.value = edges.map((edge) => ({
    source: String(edge.sourceNodeId),
    target: String(edge.targetNodeId),
    relation: relationMeta[edge.relationType] || edge.relationType,
    value: Number(edge.weight || 1),
  }))
}

const renderGraph = () => {
  if (!chartRef.value) return
  chart = chart ?? echarts.init(chartRef.value)
  const chapters = Array.from(new Set(filteredNodes.value.map((node) => node.chapter)))
  const categories = chapters.map((name, index) => ({
    name,
    itemStyle: { color: categoryColors[index % categoryColors.length] },
  }))
  const data = filteredNodes.value.map((node) => ({
    ...node,
    category: Math.max(0, chapters.indexOf(node.chapter)),
    draggable: true,
    itemStyle: selectedNodeId.value === node.id
      ? { borderColor: '#0f766e', borderWidth: 4, shadowBlur: 18, shadowColor: 'rgba(47,184,170,.35)' }
      : { borderColor: '#ffffff', borderWidth: 3, shadowBlur: 12, shadowColor: 'rgba(30,64,175,.16)' },
    label: {
      show: true, color: '#ffffff', fontSize: node.level === 0 ? 15 : 12, fontWeight: 700,
      width: Math.max(54, node.symbolSize - 10), overflow: 'break', lineHeight: 15,
    },
  }))

  chart.setOption({
    animationDurationUpdate: 500,
    tooltip: {
      trigger: 'item', triggerOn: 'mousemove', enterable: true, confine: true,
      backgroundColor: '#ffffff', borderColor: '#dce7f1', borderWidth: 1, padding: 12,
      extraCssText: 'border-radius:8px;box-shadow:0 16px 38px rgba(30,50,80,.16);',
      formatter: (params: any) => params.dataType === 'node'
        ? buildTooltip(params.data as GraphNode)
        : escapeHtml(params.data.relation || '关联'),
    },
    legend: {
      type: 'scroll', bottom: 14, left: 'center', itemWidth: 10, itemHeight: 10,
      textStyle: { color: '#64748b', fontSize: 12 }, pageTextStyle: { color: '#64748b' },
    },
    series: [{
      type: 'graph', layout: 'force', data,
      links: filteredEdges.value.map((edge) => ({
        ...edge,
        label: { show: true, formatter: edge.relation, color: '#94a3b8', fontSize: 10 },
      })),
      categories, roam: true, zoom: graphZoom.value, scaleLimit: { min: 0.45, max: 2.5 },
      force: { repulsion: 620, gravity: 0.08, edgeLength: [105, 190], friction: 0.65, layoutAnimation: true },
      edgeSymbol: ['none', 'arrow'], edgeSymbolSize: [0, 7],
      lineStyle: { color: '#b9c7d8', width: 1.5, opacity: 0.78, curveness: 0.05 },
      emphasis: { focus: 'adjacency', scale: 1.12, lineStyle: { color: '#2fb8aa', width: 3, opacity: 1 } },
    }],
  }, true)
  chart.off('click')
  chart.on('click', (params: any) => {
    if (params.dataType !== 'node') return
    selectedNodeId.value = String(params.data.id)
    detailTab.value = 'relations'
    detailVisible.value = true
    renderGraph()
  })
}

const loadGraph = async () => {
  if (!selectedCourse.value || !courseIdMap.value[selectedCourse.value]) {
    graphNodes.value = []
    graphEdges.value = []
    loading.value = false
    return
  }
  loading.value = true
  try {
    const response = await getKnowledgeGraph(courseIdMap.value[selectedCourse.value])
    if (response.data.nodes?.length) {
      mapApiGraph(response.data.nodes, response.data.edges ?? [])
    } else {
      graphNodes.value = []
      graphEdges.value = []
    }
  } catch {
    graphNodes.value = []
    graphEdges.value = []
    showTeacherToast?.('获取知识图谱失败，请检查后端服务')
  } finally {
    saveCourseGraph()
    loading.value = false
    await nextTick()
    renderGraph()
  }
}

const applyFilters = () => {
  appliedKeyword.value = keyword.value
  selectedNodeId.value = ''
  nextTick(renderGraph)
}
const resetFilters = () => {
  selectedChapter.value = '全部章节'
  keyword.value = ''
  appliedKeyword.value = ''
  selectedNodeId.value = ''
  nextTick(renderGraph)
}
const changeCourse = async () => {
  selectedChapter.value = '全部章节'
  keyword.value = ''
  appliedKeyword.value = ''
  selectedNodeId.value = ''
  await loadGraph()
}
const openNodeDialog = () => {
  nodeForm.value = {
    name: '',
    code: '',
    chapter: '第1章',
    difficulty: '基础',
    description: '',
    parentId: '',
  }
  nodeDialogVisible.value = true
}
const saveManualNode = async () => {
  const name = nodeForm.value.name.trim()
  if (!name) {
    showTeacherToast?.('请输入知识点名称')
    return
  }
  const parent = graphNodes.value.find((node) => node.id === nodeForm.value.parentId)
  try {
    const response = await createKnowledgeNode({
      courseId: courseIdMap.value[selectedCourse.value],
      nodeName: name,
      nodeCode: nodeForm.value.code.trim() || undefined,
      description: nodeForm.value.description.trim() || undefined,
      difficulty: nodeForm.value.difficulty,
      level: parent ? parent.level + 1 : 0,
      parentId: parent?.rawId,
    })
    const createdNode = response.data
    const id = String(createdNode.id)
    const node: GraphNode = {
      id,
      rawId: createdNode.id,
      name: createdNode.nodeName,
      code: createdNode.nodeCode || `KN-${createdNode.id}`,
      description: createdNode.description || '暂未补充知识点简介。',
      difficulty: (['入门', '基础', '进阶', '综合'].includes(createdNode.difficulty || '') ? createdNode.difficulty : '基础') as GraphNode['difficulty'],
      chapter: nodeForm.value.chapter.trim() || '未分章节',
      level: createdNode.level,
      category: 0,
      symbolSize: parent ? 52 : 76,
      prerequisites: parent ? [parent.name] : [],
      resourceCount: 0,
      questionCount: 0,
      taskCount: 0,
    }
    if (parent) {
      await createKnowledgeEdge({
        sourceNodeId: parent.rawId,
        targetNodeId: createdNode.id,
        relationType: 'CONTAINS',
        weight: 1,
      })
      graphEdges.value.push({ source: parent.id, target: node.id, relation: '包含', value: 1 })
    }
    graphNodes.value.push(node)
    saveCourseGraph()
    nodeDialogVisible.value = false
    selectedNodeId.value = id
    nextTick(renderGraph)
    showTeacherToast?.(`知识点"${name}"已创建`)
  } catch {
    showTeacherToast?.('创建知识点失败，请重试')
  }
}
const handleAiGenerate = async () => {
  if (courseGraphReady.value) {
    showTeacherToast?.('当前课程已有图谱，暂不重复生成')
    return
  }
  aiGenerating.value = true
  try {
    const courseId = courseIdMap.value[selectedCourse.value]
    if (!courseId) {
      showTeacherToast?.('请先选择课程')
      return
    }
    const draftResponse = await generateKnowledgeGraphDraft(courseId)
    await saveAiDraft(draftResponse.data)
    await loadGraph()
    showTeacherToast?.('AI 图谱已生成，可继续手动补充和调整')
  } catch (error: unknown) {
    // 仅显示一条提示：优先使用后端返回的真实错误信息
    const backendMessage =
      (error as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      (error as { message?: string })?.message ||
      'AI 生成图谱失败，请重试'
    showTeacherToast?.(backendMessage)
  } finally {
    aiGenerating.value = false
  }
}
const changeZoom = (delta: number) => {
  graphZoom.value = Math.min(2.5, Math.max(0.45, Number((graphZoom.value + delta).toFixed(2))))
  renderGraph()
}
const fitGraph = () => {
  graphZoom.value = 1
  selectedNodeId.value = ''
  renderGraph()
}
const selectRelatedNode = (nodeId: string) => {
  selectedNodeId.value = nodeId
  detailTab.value = 'relations'
  renderGraph()
}
const openModule = (path: string) => {
  detailVisible.value = false
  router.push(path)
}
const handleDeleteNode = async () => {
  if (!activeNode.value) return
  try {
    await deleteKnowledgeNode(activeNode.value.rawId)
    graphNodes.value = graphNodes.value.filter((node) => node.id !== activeNode.value?.id)
    graphEdges.value = graphEdges.value.filter((edge) => edge.source !== activeNode.value?.id && edge.target !== activeNode.value?.id)
    selectedNodeId.value = ''
    detailVisible.value = false
    saveCourseGraph()
    nextTick(renderGraph)
    showTeacherToast?.('知识点已删除')
  } catch {
    showTeacherToast?.('删除知识点失败，请重试')
  }
}
const openEditDialog = () => {
  if (!activeNode.value) return
  editForm.value = {
    id: activeNode.value.rawId,
    name: activeNode.value.name,
    code: activeNode.value.code,
    chapter: activeNode.value.chapter,
    difficulty: activeNode.value.difficulty,
    description: activeNode.value.description,
  }
  editDialogVisible.value = true
}
const saveEditNode = async () => {
  const name = editForm.value.name.trim()
  if (!name) {
    showTeacherToast?.('请输入知识点名称')
    return
  }
  try {
    await updateKnowledgeNode(editForm.value.id, {
      nodeName: name,
      nodeCode: editForm.value.code.trim() || undefined,
      description: editForm.value.description.trim() || undefined,
      difficulty: editForm.value.difficulty,
    })
    const nodeIndex = graphNodes.value.findIndex((node) => node.rawId === editForm.value.id)
    if (nodeIndex !== -1) {
      graphNodes.value[nodeIndex].name = name
      graphNodes.value[nodeIndex].code = editForm.value.code.trim() || `KN-${editForm.value.id}`
      graphNodes.value[nodeIndex].description = editForm.value.description.trim() || '暂未补充知识点简介。'
      graphNodes.value[nodeIndex].difficulty = editForm.value.difficulty
      graphNodes.value[nodeIndex].chapter = editForm.value.chapter
    }
    editDialogVisible.value = false
    detailVisible.value = false
    saveCourseGraph()
    nextTick(renderGraph)
    showTeacherToast?.('知识点已更新')
  } catch {
    showTeacherToast?.('更新知识点失败，请重试')
  }
}
const handleResize = () => chart?.resize()

watch(selectedChapter, () => nextTick(renderGraph))
onMounted(async () => {
  await loadTeacherCourses()
  const queryCourse = Array.isArray(route.query.course) ? route.query.course[0] : route.query.course
  if (queryCourse && courseIdMap.value[queryCourse]) {
    selectedCourse.value = queryCourse
  } else if (teacherCourses.value.length > 0) {
    selectedCourse.value = teacherCourses.value[0].courseName
  }
  await loadGraph()
  const queryNode = Array.isArray(route.query.node) ? route.query.node[0] : route.query.node
  const target = queryNode ? graphNodes.value.find((node) => node.name === queryNode) : undefined
  if (target) {
    selectedNodeId.value = target.id
    detailTab.value = 'relations'
    detailVisible.value = true
    nextTick(renderGraph)
  } else if (queryNode) {
    keyword.value = queryNode
    appliedKeyword.value = queryNode
    nextTick(renderGraph)
  }
  window.addEventListener('resize', handleResize)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div class="knowledge-page">
    <header class="page-heading">
      <div>
        <h1>知识图谱</h1>
        <p>构建课程知识脉络，悬停节点即可查看知识点及其关联学习内容</p>
      </div>
    </header>

    <section class="filter-panel">
      <el-form class="filter-form" label-position="top">
        <el-form-item label="课程">
          <el-select v-model="selectedCourse" placeholder="请先选择课程" @change="changeCourse" :disabled="courseOptions.length === 0">
            <el-option v-for="course in courseOptions" :key="course.value" :label="course.label" :value="course.label">
              <div class="course-option"><span>{{ course.label }}</span><em>{{ isCourseReady(course.label) ? '已生成' : '未生成' }}</em></div>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="章节范围">
          <el-select v-model="selectedChapter">
            <el-option v-for="chapter in chapterOptions" :key="chapter" :label="chapter" :value="chapter" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点">
          <el-input v-model="keyword" :prefix-icon="Search" clearable placeholder="搜索知识点名称 / 编码" @keyup.enter="applyFilters" />
        </el-form-item>
        <div class="filter-actions">
          <el-button type="primary" :icon="Search" @click="applyFilters">搜索</el-button>
          <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
        </div>
      </el-form>
    </section>

    <section class="graph-panel" v-if="selectedCourse">
      <header class="graph-toolbar">
        <div class="graph-title">
          <div class="graph-mark" aria-hidden="true"><span></span><span></span><span></span></div>
          <div>
            <h2>{{ selectedCourse }}</h2>
            <p>拖拽节点调整位置，滚轮缩放画布，悬停查看完整信息</p>
          </div>
        </div>
        <div class="graph-stats">
          <span><b>{{ graphStats.nodes }}</b> 知识点</span>
          <span><b>{{ graphStats.edges }}</b> 关系</span>
          <span><b>{{ graphStats.resources }}</b> 资源</span>
          <span><b>{{ graphStats.questions }}</b> 题目</span>
        </div>
        <div class="graph-create-actions">
          <el-button :icon="MagicStick" :loading="aiGenerating" @click="handleAiGenerate">AI 生成图谱</el-button>
          <el-button type="primary" :icon="Plus" @click="openNodeDialog">新增知识点</el-button>
        </div>
        <div v-if="courseGraphReady" class="canvas-actions">
          <button type="button" title="缩小" @click="changeZoom(-0.15)">−</button>
          <button type="button" class="fit-button" @click="fitGraph">适应画布</button>
          <button type="button" title="放大" @click="changeZoom(0.15)">＋</button>
        </div>
      </header>

      <div v-loading="loading" class="graph-canvas-wrap">
        <div v-show="filteredNodes.length" ref="chartRef" class="graph-canvas"></div>
        <div v-if="!loading && !courseGraphReady" class="empty-state graph-create-empty">
          <div class="empty-graph-icon" aria-hidden="true"><span></span><span></span><span></span></div>
          <strong>知识图谱待创建</strong>
          <span>当前课程尚未生成知识图谱，可由 AI 自动生成草稿，或手动新增第一个知识点。</span>
          <div>
            <el-button :icon="MagicStick" :loading="aiGenerating" @click="handleAiGenerate">AI 生成图谱</el-button>
            <el-button type="primary" :icon="Plus" @click="openNodeDialog">手动创建</el-button>
          </div>
        </div>
        <div v-else-if="!loading && !filteredNodes.length" class="empty-state">
          <strong>没有匹配的知识点</strong>
          <span>请调整章节或搜索关键词后重试</span>
          <el-button type="primary" plain @click="resetFilters">清除筛选</el-button>
        </div>
        <div v-if="courseGraphReady" class="hover-hint"><i></i>悬停看摘要，点击查看具体内容</div>
      </div>
    </section>

    <section v-else class="graph-panel-empty">
      <div class="empty-state">
        <strong>请先选择课程</strong>
        <span>在上方下拉框中选择一门课程，即可查看或创建知识图谱</span>
      </div>
    </section>

    <el-dialog v-model="nodeDialogVisible" :title="courseGraphReady ? '新增知识点' : '创建第一个知识点'" width="620px" class="node-form-dialog">
      <el-form label-position="top" class="node-form">
        <div class="node-form-grid">
          <el-form-item label="知识点名称" required><el-input v-model="nodeForm.name" placeholder="例如：线性表" /></el-form-item>
          <el-form-item label="知识点编码"><el-input v-model="nodeForm.code" placeholder="留空则自动生成" /></el-form-item>
          <el-form-item label="所属章节"><el-input v-model="nodeForm.chapter" placeholder="例如：第1章" /></el-form-item>
          <el-form-item label="难度">
            <el-select v-model="nodeForm.difficulty">
              <el-option v-for="item in ['入门', '基础', '进阶', '综合']" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item v-if="courseGraphReady" label="上级知识点">
          <el-select v-model="nodeForm.parentId" clearable placeholder="不选择则创建独立节点">
            <el-option v-for="node in graphNodes" :key="node.id" :label="node.name" :value="node.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点简介"><el-input v-model="nodeForm.description" type="textarea" :rows="3" placeholder="简要说明学习目标和核心内容" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="nodeDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveManualNode">确认创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="detailVisible" width="760px" class="node-detail-dialog" destroy-on-close>
      <template #header>
        <div v-if="activeNode" class="node-dialog-head">
          <div class="node-dialog-mark">{{ activeNode.name.slice(0, 1) }}</div>
          <div>
            <h2>{{ activeNode.name }}</h2>
            <p>{{ activeNode.code }} · {{ activeNode.chapter }}</p>
          </div>
          <span>{{ activeNode.difficulty }}</span>
        </div>
      </template>
      <template #footer>
        <el-button type="primary" plain @click="openEditDialog">编辑知识点</el-button>
        <el-button type="danger" plain @click="confirmDanger(
          `确认删除知识点“${activeNode?.name ?? '当前知识点'}”吗？相关关系也将受到影响。`,
          handleDeleteNode,
          '删除知识点',
        )">删除知识点</el-button>
      </template>

      <template v-if="activeNode">
        <p class="node-description">{{ activeNode.description }}</p>
        <el-tabs v-model="detailTab" class="node-detail-tabs">
          <el-tab-pane name="relations">
            <template #label>知识关系 <em>{{ relatedKnowledge.length }}</em></template>
            <div v-if="relatedKnowledge.length" class="relation-detail-list">
              <button v-for="item in relatedKnowledge" :key="item.id + item.relation" type="button" @click="selectRelatedNode(item.id)">
                <span class="relation-dot"></span>
                <strong>{{ item.name }}</strong>
                <em>{{ item.relation }}</em>
                <i>查看节点 →</i>
              </button>
            </div>
            <div v-else class="detail-empty">暂无其他关联知识点</div>
          </el-tab-pane>

          <el-tab-pane name="resources">
            <template #label>关联资源 <em>{{ activeNode.resourceCount }}</em></template>
            <div class="detail-item-list">
              <article v-for="item in detailResources" :key="item.title">
                <span class="item-icon resource-icon">资</span>
                <div><strong>{{ item.title }}</strong><p>{{ item.meta }}</p></div>
              </article>
              <div v-if="!detailResources.length" class="detail-empty">暂无关联资源</div>
            </div>
            <button v-if="activeNode.resourceCount" class="view-all-link" type="button" @click="openModule('/teacher/resources')">
              前往教学资源查看全部 {{ activeNode.resourceCount }} 项
            </button>
          </el-tab-pane>

          <el-tab-pane name="questions">
            <template #label>关联题目 <em>{{ activeNode.questionCount }}</em></template>
            <div class="detail-item-list">
              <article v-for="item in detailQuestions" :key="item.title">
                <span class="item-icon question-icon">题</span>
                <div><strong>{{ item.title }}</strong><p>{{ item.meta }}</p></div>
              </article>
              <div v-if="!detailQuestions.length" class="detail-empty">暂无关联题目</div>
            </div>
            <button v-if="activeNode.questionCount" class="view-all-link" type="button" @click="openModule('/teacher/exams')">
              前往题库查看全部 {{ activeNode.questionCount }} 题
            </button>
          </el-tab-pane>

          <el-tab-pane name="tasks">
            <template #label>学习任务 <em>{{ activeNode.taskCount }}</em></template>
            <div class="detail-item-list">
              <article v-for="item in detailTasks" :key="item.title">
                <span class="item-icon task-icon">任</span>
                <div><strong>{{ item.title }}</strong><p>{{ item.meta }}</p></div>
              </article>
              <div v-if="!detailTasks.length" class="detail-empty">暂无关联学习任务</div>
            </div>
            <button v-if="activeNode.taskCount" class="view-all-link" type="button" @click="openModule('/teacher/tasks')">
              前往任务中心查看全部 {{ activeNode.taskCount }} 项
            </button>
          </el-tab-pane>
        </el-tabs>
      </template>
    </el-dialog>

    <el-dialog v-model="editDialogVisible" title="编辑知识点" width="620px" class="node-form-dialog">
      <el-form label-position="top" class="node-form">
        <div class="node-form-grid">
          <el-form-item label="知识点名称" required><el-input v-model="editForm.name" placeholder="例如：线性表" /></el-form-item>
          <el-form-item label="知识点编码"><el-input v-model="editForm.code" placeholder="留空则自动生成" /></el-form-item>
          <el-form-item label="所属章节"><el-input v-model="editForm.chapter" placeholder="例如：第1章" /></el-form-item>
          <el-form-item label="难度">
            <el-select v-model="editForm.difficulty">
              <el-option v-for="item in ['入门', '基础', '进阶', '综合']" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="知识点简介"><el-input v-model="editForm.description" type="textarea" :rows="3" placeholder="简要说明学习目标和核心内容" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveEditNode">保存修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.knowledge-page {
  min-height: calc(100vh - 56px);
  padding: 28px 32px 36px;
  background: #eef3f9;
  box-sizing: border-box;
}

.page-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
  margin-bottom: 20px;
}

.page-heading h1 {
  margin: 0 0 7px;
  color: #14213d;
  font-size: 26px;
  font-weight: 800;
}

.page-heading p {
  margin: 0;
  color: #64748b;
  font-size: 14px;
}

.filter-actions {
  display: flex;
  gap: 12px;
}

.filter-actions :deep(.el-button) {
  height: 42px;
  border-radius: 5px;
  font-weight: 700;
}

.filter-actions :deep(.el-button--primary),
.graph-create-actions :deep(.el-button--primary),
.graph-create-empty :deep(.el-button--primary),
.node-form-dialog :deep(.el-button--primary) {
  --el-button-bg-color: #2fb8aa;
  --el-button-border-color: #2fb8aa;
  --el-button-hover-bg-color: #26a79a;
  --el-button-hover-border-color: #26a79a;
}

.filter-panel,
.graph-panel {
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 10px 28px rgba(36, 58, 95, 0.06);
}

.graph-panel-empty {
  border: 1px solid #e6edf5;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 10px 28px rgba(36, 58, 95, 0.06);
  padding: 80px 20px;
  text-align: center;
}

.graph-panel-empty .empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.graph-panel-empty .empty-state strong {
  font-size: 18px;
  color: #14213d;
}

.graph-panel-empty .empty-state span {
  font-size: 14px;
  color: #86909c;
}

.filter-panel {
  margin-bottom: 20px;
  padding: 20px 22px;
}

.filter-form {
  display: grid;
  grid-template-columns: minmax(260px, 1fr) minmax(220px, .8fr) minmax(300px, 1.2fr) auto;
  align-items: end;
  gap: 18px 22px;
}

.filter-form :deep(.el-form-item) {
  margin: 0;
}

.filter-form :deep(.el-form-item__label) {
  color: #14213d;
  font-size: 13px;
  font-weight: 700;
}

.filter-form :deep(.el-input__wrapper),
.filter-form :deep(.el-select__wrapper) {
  min-height: 42px;
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.filter-actions :deep(.el-button) {
  min-width: 82px;
}

.course-option {
  width: 100%;
  display: flex;
  justify-content: space-between;
  gap: 18px;
}

.course-option em {
  color: #94a3b8;
  font-size: 12px;
  font-style: normal;
}

.graph-panel {
  overflow: hidden;
}

.graph-toolbar {
  min-height: 78px;
  display: grid;
  grid-template-columns: minmax(240px, 1fr) auto auto auto;
  align-items: center;
  gap: 24px;
  padding: 14px 20px;
  border-bottom: 1px solid #eaf0f6;
}

.graph-title {
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 12px;
}

.graph-mark {
  position: relative;
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border-radius: 8px;
  background: #eaf7f5;
}

.graph-mark::before,
.graph-mark::after {
  content: "";
  position: absolute;
  height: 1px;
  background: #2fb8aa;
  transform-origin: left center;
}

.graph-mark::before {
  width: 19px;
  left: 11px;
  top: 17px;
  transform: rotate(-30deg);
}

.graph-mark::after {
  width: 17px;
  left: 12px;
  top: 20px;
  transform: rotate(35deg);
}

.graph-mark span {
  position: absolute;
  z-index: 1;
  width: 8px;
  height: 8px;
  border: 2px solid #ffffff;
  border-radius: 50%;
  background: #2fb8aa;
}

.graph-mark span:nth-child(1) { left: 6px; top: 17px; }
.graph-mark span:nth-child(2) { right: 6px; top: 7px; }
.graph-mark span:nth-child(3) { right: 5px; bottom: 6px; }

.graph-title h2 {
  overflow: hidden;
  margin: 0 0 4px;
  color: #14213d;
  font-size: 17px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.graph-title p {
  margin: 0;
  color: #64748b;
  font-size: 12px;
}

.graph-stats {
  display: flex;
  align-items: center;
  gap: 18px;
}

.graph-stats span {
  color: #64748b;
  font-size: 12px;
  white-space: nowrap;
}

.graph-stats b {
  margin-right: 3px;
  color: #14213d;
  font-size: 16px;
}

.graph-create-actions {
  display: flex;
  align-items: center;
  gap: 9px;
}

.graph-create-actions :deep(.el-button) {
  height: 36px;
  margin: 0;
  border-radius: 5px;
  font-weight: 700;
}

.canvas-actions {
  display: flex;
  align-items: center;
  padding: 3px;
  border: 1px solid #dce5ef;
  border-radius: 6px;
  background: #f8fafc;
}

.canvas-actions button {
  min-width: 32px;
  height: 30px;
  padding: 0 9px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: #475569;
  cursor: pointer;
  font-size: 18px;
}

.canvas-actions button:hover {
  background: #ffffff;
  color: #147c73;
  box-shadow: 0 2px 7px rgba(36, 58, 95, 0.08);
}

.canvas-actions .fit-button {
  min-width: 76px;
  border-right: 1px solid #e2e8f0;
  border-left: 1px solid #e2e8f0;
  border-radius: 0;
  font-size: 12px;
  font-weight: 700;
}

.graph-canvas-wrap {
  position: relative;
  height: calc(100vh - 306px);
  min-height: 560px;
  background:
    radial-gradient(circle at 1px 1px, rgba(148, 163, 184, .18) 1px, transparent 0) 0 0 / 24px 24px,
    linear-gradient(180deg, #fbfdff 0%, #f7fafc 100%);
}

.graph-canvas {
  width: 100%;
  height: 100%;
}

.hover-hint {
  position: absolute;
  right: 18px;
  bottom: 16px;
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 10px;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  background: rgba(255, 255, 255, .92);
  color: #64748b;
  font-size: 11px;
  pointer-events: none;
}

.hover-hint i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2fb8aa;
  box-shadow: 0 0 0 4px rgba(47, 184, 170, .12);
}

.empty-state {
  position: absolute;
  inset: 0;
  z-index: 2;
  display: grid;
  place-items: center;
  align-content: center;
  gap: 10px;
  background: #fbfdff;
  text-align: center;
}

.empty-state strong {
  color: #14213d;
  font-size: 17px;
}

.empty-state span {
  color: #64748b;
  font-size: 13px;
}

.graph-create-empty {
  gap: 12px;
}

.graph-create-empty > span {
  max-width: 540px;
  line-height: 1.6;
}

.graph-create-empty > div:last-child {
  display: flex;
  gap: 10px;
  margin-top: 4px;
}

.graph-create-empty :deep(.el-button) {
  height: 38px;
  border-radius: 5px;
  font-weight: 700;
}

.empty-graph-icon {
  position: relative;
  width: 58px;
  height: 58px;
  margin-bottom: 3px;
  border-radius: 12px;
  background: #eaf7f5;
}

.empty-graph-icon::before,
.empty-graph-icon::after {
  content: "";
  position: absolute;
  width: 26px;
  height: 1px;
  left: 16px;
  top: 28px;
  background: #68cbbf;
  transform-origin: left center;
}

.empty-graph-icon::before { transform: rotate(-32deg); }
.empty-graph-icon::after { transform: rotate(34deg); }

.empty-graph-icon span {
  position: absolute;
  z-index: 1;
  width: 10px;
  height: 10px;
  border: 3px solid #ffffff;
  border-radius: 50%;
  background: #2fb8aa;
}

.empty-graph-icon span:nth-child(1) { left: 8px; top: 24px; }
.empty-graph-icon span:nth-child(2) { right: 8px; top: 9px; }
.empty-graph-icon span:nth-child(3) { right: 7px; bottom: 8px; }

.node-form-dialog :deep(.el-dialog) {
  border-radius: 9px;
}

.node-form-dialog :deep(.el-dialog__body) {
  padding: 18px 24px 6px;
}

.node-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.node-form :deep(.el-form-item__label) {
  color: #14213d;
  font-size: 13px;
  font-weight: 700;
}

.node-form :deep(.el-input__wrapper),
.node-form :deep(.el-select__wrapper),
.node-form :deep(.el-textarea__inner) {
  border-radius: 5px;
  box-shadow: 0 0 0 1px #dce4f0 inset;
}

.node-detail-dialog :deep(.el-dialog) {
  border-radius: 10px;
  overflow: hidden;
}

.node-detail-dialog :deep(.el-dialog__header) {
  margin: 0;
  padding: 20px 24px 16px;
  border-bottom: 1px solid #edf2f7;
}

.node-detail-dialog :deep(.el-dialog__body) {
  padding: 18px 24px 24px;
}

.node-dialog-head {
  display: grid;
  grid-template-columns: 46px minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
  padding-right: 32px;
}

.node-dialog-mark {
  width: 46px;
  height: 46px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  background: #dff7f4;
  color: #147c73;
  font-size: 18px;
  font-weight: 800;
}

.node-dialog-head h2 {
  margin: 0 0 4px;
  color: #14213d;
  font-size: 19px;
}

.node-dialog-head p {
  margin: 0;
  color: #64748b;
  font-size: 12px;
}

.node-dialog-head > span {
  padding: 4px 9px;
  border-radius: 5px;
  background: #eaf7f5;
  color: #147c73;
  font-size: 12px;
  font-weight: 700;
}

.node-description {
  margin: 0 0 16px;
  padding: 12px 14px;
  border-radius: 7px;
  background: #f7fafc;
  color: #475569;
  font-size: 13px;
  line-height: 1.7;
}

.node-detail-tabs :deep(.el-tabs__header) {
  margin-bottom: 16px;
}

.node-detail-tabs :deep(.el-tabs__item) {
  height: 42px;
  color: #64748b;
  font-size: 13px;
  font-weight: 700;
}

.node-detail-tabs :deep(.el-tabs__item.is-active),
.node-detail-tabs :deep(.el-tabs__item:hover) {
  color: #2b9f94;
}

.node-detail-tabs :deep(.el-tabs__active-bar) {
  background: #2fb8aa;
}

.node-detail-tabs :deep(.el-tabs__item em) {
  min-width: 20px;
  height: 20px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-left: 5px;
  padding: 0 5px;
  border-radius: 10px;
  background: #eef3f8;
  color: #64748b;
  font-size: 11px;
  font-style: normal;
}

.relation-detail-list,
.detail-item-list {
  display: grid;
  gap: 9px;
}

.relation-detail-list button,
.detail-item-list article {
  min-height: 58px;
  display: grid;
  align-items: center;
  gap: 11px;
  padding: 10px 12px;
  border: 1px solid #e6edf5;
  border-radius: 7px;
  background: #fbfdff;
}

.relation-detail-list button {
  grid-template-columns: 10px minmax(0, 1fr) auto auto;
  color: inherit;
  cursor: pointer;
  font: inherit;
  text-align: left;
  transition: border-color .18s ease, background .18s ease;
}

.relation-detail-list button:hover {
  border-color: #9de0d8;
  background: #f0fbf9;
}

.relation-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #2fb8aa;
}

.relation-detail-list strong,
.detail-item-list strong {
  overflow: hidden;
  color: #14213d;
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.relation-detail-list em {
  padding: 3px 7px;
  border-radius: 5px;
  background: #eef5ff;
  color: #3b6edc;
  font-size: 11px;
  font-style: normal;
  font-weight: 700;
}

.relation-detail-list i {
  color: #2b9f94;
  font-size: 11px;
  font-style: normal;
  font-weight: 700;
}

.detail-item-list article {
  grid-template-columns: 38px minmax(0, 1fr);
}

.detail-item-list p {
  margin: 5px 0 0;
  color: #64748b;
  font-size: 11px;
}

.item-icon {
  width: 36px;
  height: 36px;
  display: grid;
  place-items: center;
  border-radius: 7px;
  font-size: 13px;
  font-weight: 800;
}

.resource-icon { background: #eaf7f5; color: #147c73; }
.question-icon { background: #eef5ff; color: #2563eb; }
.task-icon { background: #fff7e8; color: #c27803; }

.view-all-link {
  width: 100%;
  height: 38px;
  margin-top: 12px;
  border: 1px solid #bdeee8;
  border-radius: 6px;
  background: #f0fbf9;
  color: #147c73;
  cursor: pointer;
  font-size: 12px;
  font-weight: 700;
}

.view-all-link:hover {
  border-color: #2fb8aa;
  background: #e4f8f5;
}

.detail-empty {
  min-height: 90px;
  display: grid;
  place-items: center;
  color: #94a3b8;
  font-size: 13px;
}

@media (max-width: 1280px) {
  .filter-form {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .filter-actions {
    justify-content: flex-end;
  }

  .graph-toolbar {
    grid-template-columns: minmax(280px, 1fr) auto;
  }

  .graph-stats {
    grid-column: 1;
    grid-row: 2;
    padding-left: 52px;
  }

  .graph-create-actions {
    grid-column: 2;
    grid-row: 1;
  }

  .canvas-actions {
    grid-column: 2;
    grid-row: 2;
    justify-self: end;
  }
}

@media (max-width: 800px) {
  .knowledge-page {
    padding: 18px;
  }

  .page-heading {
    align-items: stretch;
    flex-direction: column;
  }

  .graph-create-actions,
  .graph-create-actions :deep(.el-button),
  .filter-actions,
  .filter-actions :deep(.el-button) {
    width: 100%;
  }

  .filter-form,
  .graph-toolbar {
    grid-template-columns: 1fr;
  }

  .graph-stats {
    grid-column: auto;
    grid-row: auto;
    flex-wrap: wrap;
    padding-left: 0;
  }

  .canvas-actions {
    grid-column: auto;
    grid-row: auto;
    justify-self: start;
  }

  .graph-create-actions {
    grid-column: auto;
    grid-row: auto;
  }

  .node-form-grid {
    grid-template-columns: 1fr;
  }

  .graph-canvas-wrap {
    height: 620px;
    min-height: 620px;
  }
}
</style>
