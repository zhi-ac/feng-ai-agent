<template>
  <div class="trend-page manus-theme">
    <div class="chat-bg">
      <div class="bg-orb orb-1"></div>
      <div class="bg-orb orb-2"></div>
    </div>

    <header class="trend-header">
      <button class="back-btn" @click="$router.push('/')">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18">
          <path d="M19 12H5M12 19l-7-7 7-7"/>
        </svg>
      </button>
      <div class="header-center">
        <span class="header-dot"></span>
        <h2>技术动向</h2>
      </div>
      <div class="header-actions">
        <button class="topics-btn" @click="openSettings">主题设置</button>
        <button class="regen-btn" :disabled="loading" @click="load(true)">
          {{ loading ? '生成中…' : '重新生成' }}
        </button>
      </div>
    </header>

    <main class="trend-body">
      <!-- 主题已改但简报还是旧口径：提示由人决定是否重新生成 -->
      <p v-if="topicsChanged && !loading" class="warn">
        主题已更改。当前简报是按旧主题生成的，点右上角的「重新生成」后生效。
      </p>

      <!-- 生成中 -->
      <div v-if="loading" class="state">
        <span class="spinner"></span>
        <p class="state-title">正在生成今天的技术动向…</p>
        <p class="state-sub">首次打开需要约 1 分钟，请不要关闭页面。</p>
      </div>

      <template v-else>
        <!-- 失败 -->
        <div v-if="error" class="state error">
          <p class="state-title">生成失败</p>
          <p class="state-detail">{{ error }}</p>
          <p class="state-sub">可以点右上角的「重新生成」再试一次。</p>
        </div>

        <!-- 空简报 -->
        <div v-else-if="digest && digest.items.length === 0" class="state">
          <p class="state-title">过去 24 小时没有符合主题的动态</p>
          <p class="state-sub">主题：{{ digestTopics.join('、') }}。可以在「主题设置」里调整，或点「重新生成」再试一次。</p>
        </div>

        <!-- 正常 -->
        <template v-if="digest && digest.items.length > 0">
          <p class="meta">
            生成于 {{ formatTime(digest.generatedAt) }} ·
            覆盖 {{ formatTime(digest.windowStart) }} 至 {{ formatTime(digest.generatedAt) }} ·
            共 {{ digest.items.length }} 条 ·
            主题：{{ digestTopics.join('、') }}
          </p>
          <p v-if="failedSources.length" class="warn">
            以下信息源本次抓取失败，内容缺失：{{ failedSources.join('、') }}。可点「重新生成」重试。
          </p>
          <ol class="trend-list">
            <li v-for="(item, index) in digest.items" :key="index" class="trend-item">
              <div class="tags">
                <span v-for="tag in item.tags" :key="tag" class="tag">{{ tag }}</span>
              </div>
              <p class="point">{{ item.point }}</p>
              <ul class="stories">
                <li v-for="story in item.stories" :key="story.url" class="story">
                  <span class="source">{{ story.source }}</span>
                  <span class="time">{{ formatTime(story.publishedAt) }}</span>
                  <a class="link" :href="story.url" target="_blank" rel="noopener noreferrer">{{ story.title }}</a>
                </li>
              </ul>
            </li>
          </ol>
        </template>
      </template>
    </main>

    <!-- 主题设置弹窗 -->
    <div v-if="settingsOpen" class="modal-mask" @click.self="closeSettings">
      <div class="modal">
        <h3 class="modal-title">关注的主题</h3>
        <p class="modal-hint">简报只收录属于这些主题的动态，个数不限。点主题名可以补一句归属说明（告诉模型什么内容算这个主题）。</p>

        <div class="chip-row">
          <span v-for="(topic, i) in draftTopics" :key="topic.name" class="chip"
                :class="{ active: guidanceOpen === i }">
            <button class="chip-name" @click="guidanceOpen = guidanceOpen === i ? -1 : i">{{ topic.name }}</button>
            <button class="chip-x" :aria-label="'移除 ' + topic.name" @click="removeTopic(i)">×</button>
          </span>
        </div>
        <textarea v-if="guidanceOpen >= 0 && draftTopics[guidanceOpen]" v-model="draftTopics[guidanceOpen].guidance"
                  class="guidance-input" rows="2" maxlength="100"
                  placeholder="归属说明（可选，最多 100 字）：例如 开源软件的版本发布、安全更新、重要讨论都算"></textarea>

        <p class="modal-sec">添加自定义主题</p>
        <div class="add-row">
          <input v-model="newName" class="name-input" maxlength="20"
                 placeholder="2～20 个字，回车或点添加" @keydown.enter="addTopic(newName)">
          <button class="add-btn" @click="addTopic(newName)">添加</button>
        </div>
        <p v-if="settingsError" class="modal-error">{{ settingsError }}</p>

        <p class="modal-sec">推荐主题（点一下加入）</p>
        <div class="chip-row">
          <button v-for="preset in availablePresets" :key="preset.name" class="chip preset"
                  @click="addTopic(preset.name, preset.guidance)">{{ preset.name }}</button>
          <span v-if="availablePresets.length === 0" class="modal-hint">推荐主题都已加入</span>
        </div>

        <p class="modal-hint bottom">主题只决定筛选口径，不改变信息源。源里很少出现的主题可能经常是空简报。</p>
        <div class="modal-actions">
          <button class="cancel-btn" @click="closeSettings">取消</button>
          <button class="save-btn" :disabled="saving" @click="saveTopics">{{ saving ? '保存中…' : '保存' }}</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import request from '../utils/request'

