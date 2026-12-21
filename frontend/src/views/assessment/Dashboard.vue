<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">效果评估</h1>
        <p class="page-subtitle">周评估汇总知识掌握、学习投入、效率与成长四个维度，并回写学习画像。</p>
      </div>
    </header>

    <el-card shadow="never">
      <template #header>
        <div class="card-head">
          <span>综合得分</span>
          <el-button
            type="primary"
            :loading="assessmentStore.loading"
            :disabled="assessmentStore.loading"
            @click="assessmentStore.load"
          >
            刷新评估
          </el-button>
        </div>
      </template>

      <StatePanel
        v-if="assessmentStore.loading"
        state="loading"
        description="正在加载评估报告…"
      />
      <StatePanel
        v-else-if="assessmentStore.error"
        state="error"
        title="评估加载失败"
        :description="assessmentStore.error"
        @retry="assessmentStore.load"
      />
      <StatePanel
        v-else-if="!assessmentStore.report"
        state="empty"
        title="暂无评估数据"
        description="完成一次周评估后，这里会显示维度得分与报告。"
      >
        <template #action>
          <el-button type="primary" @click="assessmentStore.load">立即加载</el-button>
        </template>
      </StatePanel>

      <template v-else>
        <div class="score-row">
          <span class="score-label">综合得分</span>
          <el-tag type="success" size="large">{{ assessmentStore.report.scoreTotal ?? '-' }}</el-tag>
        </div>

        <el-row :gutter="16" class="dimension-grid">
          <el-col
            v-for="item in dimensions"
            :key="item.label"
            :xs="24"
            :sm="12"
            :md="6"
            class="dimension-col"
          >
            <el-card shadow="hover" class="dimension-card">
              <div class="dimension-value">{{ item.value }}</div>
              <div class="dimension-label">{{ item.label }}</div>
              <el-progress
                :percentage="item.value"
                :color="item.color"
                :show-text="false"
                :stroke-width="8"
              />
            </el-card>
          </el-col>
        </el-row>

        <section class="report">
          <h3 class="section-title">评估报告</h3>
          <p class="report-text">{{ assessmentStore.report.report || '暂无报告正文' }}</p>
        </section>
      </template>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { useAssessmentStore } from '../../stores/assessmentStore'
import StatePanel from '../../components/StatePanel.vue'

const assessmentStore = useAssessmentStore()

const dimensions = computed(() => {
  const data = assessmentStore.report?.dimensions || {}
  return [
    { label: '知识掌握', value: data.knowledge ?? 0, color: 'var(--color-success)' },
    { label: '学习投入', value: data.effort ?? 0, color: 'var(--color-primary)' },
    { label: '学习效率', value: data.efficiency ?? 0, color: 'var(--color-warning)' },
    { label: '能力成长', value: data.growth ?? 0, color: 'var(--color-danger)' }
  ]
})

onMounted(() => {
  assessmentStore.load()
})
</script>

<style scoped>
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.score-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.score-label {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.dimension-grid {
  margin-top: var(--space-3);
}

.dimension-col {
  margin-bottom: var(--space-2);
}

.dimension-card {
  text-align: center;
}

.dimension-value {
  color: var(--color-primary);
  font-size: var(--text-xl);
  font-weight: var(--font-weight-bold);
  line-height: 1.2;
}

.dimension-label {
  margin: var(--space-1) 0 var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.report {
  margin-top: var(--space-3);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border-soft);
}

.report-text {
  margin-top: var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  line-height: 1.8;
  white-space: pre-wrap;
}
</style>
