import { reactive } from 'vue'
import request from './request'

/**
 * 登录态（Session Cookie 认证）：
 * - user 为 null 表示未登录；{ id, username, tier, quota } 来自 /auth/me
 * - 页面刷新后调 ensureLoaded() 静默恢复；401 视为游客，不报错
 */
export const auth = reactive({
  user: null,
  loaded: false,
})

export async function loadMe() {
  try {
    // 静默恢复登录态：单独设短超时，后端冷启动时最多等 5 秒就按游客处理，
    // 不跟随全局 60s 超时干等（失败/超时都视为未登录）
    const res = await request.get('/auth/me', { timeout: 5000 })
    auth.user = res.data
  } catch (e) {
    auth.user = null
  } finally {
    auth.loaded = true
  }
  return auth.user
}

/** 只恢复一次；路由守卫和顶栏共用。并发调用共享同一个请求，避免重复发 /auth/me */
let loadingPromise = null
export function ensureLoaded() {
  if (auth.loaded) return Promise.resolve(auth.user)
  if (!loadingPromise) {
    loadingPromise = loadMe().finally(() => { loadingPromise = null })
  }
  return loadingPromise
}

export async function login(username, password) {
  const res = await request.post('/auth/login', { username, password })
  auth.user = res.data
  auth.loaded = true
  return auth.user
}

export async function register(username, password) {
  const res = await request.post('/auth/register', { username, password })
  auth.user = res.data
  auth.loaded = true
  return auth.user
}

export async function logout() {
  try {
    await request.post('/auth/logout')
  } finally {
    auth.user = null
  }
}

/** 今日剩余次数展示文案（/auth/me 的 quota 字段） */
export function quotaText() {
  if (!auth.user || !auth.user.quota) return ''
  const q = auth.user.quota
  return `今日剩余：对话 ${q.chatRemaining} · 任务 ${q.taskRemaining}`
}
