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
      <button class="new-chat-btn" @click="startNewChat" :disabled="loading" title="开始新对话（清空多轮记忆）">新对话</button>
      <span class="chat-id">MANUS</span>
      <UserBar />
    </div>

    <div class="chat-messages" ref="messagesRef">
      <!-- 空状态引导：告诉访客这是什么、能测什么，发出第一条消息后消失 -->
      <div v-if="messages.length === 0 && !loading" class="welcome">
        <div class="welcome-icon">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="26" height="26">
            <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
            <circle cx="12" cy="6" r="1"/>
            <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
          </svg>
        </div>
        <h3>AI 超级智能体</h3>
        <p class="welcome-desc">
          面向技术调研与问题排查的自主规划智能体：输入一个任务，我按 ReAct 模式自主拆解步骤，
          调用网页搜索、网页抓取、文件读写、PDF 生成等工具逐步完成。
          执行过程中会实时展示每一步的想法、工具调用结果，结束后可以下载生成的文件。
          支持多轮追问，我会记得本次对话里之前聊过的内容；点右上角「新对话」可重新开始。
        </p>
        <div class="preset-list">
          <button v-for="task in presetTasks" :key="task" class="preset-item" @click="sendPreset(task)">
            <span class="preset-arrow">›</span>{{ task }}
          </button>
        </div>
        <p class="welcome-hint">点击示例直接运行，或在下方输入你自己的任务</p>
      </div>

      <template v-for="(msg, index) in messages" :key="index">
        <!-- 用户消息 -->
        <div v-if="msg.type === 'user'" class="message user">
          <div class="msg-avatar">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
              <path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8z"/>
            </svg>
          </div>
          <div class="msg-bubble">
            <span class="text">{{ msg.content }}</span>
          </div>
        </div>

        <!-- 智能体的想法 -->
        <div v-else-if="msg.type === 'thought'" class="message assistant">
          <div class="msg-avatar">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
              <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
              <circle cx="12" cy="6" r="1"/>
              <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
            </svg>
          </div>
          <div class="msg-bubble thought">
            <span class="event-tag">想法</span>
            <span class="text">{{ msg.text }}</span>
          </div>
        </div>

        <!-- 工具调用结果 -->
        <div v-else-if="msg.type === 'tool'" class="message assistant">
          <div class="msg-avatar">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
              <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
              <circle cx="12" cy="6" r="1"/>
              <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
            </svg>
          </div>
          <div class="msg-bubble tool" :class="msg.success ? 'ok' : 'bad'">
            <div class="tool-head">
              <span class="step-label">
                <span class="step-num">{{ msg.step }}</span>
                STEP
              </span>
              <span class="tool-name">{{ msg.label }}</span>
              <span class="status">{{ msg.success ? '成功' : '失败' }}</span>
            </div>
            <div class="tool-summary">{{ msg.summary }}</div>
            <div v-if="(msg.artifacts || []).length" class="artifacts">
              <a
                v-for="file in msg.artifacts"
                :key="file.path"
                class="file-link"
                :href="downloadUrl(file.path)"
              >
                {{ file.name }}
              </a>
            </div>
            <button v-if="msg.detail" class="toggle" @click="msg.expanded = !msg.expanded">
              {{ msg.expanded ? '收起详情' : '查看详情' }}
            </button>
            <pre v-if="msg.expanded" class="detail">{{ msg.detail }}</pre>
          </div>
        </div>

        <!-- 任务完成 -->
        <div v-else-if="msg.type === 'finish'" class="message assistant">
          <div class="msg-avatar">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
              <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
              <circle cx="12" cy="6" r="1"/>
              <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
            </svg>
          </div>
          <div class="msg-bubble finish" :class="{ warn: msg.summaryFailed }">
            <div class="finish-head">
              结论
              <span class="steps">共 {{ msg.steps }} 步</span>
            </div>
            <div class="text">{{ msg.summary }}</div>
            <div v-if="(msg.artifacts || []).length" class="artifacts">
              <div class="artifacts-title">生成的文件</div>
              <a
                v-for="file in msg.artifacts"
                :key="file.path"
                class="download-btn"
                :href="downloadUrl(file.path)"
              >
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="14" height="14">
                  <path d="M12 3v12M6 11l6 6 6-6M4 21h16"/>
                </svg>
                下载 {{ file.name }}
              </a>
            </div>
          </div>
        </div>

        <!-- 运行出错 -->
        <div v-else-if="msg.type === 'fail'" class="message assistant">
          <div class="msg-bubble fail">
            <span class="event-tag">出错</span>
            <span class="text">{{ msg.message }}</span>
          </div>
        </div>
      </template>

      <!-- 正在执行时的提示 -->
      <div v-if="loading" class="message assistant working">
        <div class="msg-avatar">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" width="18" height="18">
            <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
            <circle cx="12" cy="6" r="1"/>
            <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
          </svg>
        </div>
        <div class="msg-bubble">
          <span class="working-text">正在执行任务</span>
          <span class="cursor">▌</span>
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
import { loadMe } from '../utils/auth'
import UserBar from '../components/UserBar.vue'

