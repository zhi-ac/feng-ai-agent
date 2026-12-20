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
        <UserBar />
        <button class="topics-btn" @click="openSettings">主题设置</button>
        <button v-if="tab !== 'archive'" class="regen-btn" :disabled="loading" @click="regenerate">
          {{ loading ? '生成中…' : '重新生成' }}
        </button>
      </div>
    </header>

    <nav class="tabs">
      <div class="tabs-inner">
        <button v-for="t in TABS" :key="t.key" class="tab" :class="{ active: tab === t.key }"
                @click="switchTab(t.key)">{{ t.label }}</button>
      </div>
    </nav>

    <!-- ── 今日 ── -->
    <main v-if="tab === 'today'" class="trend-body">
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

        <!-- 今天的简报还没生成（游客浏览不触发生成，登录后可生成） -->
        <div v-else-if="!digest" class="state">
          <p class="state-title">今天的简报还没有生成</p>
          <p class="state-sub" v-if="!auth.user">
            浏览已生成的简报不需要登录；生成今天的简报会调用大模型，请先
            <a class="inline-link" href="/login?redirect=/tech-trend">登录</a>。
          </p>
          <p class="state-sub" v-else>点右上角的「重新生成」即可生成今天的简报（消耗 1 次任务额度）。</p>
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

    <!-- ── 本周综述 ── -->
    <main v-else-if="tab === 'weekly'" class="trend-body">
      <div v-if="loading" class="state">
        <span class="spinner"></span>
        <p class="state-title">正在归纳本周的技术动向…</p>
        <p class="state-sub">要把最近几天的日报再聚合一次，约需半分钟，请不要关闭页面。</p>
      </div>

      <template v-else>
        <div v-if="error" class="state error">
          <p class="state-title">生成失败</p>
          <p class="state-detail">{{ error }}</p>
          <p class="state-sub">可以点右上角的「重新生成」再试一次。</p>
        </div>

        <div v-else-if="weekly === null && !error" class="state">
          <p class="state-title">本周综述还没有生成</p>
          <p class="state-sub" v-if="!auth.user">
            浏览已生成的综述不需要登录；生成综述会调用大模型，请先
            <a class="inline-link" href="/login?redirect=/tech-trend">登录</a>。
          </p>
          <p class="state-sub" v-else>
            周报是把已有的每日简报再聚合一次，至少要积累 {{ MIN_WEEKLY_DAYS }} 天的日报。
            日报够数后点右上角「重新生成」即可归纳（消耗 1 次任务额度）。
          </p>
        </div>

        <template v-else-if="weekly">
          <p v-if="weeklyTopicsChanged" class="warn">
            主题已更改。当前综述是按旧主题归纳的，点右上角的「重新生成」后生效。
          </p>
          <p class="meta">
            {{ weekly.week }} · 生成于 {{ formatTime(weekly.generatedAt) }} ·
            依据 {{ weekly.dates.length }} 天日报（{{ weekly.dates.map(formatDate).join('、') }}） ·
            共 {{ weekly.items.length }} 条
          </p>
          <div v-if="weekly.items.length === 0" class="state">
            <p class="state-title">这几天没有可归纳的动态</p>
          </div>
          <ol v-else class="trend-list">
            <li v-for="(item, index) in weekly.items" :key="index" class="trend-item">
              <div class="tags">
                <span v-for="tag in item.tags" :key="tag" class="tag"
                      :class="{ 'history-tag': isHistoricalTag(tag) }"
                      :title="isHistoricalTag(tag) ? '收录这条日报时关注的主题，现已不在关注列表中' : ''">{{ tag }}</span>
                <span v-for="d in item.dates" :key="d" class="tag date-tag">{{ formatDate(d) }}</span>
              </div>
              <p class="point">{{ item.point }}</p>
              <ul class="stories">
                <li v-for="story in item.stories" :key="story.url + story.publishedAt" class="story">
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

    <!-- ── 归档 ── -->
    <main v-else class="trend-body">
      <div v-if="loading" class="state">
        <span class="spinner"></span>
        <p class="state-title">正在读取归档…</p>
      </div>

      <template v-else>
        <div v-if="error" class="state error">
          <p class="state-title">读取失败</p>
          <p class="state-detail">{{ error }}</p>
        </div>

        <div v-else-if="archiveDates.length === 0" class="state">
          <p class="state-title">还没有归档</p>
          <p class="state-sub">打开「今日」页面生成一次简报后，这里就会留下记录。</p>
        </div>

        <template v-else>
          <p class="meta">共 {{ archiveDates.length }} 天的简报。点一天查看当天内容。</p>
          <div class="date-row">
            <button v-for="d in archiveDates" :key="d" class="date-chip"
                    :class="{ active: d === selectedDate }" @click="openArchiveDay(d)">{{ formatDate(d) }}</button>
          </div>

          <template v-if="archiveDigest">
            <p class="meta archive-meta">
              {{ archiveDigest.date }} · 生成于 {{ formatTime(archiveDigest.generatedAt) }} ·
              共 {{ archiveDigest.items.length }} 条
              <template v-if="archiveDigest.topics && archiveDigest.topics.length">
                · 主题：{{ archiveDigest.topics.join('、') }}
              </template>
            </p>
            <div v-if="archiveDigest.items.length === 0" class="state">
              <p class="state-title">这一天没有符合主题的动态</p>
            </div>
            <ol v-else class="trend-list">
              <li v-for="(item, index) in archiveDigest.items" :key="index" class="trend-item">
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
          <p v-else class="state-sub archive-hint">选择上面的一天查看简报。</p>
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
import { auth, loadMe } from '../utils/auth'
import UserBar from '../components/UserBar.vue'

