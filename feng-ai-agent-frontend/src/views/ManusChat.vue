<template>
  <div class="chat-page manus-theme">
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
        <h2>AI 超级智能体</h2>
      </div>
      <span class="chat-id">MANUS</span>
    </div>

    <div class="chat-messages" ref="messagesRef">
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
              <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
              <circle cx="12" cy="6" r="1"/>
              <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
            </svg>
          </template>
        </div>
        <div class="msg-bubble">
          <span v-if="msg.step" class="step-label">
            <span class="step-num">{{ msg.step }}</span>
            STEP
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
          placeholder="输入任务指令..."
          @keyup.enter="sendMessage"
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
import { ref, nextTick, onUnmounted } from 'vue'
import { getApiBaseUrl } from '../utils/api'

const messages = ref([])
const inputText = ref('')
const loading = ref(false)
const messagesRef = ref(null)
let eventSource = null
let currentStepIndex = -1
let stepCount = 0

onUnmounted(() => {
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

async function sendMessage() {
  const text = inputText.value.trim()
  if (!text || loading.value) return

  messages.value.push({ role: 'user', content: text })
  inputText.value = ''
  loading.value = true
  stepCount = 0
  currentStepIndex = -1

  const params = new URLSearchParams({ message: text })

  eventSource = new EventSource(`${getApiBaseUrl()}/api/ai/manus/chat?${params.toString()}`)

  eventSource.onmessage = (event) => {
    const data = event.data
    if (!data) return

    if (currentStepIndex >= 0) {
      messages.value[currentStepIndex].loading = false
    }

    stepCount++
    messages.value.push({ role: 'assistant', content: data, loading: true, step: stepCount })
    currentStepIndex = messages.value.length - 1
    scrollToBottom()
  }

  eventSource.onerror = () => {
    if (currentStepIndex >= 0) {
      messages.value[currentStepIndex].loading = false
    }
    loading.value = false
    eventSource.close()
    eventSource = null
    scrollToBottom()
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
  opacity: 0.1;
}

.manus-theme .orb-1 {
  width: 400px;
  height: 400px;
  top: -80px;
  left: -120px;
  background: var(--manus-primary);
}

.manus-theme .orb-2 {
  width: 300px;
  height: 300px;
  bottom: 80px;
  right: -60px;
  background: var(--manus-secondary);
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
  border-color: var(--manus-primary);
  color: var(--manus-primary);
  box-shadow: 0 0 12px var(--manus-glow-soft);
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
  background: var(--manus-primary);
  box-shadow: 0 0 8px var(--manus-glow);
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
  letter-spacing: 0.15em;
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
  background: rgba(0, 229, 255, 0.08);
  color: var(--manus-primary);
  border-color: rgba(0, 229, 255, 0.15);
  box-shadow: 0 0 12px var(--manus-glow-soft);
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
  background: linear-gradient(135deg, rgba(0,229,255,0.1), rgba(24,255,255,0.06));
  color: var(--text-primary);
  border: 1px solid rgba(0, 229, 255, 0.12);
  border-bottom-right-radius: 4px;
}

.message.assistant .msg-bubble {
  background: var(--bg-card);
  backdrop-filter: blur(12px);
  color: var(--text-primary);
  border: 1px solid var(--border-subtle);
  border-bottom-left-radius: 4px;
}

/* ── Step Label ── */
.step-label {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  font-family: var(--font-display);
  font-size: 0.6rem;
  font-weight: 700;
  letter-spacing: 0.15em;
  color: var(--manus-primary);
  margin-bottom: 0.5rem;
  padding: 0.2rem 0.55rem;
  background: rgba(0, 229, 255, 0.08);
  border: 1px solid rgba(0, 229, 255, 0.15);
  border-radius: 6px;
  text-shadow: 0 0 8px var(--manus-glow);
}

.step-num {
  font-size: 0.75rem;
  font-weight: 800;
}

.cursor {
  animation: blink 1s step-end infinite;
  color: var(--manus-primary);
  font-weight: 300;
  text-shadow: 0 0 8px var(--manus-glow);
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
  border-color: rgba(0, 229, 255, 0.3);
  box-shadow: 0 0 20px var(--manus-glow-soft);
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
  background: var(--manus-primary);
  color: var(--bg-deep);
  flex-shrink: 0;
  box-shadow: 0 0 16px var(--manus-glow-soft);
  font-weight: 700;
}

.send-btn:hover:not(:disabled) {
  box-shadow: 0 0 24px var(--manus-glow);
  transform: scale(1.05);
}

.send-btn:disabled {
  opacity: 0.3;
  cursor: not-allowed;
  box-shadow: none;
}
</style>
