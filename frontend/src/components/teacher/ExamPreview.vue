<script setup lang="ts">
import { computed, ref } from 'vue'
import QuestionRead from './QuestionRead.vue'
import PaperKnowledgeCoverage from './PaperKnowledgeCoverage.vue'
import { typeName } from './questionData'
import { groups, sumScore, type PaperRow } from './paperEditor'

const props = defineProps<{
  rows: PaperRow[]
  title: string
  minutes: number
  instructions?: string
  paperId?: number
  publishable?: boolean
}>()
const emit = defineEmits<{ close: []; publish: [] }>()
const answers = ref(false)
const sections = computed(() => groups(props.rows))
</script>

<template>
  <el-dialog :model-value="true" title="试卷预览" width="1000px" style="margin-block:auto" align-center @close="emit('close')">
    <article class="paper-preview">
      <h2>{{ title }}</h2>
      <div class="subhead">共 {{ rows.length }} 题　总分 {{ sumScore(rows) }} 分　考试时长 {{ minutes }} 分钟</div>
      <p v-if="instructions">{{ instructions }}</p>
      <PaperKnowledgeCoverage v-if="paperId && answers" :paper-id="paperId" />
      <section v-for="group in sections" :key="group.start">
        <h3>{{ typeName(group.type) }} <small>共 {{ group.rows.length }} 题，{{ sumScore(group.rows) }} 分</small></h3>
        <div v-for="(row, index) in group.rows" :key="row.id" class="printed-question" :data-question-id="row.id">
          <b>{{ index + group.start + 1 }}.</b>
          <QuestionRead :question="row" :answers="answers" :tags="answers" />
          <span>{{ row.questionScore }} 分</span>
        </div>
      </section>
    </article>
    <template #footer>
      <div class="sc-head">
        <el-switch v-model="answers" active-text="教师视图（答案与解析）" inactive-text="学生预览" />
        <div class="sc-tools">
          <el-button @click="emit('close')">关闭预览</el-button>
          <el-button v-if="publishable" type="primary" @click="emit('publish')">发布考试</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.paper-preview { color:#223e45; padding: 8px 34px 12px; }
.paper-preview h2 { text-align:center; font-size:23px; letter-spacing:1px; margin:8px 0 14px; }
.paper-preview p { line-height:1.7; white-space:pre-wrap; overflow-wrap:anywhere; }
.subhead { text-align:center; color:#62777b; padding-bottom:18px; border-bottom:1px solid #dae4e3; }
h3 { margin: 24px 0 10px; }
h3 small { color:#62777b; margin-left:8px; font-weight:400; font-size:14px; }
.printed-question { display:grid; grid-template-columns:28px minmax(0,1fr) auto; padding:12px 0; gap:6px; line-height:1.75; align-items:start; }
.printed-question span { color:#526870; font-size:14px; }
</style>
