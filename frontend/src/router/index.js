import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../stores/authStore'

const routes = [
  { path: '/login', name: 'login', component: () => import('../views/auth/Login.vue'), meta: { public: true } },
  { path: '/register', name: 'register', component: () => import('../views/auth/Register.vue'), meta: { public: true } },
  { path: '/forgot', name: 'forgot', component: () => import('../views/auth/Forgot.vue'), meta: { public: true } },
  { path: '/sso/callback', name: 'sso-callback', component: () => import('../views/auth/SsoCallback.vue'), meta: { public: true } },

  { path: '/', name: 'chat', component: () => import('../views/tutor/Chat.vue'), meta: { requiresAuth: true, title: '对话学习' } },
  { path: '/im', name: 'im', component: () => import('../views/im/RealtimeChat.vue'), meta: { requiresAuth: true, title: '班级聊天' } },
  { path: '/resources', name: 'resources', component: () => import('../views/resource/Resources.vue'), meta: { requiresAuth: true, title: '学习资源' } },
  { path: '/upload', name: 'upload', component: () => import('../views/filestore/Upload.vue'), meta: { requiresAuth: true, title: '资料上传' } },
  { path: '/recommendations', name: 'recommendations', component: () => import('../views/recommend/Recommendations.vue'), meta: { requiresAuth: true, title: '个性化推荐' } },
  { path: '/path', name: 'path', component: () => import('../views/path/PathMap.vue'), meta: { requiresAuth: true, title: '学习路径' } },
  { path: '/dashboard', name: 'dashboard', component: () => import('../views/assessment/Dashboard.vue'), meta: { requiresAuth: true, title: '效果评估' } },
  {
    path: '/business-dashboard',
    name: 'business-dashboard',
    component: () => import('../views/telemetry/BusinessDashboard.vue'),
    meta: { requiresAuth: true, permission: 'system:ops', title: '业务数据大屏' }
  },
  {
    path: '/ops',
    name: 'ops',
    component: () => import('../views/telemetry/OpsMonitor.vue'),
    meta: { requiresAuth: true, permission: 'system:ops', title: '安全运维大屏' }
  },
  { path: '/logs', name: 'logs', component: () => import('../views/telemetry/LogConsole.vue'), meta: { requiresAuth: true, permission: 'system:ops', title: '日志控制台' } },

  {
    path: '/admin',
    component: () => import('../views/rbac/AdminLayout.vue'),
    redirect: '/admin/users',
    meta: { requiresAuth: true, permission: 'rbac:admin', title: '权限中心' },
    children: [
      {
        path: 'users',
        name: 'admin-users',
        component: () => import('../views/rbac/Users.vue'),
        meta: { permission: 'rbac:user:read', title: '用户管理' }
      },
      {
        path: 'roles',
        name: 'admin-roles',
        component: () => import('../views/rbac/Roles.vue'),
        meta: { permission: 'rbac:role:read', title: '角色管理' }
      },
      {
        path: 'permissions',
        name: 'admin-permissions',
        component: () => import('../views/rbac/Permissions.vue'),
        meta: { permission: 'rbac:permission:read', title: '权限管理' }
      },
      {
        path: 'constraints',
        name: 'admin-constraints',
        component: () => import('../views/rbac/Constraints.vue'),
        meta: { permission: 'rbac:constraint:read', title: '职责分离约束' }
      },
      {
        path: 'audit',
        name: 'admin-audit',
        component: () => import('../views/rbac/Audit.vue'),
        meta: { permission: 'rbac:audit:read', title: '审计日志' }
      },
      {
        path: 'menus',
        name: 'admin-menus',
        component: () => import('../views/sys/Menus.vue'),
        meta: { permission: 'system:ops', title: '菜单管理' }
      },
      {
        path: 'dictionaries',
        name: 'admin-dictionaries',
        component: () => import('../views/sys/Dictionaries.vue'),
        meta: { permission: 'system:ops', title: '字典管理' }
      }
    ]
  },

  // 兜底：未知路径给友好 404，而不是空白页
  { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('../views/NotFound.vue'), meta: { title: '页面不存在' } }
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
    const allowed = !permission
      || auth.hasPerm(permission)
      || (permission === 'system:ops' && auth.hasRole('ROLE_SYS_ADMIN'))
    if (!allowed) {
      ElMessage.error('没有访问该页面的权限')
      return { path: '/' }
    }
  }
  return true
})

export default router
