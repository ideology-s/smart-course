<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import type { QuestionDto } from '../../api/questions'
import { teaching } from '../../stores/teaching'
import { chapterTitle, matchesKnowledge, queryKnowledgeIds, useCourseKnowledge } from '../../stores/knowledgeHub'
import KnowledgeTagInput from './KnowledgeTagInput.vue'
import { backendTypes, diffLabels, difficultyName, formatClock, readQuestionFields, typeLabels, typeName } from './questionData'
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
const type = ref('')
const difficulty = ref('')
const source = ref('')
const status = ref('')
const match = ref<'all' | 'any' | 'unlinked'>('any')
const size = ref(10)
const page = ref(1)
const active = ref<QuestionDto>()
const table = ref<{ clearSelection(): void }>()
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
const filtered = computed(() => searchable.value.filter(({ q, text, kind }) => {
  const tags = q.knowledgeNodeIds ?? []
  return (!props.compose || usable(q))
    && (!type.value || kind === type.value) && (!difficulty.value || q.difficulty === difficulty.value)
    && (!source.value || Boolean(q.bankCode) === (source.value === 'PUBLIC'))
    && (!status.value || q.status === status.value)
    && (!chapter.value || chapter.value === q.catalogNodeId || tags.some(id => byId.value.get(id)?.catalogNodeId === chapter.value))
    && contains(q, text)
    && (match.value === 'unlinked' ? !validKnowledge(tags).length : matchesKnowledge(tags, nodes.value, match.value))
}).map(({q}) => q))
const slice = computed(() => filtered.value.slice((page.value - 1) * size.value, page.value * size.value))
function reset() {
  chapter.value = undefined
  nodes.value = []
  type.value = difficulty.value = query.value = status.value = source.value = ''
  match.value = 'any'
  page.value = 1
}
function onSelection(value: QuestionDto[]) { selected.value = value; emit('selected', value) }
function clear() { table.value?.clearSelection(); onSelection([]) }
defineExpose({ clear })
watch(() => route.query.knowledgeNodeId, key => { nodes.value = queryKnowledgeIds(key) }, { immediate:true })
watch(match, value => { if (value === 'unlinked') nodes.value = [] })
watch(filtered, rows => {
  page.value = 1
  emit('filter', rows)
  clear()
}, { immediate:true })
</script>

