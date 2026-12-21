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
        <span class="tip-anchor">
          <button class="run-btn guide-btn" :class="{ 'tip-pulse': showEntryTip }" :disabled="running || guidedRunning" @click="startGuide">
            <span>引导演示</span>
          </button>
          <span v-if="showEntryTip" class="tip-bubble tip-down">第一次来？点这里，手把手看 AI 修一个 bug</span>
        </span>
        <button class="run-btn" :disabled="running || guidedRunning" @click="startRun">
          <span v-if="!running">开始运行</span>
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
            <li><strong>第一次来？点右上角「引导演示」</strong>：真实运行一次，但每一步停下来讲给你听，跟着点「下一步」就能看完整个流程，最后由你亲手确认。</li>
            <li>熟练后可点「开始运行」，AI 领一张单并自动执行到「人工确认」，左侧实时推送每一步进展。</li>
            <li>看点一：AI 给出的根因必须附日志/代码原话作依据，程序逐字核对，编造会被打回重做。</li>
            <li>看点二：BUG-001 的日志提取码已过期，会触发「重新复现问题拿新日志」的兜底逻辑。</li>
            <li>看点三：跑到「待人工确认」会停下——在右侧看验证截图，由你点「确认修好 / 打回」，AI 自己无法流转单子。</li>
            <li>整个流程由 LangGraph4j 状态图编排（图版实现），可展开上方流程图对照；队列表右上角的「重置数据」可从头再演示。</li>
          </ol>
        </div>
      </section>

      <!-- 引导进行中：顶部只留窄条进度，讲解下沉到当前区块的就地横幅，操作在底部悬浮条 -->
      <section v-if="guide && guide.phase === 'walk'" class="guide-strip">
        <ol class="guide-progress">
          <li v-for="(step, index) in GUIDE_STEPS" :key="step.key"
              :class="{ done: index < guide.stepIndex, active: index === guide.stepIndex }">
            {{ index + 1 }} {{ step.short }}
          </li>
        </ol>
      </section>

      <!-- 引导结束：术语小结 / 失败提示 -->
      <section v-else-if="guide" class="panel guide-panel" ref="guidePanel">
        <div class="block-head">
          <h3>引导演示 · {{ guide.headline }}</h3>
        </div>
        <div v-if="guide.phase === 'done'" class="guide-card">
          <p class="guide-what">{{ guide.doneMessage }}</p>
          <ul class="guide-terms">
            <li v-for="item in GUIDE_TERMS" :key="item.term">
              <strong>{{ item.term }}</strong><span>{{ item.desc }}</span>
            </li>
          </ul>
          <div class="guide-actions">
            <button class="run-btn" @click="exitGuide">完成，自由探索</button>
            <button class="ghost-btn" @click="restartGuide">再来一遍（重置数据）</button>
          </div>
        </div>
        <div v-else-if="guide.phase === 'failed'" class="guide-card">
          <p class="guide-what">{{ guide.failMessage }}</p>
          <div class="guide-actions">
            <button class="run-btn" @click="exitGuide">退出引导</button>
          </div>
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
        <section class="panel" ref="eventsPanel"
                 :class="{ 'guide-highlight': guideFocus === 'events', 'guide-dim': guideDim('events') }">
          <div v-if="guideFocus === 'events'" class="guide-spot">
            <p class="guide-spot-title">第 {{ guide.stepIndex + 1 }} 步 · {{ guideStep.short }} —— {{ guideStep.what }}</p>
            <p class="guide-spot-look">看这里：{{ guideStep.look }}</p>
            <p class="guide-spot-term">行业术语：{{ guideStep.term }}</p>
          </div>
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

        <section class="panel" ref="queuePanel"
                 :class="{ 'guide-highlight': guideFocus === 'queue', 'guide-dim': guideDim('queue') }">
          <div v-if="guideFocus === 'queue'" class="guide-spot">
            <p class="guide-spot-title">第 {{ guide.stepIndex + 1 }} 步 · {{ guideStep.short }} —— {{ guideStep.what }}</p>
            <p class="guide-spot-look">看这里：{{ guideStep.look }}</p>
            <p class="guide-spot-term">行业术语：{{ guideStep.term }}</p>
          </div>
          <div class="block-head">
            <h3>队列表</h3>
            <span class="queue-actions">
              <button class="ghost-btn small" :disabled="running || guidedRunning" @click="loadTickets">刷新</button>
              <button class="ghost-btn small danger" :disabled="running || guidedRunning" @click="resetData">重置数据</button>
            </span>
          </div>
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

          <div class="block" ref="logBlock"
               :class="{ 'guide-highlight': guideFocus === 'log', 'guide-dim': guideDim('log') }">
            <div v-if="guideFocus === 'log'" class="guide-spot">
              <p class="guide-spot-title">第 {{ guide.stepIndex + 1 }} 步 · {{ guideStep.short }} —— {{ guideStep.what }}</p>
              <p class="guide-spot-look">看这里：{{ guideStep.look }}</p>
              <p v-if="guideStep.dynamic" class="guide-spot-dynamic">{{ guideStep.dynamic }}</p>
              <p class="guide-spot-term">行业术语：{{ guideStep.term }}</p>
            </div>
            <div class="block-head">
              <h4>日志</h4>
              <button class="ghost-btn small" @click="loadLog(selected.id)">查看当前日志</button>
            </div>
            <pre v-if="logText" class="code">{{ logText }}</pre>
          </div>

          <div class="block" ref="rootCauseBlock"
               :class="{ 'guide-highlight': guideFocus === 'rootCause', 'guide-dim': guideDim('rootCause') }">
            <div v-if="guideFocus === 'rootCause'" class="guide-spot">
              <p class="guide-spot-title">第 {{ guide.stepIndex + 1 }} 步 · {{ guideStep.short }} —— {{ guideStep.what }}</p>
              <p class="guide-spot-look">看这里：{{ guideStep.look }}</p>
              <p class="guide-spot-term">行业术语：{{ guideStep.term }}</p>
            </div>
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

          <div class="block" ref="screenshotBlock"
               :class="{ 'guide-highlight': guideFocus === 'screenshot', 'guide-dim': guideDim('screenshot') }">
            <div v-if="guideFocus === 'screenshot'" class="guide-spot">
              <p class="guide-spot-title">第 {{ guide.stepIndex + 1 }} 步 · {{ guideStep.short }} —— {{ guideStep.what }}</p>
              <p class="guide-spot-look">看这里：{{ guideStep.look }}</p>
              <p class="guide-spot-term">行业术语：{{ guideStep.term }}</p>
            </div>
            <h4>验证截图</h4>
            <img v-if="selected.screenshotPath" class="screenshot"
                 :src="screenshotUrl(selected.screenshotPath)" alt="验证截图" />
            <p v-else class="empty">尚未生成验证截图。</p>
          </div>

          <div class="block review" ref="reviewBlock" v-if="selected.status === 'WAITING_HUMAN'"
               :class="{ 'guide-highlight': guideFocus === 'review' }">
            <div v-if="guideFocus === 'review'" class="guide-spot">
              <p class="guide-spot-title">第 {{ guide.stepIndex + 1 }} 步 · {{ guideStep.short }} —— {{ guideStep.what }}</p>
              <p class="guide-spot-look">看这里：{{ guideStep.look }}</p>
              <p class="guide-spot-term">行业术语：{{ guideStep.term }}</p>
            </div>
            <h4>人工判断</h4>
            <p class="hint">请查看上面的截图，判断 bug 是否修好。确认通过后，单子才会流转到「已修复」。</p>
            <input v-model="comment" placeholder="备注（可选）" />
            <div class="review-actions">
              <span class="tip-anchor">
                <button class="run-btn" @click="review(true)">确认修好</button>
                <span v-if="showReviewTip" class="tip-bubble tip-up tip-left">轮到你了：看完截图点这里（不满意就打回）</span>
              </span>
              <button class="ghost-btn danger" @click="review(false)">打回</button>
            </div>
          </div>

          <div class="block" :class="{ 'guide-dim': guidedRunning }">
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

    <!-- 底部悬浮操作条：滚到哪都在，操作不必回顶部 -->
    <div v-if="guide && guide.phase === 'walk'" class="guide-dock">
      <span class="dock-step">第 {{ guide.stepIndex + 1 }} / {{ GUIDE_STEPS.length }} 步 · {{ guideStep ? guideStep.short : '' }}</span>
      <span v-if="!guideStepReady" class="dock-waiting"><span class="spinner"></span>AI 正在真实执行…</span>
      <span class="dock-spacer"></span>
      <button class="ghost-btn small" @click="toggleAutoPlay">{{ guide.auto ? '停止自动播放' : '自动播放' }}</button>
      <button class="ghost-btn small" @click="scrollToFocus">回到当前步骤</button>
      <button class="ghost-btn small danger" @click="exitGuide">退出</button>
      <span v-if="guideStep && guideStep.key !== 'WAITING_HUMAN'" class="tip-anchor">
        <button class="run-btn" :disabled="!guideStepReady" @click="guideNext">
          {{ guideNextLabel }}
        </button>
        <span v-if="showNextTip" class="tip-bubble tip-up tip-right">点这里放行这一步，页面会带你去看关键位置</span>
      </span>
      <span v-else class="tip-anchor">
        <button class="run-btn" :disabled="!guideStepReady" @click="scrollToReview">
          {{ guideStepReady ? '去人工确认' : '等待 AI 执行…' }}
        </button>
        <span v-if="showReviewGoTip" class="tip-bubble tip-up tip-right">AI 的活干完了，点这里去下方做最终判断</span>
      </span>
    </div>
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

