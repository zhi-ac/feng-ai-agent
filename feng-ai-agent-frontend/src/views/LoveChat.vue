<template>
  <div class="chat-page love-theme">
    <div class="chat-bg">
      <div class="bg-orb orb-1"></div>
      <div class="bg-orb orb-2"></div>
    </div>

    <div class="chat-header">
      <button class="back-btn" @click="$router.push('/')">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18">
          <path d="M19 12H5M12 19l-7-7 7-7"/>
        </svg>
      </button>
      <div class="header-center">
        <span class="header-dot"></span>
        <h2>AI 恋爱大师</h2>
      </div>
      <span class="chat-id">{{ chatId.slice(0, 8) }}</span>
      <UserBar />
    </div>

    <div class="chat-messages" ref="messagesRef">
      <!-- 空状态引导：说明这是什么、能问什么，发出第一条消息后消失 -->
      <div v-if="messages.length === 0" class="welcome">
        <div class="welcome-icon">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="26" height="26">
            <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/>
          </svg>
        </div>
        <h3>AI 恋爱大师</h3>
        <p class="welcome-desc">
          恋爱中的困惑都可以聊：怎么开口、怎么升温、怎么处理矛盾。我会记住本次会话的上下文，回答以流式逐字输出。
        </p>
        <div class="preset-list">
          <button v-for="q in presetQuestions" :key="q" class="preset-item" @click="sendPreset(q)">
            <span class="preset-arrow">›</span>{{ q }}
          </button>
        </div>
        <p class="welcome-hint">
          当前账号级别：{{ auth.user?.tier === 'paid' ? '付费' : '免费' }}（由服务端决定）。
          系统过载时付费用户优先放行，免费用户可能收到繁忙提示或降级回答（缓存兜底 / 小模型）；每天有免费对话额度，右上角可查看剩余次数
        </p>
      </div>

      <div
        v-for="(msg, index) in messages"
        :key="index"
        :class="['message', msg.role]"
      >
        <div class="msg-avatar">
          <template v-if="msg.role === 'user'">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
              <path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z"/>
            </svg>
          </template>
          <template v-else>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
              <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/>
            </svg>
          </template>
        </div>
        <div class="msg-bubble">
          <span v-if="msg.degraded" class="degraded-tag">
            {{ msg.degraded === 'cache' ? '降级回答 · 缓存兜底' : '降级回答 · 小模型' }}
          </span>
          <span v-html="renderContent(msg.content)"></span>
          <span v-if="msg.loading" class="cursor">▌</span>
        </div>
      </div>
    </div>

    <div class="chat-input-wrap">
      <div class="input-container">
        <input
          v-model="inputText"
          placeholder="说点什么..."
          @keyup.enter="debouncedSend"
          :disabled="loading"
        />
        <button @click="sendMessage" :disabled="loading || !inputText.trim()" class="send-btn">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18">
            <path d="M22 2L11 13M22 2l-7 20-4-9-9-4 20-7z"/>
          </svg>
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, nextTick, onMounted, onUnmounted } from 'vue'
import { generateChatId } from '../utils/chat'
import { getApiBaseUrl } from '../utils/api'
import { auth, loadMe } from '../utils/auth'
import UserBar from '../components/UserBar.vue'

const presetQuestions = [
  '刚认识一个心动的女生，第一句话怎么开口不显得尴尬？',
  '暧昧期聊了两周，怎么自然地约她出来见面？',
  '和对象因为小事吵架冷战了，我先低头会不会显得没原则？'
]

const chatId = ref('')
const messages = ref([])
const inputText = ref('')
const loading = ref(false)
const messagesRef = ref(null)
let eventSource = null
// 回车防抖：300ms 内连击只发一次（按钮已有 loading 禁用，这里防键盘连击）
let sendDebounceTimer = null

onMounted(() => {
  chatId.value = generateChatId()
})

onUnmounted(() => {
  if (sendDebounceTimer) clearTimeout(sendDebounceTimer)
  if (eventSource) {
    eventSource.close()
    eventSource = null
  }
})

function scrollToBottom() {
  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}

function renderContent(content) {
  return content.replace(/\n/g, '<br/>')
}

function debouncedSend() {
  if (sendDebounceTimer) clearTimeout(sendDebounceTimer)
  sendDebounceTimer = setTimeout(() => {
    sendDebounceTimer = null
    sendMessage()
  }, 300)
}

function finishStream() {
  loading.value = false
  if (eventSource) {
    eventSource.close()
    eventSource = null
  }
  // 刷新右上角剩余次数（本次已消耗 1 次对话额度）
  loadMe()
  scrollToBottom()
}

