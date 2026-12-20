<template>
  <div class="tokens-page manus-theme">
    <div class="chat-bg">
      <div class="bg-orb orb-1"></div>
      <div class="bg-orb orb-2"></div>
    </div>

    <header class="tokens-header">
      <button class="back-btn" @click="$router.push('/')">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18">
          <path d="M19 12H5M12 19l-7-7 7-7"/>
        </svg>
      </button>
      <div class="header-center">
        <span class="header-dot"></span>
        <h2>MCP 接入</h2>
      </div>
      <div class="header-actions">
        <UserBar />
      </div>
    </header>

    <main class="tokens-body">
      <p class="intro">
        生成接入令牌后，在 Cherry Studio / Cursor / Cline 等 MCP 客户端里配置下方地址并携带令牌，
        即可让外部 AI 调用本项目的技术动向等只读能力。
        <strong>令牌明文只在生成时展示一次</strong>，请立刻复制保存；丢失请吊销后重新生成。
      </p>

      <div class="toolbar">
        <input v-model="newName" class="name-input" maxlength="32" placeholder="备注（可选），如：我的Cursor" />
        <button class="primary-btn" :disabled="creating" @click="createToken">
          {{ creating ? '生成中…' : '生成令牌' }}
        </button>
      </div>
      <p v-if="error" class="error-text">{{ error }}</p>

      <!-- 生成成功：明文 + 配置，仅此一次 -->
      <section v-if="created" class="created-card">
        <p class="created-title">令牌已生成，明文仅本次展示：</p>
        <div class="token-row">
          <code class="token-value">{{ created.token }}</code>
          <button class="copy-btn" @click="copy(created.token)">{{ copied === 'token' ? '已复制' : '复制令牌' }}</button>
        </div>
        <p class="created-sub">客户端配置（mcp.json / Cherry Studio 请求头等价）：</p>
        <pre class="config-block">{{ configText }}</pre>
        <div class="created-actions">
          <button class="copy-btn" @click="copy(configText)">{{ copied === 'config' ? '已复制' : '复制配置' }}</button>
          <button class="ghost-btn" @click="created = null">我已保存，关闭</button>
        </div>
      </section>

      <!-- 令牌列表 -->
      <section class="list-section">
        <h3>我的令牌（{{ tokens.length }}）</h3>
        <div v-if="loading" class="state"><span class="spinner"></span></div>
        <p v-else-if="tokens.length === 0" class="empty">还没有令牌，点上方「生成令牌」创建第一个。</p>
        <ul v-else class="token-list">
          <li v-for="t in tokens" :key="t.id" class="token-item" :class="{ revoked: !t.active }">
            <div class="token-info">
              <span class="token-name">{{ t.name }}</span>
              <code class="token-masked">{{ t.masked }}</code>
              <span class="token-time">{{ formatTime(t.createdAt) }}</span>
              <span class="token-status" :class="{ off: !t.active }">{{ t.active ? '有效' : '已吊销' }}</span>
            </div>
            <button v-if="t.active" class="revoke-btn" @click="confirmRevoke(t)">吊销</button>
          </li>
        </ul>
      </section>

      <!-- 吊销二次确认 -->
      <div v-if="revoking" class="confirm-mask" @click.self="revoking = null">
        <div class="confirm-card">
          <p class="confirm-title">吊销令牌「{{ revoking.name }}」？</p>
          <p class="confirm-sub">使用该令牌的客户端将在 1 分钟内失去访问，且不可恢复。</p>
          <div class="confirm-actions">
            <button class="ghost-btn" @click="revoking = null">取消</button>
            <button class="danger-btn" @click="doRevoke">确认吊销</button>
          </div>
        </div>
      </div>
    </main>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import request from '../utils/request'
import UserBar from '../components/UserBar.vue'

const tokens = ref([])
const loading = ref(true)
const creating = ref(false)
const error = ref('')
const newName = ref('')
const created = ref(null)
const copied = ref('')
const revoking = ref(null)

const configText = computed(() =>
  created.value ? JSON.stringify(created.value.clientConfig, null, 2) : '')

async function load() {
  loading.value = true
  try {
    const res = await request.get('/mcp-token')
    tokens.value = res.data
  } catch (e) {
    error.value = e?.response?.data?.message || '加载令牌列表失败'
  } finally {
    loading.value = false
  }
}

async function createToken() {
  creating.value = true
  error.value = ''
  try {
    const res = await request.post('/mcp-token', { name: newName.value || null })
    created.value = res.data
    newName.value = ''
    await load()
  } catch (e) {
    error.value = e?.response?.data?.message || '生成失败，请稍后重试'
  } finally {
    creating.value = false
  }
}

function confirmRevoke(t) {
  revoking.value = t
}

async function doRevoke() {
  const t = revoking.value
  revoking.value = null
  try {
    await request.delete(`/mcp-token/${t.id}`)
    await load()
  } catch (e) {
    error.value = e?.response?.data?.message || '吊销失败，请稍后重试'
  }
}

async function copy(text) {
  try {
    await navigator.clipboard.writeText(text)
    copied.value = text === configText.value ? 'config' : 'token'
    setTimeout(() => { copied.value = '' }, 2000)
  } catch {
    error.value = '复制失败，请手动选择文本复制'
  }
}

function formatTime(iso) {
  if (!iso) return ''
  const d = new Date(iso)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ` +
    `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

onMounted(load)
</script>

<style scoped>
.tokens-page {
  min-height: 100vh;
  position: relative;
}

.tokens-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.9rem 1.4rem;
  position: relative;
  z-index: 2;
}

