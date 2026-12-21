<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">学习路径</h1>
        <p class="page-subtitle">按知识图谱拓扑顺序规划步骤，并给出每一步的预估学习时长。</p>
      </div>
    </header>

    <el-card shadow="never">
      <template #header>个性化学习路径</template>
      <form class="path-form" @submit.prevent="handleGenerate">
        <div class="field">
          <label class="form-label required" for="path-target">学习目标</label>
          <el-input
            id="path-target"
            v-model="target"
            maxlength="80"
            placeholder="例如：递归、动态规划"
            :disabled="pathStore.loading"
            :class="{ 'is-invalid': targetError }"
            @input="targetError = ''"
          />
          <p v-if="targetError" class="form-error" role="alert">{{ targetError }}</p>
          <p v-else class="form-hint">系统会结合知识图谱与已生成资源，给出可执行的步骤顺序。</p>
        </div>
        <el-button
          type="primary"
          native-type="submit"
          :loading="pathStore.loading"
          :disabled="pathStore.loading || !target.trim()"
        >
          生成路径
        </el-button>
      </form>
    </el-card>

    <el-card shadow="never">
      <template #header>路径步骤</template>
      <StatePanel
        v-if="pathStore.loading"
        state="loading"
        description="正在规划学习路径…"
      />
      <StatePanel
        v-else-if="pathStore.error"
        state="error"
        title="路径生成失败"
        :description="pathStore.error"
        @retry="pathStore.retry"
      />
      <StatePanel
        v-else-if="!pathStore.steps.length"
        state="empty"
        title="尚未生成学习路径"
        description="输入一个学习目标，生成按依赖关系排序的步骤。"
      >
        <template #action>
          <el-button type="primary" @click="focusTarget">填写学习目标</el-button>
        </template>
      </StatePanel>
      <template v-else>
        <PathTimeline :steps="normalizedSteps" @node-done="handleNodeDone" />
        <p v-if="totalMinutes" class="total-time">
          预估总时长：<strong>{{ totalMinutes }}</strong> 分钟
        </p>
      </template>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { usePathStore } from '../../stores/pathStore'
import PathTimeline from '../../components/PathTimeline.vue'
import StatePanel from '../../components/StatePanel.vue'

const pathStore = usePathStore()
const target = ref('')
const targetError = ref('')

const normalizedSteps = computed(() =>
  pathStore.steps.map((step) =>
    typeof step === 'string' ? { topic: step, status: 'AVAILABLE' } : step
  )
)

const totalMinutes = computed(() =>
  Object.values(pathStore.estimatedMinutes).reduce((sum, value) => sum + value, 0)
)

function handleGenerate() {
  const value = target.value.trim()
  if (!value) {
    targetError.value = '请输入学习目标'
    focusTarget()
    return
  }
  targetError.value = ''
  pathStore.generate(value)
}

function focusTarget() {
  document.getElementById('path-target')?.focus()
}

async function handleNodeDone(step) {
  try {
    await pathStore.completeNode(step)
    ElMessage.success(`节点「${step.topic}」已完成`)
  } catch (e) {
    ElMessage.error(e?.userMessage || e?.message || '节点完成失败')
  }
}

onMounted(() => pathStore.loadCurrent())
</script>

<style scoped>
.path-form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: var(--space-2);
}

.path-form .field {
  flex: 1 1 320px;
  min-width: 240px;
}

.path-form :deep(.el-button) {
  /* 触屏可点区域下限 44×44 */
  min-width: 44px;
  min-height: 44px;
}

.is-invalid :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--color-danger) inset;
}

.total-time {
  margin-top: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.total-time strong {
  color: var(--color-text);
}

@media (max-width: 640px) {
  .path-form :deep(.el-button) {
    width: 100%;
  }
}
</style>
