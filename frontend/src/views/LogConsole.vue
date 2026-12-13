<template>
  <div class="log-center">
    <el-tabs v-model="activeTab" class="log-tabs">
      <el-tab-pane label="系统日志" name="system" lazy>
        <SystemLogPanel />
      </el-tab-pane>
      <el-tab-pane label="登录日志" name="login" lazy>
        <AuditLogPanel category="LOGIN" />
      </el-tab-pane>
      <el-tab-pane label="操作日志" name="operation" lazy>
        <AuditLogPanel category="OPERATION" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import SystemLogPanel from '../components/SystemLogPanel.vue'
import AuditLogPanel from '../components/AuditLogPanel.vue'

// 默认落在系统日志：这里承载框架的实时流与演示按钮，是日志中心的主入口
const activeTab = ref('system')
</script>

<style scoped>
.log-center {
  display: flex;
  flex-direction: column;
}

.log-tabs :deep(.el-tabs__header) {
  margin-bottom: 12px;
}

.log-tabs :deep(.el-tabs__item) {
  font-size: 14px;
}
</style>
