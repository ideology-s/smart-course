<script lang="ts">
// 模块级缓存：仅在该成绩页首次进入时自动生成 AI 学情诊断。
// SPA 内二次进入该页不会重跑，浏览器刷新（F5 / 重载）会随模块重载自动重置。
// 顶部右上角的手动刷新按钮仍可强制更新。
let aiRecommendationLoaded = false
</script>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  ChatLineRound,
  DataAnalysis,
  DocumentChecked,
  Loading as LoadingIcon,
  Refresh,
  Search,
  StarFilled,
  TrendCharts,
  MagicStick,
  Download
} from '@element-plus/icons-vue'
import { exportStudentGradeReport, generateStudentLearningRecommendation, getGrades, getGradeSummary } from '../../api/grades'
import { getStudentClasses } from '../../api/classes'
import type { GradeItem, GradeSummary, LearningRecommendation } from '../../api/grades'
import { useUserStore } from '../../stores/user'

type GradeStatus = 'published' | 'reviewing' | 'improving'

interface GradeRecord {
  id: number
  title: string
  course: string
  type: string
  score: number
  average: number
  status: GradeStatus
  submittedAt: string
  feedback: string
  weakPoint: string
}

const userStore = useUserStore()
const loading = ref(false)
const records = ref<GradeRecord[]>([])
const summary = ref<GradeSummary | null>(null)
const aiRecommendation = ref<LearningRecommendation | null>(null)
const aiLoading = ref(false)
const activeClassId = ref<number | null>(null)

const activeCourse = ref('all')
const searchText = ref('')

const courseOptions = [
  { label: '全部课程', value: 'all' },
]

const statusMeta: Record<string, { label: string; className: string }> = {
  published: { label: '已发布', className: 'success' },
  reviewing: { label: '批阅中', className: 'info' },
  improving: { label: '需改进', className: 'warning' },
}

const filteredRecords = computed(() => {
  return records.value.filter((record) => {
    const keyword = searchText.value.trim()
    const matchesSearch =
      keyword === '' ||
      record.title.includes(keyword) ||
      record.course.includes(keyword)

    return matchesSearch
  })
})

const publishedRecords = computed(() => records.value.filter((record) => record.status !== 'reviewing'))
const averageScore = computed(() => {
  if (summary.value) return Number(summary.value.averageScore) || 0
  if (publishedRecords.value.length === 0) return 0
  return Math.round(publishedRecords.value.reduce((total, record) => total + record.score, 0) / publishedRecords.value.length)
})
const bestRecord = computed(() => {
  if (summary.value) return { score: Number(summary.value.maxScore) || 0 }
  if (publishedRecords.value.length === 0) return { score: 0 }
  return publishedRecords.value.reduce((best, record) => (record.score > best.score ? record : best))
})

function mapGrade(item: GradeItem): GradeRecord {
  return {
    id: item.id,
    title: item.taskTitle || `任务 #${item.taskId}`,
    course: '课程',
    type: item.sourceType,
    score: Number(item.score) || 0,
    average: 0,
    status: 'published',
    submittedAt: item.gradedAt ? new Date(item.gradedAt).toLocaleString('zh-CN') : '',
    feedback: '',
    weakPoint: '',
  }
}

async function fetchGrades() {
  const userId = userStore.state.user?.id
  if (!userId) return

  loading.value = true
  try {
    const classRes = await getStudentClasses()
    const activeClass = classRes.data[0]
    if (!activeClass) {
      records.value = []
      summary.value = null
      activeClassId.value = null
      aiRecommendation.value = null
      return
    }
    activeClassId.value = activeClass.id
    const res = await getGrades({ classId: activeClass.id, studentId: userId, page: 1, pageSize: 50 })
    records.value = res.data.records.map((item) => ({ ...mapGrade(item), course: activeClass.className }))

    try {
      const summaryRes = await getGradeSummary(activeClass.id)
      summary.value = summaryRes.data
    } catch {
      // summary is optional
    }
  } catch {
    // error handled by interceptor
  } finally {
    loading.value = false
  }
  // 仅首次进入页面时自动请求 AI 学情诊断
  if (!aiRecommendationLoaded) {
    aiRecommendationLoaded = true
    void fetchLearningRecommendation()
  }
}

onMounted(() => {
  fetchGrades()
})

