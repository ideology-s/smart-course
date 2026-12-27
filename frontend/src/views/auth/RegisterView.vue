<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { sendVerificationCode } from '../../api/auth'
import { useUserStore } from '../../stores/user'

type RegisterRole = 'student' | 'teacher'

const router = useRouter()
const userStore = useUserStore()

const role = ref<RegisterRole>('student')
const isSubmitting = ref(false)
const isSendingCode = ref(false)
const codeCountdown = ref(0)
const errorMessage = ref('')
let codeTimer: number | undefined

const form = reactive({
  school: '',
  identifier: '',
  email: '',
  code: '',
  password: '',
  confirmPassword: '',
  realName: '',
})

const universityOptions = [
  '东北大学',
  '清华大学',
  '北京大学',
  '浙江大学',
  '上海交通大学',
  '复旦大学',
  '哈尔滨工业大学',
]
const identifierLabel = computed(() => (role.value === 'student' ? '学号' : '工号'))
const identifierPlaceholder = computed(() =>
  role.value === 'student' ? '请输入学号' : '请输入工号',
)

const codeButtonText = computed(() => {
  if (isSendingCode.value) return '发送中...'
  return codeCountdown.value > 0 ? `${codeCountdown.value}s` : '获取验证码'
})
const isCodeButtonDisabled = computed(() => isSendingCode.value || codeCountdown.value > 0)
const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const setRole = (nextRole: RegisterRole) => {
  role.value = nextRole
}

const startCodeCountdown = () => {
  codeCountdown.value = 60
  if (codeTimer) window.clearInterval(codeTimer)
  codeTimer = window.setInterval(() => {
    codeCountdown.value -= 1
    if (codeCountdown.value <= 0 && codeTimer) {
      window.clearInterval(codeTimer)
      codeTimer = undefined
    }
  }, 1000)
}

const handleCodeClick = async () => {
  errorMessage.value = ''

  if (!form.email.trim()) {
    errorMessage.value = '邮箱不能为空'
    return
  }
  if (!emailPattern.test(form.email.trim())) {
    errorMessage.value = '邮箱格式不正确'
    return
  }

  isSendingCode.value = true
  try {
    await sendVerificationCode({
      email: form.email.trim(),
      purpose: 'REGISTER',
    })
    startCodeCountdown()
    ElMessage.success({ message: '验证码已发送，请查收邮箱', duration: 2200 })
  } catch (err: any) {
    errorMessage.value = err?.message || '验证码发送失败，请稍后重试'
  } finally {
    isSendingCode.value = false
  }
}

const validateForm = () => {
  if (!form.school) return '学校不能为空'
  if (!form.identifier.trim()) return `${identifierLabel.value}不能为空`
  if (!form.email.trim()) return '邮箱不能为空'
  if (!emailPattern.test(form.email.trim())) return '邮箱格式不正确'
  if (!form.code.trim()) return '验证码不能为空'
  if (!form.password) return '密码不能为空'
  if (form.password.length < 6) return '密码长度不能少于6位'
  if (!form.confirmPassword) return '确认密码不能为空'
  if (form.password !== form.confirmPassword) return '两次密码必须一致'

  return ''
}

const handleSubmit = async () => {
  errorMessage.value = ''

  const message = validateForm()
  if (message) {
    errorMessage.value = message
    return
  }

  isSubmitting.value = true

  try {
    await userStore.register({
      userType: role.value === 'student' ? 'STUDENT' : 'TEACHER',
      school: form.school,
      studentNo: role.value === 'student' ? form.identifier.trim() : undefined,
      teacherNo: role.value === 'teacher' ? form.identifier.trim() : undefined,
      email: form.email.trim(),
      code: form.code.trim(),
      password: form.password,
      confirmPassword: form.confirmPassword,
      realName: form.realName.trim() || undefined,
    })

    ElMessage.success({ message: '注册成功，请登录', duration: 2200 })
    router.push('/login')
  } catch (err: any) {
    errorMessage.value = err?.message || '注册失败，请重试'
  } finally {
    isSubmitting.value = false
  }
}

onBeforeUnmount(() => {
  if (codeTimer) window.clearInterval(codeTimer)
})
</script>

