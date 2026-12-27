<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const userStore = useUserStore()

const account = ref('')
const password = ref('')
const remember = ref(true)
const isSubmitting = ref(false)
const errorMessage = ref('')

const canSubmit = computed(() => account.value.trim() !== '' && password.value.trim() !== '')

const handleSubmit = async () => {
  errorMessage.value = ''

  if (!canSubmit.value) {
    errorMessage.value = '请输入账号和密码'
    return
  }

  isSubmitting.value = true

  try {
    const user = await userStore.login({
      username: account.value.trim(),
      password: password.value,
    }, remember.value)

    if (user.userType === 'TEACHER') {
      router.push('/teacher')
    } else {
      router.push('/student/home')
    }
  } catch (err: any) {
    errorMessage.value = err?.message || '登录失败，请重试'
  } finally {
    isSubmitting.value = false
  }
}

</script>

<template>
  <main class="login-layout">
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
            <header class="form-header">
              <h2>文枢</h2>
              <p>欢迎回来，请登录您的账户</p>
            </header>

            <form class="login-form" @submit.prevent="handleSubmit">
              <div class="input-wrapper">
                <input
                  v-model="account"
                  type="text"
                  name="account"
                  autocomplete="username"
                  placeholder="工号或学号"
                />
              </div>

              <div class="input-wrapper">
                <input
                  v-model="password"
                  type="password"
                  name="password"
                  autocomplete="current-password"
                  placeholder="密码"
                />
              </div>

              <div class="form-actions">
                <label class="remember-box">
                  <input v-model="remember" type="checkbox" />
                  <span class="checkbox-custom"></span>
                  <span>记住状态</span>
                </label>
                <div class="action-links">
                  <a href="/forgot-password" class="forgot-link">忘记密码?</a>
                  <a href="/register" class="forgot-link">立即注册</a>
                </div>
              </div>

              <Transition name="fade">
                <div v-if="errorMessage" class="error-msg">{{ errorMessage }}</div>
              </Transition>

              <button type="submit" class="submit-btn" :disabled="isSubmitting">
                <span v-if="isSubmitting" class="spinner"></span>
                {{ isSubmitting ? '正在进入...' : '进入系统' }}
              </button>
            </form>
          </div>
        </div>

      </div>
    </div>
  </main>
</template>

<style scoped>
.login-layout {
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

/* 背后动态图层 */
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

/* 核心大卡片 */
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

/* ================= 左侧：机器人品牌展示区 ================= */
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

/* ================= 右侧：表单区 ================= */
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

.form-header {
  text-align: center;
  margin-bottom: 34px;
}

.form-header h2 {
  margin: 0 0 6px;
  color: var(--text-main);
  font-size: 24px;
  font-weight: 700;
}

.form-header p {
  margin: 0;
  color: var(--text-muted);
  font-size: 13.5px;
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.input-wrapper input {
  width: 100%;
  height: 48px;
  padding: 0 16px;
  border: 1px solid var(--border-color);
  border-radius: 10px;
  background: oklch(0.99 0 0);
  color: var(--text-main);
  font-size: 14.5px;
  outline: none;
  transition: all 0.2s ease;
  box-sizing: border-box;
}

.input-wrapper input::placeholder {
  color: oklch(0.75 0 0);
}

.input-wrapper input:hover {
  border-color: oklch(0.85 0 0);
}

.input-wrapper input:focus {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px oklch(0.58 0.14 240 / 0.15);
  background: white;
}

.form-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 4px;
}

.remember-box {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: var(--text-muted);
  font-size: 13.5px;
}

.remember-box input {
  width: 16px;
  height: 16px;
  accent-color: var(--primary);
  cursor: pointer;
}

.action-links {
  display: flex;
  align-items: center;
  gap: 16px;
}

.forgot-link {
  color: var(--primary);
  font-size: 13.5px;
  text-decoration: none;
  font-weight: 500;
}

.forgot-link:hover {
  text-decoration: underline;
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
    display: none; /* 在手机端为了专注登录，可以直接隐藏纯视觉卡片 */
  }
  .right-panel {
    padding: 40px 24px;
  }
  .layer-1 { transform: rotate(-2deg); }
  .layer-2 { transform: rotate(2deg); }
}
</style>
