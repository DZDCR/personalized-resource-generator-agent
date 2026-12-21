<!-- 业务数据大屏：学生 / 资源 / 画像 / 题库 / 评估 / 路径 / 聊天 / 任务（管理员专属） -->
<template>
  <div class="biz-dashboard">
    <header class="dashboard-header">
      <div class="header-left">
        <div class="brand-mark" aria-hidden="true">AI</div>
        <div class="header-copy">
          <div class="eyebrow">BUSINESS OVERVIEW · ADMIN ONLY</div>
          <h1 class="dashboard-title">业务数据大屏</h1>
          <p class="dashboard-subtitle">
            实时汇总平台学习业务数据 · 学生、资源、画像、题库、评估、路径、聊天与任务
          </p>
        </div>
      </div>
      <div class="header-right">
        <span class="live-pill" :class="{ error: Boolean(error) || streamState === 'closed', connecting: streamState === 'connecting' && !error }">
          <i class="dot" />{{ error ? '刷新异常' : streamStateText }}
        </span>
        <span class="updated">更新于 {{ updatedText }}</span>
        <el-button size="small" type="primary" :loading="loading" @click="load">刷新数据</el-button>
        <div class="local-timer" role="timer" aria-live="off" aria-label="本地时间">
          <span class="local-timer-time">{{ localTimeText }}</span>
          <span class="local-timer-date">本地时间 · {{ localDateText }}</span>
        </div>
      </div>
    </header>

    <el-alert
      v-if="error"
      type="error"
      effect="dark"
      show-icon
      :closable="false"
      title="业务数据刷新失败"
      :description="error"
    />
    <el-alert
      v-for="warning in warnings"
      :key="warning"
      type="warning"
      effect="dark"
      show-icon
      :closable="false"
      :title="warning"
    />

    <div v-if="!data" class="data-state">
      <template v-if="loading">
        <span class="state-spinner" />
        <p>正在采集业务数据…</p>
      </template>
      <template v-else>
        <p class="state-error">{{ error || '暂时没有可展示的业务数据' }}</p>
        <el-button type="primary" size="small" @click="load">重新加载</el-button>
      </template>
    </div>

    <template v-else>
      <!-- 第一行：核心业务 KPI -->
      <section class="kpi-grid">
        <article v-for="card in topCards" :key="card.key" class="kpi-card" :class="`tone-${card.tone}`">
          <div class="kpi-head">
            <span class="kpi-label">{{ card.label }}</span>
            <span class="kpi-icon" aria-hidden="true">{{ card.icon }}</span>
          </div>
          <div class="kpi-value">
            {{ card.value }}<span class="kpi-unit">{{ card.unit }}</span>
          </div>
          <div class="kpi-hint">{{ card.hint }}</div>
        </article>
      </section>

      <!-- 第二行：画像 · 题库 · 评估 · 路径 -->
      <section class="panel learning-panel">
        <div class="panel-head">
          <div class="panel-title">
            画像 · 题库 · 评估 · 路径
            <small>对应业务页面当前数据，未产生数据时为 0</small>
          </div>
        </div>
        <div class="learning-grid">
          <article v-for="card in learningCards" :key="card.key" class="learning-card">
            <div class="learning-row">
              <span class="learning-title">{{ card.title }}</span>
              <span class="learning-value">{{ card.value }}<small>{{ card.unit }}</small></span>
            </div>
            <div class="learning-hint">{{ card.hint }}</div>
            <div class="mini-track">
              <i :style="{ width: `${card.percent}%` }" />
            </div>
            <div class="learning-meta">{{ card.meta }}</div>
          </article>
        </div>
      </section>

      <!-- 资源分布 + 聊天活跃 -->
      <section class="two-col">
        <article class="panel resource-panel">
          <div class="panel-head">
            <div class="panel-title">
              资源类型分布
              <small>6 类智能体产物</small>
            </div>
            <span class="panel-total">共 {{ fmt(data.overview?.resources) }} 个</span>
          </div>

          <div class="type-list">
            <div v-for="row in typeRows" :key="row.type" class="type-row">
              <span class="type-label">{{ row.label }}</span>
              <div class="type-track">
                <i :style="{ width: `${row.width}%` }" />
              </div>
              <span class="type-count">
                {{ row.countText }}<small>{{ row.percentText }}</small>
              </span>
            </div>
          </div>

          <div class="status-row">
            <span
              v-for="status in data.resourceStatuses"
              :key="status.status"
              class="status-chip"
              :class="`status-${status.status.toLowerCase()}`"
            >
              {{ status.label }} <b>{{ fmt(status.count) }}</b>
            </span>
          </div>
        </article>

        <article class="panel chat-panel">
          <div class="panel-head">
            <div class="panel-title">
              聊天活跃
              <small>课程群 / 私聊</small>
            </div>
          </div>

          <div class="chat-tiles">
            <div class="chat-tile">
              <span>会话总数</span>
              <b>{{ fmt(data.chat?.total) }}</b>
            </div>
            <div class="chat-tile">
              <span>课程群</span>
              <b>{{ fmt(data.chat?.groups) }}</b>
            </div>
            <div class="chat-tile">
              <span>私聊</span>
              <b>{{ fmt(data.chat?.direct) }}</b>
            </div>
            <div class="chat-tile">
              <span>今日消息</span>
              <b>{{ fmt(data.chat?.todayMessages) }}</b>
            </div>
          </div>

          <div class="chat-split">
            <i class="group" :style="{ width: `${groupWidth}%` }" />
            <i class="direct" :style="{ width: `${directWidth}%` }" />
          </div>

          <div class="chat-summary">
            累计消息 <b>{{ fmt(data.chat?.messages) }}</b> 条 ·
            平台用户 <b>{{ fmt(data.overview?.platformUsers) }}</b> 人 ·
            今日登录 <b>{{ fmt(data.overview?.todayLogins) }}</b> 次
          </div>
        </article>
      </section>

      <!-- 学习行为指标 -->
      <section class="panel behavior-panel">
        <div class="panel-head">
          <div class="panel-title">
            学习行为指标
            <small>24 小时活跃 / 近 7 天完成、测验与推荐</small>
          </div>
        </div>
        <div class="behavior-grid">
          <article v-for="card in behaviorCards" :key="card.key" class="behavior-card" :class="`tone-${card.tone}`">
            <div class="behavior-head">
              <span>{{ card.title }}</span>
              <b>{{ card.value }}<small>{{ card.unit }}</small></b>
            </div>
            <div class="mini-track">
              <i :style="{ width: `${card.percent}%` }" />
            </div>
            <div class="behavior-hint">{{ card.hint }}</div>
          </article>
        </div>
      </section>

      <!-- 近 7 日趋势 + 最近资源 -->
      <section class="two-col">
        <article class="panel trend-panel">
          <div class="panel-head">
            <div class="panel-title">
              近 7 日业务趋势
              <small>按天聚合 · 各曲线按自身峰值缩放</small>
            </div>
          </div>
          <svg class="trend-chart" viewBox="0 0 640 195" preserveAspectRatio="none" role="img" aria-label="近 7 日业务趋势">
            <line v-for="y in [30, 70, 110, 150]" :key="y" :x1="24" :x2="620" :y1="y" :y2="y" class="grid" />
            <polyline
              v-for="line in trendLines"
              :key="line.key"
              :points="line.points"
              fill="none"
              :stroke="line.color"
              stroke-width="2.4"
              stroke-linejoin="round"
              stroke-linecap="round"
            />
            <text
              v-for="(label, index) in trendLabels"
              :key="`${label}-${index}`"
              :x="labelX(index)"
              y="186"
              text-anchor="middle"
              class="axis-label"
            >
              {{ label }}
            </text>
          </svg>
          <div class="trend-legend">
            <span v-for="line in trendLines" :key="line.key">
              <i :style="{ background: line.color }" />{{ line.label }}
              <b>{{ fmt(line.latest) }}</b>
            </span>
          </div>
        </article>

        <article class="panel recent-panel">
          <div class="panel-head">
            <div class="panel-title">
              最近生成资源
              <small>最新 6 条</small>
            </div>
          </div>
          <div v-if="!data.recentResources?.length" class="empty-hint">还没有生成资源</div>
          <div v-else class="recent-list">
            <div v-for="item in data.recentResources" :key="item.id" class="recent-item">
              <span class="type-badge" :class="`tone-${typeTone(item.type)}`">{{ item.label }}</span>
              <div class="recent-main">
                <div class="recent-topic" :title="item.topic">{{ item.topic }}</div>
                <div class="recent-meta">
                  {{ statusLabel(item.status) }}
                  <template v-if="item.studentId != null"> · 学生 #{{ item.studentId }}</template>
                </div>
              </div>
              <span class="recent-time">{{ formatTime(item.createdAt) }}</span>
            </div>
          </div>
        </article>
      </section>

      <p class="dashboard-foot">
        数据来源：MySQL 业务表实时聚合 + Redis 任务计数 ·
        SSE 实时推送（约 5 秒）+ 30 秒兜底刷新 ·
        仅拥有「系统运营」权限的管理员可见
      </p>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getBusinessDashboard } from '../../api'
