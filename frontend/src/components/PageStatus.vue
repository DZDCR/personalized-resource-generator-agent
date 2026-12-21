<template>
    <div class="page-status">
        <div v-if="status === 'loading'" class="status-item">
            数据加载中，请稍候...
        </div>
        <div v-else-if="status === 'empty'" class="status-item">
            <p>暂无数据</p>
            <slot name="emptyBtn"></slot>
        </div>
        <div v-else-if="status === 'error'" class="status-item">
            <p>数据加载失败</p>
            <button @click="$emit('retry')">点击重试</button>
        </div>
        <div v-else>
            <slot></slot>
        </div>
    </div>
</template>

<script setup>
defineProps({
  status: {
    type: String,
    required: true,
    validator: (v) => ['loading','empty','error','normal'].includes(v)
  }
})
defineEmits(['retry'])
</script>

<style scoped>
    .page-status {
        padding: var(--space-3);
    }

    .status-item {
        text-align: center;
        padding: var(--space-4);
        color: var(--color-text-secondary);
    }
</style>
