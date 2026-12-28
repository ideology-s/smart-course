<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Close, Right } from '@element-plus/icons-vue'
import { getKnowledgeAssociations, type KnowledgeAssociations, type KnowledgeNodeRecord as Node } from '../../../api/knowledge'
import { useCourseKnowledge, chapterTitle } from '../../../stores/knowledgeHub'
import { teaching } from '../../../stores/teaching'
import { neighbors, statusNames } from './graph'

const props = defineProps<{ node: Node; busy: boolean }>()
const emit = defineEmits<{
  close: []; select: [node: Node]; edit: []; manage: []; disable: []; remove: []
  jump: [type: keyof KnowledgeAssociations]
}>()
const { edges, counts, byId } = useCourseKnowledge()
const groups = computed(() => neighbors(props.node.id, edges.value))
const relationLabels = { parent: '父知识点', children: '子知识点', before: '前置知识点', after: '后续知识点', related: '相关知识点' }
const labels = { questions: '关联题目', resources: '教学资源', tasks: '学习任务', papers: '关联试卷' }
const tab = ref('relations')
const category = ref<keyof KnowledgeAssociations>('questions')
const records = ref<KnowledgeAssociations>()
const loading = ref(false)
const failed = ref(false)
let request = 0
async function load() {
  const ticket = ++request
  failed.value = false
  loading.value = true
  records.value = undefined
  try {
    const { data } = await getKnowledgeAssociations(props.node.id)
    if (request === ticket) records.value = data
  } catch {
    if (request === ticket) failed.value = true
  } finally {
    if (request === ticket) loading.value = false
  }
}
watch(() => props.node, (node, previous) => {
  if (node.id !== previous?.id) {
    tab.value = 'relations'
    category.value = 'questions'
  }
  void load()
}, { immediate: true })
</script>

<template>
  <aside class="node-detail" aria-label="知识点详情">
    <header>
      <h2>{{ node.nodeName }}</h2>
      <el-button text circle :icon="Close" aria-label="收起详情" title="收起详情" @click="emit('close')" />
    </header>
    <div class="detail-body">
      <p class="meta">{{ node.nodeCode }} · {{ node.difficulty }} · {{ statusNames[node.status] }}</p>
      <p class="chapter">{{ node.catalogNodeId ? chapterTitle(node.catalogNodeId) : '待补充章节' }}</p>
      <p v-if="node.description" class="description">{{ node.description }}</p>
      <section class="counts" aria-label="教学关联统计">
        <button v-for="(name, key) in labels" :key="key" :data-jump="key" :title="'前往' + name" @click="emit('jump', key)">
          <b>{{ records?.[key].length ?? counts[node.id]?.[key] ?? '—' }}</b>{{ name }}
        </button>
      </section>
      <el-tabs v-model="tab">
        <el-tab-pane label="知识关系" name="relations">
          <dl>
            <template v-for="(title, key) in relationLabels" :key="key">
              <dt>{{ title }}</dt>
              <dd>
                <template v-for="id in groups[key]" :key="id">
                  <button v-if="byId.has(id)" :title="byId.get(id)?.nodeCode" @click="emit('select', byId.get(id)!)">
                    {{ byId.get(id)?.nodeName }}
                  </button>
                </template>
                <span v-if="!groups[key].length">无</span>
              </dd>
            </template>
          </dl>
        </el-tab-pane>
        <el-tab-pane label="关联内容" name="usage">
          <div class="kinds">
            <button v-for="(name, key) in labels" :key="key" :aria-pressed="category === key" @click="category = key">
              {{ name.slice(-2) }}
            </button>
          </div>
          <div v-if="failed" role="alert">关联内容加载失败 <el-button link type="primary" @click="load">重试</el-button></div>
          <div v-else-if="loading" role="status">正在加载关联内容…</div>
          <template v-else>
            <div v-if="!records?.[category].length" role="status">暂无{{ labels[category] }}</div>
            <button v-for="item in records?.[category]" :key="item.kind + '-' + item.id" class="item" @click="emit('jump', category)">
              {{ item.title || labels[category] + ' #' + item.id }}
            </button>
            <el-button link type="primary" @click="emit('jump', category)">前往{{ labels[category] }}<el-icon><Right /></el-icon></el-button>
          </template>
        </el-tab-pane>
      </el-tabs>
    </div>
    <footer v-if="teaching.course?.canEdit" class="sc-tools">
      <el-button type="primary" plain @click="emit('edit')">编辑知识点</el-button>
      <el-button @click="emit('manage')">管理关系</el-button>
      <el-button v-if="node.status !== 'DISABLED'" text :disabled="busy" @click="emit('disable')">停用</el-button>
      <el-button text type="danger" :disabled="busy" @click="emit('remove')">删除</el-button>
    </footer>
  </aside>
</template>

<style scoped>
.node-detail { display: flex; flex-direction: column; min-height: 0; background: white; border-left: 1px solid var(--kg-line); font-size: 14px }
header { padding: 16px 12px 0 18px; display: flex; justify-content: space-between; align-items: flex-start; gap: 10px }
h2 { margin: 3px 0; font-size: 18px; line-height: 1.4; overflow-wrap: anywhere; max-height: 5.6em; overflow: auto }
.detail-body { flex: 1; overflow: auto; padding: 0 18px 16px; scrollbar-width: thin; scrollbar-color: #bed2d1 transparent }
p { margin: 0; line-height: 1.65; overflow-wrap: anywhere }
.meta, .chapter { font-size: 13px; color: #526e74 }
.meta { margin: 2px 0 }
.description { margin: 12px 0 16px }
button:not(.el-button) { color: #086d62; padding: 0; border: 0; background: transparent; font-size: 13px; overflow-wrap: anywhere }
button:not(.el-button):hover { text-decoration: underline; text-underline-offset: 3px }
.counts { display: grid; grid-template-columns: repeat(4, 1fr); margin: 0 -4px 10px; background: #f1f8f7; border-radius: 6px; padding: 12px 2px }
.counts button:not(.el-button) { font-size: 12px }
b { display: block; font-size: 18px; font-weight: 600; margin-bottom: 4px }
dl { margin: 0; display: grid; grid-template-columns: 78px 1fr; row-gap: 14px; font-size: 13px; line-height: 1.65; color: #546b71 }
dd { margin: 0; display: flex; gap: 6px 12px; flex-wrap: wrap }
dd button { text-align: left }
.kinds { display: flex; gap: 6px; margin-bottom: 12px }
.kinds button:not(.el-button) { color: #486367; border-radius: 5px; padding: 6px 0; flex: 1 }
.kinds button[aria-pressed=true]:not(.el-button) { color: #087267; background: #e6f6f1; font-weight: 600 }
.item { text-align: left; display: block; line-height: 1.55; margin-bottom: 12px }
[role=alert], [role=status] { color: #546b71; font-size: 13px; padding: 10px 0 16px }
footer { padding: 12px 16px; border-top: 1px solid var(--kg-line); justify-content: space-between; gap: 5px }
footer .el-button { padding: 6px }
</style>
