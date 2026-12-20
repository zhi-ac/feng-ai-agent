<template>
  <div class="autofix">
    <div class="bg-orbs">
      <div class="orb orb-1"></div>
      <div class="orb orb-2"></div>
    </div>

    <header class="header">
      <button class="back-btn" @click="$router.push('/')">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18">
          <path d="M19 12H5M12 19l-7-7 7-7"/>
        </svg>
      </button>
      <div class="header-center">
        <span class="header-dot"></span>
        <h2>自动排障</h2>
      </div>
      <div class="header-actions">
        <UserBar />
        <button class="ghost-btn" :disabled="running" @click="loadTickets">刷新</button>
        <button class="ghost-btn danger" :disabled="running" @click="resetData">重置数据</button>
        <div class="mode-switch" :class="{ disabled: running }">
          <button :class="{ on: mode === 'classic' }" :disabled="running" @click="mode = 'classic'">原版</button>
          <button :class="{ on: mode === 'graph' }" :disabled="running" @click="mode = 'graph'">图版</button>
        </div>
        <button class="run-btn" :disabled="running" @click="startRun">
          <span v-if="!running">{{ mode === 'graph' ? '图版运行' : '开始运行' }}</span>
          <span v-else class="loading-text"><span class="spinner"></span>运行中…</span>
        </button>
      </div>
    </header>

    <main class="body">
      <p class="flow-meta">领单 → 拿日志 → 找原因 → 改代码 → 验证截图 → 人工确认 → 流转单子</p>

      <section class="panel intro-panel">
        <div class="block-head">
          <h3>这个演示在做什么</h3>
          <button class="ghost-btn small" @click="introOpen = !introOpen">{{ introOpen ? '收起' : '展开' }}</button>
        </div>
        <div v-if="introOpen" class="intro-body">
          <p>
            模拟场景是一个「下单金额计算」小程序的 bug：优惠金额被错误地乘以了商品数量（60 元 × 2 件、用满 100 减 20 的券，实付算成 80 元，应为 100 元）。
            工单和日志来自模拟平台，但<strong>「找原因」和「改代码」是真实调用大模型</strong>，每一步由程序把关，AI 不能跳步、不能编造结论。
          </p>
          <ol class="intro-points">
            <li>点右上角「开始运行」，AI 领一张单并自动执行到「人工确认」，左侧实时推送每一步进展。</li>
            <li>看点一：AI 给出的根因必须附日志/代码原话作依据，程序逐字核对，编造会被打回重做。</li>
            <li>看点二：BUG-001 的日志提取码已过期，会触发「重新复现问题拿新日志」的兜底逻辑。</li>
            <li>看点三：跑到「待人工确认」会停下——在右侧看验证截图，由你点「确认修好 / 打回」，AI 自己无法流转单子。</li>
            <li>「图版」是同一流程的 LangGraph4j 状态图实现，可展开上方流程图对照；「重置数据」可从头再演示。</li>
          </ol>
        </div>
      </section>

      <section class="panel graph-panel">
        <div class="block-head">
          <h3>流程图（LangGraph4j 状态图）</h3>
          <button class="ghost-btn small" @click="toggleGraph">{{ graphOpen ? '收起' : '展开' }}</button>
        </div>
        <div v-if="graphOpen" class="graph-box">
          <div v-if="graphError" class="empty">{{ graphError }}</div>
          <div v-else-if="graphSvg" class="mermaid-svg" v-html="graphSvg"></div>
          <div v-else class="empty">正在加载流程图…</div>
        </div>
      </section>

      <div class="layout">
        <section class="panel">
          <h3>运行过程</h3>
          <ol class="stages">
            <li v-for="(stage, index) in stages" :key="stage.key"
                :class="stageClass(stage.key, index)">
              <span class="dot"></span>
              <span>{{ stage.label }}</span>
            </li>
          </ol>
          <div class="events" ref="eventsBox">
            <div v-if="events.length === 0" class="empty">点击「开始运行」，AI 会真实调用大模型完成找原因、改代码，这里实时显示每一步进展；跑到「待人工确认」会停下等你在右侧确认。</div>
            <div v-for="(event, index) in events" :key="index" class="event">
              <span class="event-stage">{{ event.stage }}</span>
              <span class="event-msg">{{ event.message }}</span>
            </div>
          </div>
        </section>

        <section class="panel">
          <h3>队列表</h3>
          <table class="tickets">
            <thead>
              <tr>
                <th>单号</th>
                <th>标题</th>
                <th>状态</th>
                <th>阶段</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="ticket in tickets" :key="ticket.id"
                  :class="{ selected: selected && selected.id === ticket.id }"
                  @click="selectTicket(ticket.id)">
                <td class="mono">{{ ticket.id }}</td>
                <td class="title-cell">{{ ticket.title }}</td>
                <td><span class="badge" :class="statusClass(ticket.status)">{{ statusLabel(ticket.status) }}</span></td>
                <td>{{ stageLabel(ticket.stage) }}</td>
              </tr>
            </tbody>
          </table>
        </section>

        <section class="panel detail" v-if="selected">
          <h3>{{ selected.id }} · {{ selected.title }}</h3>
          <p class="desc">{{ selected.description }}</p>
          <p class="meta">
            上报入口：{{ selected.entry === 'api' ? '接口端' : '页面端' }} ·
            领单运行编号：{{ selected.ownerRunId || '未领单' }} ·
            提取码：{{ selected.logCode || '无' }}
          </p>

          <div class="block">
            <div class="block-head">
              <h4>日志</h4>
              <button class="ghost-btn small" @click="loadLog(selected.id)">查看当前日志</button>
            </div>
            <pre v-if="logText" class="code">{{ logText }}</pre>
          </div>

          <div class="block">
            <h4>根因分析</h4>
            <p v-if="selected.rootCause">{{ selected.rootCause }}</p>
            <p v-else class="empty">尚未完成根因分析。</p>
            <ul class="evidence" v-if="selected.evidence && selected.evidence.length">
              <li v-for="(item, index) in selected.evidence" :key="index">
                <span class="badge" :class="item.type === 'LOG' ? 'log' : 'code'">
                  {{ item.type === 'LOG' ? '日志依据' : '代码依据' }}
                </span>
                <span class="mono">{{ item.location }}</span>
                <span class="quote">{{ item.quote }}</span>
              </li>
            </ul>
          </div>

          <div class="block">
            <h4>验证截图</h4>
            <img v-if="selected.screenshotPath" class="screenshot"
                 :src="screenshotUrl(selected.screenshotPath)" alt="验证截图" />
            <p v-else class="empty">尚未生成验证截图。</p>
          </div>

          <div class="block review" v-if="selected.status === 'WAITING_HUMAN'">
            <h4>人工判断</h4>
            <p class="hint">请查看上面的截图，判断 bug 是否修好。确认通过后，单子才会流转到「已修复」。</p>
            <input v-model="comment" placeholder="备注（可选）" />
            <div class="review-actions">
              <button class="run-btn" @click="review(true)">确认修好</button>
              <button class="ghost-btn danger" @click="review(false)">打回</button>
            </div>
          </div>

          <div class="block">
            <h4>操作历史</h4>
            <ol class="history">
              <li v-for="(item, index) in selected.history" :key="index">
                <span class="mono">{{ formatTime(item.time) }}</span>
                <strong>{{ item.action }}</strong>
                <span>{{ item.detail }}</span>
              </li>
            </ol>
          </div>
        </section>
      </div>
    </main>
  </div>