function sendPreset(question) {
  if (loading.value) return
  inputText.value = question
  sendMessage()
}

async function sendMessage() {
  const text = inputText.value.trim()
  if (!text || loading.value) return

  messages.value.push({ role: 'user', content: text })
  inputText.value = ''
  loading.value = true

  messages.value.push({ role: 'assistant', content: '', loading: true })
  const aiMsgIndex = messages.value.length - 1
  scrollToBottom()

  // tier 不再由前端传：服务端按登录用户表判定；会话归属由服务端加用户命名空间
  const params = new URLSearchParams({
    message: text,
    chatId: chatId.value
  })

  // withCredentials：开发环境跨端口也要带上登录 Cookie
  eventSource = new EventSource(`${getApiBaseUrl()}/api/ai/love_app/chat/sse?${params.toString()}`, { withCredentials: true })

  eventSource.onmessage = (event) => {
    messages.value[aiMsgIndex].content += event.data
    scrollToBottom()
  }

  // 过载拒绝：服务端用 busy 事件通知（EventSource 收不到 429 状态码）
  eventSource.addEventListener('busy', (event) => {
    messages.value[aiMsgIndex].content = event.data || '系统繁忙，请稍后再试'
    messages.value[aiMsgIndex].loading = false
    finishStream()
  })

  // 降级标注：答案来自缓存兜底或小模型
  eventSource.addEventListener('degraded', (event) => {
    messages.value[aiMsgIndex].degraded = event.data
    scrollToBottom()
  })

  // 今日额度用完：服务端进模型前拒绝
  eventSource.addEventListener('quota_exceeded', (event) => {
    messages.value[aiMsgIndex].content = event.data || '今日对话额度已用完，明天再来吧'
    messages.value[aiMsgIndex].loading = false
    loadMe()
    finishStream()
  })

  eventSource.onerror = () => {
    messages.value[aiMsgIndex].loading = false
    finishStream()
  }
}
</script>

<style scoped>
.chat-page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  position: relative;
  background: var(--bg-deep);
  overflow: hidden;
}

/* ── Background Effects ── */
.chat-bg {
  position: absolute;
  inset: 0;
  pointer-events: none;
  overflow: hidden;
}

.bg-orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(80px);
  opacity: 0.12;
}

.love-theme .orb-1 {
  width: 400px;
  height: 400px;
  top: -100px;
  right: -100px;
  background: var(--love-primary);
}

.love-theme .orb-2 {
  width: 300px;
  height: 300px;
  bottom: 50px;
  left: -80px;
  background: var(--love-secondary);
}

/* ── Header ── */
.chat-header {
  display: flex;
  align-items: center;
  gap: 1rem;
  padding: 0.75rem 1.25rem;
  position: relative;
  z-index: 10;
  background: rgba(5, 5, 16, 0.8);
  backdrop-filter: blur(20px);
  border-bottom: 1px solid var(--border-subtle);
}

.back-btn {
  width: 36px;
  height: 36px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: all 0.25s ease;
}

.back-btn:hover {
  border-color: var(--love-primary);
  color: var(--love-primary);
  box-shadow: 0 0 12px var(--love-glow-soft);
}

.header-center {
  display: flex;
  align-items: center;
  gap: 0.6rem;
  flex: 1;
}

.header-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--love-primary);
  box-shadow: 0 0 8px var(--love-glow);
  animation: pulse 2s ease-in-out infinite;
}

@keyframes pulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.5; transform: scale(0.85); }
}

.chat-header h2 {
  font-family: var(--font-display);
  font-size: 0.85rem;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--text-primary);
}

.chat-id {
  font-family: var(--font-display);
  font-size: 0.65rem;
  color: var(--text-muted);
  letter-spacing: 0.1em;
}

.degraded-tag {
  display: inline-block;
  font-size: 0.65rem;
  color: var(--text-muted);
  border: 1px solid var(--border-subtle);
  border-radius: 6px;
  padding: 0.1rem 0.4rem;
  margin-bottom: 0.35rem;
}

/* ── Welcome (empty state) ── */
.welcome {
  margin: auto;
  max-width: 560px;
  width: 100%;
  text-align: center;
  padding: 1.5rem 1rem;
  animation: msgIn 0.5s var(--ease-out-expo) both;
}

.welcome-icon {
  width: 56px;
  height: 56px;
  margin: 0 auto 0.9rem;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 16px;
  color: var(--love-primary);
  background: rgba(255, 62, 108, 0.1);
  border: 1px solid rgba(255, 62, 108, 0.2);
  box-shadow: 0 0 24px var(--love-glow-soft);
}

