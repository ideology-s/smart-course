<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { ArrowRight, FullScreen, Minus, Plus, RefreshLeft, ScaleToOriginal } from '@element-plus/icons-vue'
import type { KnowledgeNodeRecord as Node, KnowledgeEdgeRecord as Edge } from '../../../api/knowledge'
import { useCourseKnowledge } from '../../../stores/knowledgeHub'
import { nodeLayout, nodeWidth, nodeHeight, relationNames, statusNames, type ChapterGroup, type Relation } from './graph'

type Shading = Record<number,{ label:string; hint:string; color:string; ink:string }>
const props = defineProps<{
  groups: ChapterGroup[]
  nodes: Node[]
  edges: Edge[]
  courseName: string
  selected?: Node
  chapter?: string
  expanded: boolean
  relations: Relation[]
  shading?: Shading
  chapterShading?: Shading
}>()
function tone(item?:Shading[number]) {
  return item ? { backgroundColor:item.color, color:item.ink, borderColor:item.color } : {}
}
const emit = defineEmits<{
  chapter: [id?: number]
  select: [node?: Node]
  toggle: [type: Relation]
  reset: []
  expand: []
}>()
const surface = ref<HTMLElement>()
const overview = computed(() => !props.selected && !props.chapter)
const box = { width: 246, height: 62, row: 80, gap: 70, root: 232 }
const treeWidth = box.width * 2 + box.gap * 2 + box.root
const treeRows = computed(() => Math.ceil(props.groups.length / 2))
const treeHeight = computed(() => Math.max(1, treeRows.value) * box.row - (box.row - box.height))
const chapterPoints = computed(() => props.groups.map(({ chapter, count }, i) => {
  const left = i < treeRows.value
  const x = left ? 0 : treeWidth - box.width
  const y = (left ? i : i - props.groups.length / 2) * box.row
  const start = box.width + (left ? box.gap : box.gap + box.root)
  const mid = start + (left ? -1 : 1) * box.gap / 2
  const end = left ? box.width : x
  const targetY = y + box.height / 2
  const path = `M${start} ${treeHeight.value / 2} C${mid} ${treeHeight.value / 2} ${mid} ${targetY} ${end} ${targetY}`
  return { id: chapter.id, title: chapter.title, name: chapter.title.replace(/^第\s*\d+\s*章\s*/, '') || chapter.title, count, x, y, path }
}))

const drawnEdges = computed(() => props.edges.filter(e => props.relations.includes(e.relationType as Relation)))
const { byId } = useCourseKnowledge()
const graph = computed(() => overview.value ? null
  : nodeLayout(props.nodes, props.selected ? drawnEdges.value : props.edges, props.selected))
