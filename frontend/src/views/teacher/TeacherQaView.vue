<script setup lang="ts">
import { scopedClasses } from '../../stores/teaching'
const classLabel = (id: number) => {
  const cls = scopedClasses.value.find(item => item.id === id)
  return cls ? `${cls.className} · ${cls.semester}` : ''
}
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ChatDotRound, Message, Refresh, VideoCamera, ChatLineRound,
  Timer, Calendar, User, VideoPlay, Delete,
} from '@element-plus/icons-vue'
import {
  createQaMeeting,
  deleteQaMeeting,
  getQaQuestionDetail,
  getTeacherQaMeetings,
  getTeacherQaQuestions,
  sendQaMessage,
  updateQaQuestionStatus,
  type QaDetail,
  type QaMeeting,
  type QaQuestion,
  type QaQuestionStatus,
} from '../../api/qa'

const router = useRouter()
const loading = ref(false)
const replying = ref(false)
const scheduling = ref(false)
const statusFilter = ref<QaQuestionStatus | ''>('')
const questions = ref<QaQuestion[]>([])
const selectedDetail = ref<QaDetail | null>(null)
const replyContent = ref('')

const liveMeetings = ref<QaMeeting[]>([])

const meetingForm = reactive({
  topic: '',
  description: '',
  scheduledAt: '',
})

const stats = computed(() => ({
  open: questions.value.filter((item) => item.status === 'OPEN').length,
  answered: questions.value.filter((item) => item.status === 'ANSWERED').length,
  scheduled: liveMeetings.value.length,
}))

const statusText: Record<QaQuestionStatus, string> = {
  OPEN: '待回复',
  ANSWERED: '已回复',
  SCHEDULED: '已预约',
  COMPLETED: '已完成',
}

const statusMeta: Record<QaQuestionStatus, { class: string }> = {
  OPEN: { class: 'warning' },
  ANSWERED: { class: 'success' },
  SCHEDULED: { class: 'primary' },
  COMPLETED: { class: 'info' },
}

function formatTime(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : ''
}

function formatDate(value?: string) {
  return value ? value.replace('T', ' ').slice(0, 16) : ''
}

async function loadData() {
  loading.value = true
  try {
    const [questionRes, meetingRes] = await Promise.all([
      getTeacherQaQuestions({ status: statusFilter.value }),
      getTeacherQaMeetings(),
    ])
    const visible = new Set(scopedClasses.value.map(cls => cls.id))
    questions.value = questionRes.data.filter(item => visible.has(item.classId))
    liveMeetings.value = meetingRes.data.filter(item => visible.has(item.classId))
    if (!questions.value.some(item => item.id === selectedDetail.value?.question.id)) selectedDetail.value = null
    if (!selectedDetail.value && questions.value.length > 0) {
      await selectQuestion(questions.value[0])
    }
  } finally {
    loading.value = false
  }
}

async function selectQuestion(question: QaQuestion) {
  const res = await getQaQuestionDetail(question.id)
  selectedDetail.value = res.data
  meetingForm.topic = `${question.title}答疑`
  meetingForm.description = ''
  meetingForm.scheduledAt = ''
}

async function submitReply() {
  if (!selectedDetail.value || !replyContent.value.trim()) {
    ElMessage.warning('请先选择问题并填写回复内容')
    return
  }
  replying.value = true
  try {
    await sendQaMessage(selectedDetail.value.question.id, replyContent.value.trim())
    replyContent.value = ''
    ElMessage.success('回复已发送')
    // 状态设为已回复
    if (selectedDetail.value.question.status === 'OPEN') {
      await updateQaQuestionStatus(selectedDetail.value.question.id, 'ANSWERED')
    }
    await selectQuestion(selectedDetail.value.question)
    await loadData()
  } finally {
    replying.value = false
  }
}

async function submitMeeting() {
  if (!selectedDetail.value || !meetingForm.topic.trim() || !meetingForm.scheduledAt) {
    ElMessage.warning('请填写会议主题和预约时间')
    return
  }
  scheduling.value = true
  try {
    await createQaMeeting(selectedDetail.value.question.id, {
      topic: meetingForm.topic.trim(),
      description: meetingForm.description.trim(),
      scheduledAt: meetingForm.scheduledAt,
    })
    ElMessage.success('预约已发送给学生')
    await loadData()
    await selectQuestion(selectedDetail.value.question)
  } finally {
    scheduling.value = false
  }
}