// 生成是一次同步请求，约 30～40 秒，所以这两个请求单独放宽到 180 秒
const TIMEOUT = 180000

const digest = ref(null)
const loading = ref(false)
const error = ref('')

// 旧文件没有 failedSources 字段，读出来是 undefined，统一成空数组
const failedSources = computed(() => (digest.value && digest.value.failedSources) || [])

// ── 主题配置 ──
// 后端是唯一事实来源（data/tech-trend/topics.json），前端不用本地存储
// 首次使用时后端会把初始两个主题写进文件；这里只是旧简报文件没有 topics 字段时的展示兜底
const INITIAL_TOPIC_NAMES = ['AI/大模型/Agent', '开源项目']
const topics = ref([])
const presets = ref([])
// 旧简报文件没有 topics 字段：它是按当时的约定主题生成的，用初始名兜底展示
const digestTopics = computed(() => (digest.value && digest.value.topics) || INITIAL_TOPIC_NAMES)
// 简报的主题快照和当前配置不一致：提示由人点"重新生成"
const topicsChanged = computed(() => {
  if (!digest.value || topics.value.length === 0) return false
  const a = digestTopics.value
  const b = topics.value.map(t => t.name)
  return a.length !== b.length || a.some((name, i) => name !== b[i])
})

const settingsOpen = ref(false)
const draftTopics = ref([])
const guidanceOpen = ref(-1)
const newName = ref('')
const settingsError = ref('')
const saving = ref(false)

const availablePresets = computed(() =>
  presets.value.filter(p => !draftTopics.value.some(t => t.name === p.name)))

onMounted(() => {
  load(false)
  loadTopics()
})

async function loadTopics() {
  try {
    const response = await request.get('/ai/tech-trend/topics')
    topics.value = response.data.topics || []
    presets.value = response.data.presets || []
  } catch (e) {
    // 主题读不出来时设置入口仍可打开，打开时会再试一次
    console.warn('读取主题配置失败', e)
  }
}

async function openSettings() {
  settingsError.value = ''
  newName.value = ''
  guidanceOpen.value = -1
  if (topics.value.length === 0) await loadTopics()
  // 深拷贝成草稿，取消时不影响已生效的配置
  draftTopics.value = topics.value.map(t => ({ name: t.name, guidance: t.guidance || '' }))
  settingsOpen.value = true
}

function closeSettings() {
  settingsOpen.value = false
}

function removeTopic(i) {
  draftTopics.value.splice(i, 1)
  guidanceOpen.value = -1
}

function addTopic(name, guidance) {
  const trimmed = (name || '').trim()
  if (trimmed.length < 2 || trimmed.length > 20) {
    settingsError.value = '主题名需要 2～20 个字'
    return
  }
  if (draftTopics.value.some(t => t.name === trimmed)) {
    settingsError.value = '这个主题已经存在'
    return
  }
  settingsError.value = ''
  draftTopics.value.push({ name: trimmed, guidance: guidance || '' })
  newName.value = ''
}

async function saveTopics() {
  if (saving.value) return
  if (draftTopics.value.length === 0) {
    settingsError.value = '至少要保留一个主题'
    return
  }
  saving.value = true
  settingsError.value = ''
  try {
    const response = await request.put('/ai/tech-trend/topics', draftTopics.value)
    topics.value = response.data
    settingsOpen.value = false
  } catch (e) {
    // 后端拒绝时不关窗，草稿保留，原因显示在弹窗里
    settingsError.value = describeError(e)
  } finally {
    saving.value = false
  }
}

