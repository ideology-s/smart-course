<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { 
  Search, 
  ArrowRight, 
} from '@element-plus/icons-vue'
import { getMyCourses } from '../../api/student'

interface CourseItem {
  id: number
  className: string
  semester: string
  courseInfo: Record<string, unknown>
  status: string
  resourceCount: number
  taskCount: number
  completedTasks: number
}

const loading = ref(true)
const courses = ref<CourseItem[]>([])
const searchText = ref('')

async function fetchCourses() {
  loading.value = true
  try {
    const res = await getMyCourses()
    courses.value = res.data
  } catch {
    // handled by interceptor
  } finally {
    loading.value = false
  }
}

function getCourseName(course: CourseItem): string {
  const info = course.courseInfo
  return (info?.courseName as string) || course.className
}

function getProgress(course: CourseItem): number {
  if (course.taskCount === 0) return 0
  return Math.round((course.completedTasks / course.taskCount) * 100)
}

const filteredCourses = () => {
  const keyword = searchText.value.trim()
  if (!keyword) return courses.value
  return courses.value.filter(c =>
    c.className.includes(keyword) || getCourseName(c).includes(keyword)
  )
}

onMounted(fetchCourses)
</script>

<template>
  <section class="wenshu-directory-container">
    <header class="directory-header">
      <div class="progress-stats">
        <div class="stats-text">
          <span class="label">我的课程</span>
          <span class="value">{{ courses.length }} 门课程</span>
        </div>
      </div>

      <div class="header-actions">
        <el-input v-model="searchText" class="search-box" placeholder="搜索课程..." clearable>
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
      </div>
    </header>

    <div class="directory-scroll-area">
      <div v-if="loading" class="loading-state">加载中...</div>

      <div v-else-if="courses.length === 0" class="empty-state">
        <p>暂无课程，请先通过班级码添加课程</p>
      </div>

      <div v-else class="course-grid">
        <RouterLink
          v-for="course in filteredCourses()"
          :key="course.id"
          :to="`/student/courses/${course.id}`"
          class="course-card"
        >
          <div class="course-card-header">
            <h2>{{ getCourseName(course) }}</h2>
            <span class="semester-badge">{{ course.semester }}</span>
          </div>
          <p class="course-class-name">{{ course.className }}</p>
          <div class="course-progress-section">
            <div class="progress-info">
              <span>学习进度</span>
              <strong>{{ getProgress(course) }}%</strong>
            </div>
            <div class="custom-progress">
              <div class="progress-bar" :style="{ width: getProgress(course) + '%' }"></div>
            </div>
          </div>
          <div class="course-stats-row">
            <span>{{ course.resourceCount }} 个资源</span>
            <span>{{ course.completedTasks }}/{{ course.taskCount }} 任务</span>
          </div>
          <div class="course-card-footer">
            <span class="enter-link">进入课程 <el-icon><ArrowRight /></el-icon></span>
          </div>
        </RouterLink>
      </div>
    </div>
  </section>
</template>

<style scoped>
/* 核心颜色定义 */
.wenshu-directory-container {
  --primary-gradient: linear-gradient(135deg, #1A62FF 0%, #7B61FF 100%);
  --ai-purple: #7B61FF;
  --bg-hover: #F0F4FF;
  --text-main: #1D2129;
  --text-regular: #4E5969;
  --text-secondary: #86909C;
  --card-shadow: 0 4px 20px rgba(0, 0, 0, 0.05);

  flex: 1;
  background-color: transparent;
  display: flex;
  flex-direction: column;
  height: 100%;
}

/* ================= 顶部进度条区 ================= */
.directory-header {
  padding: 24px 32px;
  background: white;
  border-radius: 20px;
  margin-bottom: 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  box-shadow: var(--card-shadow);
}

.progress-stats {
  flex: 1;
  max-width: 400px;
}

.stats-text {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  margin-bottom: 10px;
}

.stats-text .label { font-size: 14px; color: var(--text-secondary); }
.stats-text .value { font-size: 18px; font-weight: 700; color: #1A62FF; }
.stats-text .value small { font-size: 12px; color: var(--text-secondary); font-weight: 400; }

.custom-progress {
  height: 8px;
  background: #F2F3F5;
  border-radius: 4px;
  position: relative;
  overflow: hidden;
}

.progress-bar {
  height: 100%;
  background: var(--primary-gradient);
  border-radius: 4px;
  position: relative;
  z-index: 2;
}

.progress-glow {
  position: absolute;
  top: 0;
  left: 0;
  height: 100%;
  filter: blur(8px);
  background: #1A62FF;
  opacity: 0.3;
}

.header-actions {
  display: flex;
  gap: 16px;
}

.detail-btn {
  height: 32px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 0 14px;
  border: 1px solid #dce5ff;
  border-radius: 999px;
  color: #1A62FF;
  background: #fff;
  font-size: 13px;
  font-weight: 600;
  text-decoration: none;
}

.detail-btn:hover {
  background: #F0F4FF;
}

.search-box { width: 240px; }
.search-box :deep(.el-input__wrapper) {
  border-radius: 20px;
  background-color: #F7F8FA;
  box-shadow: none !important;
  border: 1px solid transparent;
}

.ai-btn {
  background: var(--primary-gradient);
  border: none;
  padding: 0 20px;
}

/* ================= 章节卡片列表 ================= */
.directory-scroll-area {
  flex: 1;
  overflow-y: auto;
  padding-right: 8px;
}

.directory-scroll-area::-webkit-scrollbar { width: 5px; }
.directory-scroll-area::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }

.directory-label {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-main);
  margin-bottom: 16px;
  padding-left: 8px;
}

