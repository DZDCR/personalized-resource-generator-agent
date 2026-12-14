<!-- 运维数据大屏：RabbitMQ 队列指标 + 限流指标（SSE 实时推送 + MySQL 历史趋势） -->
<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">消息队列监控大屏</h1>
        <p class="page-subtitle">
          采样结果每 {{ sampleIntervalText }} 由后端定时落库并经 SSE 推送；趋势曲线读取历史采样，不走 HTTP 轮询。
        </p>
      </div>
      <div class="header-actions">
        <span class="stream-state" :class="streamState">
          <i class="dot" />{{ streamStateText }}
        </span>
        <el-select v-model="rangeMinutes" size="small" class="range-select" @change="reloadHistory">
          <el-option :value="5" label="最近 5 分钟" />
          <el-option :value="30" label="最近 30 分钟" />
          <el-option :value="120" label="最近 2 小时" />
        </el-select>
        <el-button size="small" :loading="historyLoading" @click="reloadHistory">刷新趋势</el-button>
      </div>
    </header>

    <!-- 数据可信度提示：断流、降级、未入库都要说清楚，不能假装有数据 -->
    <el-alert
      v-if="streamState !== 'open'"
      type="error"
      show-icon
      :closable="false"
      title="实时推送已断开"
      :description="`页面上的实时值停留在 ${lastSampleText}，不会再自动刷新。浏览器会自动重连，也可手动刷新页面。`"
    />
    <el-alert
      v-if="live && live.managementAvailable === false"
      type="warning"
      show-icon
      :closable="false"
      title="RabbitMQ Management API 不可用，队列数据已降级"
      description="当前 ready / consumers 来自 AmqpAdmin，收发速率与未确认数无法获取（显示为 0）。这不是「没有流量」。"
    />
    <el-alert
      v-if="live && live.persisted === false"
      type="warning"
      show-icon
      :closable="false"
      title="本次采样未能入库"
      description="实时卡片仍是最新值，但趋势曲线不会新增点（请检查 MySQL 连接）。"
    />
    <el-alert
      v-if="!live && history.hasData === false && !historyError"
      type="info"
      show-icon
      :closable="false"
      title="还没有采样数据"
      :description="`后端采样间隔 ${sampleIntervalText}，稍等片刻会自动出现第一个点；若长时间为空，请检查 /api/ops/mq/metrics 是否有返回。`"
    />
    <el-alert
      v-if="historyError"
      type="error"
      show-icon
      :closable="false"
      title="历史趋势读取失败"
      :description="historyError"
    />

    <!-- 队列当前状态 -->
    <el-row :gutter="16" class="stat-row">
      <el-col v-for="queue in queueCards" :key="queue.key" :xs="24" :sm="12" :md="8">
        <el-card shadow="never" class="stat-card">
          <div class="stat-head">
            <span class="stat-title">{{ queue.title }}</span>
            <el-tag v-if="queue.available === false" size="small" type="warning">降级</el-tag>
            <el-tag v-else-if="queue.available" size="small" type="success">正常</el-tag>
            <el-tag v-else size="small" type="info">无数据</el-tag>
          </div>
          <div class="stat-main">
            <span class="stat-value">{{ queue.ready }}</span>
            <span class="stat-unit">条积压</span>
          </div>
          <div class="stat-grid">
            <div><span class="stat-label">未确认</span><b>{{ queue.unacked }}</b></div>
            <div><span class="stat-label">消费者</span><b>{{ queue.consumers }}</b></div>
            <div><span class="stat-label">入队/秒</span><b>{{ queue.publishRate }}</b></div>
            <div><span class="stat-label">投递/秒</span><b>{{ queue.deliverRate }}</b></div>
          </div>
          <p class="stat-name">{{ queue.name }}</p>
        </el-card>
      </el-col>
    </el-row>

    <!-- 任务计数 + 限流 -->
    <el-row :gutter="16" class="stat-row">
      <el-col :xs="24" :md="12">
        <el-card shadow="never" class="stat-card">
          <div class="stat-head">
            <span class="stat-title">任务计数（累计）</span>
            <el-tag v-if="!live" size="small" type="info">无实时数据</el-tag>
          </div>
          <div class="counter-row">
            <div class="counter"><span class="counter-value">{{ counters.submitted }}</span><span class="stat-label">提交</span></div>
            <div class="counter"><span class="counter-value success">{{ counters.done }}</span><span class="stat-label">完成</span></div>
            <div class="counter"><span class="counter-value danger">{{ counters.failed }}</span><span class="stat-label">失败</span></div>
            <div class="counter"><span class="counter-value">{{ successRate }}%</span><span class="stat-label">成功率</span></div>
          </div>
          <p class="stat-name">重试队列 {{ queueOf('retry').ready }} 条 · 死信队列 {{ queueOf('deadLetter').ready }} 条</p>
        </el-card>
      </el-col>
      <el-col :xs="24" :md="12">
        <el-card shadow="never" class="stat-card">
          <div class="stat-head">
            <span class="stat-title">接口限流（Redis 令牌桶）</span>
            <el-tag v-if="!rateLimit" size="small" type="warning">指标不可用</el-tag>
            <el-tag v-else-if="!rateLimit.bucket.active" size="small" type="info">桶未创建</el-tag>
            <el-tag v-else size="small" type="success">采样</el-tag>
          </div>
          <template v-if="rateLimit">
            <!-- 令牌桶填充：直观看「还剩多少突发余量」 -->
            <div class="bucket-row">
              <span class="stat-label">桶填充</span>
              <el-progress
                :percentage="bucketFillPercent"
                :stroke-width="10"
                :color="bucketFillPercent > 90 ? 'var(--color-warning)' : 'var(--color-primary)'"
              />
              <span class="bucket-fill-text">{{ rateLimit.bucket.tokens }} / {{ rateLimit.bucket.capacity }}</span>
            </div>
            <div class="counter-row">
              <div class="counter"><span class="counter-value">{{ rateLimit.bucket.tokens }}</span><span class="stat-label">剩余令牌</span></div>
              <div class="counter"><span class="counter-value success">{{ rateLimit.stats.allowed }}</span><span class="stat-label">放行</span></div>
              <div class="counter"><span class="counter-value danger">{{ rateLimit.stats.denied }}</span><span class="stat-label">拒绝</span></div>
              <div class="counter"><span class="counter-value">{{ rejectRate }}%</span><span class="stat-label">拒绝率</span></div>
            </div>
            <!-- 网关限流参数：稳态 QPS / 突发上限 / 单次消耗 -->
            <div class="param-grid">
              <div><span class="stat-label">稳态补充</span><b>{{ rateLimit.gateway.replenishRate }} 令牌/秒</b></div>
              <div><span class="stat-label">突发上限</span><b>{{ rateLimit.gateway.burstCapacity }}</b></div>
              <div><span class="stat-label">单次消耗</span><b>{{ rateLimit.gateway.requestedTokens }} 令牌</b></div>
              <div><span class="stat-label">key 存活</span><b>{{ rateLimit.bucket.ttlSeconds }}s</b></div>
            </div>
            <p class="stat-name">
              {{ rateLimit.gateway.algorithm }} · {{ rateLimit.gateway.keyResolver }}<br />
              {{ rateLimit.bucket.key }}
            </p>
          </template>
          <p v-else class="stat-name">限流指标读取失败（Redis 可能不可用），不影响队列数据。</p>
        </el-card>
      </el-col>
    </el-row>

    <!-- 学习指标：复用同一套「采集→落库→SSE→展示」框架，数据来自 learning_events / quiz_records -->
    <el-row :gutter="16" class="stat-row">
      <el-col v-for="metric in learningCards" :key="metric.key" :xs="24" :sm="12" :md="6">
        <el-card shadow="never" class="stat-card">
          <div class="stat-head">
            <span class="stat-title">{{ metric.title }}</span>
            <el-tag v-if="!learning" size="small" type="info">无实时数据</el-tag>
            <el-tag v-else size="small" type="success">实时</el-tag>
          </div>
          <div class="stat-main">
            <span class="stat-value">{{ metric.value }}</span>
            <span class="stat-unit">{{ metric.unit }}</span>
          </div>
          <p class="stat-name">{{ metric.hint }}</p>
        </el-card>
      </el-col>
    </el-row>

    <!-- 趋势曲线：SVG 绘制，不引额外图表依赖 -->
    <el-card shadow="never" class="chart-card">
      <div class="card-head">
        <span>主队列收发速率（条/秒）</span>
        <span class="chart-meta">{{ chartMeta }}</span>
      </div>
      <div v-if="!trendPoints.length" class="chart-empty">
        区间内没有采样点。采样开启后约 {{ sampleIntervalText }} 出现第一个点。
      </div>
      <svg v-else class="chart" viewBox="0 0 640 180" preserveAspectRatio="none" role="img" aria-label="收发速率趋势">
        <line v-for="line in gridLines" :key="line.y" :x1="0" :y1="line.y" :x2="640" :y2="line.y" class="grid" />
        <polyline :points="pathFor('publishRate')" class="line publish" />
        <polyline :points="pathFor('deliverRate')" class="line deliver" />
      </svg>
      <div v-if="trendPoints.length" class="legend">
        <span><i class="legend-dot publish" />入队速率</span>
        <span><i class="legend-dot deliver" />投递速率</span>
        <span class="chart-range">{{ rangeText }}</span>
      </div>
    </el-card>

    <el-card shadow="never" class="chart-card">
      <div class="card-head">
        <span>积压量趋势（条）</span>
        <span class="chart-meta">主队列 / 重试 / 死信</span>
      </div>
      <div v-if="!trendPoints.length && !retryPoints.length && !dlqPoints.length" class="chart-empty">
        区间内没有采样点。
      </div>
      <svg v-else class="chart" viewBox="0 0 640 180" preserveAspectRatio="none" role="img" aria-label="积压量趋势">
        <line v-for="line in gridLines" :key="line.y" :x1="0" :y1="line.y" :x2="640" :y2="line.y" class="grid" />
        <polyline :points="pathForQueue(trendPoints, 'ready')" class="line publish" />
        <polyline :points="pathForQueue(retryPoints, 'ready')" class="line retry" />
        <polyline :points="pathForQueue(dlqPoints, 'ready')" class="line dlq" />
      </svg>
      <div class="legend">
        <span><i class="legend-dot publish" />主队列</span>
        <span><i class="legend-dot retry" />重试队列</span>
        <span><i class="legend-dot dlq" />死信队列</span>
      </div>
    </el-card>

    <p class="footnote">
      数据来源：{{ live ? 'SSE 实时快照' : '历史采样' }} ·
      最近采样 {{ lastSampleText }} ·
      采样器 {{ sampler.enabled === false ? '已关闭' : `每 ${sampleIntervalText} 一次` }} ·
      保留 {{ sampler.retentionHours ?? '-' }} 小时 ·
      SSE 订阅数 {{ sampler.subscribers ?? 0 }}
    </p>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { getLearningMetrics, getMqMetricsHistory, getSamplerStatus } from '../api'

