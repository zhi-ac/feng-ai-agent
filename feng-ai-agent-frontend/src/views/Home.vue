<template>
  <div class="home">
    <!-- 登录态顶栏：用户名 / 剩余次数 / 退出；游客显示登录入口 -->
    <div class="home-userbar">
      <UserBar />
    </div>
    <!-- Animated background grid -->
    <div class="grid-bg"></div>
    <div class="grid-overlay"></div>

    <!-- Floating particles -->
    <div class="particles">
      <span v-for="i in 20" :key="i" class="particle" :style="particleStyle(i)"></span>
    </div>

    <div class="home-content">
      <div class="home-header">
        <div class="logo-ring">
          <span class="logo-icon">◈</span>
        </div>
        <h1 class="title">
          <span class="title-line">FENG</span>
          <span class="title-accent">AI AGENT</span>
        </h1>
        <p class="subtitle">Choose your intelligence &mdash; enter the conversation</p>
      </div>

      <div class="app-cards">
        <div class="app-card love" @click="$router.push('/love')">
          <div class="card-glow"></div>
          <div class="card-border"></div>
          <div class="card-content">
            <div class="card-icon-wrap">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="card-svg">
                <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"/>
              </svg>
            </div>
            <h2>AI 恋爱大师</h2>
            <p>情感咨询与恋爱指导<br/>让你的爱情更甜蜜</p>
            <div class="card-action">
              <span>开始对话</span>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="16" height="16">
                <path d="M5 12h14M12 5l7 7-7 7"/>
              </svg>
            </div>
          </div>
        </div>

        <div class="app-card manus" @click="$router.push('/manus')">
          <div class="card-glow"></div>
          <div class="card-border"></div>
          <div class="card-content">
            <div class="card-icon-wrap">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="card-svg">
                <path d="M12 2a4 4 0 0 1 4 4c0 1.95-1.4 3.58-3.25 3.93L12 22l-.75-12.07A4.001 4.001 0 0 1 12 2z"/>
                <circle cx="12" cy="6" r="1"/>
                <path d="M5.5 12.5l2-1M18.5 12.5l-2-1M7 17l2-1.5M17 17l-2-1.5"/>
              </svg>
            </div>
            <h2>AI 超级智能体</h2>
            <p>全能 AI 助手<br/>解决各类复杂任务</p>
            <div class="card-action">
              <span>开始对话</span>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="16" height="16">
                <path d="M5 12h14M12 5l7 7-7 7"/>
              </svg>
            </div>
          </div>
        </div>

        <div class="app-card reflection" @click="$router.push('/reflection')">
          <div class="card-glow"></div>
          <div class="card-border"></div>
          <div class="card-content">
            <div class="card-icon-wrap">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="card-svg">
                <circle cx="12" cy="12" r="4"/>
                <path d="M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M5 19l2-2M17 7l2-2"/>
              </svg>
            </div>
            <h2>Mini Reflection</h2>
            <p>日记反思生成器<br/>总结 · 情绪 · 下一步</p>
            <div class="card-action">
              <span>开始生成</span>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="16" height="16">
                <path d="M5 12h14M12 5l7 7-7 7"/>
              </svg>
            </div>
          </div>
        </div>

        <div class="app-card reflection" @click="$router.push('/autofix')">
          <div class="card-glow"></div>
          <div class="card-border"></div>
          <div class="card-content">
            <div class="card-icon-wrap">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="card-svg">
                <path d="M14.7 6.3a4 4 0 0 0 5 5l-9.4 9.4a2 2 0 0 1-1 .6l-3.3.7.7-3.3a2 2 0 0 1 .6-1z"/>
                <path d="M15 4l5 5"/>
              </svg>
            </div>
            <h2>自动排障</h2>
            <p>领单 · 找原因 · 修复<br/>证据链 · 人工确认</p>
            <div class="card-action">
              <span>开始排障</span>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="16" height="16">
                <path d="M5 12h14M12 5l7 7-7 7"/>
              </svg>
            </div>
          </div>
        </div>

        <div class="app-card manus" @click="$router.push('/tech-trend')">
          <div class="card-glow"></div>
          <div class="card-border"></div>
          <div class="card-content">
            <div class="card-icon-wrap">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" class="card-svg">
                <path d="M3 17l6-6 4 4 8-8"/>
                <path d="M15 7h6v6"/>
              </svg>
            </div>
            <h2>技术动向</h2>
            <p>每日技术简报<br/>一眼看重点 · 点击看全文</p>
            <div class="card-action">
              <span>查看今日动向</span>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="16" height="16">
                <path d="M5 12h14M12 5l7 7-7 7"/>
              </svg>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div class="footer-line">
      <span class="dot"></span>
      <span class="line"></span>
      <span class="dot"></span>
    </div>
  </div>