.section-card {
  background: white;
  border-radius: 16px;
  margin-bottom: 16px;
  border: 1px solid #F2F3F5;
  transition: all 0.3s ease;
}

.section-card.is-open {
  box-shadow: var(--card-shadow);
  border-color: #E8E3FF;
}

.section-header {
  padding: 20px 24px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  cursor: pointer;
}

.header-main {
  display: flex;
  align-items: center;
  gap: 16px;
}

.chapter-num {
  font-size: 24px;
  font-weight: 800;
  color: #F2F3F5;
  font-family: 'Arial';
  transition: color 0.3s;
}

.section-card.is-open .chapter-num {
  color: rgba(123, 97, 255, 0.2);
}

.chapter-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-main);
  margin: 0;
}

.header-info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.progress-badge {
  font-size: 12px;
  color: #1A62FF;
  background: #F0F4FF;
  padding: 2px 8px;
  border-radius: 4px;
}

.arrow-icon {
  color: var(--text-secondary);
  transition: transform 0.3s ease;
}

.arrow-icon.rotate { transform: rotate(90deg); }

/* ================= 课程条目 ================= */
.item-list {
  padding: 0 24px 20px 64px;
}

.lesson-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 14px 16px;
  border-radius: 10px;
  margin-bottom: 4px;
  transition: background 0.2s;
}

.lesson-item:hover {
  background: #F7F8FA;
}

.item-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.icon-wrapper {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  background: #F2F3F5;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-regular);
}

.is-ai .icon-wrapper {
  background: #F6F3FF;
  color: var(--ai-purple);
}

.item-name {
  font-size: 14px;
  color: var(--text-regular);
  font-weight: 500;
}

.lesson-item.completed .item-name {
  color: var(--text-secondary);
}

.status-indicator {
  font-size: 12px;
  display: flex;
  align-items: center;
  gap: 4px;
}

.status-indicator.success { color: #00C48C; }
.status-indicator.active { color: #1A62FF; font-weight: 600; }

.start-link { font-size: 13px; color: var(--text-secondary); }
.start-link:hover { color: #1A62FF; }

/* 展开动画 */
.expand-enter-active, .expand-leave-active {
  transition: all 0.3s ease-in-out;
  max-height: 500px;
  overflow: hidden;
}

.expand-enter-from, .expand-leave-to {
  max-height: 0;
  opacity: 0;
}

/* ================= 课程卡片网格 ================= */
.loading-state, .empty-state {
  text-align: center; padding: 60px 20px; color: var(--text-secondary); font-size: 14px;
}

.course-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 20px;
}

.course-card {
  display: flex; flex-direction: column; gap: 12px;
  background: white; border-radius: 16px; padding: 24px;
  border: 1px solid #F2F3F5; box-shadow: var(--card-shadow);
  text-decoration: none; color: inherit; transition: all 0.25s;
}
.course-card:hover {
  transform: translateY(-2px); box-shadow: 0 8px 24px rgba(0,0,0,0.08); border-color: #DCE5FF;
}

.course-card-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.course-card-header h2 { margin: 0; font-size: 17px; font-weight: 700; color: var(--text-main); }
.semester-badge {
  font-size: 11px; padding: 3px 10px; border-radius: 6px;
  background: #F0F4FF; color: #1A62FF; font-weight: 600; white-space: nowrap;
}
.course-class-name { margin: 0; font-size: 13px; color: var(--text-secondary); }

.course-progress-section { margin-top: 4px; }
.progress-info { display: flex; justify-content: space-between; margin-bottom: 8px; font-size: 13px; color: var(--text-secondary); }
.progress-info strong { color: #1A62FF; font-size: 14px; }

.course-stats-row { display: flex; gap: 16px; font-size: 12px; color: var(--text-secondary); }

.course-card-footer { margin-top: auto; padding-top: 8px; border-top: 1px solid #F7F8FA; }
.enter-link {
  display: inline-flex; align-items: center; gap: 4px;
  font-size: 13px; font-weight: 600; color: #1A62FF;
}

@media (max-width: 768px) {
  .directory-header { flex-direction: column; align-items: stretch; padding: 16px; }
  .header-actions { margin-top: 16px; }
  .search-box { flex: 1; }
  .course-grid { grid-template-columns: 1fr; }
}
</style>