.header-center {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.header-center h2 {
  font-size: 1rem;
  color: var(--text-primary);
}

.header-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--accent, var(--reflection-primary));
}

.back-btn {
  background: transparent;
  border: 1px solid var(--border-subtle);
  border-radius: 8px;
  color: var(--text-secondary);
  padding: 0.35rem;
  cursor: pointer;
  display: flex;
}

.tokens-body {
  max-width: 760px;
  margin: 0 auto;
  padding: 1rem 1.4rem 3rem;
  position: relative;
  z-index: 2;
}

.intro {
  font-size: 0.8rem;
  color: var(--text-secondary);
  line-height: 1.7;
  margin-bottom: 1.2rem;
}

.toolbar {
  display: flex;
  gap: 0.6rem;
  margin-bottom: 0.6rem;
}

.name-input {
  flex: 1;
  padding: 0.5rem 0.8rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-input, var(--bg-surface));
  color: var(--text-primary);
  font-size: 0.8rem;
}

.primary-btn {
  padding: 0.5rem 1.1rem;
  border-radius: 10px;
  border: none;
  background: var(--accent, var(--reflection-primary));
  color: #fff;
  font-size: 0.8rem;
  cursor: pointer;
}

.primary-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.error-text {
  color: var(--bad);
  font-size: 0.78rem;
  margin: 0.4rem 0;
}

.created-card {
  border: 1px solid var(--border-subtle);
  border-radius: 14px;
  padding: 1rem 1.2rem;
  margin: 0.8rem 0 1.4rem;
  background: var(--bg-card);
  box-shadow: var(--shadow-sm);
}

.created-title {
  font-size: 0.82rem;
  color: var(--text-primary);
  margin-bottom: 0.6rem;
}

.token-row {
  display: flex;
  align-items: center;
  gap: 0.6rem;
}

.token-value {
  flex: 1;
  font-size: 0.72rem;
  word-break: break-all;
  color: var(--text-primary);
  background: var(--code-bg);
  padding: 0.5rem 0.7rem;
  border-radius: 8px;
}

.created-sub {
  font-size: 0.75rem;
  color: var(--text-muted);
  margin: 0.8rem 0 0.4rem;
}

.config-block {
  font-size: 0.72rem;
  line-height: 1.6;
  color: var(--text-secondary);
  background: var(--code-bg);
  border-radius: 8px;
  padding: 0.7rem 0.9rem;
  overflow-x: auto;
  white-space: pre;
}

.created-actions {
  display: flex;
  gap: 0.6rem;
  margin-top: 0.8rem;
}

.copy-btn,
.ghost-btn {
  padding: 0.4rem 0.9rem;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.75rem;
  cursor: pointer;
}

.copy-btn:hover,
.ghost-btn:hover {
  color: var(--text-primary);
  border-color: var(--text-muted);
}

.list-section h3 {
  font-size: 0.85rem;
  color: var(--text-primary);
  margin-bottom: 0.7rem;
}

.empty {
  font-size: 0.78rem;
  color: var(--text-muted);
}

.token-list {
  list-style: none;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 0.55rem;
}

.token-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.8rem;
  border: 1px solid var(--border-subtle);
  border-radius: 12px;
  padding: 0.65rem 0.9rem;
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
}

.token-item.revoked {
  opacity: 0.55;
}

.token-info {
  display: flex;
  align-items: center;
  gap: 0.7rem;
  flex-wrap: wrap;
  min-width: 0;
}

.token-name {
  font-size: 0.8rem;
  color: var(--text-primary);
}

.token-masked {
  font-size: 0.7rem;
  color: var(--text-muted);
}

.token-time {
  font-size: 0.7rem;
  color: var(--text-muted);
}

.token-status {
  font-size: 0.65rem;
  padding: 0.1rem 0.5rem;
  border-radius: 999px;
  border: 1px solid var(--ok-border);
  background: var(--ok-tint);
  color: var(--ok);
}

.token-status.off {
  border-color: var(--border-subtle);
  color: var(--text-muted);
}

.revoke-btn {
  padding: 0.3rem 0.8rem;
  border-radius: 8px;
  border: 1px solid var(--bad-border);
  background: transparent;
  color: var(--bad);
  font-size: 0.72rem;
  cursor: pointer;
  flex-shrink: 0;
}

.revoke-btn:hover {
  background: var(--bad-tint);
}

.confirm-mask {
  position: fixed;
  inset: 0;
  background: rgba(59, 56, 51, 0.35);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 50;
}

.confirm-card {
  background: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: 14px;
  padding: 1.2rem 1.4rem;
  max-width: 360px;
  box-shadow: var(--shadow-lg);
}

.confirm-title {
  font-size: 0.85rem;
  color: var(--text-primary);
  margin-bottom: 0.5rem;
}

.confirm-sub {
  font-size: 0.75rem;
  color: var(--text-muted);
  line-height: 1.6;
  margin-bottom: 1rem;
}

.confirm-actions {
  display: flex;
  justify-content: flex-end;
  gap: 0.6rem;
}

.danger-btn {
  padding: 0.4rem 0.9rem;
  border-radius: 8px;
  border: none;
  background: var(--bad);
  color: #fff;
  font-size: 0.75rem;
  cursor: pointer;
}

.state {
  display: flex;
  justify-content: center;
  padding: 1.5rem 0;
}
</style>