async function fetchLearningRecommendation() {
  const userId = userStore.state.user?.id
  const classId = activeClassId.value
  if (!userId || !classId) return
  aiLoading.value = true
  try {
    const res = await generateStudentLearningRecommendation({ classId, studentId: userId })
    aiRecommendation.value = normalizeLearningRecommendation(res.data)
  } catch {
    aiRecommendation.value = null
  } finally {
    aiLoading.value = false
  }
}

const downloadBlobResponse = (response: { data: Blob; headers?: Record<string, string> }, fallbackFilename: string) => {
  const disposition = response.headers?.['content-disposition'] || response.headers?.['Content-Disposition'] || ''
  const filenameMatch = /filename\*=UTF-8''([^;]+)|filename="?([^";]+)"?/i.exec(disposition)
  const filename = filenameMatch?.[1] ? decodeURIComponent(filenameMatch[1]) : filenameMatch?.[2] || fallbackFilename
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

async function handleExportGrades() {
  const userId = userStore.state.user?.id
  const classId = activeClassId.value
  if (!userId || !classId) return
  const response = await exportStudentGradeReport({ classId, studentId: userId })
  downloadBlobResponse(response, 'student-grades.csv')
}
function normalizeLearningRecommendation(value: Partial<LearningRecommendation> | null | undefined): LearningRecommendation {
  return {
    summary: String(value?.summary || '暂未生成学习概述'),
    priority: String(value?.priority || '建议结合成绩、任务反馈和课程资料安排复习。'),
    weakPoints: Array.isArray(value?.weakPoints) ? value.weakPoints.map(String) : [],
    resources: Array.isArray(value?.resources) ? value.resources.map((item) => ({
      resourceId: item.resourceId,
      title: String(item.title || '推荐资源'),
      type: item.type ? String(item.type) : undefined,
      reason: String(item.reason || '与当前薄弱点相关'),
    })) : [],
    tasks: Array.isArray(value?.tasks) ? value.tasks.map((item) => ({
      taskId: item.taskId,
      title: String(item.title || '建议任务'),
      reason: String(item.reason || '建议复习或订正'),
    })) : [],
    actions: Array.isArray(value?.actions) ? value.actions.map(String) : [],
  }
}
</script>