<template>
  <main class="register-layout">
    <div class="center-wrapper">
      <div class="stack-bg layer-1"></div>
      <div class="stack-bg layer-2"></div>

      <div class="main-large-card">
        <div class="left-panel">
          <div class="robot-brand-card" aria-hidden="true">
            <div class="robot-stage">
              <div class="orbit orbit-outer"></div>
              <div class="orbit orbit-inner"></div>
              <div class="robot-glow"></div>
              <div class="robot">
                <span class="robot-ear robot-ear-left"></span>
                <span class="robot-ear robot-ear-right"></span>
                <div class="robot-face">
                  <span></span>
                  <span></span>
                </div>
              </div>
            </div>

            <div class="brand-caption">
              <h1>文枢</h1>
              <p>课程学习与教学管理入口</p>
            </div>
          </div>
        </div>

        <div class="vertical-divider"></div>

        <div class="right-panel">
          <div class="form-container">
            <h2 class="register-title">注册</h2>

            <div class="role-switch" aria-label="选择注册身份">
              <button
                type="button"
                class="role-option"
                :class="{ active: role === 'student' }"
                @click="setRole('student')"
              >
                学生
              </button>
              <button
                type="button"
                class="role-option"
                :class="{ active: role === 'teacher' }"
                @click="setRole('teacher')"
              >
                教师
              </button>
            </div>

            <form class="register-form" @submit.prevent="handleSubmit">
              <div class="register-field" :class="{ placeholder: !form.school }">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <path d="M3 10.5 12 4l9 6.5" />
                    <path d="M5 10v9h14v-9" />
                    <path d="M9 19v-5h6v5" />
                  </svg>
                </span>
                <label for="school">学校</label>
                <select id="school" v-model="form.school" name="school">
                  <option value="" disabled>请选择学校</option>
                  <option v-for="university in universityOptions" :key="university" :value="university">
                    {{ university }}
                  </option>
                </select>
              </div>

              <div class="register-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <circle cx="12" cy="8" r="4" />
                    <path d="M4 20c1.5-4 4.2-6 8-6s6.5 2 8 6" />
                  </svg>
                </span>
                <label for="identifier">{{ identifierLabel }}</label>
                <input
                  id="identifier"
                  v-model="form.identifier"
                  type="text"
                  name="identifier"
                  :placeholder="identifierPlaceholder"
                />
              </div>

              <div class="register-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <rect x="3" y="5" width="18" height="14" rx="2" />
                    <path d="m4 7 8 6 8-6" />
                  </svg>
                </span>
                <label for="email">邮箱</label>
                <input
                  id="email"
                  v-model="form.email"
                  type="email"
                  name="email"
                  autocomplete="email"
                  placeholder="请输入邮箱"
                />
              </div>

              <div class="code-row">
                <div class="register-field">
                  <span class="field-icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <rect x="5" y="4" width="14" height="16" rx="2" />
                      <path d="M9 9h6" />
                      <path d="M9 13h6" />
                      <path d="M9 17h3" />
                    </svg>
                  </span>
                  <label for="code">验证码</label>
                  <input
                    id="code"
                    v-model="form.code"
                    type="text"
                    name="code"
                    placeholder="请输入验证码"
                  />
                </div>
                <button
                  type="button"
                  class="code-btn"
                  :disabled="isCodeButtonDisabled"
                  @click="handleCodeClick"
                >
                  {{ codeButtonText }}
                </button>
              </div>

              <div class="register-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <rect x="5" y="11" width="14" height="9" rx="2" />
                    <path d="M8 11V8a4 4 0 0 1 8 0v3" />
                  </svg>
                </span>
                <label for="password">密码</label>
                <input
                  id="password"
                  v-model="form.password"
                  type="password"
                  name="password"
                  autocomplete="new-password"
                  placeholder="请输入密码"
                />
              </div>

              <div class="register-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <rect x="5" y="11" width="14" height="9" rx="2" />
                    <path d="M8 11V8a4 4 0 0 1 8 0v3" />
                  </svg>
                </span>
                <label for="confirmPassword">确认密码</label>
                <input
                  id="confirmPassword"
                  v-model="form.confirmPassword"
                  type="password"
                  name="confirmPassword"
                  autocomplete="new-password"
                  placeholder="请再次输入密码"
                />
              </div>

              <Transition name="fade">
                <div v-if="errorMessage" class="error-msg">{{ errorMessage }}</div>
              </Transition>

              <button type="submit" class="submit-btn" :disabled="isSubmitting">
                <span v-if="isSubmitting" class="spinner"></span>
                {{ isSubmitting ? '正在提交...' : '立即注册' }}
              </button>

              <a class="login-link" href="/">返回登录</a>
            </form>
          </div>
        </div>
      </div>
    </div>
  </main>