const CHANNEL_MAIN = 'learning.resource.generate.queue'
const CHANNEL_RETRY = 'learning.resource.generate.retry.queue'
const CHANNEL_DLQ = 'learning.resource.generate.dlq'

const streamState = ref('connecting')
const historyLoading = ref(false)
const historyError = ref('')
const rangeMinutes = ref(30)
const live = ref(null)
const learning = ref(null)
const sampler = ref({})
const history = reactive({ hasData: false, bucketSeconds: 30, from: 0, to: 0 })

/** 三个队列各自的趋势点（按时间升序） */
const mainPoints = ref([])
const retryPoints = ref([])
const dlqPoints = ref([])
const statPoints = ref([])

let eventSource = null

const trendPoints = computed(() => mainPoints.value)

const queueCards = computed(() => {
  const snapshot = live.value
  const fromSnapshot = (stats) => ({
    ready: stats?.ready ?? '-',
    unacked: stats?.unacked ?? '-',
    consumers: stats?.consumers ?? '-',
    publishRate: stats?.publishRate ?? '-',
    deliverRate: stats?.deliverRate ?? '-',
    available: stats?.available
  })
  return [
    { key: 'main', title: '主队列', name: CHANNEL_MAIN, ...fromSnapshot(snapshot?.main) },
    { key: 'retry', title: '重试队列（TTL）', name: CHANNEL_RETRY, ...fromSnapshot(snapshot?.retry) },
    { key: 'deadLetter', title: '死信队列 DLQ', name: CHANNEL_DLQ, ...fromSnapshot(snapshot?.deadLetter) }
  ]
})

