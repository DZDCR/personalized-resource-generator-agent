<!-- 安全运维大屏：RabbitMQ 调度 + Redis 令牌桶 + 认证安全态势（管理员专属，前端实时展示） -->
<template>
  <div class="ops-dashboard">
    <header class="dashboard-header">
      <div class="header-left">
        <div class="brand-mark" aria-hidden="true">AI</div>
        <div class="header-copy">
          <div class="eyebrow">SECURITY OPERATIONS · ADMIN ONLY</div>
          <h1 class="dashboard-title">安全运维大屏</h1>
          <p class="dashboard-subtitle">消息队列调度 · Redis 限流令牌桶 · 认证与权限安全态势</p>
        </div>
      </div>
      <div class="header-right">
        <span class="live-pill" :class="{ error: streamState === 'closed', connecting: streamState === 'connecting' }">
          <i class="dot" />{{ streamStateText }}
        </span>
        <span class="updated">最近采样 {{ lastSampleText }}</span>
        <select v-model.number="rangeMinutes" class="range-select" title="趋势回看区间" @change="reloadHistory">
          <option :value="5">最近 5 分钟</option>
          <option :value="30">最近 30 分钟</option>
          <option :value="120">最近 2 小时</option>
        </select>
        <el-button size="small" type="primary" :loading="historyLoading" @click="reloadHistory">
          刷新趋势
        </el-button>
      </div>
    </header>

    <div v-if="alerts.length" class="alerts">
      <div v-for="item in alerts" :key="item.key" class="alert" :class="item.type">
        <div>
          <b>{{ item.title }}</b>
          <span>{{ item.description }}</span>
        </div>
      </div>
    </div>

    <section class="ops-grid">
      <article class="panel task-panel">
        <div class="panel-head">
          <div class="panel-title">生成任务 <small>RABBITMQ · 有限资源调度</small></div>
          <span class="badge" :class="taskBadgeClass">{{ taskBadgeText }}</span>
        </div>

        <div class="tile-grid">
          <div class="stat-tile">
            <span>主队列积压</span>
            <b>{{ display(live?.main?.ready) }}</b>
            <small>条</small>
          </div>
          <div class="stat-tile">
            <span>处理中（未确认）</span>
            <b>{{ display(live?.main?.unacked) }}</b>
            <small>条</small>
          </div>
          <div class="stat-tile">
            <span>在线消费者</span>
            <b>{{ display(live?.main?.consumers) }}</b>
            <small>个</small>
          </div>
          <div class="stat-tile danger">
            <span>死信队列</span>
            <b>{{ display(live?.deadLetter?.ready) }}</b>
            <small>条</small>
          </div>
        </div>

        <div class="rate-block">
          <div class="rate-row">
            <span>入队速率</span>
            <b>{{ formatRate(live?.main?.publishRate) }}<small>条/秒</small></b>
          </div>
          <div class="rate-track"><i :style="{ width: `${publishBarWidth}%` }" /></div>
        </div>
        <div class="rate-block">
          <div class="rate-row">
            <span>消费速率</span>
            <b>{{ formatRate(live?.main?.deliverRate) }}<small>条/秒</small></b>
          </div>
          <div class="rate-track consume"><i :style="{ width: `${deliverBarWidth}%` }" /></div>
        </div>

        <div class="counter-grid">
          <div class="counter"><span>累计提交</span><b>{{ fmt(counters.submitted) }}</b></div>
          <div class="counter"><span>累计完成</span><b class="success">{{ fmt(counters.done) }}</b></div>
          <div class="counter"><span>累计失败</span><b class="danger">{{ fmt(counters.failed) }}</b></div>
          <div class="counter"><span>成功率</span><b>{{ successRate }}%</b></div>
        </div>
        <div class="task-foot">
          重试队列 {{ queueOf('retry').ready }} 条 · 死信队列 {{ queueOf('deadLetter').ready }} 条
          <span class="foot-sep">|</span>
          当前消费者 {{ display(live?.main?.consumers) }} 个
        </div>
      </article>

      <article class="panel rate-panel">
        <div class="panel-head">
          <div class="panel-title">限流令牌桶 <small>REDIS 原子令牌桶</small></div>
          <span class="badge" :class="rateLimitStateTone">{{ rateLimitState }}</span>
        </div>

        <template v-if="rateLimit">
          <div class="bucket-layout">
            <div class="bucket-wrap">
              <svg class="bucket" viewBox="0 0 120 170" role="img" aria-label="令牌桶当前余量">
                <defs>
                  <linearGradient id="tokenLiquid" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="0%" stop-color="#22d3ee" />
                    <stop offset="100%" stop-color="#3b82f6" />
                  </linearGradient>
                  <clipPath id="tokenBucketClip">
                    <path d="M16 14 H104 L91 156 H29 Z" />
                  </clipPath>
                </defs>
                <rect
                  :y="bucketFillY"
                  :height="bucketFillHeight"
                  x="0"
                  width="120"
                  fill="url(#tokenLiquid)"
                  opacity="0.82"
                  clip-path="url(#tokenBucketClip)"
                />
                <path d="M16 14 H104 L91 156 H29 Z" fill="none" stroke="rgba(56,189,248,0.55)" stroke-width="2" />
                <line x1="10" y1="14" x2="110" y2="14" stroke="#22d3ee" stroke-width="3" stroke-linecap="round" />
              </svg>
              <div class="bucket-value">
                <b>{{ tokenText }}</b><span> / {{ rateLimit.bucket.capacity }}</span>
              </div>
              <div class="bucket-caption">当前令牌数</div>
            </div>

            <div class="param-grid">
              <div class="param">
                <span>补充速率</span>
                <b>{{ rateLimit.gateway.replenishRate }}</b>
                <small>令牌 / 秒</small>
              </div>
              <div class="param">
                <span>桶容量</span>
                <b>{{ rateLimit.gateway.burstCapacity }}</b>
                <small>突发上限</small>
              </div>
              <div class="param">
                <span>单次消耗</span>
                <b>{{ rateLimit.gateway.requestedTokens }}</b>
                <small>令牌 / 请求</small>
              </div>
              <div class="param">
                <span>Key TTL</span>
                <b>{{ rateLimit.bucket.ttlSeconds }}s</b>
                <small>空闲回收</small>
              </div>
              <div class="param good">
                <span>放行累计</span>
                <b>{{ statsNumber(rateLimit.stats?.allowed) }}</b>
                <small>次</small>
              </div>
              <div class="param danger">
                <span>限流命中</span>
                <b>{{ statsNumber(rateLimit.stats?.denied) }}</b>
                <small>次</small>
              </div>
            </div>
          </div>
          <div class="bucket-key">
            当前限流桶：<b>{{ rateLimit.bucket.key || '尚未创建' }}</b>
            <span class="reject-rate">拒绝率 {{ rejectRate }}%</span>
          </div>
          <div class="bucket-foot">
            {{ rateLimit.gateway.algorithm }} · {{ rateLimit.gateway.keyResolver }}
          </div>
        </template>
        <div v-else class="empty-hint">限流指标读取失败（Redis 可能不可用），不影响队列数据。</div>
      </article>
    </section>

    <section class="panel security-panel">
      <div class="panel-head">
        <div class="panel-title">认证与权限安全态势 <small>RBAC3 · 今日数据</small></div>
        <span v-if="security.generatedAt" class="security-updated">
          更新于 {{ formatTime(security.generatedAt) }}
        </span>
      </div>

      <div v-if="securityError" class="security-error">{{ securityError }}</div>

      <div class="security-grid">
        <article v-for="card in securityCards" :key="card.key" class="security-card" :class="`tone-${card.tone}`">
          <div class="security-head">
            <span class="security-label">{{ card.label }}</span>
            <span class="security-icon" aria-hidden="true">{{ card.icon }}</span>
          </div>
          <div class="security-value">{{ card.value }}<small>{{ card.unit }}</small></div>
          <div class="security-hint">{{ card.hint }}</div>
        </article>
      </div>

      <div class="audit-head">
        <span>最近安全审计</span>
        <small>最新 {{ security.recentAudit?.length || 0 }} 条</small>
      </div>
      <div v-if="!security.recentAudit?.length" class="empty-hint">暂无审计记录</div>
      <div v-else class="audit-list">
        <div v-for="item in security.recentAudit" :key="item.id" class="audit-item">
          <span class="audit-time">{{ formatTime(item.createdAt) }}</span>
          <span class="audit-event" :class="{ fail: !item.success }">{{ eventLabel(item.eventType) }}</span>
          <span class="audit-user">{{ item.username || '未知主体' }}</span>
          <span class="audit-detail" :title="item.detail">{{ item.detail || '—' }}</span>
          <span class="audit-ip" :title="item.ip">{{ item.ip || '—' }}</span>
        </div>
      </div>
    </section>

    <section class="panel queue-panel">
      <div class="panel-head">
        <div class="panel-title">队列明细 <small>READY / UNACKED / CONSUMERS</small></div>
      </div>
      <div class="queue-grid">
        <article v-for="queue in queueCards" :key="queue.key" class="queue-card">
          <div class="queue-card-head">
            <span>{{ queue.title }}</span>
            <span class="queue-flag" :class="queue.available === false ? 'warn' : queue.available ? 'ok' : 'idle'">
              {{ queue.available === false ? '降级' : queue.available ? '正常' : '无数据' }}
            </span>
          </div>
          <div class="queue-ready"><b>{{ queue.ready }}</b><small>READY</small></div>
          <div class="queue-meta">
            <span>未确认 <b>{{ queue.unacked }}</b></span>
            <span>消费者 <b>{{ queue.consumers }}</b></span>
            <span>入队 <b>{{ queue.publishRate }}</b>/s</span>
            <span>投递 <b>{{ queue.deliverRate }}</b>/s</span>
          </div>
          <div class="queue-name">{{ queue.name }}</div>
        </article>
      </div>
    </section>

    <section class="chart-grid">
      <article class="panel chart-card">
        <div class="panel-head">
          <div class="panel-title">主队列收发速率 <small>条 / 秒</small></div>
          <span class="chart-meta">{{ chartMeta }}</span>
        </div>
        <div v-if="!trendPoints.length" class="empty-hint">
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
      </article>

      <article class="panel chart-card">
        <div class="panel-head">
          <div class="panel-title">积压量趋势 <small>主队列 / 重试 / 死信</small></div>
        </div>
        <div v-if="!trendPoints.length && !retryPoints.length && !dlqPoints.length" class="empty-hint">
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
      </article>
    </section>

    <p class="footnote">
      数据来源：{{ live ? 'SSE 实时快照' : '历史采样' }} ·
      最近采样 {{ lastSampleText }} ·
      采样器 {{ sampler.enabled === false ? '已关闭' : `每 ${sampleIntervalText} 一次` }} ·
      保留 {{ sampler.retentionHours ?? '-' }} 小时 ·
      SSE 订阅数 {{ sampler.subscribers ?? 0 }}
      <br />
      安全数据来自 auth_user / auth_audit_log 实时统计（SSE 约 10 秒推送一次，60 秒兜底刷新）·
      仅拥有「系统运营」权限的管理员可见
    </p>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { getMqMetricsHistory, getSamplerStatus, getSecurityMetrics } from '../../api'
