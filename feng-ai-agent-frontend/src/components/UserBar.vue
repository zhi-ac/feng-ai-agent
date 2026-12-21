<template>
  <div class="user-bar" ref="root">
    <template v-if="auth.user">
      <!-- 全站统一：收成「用户名 · 徽章 ▾」触发器，配额/入口/退出进下拉 -->
      <button class="compact-trigger" @click="open = !open">
        <span class="username">{{ auth.user.username }}</span>
        <span class="tier" :class="auth.user.tier">{{ auth.user.tier === 'paid' ? '付费' : '免费' }}</span>
        <svg class="caret" :class="{ up: open }" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" width="12" height="12">
          <path d="M6 9l6 6 6-6"/>
        </svg>
      </button>
      <div v-if="open" class="user-menu">
        <p class="menu-quota">{{ quotaText() }}</p>
        <button class="menu-item" @click="goMcp">MCP 接入</button>
        <button class="menu-item danger" @click="doLogout">退出登录</button>
      </div>
    </template>
    <template v-else>
      <button class="login-btn" @click="$router.push({ path: '/login', query: { redirect: $route.fullPath } })">登录</button>
    </template>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { auth, logout, quotaText } from '../utils/auth'

const router = useRouter()

const open = ref(false)
const root = ref(null)

function onDocClick(e) {
  if (open.value && root.value && !root.value.contains(e.target)) open.value = false
}
function onEsc(e) {
  if (e.key === 'Escape') open.value = false
}
onMounted(() => {
  document.addEventListener('click', onDocClick)
  document.addEventListener('keydown', onEsc)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', onDocClick)
  document.removeEventListener('keydown', onEsc)
})

function goMcp() {
  open.value = false
  router.push('/mcp-tokens')
}

async function doLogout() {
  open.value = false
  await logout()
  router.push('/')
}
</script>

<style scoped>
.user-bar {
  position: relative;
  display: flex;
  align-items: center;
  gap: 0.55rem;
  flex-shrink: 0;
}

.compact-trigger {
  display: flex;
  align-items: center;
  gap: 0.45rem;
  height: 36px;
  padding: 0 0.7rem;
  border-radius: 10px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  cursor: pointer;
  transition: all 0.2s ease;
}

.compact-trigger:hover {
  border-color: var(--text-muted);
}

.caret {
  color: var(--text-muted);
  transition: transform 0.2s ease;
}

.caret.up {
  transform: rotate(180deg);
}

.user-menu {
  position: absolute;
  top: calc(100% + 6px);
  right: 0;
  min-width: 170px;
  padding: 0.4rem;
  border-radius: 12px;
  border: 1px solid var(--border-subtle);
  background: var(--glass-bg);
  backdrop-filter: blur(20px);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12);
  z-index: 30;
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
}

.menu-quota {
  padding: 0.35rem 0.6rem 0.45rem;
  font-size: 0.68rem;
  color: var(--text-muted);
  border-bottom: 1px solid var(--border-subtle);
  margin-bottom: 0.25rem;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.menu-item {
  padding: 0.45rem 0.6rem;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.72rem;
  text-align: left;
  cursor: pointer;
  transition: all 0.15s ease;
}

.menu-item:hover {
  color: var(--text-primary);
  background: var(--border-subtle);
}

.menu-item.danger:hover {
  color: var(--bad, #d66);
}

.username {
  font-size: 0.75rem;
  color: var(--text-primary);
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tier {
  font-size: 0.62rem;
  padding: 0.1rem 0.45rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  color: var(--text-muted);
}

.tier.paid {
  color: var(--warn);
  border-color: var(--warn-border);
}

.login-btn {
  padding: 0.28rem 0.7rem;
  border-radius: 8px;
  border: 1px solid var(--border-subtle);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.72rem;
  cursor: pointer;
  transition: all 0.2s ease;
}

.login-btn:hover {
  color: var(--text-primary);
  border-color: var(--text-muted);
}
</style>