const learningCards = computed(() => {
  const data = learning.value
  return [
    {
      key: 'activeStudents',
      title: '活跃学生（24h）',
      value: data?.activeStudents ?? '-',
      unit: '人',
      hint: '按 learning_events 去重统计'
    },
    {
      key: 'completionRate',
      title: '资源完成率',
      value: data?.resourceCompletionRate ?? '-',
      unit: '%',
      hint: `完成 ${data?.resourceCompleteCount ?? '-'} / 打开 ${data?.resourceOpenCount ?? '-'}`
    },
    {
      key: 'quizAccuracy',
      title: '测验正确率',
      value: data?.quizAccuracy ?? '-',
      unit: '分',
      hint: '最近 7 天 quiz_records 平均分'
    },
    {
      key: 'clickRate',
      title: '推荐点击率',
      value: data?.recommendationClickRate ?? '-',
      unit: '%',
      hint: `点击 ${data?.recommendationClickCount ?? '-'} / 推荐 ${data?.recommendationResultCount ?? '-'}`
    }
  ]
})

const counters = computed(() => live.value?.counters || { submitted: '-', done: '-', failed: '-' })
const rateLimit = computed(() => live.value?.rateLimit || null)

/** 令牌桶填充百分比：空桶/未激活时按 0 画，避免显示 NaN */
const bucketFillPercent = computed(() => {
  const bucket = rateLimit.value?.bucket
  if (!bucket || !bucket.capacity) return 0
  return Math.min(100, Math.round((Number(bucket.tokens || 0) / Number(bucket.capacity)) * 100))
})