.welcome h3 {
  font-family: var(--font-display);
  font-size: 1.05rem;
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--text-primary);
  margin-bottom: 0.6rem;
}

.welcome-desc {
  font-size: 0.83rem;
  line-height: 1.7;
  color: var(--text-secondary);
  margin-bottom: 1.1rem;
}

.preset-list {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
}

.preset-item {
  text-align: left;
  padding: 0.6rem 0.9rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-card);
  color: var(--text-primary);
  font-size: 0.83rem;
  font-family: var(--font-body);
  line-height: 1.5;
  cursor: pointer;
  transition: all 0.25s ease;
}

.preset-item:hover {
  border-color: rgba(255, 62, 108, 0.35);
  background: rgba(255, 62, 108, 0.06);
  box-shadow: 0 0 14px var(--love-glow-soft);
}

.preset-arrow {
  color: var(--love-primary);
  font-weight: 700;
  margin-right: 0.5rem;
}

.welcome-hint {
  margin-top: 0.9rem;
  font-size: 0.72rem;
  line-height: 1.6;
  color: var(--text-muted);
}

/* ── Messages ── */
.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 1.5rem 1.25rem;
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
  position: relative;
  z-index: 1;
}

.message {
  display: flex;
  gap: 0.6rem;
  max-width: 78%;
  animation: msgIn 0.4s var(--ease-out-expo) both;
}

.message.user {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.message.assistant {
  align-self: flex-start;
}

.msg-avatar {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  border: 1px solid var(--border-subtle);
}

.message.user .msg-avatar {
  background: var(--bg-elevated);
  color: var(--text-secondary);
}

.message.assistant .msg-avatar {
  background: rgba(255, 62, 108, 0.1);
  color: var(--love-primary);
  border-color: rgba(255, 62, 108, 0.15);
  box-shadow: 0 0 12px var(--love-glow-soft);
}

.msg-bubble {
  padding: 0.7rem 1rem;
  border-radius: 14px;
  line-height: 1.65;
  font-size: 0.9rem;
  word-break: break-word;
  position: relative;
}

.message.user .msg-bubble {
  background: linear-gradient(135deg, rgba(255,62,108,0.15), rgba(255,107,157,0.1));
  color: var(--text-primary);
  border: 1px solid rgba(255, 62, 108, 0.15);
  border-bottom-right-radius: 4px;
}

.message.assistant .msg-bubble {
  background: var(--bg-card);
  backdrop-filter: blur(12px);
  color: var(--text-primary);
  border: 1px solid var(--border-subtle);
  border-bottom-left-radius: 4px;
}

.cursor {
  animation: blink 1s step-end infinite;
  color: var(--love-primary);
  font-weight: 300;
  text-shadow: 0 0 8px var(--love-glow);
}

@keyframes blink {
  50% { opacity: 0; }
}

@keyframes msgIn {
  from {
    opacity: 0;
    transform: translateY(12px);
    filter: blur(4px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
    filter: blur(0);
  }
}

/* ── Input ── */
.chat-input-wrap {
  padding: 1rem 1.25rem 1.25rem;
  position: relative;
  z-index: 10;
  background: rgba(5, 5, 16, 0.6);
  backdrop-filter: blur(20px);
  border-top: 1px solid var(--border-subtle);
}

.input-container {
  display: flex;
  gap: 0.6rem;
  align-items: center;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
  border-radius: 14px;
  padding: 0.3rem 0.3rem 0.3rem 1rem;
  transition: border-color 0.3s ease, box-shadow 0.3s ease;
}

.input-container:focus-within {
  border-color: rgba(255, 62, 108, 0.3);
  box-shadow: 0 0 20px var(--love-glow-soft);
}

.input-container input {
  flex: 1;
  border: none;
  background: transparent;
  color: var(--text-primary);
  font-size: 0.9rem;
  font-family: var(--font-body);
  outline: none;
}

.input-container input::placeholder {
  color: var(--text-muted);
}

.send-btn {
  width: 38px;
  height: 38px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 11px;
  border: none;
  cursor: pointer;
  transition: all 0.25s ease;
  background: var(--love-primary);
  color: #fff;
  flex-shrink: 0;
  box-shadow: 0 0 16px var(--love-glow-soft);
}

.send-btn:hover:not(:disabled) {
  box-shadow: 0 0 24px var(--love-glow);
  transform: scale(1.05);
}

.send-btn:disabled {
  opacity: 0.3;
  cursor: not-allowed;
  box-shadow: none;
}
</style>
