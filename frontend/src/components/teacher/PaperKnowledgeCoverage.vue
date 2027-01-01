<script setup lang="ts">
import { ref, watch } from 'vue'
import { ArrowDown } from '@element-plus/icons-vue'
import { getPaperCoverage, type PaperCoverage } from '../../api/papers'
import { chapterTitle } from '../../stores/knowledgeHub'

const props = defineProps<{ paperId: number }>()
const coverage = ref<PaperCoverage>()
const failed = ref(false)
const expanded = ref(false)
async function load() {
  const id = props.paperId
  expanded.value = false
  failed.value = false
  coverage.value = undefined
  try {
    const { data } = await getPaperCoverage(id)
    if (props.paperId === id) coverage.value = data
  } catch {
    if (props.paperId === id) failed.value = true
  }
}
watch(() => props.paperId, load, { immediate: true })
</script>

<template>
  <section class="coverage">
    <div v-if="failed" role="alert">知识点加载失败 <el-button link type="primary" @click="load">重试</el-button></div>
    <el-skeleton v-else-if="!coverage" animated aria-label="正在加载知识点">
      <template #template><el-skeleton-item variant="text" style="width: 32%" /></template>
    </el-skeleton>
    <template v-else>
      <div class="coverage-head">
        <strong>知识点覆盖</strong>
        <span>{{ coverage.knowledgeCount }} 个知识点 · {{ coverage.chapterIds.length }} 个章节</span>
        <span v-if="coverage.unlinkedQuestionCount" class="warning">未关联有效知识点 {{ coverage.unlinkedQuestionCount }} 题</span>
        <el-button v-if="coverage.nodes.length || coverage.chapterIds.length" link type="primary"
          :aria-expanded="expanded" @click="expanded = !expanded">
          {{ expanded ? '收起详情' : '查看详情' }}
          <el-icon class="el-icon--right" :class="{ rotated: expanded }"><ArrowDown /></el-icon>
        </el-button>
      </div>
      <p v-if="!coverage.hasSnapshot" class="warning">旧卷缺少知识点快照，按当前题库展示。发布前请另存新卷。</p>
      <div v-if="expanded" class="coverage-details">
        <p v-if="coverage.chapterIds.length">{{ coverage.chapterIds.map(chapterTitle).join('、') }}</p>
        <div class="nodes">
          <el-tag v-for="item in coverage.nodes" :key="item.id" :title="chapterTitle(item.catalogNodeId)">
            {{ item.nodeName }}{{ item.status === 'DISABLED' ? '（停用）' : '' }} · {{ item.questionCount }} 题
          </el-tag>
        </div>
      </div>
    </template>
  </section>
</template>

<style scoped>
.coverage { padding: 12px 0; color: #52686d; line-height: 1.65; }
.coverage-head { display:flex; flex-wrap:wrap; align-items:center; gap:6px 14px; }
.coverage-head strong { color:#223e45; font-size:15px; }
.coverage-head .el-button { margin-left:auto; }
.rotated { transform:rotate(180deg); }
.coverage-details { margin-top:8px; overflow-wrap:anywhere; }
.coverage p { margin: 6px 0; }
.nodes { display: flex; flex-wrap: wrap; gap: 6px; max-height: 128px; overflow-y: auto; }
.warning { color: #93491b; }
</style>
