<template>
  <div class="state-panel" :class="`state-${state}`" role="status" aria-live="polite">
    <template v-if="state === 'loading'">
      <el-skeleton :rows="4" animated />
      <p class="state-text">{{ description || '正在加载，请稍候…' }}</p>
    </template>

    <template v-else-if="state === 'error'">
      <div class="state-icon" aria-hidden="true">!</div>
      <h3 class="state-title">{{ title || '加载失败' }}</h3>
      <p class="state-text">{{ description || '网络或服务暂时不可用，请稍后重试。' }}</p>
      <el-button type="primary" @click="$emit('retry')">重试</el-button>
    </template>

    <template v-else-if="state === 'empty'">
      <div class="state-icon" aria-hidden="true">○</div>
      <h3 class="state-title">{{ title || '暂无数据' }}</h3>
      <p v-if="description" class="state-text">{{ description }}</p>
      <slot name="action" />
    </template>

    <slot v-else />
  </div>
</template>

<script setup>
defineProps({
  state: {
    type: String,
    required: true,
    validator: (value) => ['loading', 'error', 'empty', 'ready'].includes(value)
  },
  title: { type: String, default: '' },
  description: { type: String, default: '' }
})

defineEmits(['retry'])
</script>

<style scoped>
.state-panel {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-2);
  padding: var(--space-5) var(--space-3);
  text-align: center;
}

.state-loading {
  align-items: stretch;
  text-align: left;
}

.state-loading :deep(.el-skeleton) {
  width: 100%;
}

.state-icon {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: var(--color-danger-soft);
  color: var(--color-danger);
  font-size: var(--text-lg);
  font-weight: var(--font-weight-bold);
}

.state-empty .state-icon {
  background: var(--color-surface-soft);
  color: var(--color-text-muted);
}

.state-title {
  font-size: var(--text-base);
}

.state-text {
  max-width: 520px;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.state-loading .state-text {
  margin-top: var(--space-1);
  text-align: center;
}
</style>
