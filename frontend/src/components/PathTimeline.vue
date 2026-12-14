<template>
  <div class="path-timeline">
    <el-timeline>
      <el-timeline-item
        v-for="(step, i) in steps"
        :key="i"
        :type="statusType(step.status)"
        :hollow="step.status !== 'DONE'"
        :timestamp="step.estimatedTime || ''"
        placement="top"
      >
        <div class="step-content">
          <span class="step-name">{{ step.topic || step }}</span>
          <el-tag v-if="step.status" :type="statusType(step.status)" size="small">
            {{ step.status }}
          </el-tag>
          <el-button
            v-if="step.status === 'AVAILABLE' && step.id"
            type="primary"
            size="small"
            plain
            @click="$emit('node-done', step)"
          >
            标记完成
          </el-button>
        </div>
        <div v-if="step.resources?.length" class="step-resources">
          <span class="resources-label">学习资源</span>
          <router-link
            v-for="resource in step.resources"
            :key="resource.id"
            :to="{ path: '/resources', query: { open: String(resource.id) } }"
            class="resource-link"
            :class="{ 'video-resource': resource.type === 'VIDEO_SCRIPT' }"
            :title="`打开「${resource.topic}」的${typeLabel(resource.type)}`"
          >
            <span v-if="resource.type === 'VIDEO_SCRIPT'" class="video-mark">▶</span>
            {{ typeLabel(resource.type) }}
            <span class="resource-topic">{{ resource.topic }}</span>
          </router-link>
        </div>
        <div v-else class="step-resources step-resources-empty">
          <span class="resources-label">学习资源</span>
          <router-link
            :to="{ path: '/resources', query: { keyword: step.topic } }"
            class="resource-link"
          >
            去生成/查找「{{ step.topic }}」资源
          </router-link>
        </div>
      </el-timeline-item>
    </el-timeline>
    <el-empty v-if="!steps.length" description="尚未生成学习路径" />
  </div>
</template>

<script setup>
defineProps({
  steps: { type: Array, default: () => [] }
})

defineEmits(['node-done'])

function statusType(status) {
  const map = { DONE: 'success', AVAILABLE: 'primary', LOCKED: 'info', RUNNING: 'warning' }
  return map[status] || 'info'
}

const TYPE_LABELS = {
  DOC: '课程文档',
  MINDMAP: '思维导图',
  QUIZ: '题库',
  READING: '拓展阅读',
  VIDEO_SCRIPT: '视频脚本',
  CODE: '代码案例'
}

function typeLabel(type) {
  return TYPE_LABELS[type] || type || '学习资源'
}
</script>

<style scoped>
.step-content { display: flex; align-items: center; gap: 8px; }
.step-name { font-weight: var(--font-weight-medium); }

.step-resources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}

.resources-label {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.resource-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border: 1px solid var(--color-border-soft);
  border-radius: 999px;
  background: var(--color-surface-soft);
  color: var(--color-primary);
  font-size: var(--text-xs);
  line-height: 1.6;
  text-decoration: none;
  transition: border-color 0.15s ease, background 0.15s ease;
}

.resource-link:hover {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
}

.resource-link.video-resource {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
  font-weight: var(--font-weight-semibold);
}

.video-mark {
  font-size: 10px;
}

.resource-topic {
  color: var(--color-text-secondary);
  font-weight: var(--font-weight-regular);
}

.step-resources-empty {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>