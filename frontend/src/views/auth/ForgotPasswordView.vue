<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { resetPassword, sendVerificationCode } from '../../api/auth'

const router = useRouter()

const isSubmitting = ref(false)
const isSendingCode = ref(false)
const codeCountdown = ref(0)
const errorMessage = ref('')
const showPassword = ref(false)
const showConfirmPassword = ref(false)
let codeTimer: number | undefined

const form = reactive({
  email: '',
  code: '',
  password: '',
  confirmPassword: '',
})

const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const passwordPattern = /^(?=.*[A-Za-z])(?=.*\d)[A-Za-z\d]{6,20}$/
const codeButtonText = computed(() => {
  if (isSendingCode.value) return '发送中...'
  return codeCountdown.value > 0 ? `${codeCountdown.value}s` : '获取验证码'
})
const isCodeButtonDisabled = computed(() => isSendingCode.value || codeCountdown.value > 0)

const validateEmail = () => {
  if (!form.email.trim()) return '邮箱不能为空'
  if (!emailPattern.test(form.email.trim())) return '邮箱格式不正确'
  return ''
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

  const message = validateEmail()
  if (message) {
    errorMessage.value = message
    return
  }

  isSendingCode.value = true
  try {
    await sendVerificationCode({
      email: form.email.trim(),
      purpose: 'RESET_PASSWORD',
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
  const emailMessage = validateEmail()
  if (emailMessage) return emailMessage
  if (!form.code.trim()) return '验证码不能为空'
  if (!form.password) return '新密码不能为空'
  if (!passwordPattern.test(form.password)) return '密码需为6-20位，且包含字母和数字'
  if (!form.confirmPassword) return '确认新密码不能为空'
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
    await resetPassword({
      email: form.email.trim(),
      code: form.code.trim(),
      password: form.password,
      confirmPassword: form.confirmPassword,
    })
    ElMessage.success({ message: '密码重置成功，请返回登录', duration: 2200 })
    router.push('/login')
  } catch (err: any) {
    errorMessage.value = err?.message || '密码重置失败，请重试'
  } finally {
    isSubmitting.value = false
  }
}

onBeforeUnmount(() => {
  if (codeTimer) window.clearInterval(codeTimer)
})
</script>

<template>
  <main class="forgot-layout">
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
            <header class="forgot-header">
              <h2>忘记密码</h2>
              <p>找回您的账户密码</p>
            </header>

            <form class="forgot-form" @submit.prevent="handleSubmit">
              <div class="forgot-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <rect x="3" y="5" width="18" height="14" rx="2" />
                    <path d="m4 7 8 6 8-6" />
                  </svg>
                </span>
                <input
                  v-model="form.email"
                  type="email"
                  name="email"
                  autocomplete="email"
                  placeholder="请输入邮箱地址"
                />
              </div>

              <div class="code-row">
                <div class="forgot-field">
                  <span class="field-icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24">
                      <rect x="5" y="4" width="14" height="16" rx="2" />
                      <path d="M9 9h6" />
                      <path d="M9 13h6" />
                      <path d="M9 17h3" />
                    </svg>
                  </span>
                  <input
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

              <div class="forgot-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <rect x="5" y="11" width="14" height="9" rx="2" />
                    <path d="M8 11V8a4 4 0 0 1 8 0v3" />
                  </svg>
                </span>
                <input
                  v-model="form.password"
                  :type="showPassword ? 'text' : 'password'"
                  name="password"
                  autocomplete="new-password"
                  placeholder="请输入新密码"
                />
                <button
                  type="button"
                  class="visibility-btn"
                  :aria-label="showPassword ? '隐藏新密码' : '显示新密码'"
                  @click="showPassword = !showPassword"
                >
                  <svg viewBox="0 0 24 24">
                    <path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6S2 12 2 12Z" />
                    <circle cx="12" cy="12" r="3" />
                    <path v-if="!showPassword" d="M4 20 20 4" />
                  </svg>
                </button>
              </div>

              <div class="forgot-field">
                <span class="field-icon" aria-hidden="true">
                  <svg viewBox="0 0 24 24">
                    <rect x="5" y="11" width="14" height="9" rx="2" />
                    <path d="M8 11V8a4 4 0 0 1 8 0v3" />
                  </svg>
                </span>
                <input
                  v-model="form.confirmPassword"
                  :type="showConfirmPassword ? 'text' : 'password'"
                  name="confirmPassword"
                  autocomplete="new-password"
                  placeholder="请再次输入新密码"
                />
                <button
                  type="button"
                  class="visibility-btn"
                  :aria-label="showConfirmPassword ? '隐藏确认新密码' : '显示确认新密码'"
                  @click="showConfirmPassword = !showConfirmPassword"
                >
                  <svg viewBox="0 0 24 24">
                    <path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6S2 12 2 12Z" />
                    <circle cx="12" cy="12" r="3" />
                    <path v-if="!showConfirmPassword" d="M4 20 20 4" />
                  </svg>
                </button>
              </div>

              <Transition name="fade">
                <div v-if="errorMessage" class="error-msg">{{ errorMessage }}</div>
              </Transition>

              <button type="submit" class="submit-btn" :disabled="isSubmitting">
                <span v-if="isSubmitting" class="spinner"></span>
                {{ isSubmitting ? '正在重置...' : '重置密码' }}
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
.forgot-layout {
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
  padding: 40px 50px;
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

.forgot-header {
  text-align: center;
  margin-bottom: 36px;
}

.forgot-header h2 {
  margin: 0 0 6px;
  color: var(--text-main);
  font-size: 26px;
  font-weight: 800;
  line-height: 1.2;
}

.forgot-header p {
  margin: 0;
  color: var(--text-muted);
  font-size: 13.5px;
}

.forgot-form {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.forgot-field {
  width: 100%;
  height: 48px;
  display: flex;
  align-items: center;
  border: 1px solid var(--border-color);
  border-radius: 10px;
  background: oklch(0.99 0 0);
  color: var(--text-main);
  transition: all 0.2s ease;
}

.forgot-field:hover {
  border-color: oklch(0.85 0 0);
}

.forgot-field:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px oklch(0.58 0.14 240 / 0.15);
  background: white;
}

.field-icon {
  width: 18px;
  height: 18px;
  flex: 0 0 18px;
  margin-left: 16px;
  color: oklch(0.52 0.015 245);
}

.field-icon svg,
.visibility-btn svg {
  width: 100%;
  height: 100%;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.9;
  stroke-linecap: round;
  stroke-linejoin: round;
}

.forgot-field input {
  min-width: 0;
  flex: 1;
  height: 100%;
  padding: 0 14px;
  border: none;
  outline: none;
  background: transparent;
  color: var(--text-main);
  font: inherit;
  font-size: 14.5px;
}

.forgot-field input::placeholder {
  color: oklch(0.75 0 0);
}

.code-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 118px;
  gap: 10px;
}

.code-btn {
  height: 48px;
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

.visibility-btn {
  width: 40px;
  height: 100%;
  flex: 0 0 40px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: none;
  background: transparent;
  color: oklch(0.72 0.01 245);
  transition: color 0.2s ease;
}

.visibility-btn svg {
  width: 18px;
  height: 18px;
  stroke-width: 1.7;
}

.visibility-btn:hover {
  color: oklch(0.58 0.03 245);
}

.code-btn:active,
.submit-btn:active,
.visibility-btn:active {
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
