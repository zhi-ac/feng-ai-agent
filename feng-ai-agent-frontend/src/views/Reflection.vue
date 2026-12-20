<template>
  <div class="reflection-page">
    <div class="bg-orbs">
      <div class="orb orb-1"></div>
      <div class="orb orb-2"></div>
    </div>

    <div class="header">
      <button class="back-btn" @click="$router.push('/')">
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="18" height="18">
          <path d="M19 12H5M12 19l-7-7 7-7"/>
        </svg>
      </button>
      <div class="header-center">
        <span class="header-dot"></span>
        <h2>Mini Reflection</h2>
      </div>
      <span class="header-tag">REFLECT</span>
      <UserBar />
    </div>

    <div class="content">
      <!-- 输入区 -->
      <div class="input-card">
        <label class="field-label">写下你今天的日记或感受</label>
        <textarea
          v-model="inputText"
          placeholder="今天开会被老板质疑了，我表面上没事，但其实很受打击。回家以后一直在想是不是自己能力不够。"
          :disabled="loading"
          rows="5"
        ></textarea>
        <div class="input-footer">
          <span class="hint">支持中文或英文输入 · 输出语言将与输入保持一致</span>
          <button class="generate-btn" :disabled="loading || !inputText.trim()" @click="generate">
            <span v-if="!loading">Generate</span>
            <span v-else class="loading-text">
              <span class="spinner"></span> Reflecting...
            </span>
          </button>
        </div>
      </div>

      <!-- 空状态 -->
      <div v-if="!result && !loading && !error" class="empty-state">
        <div class="empty-icon">✦</div>
        <p>输入一段文字，点击 Generate 生成你的 Mini Reflection</p>
      </div>

      <!-- loading 骨架 -->
      <div v-if="loading" class="result-grid">
        <div class="result-card skeleton" v-for="i in 3" :key="i">
          <div class="skeleton-line short"></div>
          <div class="skeleton-line"></div>
          <div class="skeleton-line"></div>
        </div>
      </div>

      <!-- 错误 -->
      <div v-if="error && !loading" class="error-state">
        <p>{{ error }}</p>
        <button class="retry-btn" @click="generate">重试</button>
      </div>

      <!-- 结果 -->
      <transition name="fade-up" v-if="result && !loading">
        <div class="result-grid">
          <div class="result-card">
            <div class="card-head">
              <div class="card-icon summary-icon">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" width="20" height="20">
                  <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/>
                  <path d="M14 2v6h6M8 13h8M8 17h5"/>
                </svg>
              </div>
              <span class="card-title">Summary</span>
            </div>
            <p class="card-text">{{ result.summary }}</p>
          </div>

          <div class="result-card">
            <div class="card-head">
              <div class="card-icon emotion-icon">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" width="20" height="20">
                  <circle cx="12" cy="12" r="10"/>
                  <path d="M8 14s1.5 2 4 2 4-2 4-2"/>
                  <line x1="9" y1="9" x2="9.01" y2="9"/>
                  <line x1="15" y1="9" x2="15.01" y2="9"/>
                </svg>
              </div>
              <span class="card-title">Key Emotion</span>
            </div>
            <p class="card-text emotion-text">{{ result.key_emotion }}</p>
          </div>

          <div class="result-card">
            <div class="card-head">
              <div class="card-icon step-icon">
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" width="20" height="20">
                  <path d="M5 12h14M13 6l6 6-6 6"/>
                </svg>
              </div>
              <span class="card-title">Gentle Next Step</span>
            </div>
            <p class="card-text">{{ result.gentle_next_step }}</p>
          </div>
        </div>
      </transition>
    </div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import request from '../utils/request'
import { loadMe } from '../utils/auth'
import UserBar from '../components/UserBar.vue'

const inputText = ref('')
const result = ref(null)
const loading = ref(false)
const error = ref('')

async function generate() {
  const text = inputText.value.trim()
  if (!text || loading.value) return

  loading.value = true
  error.value = ''
  result.value = null

  try {
    const res = await request.post('/ai/reflection/generate', { content: text })
    result.value = res.data
  } catch (e) {
    const msg = e?.response?.data?.message || e?.message || '生成失败，请稍后重试'
    error.value = msg
  } finally {
    loading.value = false
    loadMe() // 刷新右上角剩余对话次数（成功失败都已计额度）
  }
}
</script>

<style scoped>
.reflection-page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  position: relative;
  background: var(--bg-deep);
  overflow: hidden;
}

/* ── Background ── */
.bg-orbs {
  position: absolute;
  inset: 0;
  pointer-events: none;
  overflow: hidden;
}

.orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(90px);
  opacity: 0.14;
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

.header-tag {
  font-family: var(--font-display);
  font-size: 0.65rem;
  color: var(--text-muted);
  letter-spacing: 0.15em;
}

/* ── Content ── */
.content {
  flex: 1;
  overflow-y: auto;
  padding: 2rem 1.25rem 2.5rem;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 1.75rem;
  position: relative;
  z-index: 1;
}

.input-card {
  width: 100%;
  max-width: 760px;
  background: var(--bg-card);
  backdrop-filter: blur(16px);
  border: 1px solid var(--border-subtle);
  border-radius: 16px;
  padding: 1.5rem;
  transition: border-color 0.3s ease, box-shadow 0.3s ease;
}