</template>

<style scoped>
.register-layout {
  --primary: oklch(0.58 0.14 240);
  --primary-hover: oklch(0.52 0.14 240);
  --text-main: oklch(0.25 0.02 245);
  --text-muted: oklch(0.55 0.02 245);
  --border-color: oklch(0.92 0.01 245);
  --bg-color: oklch(0.97 0.01 240);

  min-height: 100svh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-color);
  background-image: radial-gradient(circle at 10% 20%, oklch(0.92 0.05 240 / 0.6) 0%, transparent 40%);
  font-family: system-ui, -apple-system, sans-serif;
  padding: 24px;
}

.center-wrapper {
  position: relative;
  width: 100%;
  max-width: 1080px;
  z-index: 1;
}

.stack-bg {
  position: absolute;
  inset: 0;
  border-radius: 28px;
  background: white;
  box-shadow: 0 20px 40px oklch(0 0 0 / 0.04);
  transition: transform 0.6s cubic-bezier(0.2, 0.8, 0.2, 1);
}

.layer-1 {
  background: linear-gradient(135deg, oklch(0.95 0.05 190), oklch(0.95 0.04 240));
  z-index: -2;
  transform: rotate(-3deg) scale(0.98);
  animation: float1 8s ease-in-out infinite alternate;
}

.layer-2 {
  background: linear-gradient(135deg, oklch(0.94 0.05 240), white);
  z-index: -1;
  transform: rotate(2deg) scale(0.98);
  animation: float2 10s ease-in-out infinite alternate;
}

@keyframes float1 {
  0% { transform: translateY(0) rotate(-3deg) scale(0.98); }
  100% { transform: translateY(-8px) rotate(-1deg) scale(1); }
}

@keyframes float2 {
  0% { transform: translateY(0) rotate(2deg) scale(0.98); }
  100% { transform: translateY(-10px) rotate(4deg) scale(1.01); }
}

.center-wrapper:hover .layer-1 { transform: translateY(4px) rotate(-4deg) scale(0.96); }
.center-wrapper:hover .layer-2 { transform: translateY(4px) rotate(4deg) scale(0.96); }

.main-large-card {
  position: relative;
  z-index: 10;
  display: flex;
  background: rgba(255, 255, 255, 0.85);
  backdrop-filter: blur(24px);
  border-radius: 28px;
  border: 1px solid rgba(255, 255, 255, 0.9);
  box-shadow: 0 24px 50px oklch(0 0 0 / 0.06);
  overflow: hidden;
  min-height: 610px;
}

.vertical-divider {
  width: 1px;
  background: linear-gradient(to bottom, transparent, var(--border-color), transparent);
  margin: 40px 0;
}

.left-panel {
  flex: 1.08;
  padding: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: oklch(0.24 0.07 266);
}

.robot-brand-card {
  position: relative;
  width: 100%;
  min-height: 610px;
  height: 100%;
  padding: 46px 46px 44px;
  overflow: hidden;
  color: white;
  background:
    radial-gradient(circle at 50% 58%, oklch(0.52 0.12 220 / 0.28), transparent 26%),
    linear-gradient(160deg, oklch(0.22 0.075 266), oklch(0.28 0.08 254));
  display: grid;
  grid-template-rows: minmax(280px, 1fr) auto;
}