// 生成是一次同步请求（日报约 30～40 秒，周报聚合约 15 秒），所以这些请求单独放宽到 180 秒
const TIMEOUT = 180000

// 和后端 WeeklyService.MIN_DAYS 保持一致，只用于文案
const MIN_WEEKLY_DAYS = 3

const TABS = [
  { key: 'today', label: '今日' },
  { key: 'weekly', label: '本周综述' },
  { key: 'archive', label: '归档' }
]

const tab = ref('today')
const digest = ref(null)
const loading = ref(false)
const error = ref('')

// 周报：undefined 表示还没加载过，null 表示后端说"日报还不够"（204）
const weekly = ref(undefined)

// 归档
const archiveDates = ref([])
const archiveDigest = ref(null)
const selectedDate = ref('')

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
// 简报的主题快照和当前配置不一致：提示由人点"重新生成"。归档看的是历史内容，不提示
const topicsChanged = computed(() => {
  if (tab.value !== 'today') return false
  if (!digest.value || topics.value.length === 0) return false
  const a = digestTopics.value
  const b = topics.value.map(t => t.name)
  return a.length !== b.length || a.some((name, i) => name !== b[i])
})

// 周报同理：快照里有 topics 字段才比对（旧缓存文件没有这个字段，读出来是 null，跳过）
const weeklyTopicsChanged = computed(() => {
  if (tab.value !== 'weekly') return false
  if (!weekly.value || !weekly.value.topics || topics.value.length === 0) return false
  const a = weekly.value.topics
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

/** 切 Tab：数据还没取到时才加载。周报在"日报还不够"（null）时每次切入都重试——
    攒够日报后不用刷新页面就能看到综述；后端有缓存时这个请求是秒回的，不花钱 */
function switchTab(key) {
  if (tab.value === key || loading.value) return
  tab.value = key
  error.value = ''
  if (key === 'weekly' && !weekly.value) loadWeekly(false)
  if (key === 'archive' && archiveDates.value.length === 0) loadArchive()
}

/** 「重新生成」按钮：按当前 Tab 走对应的重新生成 */
function regenerate() {
  if (tab.value === 'weekly') return loadWeekly(true)
  return load(true)
}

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
    // 主题变了，已缓存的周报口径就旧了，下次进入重新取
    weekly.value = undefined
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
    // 204：今天还没生成且当前是游客（浏览不触发生成），显示登录引导
    digest.value = response.status === 204 || !response.data ? null : response.data
    if (regenerate) {
      refreshArchiveDates()
      loadMe() // 刷新剩余任务次数
    }
  } catch (e) {
    error.value = describeError(e)
    // 首次加载就失败时没有可显示的内容
    if (!regenerate) digest.value = null
  } finally {
    loading.value = false
  }
}

async function loadWeekly(regenerate) {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const response = regenerate
      ? await request.post('/ai/tech-trend/weekly/regenerate', null, { timeout: TIMEOUT })
      : await request.get('/ai/tech-trend/weekly', { timeout: TIMEOUT })
    // 204 表示日报还不够或游客未生成，axios 的 data 是空字符串
    weekly.value = response.status === 204 || !response.data ? null : response.data
    if (regenerate) {
      loadMe()
      // 登录用户点了重新生成还是 204：日报天数不够，给出明确原因而不是"未生成"
      if (response.status === 204) {
        error.value = `日报还不够 ${MIN_WEEKLY_DAYS} 天，暂时归纳不出本周综述。先在「今日」页面积累几天日报再来。`
      }
    }
  } catch (e) {
    error.value = describeError(e)
    if (!regenerate) weekly.value = null
  } finally {
    loading.value = false
  }
}

