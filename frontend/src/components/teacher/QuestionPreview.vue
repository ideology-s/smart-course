<script setup lang="ts">
import QuestionContent from './QuestionContent.vue'
import type { QuestionSource } from './questionData'

defineProps<{ question: QuestionSource & { stem: string }; ordinal: number }>()
const emit = defineEmits<{ close: [] }>()
</script>

<template>
  <el-dialog :model-value="true" title="题目预览" width="760px" align-center style="margin-block:auto" @close="emit('close')">
    <template #header><span class="sr-only">题目预览</span></template>
    <QuestionContent class="preview-body" :question="question" :ordinal="ordinal" />
    <template v-if="$slots.footer" #footer><slot name="footer"/></template>
  </el-dialog>
</template>

<style scoped>
.sr-only { position:absolute; width:1px; height:1px; overflow:hidden; clip-path:inset(50%); }
.preview-body { padding:8px 24px 16px 12px; }
</style>