<template>
  <section class="wenshu-grades-container">
    
    <div class="grades-dashboard">
      
      <div class="dashboard-main-card">
        <div class="dashboard-header">
          <div>
            <h1 class="page-title">学习表现总览</h1>
            <p class="page-desc">查看成绩变化轨迹，精准定位复习重点。</p>
          </div>
        </div>

        <div class="overview-content">
          <div class="stats-column">
            <div class="stat-item">
              <div class="stat-icon primary-light"><el-icon><TrendCharts /></el-icon></div>
              <div class="stat-info">
                <span class="stat-val">{{ averageScore }}</span>
                <span class="stat-lbl">平均得分</span>
              </div>
            </div>
            <div class="stat-item">
              <div class="stat-icon warning-light"><el-icon><StarFilled /></el-icon></div>
              <div class="stat-info">
                <span class="stat-val">{{ bestRecord.score }}</span>
                <span class="stat-lbl">最高得分</span>
              </div>
            </div>
            <div class="stat-item">
              <div class="stat-icon success-light"><el-icon><DocumentChecked /></el-icon></div>
              <div class="stat-info">
                <span class="stat-val">{{ publishedRecords.length }}</span>
                <span class="stat-lbl">已出成绩数</span>
              </div>
            </div>
          </div>

          <div class="trend-column">
            <div class="trend-title">
              <el-icon><DataAnalysis /></el-icon> 最近成绩走势
            </div>
            <div class="trend-bars">
              <div v-for="record in publishedRecords" :key="record.id" class="trend-bar-group">
                <span class="bar-value">{{ record.score }}</span>
                <div class="bar-track">
                  <div class="bar-fill" :style="{ height: `${record.score}%` }"></div>
                </div>
                <span class="bar-label">{{ record.type.slice(0, 2) }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="dashboard-ai-card">
        <div class="ai-glow-bg"></div>
        <div class="ai-header">
          <el-icon class="ai-icon"><MagicStick /></el-icon>
          <span>AI 学情诊断</span>
          <button class="ai-refresh-btn" @click="fetchLearningRecommendation" :disabled="aiLoading">
            <el-icon><Refresh /></el-icon>
          </button>
        </div>
        <div class="ai-body">
          <p v-if="aiLoading" class="ai-text ai-loading">AI 正在分析你的学习数据...</p>
          <template v-else-if="aiRecommendation">
            <div class="ai-summary-block">
              <strong>{{ aiRecommendation.summary }}</strong>
              <p>{{ aiRecommendation.priority }}</p>
            </div>
            <div v-if="aiRecommendation.weakPoints.length" class="ai-weak-tags">
              <span v-for="item in aiRecommendation.weakPoints" :key="item">{{ item }}</span>
            </div>
            <div class="ai-recommend-list">
              <article v-for="resource in aiRecommendation.resources.slice(0, 2)" :key="`resource-${resource.resourceId || resource.title}`">
                <b>{{ resource.title }}</b>
                <em>{{ resource.type || 'RESOURCE' }}</em>
                <span>{{ resource.reason }}</span>
              </article>
              <article v-for="task in aiRecommendation.tasks.slice(0, 2)" :key="`task-${task.taskId || task.title}`">
                <b>{{ task.title }}</b>
                <span>{{ task.reason }}</span>
              </article>
            </div>
            <ol v-if="aiRecommendation.actions.length" class="ai-action-steps">
              <li v-for="action in aiRecommendation.actions.slice(0, 3)" :key="action">{{ action }}</li>
            </ol>
          </template>
          <p v-else class="ai-text">
            暂无 AI 分析数据，完成更多任务后将自动生成学情报告。
          </p>
        </div>
      </div>

    </div>

    <div class="grades-toolbar">
      <div class="segmented-control">
        <button
          v-for="course in courseOptions"
          :key="course.value"
          type="button"
          class="segment-btn"
          :class="{ 'is-active': activeCourse === course.value }"
          @click="activeCourse = course.value"
        >
          {{ course.label }}
        </button>
      </div>

      <div class="toolbar-actions">
        <el-button :icon="Download" :disabled="!activeClassId || !userStore.state.user?.id" @click="handleExportGrades">导出报表</el-button>
        <el-input v-model="searchText" class="capsule-search" placeholder="搜索成绩、课程或薄弱点" clearable>
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
      </div>
    </div>

    <div class="grades-list-wrapper">
      <div v-if="loading" class="loading-state">
        <el-icon class="is-loading" :size="20"><LoadingIcon /></el-icon>
        <span class="loading-text">成绩加载中…</span>
      </div>

      <template v-else>
        <article v-for="record in filteredRecords" :key="record.id" class="modern-grade-card">
        
        <div class="score-box" :class="[
          record.status === 'reviewing' ? 'is-muted' : '',
          record.score >= 90 ? 'is-excellent' : '',
          record.score < 80 && record.score > 0 ? 'is-warning' : ''
        ]">
          <div class="score-number">{{ record.status === 'reviewing' ? '--' : record.score }}</div>
          <div class="score-label">班级均分 {{ record.average }}</div>
        </div>

        <div class="grade-main-content">
          <div class="grade-header-row">
            <h2 class="grade-title">{{ record.title }}</h2>
            <span class="status-chip" :class="statusMeta[record.status].className">
              {{ statusMeta[record.status].label }}
            </span>
          </div>

          <div class="grade-meta-row">
            <span class="meta-tag">{{ record.type }}</span>
            <span class="meta-text">{{ record.course }}</span>
            <span class="divider">/</span>
            <span class="meta-date">{{ record.submittedAt }} 提交</span>
          </div>

          <div class="feedback-bubble">
            <el-icon class="quote-icon"><ChatLineRound /></el-icon>
            <span class="feedback-text">{{ record.feedback }}</span>
          </div>
        </div>

        <div class="grade-action-area">
          <div class="weak-point-box">
            <span class="wp-label">核心薄弱点</span>
            <strong class="wp-value" :class="{ 'text-muted': record.status === 'reviewing' }">
              {{ record.weakPoint }}
            </strong>
          </div>
          <button 
            type="button" 
            class="action-btn" 
            :class="{ 'btn-disabled': record.status === 'reviewing' }"
            :disabled="record.status === 'reviewing'"
          >
            {{ record.status === 'reviewing' ? '等待发布' : '查看详情' }}
          </button>
        </div>
      </article>

        <div v-if="filteredRecords.length === 0" class="empty-state">
          <img src="https://api.dicebear.com/7.x/shapes/svg?seed=emptyData&backgroundColor=f4f6f9" alt="Empty" class="empty-img"/>
          <h3 class="empty-title">没有找到对应成绩</h3>
          <p class="empty-desc">请尝试调整课程筛选标签或搜索关键词。</p>
        </div>
      </template>
    </div>

  </section>
</template>