</template>

<script>
import { nextTick } from 'vue'
import { auth, ensureLoaded, loadMe } from '../utils/auth'
import UserBar from '../components/UserBar.vue'

const BASE = (import.meta.env.VITE_API_BASE_URL || '') + '/api/ai/autofix'

const STAGES = [
  { key: 'CLAIM', label: '领单' },
  { key: 'COLLECT_LOG', label: '拿日志' },
  { key: 'ROOT_CAUSE', label: '找原因' },
  { key: 'FIX_CODE', label: '改代码' },
  { key: 'VERIFY', label: '验证截图' },
  { key: 'WAITING_HUMAN', label: '人工确认' },
  { key: 'ADVANCE', label: '流转单子' },
]

const STATUS_LABELS = {
  PENDING: '待处理', IN_PROGRESS: '进行中', WAITING_HUMAN: '待人工确认', FIXED: '已修复',
  FAILED: '处理失败', REJECTED: '已打回', SKIPPED: '已跳过',
}

async function request(url, options = {}) {
  const response = await fetch(BASE + url, {
    headers: { 'Content-Type': 'application/json' },
    // Session Cookie 认证：开发环境跨端口必须显式带 Cookie
    credentials: 'include',
    ...options,
  })
  if (response.status === 401) {
    const redirect = encodeURIComponent(window.location.pathname)
    window.location.href = `/login?redirect=${redirect}`
    throw new Error('请先登录')
  }
  if (!response.ok) {
    let message = response.statusText
    try {
      const body = await response.json()
      if (body && body.message) message = body.message
    } catch (e) {
      // 响应不是 JSON，使用状态文本
    }
    throw new Error(message)
  }
  return response
}

