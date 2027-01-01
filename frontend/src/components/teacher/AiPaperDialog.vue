<script setup lang="ts">
import TablePagination from '../TablePagination.vue'
import KnowledgeTags from '../KnowledgeTags.vue'
import { useTablePage } from '../../composables/useTablePage'
import { useListTable } from '../../composables/useListTable'
import { computed, inject, reactive, ref, watch } from 'vue'
import { ArrowDown, ArrowUp } from '@element-plus/icons-vue'
import { generateAiPaper, getPaperWeaknesses, type AiPaperFocus, type PaperWeaknesses } from '../../api/papers'
import { authState } from '../../stores/authStorage'
import { teaching } from '../../stores/teaching'
import { examError } from '../../utils/examSession'
import KnowledgeTagInput from './KnowledgeTagInput.vue'

const emit = defineEmits<{ close: []; done: [] }>()
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const aiPaperGenerating = ref(false)
const generationError = ref('')
const focusOptions = [
  { label: '均衡覆盖', value: 'BALANCED' },
  { label: '班级薄弱点', value: 'CLASS_WEAKNESS' },
  { label: '教师定向', value: 'TEACHER_FOCUS' },
]
const focusMode = ref<AiPaperFocus>('BALANCED')
const focusText = reactive({ BALANCED: '', CLASS_WEAKNESS: '', TEACHER_FOCUS: '' })
const classId = ref(teaching.classId ?? (teaching.classes.length === 1 ? teaching.classes[0]?.id : undefined))
const classMode = computed(() => focusMode.value === 'CLASS_WEAKNESS')
const analysis = ref<PaperWeaknesses>()
const analyzing = ref(false)
const analysisError = ref('')
const expanded = ref(false)
const aiPaperForm = reactive({
  title: 'Python 课程测验',
  totalScore: 100,
  durationMinutes: 60,
  singleCount: 6,
  multipleCount: 2,
  fillCount: 4,
  shortCount: 2,
  easyRatio: 40,
  mediumRatio: 40,
  hardRatio: 20,
  knowledgeNodeIds: [] as number[],
})

const questionTypes = [
  ['singleCount', '单选题'], ['multipleCount', '多选题'], ['fillCount', '填空题'], ['shortCount', '简答题'],
] as const
const difficulties = [['easyRatio', '简单'], ['mediumRatio', '中等'], ['hardRatio', '困难']] as const
const aiPaperQuestionTotal = computed(() => questionTypes.reduce((total, [key]) => total + (aiPaperForm[key] || 0), 0))
const aiPaperDifficultyTotal = computed(() => difficulties.reduce((total, [key]) => total + (aiPaperForm[key] || 0), 0))
const weakPoints = computed(() => analysis.value?.weakPoints ?? [])
const inScope = computed(() => weakPoints.value.filter(p =>
  !aiPaperForm.knowledgeNodeIds.length || aiPaperForm.knowledgeNodeIds.includes(p.nodeId)))
const canGenerate = computed(() => {
  if (aiPaperQuestionTotal.value < 1 || aiPaperQuestionTotal.value > 100 || aiPaperDifficultyTotal.value !== 100) return false
  if (classMode.value) return !!classId.value && analysis.value?.classId === classId.value && inScope.value.length > 0
  return focusMode.value !== 'TEACHER_FOCUS' || !!focusText.TEACHER_FOCUS.trim()
})

let analysisRequest = 0
async function analyze() {
  const request = ++analysisRequest
  analysis.value = undefined
  analysisError.value = ''
  expanded.value = false
  analyzing.value = false
  if (!classMode.value || !classId.value) return
  analyzing.value = true
  try {
    const { data } = await getPaperWeaknesses(classId.value)
    if (request !== analysisRequest) return
    if (data.classId !== classId.value) throw new Error('班级信息已变化，请重新分析。')
    analysis.value = data
  } catch (error) {
    if (request !== analysisRequest) return
    const status = (error as { response?: { status?: number } } | null)?.response?.status
    analysisError.value = status === 405
      ? '班级分析暂不可用，请联系管理员更新服务。'
      : examError(error, '成绩分析失败，请重试。')
  } finally {
    if (request === analysisRequest) analyzing.value = false
  }
}
watch([classMode, classId], analyze)
watch(classId, () => { focusText.CLASS_WEAKNESS = '' })
watch([aiPaperForm, focusMode, focusText, classId], () => { generationError.value = '' })