/** 拒绝率：被拒绝 / (放行+被拒)，分母为 0 时给 '-' */
const rejectRate = computed(() => {
  const stats = rateLimit.value?.stats
  if (!stats) return '-'
  const total = Number(stats.allowed || 0) + Number(stats.denied || 0)
  if (total === 0) return '-'
  return Math.round((Number(stats.denied || 0) / total) * 1000) / 10
})

const successRate = computed(() => {
  const done = Number(live.value?.counters?.done ?? 0)
  const failed = Number(live.value?.counters?.failed ?? 0)
  if (done + failed === 0) return '-'
  return Math.round((done / (done + failed)) * 1000) / 10
})

const streamStateText = computed(() => ({
  open: '实时推送已连接',
  connecting: '连接中',
  closed: '推送已断开'
}[streamState.value] || '未连接'))

const sampleIntervalText = computed(() => {
  const ms = sampler.value.intervalMs
  if (!ms) return '若干秒'
  return `${Math.round(ms / 1000)}s`
})

const lastSampleText = computed(() => {
  const timestamp = live.value?.timestamp
  return timestamp ? new Date(timestamp).toLocaleTimeString('zh-CN') : '暂无'
})

const rangeText = computed(() => {
  if (!history.to) return ''
  const from = new Date(history.from).toLocaleTimeString('zh-CN')
  const to = new Date(history.to).toLocaleTimeString('zh-CN')
  return `${from} - ${to}`
})

const chartMeta = computed(() => {
  if (!trendPoints.value.length) return '无数据'
  const last = trendPoints.value[trendPoints.value.length - 1]
  return `最新：入队 ${last.publishRate}/秒，投递 ${last.deliverRate}/秒`
})

const gridLines = computed(() => [45, 90, 135].map((y) => ({ y })))

function queueOf(key) {
  const stats = live.value?.[key]
  return { ready: stats?.ready ?? '-' }
}

// ---------------------------------------------------------------------------
// 趋势曲线
// ---------------------------------------------------------------------------

/** 把整条序列的最大值定为图高，最小 1，避免全 0 时除以 0 */
function seriesMax(points, key) {
  let max = 1
  for (const point of points) {
    const value = Number(point[key] ?? 0)
    if (value > max) max = value
  }
  return max
}

function pathFor(key) {
  return buildPath(mainPoints.value, key, seriesMax(mainPoints.value, key))
}

function pathForQueue(points, key) {
  return buildPath(points, key, seriesMax(allQueuePoints(), key))
}

function allQueuePoints() {
  return [...mainPoints.value, ...retryPoints.value, ...dlqPoints.value]
}