async function load(regenerate) {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const response = regenerate
      ? await request.post('/ai/tech-trend/today/regenerate', null, { timeout: TIMEOUT })
      : await request.get('/ai/tech-trend/today', { timeout: TIMEOUT })
    digest.value = response.data
  } catch (e) {
    error.value = describeError(e)
    // 首次加载就失败时没有可显示的内容
    if (!regenerate) digest.value = null
  } finally {
    loading.value = false
  }
}

function describeError(e) {
  if (e.code === 'ECONNABORTED') return '等待 180 秒后端仍没有返回。'
  if (!e.response) return '无法连接后端，请确认后端已经启动。'
  const data = e.response.data
  return (data && data.message) || e.response.statusText || `请求失败（状态码 ${e.response.status}）`
}

// 后端返回的时间固定是 2026-12-10T13:17:01+08:00 这种格式，直接截取，不受浏览器时区影响
function formatTime(iso) {
  return iso ? `${iso.slice(5, 10)} ${iso.slice(11, 16)}` : ''
}
</script>

<style scoped>
.trend-page {
  position: relative;
  height: 100vh;
  overflow-y: auto;
  background: var(--bg-deep);
}

/* ── Background ── */
.chat-bg {
  position: fixed;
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
.trend-header {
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
}

.trend-header h2 {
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

.topics-btn {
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

.topics-btn:hover {
  border-color: var(--manus-primary);
  color: var(--manus-primary);
}

.regen-btn {
  height: 36px;
  padding: 0 0.9rem;
  border-radius: 10px;
  border: 1px solid rgba(0, 229, 255, 0.2);
  background: rgba(0, 229, 255, 0.06);
  color: var(--manus-primary);
  font-family: var(--font-display);
  font-size: 0.7rem;
  letter-spacing: 0.08em;
  cursor: pointer;
  transition: all 0.25s ease;
}

.regen-btn:hover:not(:disabled) {
  border-color: var(--manus-primary);
  box-shadow: 0 0 16px var(--manus-glow-soft);
}

.regen-btn:disabled {
  opacity: 0.3;
  cursor: not-allowed;
}

/* ── Body ── */
.trend-body {
  position: relative;
  z-index: 1;
  max-width: 860px;
  margin: 0 auto;
  padding: 1.75rem 1.25rem 3rem;
}

.meta {
  font-size: 0.78rem;
  color: var(--text-muted);
  margin-bottom: 1.25rem;
}

.warn {
  font-size: 0.78rem;
  line-height: 1.7;
  color: #ffb86b;
  background: rgba(255, 184, 107, 0.08);
  border: 1px solid rgba(255, 184, 107, 0.25);
  border-radius: 10px;
  padding: 0.55rem 0.8rem;
  margin-bottom: 1.25rem;
}

.trend-list {
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 0.9rem;
}

.trend-item {
  padding: 1rem 1.1rem;
  background: var(--bg-card);
  backdrop-filter: blur(12px);
  border: 1px solid var(--border-subtle);
  border-radius: 14px;
  animation: itemIn 0.4s var(--ease-out-expo) both;
}

@keyframes itemIn {
  from { opacity: 0; transform: translateY(12px); }
  to { opacity: 1; transform: translateY(0); }
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
  margin-bottom: 0.55rem;
}

.tag {
  font-family: var(--font-display);
  font-size: 0.6rem;
  letter-spacing: 0.1em;
  padding: 0.2rem 0.5rem;
  border-radius: 6px;
  color: var(--manus-primary);
  background: rgba(0, 229, 255, 0.08);
  border: 1px solid rgba(0, 229, 255, 0.15);
}

.point {
  font-size: 0.95rem;
  line-height: 1.7;
  color: var(--text-primary);
  margin-bottom: 0.6rem;
}

.stories {
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 0.3rem;
}

.story {
  display: flex;
  align-items: baseline;
  gap: 0.6rem;
  font-size: 0.8rem;
}

.source,
.time {
  flex-shrink: 0;
  color: var(--text-muted);
}

.time {
  font-variant-numeric: tabular-nums;
}

.link {
  color: var(--text-primary);
  text-decoration: none;
  word-break: break-all;
  transition: color 0.2s ease;
}

.link:hover {
  color: var(--manus-primary);
  text-decoration: underline;
}

/* ── States ── */
.state {
  padding: 3.5rem 1rem;
  text-align: center;
  color: var(--text-secondary);
}

.spinner {
  display: inline-block;
  width: 34px;
  height: 34px;
  border: 2px solid rgba(0, 229, 255, 0.15);
  border-top-color: var(--manus-primary);
  border-radius: 50%;
  animation: spin 0.9s linear infinite;
  margin-bottom: 1rem;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.state-title {
  font-size: 1rem;
  color: var(--text-primary);
  margin-bottom: 0.5rem;
}

.state-detail {
  font-size: 0.85rem;
  line-height: 1.7;
  color: var(--text-secondary);
  max-width: 620px;
  margin: 0 auto 0.5rem;
  word-break: break-all;
}

.state-sub {
  font-size: 0.8rem;
  color: var(--text-muted);
}

.state.error .state-title {
  color: #ff6b81;
}

/* ── 主题设置弹窗 ── */
.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 1.25rem;
  background: rgba(5, 5, 16, 0.6);
  backdrop-filter: blur(6px);
}

.modal {
  width: 100%;
  max-width: 560px;
  max-height: 85vh;
  overflow-y: auto;
  padding: 1.4rem 1.5rem;
  background: var(--bg-card);
  border: 1px solid var(--border-subtle);
  border-radius: 16px;
}

.modal-title {
  font-family: var(--font-display);
  font-size: 0.95rem;
  color: var(--text-primary);
  margin-bottom: 0.4rem;
}

.modal-hint {
  font-size: 0.78rem;
  line-height: 1.7;
  color: var(--text-muted);
}

.modal-hint.bottom {
  margin-top: 1rem;
}

.modal-sec {
  font-size: 0.8rem;
  color: var(--text-secondary);
  margin: 1rem 0 0.5rem;
}

.chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 0.45rem;
  margin-top: 0.6rem;
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  padding: 0.3rem 0.65rem;
  border-radius: 999px;
  border: 1px solid rgba(0, 229, 255, 0.15);
  background: rgba(0, 229, 255, 0.08);
  color: var(--manus-primary);
  font-size: 0.78rem;
}

.chip.active {
  border-color: var(--manus-primary);
}

.chip-name {
  border: 0;
  background: none;
  color: inherit;
  font-size: inherit;
  cursor: pointer;
  padding: 0;
}

.chip-x {
  border: 0;
  background: none;
  color: var(--text-muted);
  font-size: 0.9rem;
  line-height: 1;
  cursor: pointer;
  padding: 0;
}

.chip-x:hover {
  color: #ff6b81;
}

.chip.preset {
  border-style: dashed;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: all 0.2s ease;
}

.chip.preset:hover {
  border-color: var(--manus-primary);
  color: var(--manus-primary);
}

.guidance-input {
  width: 100%;
  margin-top: 0.6rem;
  padding: 0.55rem 0.7rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-primary);
  font-size: 0.8rem;
  line-height: 1.6;
  resize: vertical;
}

.guidance-input:focus {
  outline: none;
  border-color: var(--manus-primary);
}

.add-row {
  display: flex;
  gap: 0.5rem;
}

.name-input {
  flex: 1;
  min-width: 0;
  height: 36px;
  padding: 0 0.7rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: rgba(255, 255, 255, 0.03);
  color: var(--text-primary);
  font-size: 0.8rem;
}

.name-input:focus {
  outline: none;
  border-color: var(--manus-primary);
}

.add-btn {
  height: 36px;
  padding: 0 0.9rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.78rem;
  cursor: pointer;
}

.add-btn:hover {
  border-color: var(--manus-primary);
  color: var(--manus-primary);
}

.modal-error {
  font-size: 0.78rem;
  color: #ff6b81;
  margin-top: 0.4rem;
}

.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 0.6rem;
  margin-top: 1.1rem;
}

.cancel-btn {
  height: 36px;
  padding: 0 1rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.78rem;
  cursor: pointer;
}

.save-btn {
  height: 36px;
  padding: 0 1.1rem;
  border-radius: 10px;
  border: 1px solid rgba(0, 229, 255, 0.2);
  background: rgba(0, 229, 255, 0.06);
  color: var(--manus-primary);
  font-size: 0.78rem;
  cursor: pointer;
}

.save-btn:hover:not(:disabled) {
  border-color: var(--manus-primary);
}

.save-btn:disabled {
  opacity: 0.3;
  cursor: not-allowed;
}
</style>
