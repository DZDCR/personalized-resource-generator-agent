<template>
<<<<<<< HEAD
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">页面不存在</h1>
        <p class="page-subtitle">链接可能已失效，或地址输入有误。</p>
      </div>
    </header>

    <el-card shadow="never">
      <StatePanel
        state="empty"
        title="没有找到这个页面"
        :description="`路径 ${path} 不存在。可以回到首页，或返回上一页继续浏览。`"
      >
        <template #action>
          <div class="not-found-actions">
            <el-button type="primary" @click="goHome">返回首页</el-button>
            <el-button @click="goBack">返回上一页</el-button>
          </div>
        </template>
      </StatePanel>
    </el-card>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import StatePanel from '../components/StatePanel.vue'

const route = useRoute()
const router = useRouter()

const path = computed(() => route.fullPath)

function goHome() {
  router.push('/')
}

function goBack() {
  if (window.history.state?.back) {
    router.back()
  } else {
    router.push('/')
  }
}
</script>

<style scoped>
.not-found-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: var(--space-2);
}
</style>
=======
  <div style="text-align:center;padding-top:120px;">
    <h1>404</h1>
    <p>该页面暂未开发或者访问路径错误</p>
    <button @click="$router.push('/')" style="margin-top:20px;padding:8px 16px;">
      返回首页
    </button>
  </div>
</template>
>>>>>>> feat/update-code