/**
 * 用时间戳做 x 轴（而不是数组下标）：采样间隔抖动、断流留白都能如实反映，
 * 不会把「中间停了 10 分钟」画成一条平滑直线。
 */
function buildPath(points, key, max) {
  if (!points.length) return ''
  const from = history.from || points[0].timestamp
  const to = history.to || points[points.length - 1].timestamp
  const span = Math.max(1, to - from)
  return points
    .map((point) => {
      const x = ((point.timestamp - from) / span) * 640
      const y = 180 - (Number(point[key] ?? 0) / max) * 170 - 5
      return `${x.toFixed(1)},${y.toFixed(1)}`
    })
    .join(' ')
}

// ---------------------------------------------------------------------------
// 数据加载
// ---------------------------------------------------------------------------

function applyHistory(data) {
  history.hasData = data?.hasData ?? false
  history.bucketSeconds = data?.bucketSeconds ?? 30
  history.from = data?.fromEpochMillis ?? 0
  history.to = data?.toEpochMillis ?? 0
  const queues = data?.queues || []
  mainPoints.value = queues.filter((p) => p.queue === CHANNEL_MAIN)
  retryPoints.value = queues.filter((p) => p.queue === CHANNEL_RETRY)
  dlqPoints.value = queues.filter((p) => p.queue === CHANNEL_DLQ)
  statPoints.value = data?.stats || []
}

async function reloadHistory() {
  historyLoading.value = true
  historyError.value = ''
  try {
    const bucket = Math.max(5, Math.round((rangeMinutes.value * 60) / 120))
    const res = await getMqMetricsHistory({ minutes: rangeMinutes.value, bucketSeconds: bucket })
    applyHistory(res.data)
  } catch (e) {
    historyError.value = e?.userMessage || e?.message || '历史趋势读取失败'
  } finally {
    historyLoading.value = false
  }
}

/** SSE 推来的新采样点追加到趋势尾部（不发起轮询） */
function appendLivePoint(snapshot) {
  if (!snapshot?.main) return
  const timestamp = snapshot.timestamp
  if (mainPoints.value.length && mainPoints.value[mainPoints.value.length - 1].timestamp >= timestamp) {
    return
  }
  const cut = timestamp - 10 * 60_000
  const keep = (point) => point.timestamp >= cut
  mainPoints.value = [...mainPoints.value.filter(keep), toPoint(timestamp, snapshot.main)]
  retryPoints.value = [...retryPoints.value.filter(keep), toPoint(timestamp, snapshot.retry)]
  dlqPoints.value = [...dlqPoints.value.filter(keep), toPoint(timestamp, snapshot.deadLetter)]
  history.to = timestamp
  if (!history.from) history.from = cut
}

function toPoint(timestamp, stats) {
  return {
    timestamp,
    queue: stats?.name,
    ready: stats?.ready ?? 0,
    unacked: stats?.unacked ?? 0,
    consumers: stats?.consumers ?? 0,
    publishRate: stats?.publishRate ?? 0,
    deliverRate: stats?.deliverRate ?? 0,
    degraded: stats?.available === false
  }
}

async function loadLearning() {
  try {
    const res = await getLearningMetrics()
    learning.value = res.data || null
  } catch {
    // 学习指标失败不影响 MQ 面板
  }
}

async function loadSamplerStatus() {
  try {
    const res = await getSamplerStatus()
    sampler.value = res.data || {}
  } catch {
    // 采样器状态只是辅助信息，失败不影响主视图
  }
}

function connectStream() {
  disconnectStream()
  streamState.value = 'connecting'
  eventSource = new EventSource('/api/ops/mq/metrics/stream')
  eventSource.onopen = () => { streamState.value = 'open' }
  eventSource.addEventListener('ready', () => { streamState.value = 'open' })
  eventSource.addEventListener('metrics', (evt) => {
    try {
      const snapshot = JSON.parse(evt.data)
      live.value = snapshot
      appendLivePoint(snapshot)
      streamState.value = 'open'
    } catch {
      // 坏包直接丢弃，等待下一次采样
    }
  })
  // 学习指标与 MQ 指标共用一条 SSE 通道，事件名区分
  eventSource.addEventListener('learning', (evt) => {
    try {
      learning.value = JSON.parse(evt.data)
    } catch {
      // 忽略坏包
    }
  })
  // EventSource 自带重连：这里只反映状态，不手工重建
  eventSource.onerror = () => { streamState.value = 'closed' }
}