<style scoped>
/* =========== 核心设计系统变量 =========== */
.wenshu-grades-container {
  --primary-color: #1A62FF;
  --primary-hover: #0D50E6;
  --ai-purple: #7B61FF;
  --success-color: #00C48C;
  --warning-color: #FF7D00;
  --danger-color: #F53F3F;
  --text-main: #1D2129;
  --text-regular: #4E5969;
  --text-secondary: #86909C;
  --border-light: #F2F3F5;
  --bg-white: #FFFFFF;
  --card-shadow: 0 4px 20px rgba(0, 0, 0, 0.04);
  --card-hover-shadow: 0 10px 30px rgba(0, 0, 0, 0.08);

  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
}

/* =========== 1. 顶部综合看板区 =========== */
.grades-dashboard {
  display: grid;
  grid-template-columns: 1.5fr 1fr;
  gap: 20px;
}

.dashboard-main-card,
.dashboard-ai-card {
  background: var(--bg-white);
  border-radius: 20px;
  padding: 24px;
  box-shadow: var(--card-shadow);
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
}

/* 左侧总览 */
.dashboard-header {
  margin-bottom: 20px;
}
.page-title { margin: 0 0 6px 0; font-size: 20px; font-weight: 700; color: var(--text-main); }
.page-desc { margin: 0; font-size: 13px; color: var(--text-secondary); }

.overview-content {
  display: flex;
  gap: 32px;
  flex: 1;
}

.stats-column {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 160px;
}

.stat-item {
  display: flex;
  align-items: center;
  gap: 12px;
}