import { openSse } from '../../api/sse'
import { tokenStore } from '../../api/token'

const data = ref(null)
const loading = ref(false)
const error = ref('')
const updatedAt = ref(0)
const streamState = ref('connecting')
const localNow = ref(new Date())

let refreshTimer = null
let closeSse = null
let clockTimer = null
const numberFormat = new Intl.NumberFormat('zh-CN')
const WEEKDAY_LABELS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

const streamStateText = computed(() => ({
  open: '实时推送中',
  connecting: '实时连接中',
  closed: '推送断开'
}[streamState.value] || '未连接'))

const warnings = computed(() => data.value?.warnings || [])
const typeRows = computed(() => {
  const rows = data.value?.resourceTypes || []
  const max = Math.max(1, ...rows.map((row) => Number(row.count || 0)))
  return rows.map((row) => ({
    ...row,
    width: Math.round((Number(row.count || 0) / max) * 100),
    countText: fmt(row.count),
    percentText: `${fmtOne(row.percent)}%`
  }))
})

const topCards = computed(() => {
  const o = data.value?.overview || {}
  const c = data.value?.chat || {}
  return [
    { key: 'students', label: '学生总数', value: fmt(o.students), unit: '人', hint: '学生档案表实时计数', tone: 'cyan', icon: '学' },
    { key: 'resources', label: '资源总数', value: fmt(o.resources), unit: '个', hint: `今日新增 ${fmt(o.todayResources)} 个`, tone: 'violet', icon: '资' },
    { key: 'todayResources', label: '今日新增资源', value: fmt(o.todayResources), unit: '个', hint: '按资源创建时间统计', tone: 'green', icon: '新' },
    { key: 'events', label: '学习事件', value: fmt(o.learningEvents), unit: '条', hint: `今日 ${fmt(o.todayLearningEvents)} 条`, tone: 'amber', icon: '事' },
    { key: 'chats', label: '聊天会话', value: fmt(c.total), unit: '个', hint: `课程群 ${fmt(c.groups)} · 私聊 ${fmt(c.direct)}`, tone: 'cyan', icon: '聊' },
    { key: 'messages', label: '聊天消息', value: fmt(c.messages), unit: '条', hint: `今日 ${fmt(c.todayMessages)} 条`, tone: 'violet', icon: '讯' },
    { key: 'tasks', label: '任务提交', value: fmt(o.taskSubmitted), unit: '个', hint: `成功 ${fmt(o.taskDone)} · 失败 ${fmt(o.taskFailed)}`, tone: 'green', icon: '任' },
    { key: 'successRate', label: '任务成功率', value: fmtOne(o.taskSuccessRate), unit: '%', hint: '累计完成 / (完成 + 失败)', tone: 'rose', icon: '率' }
  ]
})

