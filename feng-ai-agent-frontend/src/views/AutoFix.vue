<template>
  <div class="autofix">
    <header class="topbar">
      <div>
        <h1>自动排障</h1>
        <p class="sub">领单 → 拿日志 → 找原因 → 改代码 → 验证截图 → 人工确认 → 流转单子</p>
      </div>
      <div class="actions">
        <button class="btn primary" :disabled="running" @click="startRun">
          {{ running ? '运行中…' : '开始运行' }}
        </button>
        <button class="btn" :disabled="running" @click="loadTickets">刷新</button>
        <button class="btn danger" :disabled="running" @click="resetData">重置数据</button>
      </div>
    </header>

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
          <div v-if="events.length === 0" class="empty">点击「开始运行」后，这里会实时显示每一步的进展。</div>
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
              <td>{{ ticket.id }}</td>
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
          <h4>日志</h4>
          <button class="btn small" @click="loadLog(selected.id)">查看当前日志</button>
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
          <div class="actions">
            <button class="btn primary" @click="review(true)">确认修好</button>
            <button class="btn danger" @click="review(false)">打回</button>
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
  </div>
</template>

<script>
import { nextTick } from 'vue'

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
    ...options,
  })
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
      const response = await request('/tickets')
      this.tickets = await response.json()
      if (this.selected) {
        this.selectTicket(this.selected.id)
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
    startRun() {
      this.running = true
      this.events = []
      this.currentStage = null
      const source = new EventSource(`${BASE}/run`)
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
  },
  mounted() {
    this.loadTickets()
  },
}
</script>

<style scoped>
/* 全局 body 是 overflow: hidden，这里让页面自身成为滚动容器，否则内容超出一屏后无法滚动 */
.autofix {
  height: 100vh;
  overflow-y: auto;
  /* 全局滚动条是浅色（配深色背景），浅色页面上需要单独指定颜色 */
  scrollbar-color: #c5cad3 transparent;
  padding: 24px;
  background: #f4f6fa;
  color: #1c2026;
  font-size: 14px;
  line-height: 1.6;
}

.topbar {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 16px;
}

.topbar h1 {
  margin: 0;
  font-size: 22px;
  font-weight: 500;
}

.sub {
  margin: 4px 0 0;
  color: #6b7280;
}

.actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.layout {
  display: grid;
  grid-template-columns: 1fr 1.4fr;
  gap: 16px;
  align-items: start;
}

.panel {
  background: #fff;
  border: 1px solid #e5e8ee;
  border-radius: 12px;
  padding: 16px;
}

.detail {
  grid-column: 1 / -1;
}

.panel h3 {
  margin: 0 0 12px;
  font-size: 15px;
  font-weight: 500;
}

.panel h4 {
  margin: 0 0 8px;
  font-size: 14px;
  font-weight: 500;
}

.btn {
  border: 1px solid #d5dae3;
  background: #fff;
  color: #1c2026;
  border-radius: 8px;
  padding: 8px 14px;
  font-size: 14px;
  cursor: pointer;
}

.btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.btn.primary {
  background: #2b5fd9;
  border-color: #2b5fd9;
  color: #fff;
}

.btn.danger {
  color: #c43c3c;
  border-color: #e3b4b4;
}

.btn.small {
  padding: 4px 10px;
  font-size: 13px;
}

.stages {
  list-style: none;
  margin: 0 0 12px;
  padding: 0;
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.stages li {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid #e5e8ee;
  color: #8a8892;
  font-size: 13px;
}

.stages li.done {
  color: #2b5fd9;
  border-color: #b9c9f0;
  background: #eef3ff;
}

.stages li.active {
  color: #fff;
  background: #2b5fd9;
  border-color: #2b5fd9;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: currentColor;
}

.events {
  height: 220px;
  overflow-y: auto;
  background: #f8f9fc;
  border: 1px solid #e5e8ee;
  border-radius: 8px;
  padding: 8px 12px;
}

.event {
  display: flex;
  gap: 8px;
  padding: 3px 0;
  border-bottom: 1px dashed #eceff4;
}

.event-stage {
  flex: none;
  color: #2b5fd9;
  min-width: 64px;
}

.empty {
  color: #8a8892;
}

.tickets {
  width: 100%;
  border-collapse: collapse;
}

.tickets th,
.tickets td {
  text-align: left;
  padding: 8px;
  border-bottom: 1px solid #eceff4;
}

.tickets tbody tr {
  cursor: pointer;
}

.tickets tbody tr:hover,
.tickets tbody tr.selected {
  background: #eef3ff;
}

.title-cell {
  max-width: 260px;
}

.badge {
  display: inline-block;
  padding: 1px 8px;
  border-radius: 999px;
  font-size: 12px;
  border: 1px solid transparent;
}

.badge.pending { background: #eef3ff; color: #2b5fd9; border-color: #b9c9f0; }
.badge.progress { background: #fff4e0; color: #9a6400; border-color: #efd4a0; }
.badge.waiting { background: #ede9ff; color: #5b3fb8; border-color: #cdc1f5; }
.badge.fixed { background: #e6f5ea; color: #1f7a45; border-color: #b4dfc4; }
.badge.failed, .badge.rejected { background: #fdeaea; color: #c43c3c; border-color: #f0bcbc; }
.badge.skipped { background: #f0f1f4; color: #6b7280; border-color: #dfe2e8; }
.badge.log { background: #fff4e0; color: #9a6400; }
.badge.code { background: #ede9ff; color: #5b3fb8; }

.desc {
  margin: 0 0 4px;
}

.meta {
  color: #6b7280;
  margin: 0 0 12px;
}

.block {
  margin-top: 16px;
}

.code {
  background: #1e2128;
  color: #e6e8ec;
  border-radius: 8px;
  padding: 12px;
  overflow-x: auto;
  font-size: 13px;
  margin: 8px 0 0;
  white-space: pre-wrap;
}

.mono {
  font-family: Consolas, monospace;
  color: #6b7280;
  margin-right: 8px;
}

.evidence {
  list-style: none;
  padding: 0;
  margin: 8px 0 0;
}

.evidence li {
  padding: 6px 0;
  border-bottom: 1px dashed #eceff4;
}

.quote {
  margin-left: 8px;
}

.screenshot {
  max-width: 100%;
  border-radius: 8px;
  border: 1px solid #e5e8ee;
}

.review {
  border: 1px solid #cdc1f5;
  border-radius: 8px;
  padding: 12px;
  background: #f7f4ff;
}

.hint {
  margin: 0 0 8px;
  color: #5b3fb8;
}

.review input {
  width: 100%;
  box-sizing: border-box;
  padding: 8px;
  border: 1px solid #d5dae3;
  border-radius: 8px;
  margin-bottom: 8px;
}

.history {
  padding-left: 18px;
  margin: 0;
}

.history li {
  padding: 3px 0;
}

.history li span:last-child {
  margin-left: 8px;
}
</style>