// 引导演示：把一次真实运行的 SSE 事件按阶段分组缓冲，面试官每点一次「下一步」放行一组。
// 后端仍是连续执行，这里控制的只是展示节奏；「人工确认」是流程真实的暂停点，由面试官亲手审批。
const GUIDE_STEPS = [
  {
    key: 'CLAIM', short: '领单', focus: 'queue',
    what: 'AI 从队列表领走一张「待处理」的单子。领单时先把单子改成「进行中」并写上本次运行编号，再重新读一遍核对编号还是自己的——被别的运行实例抢走就换下一张。',
    look: '队列表里这张单子的状态变成「进行中」，详情里的「领单运行编号」就是防抢的凭据。',
    term: '任务认领 + 乐观锁（先改再核对，而不是加锁排队）',
  },
  {
    key: 'COLLECT_LOG', short: '拿日志', focus: 'log',
    what: 'AI 用单子上的提取码去日志平台下载日志。提取码会过期——过期时程序不会报错放弃，而是把出问题的操作重新走一遍，拿一份新日志。',
    look: '下方已自动展开这张单子的日志。留意运行过程里有没有「提取码过期，重新操作」的兜底事件（BUG-001 必现）。',
    term: '问题复现 + 兜底策略（降级不是失败，是换条路拿到同样的东西）',
  },
  {
    key: 'ROOT_CAUSE', short: '找原因', focus: 'rootCause',
    what: '这一步真实调用大模型。AI 必须按固定格式交卷：根因结论 + 至少一条日志依据和一条代码依据，每条依据都要写出日志或源码里逐字出现的原话。程序拿原话回去逐字核对，找不到就打回重做，最多 3 次。',
    look: '下方「根因分析」区块：结论下面挂着日志依据和代码依据，每条都能在原文件里找到原话。AI 编造的依据过不了这一关。',
    term: '根因分析 + 证据链校验（防模型幻觉的工程手段）',
  },
  {
    key: 'FIX_CODE', short: '改代码', focus: 'events',
    what: '再次真实调用大模型，给出修改前后的代码。程序把关：只许改示例程序的 src/ 业务代码、不许碰校验程序，最多改 2 个文件 30 行，超限就撤销重改；合格的修改提交到独立的 fix/单号 分支，不推送。',
    look: '运行过程里的「改代码」事件：改了哪个文件、几行，提交到了哪个分支。若看到「被打回」，那是关卡在拦截超限或违规的修改。',
    term: '最小变更 + 隔离分支（AI 的写权限被关进笼子）',
  },
  {
    key: 'VERIFY', short: '验证截图', focus: 'screenshot',
    what: '把出问题的操作重新走一遍：重新编译运行示例程序，用没被改过的校验程序核对结果，通过后生成日志和结果截图。验证不通过会再修一轮，最多 2 轮。',
    look: '下方「验证截图」：修复后实付金额应该等于期望值（比如 120 - 20 = 100），校验行显示通过。',
    term: '回归验证（用同一把尺子重新量一遍，尺子本身不许改）',
  },
  {
    key: 'WAITING_HUMAN', short: '人工确认', focus: 'review',
    what: '流程在这里真实暂停：单子停在「待人工确认」，AI 自己没有任何接口能把它流转成「已修复」。现在轮到你了——看截图，做判断。',
    look: '下方紫色高亮的「人工判断」区块：点「确认修好」或「打回」。这是整个演示里唯一的真人决策点。',
    term: 'Human-in-the-loop / 审批关卡（AI 干活，人掌舵）',
  },
]

