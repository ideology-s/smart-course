<script setup lang="ts">
import { computed, inject, reactive, ref } from 'vue'
import { generateAiPaper } from '../../api/papers'
import { authState } from '../../stores/authStorage'
import KnowledgeTagInput from './KnowledgeTagInput.vue'

const emit = defineEmits<{ close: []; done: [] }>()
const showTeacherToast = inject<(message: string) => void>('showTeacherToast')
const aiPaperGenerating = ref(false)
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

const aiPaperQuestionTotal = computed(() => aiPaperForm.singleCount + aiPaperForm.multipleCount + aiPaperForm.fillCount + aiPaperForm.shortCount)
const aiPaperDifficultyTotal = computed(() => aiPaperForm.easyRatio + aiPaperForm.mediumRatio + aiPaperForm.hardRatio)

const submitAiPaper = async () => {
  const createdBy = authState.user?.id
  if (!createdBy || aiPaperGenerating.value) return
  if (aiPaperQuestionTotal.value <= 0) {
    showTeacherToast?.('请至少设置 1 道题')
    return
  }
  if (aiPaperDifficultyTotal.value !== 100) {
    showTeacherToast?.('难度比例合计需要等于 100%')
    return
  }

  aiPaperGenerating.value = true
  try {
    await generateAiPaper({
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
        easy: Number(aiPaperForm.easyRatio) / 100,
        medium: Number(aiPaperForm.mediumRatio) / 100,
        hard: Number(aiPaperForm.hardRatio) / 100,
      },
      knowledgeNodeIds: [...aiPaperForm.knowledgeNodeIds],
      createdBy,
    })
    emit('done')
    showTeacherToast?.('已生成试卷，请核对后发布')

} catch (error: unknown) {
    const backendMessage =
      (error as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      (error as { message?: string })?.message ||
      '生成失败，请检查题库数量或使用规则组卷'
    showTeacherToast?.(backendMessage)
  } finally {
    aiPaperGenerating.value = false
  }
}

</script>

<template>
    <el-dialog :model-value="true" title="AI 组卷" @close="emit('close')" style="margin-block:auto" align-center width="920px" class="exam-dialog ai-paper-dialog">
      <el-form class="ai-paper-form" label-position="top">
        <div class="ai-paper-grid">
          <el-form-item label="试卷名称">
            <el-input v-model="aiPaperForm.title" placeholder="Python 基础测验" />
          </el-form-item>
          <el-form-item label="题目总数">
            <el-input-number :model-value="aiPaperQuestionTotal" :min="0" disabled controls-position="right" />
          </el-form-item>
          <el-form-item label="时长（分钟）">
            <el-input-number v-model="aiPaperForm.durationMinutes" :min="10" :max="240" controls-position="right" />
          </el-form-item>
          <el-form-item label="总分">
            <el-input-number v-model="aiPaperForm.totalScore" :min="10" :max="200" controls-position="right" />
          </el-form-item>
        </div>

        <section class="ai-paper-section">
          <div class="ai-section-title">
            <strong>题目类型</strong>
            <span>优先覆盖更多知识点</span>
          </div>
          <div class="ai-type-grid">
            <label><span>单选题</span><el-input-number v-model="aiPaperForm.singleCount" :min="0" :max="50" controls-position="right" /></label>
            <label><span>多选题</span><el-input-number v-model="aiPaperForm.multipleCount" :min="0" :max="50" controls-position="right" /></label>
            <label><span>填空题</span><el-input-number v-model="aiPaperForm.fillCount" :min="0" :max="50" controls-position="right" /></label>
            <label><span>简答题</span><el-input-number v-model="aiPaperForm.shortCount" :min="0" :max="50" controls-position="right" /></label>
          </div>
        </section>

        <section class="ai-paper-section">
          <div class="ai-section-title">
            <strong>难度比例</strong>
            <span :class="{ 'is-warning': aiPaperDifficultyTotal !== 100 }">当前合计 {{ aiPaperDifficultyTotal }}%，需要等于 100%。</span>
          </div>
          <div class="ai-type-grid difficulty-ratio-grid">
            <label><span>简单</span><el-input-number v-model="aiPaperForm.easyRatio" :min="0" :max="100" controls-position="right" /><em>%</em></label>
            <label><span>中等</span><el-input-number v-model="aiPaperForm.mediumRatio" :min="0" :max="100" controls-position="right" /><em>%</em></label>
            <label><span>困难</span><el-input-number v-model="aiPaperForm.hardRatio" :min="0" :max="100" controls-position="right" /><em>%</em></label>
          </div>
        </section>

        <section class="ai-paper-section">
          <div class="ai-section-title">
            <strong>知识点</strong>
            <span>留空则从全课程选题</span>
          </div>
          <KnowledgeTagInput v-model="aiPaperForm.knowledgeNodeIds" placeholder="请选择知识点范围" />
        </section>
      </el-form>
      <template #footer>
        <el-button @click="emit('close')">取消</el-button>
        <el-button type="primary" :loading="aiPaperGenerating" :disabled="aiPaperQuestionTotal <= 0 || aiPaperDifficultyTotal !== 100" @click="submitAiPaper">生成试卷</el-button>
      </template>
    </el-dialog>
</template>
<style scoped>
.ai-paper-form { padding: 10px; }
.ai-paper-grid, .ai-type-grid { display:grid; gap:16px; grid-template-columns:repeat(4,minmax(0,1fr)); }
.ai-paper-grid :deep(.el-input-number), .ai-type-grid :deep(.el-input-number) { width:100%; }
.ai-paper-section { padding: 16px 0; border-top:1px solid #e0e9e7; }
.ai-section-title { display:flex; gap:16px; margin:0 0 12px; }
.ai-type-grid label { display:flex; gap:8px; align-items:center; white-space:nowrap; }
.is-warning { color:#a04a0c; }
</style>