</template>

<script setup>
import UserBar from '../components/UserBar.vue'

function particleStyle(i) {
  const x = Math.random() * 100
  const y = Math.random() * 100
  const size = 1 + Math.random() * 2
  const duration = 15 + Math.random() * 25
  const delay = Math.random() * -20
  const isLove = i % 2 === 0
  return {
    left: `${x}%`,
    top: `${y}%`,
    width: `${size}px`,
    height: `${size}px`,
    animationDuration: `${duration}s`,
    animationDelay: `${delay}s`,
    background: isLove ? 'var(--love-primary)' : 'var(--manus-primary)',
    boxShadow: isLove
      ? `0 0 ${size * 3}px var(--love-glow)`
      : `0 0 ${size * 3}px var(--manus-glow)`,
  }
}
</script>

<style scoped>
.home {
  /* 全局 body 是 overflow: hidden，所以内容超过一屏时由主页自己滚动 */
  height: 100vh;
  display: flex;
  flex-direction: column;
  align-items: center;
  position: relative;
  overflow-y: auto;
  overflow-x: hidden;
  background: var(--bg-deep);
}

.home-userbar {
  position: fixed;
  top: 0.9rem;
  right: 1.25rem;
  z-index: 30;
  padding: 0.35rem 0.7rem;
  border-radius: 12px;
  background: rgba(5, 5, 16, 0.6);
  backdrop-filter: blur(14px);
  border: 1px solid var(--border-subtle);
}

/* ── Background Grid（固定在视口上，页面滚动时背景不动） ── */
.grid-bg {
  position: fixed;
  inset: 0;
  background-image:
    linear-gradient(rgba(255,255,255,0.02) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255,255,255,0.02) 1px, transparent 1px);
  background-size: 60px 60px;
  mask-image: radial-gradient(ellipse 70% 60% at 50% 50%, black, transparent);
}

.grid-overlay {
  position: fixed;
  inset: 0;
  background:
    radial-gradient(ellipse 50% 40% at 30% 40%, var(--love-glow-soft), transparent),
    radial-gradient(ellipse 50% 40% at 70% 60%, var(--manus-glow-soft), transparent);
  pointer-events: none;
}

/* ── Particles ── */
.particles {
  position: fixed;
  inset: 0;
  pointer-events: none;
}

.particle {
  position: absolute;
  border-radius: 50%;
  animation: float linear infinite;
  opacity: 0;
}

@keyframes float {
  0%, 100% { opacity: 0; transform: translateY(0) scale(0.5); }
  20% { opacity: 0.8; }
  80% { opacity: 0.6; }
  50% { transform: translateY(-80px) scale(1); }
}

/* ── Content ── */
/* 用自动外边距做垂直居中，而不是 justify-content: center：内容超过一屏时，后者会把顶部挤出可滚动范围 */
.home-content {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  margin: auto 0;
  padding: 2rem;
}

/* ── Header ── */
.home-header {
  text-align: center;
  margin-bottom: 4rem;
  animation: headerReveal 1s var(--ease-out-expo) both;
}

.logo-ring {
  width: 72px;
  height: 72px;
  margin: 0 auto 1.5rem;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  background: var(--bg-elevated);
  border: 1px solid var(--border-glow);
  box-shadow:
    0 0 30px rgba(0, 229, 255, 0.1),
    inset 0 0 20px rgba(0, 229, 255, 0.05);
}