.stat-icon {
  width: 42px; height: 42px; border-radius: 12px;
  display: flex; align-items: center; justify-content: center; font-size: 20px;
}
.primary-light { background: #F0F4FF; color: var(--primary-color); }
.warning-light { background: #FFF7E8; color: var(--warning-color); }
.success-light { background: #E6FFF7; color: var(--success-color); }

.stat-info { display: flex; flex-direction: column; }
.stat-val { font-size: 20px; font-weight: 800; color: var(--text-main); line-height: 1.1; }
.stat-lbl { font-size: 12px; color: var(--text-secondary); }

.trend-column {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: #F7F8FA;
  border-radius: 16px;
  padding: 16px;
}

.trend-title {
  font-size: 13px; font-weight: 600; color: var(--text-regular);
  display: flex; align-items: center; gap: 6px; margin-bottom: auto;
}

.trend-bars {
  display: flex; align-items: flex-end; gap: 20px; height: 110px; margin-top: 16px;
}

.trend-bar-group {
  display: flex; flex-direction: column; align-items: center; gap: 6px; height: 100%;
}

.bar-value { font-size: 12px; font-weight: 700; color: var(--text-main); }
.bar-track {
  width: 24px; flex: 1; background: #E5E6EB; border-radius: 6px;
  display: flex; align-items: flex-end; overflow: hidden;
}
.bar-fill {
  width: 100%; background: linear-gradient(180deg, #1A62FF 0%, #7B61FF 100%);
  border-radius: 6px; min-height: 10%;
}
.bar-label { font-size: 11px; color: var(--text-secondary); }

/* 右侧 AI 诊断 */
.dashboard-ai-card {
  background: linear-gradient(145deg, #F9F7FF 0%, #FFFFFF 100%);
  border-color: #E8E3FF;
  position: relative;
  overflow: hidden;
}

.ai-glow-bg {
  position: absolute; top: -30px; right: -30px;
  width: 150px; height: 150px; background: var(--ai-purple);
  opacity: 0.06; border-radius: 50%; filter: blur(30px);
}

.ai-header {
  display: flex; align-items: center; gap: 8px;
  font-size: 16px; font-weight: 700; color: var(--ai-purple);
  margin-bottom: 16px; position: relative; z-index: 1;
}

.ai-body { display: flex; flex-direction: column; flex: 1; position: relative; z-index: 1; }

.ai-text {
  font-size: 14px; color: var(--text-regular); line-height: 1.6; margin: 0 0 auto 0;
}
.ai-text .highlight { color: var(--primary-color); font-weight: 600; }
.ai-text .highlight-warn { color: var(--warning-color); font-weight: 600; }
.ai-text.ai-loading {
  color: var(--ai-purple);
  font-style: italic;
}

.ai-summary-block {
  display: grid;
  gap: 8px;
  padding: 12px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.78);
  border: 1px solid #EEE8FF;
}

.ai-summary-block strong {
  color: var(--text-main);
  font-size: 14px;
  line-height: 1.5;
}

.ai-summary-block p {
  margin: 0;
  color: var(--text-regular);
  font-size: 13px;
  line-height: 1.6;
}

.ai-weak-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}

.ai-weak-tags span {
  display: inline-flex;
  align-items: center;
  min-height: 24px;
  padding: 0 9px;
  border-radius: 999px;
  background: #F0ECFF;
  color: #6D4DDB;
  font-size: 12px;
  font-weight: 700;
}

.ai-recommend-list {
  display: grid;
  gap: 10px;
  margin-top: 12px;
}

.ai-recommend-list article {
  display: grid;
  gap: 5px;
  padding: 10px 0 0;
  border-top: 1px dashed #E2DAFF;
}

.ai-recommend-list b {
  color: var(--text-main);
  font-size: 13px;
}

.ai-recommend-list em {
  width: fit-content;
  padding: 2px 7px;
  border-radius: 6px;
  background: #F0F4FF;
  color: var(--primary-color);
  font-size: 10px;
  font-style: normal;
  font-weight: 800;
}

.ai-recommend-list span {
  color: var(--text-regular);
  font-size: 12px;
  line-height: 1.6;
}

.ai-action-steps {
  display: grid;
  gap: 6px;
  margin: 12px 0 0;
  padding-left: 20px;
  color: var(--text-regular);
  font-size: 12px;
  line-height: 1.6;
}

.ai-action-steps li::marker {
  color: var(--ai-purple);
  font-weight: 800;
}

.ai-refresh-btn {
  margin-left: auto;
  background: none;
  border: none;
  color: var(--ai-purple);
  cursor: pointer;
  padding: 4px;
  border-radius: 4px;
  transition: background 0.2s;
}
.ai-refresh-btn:hover {
  background: rgba(139, 92, 246, 0.1);
}
.ai-refresh-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ai-actions {
  display: flex; align-items: center; gap: 16px; margin-top: 20px;
}

.ai-btn-primary {
  background: linear-gradient(90deg, #A855F7 0%, #8B5CF6 100%);
  color: white; border: none; padding: 10px 20px; border-radius: 10px;
  font-size: 13px; font-weight: 600; cursor: pointer; box-shadow: 0 4px 12px rgba(139, 92, 246, 0.2);
  transition: opacity 0.2s;
}
.ai-btn-primary:hover { opacity: 0.9; }

.ai-link {
  font-size: 13px; color: var(--ai-purple); text-decoration: none; font-weight: 600;
  display: flex; align-items: center; gap: 4px;
}
.ai-link:hover { opacity: 0.8; }

/* =========== 2. 工具栏 =========== */
.grades-toolbar {
  display: flex; justify-content: space-between; align-items: center; gap: 16px;
}

.segmented-control {
  display: flex; background: #F2F3F5; padding: 4px; border-radius: 14px; overflow-x: auto;
}

.segment-btn {
  border: none; background: transparent; padding: 8px 20px; border-radius: 10px;
  font-size: 13px; font-weight: 500; color: var(--text-regular); cursor: pointer; transition: 0.3s;
  white-space: nowrap;
}
.segment-btn:hover { color: var(--text-main); }
.segment-btn.is-active {
  background: var(--bg-white); color: var(--primary-color); font-weight: 600;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
}

.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.toolbar-actions :deep(.el-button) {
  height: 40px;
  border-radius: 12px;
  font-weight: 600;
}
.capsule-search { width: 280px; }
.capsule-search :deep(.el-input__wrapper) {
  border-radius: 20px; background-color: var(--bg-white); box-shadow: none;
  border: 1px solid var(--border-light); height: 40px; padding: 0 16px; transition: 0.3s;
}
.capsule-search :deep(.el-input__wrapper.is-focus) {
  border-color: var(--primary-color); box-shadow: 0 0 0 3px rgba(26, 98, 255, 0.1);
}

/* =========== 3. 成绩列表卡片 =========== */
.grades-list-wrapper {
  flex: 1; display: flex; flex-direction: column; gap: 16px;
  overflow-y: auto; padding-right: 6px; padding-bottom: 20px;
}
.grades-list-wrapper::-webkit-scrollbar { width: 5px; }
.grades-list-wrapper::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.modern-grade-card {
  display: flex; align-items: center; gap: 24px;
  background: var(--bg-white); border-radius: 16px; padding: 20px 24px;
  box-shadow: var(--card-shadow); border: 1px solid transparent; transition: 0.3s;
}
.modern-grade-card:hover { transform: translateY(-2px); box-shadow: var(--card-hover-shadow); border-color: var(--border-light); }

/* 分数牌 */
.score-box {
  width: 86px; height: 86px; border-radius: 16px;
  display: flex; flex-direction: column; justify-content: center; align-items: center;
  background: #F0F4FF; color: var(--primary-color); flex-shrink: 0;
}
.score-box.is-excellent { background: #E6FFF7; color: var(--success-color); }
.score-box.is-warning { background: #FFF7E8; color: var(--warning-color); }
.score-box.is-muted { background: #F2F3F5; color: var(--text-secondary); }

.score-number { font-size: 32px; font-weight: 800; line-height: 1; margin-bottom: 6px; }
.score-label { font-size: 11px; font-weight: 500; opacity: 0.8; }

/* 主信息区 */
.grade-main-content { flex: 1; display: flex; flex-direction: column; justify-content: center; }

.grade-header-row { display: flex; align-items: center; gap: 12px; margin-bottom: 6px; }
.grade-title { margin: 0; font-size: 16px; font-weight: 600; color: var(--text-main); }

.status-chip { font-size: 11px; padding: 2px 8px; border-radius: 6px; font-weight: 600; }
.status-chip.success { color: var(--success-color); background: #E6FFF7; }
.status-chip.info { color: var(--text-secondary); background: #F2F3F5; }
.status-chip.warning { color: var(--warning-color); background: #FFF7E8; }

.grade-meta-row { display: flex; align-items: center; gap: 8px; font-size: 13px; color: var(--text-secondary); margin-bottom: 12px; }
.meta-tag { background: #F2F3F5; color: var(--text-regular); padding: 2px 6px; border-radius: 4px; font-size: 12px; }
.divider { color: #E5E6EB; }

/* 反馈气泡 */
.feedback-bubble {
  background: #F7F8FA; border-radius: 10px; padding: 10px 14px;
  display: flex; align-items: flex-start; gap: 8px; width: fit-content; max-width: 100%;
}
.quote-icon { color: var(--primary-color); margin-top: 2px; font-size: 14px; }
.feedback-text { font-size: 13px; color: var(--text-regular); line-height: 1.5; }

/* 右侧操作区 */
.grade-action-area {
  display: flex; flex-direction: column; align-items: flex-end; gap: 16px; min-width: 140px;
}

.weak-point-box { display: flex; flex-direction: column; align-items: flex-end; gap: 4px; }
.wp-label { font-size: 12px; color: var(--text-secondary); }
.wp-value { font-size: 14px; color: var(--text-main); font-weight: 600; text-align: right; }
.wp-value.text-muted { color: var(--text-secondary); font-weight: 400; }

.action-btn {
  background: #F0F4FF; color: var(--primary-color); border: none;
  padding: 8px 20px; border-radius: 8px; font-size: 13px; font-weight: 600;
  cursor: pointer; transition: 0.3s;
}
.action-btn:hover { background: #E0EAFF; }
.btn-disabled, .btn-disabled:hover { background: #F2F3F5; color: var(--text-secondary); cursor: not-allowed; }

/* =========== 空状态 =========== */
.empty-state {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center;
  background: var(--bg-white); border-radius: 16px; min-height: 260px; border: 1px solid var(--border-light);
}
.empty-img { width: 100px; height: 100px; margin-bottom: 12px; opacity: 0.8; }
.empty-title { margin: 0 0 8px 0; font-size: 16px; color: var(--text-main); }
.empty-desc { margin: 0; font-size: 13px; color: var(--text-secondary); }

/* =========== 加载状态 =========== */
.loading-state {
  flex: 1;
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 200px;
  color: var(--text-secondary);
  font-size: 14px;
}
.loading-state .el-icon {
  color: var(--primary-color);
}
.loading-text {
  letter-spacing: 0.5px;
}

/* =========== 响应式 =========== */
@media (max-width: 1024px) {
  .grades-dashboard { grid-template-columns: 1fr; }
  .modern-grade-card { flex-direction: column; align-items: stretch; gap: 16px; }
  .grade-action-area { flex-direction: row; align-items: center; justify-content: space-between; }
  .weak-point-box { align-items: flex-start; }
  .wp-value { text-align: left; }
}

@media (max-width: 768px) {
  .grades-toolbar { flex-direction: column; align-items: stretch; }
  .toolbar-actions { width: 100%; flex-direction: column; align-items: stretch; }
  .toolbar-actions :deep(.el-button) { width: 100%; }
  .capsule-search { width: 100%; }
  .overview-content { flex-direction: column; }
  .trend-bars { height: 80px; }
}
</style>
