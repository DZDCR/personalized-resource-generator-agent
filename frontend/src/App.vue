<template>
<<<<<<< HEAD
<<<<<<< HEAD
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <el-menu :default-active="$route.path" router>
        <el-menu-item index="/">对话学习</el-menu-item>
        <el-menu-item index="/im">班级聊天</el-menu-item>
        <el-menu-item index="/resources">学习资源</el-menu-item>
        <el-menu-item index="/upload">资料上传</el-menu-item>
        <el-menu-item index="/path">学习路径</el-menu-item>
        <el-menu-item index="/dashboard">效果评估</el-menu-item>
        <el-menu-item index="/logs">日志控制台</el-menu-item>
=======
  <router-view v-if="isPublic" />

  <el-container v-else class="app-shell">
    <el-aside width="236px" class="sidebar">
      <div class="brand">
        <div class="brand-mark">AI</div>
        <div>
          <div class="brand-title">个性化学习</div>
          <div class="brand-sub">多智能体平台</div>
        </div>
      </div>

      <el-menu :default-active="activeMenu" router class="nav-menu" background-color="transparent">
        <el-menu-item index="/">
          <span class="nav-dot" />对话学习
        </el-menu-item>
        <el-menu-item index="/im">
          <span class="nav-dot" />班级聊天
        </el-menu-item>
        <el-menu-item index="/resources">
          <span class="nav-dot" />学习资源
        </el-menu-item>
        <el-menu-item index="/path">
          <span class="nav-dot" />学习路径
        </el-menu-item>
        <el-menu-item index="/dashboard">
          <span class="nav-dot" />效果评估
        </el-menu-item>

        <el-sub-menu v-if="auth.hasPerm('rbac:admin')" index="admin">
          <template #title>
            <span class="nav-dot accent" />权限中心
          </template>
          <el-menu-item v-if="auth.hasPerm('rbac:user:read')" index="/admin/users">用户管理</el-menu-item>
          <el-menu-item v-if="auth.hasPerm('rbac:role:read')" index="/admin/roles">角色管理</el-menu-item>
          <el-menu-item v-if="auth.hasPerm('rbac:permission:read')" index="/admin/permissions">权限管理</el-menu-item>
          <el-menu-item v-if="auth.hasPerm('rbac:constraint:read')" index="/admin/constraints">职责分离约束</el-menu-item>
          <el-menu-item v-if="auth.hasPerm('rbac:audit:read')" index="/admin/audit">审计日志</el-menu-item>
        </el-sub-menu>
>>>>>>> RBAC
      </el-menu>

      <div class="sidebar-footer">
        <div>RBAC3 · Spring Security</div>
        <div class="muted">JWT + 慢哈希 + 职责分离</div>
      </div>
    </el-aside>

    <el-container class="main-wrap">
      <el-header class="topbar">
        <div class="page-title">{{ title }}</div>
        <div class="top-actions">
          <div class="role-tags">
            <el-tag v-for="code in auth.activeRoles" :key="code" size="small" effect="plain" class="role-tag">
              {{ auth.roleNameByCode[code] || code }}
            </el-tag>
          </div>
          <el-button text class="switch-btn" @click="openRoleDialog">切换角色</el-button>
          <el-dropdown trigger="click" @command="onUserCommand">
            <span class="user-chip">
              <span class="avatar">{{ avatarText }}</span>
              {{ auth.displayName }}
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="password">修改密码</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="page-body">
        <router-view />
      </el-main>
    </el-container>

    <el-dialog v-model="roleDialog" title="切换本次会话激活角色" width="520px">
      <p class="dialog-tip">
        角色继承会自动生效；若角色间存在动态职责分离（DSD）约束，同一次会话只能激活其中一个。
      </p>
      <el-checkbox-group v-model="selectedRoles" class="role-options">
        <el-checkbox v-for="role in auth.assignedRoles" :key="role.code" :value="role.code" border>
          {{ role.name }}
          <span class="role-code">{{ role.code }}</span>
        </el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <el-button @click="roleDialog = false">取消</el-button>
        <el-button type="primary" :loading="switching" @click="applyRoles">应用并重新签发令牌</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="passwordDialog" title="修改密码" width="460px">
      <el-form :model="passwordForm" label-width="90px">
        <el-form-item label="原密码">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="passwordForm.newPassword" type="password" show-password placeholder="至少 10 位，含三类字符" />
        </el-form-item>
        <el-form-item label="确认密码">
          <el-input v-model="passwordForm.confirmPassword" type="password" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="passwordDialog = false">取消</el-button>
        <el-button type="primary" :loading="changingPassword" @click="submitPassword">确认修改</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from './stores/authStore'
