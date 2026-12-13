import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/authStore'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/auth/Login.vue'), meta: { public: true } },
  { path: '/register', name: 'register', component: () => import('../views/auth/Register.vue'), meta: { public: true } },
  { path: '/forgot', name: 'forgot', component: () => import('../views/auth/Forgot.vue'), meta: { public: true } },
  { path: '/sso/callback', name: 'sso-callback', component: () => import('../views/auth/SsoCallback.vue'), meta: { public: true } },

  { path: '/', name: 'chat', component: () => import('../views/Chat.vue'), meta: { requiresAuth: true, title: '对话学习' } },
  { path: '/im', name: 'im', component: () => import('../views/RealtimeChat.vue'), meta: { requiresAuth: true, title: '班级聊天' } },
  { path: '/resources', name: 'resources', component: () => import('../views/Resources.vue'), meta: { requiresAuth: true, title: '学习资源' } },
  { path: '/upload', name: 'upload', component: () => import('../views/Upload.vue'), meta: { requiresAuth: true, title: '资料上传' } },
  { path: '/path', name: 'path', component: () => import('../views/PathMap.vue'), meta: { requiresAuth: true, title: '学习路径' } },
  { path: '/dashboard', name: 'dashboard', component: () => import('../views/Dashboard.vue'), meta: { requiresAuth: true, title: '效果评估' } },
  { path: '/logs', name: 'logs', component: () => import('../views/LogConsole.vue'), meta: { requiresAuth: true, title: '日志控制台' } },

  { path: '/:pathMatch(.*)*', redirect: '/' }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  await auth.bootstrap()

  if (to.meta.public) {
    if (auth.isLoggedIn && (to.name === 'login' || to.name === 'register')) {
      return { path: '/' }
    }
    return true
  }

  if (to.meta.requiresAuth && !auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  for (const record of to.matched) {
    const permission = record.meta?.permission
    if (permission && !auth.hasPerm(permission)) {
      ElMessage.error('没有访问该页面的权限')
      return { path: '/' }
    }
  }
  return true
})

export default router