const submitAiPaper = async () => {
  const createdBy = authState.user?.id
  if (!createdBy || aiPaperGenerating.value || !canGenerate.value) return

  aiPaperGenerating.value = true
  generationError.value = ''
  const preference = focusText[focusMode.value].trim()
  try {
    await generateAiPaper({
      focusMode: focusMode.value,
      ...(classMode.value ? { classId: classId.value } : {}),
      ...(preference ? { focusText: preference } : {}),
      paperTitle: aiPaperForm.title.trim() || 'Python 课程测验',
      totalScore: Number(aiPaperForm.totalScore) || 100,
      durationMinutes: Number(aiPaperForm.durationMinutes) || 60,
      questionTypeCounts: {
        single: Number(aiPaperForm.singleCount) || 0,
        multiple: Number(aiPaperForm.multipleCount) || 0,
        fill: Number(aiPaperForm.fillCount) || 0,
        short: Number(aiPaperForm.shortCount) || 0,
      },
      difficultyRatios: {
        easy: (aiPaperForm.easyRatio || 0) / 100,
        medium: (aiPaperForm.mediumRatio || 0) / 100,
        hard: (aiPaperForm.hardRatio || 0) / 100,
      },
      knowledgeNodeIds: [...aiPaperForm.knowledgeNodeIds],
      createdBy,
    })
    emit('done')
    showTeacherToast?.('已生成试卷，请核对后发布')
  } catch (error) {
    generationError.value = examError(error, '生成失败，请检查题库数量或使用规则组卷。')
  } finally {
    aiPaperGenerating.value = false
  }
}

const {page,pageSize,visibleRows}=useTablePage(()=>inScope.value)
useListTable(page,pageSize,inScope)
</script>

