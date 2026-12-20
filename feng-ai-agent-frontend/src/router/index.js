import { createRouter, createWebHistory } from 'vue-router'
import Home from '../views/Home.vue'
import LoveChat from '../views/LoveChat.vue'
import ManusChat from '../views/ManusChat.vue'
import Reflection from '../views/Reflection.vue'
import AutoFix from '../views/AutoFix.vue'
import TechTrend from '../views/TechTrend.vue'
import Login from '../views/Login.vue'
import McpTokens from '../views/McpTokens.vue'
import { auth, ensureLoaded } from '../utils/auth'

const routes = [
  { path: '/', name: 'Home', component: Home },
  // requiresAuth：触发模型调用的页面要登录；tech-trend/autofix 游客可看只读内容
  { path: '/love', name: 'LoveChat', component: LoveChat, meta: { requiresAuth: true } },
  { path: '/manus', name: 'ManusChat', component: ManusChat, meta: { requiresAuth: true } },
  { path: '/reflection', name: 'Reflection', component: Reflection, meta: { requiresAuth: true } },
  { path: '/autofix', name: 'AutoFix', component: AutoFix },
  { path: '/tech-trend', name: 'TechTrend', component: TechTrend },
  { path: '/login', name: 'Login', component: Login },
  { path: '/mcp-tokens', name: 'McpTokens', component: McpTokens, meta: { requiresAuth: true } },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 路由守卫：公开页立即放行渲染（登录态后台异步恢复，顶栏响应式更新），
// 避免后端冷启动时 /auth/me 挂起导致整站白屏；仅需要登录态判定的页面才等待
router.beforeEach(async (to) => {
  if (to.meta.requiresAuth) {
    await ensureLoaded()
    if (!auth.user) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }
    return true
  }
  if (to.path === '/login') {
    // 已登录用户访问登录页时跳回首页，需要等登录态恢复结果
    await ensureLoaded()
    if (auth.user) {
      return { path: '/' }
    }
    return true
  }
  ensureLoaded() // 不 await：首屏先渲染，登录态恢复后 UserBar 自动更新
  return true
})

export default router