const GUIDE_TERMS = [
  { term: '智能体工作流', desc: '步骤顺序写在代码里，AI 只负责每一步内的判断，不能跳步' },
  { term: '乐观锁', desc: '领单先改再核对运行编号，防止多实例抢同一张单' },
  { term: '兜底策略', desc: '提取码过期就重新复现拿新日志；没单可领就拉新单、翻旧单' },
  { term: '证据链', desc: '根因必须附日志/代码原话，程序逐字核对，防模型编造' },
  { term: '最小变更', desc: '只许改业务代码，限 2 文件 30 行，提交到隔离分支' },
  { term: '回归验证', desc: '重走问题操作，用未被修改的校验程序核对并截图' },
  { term: 'Human-in-the-loop', desc: '流程停在人工关卡，人确认后单子才能流转' },
]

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
      graphOpen: false,
      graphSvg: '',
      graphError: '',
      // 演示说明默认收起，保持首屏清爽；第一次来的人有「引导演示」带路
      introOpen: false,
      // 引导演示状态：null 表示不在引导中。事件先缓冲在 buffer 里，点「下一步」才放行到 events
      guide: null,
      GUIDE_TERMS,
      GUIDE_STEPS,
      // 手把手 tips：点过对应按钮就不再提示，localStorage 跨会话记忆
      tipsDone: { entry: false, next: false },
    }
  },
  computed: {
    guidedRunning() {
      return !!this.guide && this.guide.phase === 'walk'
    },
    guideStep() {
      if (!this.guide || this.guide.phase !== 'walk') return null
      const step = GUIDE_STEPS[this.guide.stepIndex]
      if (!step) return null
      // 拿日志步骤：根据缓冲里的事件动态提示是否触发了「提取码过期」兜底
      let dynamic = ''
      if (step.key === 'COLLECT_LOG') {
        const buffered = this.guide.buffer.COLLECT_LOG || []
        dynamic = buffered.some((e) => e.message.includes('过期') || e.message.includes('重新'))
          ? '本次运行触发了提取码过期兜底：程序重新复现了问题并拿到新日志，流程没有中断。'
          : '本次提取码有效，直接下载成功。想看兜底逻辑，可重置数据后演示 BUG-001。'
      }
      return { ...step, dynamic }
    },
    guideStepReady() {
      if (!this.guide || this.guide.phase !== 'walk') return false
      const step = GUIDE_STEPS[this.guide.stepIndex]
      if (!step) return false
      // 人工确认这步：运行已结束、且该阶段事件已到达，才引导面试官去审批
      if (step.key === 'WAITING_HUMAN') return this.guide.runDone && (this.guide.buffer.WAITING_HUMAN || []).length > 0
      return (this.guide.buffer[step.key] || []).length > 0
    },
    guideNextLabel() {
      if (!this.guide) return ''
      if (!this.guideStepReady) return '等待 AI 执行…'
      return this.guide.stepIndex >= GUIDE_STEPS.length - 2 ? '下一步：交给你来确认' : '下一步'
    },
    guideFocus() {
      return this.guideStep ? this.guideStep.focus : ''
    },
    // 入口 tip：没点过引导、也没自由运行过时，指向「引导演示」按钮
    showEntryTip() {
      return !this.tipsDone.entry && !this.running && !this.guide
    },
    // 下一步 tip：引导第一步就绪、还没点过「下一步」时提示
    showNextTip() {
      return this.guidedRunning && !this.tipsDone.next && this.guide.stepIndex === 0 && this.guideStepReady
    },
    // 去审批 tip：第六步就绪、还没点过时提示
    showReviewGoTip() {
      return this.guidedRunning && !this.tipsDone.next
        && this.guideStep && this.guideStep.key === 'WAITING_HUMAN' && this.guideStepReady
    },
    // 审批 tip：引导停在人工确认、审批区可见时，指向「确认修好」
    showReviewTip() {
      return this.guidedRunning && this.guideFocus === 'review' && this.guideStepReady
        && this.selected && this.selected.status === 'WAITING_HUMAN'
    },
  },
  created() {
    // EventSource 与定时器句柄不需要响应式，挂在实例上即可
    this.runSource = null
    this.guideTimer = null
    this.preGuideOpen = null
    try {
      const saved = JSON.parse(localStorage.getItem('autofix-tips-done') || '{}')
      this.tipsDone = { entry: !!saved.entry, next: !!saved.next }
    } catch (e) {
      // localStorage 不可用（隐私模式等）时 tips 按会话内记忆
    }
  },
  beforeUnmount() {
    this.closeRunStream()
    this.stopAutoPlay()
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
    /** 引导期间：非当前步骤的区块降透明度，仍可点击；不在引导中一律不弱化 */
    guideDim(focusKey) {
      return this.guidedRunning && !!this.guideFocus && this.guideFocus !== focusKey
    },
    markTipDone(key) {
      this.tipsDone[key] = true
      try {
        localStorage.setItem('autofix-tips-done', JSON.stringify(this.tipsDone))
      } catch (e) {
        // 忽略存储失败，会话内仍生效
      }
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
      const loggedIn = await this.ensureLoggedIn()
      if (!loggedIn) return
      this.markTipDone('entry')
      this.running = true
      this.events = []
      this.currentStage = null
      // 统一走图版 /run-graph（LangGraph4j 状态图）；SSE 事件格式与 /run 完全一致
      this.openRunStream('/run-graph', {
        onEvent: (event) => this.events.push(event),
        onDone: () => {
          this.running = false
          this.loadTickets()
        },
        onQuota: () => { this.running = false },
        onError: () => {
          this.running = false
          this.loadTickets()
        },
      })
    },
    async ensureLoggedIn() {
      await ensureLoaded()
      if (!auth.user) {
        this.$router.push({ path: '/login', query: { redirect: '/autofix' } })
        return false
      }
      return true
    },
    /**
     * 发起一次运行并接好 SSE。自由运行和引导演示共用：
     * 差别只在 onEvent 是直接上屏，还是先进引导缓冲区。
     */
    openRunStream(endpoint, { onEvent, onDone, onQuota, onError }) {
      this.closeRunStream()
      const source = new EventSource(BASE + endpoint, { withCredentials: true })
      this.runSource = source
      source.addEventListener('fix-event', (message) => {
        const event = JSON.parse(message.data)
        onEvent(event)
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
        const report = JSON.parse(message.data)
        this.events.push({ stage: '完成', message: `本次运行结束：${report.outcome}` })
        source.close()
        this.runSource = null
        loadMe() // 刷新右上角用户菜单里的剩余任务次数
        onDone(report)
      })
      // 今日任务额度用完：服务端进模型前拒绝
      source.addEventListener('quota_exceeded', (message) => {
        const text = message.data || '今日智能体任务额度已用完，明天再来吧'
        this.events.push({ stage: '额度', message: text })
        source.close()
        this.runSource = null
        loadMe()
        onQuota(text)
      })
      source.addEventListener('error', (message) => {
        if (message.data) {
          this.events.push({ stage: '错误', message: message.data })
        }
        source.close()
        this.runSource = null
        onError(message.data || '连接中断')
      })
    },
    closeRunStream() {
      if (this.runSource) {
        this.runSource.close()
        this.runSource = null
      }
    },

    /* ── 引导演示 ── */
    async startGuide() {
      const loggedIn = await this.ensureLoggedIn()
      if (!loggedIn) return
      this.markTipDone('entry')
      this.events = []
      this.currentStage = null
      // 专注模式：收起说明与流程图面板，退出引导时还原
      this.preGuideOpen = { intro: this.introOpen, graph: this.graphOpen }
      this.introOpen = false
      this.graphOpen = false
      this.guide = {
        phase: 'walk',
        stepIndex: 0,
        // 每个阶段一个缓冲桶；done 桶收尾。放行的事件才进 events 上屏
        buffer: { CLAIM: [], COLLECT_LOG: [], ROOT_CAUSE: [], FIX_CODE: [], VERIFY: [], WAITING_HUMAN: [], OTHER: [] },
        runDone: false,
        outcome: '',
        auto: false,
        headline: '跟着每一步看 AI 怎么修 bug',
        doneMessage: '',
        failMessage: '',
      }
      this.openRunStream('/run-graph', {
        onEvent: (event) => {
          const stage = STAGES.find((s) => s.label === event.stage)
          const key = stage && this.guide.buffer[stage.key] ? stage.key : 'OTHER'
          this.guide.buffer[key].push(event)
        },
        onDone: (report) => {
          if (!this.guide) return
          this.guide.runDone = true
          this.guide.outcome = report.outcome
          if (report.outcome !== 'WAITING_HUMAN') {
            this.guide.phase = 'failed'
            this.guide.failMessage = report.outcome === 'NO_TICKET'
              ? '没有可领的单子了（可能都处理过了）。点「重置数据」后再来一遍引导演示。'
              : `本次运行结果：${report.outcome}。可以退出引导后查看运行过程和单子详情，或重置数据重试。`
            this.guideFailed()
          }
        },
        onQuota: (text) => {
          if (!this.guide) return
          this.guide.phase = 'failed'
          this.guide.failMessage = text
          this.guideFailed()
        },
        onError: (text) => {
          if (!this.guide) return
          this.guide.phase = 'failed'
          this.guide.failMessage = '运行中断：' + text + '。可退出引导后重置数据重试。'
          this.guideFailed()
        },
      })
      // 第一步的讲解挂在队列表上，直接滚过去；后续步骤由 guideNext 滚动
      nextTick(() => this.scrollToFocus())
    },
    /** 放行当前阶段：把缓冲的事件上屏，高亮对应区块，然后进入下一步 */
    guideNext() {
      if (!this.guide || this.guide.phase !== 'walk' || !this.guideStepReady) return
      this.markTipDone('next')
      const step = GUIDE_STEPS[this.guide.stepIndex]
      const released = this.guide.buffer[step.key] || []
      this.events.push(...released)
      this.guide.buffer[step.key] = []
      this.currentStage = step.key
      if (step.key === 'COLLECT_LOG' && this.selected) {
        this.loadLog(this.selected.id).catch(() => {})
      }
      if (this.guide.stepIndex >= GUIDE_STEPS.length - 1) {
        // 最后一步是人工确认：不再自动前进，等面试官真实点击审批按钮
        this.stopAutoPlay()
        this.scrollToReview()
        return
      }
      this.guide.stepIndex += 1
      // 讲解已就地挂在目标区块上，只滚到区块本身，不再回顶部
      nextTick(() => this.scrollToFocus())
      if (this.guide.auto) this.scheduleAutoNext()
    },
    /** 自动播放：每步就绪后停 3.5 秒再放行，到人工确认停下 */
    toggleAutoPlay() {
      if (!this.guide || this.guide.phase !== 'walk') return
      this.guide.auto = !this.guide.auto
      if (this.guide.auto) this.scheduleAutoNext()
      else this.stopAutoPlay()
    },
    scheduleAutoNext() {
      this.stopAutoPlay()
      this.guideTimer = setInterval(() => {
        if (!this.guide || this.guide.phase !== 'walk' || !this.guide.auto) {
          this.stopAutoPlay()
          return
        }
        if (this.guideStepReady) this.guideNext()
      }, 3500)
    },
    stopAutoPlay() {
      if (this.guideTimer) {
        clearInterval(this.guideTimer)
        this.guideTimer = null
      }
    },
    /** 人工审批完成后由 review() 调用：展示流转结果与术语小结 */
    finishGuide(approved) {
      if (!this.guide) return
      const rest = Object.values(this.guide.buffer).flat()
      this.events.push(...rest)
      // 审批事件补进运行过程，让「流转单子」这步在事件流里可见
      this.events.push({
        stage: '流转单子',
        message: approved ? '人工确认通过，单子已流转到「已修复」' : '人工打回，单子变为「已打回」，阶段退回「找原因」',
      })
      for (const key of Object.keys(this.guide.buffer)) this.guide.buffer[key] = []
      this.guide.phase = 'done'
      this.guide.headline = '演示完成'
      this.guide.doneMessage = approved
        ? '你确认后，单子才流转到「已修复」——这就是最后一道关卡：AI 做完了所有事，但状态的最终流转权在人手里。下面是这次演示涉及的行业术语，面试聊到可以直接用。'
        : '你打回了这张单子，它变成「已打回」、阶段退回「找原因」——AI 无法反驳也无法自行流转，这正是审批关卡的意义。想再演示一遍可点下方按钮重置数据。'
      this.currentStage = 'ADVANCE'
      // 演示结束：恢复被专注模式收起的面板，术语小结在顶部展示
      this.restorePanels()
      nextTick(() => this.scrollToGuide())
    },
    restorePanels() {
      if (this.preGuideOpen) {
        this.introOpen = this.preGuideOpen.intro
        this.graphOpen = this.preGuideOpen.graph
        this.preGuideOpen = null
      }
    },
    guideFailed() {
      this.stopAutoPlay()
      this.restorePanels()
      nextTick(() => this.scrollToGuide())
    },
    exitGuide() {
      this.stopAutoPlay()
      this.closeRunStream()
      if (this.guide) {
        // 退出时把已缓冲的事件全部上屏，不丢信息
        const rest = Object.values(this.guide.buffer).flat()
        this.events.push(...rest)
      }
      this.guide = null
      this.restorePanels()
      this.loadTickets()
    },
    async restartGuide() {
      this.exitGuide()
      try {
        await request('/reset', { method: 'POST' })
        this.events = []
        this.selected = null
        this.currentStage = null
        await this.loadTickets()
        this.startGuide()
      } catch (error) {
        alert('重置失败：' + error.message)
      }
    },
    scrollToGuide() {
      const el = this.$refs.guidePanel
      if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' })
    },
    scrollToReview() {
      const el = this.$refs.reviewBlock
      if (el) el.scrollIntoView({ behavior: 'smooth', block: 'center' })
    },
    scrollToFocus() {
      const refMap = {
        events: 'eventsPanel', queue: 'queuePanel', log: 'logBlock', rootCause: 'rootCauseBlock',
        screenshot: 'screenshotBlock', review: 'reviewBlock',
      }
      const el = this.$refs[refMap[this.guideFocus]]
      if (el) el.scrollIntoView({ behavior: 'smooth', block: 'center' })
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
        if (this.guide && this.guide.phase === 'walk') this.finishGuide(approved)
      } catch (error) {
        alert('人工确认失败：' + error.message)
      }
    },
    async resetData() {
      if (!confirm('确定要把模拟数据恢复到初始状态吗？')) return
      try {
        await request('/reset', { method: 'POST' })
        if (this.guide) this.guide = null
        this.stopAutoPlay()
        this.closeRunStream()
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
        mermaid.initialize({ startOnLoad: false, theme: 'neutral', securityLevel: 'loose' })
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
  background: var(--glass-bg);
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
  border-color: var(--reflection-border);
  color: var(--reflection-primary);
  background: var(--reflection-tint);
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
  border-color: var(--reflection-border);
  color: var(--reflection-primary);
  background: var(--reflection-tint);
}

.ghost-btn.danger:hover:not(:disabled) {
  border-color: var(--bad-border);
  color: var(--bad);
  background: var(--bad-tint);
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

/* ── 引导演示 ── */
.guide-btn {
  background: transparent;
  border: 1px solid var(--reflection-primary);
  color: var(--reflection-primary);
  box-shadow: none;
}

.guide-btn:hover:not(:disabled) {
  background: var(--reflection-tint);
}

.guide-panel {
  margin-bottom: 1rem;
  border-color: var(--reflection-border);
}

/* walk 阶段顶部窄条：只留进度，讲解下沉到当前区块 */
.guide-strip {
  margin-bottom: 1rem;
}

.guide-progress {
  list-style: none;
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
  margin: 0;
  padding: 0;
}

.guide-progress li {
  padding: 0.2rem 0.65rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  color: var(--text-muted);
  font-size: 0.72rem;
}

.guide-progress li.done {
  color: var(--reflection-primary);
  border-color: var(--reflection-border);
}

.guide-progress li.active {
  color: #fff;
  background: var(--reflection-primary);
  border-color: transparent;
}

.guide-card {
  background: var(--code-bg);
  border: 1px solid var(--border-subtle);
  border-radius: 12px;
  padding: 0.9rem 1rem;
}

.guide-what {
  margin: 0 0 0.5rem;
  color: var(--text-primary);
}

.guide-actions {
  display: flex;
  gap: 0.6rem;
  margin-top: 0.8rem;
}

.guide-terms {
  list-style: none;
  margin: 0.6rem 0 0;
  padding: 0;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0.4rem 1rem;
}

.guide-terms li {
  font-size: 0.8rem;
  padding: 0.3rem 0;
  border-bottom: 1px dashed var(--border-subtle);
}

.guide-terms li strong {
  color: var(--reflection-primary);
  margin-right: 0.5rem;
}

.guide-terms li span {
  color: var(--text-secondary);
}

/* 引导当前步骤指向的区块：边框提示「看这里」 */
.guide-highlight {
  border-color: var(--reflection-primary) !important;
  box-shadow: 0 0 0 3px var(--reflection-tint);
  border-radius: 12px;
}

/* 非当前步骤的区块：降透明度但不禁用，仍可点击 */
.guide-dim {
  opacity: 0.45;
  transition: opacity 0.3s ease;
}

.guide-dim:hover {
  opacity: 0.85;
}

/* 就地讲解条：插在当前区块顶部，解释跟着视线走 */
.guide-spot {
  background: var(--reflection-tint);
  border: 1px solid var(--reflection-border);
  border-radius: 10px;
  padding: 0.6rem 0.85rem;
  margin-bottom: 0.75rem;
}

.guide-spot-title {
  margin: 0 0 0.3rem;
  font-size: 0.82rem;
  color: var(--text-primary);
}

.guide-spot-look, .guide-spot-term, .guide-spot-dynamic {
  margin: 0.15rem 0;
  font-size: 0.78rem;
  color: var(--text-secondary);
}

.guide-spot-term {
  color: var(--reflection-primary);
}

.guide-spot-dynamic {
  color: var(--warn);
}

/* ── 手把手 tips 气泡 ── */
.tip-anchor {
  position: relative;
  display: inline-flex;
}

.tip-bubble {
  position: absolute;
  left: 50%;
  transform: translateX(-50%);
  z-index: 30;
  width: max-content;
  max-width: 240px;
  padding: 0.45rem 0.7rem;
  border-radius: 10px;
  background: var(--reflection-primary);
  color: #fff;
  font-size: 0.72rem;
  line-height: 1.5;
  box-shadow: var(--shadow-md);
  pointer-events: none;
  animation: tip-float 1.6s ease-in-out infinite;
}

/* 按钮下方的气泡（入口按钮在顶栏，气泡往下挂） */
.tip-down {
  top: calc(100% + 10px);
}

.tip-down::before {
  content: '';
  position: absolute;
  bottom: 100%;
  left: 50%;
  transform: translateX(-50%);
  border: 6px solid transparent;
  border-bottom-color: var(--reflection-primary);
}

/* 按钮上方的气泡（底栏/审批区，气泡往上冒） */
.tip-up {
  bottom: calc(100% + 10px);
}

.tip-up::before {
  content: '';
  position: absolute;
  top: 100%;
  left: 50%;
  transform: translateX(-50%);
  border: 6px solid transparent;
  border-top-color: var(--reflection-primary);
}

@keyframes tip-float {
  0%, 100% { transform: translateX(-50%) translateY(0); }
  50% { transform: translateX(-50%) translateY(-3px); }
}

/* 靠右缘的按钮（底栏下一步/去确认）：气泡右对齐向左展开，避免超出视口；箭头仍指按钮中心 */
.tip-right {
  left: auto;
  right: -4px;
  transform: none;
  animation: tip-float-right 1.6s ease-in-out infinite;
}

.tip-right::before {
  left: auto;
  right: 28px;
  transform: none;
}

@keyframes tip-float-right {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-3px); }
}

