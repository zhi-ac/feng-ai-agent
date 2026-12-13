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
      <button class="regen-btn" :disabled="loading" @click="load(true)">
        {{ loading ? '生成中…' : '重新生成' }}
      </button>
    </header>

    <main class="trend-body">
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
          <p class="state-sub">可以点右上角的「重新生成」再试一次。</p>
        </div>

        <!-- 正常 -->
        <template v-if="digest && digest.items.length > 0">
          <p class="meta">
            生成于 {{ formatTime(digest.generatedAt) }} ·
            覆盖 {{ formatTime(digest.windowStart) }} 至 {{ formatTime(digest.generatedAt) }} ·
            共 {{ digest.items.length }} 条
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

onMounted(() => load(false))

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
</style>