const learningCards = computed(() => {
  const l = data.value?.learning || {}
  return [
    {
      key: 'profile',
      title: '学习画像',
      value: fmt(l.profileStudents),
      unit: '名',
      hint: '名已建画像学生',
      meta: `画像版本累计 ${fmt(l.profileVersionTotal)} · 平均置信度 ${fmtConfidence(l.profileAvgConfidence)}`,
      percent: clamp(Number(l.profileAvgConfidence || 0) * 100)
    },
    {
      key: 'quiz',
      title: '练习题库',
      value: fmt(l.quizResources),
      unit: '套',
      hint: '套题库资源',
      meta: `提交 ${fmt(l.quizSubmissions)} 次 · 平均得分 ${fmtOne(l.quizAvgScore)}`,
      percent: clamp(Number(l.quizAvgScore || 0))
    },
    {
      key: 'assessment',
      title: '效果评估',
      value: fmtOne(l.latestAssessmentScore),
      unit: '分',
      hint: '最新综合得分',
      meta: `报告 ${fmt(l.assessmentReports)} 份 · 周期 ${l.latestAssessmentPeriod || '—'}`,
      percent: clamp(Number(l.latestAssessmentScore || 0))
    },
    {
      key: 'path',
      title: '学习路径',
      value: fmt(l.paths),
      unit: '条',
      hint: '条学习路径',
      meta: `节点 ${fmt(l.pathNodes)} 个 · 已完成 ${fmt(l.pathNodesDone)} 个`,
      percent: clamp(Number(l.pathCompletionRate || 0))
    }
  ]
})