import { openSse } from '../../api/sse'
import { tokenStore } from '../../api/token'

const CHANNEL_MAIN = 'learning.resource.generate.queue'
const CHANNEL_RETRY = 'learning.resource.generate.retry.queue'
const CHANNEL_DLQ = 'learning.resource.generate.dlq'

const EVENT_LABELS = {
  LOGIN_PASSWORD_SUCCESS: '账号密码登录成功',
  LOGIN_PASSWORD_FAIL: '账号密码登录失败',
  LOGIN_OTP_SUCCESS: '验证码登录成功',
  LOGIN_OTP_FAIL: '验证码登录失败',
  LOGIN_SSO_SUCCESS: '统一身份认证登录',
  LOGIN_LOCKED: '账号锁定',
  LOGOUT: '退出登录',
  TOKEN_REFRESH: '刷新令牌',
  REGISTER: '注册',
  PASSWORD_RESET: '找回密码',
  PASSWORD_CHANGE: '修改密码',
  ROLE_ASSIGN: '角色授予',
  ROLE_CREATE: '创建角色',
  ROLE_UPDATE: '更新角色',
  ROLE_DELETE: '删除角色',
  ROLE_PERMISSION_ASSIGN: '角色授权',
  PERMISSION_CREATE: '创建权限',
  PERMISSION_UPDATE: '更新权限',
  PERMISSION_DELETE: '删除权限',
  CONSTRAINT_CREATE: '创建约束',
  CONSTRAINT_UPDATE: '更新约束',
  CONSTRAINT_DELETE: '删除约束',
  USER_CREATE: '创建用户',
  USER_STATUS: '账号状态',
  USER_UNLOCK: '解锁账号',
  USER_PASSWORD_RESET: '管理员重置密码',
  ROLE_SWITCH: '切换激活角色'
}