/* 靠左缘的按钮（审批区确认修好）：气泡左对齐向右展开；箭头仍指按钮中心 */
.tip-left {
  left: -4px;
  transform: none;
  animation: tip-float-right 1.6s ease-in-out infinite;
}

.tip-left::before {
  left: 28px;
  transform: none;
}

.tip-pulse {
  animation: tip-glow 1.6s ease-in-out infinite;
}

@keyframes tip-glow {
  0%, 100% { box-shadow: 0 0 0 0 var(--reflection-tint); }
  50% { box-shadow: 0 0 0 6px var(--reflection-tint); }
}

/* 底部悬浮操作条：固定在滚动容器底部，滚到哪都能操作 */
.guide-dock {
  position: sticky;
  bottom: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 0.6rem;
  padding: 0.7rem 1.25rem;
  background: var(--glass-bg);
  backdrop-filter: blur(20px);
  border-top: 1px solid var(--reflection-border);
  box-shadow: var(--shadow-lg);
}

.dock-step {
  font-family: var(--font-display);
  font-size: 0.78rem;
  font-weight: 700;
  letter-spacing: 0.06em;
  color: var(--reflection-primary);
  white-space: nowrap;
}

.dock-waiting {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  font-size: 0.75rem;
  color: var(--text-muted);
  white-space: nowrap;
}

