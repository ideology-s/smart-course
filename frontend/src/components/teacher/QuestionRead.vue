<script setup lang="ts">
import { computed } from 'vue'
import { readQuestionFields, stripOption, type QuestionSource } from './questionData'
import QuestionStem from '../shared/QuestionStem.vue'

const props = defineProps<{ question: QuestionSource & { stem: string } }>()
const fields = computed(() => readQuestionFields(props.question))
</script>

<template>
  <div class="question-read">
    <QuestionStem :stem="question.stem" />
    <div v-if="fields.type === 'single' || fields.type === 'multiple'" class="options">
      <div v-for="(option, i) in fields.options" :key="i"><b>{{ String.fromCharCode(65 + i) }}.</b> {{ stripOption(option, i) }}</div>
    </div>
  </div>
</template>

<style scoped>
.question-read { color: #1b323b; font-size: 15px; min-width: 0; }
.options { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(310px,100%),1fr)); gap: 7px 22px; margin-top:12px; }
.options > div { font: 14px/1.6 Consolas, 'Microsoft Yahei', monospace; white-space:pre-wrap; overflow-wrap:anywhere; color:#39555a; }
.options b { color:#253e40; }
</style>
