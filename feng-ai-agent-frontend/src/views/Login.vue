<template>
  <div class="login-page">
    <div class="bg-orbs">
      <div class="orb orb-1"></div>
      <div class="orb orb-2"></div>
    </div>

    <div class="login-card">
      <div class="brand">
        <span class="brand-icon">◈</span>
        <h1>FENG AI AGENT</h1>
      </div>

      <!-- 公开演示通道：面试官/访客免注册一键进入，账号本身公开（demo/88888888，paid 额度） -->
      <div class="demo-panel">
        <div class="demo-text">
          <strong>面试官 / 访客快速体验</strong>
          <span>演示账号 demo / 88888888，每日额度充足，免注册</span>
        </div>
        <button type="button" class="demo-btn" :disabled="submitting" @click="demoLogin">
          {{ submitting ? '请稍候…' : '一键体验 →' }}
        </button>
        <p class="demo-guide">
          推荐体验：<a href="/autofix">自动排障</a> · <a href="/tech-trend">技术动向</a> · <a href="/mcp-tokens">MCP 接入</a>
        </p>
      </div>

      <div class="mode-tabs">
        <button :class="{ active: mode === 'login' }" @click="switchMode('login')">登录</button>
        <button :class="{ active: mode === 'register' }" @click="switchMode('register')">注册</button>
      </div>

      <form @submit.prevent="submit">
        <label class="field">
          <span>用户名</span>
          <input ref="usernameInput" v-model="username" autocomplete="username" placeholder="3～20 位字母、数字或下划线"
                 :disabled="submitting" />
        </label>
        <label class="field">
          <span>密码</span>
          <input ref="passwordInput" v-model="password" type="password"
                 :autocomplete="mode === 'register' ? 'new-password' : 'current-password'"
                 placeholder="8～64 位" :disabled="submitting" />
        </label>

        <p v-if="error" class="error">{{ error }}</p>

        <!-- 不按"是否为空"禁用：刷新后浏览器自动填充在用户激活前不触发 input 事件，
             v-model 会与实际显示值错位导致按钮卡死；改为提交时校验 -->
        <button class="submit-btn" type="submit" :disabled="submitting">
          {{ submitting ? '请稍候…' : mode === 'login' ? '登录' : '注册并登录' }}
        </button>
      </form>

      <p class="guest-hint">
        不登录也可以浏览 <a href="/tech-trend">技术动向</a> 和 <a href="/autofix">自动排障</a> 的只读内容；
        对话与智能体任务需要登录（有每日免费额度）。
      </p>
    </div>
  </div>
</template>

<script setup>
import { ref, useTemplateRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login, register } from '../utils/auth'

const route = useRoute()
const router = useRouter()

const mode = ref('login')
const username = ref('')
const password = ref('')
const error = ref('')
const submitting = ref(false)
const usernameInput = useTemplateRef('usernameInput')
const passwordInput = useTemplateRef('passwordInput')

function switchMode(m) {
  mode.value = m
  error.value = ''
}

async function submit() {
  if (submitting.value) return
  // 兜底：以输入框 DOM 实际值为准。点击本身构成用户激活，浏览器会在此前
  // 完成自动填充；即使 input 事件没同步到 v-model，这里也能拿到真实值
  username.value = usernameInput.value?.value ?? username.value
  password.value = passwordInput.value?.value ?? password.value
  if (!username.value.trim() || !password.value) {
    error.value = '请输入用户名和密码'
    return
  }
  await doAuth(mode.value, username.value.trim(), password.value)
}

/** 演示账号一键登录：不走表单校验，直接以 demo 账号建立会话 */
function demoLogin() {
  if (submitting.value) return
  doAuth('login', 'demo', '88888888')
}

async function doAuth(authMode, name, pwd) {
  submitting.value = true
  error.value = ''
  try {
    if (authMode === 'login') {
      await login(name, pwd)
    } else {
      await register(name, pwd)
    }
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    // 只接受站内相对路径，防开放重定向
    router.replace(redirect.startsWith('/') && !redirect.startsWith('//') ? redirect : '/')
  } catch (e) {
    const status = e?.response?.status
    if (status === 409) error.value = '用户名已被注册，换一个或直接登录'
    else if (status === 401) error.value = '用户名或密码错误'
    else if (status === 429) error.value = e?.response?.data?.message || '尝试太频繁，请一分钟后再试'
    else error.value = e?.response?.data?.message || '无法连接后端，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.login-page {
  position: relative;
  height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-deep);
  overflow: hidden;
}