export default {
  name: 'AutoFix',
  components: { UserBar },
  data() {
    return {
      running: false,
      events: [],
      tickets: [],
      selected: null,
      logText: '',
      comment: '',
      stages: STAGES,
      currentStage: null,
      // 'classic' 走原来的 BugFixAgent；'graph' 走 LangGraph4j 图版本（BugFixGraphAgent）
      mode: 'classic',
      graphOpen: false,
      graphSvg: '',
      graphError: '',
      // 演示说明默认展开，让第一次进来的人知道点什么、看什么
      introOpen: true,
    }
  },
  methods: {
    statusLabel(status) {
      return STATUS_LABELS[status] || status
    },
    statusClass(status) {
      return {
        PENDING: 'pending', IN_PROGRESS: 'progress', WAITING_HUMAN: 'waiting', FIXED: 'fixed',
        FAILED: 'failed', REJECTED: 'rejected', SKIPPED: 'skipped',
      }[status] || ''
    },
    stageLabel(stage) {
      const item = STAGES.find((s) => s.key === stage)
      return item ? item.label : '-'
    },
    stageClass(key, index) {
      const reached = this.reachedIndex()
      if (key === this.currentStage) return 'active'
      return reached >= index ? 'done' : ''
    },
    reachedIndex() {
      return this.currentStage ? STAGES.findIndex((s) => s.key === this.currentStage) : -1
    },
    formatTime(time) {
      if (!time) return ''
      const date = new Date(time)
      const pad = (n) => String(n).padStart(2, '0')
      return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
    },
    screenshotUrl(path) {
      return `${BASE}/screenshot?path=${encodeURIComponent(path)}`
    },
    async loadTickets() {
      try {
        const response = await request('/tickets')
        this.tickets = await response.json()
        if (this.selected) {
          this.selectTicket(this.selected.id)
        }
      } catch (error) {
        // 游客可读接口，失败一般是后端没启动；不阻塞页面
        console.warn('读取工单失败', error)
      }
    },
    selectTicket(ticketId) {
      this.selected = this.tickets.find((t) => t.id === ticketId) || null
      this.logText = ''
      if (this.selected && this.selected.stage) this.currentStage = this.selected.stage
    },
    async loadLog(ticketId) {
      const response = await request(`/log/${ticketId}`)
      this.logText = await response.text()
    },
    async startRun() {
      // 运行会真实调用大模型：游客先引导登录（浏览工单/流程图不需要）
      await ensureLoaded()
      if (!auth.user) {
        this.$router.push({ path: '/login', query: { redirect: '/autofix' } })
        return
      }
      this.running = true
      this.events = []
      this.currentStage = null
      // 图版走 /run-graph（LangGraph4j 状态图），原版走 /run；两者的 SSE 事件格式完全一致
      const endpoint = this.mode === 'graph' ? '/run-graph' : '/run'
      const source = new EventSource(BASE + endpoint, { withCredentials: true })
      source.addEventListener('fix-event', (message) => {
        const event = JSON.parse(message.data)
        this.events.push(event)
        const stage = STAGES.find((s) => s.label === event.stage)
        if (stage) this.currentStage = stage.key
        nextTick(() => {
          const box = this.$refs.eventsBox
          if (box) box.scrollTop = box.scrollHeight
        })
        if (event.ticketId && (!this.selected || this.selected.id !== event.ticketId)) {
          this.loadTickets().then(() => this.selectTicket(event.ticketId))
        } else {
          this.loadTickets()
        }
      })
      source.addEventListener('done', (message) => {
        this.events.push({ stage: '完成', message: `本次运行结束：${JSON.parse(message.data).outcome}` })
        source.close()
        this.running = false
        this.loadTickets()
        loadMe() // 刷新右上角剩余任务次数
      })
      // 今日任务额度用完：服务端进模型前拒绝
      source.addEventListener('quota_exceeded', (message) => {
        this.events.push({ stage: '额度', message: message.data || '今日智能体任务额度已用完，明天再来吧' })
        source.close()
        this.running = false
        loadMe()
      })
      source.addEventListener('error', (message) => {
        if (message.data) {
          this.events.push({ stage: '错误', message: message.data })
        }
        source.close()
        this.running = false
        this.loadTickets()
      })
    },
    async review(approved) {
      try {
        const response = await request('/review', {
          method: 'POST',
          body: JSON.stringify({ ticketId: this.selected.id, approved, comment: this.comment }),
        })
        await response.json()
        this.comment = ''
        await this.loadTickets()
        this.selectTicket(this.selected.id)
      } catch (error) {
        alert('人工确认失败：' + error.message)
      }
    },
    async resetData() {
      if (!confirm('确定要把模拟数据恢复到初始状态吗？')) return
      try {
        await request('/reset', { method: 'POST' })
        this.events = []
        this.selected = null
        this.currentStage = null
        await this.loadTickets()
      } catch (error) {
        alert('重置失败：' + error.message)
      }
    },
    toggleGraph() {
      this.graphOpen = !this.graphOpen
      if (this.graphOpen && !this.graphSvg && !this.graphError) this.renderGraph()
    },
    async renderGraph() {
      try {
        // 后端 /graph 返回 LangGraph4j 导出的 Mermaid 源码
        const response = await request('/graph')
        const source = (await response.text()).trim()
        // 动态加载 mermaid：只有点开流程图面板才会拉这个包
        const mermaid = (await import('mermaid')).default
        mermaid.initialize({ startOnLoad: false, theme: 'dark', securityLevel: 'loose' })
        const { svg } = await mermaid.render('autofix-graph-' + Date.now(), source)
        this.graphSvg = svg
      } catch (error) {
        this.graphError = '流程图加载失败：' + error.message
      }
    },
  },
  mounted() {
    this.loadTickets()
  },
}
</script>

