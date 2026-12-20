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

// 路由守卫：先静默恢复登录态（Session Cookie 还在就是已登录），再判断放行
router.beforeEach(async (to) => {
  await ensureLoaded()
  if (to.meta.requiresAuth && !auth.user) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && auth.user) {
    return { path: '/' }
  }
  return true
})

export default router