const emptySecurity = () => ({
  generatedAt: 0,
  users: 0,
  activeUsers: 0,
  disabledUsers: 0,
  lockedUsers: 0,
  roles: 0,
  permissions: 0,
  constraints: 0,
  loginSuccessToday: 0,
  loginFailureToday: 0,
  loginLockedToday: 0,
  auditEventsToday: 0,
  auditEventsTotal: 0,
  recentAudit: []
})

const streamState = ref('connecting')
const historyLoading = ref(false)
const historyError = ref('')
const rangeMinutes = ref(30)
const live = ref(null)
const sampler = ref({})
const security = ref(emptySecurity())
const securityError = ref('')
const history = reactive({ hasData: false, bucketSeconds: 30, from: 0, to: 0 })

const mainPoints = ref([])
const retryPoints = ref([])
const dlqPoints = ref([])
const statPoints = ref([])

let closeSse = null
let securityTimer = null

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

const counters = computed(() => live.value?.counters || { submitted: 0, done: 0, failed: 0 })
const rateLimit = computed(() => live.value?.rateLimit || null)

const taskBadgeClass = computed(() => {
  if (!live.value) return 'idle'
  return live.value.managementAvailable === false ? 'warn' : 'ok'
})
const taskBadgeText = computed(() => {
  if (!live.value) return '等待数据'
  return live.value.managementAvailable === false ? '降级' : '实时'
})

