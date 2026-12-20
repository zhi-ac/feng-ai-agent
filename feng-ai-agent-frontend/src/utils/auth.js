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
    const res = await request.get('/auth/me')
    auth.user = res.data
  } catch (e) {
    auth.user = null
  } finally {
    auth.loaded = true
  }
  return auth.user
}

/** 只恢复一次；路由守卫和顶栏共用 */
export function ensureLoaded() {
  if (!auth.loaded) return loadMe()
  return Promise.resolve(auth.user)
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