import { changePassword } from './api/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const isPublic = computed(() => Boolean(route.meta.public))
const title = computed(() => route.meta.title || '对话学习')
const activeMenu = computed(() => (route.path.startsWith('/admin') ? route.path : route.path))
const avatarText = computed(() => (auth.displayName || 'U').slice(0, 1).toUpperCase())

const roleDialog = ref(false)
const selectedRoles = ref([])
const switching = ref(false)

const passwordDialog = ref(false)
const changingPassword = ref(false)
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

function openRoleDialog() {
  selectedRoles.value = [...auth.activeRoles]
  roleDialog.value = true
}

async function applyRoles() {
  if (!selectedRoles.value.length) {
    ElMessage.warning('请至少选择一个角色')
    return
  }
  switching.value = true
  try {
    await auth.switchActiveRoles(selectedRoles.value)
    roleDialog.value = false
    ElMessage.success('已重新签发会话凭证')
  } catch (error) {
    if (error.code === 40901) {
      ElMessage.warning(error.message || '角色组合违反动态职责分离约束')
    }
  } finally {
    switching.value = false
  }
}

async function onUserCommand(command) {
  if (command === 'password') {
    Object.assign(passwordForm, { oldPassword: '', newPassword: '', confirmPassword: '' })
    passwordDialog.value = true
    return
  }
  if (command === 'logout') {
    await ElMessageBox.confirm('退出后需要重新登录，是否继续？', '退出登录', { type: 'warning' })
    await auth.logout()
    router.push('/login')
  }
}

async function submitPassword() {
  if (passwordForm.newPassword !== passwordForm.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  changingPassword.value = true
  try {
    await changePassword({ ...passwordForm })
    passwordDialog.value = false
    ElMessage.success('密码已修改，请重新登录')
    await auth.logout()
    router.push('/login')
  } finally {
    changingPassword.value = false
  }
}
=======
  <a class="skip-link" href="#main-content">跳到主要内容</a>

  <div class="app-shell">
    <aside class="app-sidebar" aria-label="主导航">
      <router-link class="brand" to="/" aria-label="个性化学习首页">
        <span class="brand-mark" aria-hidden="true">学</span>
        <span class="brand-text">
          <strong>个性化学习</strong>
          <small>资源生成与学习路径</small>
        </span>
      </router-link>

      <nav class="app-nav">
        <router-link
          v-for="item in navItems"
          :key="item.path"
          :to="item.path"
          class="nav-item"
          :class="{ active: isActive(item) }"
          :aria-current="isActive(item) ? 'page' : undefined"
        >
          <span class="nav-label">{{ item.label }}</span>
          <span class="nav-desc">{{ item.desc }}</span>
        </router-link>
      </nav>

      <p class="sidebar-note">数据保存在本地服务，演示身份可随时切换</p>
    </aside>

    <div class="app-body">
      <header class="app-topbar">
        <el-button class="menu-toggle" aria-label="打开导航菜单" @click="drawer = true">
          <svg width="20" height="20" viewBox="0 0 20 20" aria-hidden="true" focusable="false">
            <path
              d="M3 5h14M3 10h14M3 15h14"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
            />
          </svg>
        </el-button>

        <nav class="breadcrumb" aria-label="面包屑">
          <router-link to="/">首页</router-link>
          <span aria-hidden="true">/</span>
          <span aria-current="page">{{ pageTitle }}</span>
        </nav>
      </header>

      <main id="main-content" class="app-main" tabindex="-1">
        <router-view />
      </main>
    </div>

    <el-drawer v-model="drawer" direction="ltr" size="280px" :with-header="false">
      <div class="drawer-inner">
        <router-link class="brand" to="/" aria-label="个性化学习首页">
          <span class="brand-mark" aria-hidden="true">学</span>
          <span class="brand-text">
            <strong>个性化学习</strong>
            <small>资源生成与学习路径</small>
          </span>
        </router-link>

        <nav class="app-nav" aria-label="主导航（移动端）">
          <router-link
            v-for="item in navItems"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: isActive(item) }"
            :aria-current="isActive(item) ? 'page' : undefined"
          >
            <span class="nav-label">{{ item.label }}</span>
            <span class="nav-desc">{{ item.desc }}</span>
          </router-link>
        </nav>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const drawer = ref(false)