const successRate = computed(() => {
  const done = Number(counters.value.done ?? 0)
  const failed = Number(counters.value.failed ?? 0)
  if (!Number.isFinite(done) || !Number.isFinite(failed) || done + failed === 0) return '-'
  return Math.round((done / (done + failed)) * 1000) / 10
})

const rateMax = computed(() => Math.max(
  1,
  Number(live.value?.main?.publishRate || 0),
  Number(live.value?.main?.deliverRate || 0)
))
const publishBarWidth = computed(() => Math.min(100, (Number(live.value?.main?.publishRate || 0) / rateMax.value) * 100))
const deliverBarWidth = computed(() => Math.min(100, (Number(live.value?.main?.deliverRate || 0) / rateMax.value) * 100))

const bucketFillPercent = computed(() => {
  const bucket = rateLimit.value?.bucket
  if (!bucket || !bucket.capacity) return 0
  return Math.min(100, Math.max(0, (Number(bucket.tokens || 0) / Number(bucket.capacity)) * 100))
})
const bucketFillHeight = computed(() => 142 * (bucketFillPercent.value / 100))
const bucketFillY = computed(() => 156 - bucketFillHeight.value)

const rateLimitState = computed(() => {
  if (!rateLimit.value) return '指标不可用'
  if (!rateLimit.value.bucket?.active) return '桶未创建'
  return '采样中'
})
const rateLimitStateTone = computed(() => {
  if (!rateLimit.value) return 'warn'
  if (!rateLimit.value.bucket?.active) return 'idle'
  return 'ok'
})

const rejectRate = computed(() => {
  const stats = rateLimit.value?.stats
  if (!stats) return '-'
  const total = Number(stats.allowed || 0) + Number(stats.denied || 0)
  if (total === 0) return 0
  return Math.round((Number(stats.denied || 0) / total) * 1000) / 10
})