<template>
  <section class="question-list" :class="{ compact: compose }">
    <div class="filters">
      <label class="bank-query">题目关键词<el-input v-model="query" clearable placeholder="题干、解析或 #编号" /></label>
      <label>章节<el-select v-model="chapter" filterable clearable placeholder="全部章节">
        <el-option v-for="ch in teaching.course?.catalogNodes" :key="ch.id" :label="ch.title" :value="ch.id" />
      </el-select></label>
      <label>知识点<KnowledgeTagInput v-model="nodes" compact :disabled="match === 'unlinked'" /></label>
      <label>匹配方式<el-select v-model="match">
        <el-option label="匹配任一" value="any" /><el-option label="匹配全部" value="all" />
        <el-option v-if="!compose" label="待补充" value="unlinked" />
      </el-select></label>
      <label>题型<el-select v-model="type" clearable placeholder="全部题型">
        <el-option v-for="(label, key) in typeLabels" :key="key" :value="key" :label="label" />
      </el-select></label>
      <label>难度<el-select v-model="difficulty" clearable placeholder="全部难度">
        <el-option v-for="(label, key) in diffLabels" :key="key" :value="key" :label="label" />
      </el-select></label>
      <label>来源<el-select v-model="source" clearable placeholder="所有来源">
        <el-option label="公共题库" value="PUBLIC" /><el-option label="个人题库" value="PRIVATE" />
      </el-select></label>
      <label v-if="!compose">状态<el-select v-model="status" clearable placeholder="全部状态">
        <el-option label="可用" value="PUBLISHED" /><el-option label="已停用" value="DISABLED" />
      </el-select></label>
      <div class="sc-tools"><el-button type="primary" plain @click="page = 1">查询</el-button>
        <el-button @click="reset">重置</el-button></div>
    </div>
    <div class="sc-head result-head">
      <h2>{{ compose ? '可选题目' : '题目列表' }} <small>{{ filtered.length }} 题</small></h2>
      <div v-if="selected.length" class="sc-tools">
        <span>已选 {{ selected.length }} 题</span>
        <slot />
        <el-button link @click="clear">清除</el-button>
      </div>
    </div>
    <el-table ref="table" :data="slice" class="bank-table" row-key="id" :empty-text="questions.length ? '没有符合条件的题目' : '题库暂无题目'"
      @selection-change="onSelection">
      <el-table-column type="selection" width="38" reserve-selection />
      <el-table-column label="题干" :min-width="compose ? 165 : 215">
        <template #default="{row}">
          <button class="stem-link" :title="row.bankCode || undefined" :data-question-id="row.id" @click="active = row">{{ stemText(row.stem) }}</button>
          <small class="sc-secondary">{{ row.bankCode ? '公共' : '个人' }} · #{{ row.id }}
            <span v-if="row.status === 'DISABLED'" class="muted">已停用</span>
            <span v-if="compose"> · {{ chapterTitle(row.catalogNodeId) }}</span>
          </small>
        </template>
      </el-table-column>
      <el-table-column label="题型 / 难度" width="103">
        <template #default="{row}">{{ typeName(displayType(row)) }}<small class="sc-secondary">{{ difficultyName(row.difficulty) }}</small></template>
      </el-table-column>
      <el-table-column v-if="!compose" label="章节" min-width="112" show-overflow-tooltip>
        <template #default="{row}">{{ chapterTitle(row.catalogNodeId) }}</template>
      </el-table-column>
      <el-table-column label="知识点" :min-width="compose ? 102 : 133">
        <template #default="{row}"><span v-if="!validKnowledge(row.knowledgeNodeIds || []).length" class="muted">待补充知识点</span>
          <span :title="names(row)" class="tag-names">{{ names(row) }}</span></template>
      </el-table-column>
      <el-table-column prop="score" label="建议分" align="center" width="74" />
      <el-table-column v-if="!compose" label="任务引用" width="92" align="center">
        <template #default="{row}">{{ row.usageCount ?? 0 }} 次</template>
      </el-table-column>
      <el-table-column v-if="!compose" label="更新时间" width="112">
        <template #default="{row}">{{ formatClock(row.updatedAt) }}</template>
      </el-table-column>
      <el-table-column fixed="right" label="操作" :width="compose ? 90 : 182" align="center">
        <template #default="{row}">
          <el-button v-if="compose && row.id" size="small" plain type="primary" :disabled="isPicked(row)" @click="emit('picked', row)">{{ isPicked(row) ? '已加入' : '加入' }}</el-button>
          <template v-else-if="!compose && row.id">
            <el-button link type="primary" @click="active = row">预览</el-button>
            <el-button v-if="!row.bankCode" link type="primary" @click="emit('edit', row)">编辑</el-button>
            <el-button link type="primary" @click="emit('copy', row)">复制</el-button>
            <el-dropdown v-if="!row.bankCode" trigger="click">
              <el-button aria-label="更多操作" link>···</el-button>
              <template #dropdown><el-dropdown-menu><el-dropdown-item @click="emit('delete',row)">删除题目</el-dropdown-item></el-dropdown-menu></template>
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
.filters { display: grid; align-items:end; grid-template-columns: 1.55fr 1.25fr 1.35fr repeat(2, minmax(110px,.92fr)); gap: 12px 16px; }
.filters label { display:grid; gap:7px; font-size:13px; font-weight:500; color:#526870; }
.filters > *, .filters label > * { min-width:0; }
.filters .sc-tools { grid-column: span 2; }
.compact .filters { grid-template-columns: repeat(4, minmax(0, 1fr)); gap:10px; }
.compact .filters .sc-tools { grid-column:auto; gap:6px; }
.compact .filters .sc-tools button { padding:8px 11px; }
.result-head { margin:20px 0 10px; padding-top:16px; border-top:1px solid #e7eeee; min-height:32px; }
.result-head small, .result-head span { margin-left: 6px; font-size:13px; font-weight:400; color:#536e76; }
.stem-link,.tag-names { text-align:left; display:-webkit-box; -webkit-line-clamp:2; -webkit-box-orient:vertical; overflow:hidden; overflow-wrap:anywhere; line-height:1.5; }
.stem-link { padding:0; cursor:pointer; border:none; color:#234149; background:none; font:inherit; font-weight:500; }
.stem-link:hover { color:#007663; text-decoration:underline; }
.muted { color:#9c550d; margin-left:4px; }
.meta-line { color:#587178; padding-bottom:12px; border-bottom:1px solid #deebea; margin-bottom:18px; }
.bank-table :deep(.cell) { padding: 0 9px; }
.bank-table :deep(.el-dropdown) { vertical-align:middle; margin-left:10px; }
@media (max-width:1040px) {
  .filters, .compact .filters { grid-template-columns:repeat(2,minmax(0,1fr)); }
}
</style>