const navItems = [
  { path: '/', label: '对话学习', desc: '画像构建与智能辅导' },
  { path: '/im', label: '班级聊天', desc: '课程群与私聊' },
  { path: '/resources', label: '学习资源', desc: '全文检索与多智能体生成' },
  { path: '/upload', label: '资料上传', desc: '大文件分片续传' },
  { path: '/path', label: '学习路径', desc: '知识图谱拓扑规划' },
  { path: '/dashboard', label: '效果评估', desc: '周评估与画像回写' },
  { path: '/logs', label: '日志控制台', desc: '运行观测与排障' }
]

const pageTitle = computed(() => route.meta.title || '个性化学习')

function isActive(item) {
  return item.path === '/' ? route.path === '/' : route.path.startsWith(item.path)
}

watch(
  () => route.fullPath,
  () => {
    drawer.value = false
  }
)
>>>>>>> dev-pg-homework
</script>

<style scoped>
.app-shell {
<<<<<<< HEAD
  height: 100vh;
  background: #f5f7fb;
}

.sidebar {
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #0f172a 0%, #111c33 60%, #0b1220 100%);
  color: #cbd5e1;
  border-right: 1px solid rgba(148, 163, 184, 0.12);
=======
  display: flex;
  min-height: 100vh;
  background: var(--color-bg);
}

.app-sidebar {
  position: sticky;
  top: 0;
  display: flex;
  flex: none;
  flex-direction: column;
  gap: var(--space-4);
  width: 248px;
  height: 100vh;
  padding: var(--space-3) var(--space-2);
  background: var(--color-surface);
  border-right: 1px solid var(--color-border-soft);
>>>>>>> dev-pg-homework
}

.brand {
  display: flex;
  align-items: center;
<<<<<<< HEAD
  gap: 12px;
  padding: 22px 20px 18px;
}

.brand-mark {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  font-weight: 800;
  color: #0b1220;
  background: linear-gradient(135deg, #7dd3fc, #a78bfa);
}

.brand-title {
  color: #f8fafc;
  font-weight: 700;
  font-size: 15px;
  letter-spacing: 0.5px;
}

.brand-sub {
  font-size: 11px;
  color: #94a3b8;
  margin-top: 2px;
}

.nav-menu {
  border-right: none;
  flex: 1;
  padding: 6px 10px;
}

.nav-menu :deep(.el-menu-item),
.nav-menu :deep(.el-sub-menu__title) {
  color: #cbd5e1;
  border-radius: 8px;
  margin: 4px 0;
  height: 42px;
}

.nav-menu :deep(.el-menu-item:hover),
.nav-menu :deep(.el-sub-menu__title:hover) {
  background: rgba(148, 163, 184, 0.12);
  color: #fff;
}

.nav-menu :deep(.el-menu-item.is-active) {
  background: linear-gradient(90deg, rgba(56, 189, 248, 0.22), rgba(167, 139, 250, 0.14));
  color: #fff;
}

.nav-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #64748b;
  margin-right: 10px;
}

