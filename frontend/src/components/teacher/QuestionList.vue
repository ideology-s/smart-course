<script setup lang="ts">
import { useListTable } from '../../composables/useListTable'
import { computed, ref, watch } from 'vue'
import { ArrowDown, Search } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import type { QuestionDto } from '../../api/questions'
import { teaching } from '../../stores/teaching'
import { chapterTitle, matchesKnowledge, queryKnowledgeIds, useCourseKnowledge } from '../../stores/knowledgeHub'
import KnowledgeTagInput from './KnowledgeTagInput.vue'
import { backendTypes, diffLabels, difficultyName, readQuestionFields, typeKeys, typeLabels, typeName } from './questionData'
import { stemText } from '../shared/statement'
import QuestionRead from './QuestionRead.vue'

const props = defineProps<{ questions: QuestionDto[]; compose?: boolean; picked?: number[] }>()
const emit = defineEmits<{
  edit: [q: QuestionDto]; copy: [q: QuestionDto]; delete: [q: QuestionDto]
  picked: [q: QuestionDto]; filter: [rows: QuestionDto[]]; selected: [rows: QuestionDto[]]
}>()
const route = useRoute()
const { knowledgeNames, validKnowledge, byId } = useCourseKnowledge()
const query = ref('')
const chapter = ref<number>()
const nodes = ref<number[]>([])
type Kind = typeof typeKeys[number]
const type = ref<Kind | 'all'>()
const more = ref(false)
const reviewing = ref(false)
const difficulty = ref('')
const source = ref('')
const status = ref('')
const match = ref<'all' | 'any' | 'unlinked'>('any')
const size = ref(10)
const page = ref(1)
const active = ref<QuestionDto>()
const selected = ref<QuestionDto[]>([])
const isPicked = (q: QuestionDto) => props.picked?.includes(q.id)
const names = (q: QuestionDto) => knowledgeNames(q.knowledgeNodeIds ?? []).join('、')
const usable = (q:QuestionDto) => (!q.status || q.status === 'PUBLISHED') && validKnowledge(q.knowledgeNodeIds ?? []).length > 0
const displayType = (q: QuestionDto) => backendTypes[readQuestionFields(q).type]
const searchable = computed(() => props.questions.map(q => ({
  q, text: (stemText(q.stem) + ' ' + (q.analysis || '')).toLowerCase(), kind: displayType(q),
})))
function contains(q: QuestionDto, text: string) {
  const term = query.value.trim().toLowerCase()
  if (/^#\d+$/.test(term)) return q.id === Number(term.slice(1))
  return !term || text.includes(term) || !!q.bankCode?.toLowerCase().includes(term)
}
const extraCount = computed(() => [match.value !== 'any', source.value, status.value].filter(Boolean).length)
const groups = computed(() => {
  const result = new Map(typeKeys.map(key => [key, [] as QuestionDto[]]))
  for (const { q, text, kind } of searchable.value) {
    const tags = q.knowledgeNodeIds ?? []
    if (props.compose && !usable(q)) continue
    if (difficulty.value && q.difficulty !== difficulty.value) continue
    if (source.value && Boolean(q.bankCode) !== (source.value === 'PUBLIC')) continue
    if (status.value && q.status !== status.value) continue
    if (chapter.value && chapter.value !== q.catalogNodeId && !tags.some(id => byId.value.get(id)?.catalogNodeId === chapter.value)) continue
    if (!contains(q, text)) continue
    if (match.value === 'unlinked' ? validKnowledge(tags).length : !matchesKnowledge(tags, nodes.value, match.value)) continue
    result.get(kind)!.push(q)
  }
  return result
})
const all = computed(() => [...groups.value.values()].flat())
const current = computed(() => type.value ?? (query.value.trim() || nodes.value.length
  ? 'all' : typeKeys.find(key => groups.value.get(key)?.length) ?? 'all'))
const filtered = computed(() => {
  if (reviewing.value) return selected.value
  return current.value === 'all' ? all.value : groups.value.get(current.value)!
})
function choose(key: Kind | 'all') {
  reviewing.value = false
  type.value = key
  page.value = 1
}
const slice = computed(() => filtered.value.slice((page.value - 1) * size.value, page.value * size.value))
const table = useListTable(page, size, filtered)
function reset() {
  chapter.value = undefined
  nodes.value = []
  clear()
  more.value = false
  type.value = undefined
  difficulty.value = query.value = status.value = source.value = ''
  match.value = 'any'
  page.value = 1
}
function onSelection(value: QuestionDto[]) {
  selected.value = value
  if (!value.length) reviewing.value = false
  emit('selected', value)
}
function clear() { table.value?.clearSelection(); onSelection([]) }
defineExpose({ clear })
watch(() => route.query.knowledgeNodeId, key => { nodes.value = queryKnowledgeIds(key); type.value = undefined }, { immediate:true })
watch(match, value => { if (value === 'unlinked') nodes.value = [] })
// Keep checked rows across type tabs and pages, but clear them when the search scope changes.
watch(groups, () => { page.value = 1; clear() })
watch(reviewing, () => { page.value = 1 })
watch(filtered, rows => emit('filter', rows), { immediate:true })
</script>

<template>
  <section class="question-list list-stack" :class="{ compact: compose }">
    <div class="question-groups" role="group" aria-label="按题型查看">
      <button v-for="[key, rows] in groups" :key="key" type="button" :data-question-type="key"
        :aria-pressed="!reviewing && current === key" @click="choose(key)">
        {{ typeLabels[key] }} <span>{{ rows.length }}</span>
      </button>
      <button type="button" data-question-type="all" :aria-pressed="!reviewing && current === 'all'" @click="choose('all')">
        全部 <span>{{ all.length }}</span>
      </button>
    </div>
    <div class="filters">
      <el-input v-model="query" :prefix-icon="Search" aria-label="搜索题目" clearable placeholder="题干、解析或 #编号" />
      <el-select v-model="chapter" aria-label="章节" filterable clearable placeholder="全部章节">
        <el-option v-for="ch in teaching.course?.catalogNodes" :key="ch.id" :label="ch.title" :value="ch.id" />
      </el-select>
      <KnowledgeTagInput v-model="nodes" compact :disabled="match === 'unlinked'" :placeholder="match === 'unlinked' ? '待补充知识点' : undefined" />
      <el-select v-model="difficulty" aria-label="难度" clearable placeholder="全部难度">
        <el-option v-for="(label, key) in diffLabels" :key="key" :value="key" :label="label" />
      </el-select>
      <div class="sc-tools">
        <el-button :aria-expanded="more" :type="extraCount ? 'primary' : 'default'" plain @click="more = !more">
          {{ more ? '收起筛选' : '更多筛选' }}{{ extraCount ? ' (' + extraCount + ')' : '' }}
          <el-icon class="el-icon--right" :class="{ rotated: more }"><ArrowDown /></el-icon>
        </el-button>
        <el-button link @click="reset">重置</el-button>
      </div>
    </div>
    <div v-show="more" class="extra-filters">
      <label>知识点匹配<el-select v-model="match" aria-label="知识点匹配">
        <el-option label="匹配任一" value="any" /><el-option label="匹配全部" value="all" />
        <el-option v-if="!compose" label="待补充" value="unlinked" />
      </el-select></label>
      <label>来源<el-select v-model="source" aria-label="来源" clearable placeholder="所有来源">
        <el-option label="公共题库" value="PUBLIC" /><el-option label="个人题库" value="PRIVATE" />
      </el-select></label>
      <label v-if="!compose">状态<el-select v-model="status" aria-label="状态" clearable placeholder="全部状态">
        <el-option label="可用" value="PUBLISHED" /><el-option label="已停用" value="DISABLED" />
      </el-select></label>
    </div>
    <div v-if="selected.length" class="sc-tools selection-tools">
      <el-button link type="primary" :aria-pressed="reviewing" @click="reviewing = !reviewing">
        {{ reviewing ? '返回列表' : '查看已选' }}（{{ selected.length }}）
      </el-button>
      <slot />
      <el-button link @click="clear">清除</el-button>
    </div>
    <el-table ref="listTable" :data="slice" class="bank-table list-table" height="100%" scrollbar-always-on row-key="id"
      @selection-change="onSelection">
      <template #empty>
        <template v-if="all.length">
          当前题型暂无匹配题目
          <el-button link type="primary" @click="choose('all')">查看全部题型（{{ all.length }}）</el-button>
        </template>
        <template v-else>{{ questions.length ? '没有符合条件的题目' : '题库暂无题目' }}</template>
      </template>
      <el-table-column type="selection" width="38" reserve-selection />
      <el-table-column label="题干" :min-width="compose ? 165 : 215">
        <template #default="{row}">
          <button class="stem-link" :title="(row.bankCode || '个人题库') + ' · #' + row.id" :data-question-id="row.id" @click="active = row">
            <span v-if="row.status === 'DISABLED'" class="muted">已停用</span>{{ stemText(row.stem) }}
          </button>
        </template>
      </el-table-column>
      <el-table-column v-if="reviewing || current === 'all'" label="题型" width="74">
        <template #default="{row}">{{ typeName(displayType(row)) }}</template>
      </el-table-column>
      <el-table-column label="难度" width="62" align="center">
        <template #default="{row}">{{ difficultyName(row.difficulty) }}</template>
      </el-table-column>
      <el-table-column v-if="!compose" label="章节" min-width="112" show-overflow-tooltip>
        <template #default="{row}">{{ chapterTitle(row.catalogNodeId) }}</template>
      </el-table-column>
      <el-table-column label="知识点" :min-width="compose ? 102 : 133">
        <template #default="{row}"><span v-if="!validKnowledge(row.knowledgeNodeIds || []).length" class="muted">待补充知识点</span>
          <span :title="names(row)" class="tag-names">{{ names(row) }}</span></template>
      </el-table-column>
      <el-table-column prop="score" label="建议分" align="center" width="74" />
      <el-table-column fixed="right" label="操作" :width="compose ? 82 : 146" align="center">
        <template #default="{row}">
          <el-button v-if="compose && row.id" size="small" plain type="primary" :disabled="isPicked(row)" @click="emit('picked', row)">{{ isPicked(row) ? '已加入' : '加入' }}</el-button>
          <template v-else-if="!compose && row.id">
            <el-button link type="primary" @click="active = row">预览</el-button>
            <el-button v-if="!row.bankCode" link type="primary" @click="emit('edit', row)">编辑</el-button>
            <el-button v-else link type="primary" @click="emit('copy', row)">复制</el-button>
            <el-dropdown v-if="!row.bankCode" trigger="click">
              <el-button aria-label="更多操作" link>···</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item @click="emit('copy',row)">复制题目</el-dropdown-item>
                  <el-dropdown-item divided @click="emit('delete',row)">删除题目</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" v-model:page-size="size" :page-sizes="[10,20,50]" :pager-count="5"
      :total="filtered.length" layout="total, sizes, prev, pager, next" />
    <el-dialog v-if="active" :model-value="true" title="题目详情" width="790px" align-center style="margin-block:auto" @close="active = undefined">
      <div class="meta-line">{{ typeName(displayType(active)) }}　{{ difficultyName(active.difficulty) }}　{{ active.score }} 分　{{ chapterTitle(active.catalogNodeId) }}</div>
      <QuestionRead :question="active" answers tags />
      <template #footer>
        <div class="sc-head">
          <span class="sc-secondary">试卷引用 {{ active.paperCount ?? 0 }} 次　任务引用 {{ active.usageCount ?? 0 }} 次　正确率 {{ active.successRate == null ? '—' : active.successRate + '%' }}</span>
          <div class="sc-tools">
            <el-button @click="active = undefined">关闭</el-button>
            <el-button v-if="compose" type="primary" :disabled="isPicked(active)" @click="emit('picked',active); active = undefined">加入试题篮</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.question-list { container-type:inline-size; }
.question-groups { display:flex; gap:clamp(14px, 2cqw, 32px); flex-wrap:wrap; border-bottom:1px solid #dfe9e8; }
.question-groups button {
  display:inline-flex; align-items:baseline; gap:7px; padding:10px 0 13px;
  color:#455a60; font-size:15px; border:0; border-bottom:3px solid transparent; background:none; cursor:pointer;
}
.question-groups button span { font-size:13px; font-variant-numeric:tabular-nums; }
.question-groups button:hover { color:var(--el-color-primary); }
.question-groups button[aria-pressed=true] { color:#066f63; border-color:#078271; font-weight:600; }
.question-groups button:focus-visible { outline:2px solid var(--el-color-primary); outline-offset:-2px; }
.filters { display:grid; grid-template-columns:1.5fr 1.15fr 1.2fr minmax(108px,.75fr) auto; gap:12px; margin:16px 0; }
.filters > * { min-width:0; }
.rotated { transform:rotate(180deg); }
.extra-filters { display:flex; flex-wrap:wrap; gap:12px 24px; color:#526870; font-size:14px; margin-bottom:16px; }
.extra-filters label { display:flex; align-items:center; gap:10px; }
.extra-filters .el-select { width:144px; }
.selection-tools { margin-bottom:14px; }
.stem-link,.tag-names { text-align:left; display:-webkit-box; -webkit-line-clamp:2; -webkit-box-orient:vertical; overflow:hidden; overflow-wrap:anywhere; line-height:1.5; }
.stem-link { padding:0; cursor:pointer; border:none; color:#234149; background:none; font:inherit; font-weight:500; }
.stem-link:hover { color:#007663; text-decoration:underline; }
.muted { color:#9c550d; margin-right:6px; }
.meta-line { color:#587178; padding-bottom:12px; border-bottom:1px solid #deebea; margin-bottom:18px; }
.bank-table :deep(.cell) { padding: 0 9px; }
.bank-table :deep(.el-dropdown) { vertical-align:middle; margin-left:10px; }
@media (max-height:800px) {
  .compact .filters { margin:9px 0; }
  .compact .question-groups button { padding-block:7px; }
  .compact .selection-tools, .compact .extra-filters { margin-bottom:8px; }
  .compact .list-table { flex-basis:132px; }
}
@container (max-width:850px) {
  .filters { grid-template-columns: 1fr 1fr auto; gap:10px; }
  .filters > :first-child { grid-column:span 2; }
  .filters .sc-tools { grid-area:1 / 3; }
  .question-groups button { font-size:14px; gap:4px; }
}
@container (max-width:600px) {
  .filters { grid-template-columns:repeat(2,minmax(0,1fr)); }
  .filters .sc-tools { grid-area:auto; }
}
</style>