const paths = computed(() => graph.value?.paths.filter(({ edge }) => props.relations.includes(edge.relationType as Relation)))
const chapterLinks = computed(() => {
  const ids = new Set(props.nodes.map(n => n.id))
  const links = new Map<number, Set<number>>()
  if (props.selected || overview.value) return links
  for (const e of drawnEdges.value) {
    if (ids.has(e.sourceNodeId) === ids.has(e.targetNodeId)) continue
    const [id, other] = ids.has(e.sourceNodeId) ? [e.sourceNodeId, e.targetNodeId] : [e.targetNodeId, e.sourceNodeId]
    if (byId.value.get(id)?.catalogNodeId === byId.value.get(other)?.catalogNodeId) continue
    if (!links.has(id)) links.set(id, new Set())
    links.get(id)!.add(other)
  }
  return links
})
const width = computed(() => graph.value?.width ?? treeWidth)
const height = computed(() => graph.value?.height ?? treeHeight.value)
const scale = ref(1)
const tx = ref(0)
const ty = ref(0)
const hovered = ref<number>()
const transform = computed(() => `translate(${tx.value}px, ${ty.value}px) scale(${scale.value})`)
const transformPoint = (x: number, y: number) => ({ left: x + 'px', top: y + 'px' })
function fit(initial = false) {
  const el = surface.value
  if (!el?.clientWidth || !el.clientHeight) return
  const max = Math.min((el.clientWidth - 84) / width.value, (el.clientHeight - 46) / height.value, 1.24)
  scale.value = Math.max(initial ? .82 : .05, Math.min(initial && !overview.value ? 1.1 : 1.24, max))
  const focus = graph.value?.points.find(p => p.node.id === props.selected?.id)
  const x = initial && focus && max < .82 ? focus.x + nodeWidth / 2 : width.value / 2
  tx.value = el.clientWidth / 2 - x * scale.value
  ty.value = (el.clientHeight - height.value * scale.value) / 2
}
function zoom(factor: number, event?: WheelEvent) {
  const rect = surface.value!.getBoundingClientRect()
  const x = event ? event.clientX - rect.left : rect.width / 2
  const y = event ? event.clientY - rect.top : rect.height / 2
  const next = Math.max(.05, Math.min(2.6, scale.value * factor))
  tx.value = x - (x - tx.value) * next / scale.value
  ty.value = y - (y - ty.value) * next / scale.value
  scale.value = next
}
let drag: { x: number; y: number; pointer: number; left: number; top: number } | undefined
const panning = ref(false)
function start(event: PointerEvent) {
  if (event.button !== 0 || !event.isPrimary) return
  drag = { x: event.clientX, y: event.clientY, pointer: event.pointerId, left: tx.value, top: ty.value }
}
function move(event: PointerEvent) {
  if (!drag || drag.pointer !== event.pointerId) return
  if (!event.buttons) { stop(); return }
  const dx = event.clientX - drag.x
  const dy = event.clientY - drag.y
  if (!panning.value && Math.hypot(dx, dy) <= 4) return
  if (!panning.value) surface.value?.setPointerCapture(event.pointerId)
  panning.value = true
  tx.value = drag.left + dx
  ty.value = drag.top + dy
}
function stop() {
  drag = undefined
  panning.value = false
}
function clear(event: PointerEvent) {
  if (drag && !panning.value && !(event.target as Element).closest('button')) emit('select')
  stop()
}
let observer: ResizeObserver
onMounted(() => {
  observer = new ResizeObserver(() => fit(true))
  observer.observe(surface.value!)
  window.addEventListener('pointerup', stop)
})
onBeforeUnmount(() => {
  observer.disconnect()
  window.removeEventListener('pointerup', stop)
})
watch([graph, chapterPoints], () => { hovered.value = undefined; fit(true) }, { flush: 'post' })
</script>

