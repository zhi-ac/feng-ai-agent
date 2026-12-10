import { createRouter, createWebHistory } from 'vue-router'
import Home from '../views/Home.vue'
import LoveChat from '../views/LoveChat.vue'
import ManusChat from '../views/ManusChat.vue'
import Reflection from '../views/Reflection.vue'
import AutoFix from '../views/AutoFix.vue'
import TechTrend from '../views/TechTrend.vue'

const routes = [
  { path: '/', name: 'Home', component: Home },
  { path: '/love', name: 'LoveChat', component: LoveChat },
  { path: '/manus', name: 'ManusChat', component: ManusChat },
  { path: '/reflection', name: 'Reflection', component: Reflection },
  { path: '/autofix', name: 'AutoFix', component: AutoFix },
  { path: '/tech-trend', name: 'TechTrend', component: TechTrend },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

export default router