<template>
    <el-dialog :model-value="true" title="AI 组卷" @close="emit('close')" style="margin-block:auto" align-center width="920px"
      :close-on-click-modal="false" :show-close="!aiPaperGenerating" :close-on-press-escape="!aiPaperGenerating"
      class="exam-dialog ai-paper-dialog">
      <el-form class="ai-paper-form" label-position="top" :disabled="aiPaperGenerating" @submit.prevent>
        <div class="analysis-block ai-paper-grid">
          <el-form-item label="试卷名称">
            <el-input v-model="aiPaperForm.title" placeholder="Python 基础测验" maxlength="120" />
          </el-form-item>
          <el-form-item label="题目总数">
            <el-input-number :model-value="aiPaperQuestionTotal" :min="0" disabled controls-position="right" />
          </el-form-item>
          <el-form-item label="时长（分钟）">
            <el-input-number v-model="aiPaperForm.durationMinutes" :min="10" :max="240" :precision="0" controls-position="right" />
          </el-form-item>
          <el-form-item label="总分">
            <el-input-number v-model="aiPaperForm.totalScore" :min="10" :max="200" controls-position="right" />
          </el-form-item>
        </div>

        <section class="analysis-block ai-paper-section focus-section">
          <div class="ai-section-title">
            <strong>组卷侧重</strong>
            <el-segmented v-model="focusMode" :options="focusOptions" aria-label="组卷侧重" />
            <el-select v-if="classMode" v-model="classId" class="class-select" filterable placeholder="选择教学班"
              aria-label="分析成绩的教学班" :disabled="!teaching.classes.length">
              <el-option v-for="c in teaching.classes" :key="c.id" :value="c.id" :label="[c.className, c.semester].filter(Boolean).join(' · ')" />
            </el-select>
          </div>
          <div v-if="classMode" class="analysis" aria-live="polite">
            <el-text v-if="!teaching.classes.length">暂无教学班，可切换到教师定向。</el-text>
            <el-skeleton v-else-if="analyzing" animated aria-label="正在分析班级成绩">
              <template #template><el-skeleton-item variant="text" style="width: 40%" /></template>
            </el-skeleton>
            <div v-else-if="analysisError" role="alert" class="is-warning">{{ analysisError }}
              <el-button link type="primary" @click="analyze">重新分析</el-button>
            </div>
            <template v-else-if="analysis">
              <el-text v-if="!analysis.assessedCount">暂无可分析的考试成绩</el-text>
              <el-text v-else-if="!weakPoints.length">未发现明显薄弱点，可切换到均衡覆盖。</el-text>
              <el-text v-else-if="!inScope.length" type="warning" role="alert">所选范围未包含班级薄弱点，请调整知识点范围。</el-text>
              <template v-else>
                <div class="analysis-summary">
                  <el-text>薄弱点</el-text>
                  <div v-if="!expanded" class="weak-points">
                    <el-tag v-for="point in inScope.slice(0, 3)" :key="point.nodeId"
                      :type="point.small ? 'warning' : 'primary'" :disable-transitions="true"
                      :title="point.small ? point.name + '（样本较少）' : point.name">
                      {{ point.name }}
                    </el-tag>
                    <el-tag v-if="inScope.length > 3" type="info">+{{ inScope.length - 3 }}</el-tag>
                  </div>
                  <el-button link type="primary" :aria-expanded="expanded" @click="expanded = !expanded">
                    {{ expanded ? '收起详情' : '查看详情' }}
                    <el-icon class="el-icon--right"><ArrowUp v-if="expanded" /><ArrowDown v-else /></el-icon>
                  </el-button>
                </div>
                <template v-if="expanded">
                  <el-table ref="listTable" class="teacher-table" :data="visibleRows" row-key="nodeId" max-height="230">
                    <el-table-column label="知识点" min-width="160">
                      <template #default="{ row }">
                        <KnowledgeTags :items="[row.name]" />
                        <el-tag v-if="row.small" type="warning" size="small">样本较少</el-tag>
                      </template>
                    </el-table-column>
                    <el-table-column label="掌握度" align="center" min-width="80">
                      <template #default="{ row }">{{ row.average }}%</template>
                    </el-table-column>
                    <el-table-column label="低于 60%" align="center" min-width="92">
                      <template #default="{ row }">{{ row.weakCount }}/{{ row.valid }} 人</template>
                    </el-table-column>
                  </el-table>
                  <TablePagination v-model:current-page="page" v-model:page-size="pageSize" :total="inScope.length"/>
                  <el-text>已考 {{ analysis.assessedCount }} 个知识点。平均掌握度低于 60%，或至少半数学生低于 60% 时，列为薄弱点。</el-text>
                </template>
              </template>
            </template>
          </div>
          <el-form-item v-if="focusMode !== 'BALANCED'" :label="classMode ? '补充要求（选填）' : '考查重点'" :required="!classMode">
            <el-input v-model="focusText[focusMode]" type="textarea" :autosize="{ minRows: classMode ? 1 : 2, maxRows: 4 }"
              maxlength="300" :show-word-limit="focusText[focusMode].length >= 250" word-limit-position="outside" resize="none"
              :placeholder="classMode ? '例如，侧重代码阅读与纠错' : '例如，重点考查列表切片和字典遍历'" />
          </el-form-item>
        </section>

        <section class="analysis-block ai-paper-section">
          <div class="ai-section-title">
            <strong>题目类型</strong>
            <span v-if="aiPaperQuestionTotal < 1 || aiPaperQuestionTotal > 100" class="is-warning">题目总数应为 1 至 100 道。</span>
          </div>
          <div class="ai-type-grid">
            <label v-for="[key, label] in questionTypes" :key="key"><span>{{ label }}</span>
              <el-input-number v-model="aiPaperForm[key]" :min="0" :max="50" :precision="0" controls-position="right" />
            </label>
          </div>
        </section>

        <section class="analysis-block ai-paper-section">
          <div class="ai-section-title">
            <strong>难度比例</strong>
            <el-text v-if="aiPaperDifficultyTotal !== 100" type="danger" class="difficulty-error" role="alert">
              合计 {{ aiPaperDifficultyTotal }}%，请调整至 100%
            </el-text>
          </div>
          <div class="ai-type-grid difficulty-ratio-grid">
            <label v-for="[key, label] in difficulties" :key="key"><span>{{ label }}</span>
              <el-input-number v-model="aiPaperForm[key]" :min="0" :max="100" :precision="0" controls-position="right" /><span>%</span>
            </label>
          </div>
        </section>

        <section class="analysis-block ai-paper-section">
          <div class="ai-section-title">
            <strong>知识点范围</strong>
          </div>
          <KnowledgeTagInput v-model="aiPaperForm.knowledgeNodeIds" placeholder="全部知识点" hide-count />
        </section>
      </el-form>
      <template #footer>
        <div v-if="generationError" role="alert" class="generation-error">{{ generationError }}</div>
        <el-button :disabled="aiPaperGenerating" @click="emit('close')">取消</el-button>
        <el-button type="primary" :loading="aiPaperGenerating" :disabled="!canGenerate" @click="submitAiPaper">生成试卷</el-button>
      </template>
    </el-dialog>