.robot-stage {
  position: relative;
  align-self: center;
  justify-self: center;
  width: min(100%, 330px);
  aspect-ratio: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.orbit {
  position: absolute;
  border-radius: 999px;
  pointer-events: none;
}

.orbit-outer {
  inset: 12px;
  border: 1px solid oklch(0.75 0.05 245 / 0.14);
}

.orbit-inner {
  inset: 58px;
  border: 1px dashed oklch(0.78 0.06 235 / 0.18);
}

.robot-glow {
  position: absolute;
  width: 176px;
  height: 92px;
  transform: translateY(58px);
  border-radius: 999px;
  background: radial-gradient(ellipse at center, oklch(0.72 0.13 218 / 0.22), transparent 68%);
  filter: blur(8px);
}

.robot-glow::before,
.robot-glow::after {
  content: "";
  position: absolute;
  left: 50%;
  top: 50%;
  width: 88px;
  height: 28px;
  border: 1px solid oklch(0.75 0.13 215 / 0.26);
  border-radius: 999px;
  transform: translate(-50%, -50%) scale(0.72);
  opacity: 0;
  animation: glow-wave 2.8s ease-out infinite;
}

.robot-glow::after {
  animation-delay: 1.35s;
}

.robot {
  position: relative;
  width: 128px;
  height: 98px;
  border-radius: 40px;
  background: oklch(0.97 0.01 250);
  box-shadow:
    0 18px 54px oklch(0.68 0.18 220 / 0.2),
    inset 0 -10px 18px oklch(0.86 0.035 245);
  animation: robot-float 4.5s ease-in-out infinite alternate;
}

.robot-face {
  position: absolute;
  inset: 25px 23px 23px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 22px;
  border-radius: 27px;
  background: linear-gradient(180deg, oklch(0.16 0.07 260), oklch(0.18 0.06 250));
}

.robot-face span {
  position: relative;
  width: 17px;
  height: 17px;
  border-radius: 999px;
  background:
    radial-gradient(circle at 62% 38%, white 0 3px, transparent 4px),
    oklch(0.82 0.16 205);
  box-shadow: 0 0 18px oklch(0.82 0.16 205 / 0.68);
  animation: eye-look 3.2s ease-in-out infinite;
}

.robot-face span:last-child {
  animation-delay: 0.08s;
}

.robot-ear {
  position: absolute;
  top: 40px;
  width: 18px;
  height: 36px;
  border-radius: 999px;
  background: oklch(0.78 0.06 245);
}

.robot-ear-left {
  left: -10px;
}

.robot-ear-right {
  right: -10px;
}

.brand-caption {
  position: relative;
  z-index: 2;
  text-align: center;
}

.brand-caption h1 {
  margin: 0;
  color: white;
  font-size: 36px;
  font-weight: 850;
  line-height: 1.1;
}

.brand-caption p {
  margin: 14px 0 0;
  color: oklch(0.86 0.04 250);
  font-size: 18px;
  font-weight: 650;
  line-height: 1.35;
}

@keyframes robot-float {
  0% { transform: translateY(0); }
  100% { transform: translateY(-8px); }
}

@keyframes eye-look {
  0%, 22%, 100% { transform: translateX(0); }
  36%, 52% { transform: translateX(4px); }
  68%, 84% { transform: translateX(-4px); }
}

@keyframes glow-wave {
  0% {
    opacity: 0;
    transform: translate(-50%, -50%) scale(0.72);
  }
  18% {
    opacity: 0.56;
  }
  100% {
    opacity: 0;
    transform: translate(-50%, -50%) scale(1.9);
  }
}

@media (prefers-reduced-motion: reduce) {
  .robot,
  .robot-face span,
  .robot-glow::before,
  .robot-glow::after {
    animation: none;
  }
}

.right-panel {
  flex: 1;
  padding: 34px 50px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  background: white;
}

.form-container {
  max-width: 380px;
  margin: 0 auto;
  width: 100%;
}

.register-title {
  margin: 0 0 22px;
  color: var(--text-main);
  font-size: 26px;
  font-weight: 800;
  line-height: 1.2;
  text-align: center;
}

.role-switch {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  height: 44px;
  margin-bottom: 20px;
  border: 1px solid var(--border-color);
  border-radius: 10px;
  overflow: hidden;
  background: oklch(0.99 0 0);
}

.role-option {
  border: none;
  background: transparent;
  color: var(--text-muted);
  font-size: 14.5px;
  font-weight: 700;
  transition: all 0.2s ease;
}

.role-option:hover {
  color: var(--primary);
}

.role-option.active {
  background: var(--primary);
  color: white;
  box-shadow: 0 8px 16px oklch(0.58 0.14 240 / 0.18);
}

.register-form {
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.register-field {
  width: 100%;
  height: 44px;
  display: flex;
  align-items: center;
  border: 1px solid var(--border-color);
  border-radius: 10px;
  background: oklch(0.99 0 0);
  color: var(--text-main);
  transition: all 0.2s ease;
}

.register-field:hover {
  border-color: oklch(0.85 0 0);
}

.register-field:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px oklch(0.58 0.14 240 / 0.15);
  background: white;
}

.field-icon {
  width: 18px;
  height: 18px;
  flex: 0 0 18px;
  margin-left: 14px;
  color: oklch(0.52 0.015 245);
}

.field-icon svg {
  width: 100%;
  height: 100%;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.9;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.register-field label {
  width: 80px;
  flex: 0 0 80px;
  margin-left: 10px;
  color: var(--text-main);
  font-size: 13.5px;
  font-weight: 600;
  white-space: nowrap;
}

.register-field input,
.register-field select {
  min-width: 0;
  flex: 1;
  height: 100%;
  border: none;
  outline: none;
  background: transparent;
  color: var(--text-main);
  font: inherit;
  font-size: 13.5px;
}

.register-field input {
  padding: 0 14px 0 6px;
}

.register-field select {
  padding: 0 10px 0 6px;
  cursor: pointer;
}

.register-field input::placeholder,
.register-field.placeholder select {
  color: oklch(0.75 0 0);
}

.code-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 96px;
  gap: 10px;
}

.code-btn {
  height: 44px;
  border: 1px solid var(--primary);
  border-radius: 10px;
  background: white;
  color: var(--primary);
  font-size: 13.5px;
  font-weight: 700;
  transition: all 0.2s ease;
}

.code-btn:hover {
  background: oklch(0.97 0.03 240);
  box-shadow: 0 8px 16px oklch(0.58 0.14 240 / 0.16);
  transform: translateY(-1px);
}

.code-btn:disabled {
  cursor: not-allowed;
  opacity: 0.62;
  box-shadow: none;
  transform: none;
}
.code-btn:active,
.submit-btn:active,
.role-option:active {
  transform: translateY(0);
}

.error-msg {
  padding: 10px;
  background: oklch(0.96 0.03 28);
  color: oklch(0.6 0.18 28);
  border-radius: 8px;
  font-size: 13px;
  text-align: center;
}

.submit-btn {
  width: 100%;
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  background: var(--primary);
  color: white;
  border: none;
  border-radius: 10px;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.2s ease;
  margin-top: 8px;
}

.submit-btn:hover:not(:disabled) {
  background: var(--primary-hover);
  box-shadow: 0 8px 16px oklch(0.58 0.14 240 / 0.25);
  transform: translateY(-1px);
}

.submit-btn:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}

.login-link {
  align-self: center;
  color: var(--primary);
  font-size: 13.5px;
  line-height: 1.4;
  text-decoration: none;
  font-weight: 500;
}

.login-link:hover {
  text-decoration: underline;
}

.spinner {
  width: 14px;
  height: 14px;
  border: 2px solid rgba(255,255,255,0.4);
  border-top-color: white;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}

@keyframes spin { to { transform: rotate(360deg); } }
.fade-enter-active, .fade-leave-active { transition: opacity 0.3s ease; }
.fade-enter-from, .fade-leave-to { opacity: 0; }

@media (max-width: 768px) {
  .main-large-card {
    flex-direction: column;
  }
  .vertical-divider {
    display: none;
  }
  .left-panel {
    display: none;
  }
  .right-panel {
    padding: 40px 24px;
  }
  .layer-1 { transform: rotate(-2deg); }
  .layer-2 { transform: rotate(2deg); }
}

@media (max-width: 420px) {
  .code-row {
    grid-template-columns: 1fr;
  }
  .code-btn {
    width: 100%;
  }
}
</style>