const tokenText = computed(() => {
  const tokens = rateLimit.value?.bucket?.tokens
  return tokens === undefined || tokens === null ? '—' : Number(tokens).toFixed(1)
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

const securityCards = computed(() => {
  const s = security.value || {}
  const totalLogin = Number(s.loginSuccessToday || 0) + Number(s.loginFailureToday || 0)
  const failureRate = totalLogin > 0
    ? Math.round((Number(s.loginFailureToday || 0) / totalLogin) * 1000) / 10
    : 0
  return [
    {
      key: 'users',
      label: '平台用户',
      value: fmt(s.users),
      unit: '人',
      hint: `活跃 ${fmt(s.activeUsers)} · 禁用 ${fmt(s.disabledUsers)}`,
      tone: 'cyan',
      icon: '户'
    },
    {
      key: 'locked',
      label: '锁定账号',
      value: fmt(s.lockedUsers),
      unit: '个',
      hint: `今日锁定事件 ${fmt(s.loginLockedToday)} 次`,
      tone: 'amber',
      icon: '锁'
    },
    {
      key: 'loginSuccess',
      label: '今日登录成功',
      value: fmt(s.loginSuccessToday),
      unit: '次',
      hint: `今日失败 ${fmt(s.loginFailureToday)} 次`,
      tone: 'green',
      icon: '登'
    },
    {
      key: 'loginFailure',
      label: '今日登录失败',
      value: fmt(s.loginFailureToday),
      unit: '次',
      hint: `失败率 ${fmtOne(failureRate)}%`,
      tone: 'rose',
      icon: '败'
    },
    {
      key: 'audit',
      label: '今日审计事件',
      value: fmt(s.auditEventsToday),
      unit: '条',
      hint: `累计 ${fmt(s.auditEventsTotal)} 条`,
      tone: 'violet',
      icon: '审'
    },
    {
      key: 'constraints',
      label: '安全策略',
      value: fmt(s.constraints),
      unit: '项',
      hint: `角色 ${fmt(s.roles)} 个 · 权限点 ${fmt(s.permissions)} 个`,
      tone: 'blue',
      icon: '策'
    }
  ]
})

const alerts = computed(() => {
  const list = []
  if (streamState.value !== 'open') {
    list.push({
      key: 'stream',
      type: 'error',
      title: '实时推送已断开',
      description: `页面上的实时值停留在 ${lastSampleText.value}，不会再自动刷新。浏览器会自动重连，也可手动刷新页面。`
    })
  }
  if (live.value && live.value.managementAvailable === false) {
    list.push({
      key: 'mgmt',
      type: 'warning',
      title: 'RabbitMQ Management API 不可用，队列数据已降级',
      description: '当前 ready / consumers 来自 AmqpAdmin，收发速率与未确认数无法获取（显示为 0）。这不是「没有流量」。'
    })
  }
  if (live.value && live.value.persisted === false) {
    list.push({
      key: 'persist',
      type: 'warning',
      title: '本次采样未能入库',
      description: '实时卡片仍是最新值，但趋势曲线不会新增点（请检查 MySQL 连接）。'
    })
  }
  if (!live.value && history.hasData === false && !historyError.value) {
    list.push({
      key: 'empty',
      type: 'info',
      title: '还没有采样数据',
      description: `后端采样间隔 ${sampleIntervalText.value}，稍等片刻会自动出现第一个点；若长时间为空，请检查 /api/ops/mq/metrics 是否有返回。`
    })
  }
  if (historyError.value) {
    list.push({
      key: 'history',
      type: 'error',
      title: '历史趋势读取失败',
      description: historyError.value
    })
  }
  return list
})

function eventLabel(type) {
  return EVENT_LABELS[type] || type || '未知事件'
}

function formatTime(timestamp) {
  if (!timestamp) return '—'
  return new Date(timestamp).toLocaleString('zh-CN', { hour12: false })
}

function display(value) {
  return value === undefined || value === null ? '-' : value
}

function fmt(value) {
  const n = Number(value ?? 0)
  return Number.isFinite(n) ? n.toLocaleString('zh-CN') : '0'
}

function fmtOne(value) {
  const n = Number(value ?? 0)
  if (!Number.isFinite(n)) return '0'
  return Number.isInteger(n) ? String(n) : n.toFixed(1)
}

function formatRate(value) {
  if (value === undefined || value === null) return '-'
  const n = Number(value)
  return Number.isFinite(n) ? n.toFixed(1) : '-'
}

function statsNumber(value) {
  if (value === undefined || value === null) return '-'
  return fmt(value)
}

function queueOf(key) {
  const stats = live.value?.[key]
  return { ready: stats?.ready ?? '-' }
}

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

async function loadSamplerStatus() {
  try {
    const res = await getSamplerStatus()
    sampler.value = res.data || {}
  } catch {
    // 采样器状态只是辅助信息，失败不影响主视图
  }
}

async function loadSecurity() {
  try {
    const res = await getSecurityMetrics()
    security.value = res.data || security.value
    securityError.value = ''
  } catch (e) {
    securityError.value = e?.userMessage || e?.message || '安全指标读取失败'
  }
}

function connectStream() {
  closeSse?.()
  streamState.value = 'connecting'
  closeSse = openSse('/api/ops/mq/metrics/stream', {
    getToken: () => tokenStore.get(),
    onOpen: () => { streamState.value = 'open' },
    onEvent: (name, payload) => {
      if (name === 'ready') {
        streamState.value = 'open'
        return
      }
      if (name === 'metrics') {
        live.value = payload
        appendLivePoint(payload)
        streamState.value = 'open'
        return
      }
      if (name === 'security') {
        security.value = payload
        securityError.value = ''
        streamState.value = 'open'
      }
    },
    onError: () => { streamState.value = 'closed' }
  })
}

onMounted(async () => {
  await loadSamplerStatus()
  await Promise.all([reloadHistory(), loadSecurity()])
  connectStream()
  securityTimer = setInterval(() => {
    if (!document.hidden) loadSecurity()
  }, 60000)
})

onBeforeUnmount(() => {
  if (securityTimer) clearInterval(securityTimer)
  closeSse?.()
})
</script>

<style scoped>
.ops-dashboard {
  --ops-panel: rgba(13, 27, 51, 0.72);
  --ops-border: rgba(125, 211, 252, 0.14);
  --ops-text: #e5f2ff;
  --ops-muted: #8fb0d4;
  --ops-dim: #5f7e9f;
  position: relative;
  margin: -22px;
  padding: 20px 26px 26px;
  min-height: calc(100vh - 62px);
  color: var(--ops-text);
  background:
    radial-gradient(circle at 12% 8%, rgba(34, 211, 238, 0.08), transparent 32%),
    radial-gradient(circle at 88% 12%, rgba(139, 92, 246, 0.1), transparent 34%),
    linear-gradient(rgba(56, 189, 248, 0.025) 1px, transparent 1px),
    linear-gradient(90deg, rgba(56, 189, 248, 0.025) 1px, transparent 1px),
    #060c19;
  background-size: auto, auto, 48px 48px, 48px 48px, auto;
  overflow-x: hidden;
  overflow-y: auto;
}

.dashboard-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  flex-wrap: wrap;
  padding: 20px 22px;
  border-radius: 18px;
  border: 1px solid rgba(129, 140, 248, 0.22);
  background: linear-gradient(115deg, rgba(15, 23, 42, 0.96) 0%, rgba(23, 37, 84, 0.94) 55%, rgba(49, 46, 129, 0.88) 100%);
  box-shadow: 0 16px 36px rgba(2, 6, 23, 0.32);
}

.header-left {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  min-width: 0;
}

.brand-mark {
  width: 44px;
  height: 44px;
  flex: 0 0 auto;
  border-radius: 12px;
  display: grid;
  place-items: center;
  font-size: 15px;
  font-weight: 800;
  color: #0b1220;
  background: linear-gradient(135deg, #7dd3fc, #a78bfa);
  box-shadow: 0 0 22px rgba(125, 211, 252, 0.22);
}

.header-copy { min-width: 0; }

.eyebrow {
  margin-bottom: 8px;
  font-size: 10px;
  letter-spacing: 2.4px;
  color: #93c5fd;
}

.dashboard-title {
  margin: 0;
  font-size: 26px;
  font-weight: 800;
  letter-spacing: 2px;
  color: #f8fafc;
}

.dashboard-subtitle {
  margin: 8px 0 0;
  font-size: 12px;
  letter-spacing: 1px;
  color: #cbd5e1;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding-top: 3px;
}

.live-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 12px;
  border-radius: 999px;
  border: 1px solid rgba(52, 211, 153, 0.3);
  background: rgba(52, 211, 153, 0.08);
  color: #9ef0cf;
  font-size: 11px;
  white-space: nowrap;
}

.live-pill .dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 10px #34d399;
}