const behaviorCards = computed(() => {
  const m = data.value?.learningMetrics || {}
  const students = Number(data.value?.overview?.students || 0)
  const active = Number(m.activeStudents || 0)
  return [
    {
      key: 'active',
      title: '活跃学生（24h）',
      value: fmt(m.activeStudents),
      unit: '人',
      hint: `占学生总数 ${fmtOne(students > 0 ? (active * 100) / students : 0)}% · 按 learning_events 去重`,
      percent: clamp(students > 0 ? (active * 100) / students : 0),
      tone: 'cyan'
    },
    {
      key: 'completion',
      title: '资源完成率',
      value: fmtOne(m.resourceCompletionRate),
      unit: '%',
      hint: `完成 ${fmt(m.resourceCompleteCount)} / 打开 ${fmt(m.resourceOpenCount)}`,
      percent: clamp(m.resourceCompletionRate),
      tone: 'green'
    },
    {
      key: 'quiz',
      title: '测验正确率',
      value: fmtOne(m.quizAccuracy),
      unit: '分',
      hint: '近 7 天 quiz_records 平均分',
      percent: clamp(m.quizAccuracy),
      tone: 'amber'
    },
    {
      key: 'recommendation',
      title: '推荐点击率',
      value: fmtOne(m.recommendationClickRate),
      unit: '%',
      hint: `点击 ${fmt(m.recommendationClickCount)} / 推荐 ${fmt(m.recommendationResultCount)}`,
      percent: clamp(m.recommendationClickRate),
      tone: 'violet'
    }
  ]
})

const trendLines = computed(() => {
  const points = data.value?.trends || []
  const defs = [
    { key: 'resources', label: '新增资源', color: '#22d3ee' },
    { key: 'learningEvents', label: '学习事件', color: '#8b5cf6' },
    { key: 'messages', label: '聊天消息', color: '#34d399' }
  ]
  return defs.map((def) => {
    const values = points.map((point) => Number(point[def.key] || 0))
    const max = Math.max(1, ...values)
    const count = values.length
    const coordinates = values
      .map((value, index) => {
        const x = count > 1 ? 34 + (index * 586) / (count - 1) : 320
        const y = 158 - (value / max) * 140
        return `${x.toFixed(1)},${y.toFixed(1)}`
      })
      .join(' ')
    return { ...def, points: coordinates, latest: values[count - 1] || 0 }
  })
})