<template>
  <div class="graph-stage">
    <div class="scene-bar">
      <nav v-if="!overview" aria-label="当前图谱">
        <button @click="emit('chapter')">总览</button>
        <template v-if="chapter">
          <el-icon><ArrowRight /></el-icon>
          <button v-if="selected" :title="chapter" @click="emit('select')">{{ chapter }}</button>
          <strong v-else :title="chapter">{{ chapter }}</strong>
        </template>
        <template v-if="selected"><el-icon><ArrowRight /></el-icon><strong>邻接关系</strong></template>
      </nav>
      <strong v-else>课程总览</strong>
      <div v-if="!overview" class="legend">
        <button v-for="(name, type) in relationNames" :key="type" :aria-pressed="relations.includes(type)"
          :data-relation="type" @click="emit('toggle', type)"><i />{{ name }}</button>
      </div>
    </div>
    <div ref="surface" class="graph-canvas" :class="{ panning }" role="group" aria-label="课程知识图谱" title="拖动画布，滚轮缩放"
      @wheel.prevent="zoom(Math.exp(-Math.sign($event.deltaY) * .12), $event)"
      @pointerdown="start" @pointermove="move" @pointerup="clear" @pointercancel="stop">
      <div class="plane" :style="{ transform }">
        <svg :width="width" :height="height" aria-hidden="true" fill="none">
          <defs>
            <marker id="knowledge-arrow" markerWidth="8" markerHeight="8" refX="7.5" refY="4"
              markerUnits="userSpaceOnUse" orient="auto">
              <path d="M0 0L8 4L0 8Z" fill="#088373" />
            </marker>
          </defs>
          <template v-if="overview">
            <path v-for="point in chapterPoints" :key="point.id" :d="point.path" stroke-width="1.7"
              :stroke="hovered === point.id ? '#087f72' : '#9fc7bf'" />
          </template>
          <template v-else>
            <path v-for="{ edge, path } in paths" :key="edge.id" :d="path" :class="edge.relationType"
              :opacity="hovered && edge.sourceNodeId !== hovered && edge.targetNodeId !== hovered ? .18 : 1"
              :marker-end="edge.relationType === 'PREREQUISITE' ? 'url(#knowledge-arrow)' : undefined" />
          </template>
        </svg>
        <template v-if="overview">
          <div class="course-root" :style="{ ...transformPoint(box.width + box.gap, treeHeight / 2), width: box.root + 'px' }">
            <strong>{{ courseName }}</strong>
            <span>{{ groups.length }} 章 · {{ nodes.length }} 个知识点</span>
          </div>
          <button v-for="(point, i) in chapterPoints" :key="point.id" class="chapter" :class="{ shaded:chapterShading }"
            :title="chapterShading?.[point.id]?.hint ?? point.title"
            :style="{ ...transformPoint(point.x, point.y), width: box.width + 'px', height: box.height + 'px', ...tone(chapterShading?.[point.id]) }"
            :aria-label="point.title" :data-graph-chapter="point.id" @click="emit('chapter', point.id)"
            @mouseenter="hovered = point.id" @mouseleave="hovered = undefined">
            <span class="ordinal">{{ String(i + 1).padStart(2, '0') }}</span>
            <span class="label"><strong>{{ point.name }}</strong><small>{{ chapterShading?.[point.id]?.label ?? point.count + ' 个知识点' }}</small></span>
            <el-icon><ArrowRight /></el-icon>
          </button>
        </template>
        <template v-else>
          <button v-for="{ node, x, y } in graph?.points" :key="node.id" :data-node-id="node.id"
            class="graph-node" :class="{ current: selected?.id === node.id, secondary: node.status !== 'CONFIRMED', shaded:shading }"
            :title="shading?.[node.id]?.hint ?? [node.nodeName, node.nodeCode, node.difficulty, node.description].filter(Boolean).join(' · ')"
            :style="{ ...transformPoint(x, y), width: nodeWidth + 'px', height: nodeHeight + 'px', ...tone(shading?.[node.id]) }"
            @click="emit('select', selected?.id === node.id ? undefined : node)"
            @mouseenter="hovered = node.id" @mouseleave="hovered = undefined">
            <strong>{{ node.nodeName }}</strong>
            <small v-if="shading?.[node.id]">{{ shading[node.id]?.label }}</small>
            <small v-else><span>{{ node.nodeCode }}</span>
              <span v-if="node.status !== 'CONFIRMED'">{{ statusNames[node.status] }}</span>
              <span v-else-if="chapterLinks.has(node.id)" title="点击查看跨章节关联">跨章 {{ chapterLinks.get(node.id)?.size }}</span>
              <span v-else>{{ node.difficulty }}</span>
            </small>
          </button>
        </template>
      </div>
    </div>
    <div class="scene-bar bottom">
      <div class="zoom">
        <button title="缩小" aria-label="缩小" @click="zoom(.85)"><el-icon><Minus /></el-icon></button>
        <output>{{ Math.round(scale * 100) }}%</output>
        <button title="放大" aria-label="放大" @click="zoom(1 / .85)"><el-icon><Plus /></el-icon></button>
        <button title="适应画布" @click="fit()"><el-icon><ScaleToOriginal /></el-icon>适应画布</button>
        <button title="恢复初始视图" @click="emit('reset'); fit(true)"><el-icon><RefreshLeft /></el-icon>复位</button>
        <button :title="expanded ? '退出全屏' : '扩大查看'" @click="emit('expand')">
          <el-icon><FullScreen /></el-icon>{{ expanded ? '退出全屏' : '全屏' }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.graph-stage { display: grid; grid-template-rows: auto minmax(0, 1fr) auto; height: 100%; container-type: inline-size }
.graph-canvas { position: relative; overflow: hidden; touch-action: none; cursor: grab; user-select: none;
  background-color: #f8fbfb; background-image: radial-gradient(#dce7e7 .85px, transparent 1px); background-size: 20px 20px }
.plane, .plane svg, .plane button, .course-root { position: absolute; top: 0; left: 0 }
.plane { transform-origin: 0 0 }
.plane svg { overflow: visible; pointer-events: none }
.panning, .panning button { cursor: grabbing }
.CONTAINS { stroke: #9cabb4; stroke-width: 1.6 }
.PREREQUISITE { stroke: #088373; stroke-width: 1.8 }
.RELATED { stroke: #777fa8; stroke-width: 1.6; stroke-dasharray: 5 4 }
button { color: inherit; border: 0; padding: 0; background: transparent }
.plane button, .course-root { border-radius: 9px; text-align: left; overflow: hidden }
.plane button { background: white; border: 1.4px solid #b8d1cf; transition: border-color .15s, background-color .15s }
.plane button:hover, .plane button:focus-visible { background: #edf9f6; border-color: var(--el-color-primary) }
.course-root, .plane button.current { color: white; background: #08796e; border-color: #08796e }
.course-root { transform: translateY(-50%); padding: 18px 12px; font-size: 16px; line-height: 1.5; text-align: center }
.course-root span { display: block; margin-top: 5px; font-size: 13px; color: #e2f8f4 }
.chapter { display: flex; align-items: center; padding: 0 10px 0 14px; gap: 11px }
.chapter .ordinal { font-size: 20px; font-weight: 600; color: #08776c }
.chapter .label { flex: 1; min-width: 0 }
.chapter .el-icon { color: #627d80; font-size: 13px }
.plane strong { font-size: 15px; line-height: 19px; font-weight: 600; overflow-wrap: anywhere;
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden }
.plane .chapter strong { font-size: 14px }
.plane small { display: block; color: #5a7276; font-size: 12px; line-height: 16px; margin-top: 3px }
.graph-node { padding: 3px 11px; display: flex; flex-direction: column; justify-content: center }
.graph-node.secondary:not(.current) { background: #f4f6f6; border-style: dashed }
.graph-node small { display: flex; gap: 8px; width: 100%; justify-content: space-between }
.graph-node small span:first-child { overflow: hidden; white-space: nowrap; text-overflow: ellipsis }
.graph-node small span:last-child { flex-shrink: 0; color: #08776c }
.graph-node.current small, .graph-node.current small span { color: #dcfaf3 }
.scene-bar, nav, .zoom, .legend, .scene-bar button { display: flex; align-items: center }
.scene-bar { padding: 6px 14px; min-height: 46px; gap: 8px; flex-wrap: wrap; justify-content: space-between;
  color: #536c73; font-size: 13px; border-bottom: 1px solid var(--kg-line) }
.scene-bar strong { color: #213c42; font-size: 14px; font-weight: 600 }
.scene-bar button { gap: 6px; padding: 0 8px; min-height: 32px; border-radius: 5px; white-space: nowrap }
.scene-bar button:hover { color: #046859; background: #eaf7f4 }
nav { gap: 6px; min-width: 0 }
nav button { color: #08776c; padding: 0 2px !important }
nav strong, nav button { max-width: 24ch; overflow: hidden; white-space: nowrap; text-overflow: ellipsis }
.legend i { display: inline-block; width: 21px; border-top: 2px solid #9cabb4 }
.legend [data-relation="PREREQUISITE"] i { position: relative; border-color: #088373 }
.legend [data-relation="PREREQUISITE"] i::after { content: ""; position: absolute; right: -1px; top: -5px; border-block: 4px solid transparent; border-left: 6px solid #088373 }
.legend [data-relation="RELATED"] i { border-top: 2px dashed #777fa8 }
.legend button[aria-pressed="false"] { opacity: .55; text-decoration: line-through }
.bottom { border: 0; border-top: 1px solid var(--kg-line) }
.zoom { margin-left: auto; flex-wrap: wrap }
.zoom .el-icon { font-size: 15px }
output { width: 46px; text-align: center }
.zoom button:nth-last-child(-n+3) { margin-left: 6px }
@container (max-width: 565px) { .bottom { padding: 4px } }
@media (prefers-reduced-motion: reduce) { .plane button { transition: none } }
.plane .shaded small, .plane .shaded .ordinal, .plane .shaded .el-icon { color:inherit }
.plane .shaded:hover, .plane .shaded.current { outline:2px solid #154e53; outline-offset:2px }
</style>