<style scoped>
.autofix {
  position: relative;
  height: 100vh;
  overflow-y: auto;
  background: var(--bg-deep);
  color: var(--text-primary);
  font-size: 0.88rem;
  line-height: 1.65;
}

/* ── Background ── */
.bg-orbs {
  position: fixed;
  inset: 0;
  pointer-events: none;
  overflow: hidden;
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
  background: var(--reflection-primary);
}

.orb-2 {
  width: 320px;
  height: 320px;
  bottom: -60px;
  left: -80px;
  background: var(--reflection-secondary);
}

/* ── Header ── */
.header {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 1rem;
  padding: 0.75rem 1.25rem;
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
  border-color: var(--reflection-primary);
  color: var(--reflection-primary);
  box-shadow: 0 0 12px var(--reflection-glow-soft);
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
  background: var(--reflection-primary);
  box-shadow: 0 0 8px var(--reflection-glow);
  animation: pulse 2s ease-in-out infinite;
}

@keyframes pulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.5; transform: scale(0.85); }
}

.header h2 {
  font-family: var(--font-display);
  font-size: 0.85rem;
  font-weight: 600;
  letter-spacing: 0.08em;
  color: var(--text-primary);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 0.6rem;
}

.ghost-btn {
  height: 36px;
  padding: 0 0.9rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-family: var(--font-display);
  font-size: 0.7rem;
  letter-spacing: 0.08em;
  cursor: pointer;
  transition: all 0.25s ease;
}

.ghost-btn:hover:not(:disabled) {
  border-color: var(--reflection-primary);
  color: var(--reflection-primary);
}

.ghost-btn.danger:hover:not(:disabled) {
  border-color: rgba(255, 107, 129, 0.5);
  color: #ff6b81;
  box-shadow: 0 0 12px rgba(255, 107, 129, 0.12);
}

.ghost-btn:disabled {
  opacity: 0.3;
  cursor: not-allowed;
}

.ghost-btn.small {
  height: 28px;
  padding: 0 0.7rem;
  font-size: 0.65rem;
}

/* ── 运行模式切换：原版 / 图版 ── */
.mode-switch {
  display: flex;
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  overflow: hidden;
  height: 36px;
}

.mode-switch.disabled {
  opacity: 0.4;
}

.mode-switch button {
  padding: 0 0.8rem;
  border: none;
  background: transparent;
  color: var(--text-muted);
  font-family: var(--font-display);
  font-size: 0.7rem;
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: all 0.25s ease;
}

.mode-switch button.on {
  color: #fff;
  background: var(--reflection-gradient);
}

.mode-switch button:disabled {
  cursor: not-allowed;
}

/* ── 流程图面板 ── */
/* ── Intro (demo guide) ── */
.intro-panel {
  margin-bottom: 1rem;
}

.intro-panel .block-head {
  margin-bottom: 0;
}