async function loadArchive() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const response = await request.get('/ai/tech-trend/archive')
    archiveDates.value = response.data || []
  } catch (e) {
    error.value = describeError(e)
  } finally {
    loading.value = false
  }
}

/** 重新生成日报后，归档日期列表也要跟着更新；失败就静默，不打断当前页面 */
async function refreshArchiveDates() {
  if (archiveDates.value.length === 0) return
  try {
    const response = await request.get('/ai/tech-trend/archive')
    archiveDates.value = response.data || []
  } catch (e) {
    console.warn('刷新归档日期失败', e)
  }
}

async function openArchiveDay(date) {
  if (selectedDate.value === date) return
  selectedDate.value = date
  archiveDigest.value = null
  error.value = ''
  try {
    const response = await request.get(`/ai/tech-trend/archive/${date}`)
    // 请求发出后又点了别的天：只认最后一次点击的结果
    if (selectedDate.value === date) archiveDigest.value = response.data
  } catch (e) {
    if (selectedDate.value === date) error.value = describeError(e)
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

// 归档和周报的日期只有 2026-12-10 这一段，截掉年份
function formatDate(date) {
  return date ? date.slice(5) : ''
}

/**
 * 是否是"历史主题"标签：不在当前关注主题里的那些。
 * 周报聚合的是历史日报，12-13 主题收窄之前生成的条目带着「前端」「Java 后端」这类旧标签。
 * 按用户决定（2026-12-15）保留这些条目并标注为历史主题，所以这里只影响展示样式，不做过滤。
 * 主题配置还没加载出来时一律返回 false，避免整页标签瞬间变灰。
 */
function isHistoricalTag(tag) {
  if (topics.value.length === 0) return false
  return !topics.value.some(t => t.name === tag)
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

/* ── Tabs ── */
/* header 高 60px + 1px 下边框，Tab 条贴在它下面一起吸顶。
   外层全宽铺背景，内层居中限宽，避免吸顶时两侧透出滚动内容 */
.tabs {
  position: sticky;
  top: 61px;
  z-index: 9;
  background: rgba(5, 5, 16, 0.8);
  backdrop-filter: blur(20px);
  border-bottom: 1px solid var(--border-subtle);
}

.tabs-inner {
  display: flex;
  gap: 0.35rem;
  max-width: 860px;
  margin: 0 auto;
  padding: 0.55rem 1.25rem;
}

.tab {
  padding: 0.4rem 0.85rem;
  border-radius: 999px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-muted);
  font-family: var(--font-display);
  font-size: 0.72rem;
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: all 0.2s ease;
}

.tab:hover {
  color: var(--text-secondary);
}

.tab.active {
  border-color: rgba(0, 229, 255, 0.25);
  background: rgba(0, 229, 255, 0.08);
  color: var(--manus-primary);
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

.inline-link {
  color: var(--manus-primary);
  text-decoration: none;
}

.inline-link:hover {
  text-decoration: underline;
}

.meta.archive-meta {
  margin-top: 1.1rem;
}

.archive-hint {
  display: block;
  margin-top: 1.5rem;
  text-align: center;
}

/* ── 归档日期选择 ── */
.date-row {
  display: flex;
  flex-wrap: wrap;
  gap: 0.45rem;
}

.date-chip {
  padding: 0.32rem 0.7rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.76rem;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: all 0.2s ease;
}

.date-chip:hover {
  border-color: var(--manus-primary);
  color: var(--manus-primary);
}

.date-chip.active {
  border-color: rgba(0, 229, 255, 0.35);
  background: rgba(0, 229, 255, 0.1);
  color: var(--manus-primary);
}

/* 周报条目上的日期角标：和主题标签区分开 */
.tag.date-tag {
  color: var(--text-muted);
  background: rgba(255, 255, 255, 0.04);
  border-color: var(--border-subtle);
  font-variant-numeric: tabular-nums;
}

/* 历史主题标签：这条日报是在主题收窄之前收录的，标签已不在当前关注列表里。
   用灰色虚线区别于当前主题的青色实心，悬停有说明文字 */
.tag.history-tag {
  color: var(--text-muted);
  background: transparent;
  border-style: dashed;
  border-color: var(--border-subtle);
  cursor: help;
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
