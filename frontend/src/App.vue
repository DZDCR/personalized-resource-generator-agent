<template>
  <router-view v-if="isPublic" />

  <el-container v-else class="layout">
    <el-aside width="220px" class="aside">
      <div class="brand">
        <div class="brand-mark">AI</div>
        <div>
          <div class="brand-title">个性化学习</div>
          <div class="brand-sub">多智能体平台</div>
        </div>
      </div>
      <el-menu :default-active="$route.path" router class="nav-menu">
        <el-menu-item index="/">对话学习</el-menu-item>
        <el-menu-item index="/im">班级聊天</el-menu-item>
        <el-menu-item index="/resources">学习资源</el-menu-item>
        <el-menu-item index="/upload">资料上传</el-menu-item>
        <el-menu-item index="/path">学习路径</el-menu-item>
        <el-menu-item index="/dashboard">效果评估</el-menu-item>
        <el-menu-item index="/logs">日志控制台</el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <div class="page-title">{{ title }}</div>
        <div class="header-right">
          <el-tag v-for="code in auth.activeRoles" :key="code" size="small" effect="plain" class="role-tag">
            {{ auth.roleNameByCode[code] || code }}
          </el-tag>
          <el-dropdown trigger="click" @command="onUserCommand">
            <span class="user-chip">
              <span class="avatar">{{ avatarText }}</span>
              <span class="user-name">{{ auth.displayName }}</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ auth.user?.username }}</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useAuthStore } from './stores/authStore'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const isPublic = computed(() => Boolean(route.meta.public))
const title = computed(() => route.meta.title || '对话学习')
const avatarText = computed(() => (auth.displayName || 'U').slice(0, 1).toUpperCase())

async function onUserCommand(command) {
  if (command !== 'logout') {
    return
  }
  await ElMessageBox.confirm('退出后需要重新登录，是否继续？', '退出登录', { type: 'warning' })
  await auth.logout()
  router.push('/login')
}
</script>

<style>
.layout { height: 100vh; }
.aside { border-right: 1px solid #eee; display: flex; flex-direction: column; }
.brand { display: flex; align-items: center; gap: 10px; padding: 18px 20px 14px; }
.brand-mark {
  width: 34px; height: 34px; border-radius: 9px; display: grid; place-items: center;
  font-weight: 800; color: #0b1220; background: linear-gradient(135deg, #7dd3fc, #a78bfa);
}
.brand-title { font-weight: 700; font-size: 15px; color: #0f172a; }
.brand-sub { font-size: 11px; color: #94a3b8; margin-top: 2px; }
.nav-menu { border-right: none; flex: 1; }
.header {
  display: flex; align-items: center; justify-content: space-between;
  background: #fff; border-bottom: 1px solid #eee; height: 56px;
}
.page-title { font-size: 16px; font-weight: 600; color: #0f172a; }
.header-right { display: flex; align-items: center; gap: 8px; }
.role-tag { border-color: #dbeafe; color: #1d4ed8; background: #eff6ff; }
.user-chip {
  display: inline-flex; align-items: center; gap: 8px; cursor: pointer;
  color: #0f172a; font-size: 14px; padding: 5px 8px; border-radius: 8px;
}
.user-chip:hover { background: #f1f5f9; }
.avatar {
  width: 28px; height: 28px; border-radius: 50%; display: grid; place-items: center;
  color: #fff; font-size: 12px; font-weight: 700; background: linear-gradient(135deg, #2563eb, #7c3aed);
}
.main { padding: 22px; overflow: auto; }
</style>
