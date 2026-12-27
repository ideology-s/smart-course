<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Check, EditPen, Key, Lock, Message, User } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../../stores/user'
import { updateProfile, changePassword, sendVerificationCode } from '../../api/auth'
import { getClasses, type TeachingClass } from '../../api/classes'
import { uploadFile } from '../../api/resources'

const userStore = useUserStore()
const saving = ref(false)
const classes = ref<TeachingClass[]>([])
const classesLoading = ref(false)
const avatarUploading = ref(false)
const avatarInputRef = ref<HTMLInputElement | null>(null)

const profile = reactive({
  realName: '',
  email: '',
  school: '',
  department: '',
  title: '',
})

const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})
const passwordDialogVisible = ref(false)
const passwordSaving = ref(false)

const emailDialogVisible = ref(false)
const emailSaving = ref(false)
const emailCodeSending = ref(false)
const emailCountdown = ref(0)
let emailTimer: ReturnType<typeof setInterval> | null = null
const emailForm = reactive({
  newEmail: '',
  code: '',
})

const user = computed(() => userStore.state.user)

function initProfile() {
  if (user.value) {
    profile.realName = user.value.realName || ''
    profile.email = user.value.email || ''
    const p = (user.value.profile as Record<string, unknown>) || {}
    profile.school = (p.school as string) || ''
    profile.department = (p.department as string) || ''
    profile.title = (p.title as string) || ''
  }
}

async function handleSaveProfile() {
  saving.value = true
  try {
    await updateProfile({
      realName: profile.realName || undefined,
      school: profile.school || undefined,
      department: profile.department || undefined,
      title: profile.title || undefined,
    })
    await userStore.fetchUser()
    initProfile()
    ElMessage.success('资料已保存')
  } catch {
    // handled by interceptor
  } finally {
    saving.value = false
  }
}

async function handleChangePassword() {
  if (!passwordForm.oldPassword || !passwordForm.newPassword) {
    ElMessage.warning('请填写完整')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  if (passwordForm.newPassword.length < 6) {
    ElMessage.warning('新密码长度不能少于6位')
    return
  }

  passwordSaving.value = true
  try {
    await changePassword({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
      confirmPassword: passwordForm.confirmPassword,
    })
    ElMessage.success('密码修改成功')
    passwordDialogVisible.value = false
    passwordForm.oldPassword = ''
    passwordForm.newPassword = ''
    passwordForm.confirmPassword = ''
  } catch {
    // handled by interceptor
  } finally {
    passwordSaving.value = false
  }
}

async function fetchClasses() {
  classesLoading.value = true
  try {
    const res = await getClasses({ page: 1, pageSize: 50 })
    classes.value = res.data.records
  } catch {
    // handled by interceptor
  } finally {
    classesLoading.value = false
  }
}

function openEmailDialog() {
  emailForm.newEmail = ''
  emailForm.code = ''
  emailCountdown.value = 0
  if (emailTimer) { clearInterval(emailTimer); emailTimer = null }
  emailDialogVisible.value = true
}

async function handleSendEmailCode() {
  if (!emailForm.newEmail.trim()) {
    ElMessage.warning('请输入新邮箱')
    return
  }
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(emailForm.newEmail.trim())) {
    ElMessage.warning('请输入正确的邮箱格式')
    return
  }
  emailCodeSending.value = true
  try {
    await sendVerificationCode({ email: emailForm.newEmail.trim(), purpose: 'UPDATE_EMAIL' })
    ElMessage.success('验证码已发送，请查收邮箱')
    emailCountdown.value = 60
    emailTimer = setInterval(() => {
      emailCountdown.value--
      if (emailCountdown.value <= 0) {
        if (emailTimer) { clearInterval(emailTimer); emailTimer = null }
      }
    }, 1000)
  } catch {
    // handled by interceptor
  } finally {
    emailCodeSending.value = false
  }
}

async function handleChangeEmail() {
  if (!emailForm.newEmail.trim()) {
    ElMessage.warning('请输入新邮箱')
    return
  }
  if (!emailForm.code.trim()) {
    ElMessage.warning('请输入验证码')
    return
  }
  emailSaving.value = true
  try {
    await updateProfile({ email: emailForm.newEmail.trim(), emailCode: emailForm.code.trim() })
    await userStore.fetchUser()
    ElMessage.success('邮箱更换成功')
    emailDialogVisible.value = false
  } catch {
    // handled by interceptor
  } finally {
    emailSaving.value = false
  }
}

function triggerAvatarUpload() {
  avatarInputRef.value?.click()
}