.intro-panel .block-head h3 {
  margin-bottom: 0;
}

.intro-body {
  margin-top: 0.75rem;
  font-size: 0.82rem;
  line-height: 1.7;
  color: var(--text-secondary);
}

.intro-body strong {
  color: var(--text-primary);
}

.intro-points {
  margin: 0.6rem 0 0;
  padding-left: 1.2rem;
  display: flex;
  flex-direction: column;
  gap: 0.3rem;
}

.graph-panel {
  margin-bottom: 1rem;
}

.graph-panel .block-head {
  margin-bottom: 0;
}

.graph-panel .block-head h3 {
  margin-bottom: 0;
}

.graph-box {
  margin-top: 0.75rem;
  background: rgba(0, 0, 0, 0.3);
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  padding: 0.75rem;
  overflow-x: auto;
}

.mermaid-svg :deep(svg) {
  max-width: 100%;
  height: auto;
}

.run-btn {
  height: 36px;
  padding: 0 1.2rem;
  border: none;
  border-radius: 10px;
  cursor: pointer;
  font-family: var(--font-display);
  font-size: 0.75rem;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #fff;
  background: var(--reflection-gradient);
  box-shadow: 0 0 16px var(--reflection-glow-soft);
  transition: all 0.25s ease;
}

.run-btn:hover:not(:disabled) {
  box-shadow: 0 0 28px var(--reflection-glow);
  transform: translateY(-1px);
}

.run-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
  box-shadow: none;
}

.loading-text {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
}