async function completeQuestion(question: QaQuestion) {
  try {
    await updateQaQuestionStatus(question.id, 'COMPLETED')
    ElMessage.success('问题已标记为已完成')
    await loadData()
  } catch {
    ElMessage.error('操作失败')
  }
}

async function removeMeeting(meeting: QaMeeting) {
  try {
    await ElMessageBox.confirm(
      `确定删除“${meeting.topic}”这条答疑记录吗？删除后将无法恢复。`,
      '删除答疑记录',
      {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
      },
    )

    await deleteQaMeeting(meeting.id)
    ElMessage.success('答疑记录已删除')
    await loadData()

    if (selectedDetail.value?.question.id === meeting.questionId) {
      const currentQuestion = questions.value.find((item) => item.id === meeting.questionId)
      if (currentQuestion) {
        await selectQuestion(currentQuestion)
      } else {
        selectedDetail.value = null
      }
    }
  } catch (error) {
    if (error !== 'cancel') {
      ElMessage.error('删除失败')
    }
  }
}

function enterMeeting(meetingId: number) {
  router.push(`/teacher/qa/meetings/${meetingId}`)
}

onMounted(loadData)
</script>

<template>
  <section class="wenshu-qa-container" v-loading="loading">

    <!-- ============ 1. 顶部数据看板 ============ -->
    <header class="qa-dashboard modern-card">
      <div class="dashboard-intro">
        <h1 class="page-title">互动答疑</h1>
      </div>

      <div class="header-actions">
        <div class="stats-grid">
          <div class="stat-card">
            <div class="stat-icon warning-light"><el-icon><Timer /></el-icon></div>
            <div class="stat-info">
              <span class="stat-val">{{ stats.open }}</span>
              <span class="stat-lbl">待回复</span>
            </div>
          </div>
          <div class="stat-card">
            <div class="stat-icon success-light"><el-icon><ChatLineRound /></el-icon></div>
            <div class="stat-info">
              <span class="stat-val">{{ stats.answered }}</span>
              <span class="stat-lbl">已回复</span>
            </div>
          </div>
          <div class="stat-card">
            <div class="stat-icon primary-light"><el-icon><VideoCamera /></el-icon></div>
            <div class="stat-info">
              <span class="stat-val">{{ stats.scheduled }}</span>
              <span class="stat-lbl">答疑预约</span>
            </div>
          </div>
        </div>
        <button class="action-btn ghost" @click="loadData">
          <el-icon><Refresh /></el-icon> 刷新数据
        </button>
      </div>
    </header>

    <!-- ============ 2. 视频答疑会议区 ============ -->
    <div class="live-meetings-container" v-if="liveMeetings.length > 0">
      <h2 class="section-heading">
        <el-icon class="heading-icon"><VideoCamera /></el-icon> 已预约答疑会议
      </h2>

      <div class="live-meetings-grid">
        <article
          v-for="meeting in liveMeetings"
          :key="meeting.id"
          class="live-card"
          :class="meeting.status === 'IN_PROGRESS' ? 'is-active' : 'is-pending'"
        >
          <div v-if="meeting.status === 'IN_PROGRESS'" class="live-badge">
            <span class="live-dot"></span> 进行中
          </div>

          <div class="live-card-main">
            <div class="live-info-box">
              <h3 class="live-topic">{{ meeting.topic }}</h3>
              <div class="live-meta-row">
                <span class="meta-time">
                  <el-icon><Calendar /></el-icon> {{ formatDate(meeting.scheduledAt) }}
                </span>
                <span class="meta-participants" :class="meeting.status === 'IN_PROGRESS' ? '' : 'pending'">
                  <el-icon><User /></el-icon> {{ meeting.studentName || `学生 ${meeting.studentId}` }}
                </span>
                <span v-if="meeting.status !== 'IN_PROGRESS'" class="meta-status">
                  {{ meeting.status === 'SCHEDULED' ? '待开始' : '已结束' }}
                </span>
              </div>
            </div>
          </div>

          <div class="live-card-action">
            <button
              v-if="meeting.status === 'IN_PROGRESS'"
              class="primary-btn pulse-btn"
              @click="enterMeeting(meeting.id)"
            >
              <el-icon><VideoPlay /></el-icon> 进入答疑室
            </button>
            <button
              v-else-if="meeting.status === 'SCHEDULED'"
              class="action-btn ghost"
              @click="enterMeeting(meeting.id)"
            >
              <el-icon><Timer /></el-icon> 进入会议
            </button>
            <button
              v-if="meeting.status !== 'IN_PROGRESS'"
              class="action-btn ghost danger-btn"
              @click="removeMeeting(meeting)"
            >
              <el-icon><Delete /></el-icon> 删除记录
            </button>
          </div>
        </article>
      </div>
    </div>

    <!-- ============ 3. 三栏主区域 ============ -->
    <div class="qa-main-grid">

      <!-- 左侧：问题列表 -->
      <article class="modern-card panel-col">
        <div class="card-header">
          <div class="card-title">
            <el-icon class="icon-dark"><ChatDotRound /></el-icon>
            <h2>学生提问</h2>
          </div>
        </div>
        <div class="filter-row">
          <el-select v-model="statusFilter" placeholder="全部状态" clearable @change="loadData" class="modern-select filter-select">
            <el-option label="待回复" value="OPEN" />
            <el-option label="已回复" value="ANSWERED" />
            <el-option label="已预约" value="SCHEDULED" />
            <el-option label="已完成" value="COMPLETED" />
          </el-select>
        </div>
        <div class="panel-body scroll-body">
          <div class="question-list">
            <div
              v-for="question in questions"
              :key="question.id"
              class="question-item"
              :class="{ 'is-active': selectedDetail?.question.id === question.id }"
              @click="selectQuestion(question)"
            >
              <div class="q-item-header">
                <span class="status-chip small" :class="statusMeta[question.status].class">
                  {{ statusText[question.status] }}
                </span>
                <span v-if="question.updatedAt || question.createdAt" class="q-time">{{ formatTime(question.updatedAt || question.createdAt) }}</span>
              </div>
              <strong class="q-title">{{ question.title }}</strong>
              <span class="q-course">{{ question.studentName || `学生 ${question.studentId}` }}<template v-if="scopedClasses.length > 1"> · {{ classLabel(question.classId) }}</template></span>
            </div>

            <div v-if="questions.length === 0" class="empty-hint">
              {{ statusFilter ? '没有符合条件的提问' : '暂无学生提问' }}
            </div>
          </div>
        </div>
      </article>

      <!-- 中间：问题详情 & 消息记录 -->
      <article v-if="questions.length || selectedDetail" class="modern-card panel-col detail-col">
        <div class="panel-body scroll-body no-padding" v-if="selectedDetail">

          <!-- 详情头部 -->
          <div class="detail-header-box">
            <div class="detail-title-row">
              <h2 class="detail-title">{{ selectedDetail.question.title }}</h2>
              <span class="status-chip" :class="statusMeta[selectedDetail.question.status].class">
                {{ statusText[selectedDetail.question.status] }}
              </span>
            </div>
            <span class="detail-meta">
              {{ selectedDetail.question.studentName || `学生 ${selectedDetail.question.studentId}` }}
              <template v-if="scopedClasses.length > 1"> · {{ classLabel(selectedDetail.question.classId) }}</template>
              <template v-if="selectedDetail.question.createdAt"> · {{ formatTime(selectedDetail.question.createdAt) }}</template>
            </span>
            <div class="question-bubble">
              <p>{{ selectedDetail.question.content }}</p>
            </div>
          </div>

          <!-- 消息记录 -->
          <div class="messages-area">
            <div class="messages-header">
              <el-icon><ChatLineRound /></el-icon> 消息记录
            </div>
            <div
              v-for="message in selectedDetail.messages"
              :key="message.id"
              class="msg-bubble"
              :class="message.senderType === 'TEACHER' ? 'teacher' : 'student'"
            >
              <div class="msg-sender">
                {{ message.senderType === 'TEACHER' ? '我的回复' : '学生追问' }}
              </div>
              <div class="msg-content"><p>{{ message.content }}</p></div>
            </div>
            <div v-if="!selectedDetail.messages.length" class="empty-msg-hint">
              暂无回复
            </div>
          </div>

        </div>

        <div class="empty-state" v-else>
          <p>选择问题查看详情</p>
        </div>
      </article>

      <!-- 右侧：回复 & 预约 -->
      <article v-if="selectedDetail" class="modern-card panel-col action-col">
        <div class="card-header">
          <div class="card-title">
            <el-icon class="icon-blue"><Message /></el-icon>
            <h2>处理问题</h2>
          </div>
        </div>

          <div class="panel-body action-body">

            <!-- 回复区 -->
            <div class="reply-section">
              <label class="section-label">文字回复</label>
              <el-input
                v-model="replyContent"
                type="textarea"
                :rows="4"
                class="modern-textarea"
                placeholder="输入回复内容..."
              />
              <button class="primary-btn reply-btn" :disabled="replying" @click="submitReply">
                {{ replying ? '发送中...' : '发送回复' }}
              </button>
            </div>

            <div class="section-divider"></div>

            <!-- 预约答疑会议 -->
            <div class="meeting-section">
              <label class="section-label"><el-icon><Calendar /></el-icon> 预约视频答疑</label>
              <el-input
                v-model="meetingForm.topic"
                class="modern-input"
                placeholder="会议主题"
              />
              <el-date-picker
                v-model="meetingForm.scheduledAt"
                class="modern-datepicker"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                placeholder="选择预约时间"
              />
              <el-input
                v-model="meetingForm.description"
                type="textarea"
                :rows="2"
                class="modern-textarea"
                placeholder="会议说明（可选）"
              />
              <button class="primary-btn primary-outline" :disabled="scheduling" @click="submitMeeting">
                {{ scheduling ? '预约中...' : '发送预约' }}
              </button>
            </div>

            <!-- 状态操作 -->
            <div v-if="selectedDetail.question.status !== 'COMPLETED' || selectedDetail.meeting" class="status-section">
              <div class="section-divider"></div>
              <button
                v-if="selectedDetail.question.status !== 'COMPLETED'"
                class="action-btn ghost complete-btn"
                @click="completeQuestion(selectedDetail.question)"
              >
                标记为已完成
              </button>
              <button
                v-if="selectedDetail.meeting"
                class="action-btn ghost"
                @click="enterMeeting(selectedDetail.meeting.id)"
              >
                <el-icon><VideoCamera /></el-icon> 进入答疑室
              </button>
              <button
                v-if="selectedDetail.meeting && selectedDetail.meeting.status !== 'IN_PROGRESS'"
                class="action-btn ghost danger-btn"
                @click="removeMeeting(selectedDetail.meeting)"
              >
                <el-icon><Delete /></el-icon> 删除记录
              </button>
            </div>

          </div>
      </article>

    </div>
  </section>
