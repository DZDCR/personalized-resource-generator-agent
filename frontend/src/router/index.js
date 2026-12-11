import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  { path: '/', name: 'chat', meta: { title: '对话学习' }, component: () => import('../views/Chat.vue') },
  { path: '/im', name: 'im', meta: { title: '班级聊天' }, component: () => import('../views/RealtimeChat.vue') },
  { path: '/resources', name: 'resources', meta: { title: '学习资源' }, component: () => import('../views/Resources.vue') },
  { path: '/upload', name: 'upload', meta: { title: '资料上传' }, component: () => import('../views/Upload.vue') },
  { path: '/path', name: 'path', meta: { title: '学习路径' }, component: () => import('../views/PathMap.vue') },
  { path: '/dashboard', name: 'dashboard', meta: { title: '效果评估' }, component: () => import('../views/Dashboard.vue') },
  { path: '/logs', name: 'logs', meta: { title: '日志控制台' }, component: () => import('../views/LogConsole.vue') },
  // 兜底：未知路径给友好 404，而不是空白页
  { path: '/:pathMatch(.*)*', name: 'not-found', meta: { title: '页面不存在' }, component: () => import('../views/NotFound.vue') }
]

export default createRouter({
  history: createWebHistory(),
  routes
})