</template>
<style scoped>
.ai-paper-form { display:grid; grid-template-columns:minmax(0,1fr); gap:12px; padding:0 4px; }
.ai-paper-grid, .ai-type-grid { display:grid; gap:16px; grid-template-columns:repeat(4,minmax(0,1fr)); }
.ai-paper-grid :deep(.el-input-number), .ai-type-grid :deep(.el-input-number) { width:100%; }
.ai-paper-form :deep(.el-form-item) { margin-bottom:0; min-width:0; }
.ai-paper-form .analysis-block { padding:12px 14px; }
.ai-paper-section { display:grid; grid-template-columns:minmax(0,1fr); gap:10px; }
.ai-section-title, .analysis-summary { display:flex; flex-wrap:wrap; align-items:center; gap:10px 16px; }
.ai-section-title strong { font-size:var(--el-font-size-base); font-weight:600; }
.class-select { flex:1 1 240px; min-width:0; }
.analysis { display:grid; grid-template-columns:minmax(0,1fr); gap:10px; }
.analysis:empty { display:none; }
.analysis-summary > .el-text { min-width:4em; }
.analysis-summary .el-button { margin-left:auto; }
.weak-points { display:flex; gap:8px; flex-wrap:wrap; flex:1; min-width:0; }
.weak-points .el-tag { max-width:100%; font-size:var(--el-font-size-base); height:28px; }
.analysis .el-tag--warning { --el-tag-text-color:#955109; }
.analysis .el-tag--info { --el-tag-text-color:var(--el-text-color-regular); }
.weak-points :deep(.el-tag__content) { overflow:hidden; text-overflow:ellipsis; }
.focus-section :deep(.el-textarea:has(.el-input__count)) { margin-bottom:10px; }
.ai-type-grid label { display:flex; gap:8px; align-items:center; white-space:nowrap; }
.ai-paper-form .is-warning, .generation-error { color:#a04a0c; }
.generation-error { text-align:left; margin-bottom:10px; }
@media (max-width:820px) {
  .ai-paper-grid, .ai-type-grid { grid-template-columns:repeat(2,minmax(0,1fr)); }
  .weak-points { order:1; flex-basis:100%; }
}
@media (max-width:510px) {
  .ai-paper-form { padding:4px 0; }
  .ai-type-grid { grid-template-columns:minmax(0,1fr); }
  .ai-paper-grid { gap:10px; }
  .focus-section .el-segmented { width:100%; }
}
@media (max-width:390px) {
  :global(.ai-paper-dialog.el-dialog) { max-width:calc(100vw - 16px); --el-dialog-padding-primary:12px; }
}
</style>