.nav-dot.accent {
  background: #a78bfa;
}

.sidebar-footer {
  padding: 18px 20px;
  font-size: 11px;
  color: #64748b;
  border-top: 1px solid rgba(148, 163, 184, 0.12);
}

.sidebar-footer .muted {
  color: #475569;
  margin-top: 4px;
}

.main-wrap {
  min-width: 0;
}

.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e8edf5;
  height: 62px;
}

.page-title {
  font-size: 17px;
  font-weight: 700;
  color: #0f172a;
}

.top-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.role-tags {
  display: flex;
  gap: 4px;
  max-width: 360px;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.role-tag {
  border-color: #dbeafe;
  color: #1d4ed8;
  background: #eff6ff;
}

.switch-btn {
  color: #475569;
}

.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  color: #0f172a;
  font-size: 14px;
  padding: 6px 8px;
  border-radius: 8px;
}

.user-chip:hover {
  background: #f1f5f9;
}

.avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 12px;
  font-weight: 700;
  background: linear-gradient(135deg, #2563eb, #7c3aed);
}

.page-body {
  padding: 22px;
  overflow: auto;
}

.dialog-tip {
  color: #64748b;
  font-size: 13px;
  line-height: 1.7;
  margin-bottom: 14px;
}

.role-options {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}

.role-options :deep(.el-checkbox) {
  margin-right: 0;
  width: 100%;
}

.role-code {
  color: #94a3b8;
  font-size: 11px;
  margin-left: 8px;
=======
  gap: var(--space-2);
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius-md);
  color: var(--color-text);
  text-decoration: none;
}

.brand:hover {
  background: var(--color-surface-soft);
  color: var(--color-text);
}

.brand-mark {
  display: grid;
  flex: none;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-on-primary);
  font-weight: var(--font-weight-bold);
}

.brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.brand-text strong {
  font-size: var(--text-base);
}

.brand-text small {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.app-nav {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.nav-item {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-height: 44px;
  padding: var(--space-1) var(--space-2);
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  color: var(--color-text-secondary);
  text-decoration: none;
  transition: background 0.15s ease, border-color 0.15s ease;
}

.nav-item:hover {
  background: var(--color-surface-soft);
  color: var(--color-text);
}

.nav-item.active {
  background: var(--color-primary-soft);
  border-color: var(--color-primary-border);
  color: var(--color-primary-strong);
  box-shadow: inset 3px 0 0 var(--color-primary);
}

.nav-label {
  font-size: var(--text-sm);
  font-weight: var(--font-weight-semibold);
}

.nav-desc {
  margin-top: 4px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.nav-item.active .nav-desc {
  color: var(--color-primary-strong);
}

.sidebar-note {
  margin-top: auto;
  padding: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.app-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.app-topbar {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: var(--space-2);
  height: 56px;
  padding: 0 var(--space-4);
  background: var(--color-surface);
  border-bottom: 1px solid var(--color-border-soft);
}

.menu-toggle {
  display: none;
  min-width: 44px;
  min-height: 44px;
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.breadcrumb a {
  color: var(--color-text-secondary);
  text-decoration: none;
}

.breadcrumb a:hover {
  color: var(--color-primary);
  text-decoration: underline;
}

.breadcrumb [aria-current='page'] {
  color: var(--color-text);
  font-weight: var(--font-weight-semibold);
}

.app-main {
  width: 100%;
  max-width: 1440px;
  margin: 0 auto;
  padding: var(--space-4);
}

.app-main:focus {
  outline: none;
}

.drawer-inner {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding: var(--space-2);
}

@media (max-width: 1023px) {
  .app-sidebar {
    display: none;
  }

  .menu-toggle {
    display: inline-flex;
  }

  .app-topbar {
    padding: 0 var(--space-3);
  }

  .app-main {
    padding: var(--space-3);
  }
}

@media (max-width: 640px) {
  .app-main {
    padding: var(--space-2);
  }
>>>>>>> dev-pg-homework
}
</style>