.bg-orbs {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(90px);
  opacity: 0.13;
}

.orb-1 {
  width: 420px;
  height: 420px;
  top: -120px;
  right: -100px;
  background: var(--manus-primary);
}

.orb-2 {
  width: 320px;
  height: 320px;
  bottom: -60px;
  left: -80px;
  background: var(--love-primary);
}

.login-card {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 380px;
  margin: 0 1.25rem;
  padding: 2rem 1.75rem;
  background: var(--bg-card);
  backdrop-filter: blur(16px);
  border: 1px solid var(--border-subtle);
  border-radius: 18px;
  box-shadow: var(--shadow-md);
}

.brand {
  text-align: center;
  margin-bottom: 1.5rem;
}

.brand-icon {
  font-size: 1.6rem;
  color: var(--manus-primary);
}

.brand h1 {
  font-family: var(--font-display);
  font-size: 0.95rem;
  letter-spacing: 0.2em;
  color: var(--text-primary);
  margin-top: 0.4rem;
}

.demo-panel {
  margin-bottom: 1.25rem;
  padding: 0.85rem 0.9rem;
  border: 1px solid var(--manus-border);
  border-radius: 12px;
  background: var(--manus-tint);
}

.demo-text {
  display: flex;
  flex-direction: column;
  gap: 0.2rem;
  margin-bottom: 0.6rem;
}

.demo-text strong {
  font-size: 0.82rem;
  color: var(--manus-primary);
}

.demo-text span {
  font-size: 0.72rem;
  color: var(--text-secondary);
}

.demo-btn {
  width: 100%;
  height: 36px;
  border: none;
  border-radius: 9px;
  background: var(--manus-primary);
  color: #fff;
  font-size: 0.85rem;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.25s ease;
}

.demo-btn:hover:not(:disabled) {
  background: var(--manus-secondary);
}

.demo-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

.demo-guide {
  margin-top: 0.55rem;
  font-size: 0.7rem;
  color: var(--text-muted);
}

.demo-guide a {
  color: var(--manus-primary);
  text-decoration: none;
}

.demo-guide a:hover {
  text-decoration: underline;
}

.mode-tabs {
  display: flex;
  gap: 0.4rem;
  margin-bottom: 1.25rem;
}

.mode-tabs button {
  flex: 1;
  padding: 0.5rem 0;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.85rem;
  cursor: pointer;
  transition: all 0.2s ease;
}

.mode-tabs button.active {
  border-color: var(--manus-border);
  background: var(--manus-tint);
  color: var(--manus-primary);
}

.field {
  display: block;
  margin-bottom: 0.9rem;
}

.field span {
  display: block;
  font-size: 0.75rem;
  color: var(--text-muted);
  margin-bottom: 0.35rem;
}

.field input {
  width: 100%;
  height: 40px;
  padding: 0 0.8rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: 0.88rem;
  outline: none;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.field input:focus {
  border-color: var(--manus-border);
  box-shadow: 0 0 0 3px var(--manus-tint);
}

.error {
  font-size: 0.78rem;
  color: var(--bad);
  margin-bottom: 0.8rem;
}

.submit-btn {
  width: 100%;
  height: 42px;
  border: none;
  border-radius: 11px;
  background: var(--manus-primary);
  color: #fff;
  font-size: 0.9rem;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.25s ease;
  box-shadow: var(--shadow-sm);
}

.submit-btn:hover:not(:disabled) {
  background: var(--manus-secondary);
  box-shadow: var(--shadow-md);
}

.submit-btn:disabled {
  opacity: 0.35;
  cursor: not-allowed;
  box-shadow: none;
}

.guest-hint {
  margin-top: 1.2rem;
  font-size: 0.73rem;
  line-height: 1.7;
  color: var(--text-muted);
}

.guest-hint a {
  color: var(--manus-primary);
  text-decoration: none;
}

.guest-hint a:hover {
  text-decoration: underline;
}
</style>
