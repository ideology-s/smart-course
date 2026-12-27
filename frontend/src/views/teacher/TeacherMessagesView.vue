<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import { getConversations, getConversation, sendMessage, markConversationAsRead } from '../../api/messages'
import { getTeacherStudents } from '../../api/teacherStudents'
import { ElMessage } from 'element-plus'
import type { Conversation, Message } from '../../api/messages'

interface Student {
  id: number
  name: string
  studentNo: string
  className: string
}

const conversations = ref<Conversation[]>([])
const students = ref<Student[]>([])
const loading = ref(false)
const selectedUserId = ref<number | null>(null)
const selectedUserName = ref('')
const messages = ref<Message[]>([])
const newMessage = ref('')
const messagesContainer = ref<HTMLElement | null>(null)
const activeTab = ref<'conversations' | 'contacts'>('conversations')

async function loadConversations() {
  loading.value = true
  try {
    const res = await getConversations()
    conversations.value = res.data || []
  } catch {
    conversations.value = []
  } finally {
    loading.value = false
  }
}

async function loadStudents() {
  try {
    const res = await getTeacherStudents({ pageSize: 200 })
    students.value = (res.data?.records || []).map((s: any) => ({
      id: s.id,
      name: s.name || s.studentNo,
      studentNo: s.studentNo || '',
      className: s.className || '',
    }))
  } catch {
    students.value = []
  }
}

async function openConversation(userId: number, userName: string) {
  selectedUserId.value = userId
  selectedUserName.value = userName
  try {
    const res = await getConversation(userId)
    messages.value = res.data || []
    await markConversationAsRead(userId)
    await nextTick()
    scrollToBottom()
  } catch {
    messages.value = []
  }
}

function startChat(student: Student) {
  activeTab.value = 'conversations'
  openConversation(student.id, student.name)
}

async function handleSend() {
  if (!newMessage.value.trim() || !selectedUserId.value) return
  try {
    await sendMessage({ receiverId: selectedUserId.value, content: newMessage.value.trim() })
    newMessage.value = ''
    const res = await getConversation(selectedUserId.value)
    messages.value = res.data || []
    await nextTick()
    scrollToBottom()
    await loadConversations()
  } catch {
    ElMessage.error('发送失败')
  }
}

function scrollToBottom() {
  if (messagesContainer.value) {
    messagesContainer.value.scrollTop = messagesContainer.value.scrollHeight
  }
}

function formatTime(time: string): string {
  if (!time) return ''
  const d = new Date(time)
  const now = new Date()
  const isToday = d.toDateString() === now.toDateString()
  if (isToday) {
    return `${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')}`
  }
  return `${(d.getMonth() + 1).toString().padStart(2, '0')}-${d.getDate().toString().padStart(2, '0')} ${d.getHours().toString().padStart(2, '0')}:${d.getMinutes().toString().padStart(2, '0')}`
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    handleSend()
  }
}

onMounted(() => {
  loadConversations()
  loadStudents()
})
</script>

<template>
  <div class="messages-page">
    <div class="messages-sidebar">
      <div class="sidebar-header">
        <h2>教师私信</h2>
      </div>

      <div class="sidebar-tabs">
        <button :class="{ active: activeTab === 'conversations' }" @click="activeTab = 'conversations'">
          对话
          <span v-if="conversations.length" class="tab-count">{{ conversations.length }}</span>
        </button>
        <button :class="{ active: activeTab === 'contacts' }" @click="activeTab = 'contacts'">
          学生
          <span v-if="students.length" class="tab-count">{{ students.length }}</span>
        </button>
      </div>

      <div class="sidebar-list">
        <template v-if="activeTab === 'conversations'">
          <div v-if="loading" class="loading-state">加载中...</div>
          <div v-else-if="conversations.length === 0" class="empty-state">暂无对话</div>
          <div
            v-for="conv in conversations"
            :key="conv.userId"
            class="list-item"
            :class="{ active: selectedUserId === conv.userId }"
            @click="openConversation(conv.userId, conv.userName)"
          >
            <div class="item-avatar">{{ conv.userName?.charAt(0) || '?' }}</div>
            <div class="item-info">
              <div class="item-name">{{ conv.userName }}</div>
              <div class="item-last">{{ conv.lastMessage }}</div>
            </div>
            <div class="item-meta">
              <div class="item-time">{{ formatTime(conv.lastTime) }}</div>
              <div v-if="conv.unreadCount > 0" class="item-badge">{{ conv.unreadCount }}</div>
            </div>
          </div>
        </template>

        <template v-else>
          <div v-if="students.length === 0" class="empty-state">暂无学生</div>
          <div
            v-for="s in students"
            :key="s.id"
            class="list-item"
            :class="{ active: selectedUserId === s.id }"
            @click="startChat(s)"
          >
            <div class="item-avatar">{{ s.name?.charAt(0) || '?' }}</div>
            <div class="item-info">
              <div class="item-name">{{ s.name }}</div>
              <div class="item-detail">{{ s.studentNo }} · {{ s.className }}</div>
            </div>
          </div>
        </template>
      </div>
    </div>

    <div class="messages-main">
      <div v-if="!selectedUserId" class="no-chat">
        <div class="no-chat-icon">💬</div>
        <p>选择一个对话开始聊天</p>
      </div>
      <template v-else>
        <div class="chat-header">
          <h3>{{ selectedUserName }}</h3>
        </div>
        <div ref="messagesContainer" class="chat-messages">
          <div
            v-for="msg in messages"
            :key="msg.id"
            class="message-bubble"
            :class="msg.senderId === selectedUserId ? 'received' : 'sent'"
          >
            <div class="bubble-content">{{ msg.content }}</div>
            <div class="bubble-time">{{ formatTime(msg.createdAt) }}</div>
          </div>
        </div>
        <div class="chat-input">
          <el-input
            v-model="newMessage"
            type="textarea"
            :rows="2"
            placeholder="输入消息..."
            @keydown="handleKeydown"
          />
          <el-button type="primary" @click="handleSend" :disabled="!newMessage.trim()">发送</el-button>
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.messages-page {
  display: flex;
  height: calc(100vh - 56px);
  background: #f5f7fa;
}

