<script setup lang="ts">
import TablePagination from '../../TablePagination.vue'
import KnowledgeTags from '../../KnowledgeTags.vue'
import { useListTable } from '../../../composables/useListTable'
import { computed, ref, watch } from 'vue'
import { chapterTitle, useCourseKnowledge } from '../../../stores/knowledgeHub'
import { teaching } from '../../../stores/teaching'
import type { KnowledgeNodeRecord as Node } from '../../../api/knowledge'
import { statusNames } from './graph'

const props = defineProps<{ rows: Node[]; busy: boolean; selected?: number }>()
const page = defineModel<number>('page', { required: true })
const emit = defineEmits<{ edit: [node: Node]; select: [node: Node]; disable: [nodes: Node[]] }>()
const { counts, edges } = useCourseKnowledge()
const perPage = defineModel<number>('pageSize', { required: true })
const batch = ref<Node[]>([])
const shown = computed(() => props.rows.slice((page.value - 1) * perPage.value, page.value * perPage.value))
watch(() => props.rows.length, size => { page.value = Math.min(page.value, Math.max(1, Math.ceil(size / perPage.value))) }, { immediate: true })
useListTable(shown)
const prerequisites = computed(() => {
  const incoming = new Map<number, number>()
  for (const edge of edges.value) {
    if (edge.relationType === 'PREREQUISITE') incoming.set(edge.targetNodeId, (incoming.get(edge.targetNodeId) ?? 0) + 1)
  }
  return incoming
})
</script>

<template>
  <div class="node-table">
    <el-table ref="listTable" class="teacher-table" :data="shown" :current-row-key="selected" highlight-current-row row-key="id" height="100%"
      empty-text="没有匹配的知识点" @selection-change="batch = $event">
      <el-table-column v-if="teaching.course?.canEdit" type="selection" width="42" :selectable="(n: Node) => n.status !== 'DISABLED'" />
      <el-table-column label="编码" prop="nodeCode" width="112" show-overflow-tooltip />
      <el-table-column label="知识点名称" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">
          <el-link class="node-name" type="primary" href="#" role="button" underline="never"
            @click.prevent="emit('select', row)" @keydown.space.prevent="emit('select', row)">
            <KnowledgeTags :items="[row.nodeName]"/>
          </el-link>
        </template>
      </el-table-column>
      <el-table-column label="所属章节" min-width="150" show-overflow-tooltip>
        <template #default="{ row }">{{ row.catalogNodeId ? chapterTitle(row.catalogNodeId) : '待核对' }}</template>
      </el-table-column>
      <el-table-column label="难度" prop="difficulty" width="78" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.difficulty" size="small"
            :type="row.difficulty==='综合'?'danger':row.difficulty==='进阶'?'warning':row.difficulty==='基础'?'primary':'success'">
            {{ row.difficulty }}
          </el-tag>
          <template v-else>—</template>
        </template>
      </el-table-column>
      <el-table-column label="前置" align="right" width="65">
        <template #default="{ row }">{{ prerequisites.get(row.id) ?? 0 }}</template>
      </el-table-column>
      <el-table-column label="题目" align="right" width="65">
        <template #default="{ row }">{{ counts[row.id]?.questions ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="资源" align="right" width="65">
        <template #default="{ row }">{{ counts[row.id]?.resources ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="88" align="center">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status==='CONFIRMED'?'success':row.status==='DRAFT'?'warning':'info'">
            {{ statusNames[(row as Node).status] }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" :width="teaching.course?.canEdit ? 204 : 88" align="center" fixed="right">
        <template #default="{ row }">
          <el-button type="primary" plain size="small" @click="emit('select', row)">详情</el-button>
          <template v-if="teaching.course?.canEdit">
            <el-button type="primary" plain size="small" @click="emit('edit', row)">编辑</el-button>
            <el-button v-if="row.status !== 'DISABLED'" plain size="small" type="danger" :disabled="busy" @click="emit('disable', [row])">停用</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <footer>
      <el-button v-if="teaching.course?.canEdit" type="danger" plain :disabled="!batch.length || busy" @click="emit('disable', batch)">
        批量停用{{ batch.length ? '（' + batch.length + '）' : '' }}
      </el-button>
      <TablePagination v-model:current-page="page" v-model:page-size="perPage" :page-sizes="[5,10,15,20,50]" :total="rows.length" />
    </footer>
  </div>
</template>

<style scoped>
.node-table { display: grid; grid-template-rows: minmax(0, 1fr) auto; height: 100% }
.node-name, .node-name :deep(.el-link__inner) { max-width: 100%; min-width: 0 }
.node-name:hover :deep(.el-tag) { border-color: var(--el-color-primary) }
footer { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; padding: 14px 18px }
.node-table footer .table-pagination { flex: 1 1 520px; padding: 0; }
</style>