</template>

<style scoped>
/* =========== 核心防溢出 =========== */
:global(body) { margin: 0; padding: 0; overflow: hidden; }

/* =========== 设计系统变量 =========== */
.wenshu-qa-container {
  --primary-color: var(--el-color-primary);
  --primary-hover: var(--el-color-primary-dark-2);
  --success-color: #087d69;
  --warning-color: #FF7D00;
  --danger-color: #F53F3F;
  --text-main: #20363e;
  --text-regular: #425c62;
  --text-secondary: #61747b;
  --border-light: #e2eaea;
  --bg-white: #FFFFFF;
  --card-shadow: none;

  flex: 1;
  width: 100%; height: 100%; min-height: 0;
  display: flex; flex-direction: column; gap: 20px; overflow: hidden;
  padding: 24px;
  background: #f5f7f8;
  box-sizing: border-box;
}

/* 基础卡片 */
.modern-card {
  background: var(--bg-white);
  border-radius: 10px;
  box-shadow: var(--card-shadow);
  border: 1px solid var(--border-light);
}

.card-header { margin-bottom: 16px; display: flex; justify-content: space-between; align-items: center; }
.card-title { display: flex; align-items: center; gap: 8px; }
.card-title h2 { margin: 0; font-size: 16px; font-weight: 700; color: var(--text-main); }
.icon-blue { color: var(--primary-color); font-size: 18px; }
.icon-dark { color: var(--text-main); font-size: 18px; }