.logo-ring::before {
  content: '';
  position: absolute;
  inset: -3px;
  border-radius: 50%;
  background: conic-gradient(var(--love-primary), var(--manus-primary), var(--love-primary));
  z-index: -1;
  opacity: 0.5;
  animation: spin 8s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.logo-icon {
  font-size: 1.8rem;
  background: var(--manus-gradient);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.title {
  font-family: var(--font-display);
  font-weight: 900;
  letter-spacing: 0.12em;
  line-height: 1.1;
}

.title-line {
  display: block;
  font-size: 2.8rem;
  color: var(--text-primary);
}

.title-accent {
  display: block;
  font-size: 1.2rem;
  font-weight: 500;
  letter-spacing: 0.5em;
  margin-top: 0.3rem;
  background: var(--manus-gradient);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.subtitle {
  margin-top: 1rem;
  font-size: 0.95rem;
  color: var(--text-secondary);
  letter-spacing: 0.08em;
}

/* ── Cards ── */
.app-cards {
  display: flex;
  gap: 2.5rem;
  flex-wrap: wrap;
  justify-content: center;
}

.app-card {
  width: 300px;
  position: relative;
  border-radius: 16px;
  cursor: pointer;
  overflow: hidden;
  animation: cardReveal 0.8s var(--ease-out-expo) both;
}

.app-card:nth-child(1) { animation-delay: 0.15s; }
.app-card:nth-child(2) { animation-delay: 0.3s; }
.app-card:nth-child(3) { animation-delay: 0.45s; }

.card-glow {
  position: absolute;
  inset: 0;
  opacity: 0;
  transition: opacity 0.5s ease;
  border-radius: 16px;
}

.app-card.love .card-glow {
  background: radial-gradient(ellipse at center, var(--love-glow-soft), transparent 70%);
}

.app-card.manus .card-glow {
  background: radial-gradient(ellipse at center, var(--manus-glow-soft), transparent 70%);
}

.app-card:hover .card-glow {
  opacity: 1;
}

.card-border {
  position: absolute;
  inset: 0;
  border-radius: 16px;
  border: 1px solid var(--border-subtle);
  transition: border-color 0.4s ease;
  pointer-events: none;
}

.app-card.love:hover .card-border {
  border-color: rgba(255, 62, 108, 0.3);
  box-shadow: 0 0 30px var(--love-glow-soft), inset 0 0 30px var(--love-glow-soft);
}

.app-card.manus:hover .card-border {
  border-color: rgba(0, 229, 255, 0.3);
  box-shadow: 0 0 30px var(--manus-glow-soft), inset 0 0 30px var(--manus-glow-soft);
}

.app-card.reflection .card-glow {
  background: radial-gradient(ellipse at center, var(--reflection-glow-soft), transparent 70%);
}

.app-card.reflection:hover .card-border {
  border-color: rgba(167, 139, 250, 0.3);
  box-shadow: 0 0 30px var(--reflection-glow-soft), inset 0 0 30px var(--reflection-glow-soft);
}

.app-card.reflection .card-icon-wrap {
  box-shadow: 0 0 20px var(--reflection-glow-soft);
}

.app-card.reflection .card-svg {
  color: var(--reflection-primary);
  filter: drop-shadow(0 0 6px var(--reflection-glow));
}

.app-card.reflection .card-action { color: var(--reflection-primary); }

.card-content {
  position: relative;
  z-index: 1;
  padding: 2.5rem 2rem 2rem;
  background: var(--bg-card);
  backdrop-filter: blur(20px);
  border-radius: 16px;
  transition: transform 0.4s var(--ease-out-expo);
}

.app-card:hover .card-content {
  transform: translateY(-4px);
}

.card-icon-wrap {
  width: 52px;
  height: 52px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 14px;
  margin-bottom: 1.5rem;
  background: var(--bg-elevated);
  border: 1px solid var(--border-subtle);
}

.app-card.love .card-icon-wrap {
  box-shadow: 0 0 20px var(--love-glow-soft);
}

.app-card.manus .card-icon-wrap {
  box-shadow: 0 0 20px var(--manus-glow-soft);
}

.card-svg {
  width: 24px;
  height: 24px;
}

.app-card.love .card-svg {
  color: var(--love-primary);
  filter: drop-shadow(0 0 6px var(--love-glow));
}

.app-card.manus .card-svg {
  color: var(--manus-primary);
  filter: drop-shadow(0 0 6px var(--manus-glow));
}

.card-content h2 {
  font-family: var(--font-display);
  font-size: 1.05rem;
  font-weight: 700;
  letter-spacing: 0.05em;
  color: var(--text-primary);
  margin-bottom: 0.6rem;
}

.card-content p {
  font-size: 0.88rem;
  color: var(--text-secondary);
  line-height: 1.6;
  margin-bottom: 1.5rem;
}

.card-action {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  font-size: 0.82rem;
  font-weight: 600;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  opacity: 0;
  transform: translateX(-8px);
  transition: all 0.4s var(--ease-out-expo);
}

.app-card.love .card-action { color: var(--love-primary); }
.app-card.manus .card-action { color: var(--manus-primary); }

.app-card:hover .card-action {
  opacity: 1;
  transform: translateX(0);
}

/* ── Footer Line ── */
.footer-line {
  position: absolute;
  bottom: 2rem;
  display: flex;
  align-items: center;
  gap: 0.75rem;
  opacity: 0.3;
}

.dot {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--text-secondary);
}

.line {
  width: 80px;
  height: 1px;
  background: linear-gradient(90deg, transparent, var(--border-glow), transparent);
}

/* ── Animations ── */
@keyframes headerReveal {
  from {
    opacity: 0;
    transform: translateY(-30px);
    filter: blur(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
    filter: blur(0);
  }
}

@keyframes cardReveal {
  from {
    opacity: 0;
    transform: translateY(40px) scale(0.95);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}
</style>
