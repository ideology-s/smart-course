<script setup lang="ts">
import { computed } from 'vue'
import { displayAnswer, readQuestionFields, stripOption, type QuestionSource } from './questionData'
import QuestionStem from '../shared/QuestionStem.vue'
import { useCourseKnowledge } from '../../stores/knowledgeHub'

const props = defineProps<{
  question: QuestionSource & { stem: string; analysis?: string; knowledgeNodeIds?: number[]; knowledgeNodeNames?: string[] }
  answers: boolean
  tags?: boolean
}>()
const { knowledgeNames } = useCourseKnowledge()
const fields = computed(() => readQuestionFields(props.question))
const names = computed(() => props.question.knowledgeNodeNames?.length
  ? props.question.knowledgeNodeNames : knowledgeNames(props.question.knowledgeNodeIds ?? []))
</script>

<template>
  <div class="question-read">
    <QuestionStem :stem="question.stem" />
    <div v-if="tags" class="read-tags">知识点　{{ names.join('、') || '待补充' }}</div>
    <div v-if="fields.type === 'single' || fields.type === 'multiple'" class="options">
      <div v-for="(option, i) in fields.options" :key="i"><b>{{ String.fromCharCode(65 + i) }}.</b> {{ stripOption(option, i) }}</div>
    </div>
    <div v-if="answers" class="reference">
      <div><strong>参考答案</strong>{{ displayAnswer(question) || '未提供' }}</div>
      <div v-if="question.analysis"><strong>{{ ['coding', 'short'].includes(fields.type) ? '评分要点' : '答案解析' }}</strong>{{ question.analysis }}</div>
    </div>
  </div>
</template>

<style scoped>
.question-read { color: #1b323b; font-size: 15px; min-width: 0; }
.read-tags { margin-top: 6px; font-size: 12px; line-height: 1.7; color: #647c83; }
.options { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(310px,100%),1fr)); gap: 7px 22px; margin-top:12px; }
.options > div { font: 14px/1.6 Consolas, 'Microsoft Yahei', monospace; white-space:pre-wrap; overflow-wrap:anywhere; color:#39555a; }
.options b { color:#253e40; }
.reference { border-left: 3px solid #479987; margin-top: 12px; background: #f2f8f6; padding: 11px 14px; line-height:1.7; font-size:14px; }
.reference > div { white-space: pre-wrap; overflow-wrap:anywhere; }
.reference strong { color:#146755; margin-right:16px; }
</style>