/* 状态标签 */
.status-chip {
  display: inline-flex; align-items: center; padding: 4px 10px;
  border-radius: 8px; font-size: 12px; font-weight: 600;
}
.status-chip.small { padding: 2px 6px; font-size: 11px; border-radius: 4px; }
.status-chip.success { background: #E6FFF7; color: var(--success-color); }
.status-chip.warning { background: #FFF7E8; color: var(--warning-color); }
.status-chip.primary { background: #edf7f5; color: var(--primary-color); }
.status-chip.info { background: #e2eaea; color: var(--text-secondary); }

/* 通用按钮 */
.primary-btn {
  display: flex; align-items: center; justify-content: center; gap: 6px;
  color: white; border: none; border-radius: 10px; background: var(--primary-color);
  cursor: pointer; font-weight: 600; font-size: 14px;
  transition: 0.3s; box-shadow: 0 4px 12px rgba(8, 127, 114, 0.2);
}
.primary-btn:hover:not(:disabled) { background: var(--primary-hover); transform: translateY(-1px); }
.primary-btn:disabled { opacity: 0.6; cursor: not-allowed; box-shadow: none; }
.primary-outline {
  background: var(--bg-white); color: var(--primary-color);
  border: 1px solid #DCE5FF; box-shadow: none;
}
.primary-outline:hover:not(:disabled) { background: #edf7f5; border-color: var(--primary-color); transform: none; }

.action-btn.ghost {
  background: var(--bg-white); color: var(--primary-color); border: 1px solid #DCE5FF;
  padding: 8px 16px; border-radius: 10px; font-size: 13px; font-weight: 600;
  cursor: pointer; display: flex; align-items: center; gap: 6px; transition: 0.3s; width: 100%; justify-content: center;
}
.action-btn.ghost:hover { background: #edf7f5; border-color: var(--primary-color); }

.danger-btn {
  color: var(--danger-color);
  border-color: #ffd2cc;
}

.danger-btn:hover {
  background: #fff2f0;
  border-color: var(--danger-color);
}

.complete-btn { color: var(--success-color); border-color: #B8EDDF; }
.complete-btn:hover { background: #E6FFF7; border-color: var(--success-color); }

/* =========== 1. 顶部数据看板 =========== */
.qa-dashboard {
  display: flex; justify-content: space-between; align-items: center;
  padding: 14px 22px; flex-shrink: 0;
}
.dashboard-intro { flex: 1; }
.page-title { margin: 0; font-size: 22px; font-weight: 600; color: var(--text-main); }

.header-actions { display: flex; align-items: center; gap: 24px; }
.stats-grid { display: flex; gap: 12px; }
.stat-card {
  display: flex; align-items: center; gap: 10px;
  padding: 0 12px; min-width: 108px;
}
.stat-icon { width: 36px; height: 36px; border-radius: 10px; display: flex; align-items: center; justify-content: center; font-size: 18px; }
.warning-light { background: #FFF7E8; color: var(--warning-color); }
.success-light { background: #E6FFF7; color: var(--success-color); }
.primary-light { background: #edf7f5; color: var(--primary-color); }

.stat-info { display: flex; flex-direction: column; }
.stat-val { font-size: 20px; font-weight: 800; color: var(--text-main); line-height: 1; margin-bottom: 2px; }
.stat-lbl { font-size: 11px; color: var(--text-secondary); white-space: nowrap; }

/* =========== 2. 视频答疑会议区 =========== */
.live-meetings-container {
  display: flex; flex-direction: column; gap: 12px; flex-shrink: 0;
}
.section-heading {
  margin: 0 0 0 4px; font-size: 15px; font-weight: 700; color: var(--text-main);
  display: flex; align-items: center; gap: 6px;
}
.heading-icon { color: var(--danger-color); font-size: 18px;}

.live-meetings-grid {
  display: grid; grid-template-columns: repeat(auto-fit, minmax(400px, 1fr)); gap: 16px;
}

.live-card {
  display: flex; justify-content: space-between; align-items: center;
  padding: 16px 20px; border-radius: 16px; position: relative; overflow: hidden;
  transition: 0.3s;
}
.live-card.is-pending {
  background: #F8FAFC;
  border: 1px solid var(--border-light);
}
.live-card.is-active {
  background: #edf7f5;
  border: 1px solid #DCE5FF;
  box-shadow: 0 8px 24px rgba(8, 127, 114, 0.08);
}

.live-badge {
  position: absolute; top: 0; right: 0;
  background: #FFECE8; color: var(--danger-color); font-size: 11px; font-weight: 700;
  padding: 4px 12px; border-bottom-left-radius: 12px; display: flex; align-items: center; gap: 4px;
}
.live-dot {
  width: 6px; height: 6px; border-radius: 50%; background: var(--danger-color);
  animation: blink 1.5s infinite;
}
@keyframes blink { 0% { opacity: 1; } 50% { opacity: 0.3; } 100% { opacity: 1; } }

.live-card-main { display: flex; align-items: center; gap: 16px; flex: 1; }

.live-info-box { display: flex; flex-direction: column; gap: 6px; }
.live-topic { margin: 0; font-size: 16px; font-weight: 700; color: var(--text-main); }
.live-meta-row { display: flex; align-items: center; gap: 16px; font-size: 12px; color: var(--text-secondary); font-weight: 500;}
.meta-time { display: flex; align-items: center; gap: 4px; color: var(--primary-color); }
.meta-participants { display: flex; align-items: center; gap: 4px; color: #10B981; }
.meta-participants.pending { color: var(--text-secondary); }
.meta-status { color: var(--text-secondary); }

.live-card-action {
  margin-left: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 132px;
}

.pulse-btn {
  padding: 10px 20px; font-size: 14px;
  animation: pulse-ring 2s infinite;
}
@keyframes pulse-ring {
  0% { box-shadow: 0 0 0 0 rgba(8, 127, 114, 0.4); }
  70% { box-shadow: 0 0 0 6px rgba(8, 127, 114, 0); }
  100% { box-shadow: 0 0 0 0 rgba(8, 127, 114, 0); }
}

/* =========== 3. 三栏主布局 =========== */
.qa-main-grid {
  display: grid;
  grid-template-columns: 300px minmax(300px, 1.2fr) minmax(300px, 1fr);
  gap: 20px;
  flex: 1; min-height: 0; overflow: hidden;
}

.panel-col {
  display: flex; flex-direction: column; padding: 20px; min-height: 0; overflow: hidden;
}
.panel-body {
  flex: 1; display: flex; flex-direction: column; min-height: 0;
}
.scroll-body {
  overflow-y: auto; padding-right: 6px;
}
.scroll-body::-webkit-scrollbar { width: 4px; }
.scroll-body::-webkit-scrollbar-thumb { background: #E5E6EB; border-radius: 10px; }
.no-padding { padding-right: 0; }

/* --- 左侧：筛选 + 列表 --- */
.filter-row { margin-bottom: 14px; }
.filter-select { width: 100%; max-width: 280px; }
.panel-col:only-child { grid-column: 1 / -1; }
.filter-select :deep(.el-input__wrapper) {
  background-color: #F7F8FA; border-radius: 10px; box-shadow: none; border: 1px solid transparent; height: 40px; padding: 0 14px; transition: 0.3s;
}
.filter-select :deep(.el-input__wrapper.is-focus) { background-color: var(--bg-white); border-color: var(--primary-color); box-shadow: 0 0 0 3px rgba(8, 127, 114, 0.1); }

.question-list { display: flex; flex-direction: column; gap: 10px; }
.question-item {
  padding: 14px; border: 1px solid var(--border-light); border-radius: 14px;
  background: #F7F8FA; cursor: pointer; transition: 0.25s;
  display: flex; flex-direction: column; gap: 6px;
}
.question-item:hover { background: var(--bg-white); border-color: #DCE5FF; }
.question-item.is-active { background: #edf7f5; border-color: var(--el-color-primary); box-shadow: 0 4px 12px rgba(26,98,255,0.08); }

.q-item-header { display: flex; justify-content: space-between; align-items: center; }
.q-time { font-size: 11px; color: var(--text-secondary); }
.q-title { font-size: 14px; font-weight: 600; color: var(--text-main); line-height: 1.4; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.q-course { font-size: 12px; color: var(--text-secondary); }

.empty-hint { padding: 40px 0; text-align: center; color: var(--text-secondary); font-size: 13px; }

/* --- 中间：详情 & 消息 --- */
.detail-col { padding: 0; }
.detail-col:last-child { grid-column: 2 / -1; }
.detail-header-box { padding: 20px; border-bottom: 1px solid var(--border-light); background: var(--bg-white); }
.detail-title-row { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; margin-bottom: 6px; }
.detail-title { margin: 0; font-size: 18px; font-weight: 700; color: var(--text-main); line-height: 1.4; }
.detail-meta { font-size: 12px; color: var(--text-secondary); display: block; margin-bottom: 14px; }

.question-bubble {
  background: #edf7f5; padding: 14px; border-radius: 14px; border-top-left-radius: 4px;
}
.question-bubble p { margin: 0; font-size: 14px; color: var(--text-main); line-height: 1.6; white-space: pre-wrap; }

.messages-area { padding: 20px; display: flex; flex-direction: column; gap: 16px; }
.messages-header {
  display: flex; align-items: center; gap: 6px;
  font-size: 14px; font-weight: 600; color: var(--text-regular);
}

.msg-bubble { display: flex; flex-direction: column; max-width: 92%; }
.msg-bubble.teacher { align-self: flex-end; align-items: flex-end; }
.msg-bubble.student { align-self: flex-start; }

.msg-sender { font-size: 12px; font-weight: 600; margin-bottom: 4px; }
.teacher .msg-sender { color: var(--primary-color); }
.student .msg-sender { color: var(--text-secondary); }

.msg-content { padding: 12px 16px; border-radius: 14px; font-size: 14px; line-height: 1.6; }
.teacher .msg-content { background: #edf7f5; color: var(--text-main); border-top-right-radius: 4px; }
.student .msg-content { background: #F7F8FA; color: var(--text-main); border-top-left-radius: 4px; }
.msg-content p { margin: 0; white-space: pre-wrap; }

.empty-msg-hint { text-align: center; color: var(--text-secondary); font-size: 13px; padding: 20px 0; }

/* --- 右侧：处理区 --- */
.action-col { padding: 20px; }
.action-body { display: flex; flex-direction: column; gap: 0; }

.section-label {
  display: flex; align-items: center; gap: 6px;
  font-size: 13px; font-weight: 600; color: var(--text-regular); margin-bottom: 10px;
}

.reply-section,
.meeting-section,
.status-section {
  display: flex; flex-direction: column; gap: 10px;
}

.reply-btn { padding: 10px; font-size: 14px; margin-top: 4px; }

.section-divider { height: 1px; background: var(--border-light); margin: 18px 0; }

.modern-input :deep(.el-input__wrapper),
.modern-textarea :deep(.el-textarea__inner),
.modern-datepicker :deep(.el-input__wrapper) {
  background-color: #F7F8FA; border-radius: 10px; box-shadow: none; border: 1px solid transparent; transition: 0.3s;
}
.modern-input :deep(.el-input__wrapper) { height: 42px; padding: 0 14px; }
.modern-textarea :deep(.el-textarea__inner) { padding: 12px 14px; resize: none; font-family: inherit; }
:deep(.el-input__wrapper.is-focus),
:deep(.el-textarea__inner:focus) { background-color: var(--bg-white); border-color: var(--primary-color); box-shadow: 0 0 0 3px rgba(8, 127, 114, 0.1); }

.modern-datepicker { width: 100%; }

/* 空状态 */
.empty-state {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 40px;
}
.empty-state p { color: var(--text-secondary); font-size: 14px; }

/* =========== 响应式 =========== */
@media (max-width: 1200px) {
  .qa-main-grid { grid-template-columns: 280px 1fr; }
  .action-col { grid-column: 1 / -1; }
}

@media (max-width: 768px) {
  .wenshu-qa-container { padding: 16px; }
  .qa-dashboard { flex-direction: column; align-items: stretch; gap: 16px; }
  .header-actions { flex-direction: column; align-items: stretch; }
  .stats-grid { overflow-x: auto; }
  .live-meetings-grid { grid-template-columns: 1fr; }
  .live-card-main { flex-direction: column; align-items: flex-start; }
  .live-card-action { margin-left: 0; margin-top: 12px; width: 100%; }
  .live-card-action button { width: 100%; justify-content: center; }
  .qa-main-grid { grid-template-columns: 1fr; overflow-y: auto; }
  .detail-col:last-child { grid-column: 1 / -1; }
  .panel-col { overflow: visible; min-height: 400px; }
}
</style>
