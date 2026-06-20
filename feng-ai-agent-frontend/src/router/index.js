import { createRouter, createWebHistory } from 'vue-router'
import Home from '../views/Home.vue'
import LoveChat from '../views/LoveChat.vue'
import ManusChat from '../views/ManusChat.vue'
import Reflection from '../views/Reflection.vue'

const routes = [
  { path: '/', name: 'Home', component: Home },
  { path: '/love', name: 'LoveChat', component: LoveChat },
  { path: '/manus', name: 'ManusChat', component: ManusChat },
  { path: '/reflection', name: 'Reflection', component: Reflection },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

export default router