async function handleAvatarChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return

  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择图片文件')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('图片大小不能超过 5MB')
    return
  }

  avatarUploading.value = true
  try {
    const uploadRes = await uploadFile(file)
    await updateProfile({ avatarUrl: uploadRes.data.fileUrl })
    await userStore.fetchUser()
    ElMessage.success('头像更新成功')
  } catch {
    // handled by interceptor
  } finally {
    avatarUploading.value = false
    input.value = ''
  }
}

function parseCourseInfo(courseInfoJson: string): Record<string, unknown> {
  try {
    return JSON.parse(courseInfoJson || '{}')
  } catch {
    return {}
  }
}

onMounted(() => {
  initProfile()
  fetchClasses()
})
</script>

<template>
  <section class="profile-container">

    <header class="profile-hero">
      <div class="hero-titles">
        <h1 class="page-title">个人中心</h1>
        <p class="page-desc">管理您的个人资料、账号安全与教学信息。</p>
      </div>
      <button class="save-btn" type="button" :disabled="saving" @click="handleSaveProfile">
        <el-icon><Check /></el-icon> {{ saving ? '保存中...' : '保存更改' }}
      </button>
    </header>

    <div class="profile-content-scroll">

      <article class="modern-card profile-card">
        <div class="card-header">
          <div class="card-title">
            <el-icon class="icon-blue"><User /></el-icon>
            <h2>基本资料</h2>
          </div>
        </div>

        <div class="profile-body">
          <div class="avatar-section">
            <input
              ref="avatarInputRef"
              type="file"
              accept="image/*"
              style="display: none;"
              @change="handleAvatarChange"
            />
            <div class="avatar-wrapper">
              <el-avatar
                :size="100"
                :src="user?.avatarUrl || `https://api.dicebear.com/7.x/notionists/svg?seed=${user?.username || 'default'}`"
                class="user-avatar"
              />
              <button class="avatar-edit-btn" type="button" aria-label="更换头像" :disabled="avatarUploading" @click="triggerAvatarUpload">
                <el-icon v-if="avatarUploading" class="is-loading"><EditPen /></el-icon>
                <el-icon v-else><EditPen /></el-icon>
              </button>
            </div>
            <span class="avatar-hint">支持 JPG、PNG 格式，最大 5MB</span>
          </div>

          <div class="form-section">
            <div class="form-group">
              <label class="form-label">真实姓名</label>
              <el-input v-model="profile.realName" class="modern-input" placeholder="请输入真实姓名" />
            </div>
            <div class="form-group">
              <label class="form-label">工号 (不可修改)</label>
              <el-input :model-value="user?.username || ''" disabled class="modern-input" />
            </div>
            <div class="form-group">
              <label class="form-label">学校</label>
              <el-input v-model="profile.school" class="modern-input" placeholder="请输入学校" />
            </div>
            <div class="form-group">
              <label class="form-label">邮箱</label>
              <el-input v-model="profile.email" class="modern-input" disabled placeholder="请输入邮箱" />
            </div>
            <div class="form-group">
              <label class="form-label">院系</label>
              <el-input v-model="profile.department" class="modern-input" placeholder="请输入院系" />
            </div>
            <div class="form-group">
              <label class="form-label">职称</label>
              <el-input v-model="profile.title" class="modern-input" placeholder="请输入职称" />
            </div>
          </div>
        </div>
      </article>

      <article class="modern-card class-card">
        <div class="card-header">
          <div class="card-title">
            <el-icon class="icon-green"><Message /></el-icon>
            <h2>我的教学班</h2>
          </div>
        </div>
        <div v-if="classesLoading" class="classes-loading">
          <el-icon class="is-loading"><Key /></el-icon> 加载中...
        </div>
        <div v-else-if="classes.length === 0" class="classes-empty">
          <p>暂无教学班</p>
          <p class="classes-hint">可在课程管理中创建教学班</p>
        </div>
        <div v-else class="class-list">
          <div v-for="cls in classes" :key="cls.id" class="class-item">
            <div class="class-info">
              <h3>{{ cls.className }}</h3>
              <p>{{ cls.semester }} · {{ parseCourseInfo(cls.courseInfoJson).courseName || '未命名课程' }}</p>
            </div>
            <div class="class-meta">
              <span class="class-code">邀请码：{{ cls.inviteCode }}</span>
              <span class="class-status" :class="cls.status === 'OPEN' ? 'status-open' : 'status-archived'">
                {{ cls.status === 'OPEN' ? '进行中' : '已归档' }}
              </span>
            </div>
          </div>
        </div>
      </article>

      <article class="modern-card account-card">
        <div class="card-header">
          <div class="card-title">
            <el-icon class="icon-warn"><Lock /></el-icon>
            <h2>账号与安全</h2>
          </div>
        </div>

        <div class="account-list">
          <div class="account-item">
            <div class="item-left">
              <div class="item-icon-box orange-light">
                <el-icon><Key /></el-icon>
              </div>
              <div class="item-info">
                <h3>登录密码</h3>
                <p>已设置。建议您定期更改密码以保护账号安全。</p>
              </div>
            </div>
            <button class="action-btn ghost" type="button" @click="passwordDialogVisible = true">修改密码</button>
          </div>

          <div class="account-item">
            <div class="item-left">
              <div class="item-icon-box blue-light">
                <el-icon><Message /></el-icon>
              </div>
              <div class="item-info">
                <h3>绑定邮箱</h3>
                <p>当前绑定：{{ user?.email || '未设置' }}</p>
              </div>
            </div>
            <button class="action-btn ghost" type="button" @click="openEmailDialog">更换邮箱</button>
          </div>
        </div>
      </article>

    </div>

    <el-dialog v-model="passwordDialogVisible" title="修改密码" width="400px" :close-on-click-modal="false">
      <el-form label-width="80px">
        <el-form-item label="旧密码">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password placeholder="请输入当前密码" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="passwordForm.newPassword" type="password" show-password placeholder="请输入新密码（至少6位）" />
        </el-form-item>
        <el-form-item label="确认密码">
          <el-input v-model="passwordForm.confirmPassword" type="password" show-password placeholder="请再次输入新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="passwordDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSaving" @click="handleChangePassword">确认修改</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="emailDialogVisible" title="更换邮箱" width="420px" :close-on-click-modal="false">
      <el-form label-width="80px">
        <el-form-item label="当前邮箱">
          <el-input :model-value="user?.email || '未设置'" disabled />
        </el-form-item>
        <el-form-item label="新邮箱">
          <el-input v-model="emailForm.newEmail" placeholder="请输入新邮箱地址" />
        </el-form-item>
        <el-form-item label="验证码">
          <div style="display: flex; gap: 10px; width: 100%;">
            <el-input v-model="emailForm.code" placeholder="请输入验证码" style="flex: 1;" />
            <el-button
              type="primary"
              :disabled="emailCountdown > 0 || emailCodeSending"
              :loading="emailCodeSending"
              @click="handleSendEmailCode"
              style="white-space: nowrap;"
            >
              {{ emailCountdown > 0 ? `${emailCountdown}s 后重发` : '发送验证码' }}
            </el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="emailDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="emailSaving" @click="handleChangeEmail">确认更换</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.profile-container {
  --primary-color: #2fb8aa;
  --primary-hover: #26a79a;
  --warning-color: #FF7D00;
  --text-main: #1D2129;
  --text-regular: #4E5969;
  --text-secondary: #86909C;
  --border-light: #F2F3F5;
  --bg-white: #FFFFFF;
  --card-shadow: 0 4px 20px rgba(0, 0, 0, 0.03);

  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 20px;
  height: 100%;
  padding: 24px 28px;
  background: #f2f6fb;
  box-sizing: border-box;
}