const trendLabels = computed(() => (data.value?.trends || []).map((point) => point.date))
const groupWidth = computed(() => {
  const chat = data.value?.chat || {}
  const total = Number(chat.total || 0)
  return total > 0 ? (Number(chat.groups || 0) / total) * 100 : 0
})
const directWidth = computed(() => {
  const chat = data.value?.chat || {}
  const total = Number(chat.total || 0)
  return total > 0 ? (Number(chat.direct || 0) / total) * 100 : 0
})

function labelX(index) {
  const count = trendLabels.value.length
  if (count <= 1) return 320
  return 34 + (index * 586) / (count - 1)
}

function fmt(value) {
  const n = Number(value ?? 0)
  return Number.isFinite(n) ? numberFormat.format(n) : '0'
}

/** 小数最多保留一位；整数不显示 .0，和截图中 81% / 37 的观感一致。 */
function fmtOne(value) {
  const n = Number(value ?? 0)
  if (!Number.isFinite(n)) return '0'
  return Number.isInteger(n) ? String(n) : n.toFixed(1)
}

function fmtConfidence(value) {
  const n = Number(value ?? 0)
  if (!Number.isFinite(n) || n === 0) return '0'
  return String(Number(n.toFixed(2)))
}

function clamp(value) {
  const n = Number(value || 0)
  return Math.min(100, Math.max(0, Number.isFinite(n) ? n : 0))
}

function statusLabel(status) {
  return { PUBLISHED: '已发布', IN_REVIEW: '审核中', DRAFT: '草稿', REJECTED: '已驳回' }[status] || status || '未知'
}

function typeTone(type) {
  return { DOC: 'cyan', MINDMAP: 'violet', QUIZ: 'amber', READING: 'green', VIDEO_SCRIPT: 'rose', CODE: 'blue' }[type] || 'cyan'
}