.spinner {
  width: 13px;
  height: 13px;
  border: 2px solid rgba(255, 255, 255, 0.35);
  border-top-color: #fff;
  border-radius: 50%;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ── Body ── */
.body {
  position: relative;
  z-index: 1;
  padding: 1.5rem 1.25rem 3rem;
}

.flow-meta {
  font-size: 0.78rem;
  color: var(--text-muted);
  margin-bottom: 1.25rem;
}

.layout {
  display: grid;
  grid-template-columns: 1fr 1.4fr;
  gap: 1rem;
  align-items: start;
}

.panel {
  background: var(--bg-card);
  backdrop-filter: blur(16px);
  border: 1px solid var(--border-subtle);
  border-radius: 16px;
  padding: 1.25rem;
  transition: border-color 0.3s ease, box-shadow 0.3s ease;
}

.panel:hover {
  border-color: rgba(167, 139, 250, 0.2);
}

.detail {
  grid-column: 1 / -1;
}

.panel h3 {
  font-family: var(--font-display);
  font-size: 0.8rem;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: var(--text-secondary);
  margin-bottom: 0.9rem;
}

.panel h4 {
  font-size: 0.82rem;
  font-weight: 600;
  letter-spacing: 0.05em;
  color: var(--reflection-secondary);
}

/* ── Stages ── */
.stages {
  list-style: none;
  margin: 0 0 0.9rem;
  padding: 0;
  display: flex;
  gap: 0.4rem;
  flex-wrap: wrap;
}

.stages li {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  padding: 0.25rem 0.65rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  color: var(--text-muted);
  font-size: 0.75rem;
  transition: all 0.25s ease;
}

.stages li.done {
  color: var(--reflection-secondary);
  border-color: rgba(167, 139, 250, 0.3);
  background: rgba(167, 139, 250, 0.08);
}

.stages li.active {
  color: #fff;
  background: var(--reflection-gradient);
  border-color: transparent;
  box-shadow: 0 0 14px var(--reflection-glow-soft);
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
}

/* ── Events ── */
.events {
  height: 220px;
  overflow-y: auto;
  background: rgba(0, 0, 0, 0.3);
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  padding: 0.5rem 0.75rem;
}

.event {
  display: flex;
  gap: 0.6rem;
  padding: 0.2rem 0;
  border-bottom: 1px dashed var(--border-subtle);
  font-size: 0.8rem;
}

.event-stage {
  flex: none;
  color: var(--reflection-primary);
  min-width: 64px;
}

.event-msg {
  color: var(--text-primary);
  word-break: break-all;
}

.empty {
  color: var(--text-muted);
  font-size: 0.82rem;
}

/* ── Tickets ── */
.tickets {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.82rem;
}

.tickets th {
  text-align: left;
  padding: 0.5rem;
  color: var(--text-muted);
  font-weight: 500;
  font-size: 0.72rem;
  letter-spacing: 0.08em;
  border-bottom: 1px solid var(--border-glow);
}

.tickets td {
  text-align: left;
  padding: 0.5rem;
  border-bottom: 1px solid var(--border-subtle);
}

.tickets tbody tr {
  cursor: pointer;
  transition: background 0.2s ease;
}

.tickets tbody tr:hover,
.tickets tbody tr.selected {
  background: rgba(167, 139, 250, 0.08);
}

.title-cell {
  max-width: 260px;
}

/* ── Badges ── */
.badge {
  display: inline-block;
  padding: 0.1rem 0.55rem;
  border-radius: 999px;
  font-size: 0.7rem;
  border: 1px solid transparent;
  white-space: nowrap;
}

.badge.pending { background: rgba(0, 229, 255, 0.08); color: var(--manus-primary); border-color: rgba(0, 229, 255, 0.2); }
.badge.progress { background: rgba(255, 184, 107, 0.08); color: #ffb86b; border-color: rgba(255, 184, 107, 0.25); }
.badge.waiting { background: rgba(167, 139, 250, 0.1); color: var(--reflection-secondary); border-color: rgba(167, 139, 250, 0.3); }
.badge.fixed { background: rgba(74, 222, 128, 0.08); color: #4ade80; border-color: rgba(74, 222, 128, 0.25); }
.badge.failed, .badge.rejected { background: rgba(255, 107, 129, 0.08); color: #ff6b81; border-color: rgba(255, 107, 129, 0.25); }
.badge.skipped { background: rgba(255, 255, 255, 0.04); color: var(--text-muted); border-color: var(--border-subtle); }
.badge.log { background: rgba(255, 184, 107, 0.08); color: #ffb86b; border-color: rgba(255, 184, 107, 0.25); }
.badge.code { background: rgba(167, 139, 250, 0.1); color: var(--reflection-secondary); border-color: rgba(167, 139, 250, 0.3); }

/* ── Detail ── */
.desc {
  margin: 0 0 0.25rem;
}

.meta {
  font-size: 0.78rem;
  color: var(--text-muted);
  margin: 0 0 0.9rem;
}

.block {
  margin-top: 1.1rem;
}

.block h4 {
  margin-bottom: 0.5rem;
}

.block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.6rem;
  margin-bottom: 0.5rem;
}

.block-head h4 {
  margin-bottom: 0;
}

.code {
  background: rgba(0, 0, 0, 0.4);
  border: 1px solid var(--border-subtle);
  color: var(--text-primary);
  border-radius: 10px;
  padding: 0.75rem;
  overflow-x: auto;
  font-family: Consolas, monospace;
  font-size: 0.78rem;
  margin: 0.5rem 0 0;
  white-space: pre-wrap;
}

.mono {
  font-family: Consolas, monospace;
  color: var(--text-secondary);
  margin-right: 0.5rem;
}

.evidence {
  list-style: none;
  padding: 0;
  margin: 0.5rem 0 0;
}

.evidence li {
  padding: 0.4rem 0;
  border-bottom: 1px dashed var(--border-subtle);
  font-size: 0.82rem;
}

.quote {
  margin-left: 0.5rem;
  color: var(--text-secondary);
}

.screenshot {
  max-width: 100%;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
}

/* ── Review ── */
.review {
  border: 1px solid rgba(167, 139, 250, 0.3);
  border-radius: 12px;
  padding: 0.9rem 1rem;
  background: rgba(167, 139, 250, 0.06);
  box-shadow: 0 0 20px var(--reflection-glow-soft);
}

.hint {
  margin: 0 0 0.6rem;
  font-size: 0.8rem;
  color: var(--reflection-secondary);
}

.review input {
  width: 100%;
  box-sizing: border-box;
  padding: 0.5rem 0.7rem;
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-primary);
  font-size: 0.82rem;
  font-family: var(--font-body);
  margin-bottom: 0.6rem;
  transition: border-color 0.25s ease;
}

.review input::placeholder {
  color: var(--text-muted);
}

.review input:focus {
  outline: none;
  border-color: var(--reflection-primary);
}

.review-actions {
  display: flex;
  gap: 0.6rem;
}

/* ── History ── */
.history {
  padding-left: 1.1rem;
  margin: 0;
  font-size: 0.82rem;
}

.history li {
  padding: 0.2rem 0;
}

.history li strong {
  color: var(--reflection-secondary);
  font-weight: 600;
}

.history li span:last-child {
  margin-left: 0.5rem;
  color: var(--text-secondary);
}

@media (max-width: 900px) {
  .layout {
    grid-template-columns: 1fr;
  }
}
</style>