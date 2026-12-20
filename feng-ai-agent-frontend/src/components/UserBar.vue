<template>
  <div class="user-bar">
    <template v-if="auth.user">
      <span class="quota" :title="'免费用户每天对话 ' + chatLimit + ' 次、任务 ' + taskLimit + ' 次'">{{ quotaText() }}</span>
      <span class="username">{{ auth.user.username }}</span>
      <span class="tier" :class="auth.user.tier">{{ auth.user.tier === 'paid' ? '付费' : '免费' }}</span>
      <button class="logout-btn" @click="$router.push('/mcp-tokens')">MCP 接入</button>
      <button class="logout-btn" @click="doLogout">退出</button>
    </template>
    <template v-else>
      <button class="login-btn" @click="$router.push({ path: '/login', query: { redirect: $route.fullPath } })">登录</button>
    </template>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { auth, logout, quotaText } from '../utils/auth'

const router = useRouter()
const chatLimit = computed(() => auth.user?.quota?.chatLimit ?? '')
const taskLimit = computed(() => auth.user?.quota?.taskLimit ?? '')

async function doLogout() {
  await logout()
  router.push('/')
}
</script>

<style scoped>
.user-bar {
  display: flex;
  align-items: center;
  gap: 0.55rem;
  flex-shrink: 0;
}

.quota {
  font-size: 0.68rem;
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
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
  color: #ffb86b;
  border-color: rgba(255, 184, 107, 0.4);
}

.logout-btn,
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

.logout-btn:hover,
.login-btn:hover {
  color: var(--text-primary);
  border-color: var(--text-muted);
}

@media (max-width: 720px) {
  .quota {
    display: none;
  }
}
</style>