.live-pill.connecting {
  border-color: rgba(251, 191, 36, 0.3);
  background: rgba(251, 191, 36, 0.08);
  color: #fcd34d;
}

.live-pill.connecting .dot {
  background: #fbbf24;
  box-shadow: 0 0 10px #fbbf24;
}

.live-pill.error {
  border-color: rgba(248, 113, 113, 0.3);
  background: rgba(248, 113, 113, 0.08);
  color: #fca5a5;
}

.live-pill.error .dot {
  background: #f87171;
  box-shadow: 0 0 10px #f87171;
}

.updated {
  font-size: 11px;
  color: var(--ops-muted);
  white-space: nowrap;
}

.range-select {
  padding: 6px 10px;
  border-radius: 8px;
  border: 1px solid rgba(56, 189, 248, 0.22);
  background: #0a1629;
  color: #cfeaff;
  font-size: 12px;
  outline: none;
  cursor: pointer;
}

.alerts { margin-top: 12px; }

.alert {
  display: flex;
  gap: 10px;
  margin-top: 10px;
  padding: 11px 14px;
  border-radius: 10px;
  border: 1px solid rgba(56, 189, 248, 0.2);
  background: rgba(56, 189, 248, 0.08);
  font-size: 12px;
  line-height: 1.6;
  color: #bae6fd;
}