.messages-sidebar {
  width: 320px;
  background: white;
  border-right: 1px solid #ebeef5;
  display: flex;
  flex-direction: column;
}

.sidebar-header {
  padding: 16px 20px;
  border-bottom: 1px solid #ebeef5;
}

.sidebar-header h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}

.sidebar-tabs {
  display: flex;
  border-bottom: 1px solid #ebeef5;
}

.sidebar-tabs button {
  flex: 1;
  padding: 12px;
  border: none;
  background: none;
  font-size: 14px;
  font-weight: 500;
  color: #86909c;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border-bottom: 2px solid transparent;
  transition: all 0.2s;
}

.sidebar-tabs button.active {
  color: #3b82f6;
  border-bottom-color: #3b82f6;
}

.tab-count {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 10px;
  background: #f0f0f0;
  color: #64748b;
}

.sidebar-tabs button.active .tab-count {
  background: #eff6ff;
  color: #3b82f6;
}

.sidebar-list {
  flex: 1;
  overflow-y: auto;
}

.list-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 20px;
  cursor: pointer;
  border-bottom: 1px solid #f5f5f5;
  transition: background 0.2s;
}

.list-item:hover {
  background: #f8fafc;
}

.list-item.active {
  background: #eff6ff;
}

.item-avatar {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: #3b82f6;
  color: white;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  font-weight: 600;
  flex-shrink: 0;
}

.item-info {
  flex: 1;
  min-width: 0;
}

.item-name {
  font-size: 14px;
  font-weight: 600;
  color: #1d2129;
}

.item-last {
  font-size: 12px;
  color: #86909c;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-top: 2px;
}

.item-detail {
  font-size: 12px;
  color: #86909c;
  margin-top: 2px;
}

.item-meta {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.item-time {
  font-size: 11px;
  color: #c0c4cc;
}

.item-badge {
  background: #f56c6c;
  color: white;
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 10px;
  min-width: 18px;
  text-align: center;
}

.messages-main {
  flex: 1;
  display: flex;
  flex-direction: column;
}

.no-chat {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #c0c4cc;
}

.no-chat-icon {
  font-size: 48px;
  margin-bottom: 12px;
}

.chat-header {
  padding: 14px 20px;
  background: white;
  border-bottom: 1px solid #ebeef5;
}

.chat-header h3 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
}

.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.message-bubble {
  max-width: 70%;
  display: flex;
  flex-direction: column;
}

.message-bubble.sent {
  align-self: flex-end;
}

.message-bubble.received {
  align-self: flex-start;
}

.bubble-content {
  padding: 10px 14px;
  border-radius: 12px;
  font-size: 14px;
  line-height: 1.5;
  word-break: break-word;
}

.message-bubble.sent .bubble-content {
  background: #3b82f6;
  color: white;
  border-bottom-right-radius: 4px;
}

.message-bubble.received .bubble-content {
  background: #f0f0f0;
  color: #1d2129;
  border-bottom-left-radius: 4px;
}

.bubble-time {
  font-size: 11px;
  color: #c0c4cc;
  margin-top: 4px;
}

.message-bubble.sent .bubble-time {
  text-align: right;
}

.chat-input {
  display: flex;
  gap: 12px;
  padding: 16px 20px;
  background: white;
  border-top: 1px solid #ebeef5;
  align-items: flex-end;
}

.chat-input .el-textarea {
  flex: 1;
}

.loading-state,
.empty-state {
  padding: 40px 20px;
  text-align: center;
  color: #c0c4cc;
  font-size: 14px;
}
</style>

