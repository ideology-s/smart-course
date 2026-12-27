<script setup lang="ts">
import { onMounted, ref } from 'vue'
import {
  CircleCheckFilled,
  StarFilled,
  Timer,
  TrendCharts,
} from '@element-plus/icons-vue'
import { getStudentReport } from '../../api/student'
import type { StudentReport } from '../../api/student'

const loading = ref(true)
const report = ref<StudentReport | null>(null)

async function fetchReport() {
  loading.value = true
  try {
    const res = await getStudentReport()
    report.value = res.data
  } catch {
    // handled by interceptor
  } finally {
    loading.value = false
  }
}

function formatDate(dateStr: string): string {
  if (!dateStr) return ''
  return dateStr.replace('T', ' ').substring(0, 16)
}

onMounted(fetchReport)

const overviewItems = [
  { label: '任务完成率', key: 'completionRate', suffix: '%', helper: (r: StudentReport) => `已完成 ${r.completedTasks}/${r.totalTasks} 项`, icon: CircleCheckFilled, tone: 'success' },
  { label: '平均成绩', key: 'averageScore', suffix: '', helper: () => '加权平均分', icon: StarFilled, tone: 'warning' },
  { label: '学习时长', key: 'studyHours', suffix: 'h', helper: () => '视频观看累计', icon: Timer, tone: 'primary' },
  { label: '所属班级课程', key: 'classCount', suffix: ' 个', helper: (r: StudentReport) => `已批改 ${r.gradedCount} 次`, icon: TrendCharts, tone: 'primary' },
]
</script>

<template>
  <section class="report-page">
    <header class="report-header">
      <div class="header-copy">
        <h1>个人学习报告</h1>
        <p>汇总本阶段学习参与、任务完成、成绩变化与学习时长。</p>
      </div>

      <div v-if="report" class="report-meta-card">
        <div>
          <strong>学习报告</strong>
          <span>生成时间：{{ formatDate(report.generatedAt) }}</span>
        </div>
      </div>
    </header>

    <div v-if="loading" class="loading-state">加载中...</div>

    <section v-else-if="report" class="overview-grid" aria-label="学习概览">
      <article v-for="item in overviewItems" :key="item.label" class="overview-card">
        <div class="metric-icon" :class="item.tone">
          <el-icon :size="22"><component :is="item.icon" /></el-icon>
        </div>
        <div class="metric-content">
          <span>{{ item.label }}</span>
          <strong>{{ (report as any)[item.key] }}{{ item.suffix }}</strong>
          <p>{{ item.helper(report) }}</p>
        </div>
      </article>
    </section>

    <section v-if="report" class="report-detail-panel">
      <h3>学习概况</h3>
      <div class="detail-grid">
        <div class="detail-item">
          <span class="detail-label">总任务数</span>
          <span class="detail-value">{{ report.totalTasks }}</span>
        </div>
        <div class="detail-item">
          <span class="detail-label">已完成</span>
          <span class="detail-value">{{ report.completedTasks }}</span>
        </div>
        <div class="detail-item">
          <span class="detail-label">完成率</span>
          <span class="detail-value">{{ report.completionRate }}%</span>
        </div>
        <div class="detail-item">
          <span class="detail-label">平均分</span>
          <span class="detail-value">{{ report.averageScore }}</span>
        </div>
        <div class="detail-item">
          <span class="detail-label">学习时长</span>
          <span class="detail-value">{{ report.studyHours }}h</span>
        </div>
        <div class="detail-item">
          <span class="detail-label">所属班级课程</span>
          <span class="detail-value">{{ report.classCount }}</span>
        </div>
      </div>
    </section>
  </section>
</template>

<style scoped>
.report-page {
  --page-primary: #1a62ff;
  --page-success: #00c48c;
  --page-warning: #ff7d00;
  --page-danger: #f53f3f;
  --page-text: #1d2129;
  --page-regular: #4e5969;
  --page-muted: #86909c;
  --page-border: #f2f3f5;

  flex: 1;
  width: 100%;
  max-width: 1400px;
  height: 100%;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.report-header,
.overview-card,
.report-empty-panel {
  border: 1px solid var(--page-border);
  border-radius: 20px;
  background: var(--bg-white);
  box-shadow: var(--card-shadow);
}

.report-header {
  display: grid;
  grid-template-columns: minmax(280px, 1fr) 360px;
  gap: 24px;
  align-items: center;
  padding: 24px 32px;
}

.header-copy h1 {
  margin: 0 0 8px;
  color: var(--page-text);
  font-size: 22px;
  font-weight: 700;
}

.header-copy p {
  margin: 0;
  color: var(--page-muted);
  font-size: 14px;
  line-height: 1.6;
}

.report-meta-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 16px;
  border-radius: 16px;
  background: #f7f8fa;
}

.report-meta-card strong,
.report-meta-card span {
  display: block;
}

.report-meta-card strong {
  color: var(--page-text);
  font-size: 14px;
}

.report-meta-card span {
  margin-top: 5px;
  color: var(--page-muted);
  font-size: 12px;
}

.report-meta-card button {
  height: 38px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 0 16px;
  color: white;
  border: 0;
  border-radius: 10px;
  background: var(--page-primary);
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
}

.overview-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.overview-card {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 18px 20px;
}

.metric-icon {
  width: 44px;
  height: 44px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
}

.metric-icon.primary {
  color: var(--page-primary);
  background: #f0f4ff;
}

.metric-icon.success {
  color: var(--page-success);
  background: #e6fff7;
}

.metric-icon.warning {
  color: var(--page-warning);
  background: #fff7e8;
}

.metric-content span {
  color: var(--page-muted);
  font-size: 13px;
}

.metric-content strong {
  display: block;
  margin-top: 5px;
  color: var(--page-text);
  font-size: 24px;
  line-height: 1;
}

.metric-content p {
  margin: 6px 0 0;
  color: var(--page-regular);
  font-size: 12px;
}

.report-empty-panel {
  flex: 1;
  min-height: 280px;
  display: grid;
  place-content: center;
  gap: 16px;
  text-align: right;
}

.report-empty-panel strong {
  color: var(--page-text);
  font-size: 17px;
}

.report-empty-panel span {
  max-width: 520px;
  color: var(--page-muted);
  font-size: 14px;
  line-height: 1.7;
  text-align: center;
}

.loading-state {
  text-align: center; padding: 60px 20px; color: var(--page-muted); font-size: 14px;
}

.report-detail-panel {
  background: var(--page-bg); border-radius: 18px; padding: 28px;
  border: 1px solid var(--page-border);
}
.report-detail-panel h3 { margin: 0 0 20px; font-size: 17px; font-weight: 700; color: var(--page-text); }

.detail-grid {
  display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 16px;
}
.detail-item {
  display: flex; flex-direction: column; gap: 6px;
  padding: 16px; background: #F7F8FA; border-radius: 12px;
}
.detail-label { font-size: 13px; color: var(--page-muted); }
.detail-value { font-size: 20px; font-weight: 700; color: var(--page-text); }

@media (max-width: 860px) {
  .overview-grid {
    grid-template-columns: 1fr;
  }

  .report-header {
    padding: 20px;
  }

  .report-meta-card {
    flex-direction: column;
    align-items: stretch;
  }

  .trend-chart {
    gap: 18px;
  }
}
</style>