.dock-spacer {
  flex: 1;
}

@media (max-width: 900px) {
  .guide-dock {
    flex-wrap: wrap;
  }

  .dock-spacer {
    display: none;
  }
}

@media (max-width: 900px) {
  .guide-terms {
    grid-template-columns: 1fr;
  }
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
  background: var(--bg-surface);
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
  background: var(--reflection-primary);
  box-shadow: var(--shadow-sm);
  transition: all 0.25s ease;
}

.run-btn:hover:not(:disabled) {
  background: var(--reflection-secondary);
  box-shadow: var(--shadow-md);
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
  background: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: 16px;
  padding: 1.25rem;
  box-shadow: var(--shadow-sm);
  transition: border-color 0.3s ease, box-shadow 0.3s ease;
}

.panel:hover {
  border-color: var(--reflection-border);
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
  color: var(--reflection-primary);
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
  color: var(--reflection-primary);
  border-color: var(--reflection-border);
  background: var(--reflection-tint);
}

.stages li.active {
  color: #fff;
  background: var(--reflection-primary);
  border-color: transparent;
  box-shadow: var(--shadow-sm);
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
  background: var(--code-bg);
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
  background: var(--reflection-tint);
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

.badge.pending { background: var(--manus-tint); color: var(--manus-primary); border-color: var(--manus-border); }
.badge.progress { background: var(--warn-tint); color: var(--warn); border-color: var(--warn-border); }
.badge.waiting { background: var(--reflection-tint); color: var(--reflection-primary); border-color: var(--reflection-border); }
.badge.fixed { background: var(--ok-tint); color: var(--ok); border-color: var(--ok-border); }
.badge.failed, .badge.rejected { background: var(--bad-tint); color: var(--bad); border-color: var(--bad-border); }
.badge.skipped { background: var(--code-bg); color: var(--text-muted); border-color: var(--border-subtle); }
.badge.log { background: var(--warn-tint); color: var(--warn); border-color: var(--warn-border); }
.badge.code { background: var(--reflection-tint); color: var(--reflection-primary); border-color: var(--reflection-border); }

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

.block-head h3,
.block-head h4 {
  margin-bottom: 0;
}

.queue-actions {
  display: flex;
  align-items: center;
  gap: 0.4rem;
}

.code {
  background: var(--code-bg);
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
  border: 1px solid var(--reflection-border);
  border-radius: 12px;
  padding: 0.9rem 1rem;
  background: var(--reflection-tint);
}

.hint {
  margin: 0 0 0.6rem;
  font-size: 0.8rem;
  color: var(--reflection-primary);
}

.review input {
  width: 100%;
  box-sizing: border-box;
  padding: 0.5rem 0.7rem;
  border: 1px solid var(--border-subtle);
  border-radius: 10px;
  background: var(--bg-surface);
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
  color: var(--reflection-primary);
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