<!-- 实时推荐：Kafka 学习行为事件驱动，读路径为 Redis 缓存 rec:user:{id} -->
<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">个性化推荐</h1>
        <p class="page-subtitle">
          学习行为经 Kafka（learning.event）进入实时兴趣窗口，按主题 / 知识点 / 难度加权并带时间衰减后召回排序。
        </p>
      </div>
      <div class="header-actions">
        <span class="student-chip">学生 #{{ auth.studentId || '-' }}</span>
        <el-button size="small" :loading="loading" @click="load(false)">查看推荐</el-button>
        <el-button size="small" type="primary" :loading="refreshing" @click="load(true)">重新计算</el-button>
      </div>
    </header>

    <el-alert
      v-if="data && data.degraded"
      type="warning"
      show-icon
      :closable="false"
      :title="data.kafkaAvailable ? '推荐已降级' : 'Kafka 不可用，推荐已降级'"
      :description="data.message"
    />
    <el-alert
      v-else-if="data && data.source === 'cold_start'"
      type="info"
      show-icon
      :closable="false"
      title="冷启动推荐"
      :description="data.message"
    />
    <el-alert
      v-else-if="data && data.source === 'profile_fallback'"
      type="info"
      show-icon
      :closable="false"
      title="已结合画像补充推荐"
      :description="data.message"
    />
    <el-alert
      v-else-if="data && data.message"
      type="success"
      show-icon
      :closable="false"
      title="推荐已按最新行为计算"
      :description="data.message"
    />

    <el-card shadow="never" class="interest-card">
      <div class="card-head">
        <span>当前兴趣窗口</span>
        <span class="card-meta">
          {{ data ? `生成于 ${formatTime(data.generatedAt)} · 来源 ${sourceLabel(data.source)}` : '尚未加载' }}
        </span>
      </div>
      <div v-if="interests.length" class="interest-tags">
        <el-tag
          v-for="item in interests"
          :key="item.kind + item.name"
          size="small"
          :type="tagType(item.kind)"
          effect="plain"
        >
          {{ kindLabel(item.kind) }}：{{ item.name }} · {{ item.score }}
        </el-tag>
      </div>
      <p v-else class="empty-tip">
        兴趣窗口为空。打开或完成一个资源、提交一次练习、向智能辅导提一个问题，都会即时写入这里。
      </p>
    </el-card>

    <StatePanel v-if="loading" state="loading" description="正在读取推荐…" />
    <StatePanel
      v-else-if="error"
      state="error"
      title="推荐加载失败"
      :description="error"
      @retry="load(false)"
    />
    <StatePanel
      v-else-if="!items.length"
      state="empty"
      title="暂无推荐结果"
      :description="data?.message || '还没有足够的学习行为信号，先去资源页打开一个资源。'"
    >
      <template #action>
        <el-button type="primary" @click="$router.push('/resources')">去学习资源</el-button>
      </template>
    </StatePanel>

    <div v-else class="rec-list">
      <el-card v-for="(item, index) in items" :key="item.resourceId" shadow="hover" class="rec-card">
        <div class="rec-head">
          <span class="rec-rank">{{ index + 1 }}</span>
          <span class="rec-topic">{{ item.topic }}</span>
          <el-tag size="small" :type="typeTag(item.type)">{{ typeLabel(item.type) }}</el-tag>
          <el-tag v-if="item.difficulty" size="small" effect="plain">{{ difficultyLabel(item.difficulty) }}</el-tag>
          <span class="rec-score">得分 {{ item.score }}</span>
        </div>
        <p class="rec-reason">命中信号：{{ item.reason || '—' }}</p>
        <div class="rec-foot">
          <span class="rec-meta">资源 #{{ item.resourceId }} · {{ formatTime(item.createdAt) }}</span>
          <div>
            <el-button text size="small" @click="openResource(item)">去查看</el-button>
            <el-button text size="small" type="danger" @click="notInterested(item)">不感兴趣</el-button>
          </div>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getRecommendations,
  recordLearningEvent,
  refreshRecommendations,
  submitRecommendationFeedback
} from '../../api'
import { useAuthStore } from '../../stores/authStore'
import StatePanel from '../../components/StatePanel.vue'

const auth = useAuthStore()
const router = useRouter()
const data = ref(null)
const loading = ref(false)
const refreshing = ref(false)
const error = ref('')

const items = computed(() => data.value?.items || [])
const interests = computed(() => data.value?.interests || [])