.profile-hero {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: var(--bg-white);
  border-radius: 12px;
  padding: 24px 32px;
  box-shadow: var(--card-shadow);
  border: 1px solid var(--border-light);
  flex-shrink: 0;
}

.page-title { margin: 0 0 8px 0; font-size: 22px; font-weight: 700; color: var(--text-main); }
.page-desc { margin: 0; font-size: 14px; color: var(--text-secondary); line-height: 1.5; }

.save-btn {
  background: var(--primary-color);
  color: white; border: none;
  padding: 10px 24px; border-radius: 8px; font-size: 14px; font-weight: 600;
  cursor: pointer; display: flex; align-items: center; gap: 6px;
  box-shadow: 0 4px 12px rgba(47, 184, 170, 0.2); transition: 0.3s;
}
.save-btn:hover { background: var(--primary-hover); transform: translateY(-2px); }

.profile-content-scroll {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 20px;
  padding-bottom: 20px;
}

.modern-card {
  background: var(--bg-white);
  border-radius: 12px;
  padding: 28px 32px;
  box-shadow: var(--card-shadow);
  border: 1px solid var(--border-light);
}

.card-header { margin-bottom: 24px; border-bottom: 1px solid var(--border-light); padding-bottom: 16px; }
.card-title { display: flex; align-items: center; gap: 10px; }
.card-title h2 { margin: 0; font-size: 18px; font-weight: 700; color: var(--text-main); }
.icon-blue { color: var(--primary-color); font-size: 20px; }
.icon-warn { color: var(--warning-color); font-size: 20px; }
.icon-green { color: #10b981; font-size: 20px; }

.profile-body {
  display: flex;
  gap: 48px;
  align-items: flex-start;
}

.avatar-section {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  width: 140px;
  flex-shrink: 0;
}

.avatar-wrapper {
  position: relative;
  width: 100px; height: 100px;
  border-radius: 50%;
  padding: 4px;
  border: 2px dashed #E5E6EB;
}

.user-avatar { width: 100%; height: 100%; border-radius: 50%; }

.avatar-edit-btn {
  position: absolute; right: -4px; bottom: 0;
  width: 32px; height: 32px; border-radius: 50%;
  background: var(--primary-color); color: white;
  border: 3px solid var(--bg-white);
  display: flex; align-items: center; justify-content: center;
  cursor: pointer; transition: 0.3s;
}
.avatar-edit-btn:hover { transform: scale(1.1); background: var(--primary-hover); }

.avatar-hint { font-size: 12px; color: var(--text-secondary); text-align: center; }

.form-section {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 24px 32px;
}

.form-group { display: flex; flex-direction: column; gap: 8px; }
.form-label { font-size: 13px; font-weight: 600; color: var(--text-regular); }

.modern-input :deep(.el-input__wrapper) {
  background-color: #F7F8FA;
  border-radius: 8px;
  box-shadow: none;
  border: 1px solid transparent;
  height: 44px;
  padding: 0 16px;
  transition: all 0.3s;
}
.modern-input :deep(.el-input__wrapper:hover) { background-color: #F2F3F5; }
.modern-input :deep(.el-input__wrapper.is-focus) {
  background-color: var(--bg-white);
  border-color: var(--primary-color);
  box-shadow: 0 0 0 3px rgba(47, 184, 170, 0.1);
}
.modern-input :deep(.is-disabled .el-input__wrapper) {
  background-color: #F2F3F5;
  color: var(--text-secondary);
}

.account-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.account-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px 24px;
  background: #F7F8FA;
  border-radius: 12px;
  border: 1px solid transparent;
  transition: 0.3s;
}

.account-item:hover {
  background: var(--bg-white);
  border-color: var(--border-light);
  box-shadow: 0 4px 12px rgba(0,0,0,0.03);
}

.item-left { display: flex; align-items: center; gap: 16px; }

.item-icon-box {
  width: 46px; height: 46px; border-radius: 12px;
  display: flex; align-items: center; justify-content: center; font-size: 20px;
}
.orange-light { background: #FFF7E8; color: var(--warning-color); }
.blue-light { background: #F0F4FF; color: #3B82F6; }

.item-info h3 { margin: 0 0 6px 0; font-size: 15px; font-weight: 700; color: var(--text-main); }
.item-info p { margin: 0; font-size: 13px; color: var(--text-secondary); }

.action-btn.ghost {
  background: var(--bg-white);
  color: var(--primary-color);
  border: 1px solid #DCE5FF;
  padding: 8px 20px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: 0.3s;
}
.action-btn.ghost:hover { background: #F0F9F8; border-color: var(--primary-color); }

.classes-loading {
  display: flex; align-items: center; gap: 8px;
  padding: 20px 0; color: var(--text-secondary); font-size: 14px;
}

.classes-empty {
  text-align: center; padding: 24px 0;
}
.classes-empty p { margin: 0; color: var(--text-secondary); font-size: 14px; }
.classes-hint { margin-top: 4px !important; font-size: 13px !important; }

.class-list { display: flex; flex-direction: column; gap: 12px; }

.class-item {
  display: flex; align-items: center; justify-content: space-between;
  padding: 16px 20px; background: #F7F8FA; border-radius: 10px;
  border: 1px solid transparent; transition: 0.3s;
}
.class-item:hover {
  background: var(--bg-white); border-color: var(--border-light);
  box-shadow: 0 4px 12px rgba(0,0,0,0.03);
}

.class-info h3 { margin: 0 0 4px 0; font-size: 15px; font-weight: 600; color: var(--text-main); }
.class-info p { margin: 0; font-size: 13px; color: var(--text-secondary); }

.class-meta {
  display: flex;
  align-items: center;
  gap: 12px;
}

.class-code {
  font-size: 12px;
  color: var(--text-secondary);
  background: #F0F4FF;
  padding: 4px 10px;
  border-radius: 6px;
}

.class-status {
  padding: 4px 12px; border-radius: 6px; font-size: 12px; font-weight: 600;
}
.status-open { color: #10b981; background: #ecfdf5; }
.status-archived { color: var(--text-secondary); background: #f2f3f5; }

@media (max-width: 960px) {
  .profile-body { flex-direction: column; align-items: center; gap: 32px; }
  .form-section { width: 100%; }
}

@media (max-width: 640px) {
  .profile-container { padding: 16px; }
  .profile-hero { flex-direction: column; align-items: stretch; gap: 16px; }
  .form-section { grid-template-columns: 1fr; }
  .account-item { flex-direction: column; align-items: stretch; gap: 16px; }
  .action-btn.ghost { width: 100%; }
  .class-item { flex-direction: column; align-items: flex-start; gap: 12px; }
}
</style>