function formatTime(timestamp) {
  if (!timestamp) return '—'
  const date = new Date(timestamp)
  return `${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

const updatedText = computed(() =>
  updatedAt.value ? new Date(updatedAt.value).toLocaleTimeString('zh-CN', { hour12: false }) : '尚未更新'
)

const localTimeText = computed(() => {
  const date = localNow.value
  return [date.getHours(), date.getMinutes(), date.getSeconds()]
    .map((value) => String(value).padStart(2, '0'))
    .join(':')
})

const localDateText = computed(() => {
  const date = localNow.value
  const ymd = [
    date.getFullYear(),
    String(date.getMonth() + 1).padStart(2, '0'),
    String(date.getDate()).padStart(2, '0')
  ].join('-')
  return `${ymd} ${WEEKDAY_LABELS[date.getDay()]}`
})

function applySnapshot(snapshot) {
  if (!snapshot) return
  data.value = snapshot
  updatedAt.value = snapshot.generatedAt || Date.now()
  error.value = ''
}

async function load() {
  if (loading.value) return
  loading.value = true
  try {
    const res = await getBusinessDashboard()
    applySnapshot(res.data)
  } catch (e) {
    error.value = e?.userMessage || e?.message || '业务数据读取失败'
  } finally {
    loading.value = false
  }
}

function connectStream() {
  closeSse?.()
  streamState.value = 'connecting'
  closeSse = openSse('/api/admin/dashboard/business/stream', {
    getToken: () => tokenStore.get(),
    onOpen: () => { streamState.value = 'open' },
    onEvent: (name, payload) => {
      if (name === 'ready') {
        streamState.value = 'open'
        return
      }
      if (name === 'business') {
        applySnapshot(payload)
        streamState.value = 'open'
      }
    },
    onError: () => { streamState.value = 'closed' }
  })
}

function onVisibilityChange() {
  if (!document.hidden) load()
}

onMounted(() => {
  load()
  connectStream()
  // 右上角本地时钟：完全由浏览器本地时间驱动，每秒刷新一次。
  clockTimer = setInterval(() => { localNow.value = new Date() }, 1000)
  // SSE 是主通道；这里保留 30 秒兜底，断流期间页面也不会停在旧数据上。
  refreshTimer = setInterval(() => {
    if (!document.hidden) load()
  }, 30000)
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
  if (refreshTimer) clearInterval(refreshTimer)
  closeSse?.()
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<style scoped>
.biz-dashboard {
  --bd-panel: rgba(13, 27, 51, 0.72);
  --bd-border: rgba(56, 189, 248, 0.16);
  --bd-text: #e5f2ff;
  --bd-muted: #7f9ab8;
  --bd-dim: #5f7e9f;
  position: relative;
  margin: -22px;
  padding: 20px 26px 26px;
  min-height: calc(100vh - 62px);
  color: var(--bd-text);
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

.header-copy {
  min-width: 0;
}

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
  color: var(--bd-muted);
  white-space: nowrap;
}

.local-timer {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
  min-width: 138px;
  padding: 4px 2px 4px 14px;
  border-left: 1px solid rgba(148, 163, 184, 0.22);
}

.local-timer-time {
  color: #e0f2fe;
  font-size: 21px;
  font-weight: 700;
  line-height: 1.1;
  letter-spacing: 1.5px;
  font-variant-numeric: tabular-nums;
  text-shadow: 0 0 20px rgba(125, 211, 252, 0.28);
}

.local-timer-date {
  color: var(--bd-muted);
  font-size: 10px;
  white-space: nowrap;
}

:deep(.el-alert) {
  margin-top: 12px;
  border-radius: 10px;
}

.data-state {
  min-height: 420px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  color: var(--bd-muted);
  font-size: 13px;
}

.state-error {
  color: #fca5a5;
}

.state-spinner {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  border: 2px solid rgba(34, 211, 238, 0.2);
  border-top-color: #22d3ee;
  animation: spin 0.9s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-top: 16px;
}

.kpi-card {
  position: relative;
  min-width: 0;
  padding: 14px 16px 13px 18px;
  border-radius: 14px;
  border: 1px solid rgba(125, 211, 252, 0.14);
  background: linear-gradient(145deg, rgba(16, 32, 60, 0.92), rgba(9, 18, 36, 0.88));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.03);
  overflow: hidden;
  transition: border-color 0.2s ease, transform 0.2s ease;
}

.kpi-card:hover {
  border-color: color-mix(in srgb, var(--accent, #22d3ee) 35%, transparent);
  transform: translateY(-1px);
}

.kpi-card::before {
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

.kpi-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.kpi-label {
  font-size: 11px;
  letter-spacing: 0.8px;
  color: #8fb0d4;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.kpi-icon {
  width: 28px;
  height: 28px;
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  border-radius: 8px;
  border: 1px solid color-mix(in srgb, var(--accent, #22d3ee) 30%, transparent);
  background: color-mix(in srgb, var(--accent, #22d3ee) 12%, transparent);
  color: var(--accent, #22d3ee);
  font-size: 12px;
  font-weight: 700;
}

.kpi-value {
  margin-top: 8px;
  font-size: 28px;
  font-weight: 800;
  line-height: 1;
  color: #f2fbff;
  font-variant-numeric: tabular-nums;
}

.kpi-unit {
  margin-left: 6px;
  font-size: 12px;
  font-weight: 400;
  color: var(--bd-muted);
}

.kpi-hint {
  margin-top: 8px;
  font-size: 11px;
  line-height: 1.5;
  color: var(--bd-dim);
  white-space: normal;
}

.panel {
  margin-top: 16px;
  padding: 18px 20px;
  border-radius: 16px;
  border: 1px solid var(--bd-border);
  background: var(--bd-panel);
  backdrop-filter: blur(8px);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.025), 0 16px 36px rgba(2, 6, 23, 0.22);
}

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
  color: var(--bd-muted);
}

.panel-total {
  font-size: 11px;
  color: var(--bd-muted);
}

.learning-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.learning-card {
  padding: 14px 16px;
  border-radius: 12px;
  border: 1px solid rgba(125, 211, 252, 0.12);
  background: rgba(10, 22, 42, 0.72);
  transition: border-color 0.2s ease;
}

.learning-card:hover {
  border-color: rgba(125, 211, 252, 0.28);
}

.learning-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
}

.learning-title {
  font-size: 13px;
  color: #cfeaff;
}

.learning-value {
  font-size: 26px;
  font-weight: 800;
  color: #f2fbff;
  font-variant-numeric: tabular-nums;
}

.learning-value small {
  margin-left: 4px;
  font-size: 11px;
  font-weight: 400;
  color: var(--bd-muted);
}

.learning-hint {
  margin-top: 4px;
  font-size: 11px;
  color: var(--bd-muted);
}

.mini-track {
  height: 5px;
  margin: 10px 0 8px;
  border-radius: 999px;
  background: rgba(56, 189, 248, 0.08);
  overflow: hidden;
}

.mini-track i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--accent, #22d3ee), #3b82f6);
  transition: width 0.4s ease;
}

.learning-meta {
  font-size: 11px;
  color: var(--bd-dim);
  line-height: 1.6;
}

.two-col {
  display: grid;
  grid-template-columns: 1.15fr 1fr;
  gap: 16px;
}

.two-col > .panel {
  margin-top: 16px;
}

.type-list {
  display: flex;
  flex-direction: column;
  gap: 13px;
}

.type-row {
  display: grid;
  grid-template-columns: 88px minmax(0, 1fr) 108px;
  align-items: center;
  gap: 12px;
}

.type-label {
  font-size: 13px;
  color: #c9e6ff;
}

.type-track {
  height: 10px;
  border-radius: 999px;
  background: rgba(56, 189, 248, 0.08);
  overflow: hidden;
}

.type-track i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #22d3ee, #3b82f6);
  box-shadow: 0 0 12px rgba(34, 211, 238, 0.35);
  transition: width 0.4s ease;
}

.type-count {
  text-align: right;
  font-size: 13px;
  color: #dff4ff;
  font-variant-numeric: tabular-nums;
}

.type-count small {
  margin-left: 6px;
  font-size: 11px;
  color: var(--bd-muted);
}

.status-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
  padding-top: 13px;
  border-top: 1px dashed rgba(56, 189, 248, 0.14);
}

.status-chip {
  padding: 5px 10px;
  border-radius: 999px;
  border: 1px solid rgba(56, 189, 248, 0.18);
  background: rgba(9, 21, 40, 0.78);
  font-size: 11px;
  color: var(--bd-muted);
}

.status-chip b {
  margin-left: 4px;
  color: #e5f2ff;
  font-variant-numeric: tabular-nums;
}

.status-published { border-color: rgba(52, 211, 153, 0.28); }
.status-published b { color: #6ee7b7; }
.status-in_review { border-color: rgba(251, 191, 36, 0.28); }
.status-in_review b { color: #fcd34d; }
.status-draft { border-color: rgba(56, 189, 248, 0.28); }
.status-draft b { color: #7dd3fc; }
.status-rejected { border-color: rgba(248, 113, 113, 0.28); }
.status-rejected b { color: #fca5a5; }

.chat-tiles {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.chat-tile {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: 14px 16px;
  border-radius: 12px;
  border: 1px solid rgba(56, 189, 248, 0.14);
  background: rgba(9, 21, 40, 0.78);
}

.chat-tile span {
  font-size: 13px;
  color: #c9e6ff;
}

.chat-tile b {
  font-size: 26px;
  font-weight: 800;
  color: #f2fbff;
  font-variant-numeric: tabular-nums;
}

.chat-split {
  display: flex;
  height: 8px;
  margin-top: 14px;
  border-radius: 999px;
  background: rgba(56, 189, 248, 0.08);
  overflow: hidden;
}

.chat-split .group {
  background: linear-gradient(90deg, #22d3ee, #3b82f6);
}

.chat-split .direct {
  background: #8b5cf6;
}

.chat-summary {
  margin-top: 12px;
  font-size: 12px;
  line-height: 1.8;
  color: var(--bd-muted);
}

.chat-summary b {
  color: #dff4ff;
  font-weight: 600;
}

.behavior-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.behavior-card {
  padding: 14px 16px;
  border-radius: 12px;
  border: 1px solid rgba(56, 189, 248, 0.14);
  background: rgba(9, 21, 40, 0.78);
}

.behavior-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  font-size: 13px;
  color: #cfeaff;
}

.behavior-head b {
  font-size: 24px;
  font-weight: 800;
  color: #f2fbff;
  font-variant-numeric: tabular-nums;
}

.behavior-head small {
  margin-left: 4px;
  font-size: 11px;
  font-weight: 400;
  color: var(--bd-muted);
}

.behavior-hint {
  font-size: 11px;
  color: var(--bd-dim);
  line-height: 1.6;
}

.trend-chart {
  width: 100%;
  height: 205px;
  display: block;
  border-radius: 10px;
  background: rgba(5, 12, 26, 0.55);
}

.grid {
  stroke: rgba(56, 189, 248, 0.1);
  stroke-width: 1;
}

.axis-label {
  fill: #5f7e9f;
  font-size: 10px;
  font-family: inherit;
}

.trend-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  margin-top: 10px;
  font-size: 11px;
  color: var(--bd-muted);
}

.trend-legend span {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.trend-legend i {
  display: inline-block;
  width: 16px;
  height: 3px;
  border-radius: 2px;
}

.trend-legend b {
  color: #dff4ff;
  font-variant-numeric: tabular-nums;
}

.recent-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.recent-item {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding-bottom: 12px;
  border-bottom: 1px dashed rgba(56, 189, 248, 0.12);
}

.recent-item:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.type-badge {
  padding: 4px 8px;
  border-radius: 6px;
  border: 1px solid color-mix(in srgb, var(--accent, #22d3ee) 35%, transparent);
  background: color-mix(in srgb, var(--accent, #22d3ee) 10%, transparent);
  color: var(--accent, #22d3ee);
  font-size: 10px;
  white-space: nowrap;
}

.recent-topic {
  font-size: 13px;
  color: #e1f3ff;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.recent-meta {
  margin-top: 4px;
  font-size: 11px;
  color: var(--bd-muted);
}

.recent-time {
  font-size: 11px;
  color: var(--bd-dim);
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.empty-hint {
  padding: 22px 0;
  text-align: center;
  font-size: 12px;
  color: var(--bd-muted);
}

.dashboard-foot {
  margin: 18px 2px 0;
  font-size: 11px;
  line-height: 1.8;
  color: var(--bd-dim);
  text-align: center;
}

@media (max-width: 1180px) {
  .kpi-grid,
  .learning-grid,
  .behavior-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .two-col {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .biz-dashboard {
    margin: -14px;
    padding: 16px;
  }

  .kpi-grid,
  .learning-grid,
  .behavior-grid,
  .chat-tiles {
    grid-template-columns: 1fr;
  }

  .dashboard-header {
    padding: 16px;
  }

  .brand-mark {
    width: 38px;
    height: 38px;
    border-radius: 10px;
    font-size: 13px;
  }

  .dashboard-title {
    font-size: 22px;
  }

  .type-row {
    grid-template-columns: 74px minmax(0, 1fr) 86px;
  }

  .header-right {
    width: 100%;
  }
}
</style>
