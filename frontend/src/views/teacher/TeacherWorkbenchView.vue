<script setup lang="ts">
import TablePagination from '../../components/TablePagination.vue'
import { useTablePage } from '../../composables/useTablePage'
import { useListTable } from '../../composables/useListTable'
import { computed, onMounted, ref } from 'vue'
import { ArrowDown, Plus } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { getDashboardOverview, type DashboardOverview } from '../../api/teacherDashboard'
import { teaching } from '../../stores/teaching'

const router = useRouter()
const dashboard = ref<DashboardOverview>()
const failed = ref(false)
const filter = ref('')
const filtered = computed(() => (dashboard.value?.recentTasks || []).filter(t => !filter.value || t.status === filter.value))
async function load() {
  failed.value = false
  try {
    dashboard.value = (await getDashboardOverview({classId:teaching.classId || undefined, semester:teaching.semester || undefined})).data
  } catch { failed.value = true }
}
onMounted(load)
const actions = [
  { label: '上传资源', path: '/teacher/resources?action=upload' },
  { label: '创建试卷', path: '/teacher/exams/compose' },
  { label: '创建教学班', path: '/teacher/classes?action=create' },
]
const repeatedNames = computed(() => {
  const seen = new Set<string>()
  const duplicates = new Set<string>()
  for (const item of teaching.classes) {
    if (seen.has(item.className)) duplicates.add(item.className)
    seen.add(item.className)
  }
  return duplicates
})
const {page,pageSize,visibleRows}=useTablePage(()=>filtered.value)
useListTable(page, pageSize, filtered)
</script>
<template>
  <section class="sc-page list-page">
    <header class="sc-head">
      <h1>教学工作台</h1>
      <div class="sc-tools">
        <el-dropdown trigger="click" @command="router.push($event)">
          <el-button text>更多操作<el-icon class="el-icon--right"><ArrowDown /></el-icon></el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item v-for="action in actions" :key="action.path" :command="action.path">
                {{ action.label }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button @click="router.push('/teacher/grades')">查看成绩</el-button>
        <el-button type="primary" :icon="Plus" @click="router.push('/teacher/tasks?action=publish')">发布任务</el-button>
      </div>
    </header>
    <template v-if="dashboard">
      <div class="overview sc-panel">
        <div v-for="k in dashboard.kpiCards" :key="k.label">
          <span>{{k.label}}</span>
          <strong>{{k.value}}<small>{{k.unit}}</small>
            <small v-if="k.expected" class="fraction" title="本周一至周日截止的任务，按已提交人次与应交人次计算">{{ k.submitted }} / {{ k.expected }} 人次</small>
          </strong>
        </div>
      </div>
      <section class="sc-panel list-stack">
        <div class="sc-head"><h2>教学任务</h2>
          <el-radio-group aria-label="按任务状态筛选" v-model="filter" @change="page=1">
            <el-radio-button value="">全部</el-radio-button>
            <el-radio-button value="待批改">待批改 {{dashboard.todoCount}}</el-radio-button>
            <el-radio-button value="待发布">待发布 {{dashboard.readyCount}}</el-radio-button>
          </el-radio-group>
        </div>
        <el-table ref="listTable" class="teacher-table list-table" height="100%" scrollbar-always-on :data="visibleRows" empty-text="当前范围暂无教学任务" row-key="id">
          <el-table-column prop="title" label="任务名称" min-width="185" show-overflow-tooltip/>
          <el-table-column v-if="!teaching.classId" label="教学班" min-width="156" show-overflow-tooltip>
            <template #default="{ row }">
              {{ row.className }}<span v-if="!teaching.semester && repeatedNames.has(row.className)"> · {{ row.semester }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="deadline" label="截止时间" width="156"/>
          <el-table-column label="提交人数" width="100"><template #default="{row}">{{row.submitted}} / {{row.total}}</template></el-table-column>
          <el-table-column label="提交率" min-width="120"><template #default="{row}"><el-progress v-if="row.rate!==null" :percentage="row.rate" :stroke-width="6" color="#128577"/><span v-else>暂无成员</span></template></el-table-column>
          <el-table-column label="状态" width="92" align="center">
            <template #default="{row}">
              <el-tag size="small" :type="row.status==='待批改'?'warning':row.status==='待发布'?'primary':'info'">{{row.status}}</el-tag>
            </template>
          </el-table-column>
          <el-table-column width="108" label="操作" align="center" fixed="right"><template #default="{row}"><el-button plain size="small" type="primary" @click="router.push('/teacher/tasks/'+row.id+'/submissions')">查看提交</el-button></template></el-table-column>
        </el-table>
        <TablePagination v-model:current-page="page" v-model:page-size="pageSize" :total="filtered.length"/>
      </section>
    </template>
    <el-result v-else-if="failed" icon="warning" title="无法获取教学数据"><template #extra><el-button @click="load">重新加载</el-button></template></el-result>
    <el-skeleton v-else animated />
  </section>
</template>
<style scoped>
.overview {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  padding: 20px 0;
}
.overview > div {
  padding: 0 clamp(16px, 2vw, 32px);
  color: #49616a;
  font-size: 14px;
}
.overview > div + div { border-left: 1px solid #e2ebe9 }
.overview strong {
  display: block;
  margin-top: 4px;
  font-size: 26px;
  font-weight: 600;
  color: #183534;
}
.overview .fraction { margin-left: 12px; white-space: nowrap }
.overview small { margin-left: 5px; color: #526368; font-size: 14px; font-weight: 400 }
:deep(.el-table__body .el-table__cell) { padding: 12px 0 }
:deep(.el-progress__text) { font-size: 14px !important; color: #34474f }
@media (max-width: 740px) {
  .overview { grid-template-columns: repeat(2, 1fr); row-gap: 16px }
  .overview > div:nth-child(odd) { border: none }
  .sc-tools { gap: 6px }
}
</style>
