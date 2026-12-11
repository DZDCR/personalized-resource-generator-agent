<template>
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
</script>

<style scoped>
.app-shell {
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
}

.brand {
  display: flex;
  align-items: center;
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
}
</style>