const KIND_LABELS = { topic: '主题', kp: '知识点', diff: '难度', type: '类型' }
const TYPE_LABELS = {
  DOC: '课程文档',
  MINDMAP: '思维导图',
  QUIZ: '题库',
  READING: '拓展阅读',
  VIDEO_SCRIPT: '视频脚本',
  CODE: '代码案例'
}
const DIFFICULTY_LABELS = { easy: '入门', medium: '进阶', hard: '挑战' }
const SOURCE_LABELS = {
  cache: 'Redis 缓存',
  recompute: '实时重算',
  profile_fallback: '画像召回',
  cold_start: '冷启动',
  empty: '无数据'
}

function kindLabel(kind) {
  return KIND_LABELS[kind] || kind
}

function tagType(kind) {
  return kind === 'topic' ? 'primary' : kind === 'kp' ? 'success' : kind === 'diff' ? 'warning' : 'info'
}

function typeLabel(type) {
  return TYPE_LABELS[type] || type || '资源'
}

function typeTag(type) {
  // 未知类型返回 undefined，交给 el-tag 用默认样式，避免 type="" 的告警
  return { MINDMAP: 'success', QUIZ: 'warning', READING: 'info', VIDEO_SCRIPT: 'danger', CODE: 'primary' }[type]
}

function difficultyLabel(difficulty) {
  return DIFFICULTY_LABELS[difficulty] || difficulty
}

function sourceLabel(source) {
  return SOURCE_LABELS[source] || source || '-'
}

function formatTime(value) {
  if (!value) return '-'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleString('zh-CN')
}

async function load(force) {
  const id = auth.studentId
  if (!id) {
    ElMessage.warning('当前账号未绑定学生档案')
    return
  }
  error.value = ''
  if (force) refreshing.value = true
  else loading.value = true
  try {
    const res = force ? await refreshRecommendations(id) : await getRecommendations(id)
    data.value = res.data || null
    if (force) ElMessage.success('已按当前兴趣窗口重新计算')
  } catch (e) {
    // 后端保证 200 + degraded；走到这里说明网络或网关层失败
    error.value = e?.userMessage || e?.message || '推荐加载失败'
    data.value = null
  } finally {
    loading.value = false
    refreshing.value = false
  }
}

/** 点击推荐卡：上报 recommendation_click，并带 open 参数直接打开对应资源详情 */
function openResource(item) {
  if (!auth.studentId) return
  recordLearningEvent(auth.studentId, 'recommendation_click', {
    resourceId: item.resourceId,
    topic: item.topic,
    resourceType: item.type,
    difficulty: item.difficulty
  }).catch(() => {})
  // 带 open 参数让资源页直接打开该资源的详情弹窗，避免用户再手动搜索、点击一次。
  router.push({ path: '/resources', query: { keyword: item.topic, open: String(item.resourceId) } })
}

/** 负反馈：后端写入 Redis 并立即重算推荐列表 */
async function notInterested(item) {
  if (!auth.studentId) return
  try {
    const res = await submitRecommendationFeedback(auth.studentId, item.resourceId)
    data.value = res.data
    ElMessage.success('已记录「不感兴趣」，7 天内不再推荐该资源')
  } catch (e) {
    ElMessage.error(e?.userMessage || e?.message || '反馈提交失败')
  }
}

onMounted(() => load(false))
</script>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
  flex-wrap: wrap;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.student-chip {
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.interest-card {
  margin-bottom: var(--space-3);
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-size: var(--text-sm);
  font-weight: var(--font-weight-semibold);
  margin-bottom: var(--space-2);
}

.card-meta {
  font-size: var(--text-xs);
  font-weight: var(--font-weight-regular);
  color: var(--color-text-muted);
}

.interest-tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.empty-tip {
  font-size: var(--text-sm);
  color: var(--color-text-muted);
  line-height: 1.8;
}

.rec-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.rec-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
}

.rec-rank {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: var(--text-xs);
  font-weight: var(--font-weight-bold);
}

.rec-topic {
  font-size: var(--text-base);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
}

.rec-score {
  margin-left: auto;
  font-size: var(--text-xs);
  color: var(--color-text-muted);
  font-variant-numeric: tabular-nums;
}

.rec-reason {
  margin-top: var(--space-2);
  font-size: var(--text-sm);
  color: var(--color-text-secondary);
}

.rec-foot {
  margin-top: var(--space-2);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.rec-meta {
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

:deep(.el-alert) {
  margin-bottom: var(--space-2);
}
</style>