// 预设任务与智能体真实具备的工具一一对应：搜索 / 抓取 / 文件+PDF / 资源下载
// 场景定位：技术调研与排障，示例只使用真实存在的工具能力
const presetTasks = [
  '搜索 Spring AI 的最新版本和新特性，整理成一份要点总结',
  '抓取 https://spring.io/projects/spring-ai 页面内容，总结这个项目是做什么的',
  '调研 Java 服务出现 OutOfMemoryError 的常见原因，整理成一份排查清单 PDF 报告',
  '搜索 Java 21 虚拟线程的介绍文章，下载一张相关配图保存到本地'
]

const messages = ref([])
const inputText = ref('')
const loading = ref(false)
const messagesRef = ref(null)
let eventSource = null
let stepCount = 0
// 是否已收到结束事件（完成或出错），用来区分"正常结束"和"连接中断"
let finished = false
// 多轮会话 id：后端在 conversation 事件里下发，后续请求带上它，智能体记得之前的对话
let conversationId = null

function startNewChat() {
  if (loading.value) return
  conversationId = null
  messages.value = []
  stepCount = 0
}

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

function downloadUrl(path) {
  return `${getApiBaseUrl()}/api/ai/manus/files/download?path=${encodeURIComponent(path)}`
}

function pushAssistant(message) {
  stepCount++
  messages.value.push({ ...message, step: stepCount })
  scrollToBottom()
}

function listen(name, handler) {
  eventSource.addEventListener(name, (event) => {
    let data
    try {
      data = JSON.parse(event.data)
    } catch (e) {
      return
    }
    handler(data)
  })
}

function sendPreset(task) {
  if (loading.value) return
  inputText.value = task
  sendMessage()
}

async function sendMessage() {
  const text = inputText.value.trim()
  if (!text || loading.value) return

  messages.value.push({ type: 'user', content: text })
  inputText.value = ''
  loading.value = true
  stepCount = 0
  finished = false

  const params = new URLSearchParams({ message: text })
  if (conversationId) params.set('conversationId', conversationId)

  // withCredentials：开发环境跨端口也要带上登录 Cookie
  eventSource = new EventSource(`${getApiBaseUrl()}/api/ai/manus/chat?${params.toString()}`, { withCredentials: true })

  // 按事件类型分别处理，事件名与后端约定
  listen('conversation', (data) => { conversationId = data.conversationId })
  listen('thought', (data) => pushAssistant({ type: 'thought', text: data.text }))
  listen('tool', (data) => pushAssistant({ type: 'tool', expanded: false, ...data }))
  listen('finish', (data) => {
    finished = true
    pushAssistant({ type: 'finish', ...data })
    loadMe() // 刷新右上角剩余任务次数
  })
  listen('fail', (data) => {
    finished = true
    pushAssistant({ type: 'fail', message: data.message })
  })

  // 今日任务额度用完：服务端进模型前拒绝（JSON 载荷，与其余事件一致）
  listen('quota_exceeded', (data) => {
    finished = true
    eventSource.close()
    eventSource = null
    loading.value = false
    pushAssistant({ type: 'fail', message: data.message || '今日智能体任务额度已用完，明天再来吧' })
    loadMe()
  })

  eventSource.onerror = () => {
    eventSource.close()
    eventSource = null
    loading.value = false
    if (!finished) {
      stepCount++
      messages.value.push({ type: 'fail', step: stepCount, message: '连接中断，任务没有完成，请重新发送。' })
    }
    scrollToBottom()
  }
}
</script>

<style scoped>
.chat-page {
  --ok: #4ade80;
  --bad: #ff6b81;
  --warn: #ffb86b;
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

.new-chat-btn {
  padding: 0.3rem 0.7rem;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.72rem;
  font-family: var(--font-body);
  cursor: pointer;
  transition: all 0.25s ease;
}

.new-chat-btn:hover:not(:disabled) {
  border-color: var(--manus-primary);
  color: var(--manus-primary);
}

.new-chat-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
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
  color: var(--manus-primary);
  background: rgba(0, 229, 255, 0.08);
  border: 1px solid rgba(0, 229, 255, 0.2);
  box-shadow: 0 0 24px var(--manus-glow-soft);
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
  border-color: rgba(0, 229, 255, 0.35);
  background: rgba(0, 229, 255, 0.06);
  box-shadow: 0 0 14px var(--manus-glow-soft);
}