.input-card:focus-within {
  border-color: rgba(167, 139, 250, 0.3);
  box-shadow: 0 0 24px var(--reflection-glow-soft);
}

.field-label {
  display: block;
  font-size: 0.78rem;
  font-weight: 600;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--text-secondary);
  margin-bottom: 0.75rem;
}

.input-card textarea {
  width: 100%;
  border: none;
  background: transparent;
  color: var(--text-primary);
  font-size: 0.95rem;
  font-family: var(--font-body);
  line-height: 1.6;
  resize: vertical;
  outline: none;
  min-height: 96px;
}

.input-card textarea::placeholder {
  color: var(--text-muted);
}

.input-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  margin-top: 1rem;
  padding-top: 1rem;
  border-top: 1px solid var(--border-subtle);
  flex-wrap: wrap;
}

.hint {
  font-size: 0.72rem;
  color: var(--text-muted);
  letter-spacing: 0.02em;
}

.generate-btn {
  padding: 0.6rem 1.6rem;
  border: none;
  border-radius: 11px;
  cursor: pointer;
  font-family: var(--font-display);
  font-size: 0.8rem;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #fff;
  background: var(--reflection-gradient);
  box-shadow: 0 0 16px var(--reflection-glow-soft);
  transition: all 0.25s ease;
}

.generate-btn:hover:not(:disabled) {
  box-shadow: 0 0 28px var(--reflection-glow);
  transform: translateY(-1px);
}

.generate-btn:disabled {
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
  width: 14px;
  height: 14px;
  border: 2px solid rgba(255, 255, 255, 0.35);
  border-top-color: #fff;
  border-radius: 50%;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ── Empty / Error ── */
.empty-state {
  text-align: center;
  color: var(--text-muted);
  padding: 2rem;
}

.empty-icon {
  font-size: 2rem;
  color: var(--reflection-primary);
  margin-bottom: 0.75rem;
  text-shadow: 0 0 16px var(--reflection-glow);
  animation: floatY 3s ease-in-out infinite;
}

@keyframes floatY {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-6px); }
}

.empty-state p {
  font-size: 0.88rem;
}

.error-state {
  width: 100%;
  max-width: 760px;
  text-align: center;
  color: var(--love-primary);
  padding: 1.5rem;
  background: rgba(255, 62, 108, 0.06);
  border: 1px solid rgba(255, 62, 108, 0.15);
  border-radius: 14px;
}

.error-state p {
  margin-bottom: 0.75rem;
  font-size: 0.88rem;
}

.retry-btn {
  padding: 0.45rem 1.2rem;
  border: 1px solid rgba(255, 62, 108, 0.3);
  border-radius: 9px;
  background: transparent;
  color: var(--love-primary);
  cursor: pointer;
  font-size: 0.8rem;
  transition: all 0.25s ease;
}

.retry-btn:hover {
  background: rgba(255, 62, 108, 0.1);
}

/* ── Result Grid ── */
.result-grid {
  width: 100%;
  max-width: 760px;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(230px, 1fr));
  gap: 1rem;
}

.result-card {
  background: var(--bg-card);
  backdrop-filter: blur(16px);
  border: 1px solid var(--border-subtle);
  border-radius: 16px;
  padding: 1.4rem;
  transition: border-color 0.3s ease, box-shadow 0.3s ease, transform 0.3s ease;
}

.result-card:hover {
  border-color: rgba(167, 139, 250, 0.25);
  box-shadow: 0 0 24px var(--reflection-glow-soft);
  transform: translateY(-3px);
}

.card-head {
  display: flex;
  align-items: center;
  gap: 0.6rem;
  margin-bottom: 0.85rem;
}

.card-icon {
  width: 36px;
  height: 36px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
}

.summary-icon {
  color: var(--reflection-primary);
  box-shadow: 0 0 14px var(--reflection-glow-soft);
}

.emotion-icon {
  color: var(--love-secondary);
  box-shadow: 0 0 14px var(--love-glow-soft);
}

.step-icon {
  color: var(--manus-primary);
  box-shadow: 0 0 14px var(--manus-glow-soft);
}

.card-title {
  font-family: var(--font-display);
  font-size: 0.72rem;
  font-weight: 700;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--text-secondary);
}

.card-text {
  font-size: 0.9rem;
  line-height: 1.65;
  color: var(--text-primary);
  word-break: break-word;
}

.emotion-text {
  font-weight: 600;
  color: var(--reflection-secondary);
}

/* ── Skeleton ── */
.skeleton {
  pointer-events: none;
}

.skeleton-line {
  height: 12px;
  border-radius: 6px;
  margin-bottom: 0.6rem;
  background: linear-gradient(90deg, rgba(255,255,255,0.04), rgba(255,255,255,0.1), rgba(255,255,255,0.04));
  background-size: 200% 100%;
  animation: shimmer 1.4s ease-in-out infinite;
}

.skeleton-line.short {
  width: 45%;
  height: 16px;
  margin-bottom: 1rem;
}

@keyframes shimmer {
  0% { background-position: 200% 0; }
  100% { background-position: -200% 0; }
}

/* ── Transition ── */
.fade-up-enter-active {
  transition: all 0.5s var(--ease-out-expo);
}

.fade-up-enter-from {
  opacity: 0;
  transform: translateY(16px);
}
</style>