.alert b { display: block; margin-bottom: 2px; }
.alert.error { border-color: rgba(248, 113, 113, 0.3); background: rgba(248, 113, 113, 0.08); color: #fca5a5; }
.alert.warning { border-color: rgba(251, 191, 36, 0.3); background: rgba(251, 191, 36, 0.08); color: #fcd34d; }
.alert.info { border-color: rgba(56, 189, 248, 0.25); color: #bae6fd; }

.ops-grid {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 16px;
  margin-top: 16px;
}

.panel {
  margin-top: 16px;
  padding: 18px 20px;
  border-radius: 16px;
  border: 1px solid var(--ops-border);
  background: var(--ops-panel);
  backdrop-filter: blur(8px);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.025), 0 16px 36px rgba(2, 6, 23, 0.22);
}

.ops-grid > .panel { margin-top: 0; }

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.panel-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 1px;
  color: #cfeaff;
}

.panel-title::before {
  content: '';
  align-self: center;
  width: 3px;
  height: 14px;
  border-radius: 2px;
  background: linear-gradient(180deg, #22d3ee, #8b5cf6);
  box-shadow: 0 0 8px rgba(34, 211, 238, 0.3);
}

.panel-title small {
  font-size: 11px;
  font-weight: 400;
  letter-spacing: 0.5px;
  color: var(--ops-muted);
}

.badge,
.queue-flag {
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(148, 163, 184, 0.25);
  font-size: 10px;
  color: var(--ops-muted);
  white-space: nowrap;
}

.badge.ok,
.queue-flag.ok { border-color: rgba(52, 211, 153, 0.3); color: #6ee7b7; background: rgba(52, 211, 153, 0.08); }
.badge.warn,
.queue-flag.warn { border-color: rgba(251, 191, 36, 0.3); color: #fcd34d; background: rgba(251, 191, 36, 0.08); }
.badge.idle,
.queue-flag.idle { border-color: rgba(148, 163, 184, 0.2); }

.tile-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.stat-tile {
  padding: 13px 15px;
  border-radius: 12px;
  border: 1px solid rgba(125, 211, 252, 0.12);
  background: rgba(10, 22, 42, 0.72);
}

.stat-tile span { display: block; font-size: 11px; color: var(--ops-muted); }
.stat-tile b {
  display: inline-block;
  margin-top: 7px;
  font-size: 27px;
  font-weight: 800;
  color: #f2fbff;
  font-variant-numeric: tabular-nums;
}
.stat-tile small { margin-left: 5px; font-size: 11px; color: var(--ops-muted); }
.stat-tile.danger b { color: #fca5a5; }

.rate-block { margin-top: 16px; }
.rate-row { display: flex; align-items: baseline; justify-content: space-between; font-size: 12px; color: var(--ops-muted); }
.rate-row b { font-size: 20px; color: #eaf8ff; font-variant-numeric: tabular-nums; }
.rate-row small { margin-left: 4px; font-size: 10px; font-weight: 400; color: var(--ops-muted); }

.rate-track {
  height: 6px;
  margin-top: 8px;
  border-radius: 999px;
  background: rgba(56, 189, 248, 0.08);
  overflow: hidden;
}
.rate-track i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #22d3ee, #3b82f6);
  transition: width 0.4s ease;
}
.rate-track.consume i { background: linear-gradient(90deg, #34d399, #22d3ee); }

.counter-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-top: 18px;
}
.counter { display: flex; flex-direction: column; gap: 3px; }
.counter span { font-size: 11px; color: var(--ops-muted); }
.counter b { font-size: 19px; font-weight: 800; color: #eaf8ff; font-variant-numeric: tabular-nums; }
.counter b.success { color: #6ee7b7; }
.counter b.danger { color: #fca5a5; }

.task-foot {
  margin-top: 14px;
  padding-top: 11px;
  border-top: 1px dashed rgba(56, 189, 248, 0.14);
  font-size: 11px;
  line-height: 1.8;
  color: var(--ops-dim);
}
.foot-sep { margin: 0 6px; color: rgba(56, 189, 248, 0.3); }

.bucket-layout {
  display: grid;
  grid-template-columns: 118px minmax(0, 1fr);
  gap: 20px;
  align-items: center;
}
.bucket-wrap { text-align: center; }
.bucket { display: block; width: 104px; height: 148px; margin: 0 auto; }
.bucket-value { margin-top: 4px; font-size: 23px; font-weight: 800; color: #22d3ee; font-variant-numeric: tabular-nums; }
.bucket-value span { font-size: 12px; font-weight: 400; color: var(--ops-muted); }
.bucket-caption { margin-top: 2px; font-size: 11px; letter-spacing: 1px; color: var(--ops-muted); }

.param-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 9px; }
.param { padding: 9px 11px; border-radius: 10px; border: 1px solid rgba(125, 211, 252, 0.12); background: rgba(10, 22, 42, 0.72); }
.param span { font-size: 11px; color: var(--ops-muted); }
.param b { display: block; margin: 4px 0 2px; font-size: 19px; color: #eaf8ff; font-variant-numeric: tabular-nums; }
.param small { font-size: 10px; color: #4f6b88; }
.param.good b { color: #6ee7b7; }
.param.danger b { color: #fca5a5; }

.bucket-key {
  margin-top: 14px;
  padding-top: 11px;
  border-top: 1px dashed rgba(56, 189, 248, 0.14);
  font-size: 11px;
  color: var(--ops-muted);
  word-break: break-all;
}
.bucket-key b { color: #9fe9ff; font-weight: 500; }
.reject-rate { float: right; color: #fca5a5; }
.bucket-foot { margin-top: 6px; font-size: 11px; color: var(--ops-dim); }

.security-panel { margin-top: 16px; }
.security-updated { font-size: 11px; color: var(--ops-dim); }
.security-error {
  margin-bottom: 12px;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid rgba(248, 113, 113, 0.25);
  background: rgba(248, 113, 113, 0.08);
  color: #fca5a5;
  font-size: 12px;
}

.security-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
}

.security-card {
  position: relative;
  padding: 13px 14px 12px 17px;
  border-radius: 12px;
  border: 1px solid rgba(125, 211, 252, 0.12);
  background: rgba(10, 22, 42, 0.72);
  overflow: hidden;
  transition: border-color 0.2s ease, transform 0.2s ease;
}

.security-card:hover {
  border-color: color-mix(in srgb, var(--accent, #22d3ee) 35%, transparent);
  transform: translateY(-1px);
}

.security-card::before {
  content: '';
  position: absolute;
  left: 0;
  top: 12px;
  bottom: 12px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--accent, #22d3ee);
  opacity: 0.9;
}

.tone-cyan { --accent: #22d3ee; }
.tone-violet { --accent: #8b5cf6; }
.tone-green { --accent: #34d399; }
.tone-amber { --accent: #fbbf24; }
.tone-rose { --accent: #f87171; }
.tone-blue { --accent: #3b82f6; }

.security-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.security-label { font-size: 11px; color: var(--ops-muted); }
.security-icon {
  width: 26px;
  height: 26px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  border: 1px solid color-mix(in srgb, var(--accent, #22d3ee) 30%, transparent);
  background: color-mix(in srgb, var(--accent, #22d3ee) 12%, transparent);
  color: var(--accent, #22d3ee);
  font-size: 11px;
  font-weight: 700;
}
.security-value { margin-top: 7px; font-size: 24px; font-weight: 800; color: #f2fbff; font-variant-numeric: tabular-nums; }
.security-value small { margin-left: 4px; font-size: 11px; font-weight: 400; color: var(--ops-muted); }
.security-hint { margin-top: 7px; font-size: 10px; color: var(--ops-dim); }

.audit-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px dashed rgba(56, 189, 248, 0.14);
  font-size: 12px;
  color: #cfeaff;
}
.audit-head small { font-size: 11px; color: var(--ops-muted); }
.audit-list { display: flex; flex-direction: column; margin-top: 8px; }
.audit-item {
  display: grid;
  grid-template-columns: 132px 160px 110px minmax(0, 1fr) 120px;
  align-items: center;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px dashed rgba(56, 189, 248, 0.1);
  font-size: 11px;
  color: var(--ops-muted);
}
.audit-item:last-child { border-bottom: none; }
.audit-time { color: var(--ops-dim); font-variant-numeric: tabular-nums; white-space: nowrap; }
.audit-event { color: #bfe8ff; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.audit-event.fail { color: #fca5a5; }
.audit-user { color: #cfeaff; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.audit-detail { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.audit-ip { color: var(--ops-dim); text-align: right; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.queue-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.queue-card { padding: 14px 16px; border-radius: 12px; border: 1px solid rgba(125, 211, 252, 0.12); background: rgba(10, 22, 42, 0.72); }
.queue-card-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; font-size: 12px; color: #cfeaff; }
.queue-ready { margin-top: 10px; }
.queue-ready b { font-size: 26px; font-weight: 800; color: #f2fbff; font-variant-numeric: tabular-nums; }
.queue-ready small { margin-left: 6px; font-size: 10px; color: var(--ops-muted); }
.queue-meta { display: grid; grid-template-columns: 1fr 1fr; gap: 5px 10px; margin-top: 10px; font-size: 11px; color: var(--ops-muted); }
.queue-meta b { color: #dff4ff; font-variant-numeric: tabular-nums; }
.queue-name { margin-top: 10px; padding-top: 8px; border-top: 1px dashed rgba(56, 189, 248, 0.12); font-size: 10px; color: var(--ops-dim); word-break: break-all; }

.chart-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; margin-top: 16px; }
.chart-grid > .panel { margin-top: 0; }
.chart-meta { font-size: 11px; color: var(--ops-muted); }
.chart { width: 100%; height: 180px; display: block; border-radius: 10px; background: rgba(5, 12, 26, 0.55); }
.grid { stroke: rgba(56, 189, 248, 0.1); stroke-width: 1; }
.line { fill: none; stroke-width: 2; stroke-linejoin: round; stroke-linecap: round; }
.line.publish { stroke: #22d3ee; }
.line.deliver { stroke: #34d399; }
.line.retry { stroke: #fbbf24; }
.line.dlq { stroke: #f87171; }

.legend { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; margin-top: 9px; font-size: 11px; color: var(--ops-muted); }
.legend-dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 5px; }
.legend-dot.publish { background: #22d3ee; }
.legend-dot.deliver { background: #34d399; }
.legend-dot.retry { background: #fbbf24; }
.legend-dot.dlq { background: #f87171; }
.chart-range { margin-left: auto; color: var(--ops-dim); }

.empty-hint { padding: 20px 0; text-align: center; font-size: 12px; color: var(--ops-muted); }

.footnote {
  margin: 16px 2px 0;
  font-size: 11px;
  line-height: 1.8;
  color: var(--ops-dim);
  text-align: center;
}

@media (max-width: 1180px) {
  .ops-grid,
  .chart-grid { grid-template-columns: 1fr; }
  .security-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}

@media (max-width: 860px) {
  .queue-grid { grid-template-columns: 1fr; }
  .audit-item { grid-template-columns: 100px minmax(0, 1fr) auto; }
  .audit-detail,
  .audit-ip { display: none; }
}

@media (max-width: 720px) {
  .ops-dashboard { margin: -14px; padding: 16px; }
  .dashboard-header { padding: 16px; }
  .brand-mark { width: 38px; height: 38px; border-radius: 10px; font-size: 13px; }
  .dashboard-title { font-size: 22px; }
  .tile-grid,
  .security-grid,
  .param-grid { grid-template-columns: 1fr 1fr; }
  .bucket-layout { grid-template-columns: 1fr; }
  .header-right { width: 100%; }
}
</style>