.preset-arrow {
  color: var(--manus-primary);
  font-weight: 700;
  margin-right: 0.5rem;
}

.welcome-hint {
  margin-top: 0.9rem;
  font-size: 0.72rem;
  color: var(--text-muted);
}

/* ── Messages ── */
.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 1.5rem 1.25rem;
  display: flex;
  flex-direction: column;
  gap: 0.9rem;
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

/* 所有内容按纯文字显示，保留换行 */
.text {
  white-space: pre-wrap;
  word-break: break-word;
}

/* ── Thought ── */
.msg-bubble.thought {
  background: transparent;
  border-style: dashed;
  color: var(--text-secondary);
  padding: 0.5rem 0.9rem;
}

/* ── Tool ── */
.tool-head {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  margin-bottom: 0.4rem;
}

.step-label {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  font-family: var(--font-display);
  font-size: 0.6rem;
  font-weight: 700;
  letter-spacing: 0.15em;
  color: var(--manus-primary);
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

.tool-name {
  font-weight: 600;
}

.status {
  margin-left: auto;
  font-size: 0.7rem;
  padding: 0.1rem 0.5rem;
  border-radius: 999px;
  border: 1px solid transparent;
}

.msg-bubble.tool.ok .status {
  color: var(--ok);
  border-color: rgba(74, 222, 128, 0.35);
}

.msg-bubble.tool.bad {
  border-color: rgba(255, 107, 129, 0.45);
}

.msg-bubble.tool.bad .status {
  color: var(--bad);
  border-color: rgba(255, 107, 129, 0.45);
}

.tool-summary {
  color: var(--text-primary);
}

.toggle {
  margin-top: 0.4rem;
  padding: 0;
  border: none;
  background: transparent;
  color: var(--manus-primary);
  font-size: 0.75rem;
  cursor: pointer;
}

.toggle:hover {
  text-decoration: underline;
}

.detail {
  margin: 0.4rem 0 0;
  padding: 0.6rem 0.75rem;
  max-height: 260px;
  overflow: auto;
  border-radius: 8px;
  background: rgba(0, 0, 0, 0.35);
  border: 1px solid var(--border-subtle);
  color: var(--text-secondary);
  font-family: var(--font-body);
  font-size: 0.78rem;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}

/* ── Artifacts ── */
.artifacts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-top: 0.6rem;
}

.artifacts-title {
  width: 100%;
  font-size: 0.72rem;
  color: var(--text-muted);
  letter-spacing: 0.05em;
}

.file-link,
.download-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  padding: 0.25rem 0.7rem;
  border-radius: 8px;
  font-size: 0.8rem;
  text-decoration: none;
  color: var(--manus-primary);
  background: rgba(0, 229, 255, 0.08);
  border: 1px solid rgba(0, 229, 255, 0.2);
  transition: all 0.25s ease;
}

.file-link:hover,
.download-btn:hover {
  background: rgba(0, 229, 255, 0.16);
  box-shadow: 0 0 14px var(--manus-glow-soft);
}

/* ── Finish ── */
.msg-bubble.finish {
  border-color: rgba(0, 229, 255, 0.3);
  box-shadow: 0 0 20px var(--manus-glow-soft);
}

.finish-head {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  font-weight: 600;
  font-size: 0.85rem;
  color: var(--manus-primary);
  margin-bottom: 0.3rem;
}

.steps {
  font-size: 0.7rem;
  font-weight: 400;
  color: var(--text-muted);
}

.msg-bubble.finish.warn {
  border-color: rgba(255, 184, 107, 0.5);
}

.msg-bubble.finish.warn .finish-head {
  color: var(--warn);
}

.download-btn {
  font-weight: 600;
}

/* ── Fail ── */
.msg-bubble.fail {
  border-color: rgba(255, 107, 129, 0.5);
  box-shadow: 0 0 16px rgba(255, 107, 129, 0.12);
}

.msg-bubble.fail .event-tag {
  color: var(--bad);
  border-color: rgba(255, 107, 129, 0.45);
}

/* ── Working ── */
.working-text {
  color: var(--text-secondary);
  margin-right: 0.3rem;
}

.cursor {
  animation: blink 1s step-end infinite;
  color: var(--manus-primary);
  font-weight: 300;
  text-shadow: 0 0 8px var(--manus-glow);
}

.event-tag {
  display: inline-block;
  margin-right: 0.45rem;
  padding: 0 0.4rem;
  font-size: 0.65rem;
  border-radius: 4px;
  border: 1px solid var(--border-glow);
  color: var(--text-muted);
  vertical-align: middle;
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