function disconnectStream() {
  if (eventSource) {
    eventSource.close()
    eventSource = null
  }
}

onMounted(async () => {
  await loadSamplerStatus()
  await loadLearning()
  await reloadHistory()
  connectStream()
})

onBeforeUnmount(() => {
  disconnectStream()
})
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

.range-select {
  width: 130px;
}

.stream-state {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.stream-state .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-text-muted);
}

.stream-state.open .dot {
  background: var(--color-success);
}

.stream-state.connecting .dot {
  background: var(--color-warning);
}

.stream-state.closed .dot {
  background: var(--color-danger);
}

.stat-row {
  margin-bottom: var(--space-3);
}

.stat-card {
  height: 100%;
}

.stat-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--space-2);
}

.stat-title {
  font-size: var(--text-sm);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
}

.stat-main {
  display: flex;
  align-items: baseline;
  gap: var(--space-1);
}

.stat-value {
  font-size: var(--text-xl);
  font-weight: var(--font-weight-bold);
  color: var(--color-text);
  font-variant-numeric: tabular-nums;
}

.stat-unit {
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.stat-grid {
  margin-top: var(--space-2);
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-1) var(--space-3);
  font-size: var(--text-xs);
  color: var(--color-text-secondary);
}

.stat-grid b {
  color: var(--color-text);
  font-variant-numeric: tabular-nums;
}

.stat-label {
  color: var(--color-text-muted);
  margin-right: var(--space-1);
}

.stat-name {
  margin-top: var(--space-2);
  font-size: var(--text-xs);
  color: var(--color-text-muted);
  word-break: break-all;
}

.counter-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-2);
}

.counter {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.counter-value {
  font-size: var(--text-lg);
  font-weight: var(--font-weight-bold);
  color: var(--color-text);
  font-variant-numeric: tabular-nums;
}

.counter-value.success {
  color: var(--color-success);
}

.counter-value.danger {
  color: var(--color-danger);
}

/* 令牌桶填充条 */
.bucket-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-2);
}

.bucket-row .el-progress {
  flex: 1;
}

.bucket-fill-text {
  font-size: var(--text-xs);
  color: var(--color-text);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

/* 网关限流参数（稳态 QPS / 突发上限 / 单次消耗 / ttl） */
.param-grid {
  margin-top: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px dashed var(--color-border-soft);
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-1) var(--space-3);
  font-size: var(--text-xs);
}

.param-grid b {
  display: block;
  color: var(--color-text);
  font-variant-numeric: tabular-nums;
}

.chart-card {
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

.chart-meta {
  font-size: var(--text-xs);
  font-weight: var(--font-weight-regular);
  color: var(--color-text-muted);
}

.chart {
  width: 100%;
  height: 180px;
  background: var(--color-surface-soft);
  border-radius: var(--radius-sm);
}

.grid {
  stroke: var(--color-border-soft);
  stroke-width: 1;
}

.line {
  fill: none;
  stroke-width: 2;
  stroke-linejoin: round;
  stroke-linecap: round;
}

.line.publish {
  stroke: var(--color-primary);
}

.line.deliver {
  stroke: var(--color-success);
}

.line.retry {
  stroke: var(--color-warning);
}

.line.dlq {
  stroke: var(--color-danger);
}

.legend {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-top: var(--space-2);
  font-size: var(--text-xs);
  color: var(--color-text-secondary);
}

.legend-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: var(--space-1);
}

.legend-dot.publish {
  background: var(--color-primary);
}

.legend-dot.deliver {
  background: var(--color-success);
}

.legend-dot.retry {
  background: var(--color-warning);
}

.legend-dot.dlq {
  background: var(--color-danger);
}

.chart-range {
  margin-left: auto;
  color: var(--color-text-muted);
}

.chart-empty {
  padding: var(--space-5) 0;
  text-align: center;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.footnote {
  font-size: var(--text-xs);
  color: var(--color-text-muted);
  line-height: 1.8;
}

:deep(.el-alert) {
  margin-bottom: var(--space-2);
}
</style>
