<template>
  <div class="log-page">
    <!-- 工具条：筛选 + 实时控制 -->
    <el-card shadow="never" :body-style="{ padding: '12px' }">
      <div class="toolbar">
        <el-select v-model="filter.channel" size="small" style="width: 120px">
          <el-option v-for="ch in CHANNELS" :key="ch.value" :label="ch.label" :value="ch.value" />
        </el-select>
        <el-select
          v-model="filter.level"
          size="small"
          clearable
          placeholder="全部级别"
          style="width: 130px"
        >
          <el-option v-for="lv in LEVELS" :key="lv" :label="lv + ' 及以上'" :value="lv" />
        </el-select>
        <el-input
          v-model="filter.keyword"
          size="small"
          clearable
          placeholder="搜索消息 / 异常堆栈 / logger / traceId"
          style="width: 270px"
        />
        <el-input
          v-model="filter.logger"
          size="small"
          clearable
          placeholder="logger 关键词，如 agent 或 TutorAgent"
          style="width: 250px"
        />
        <el-button size="small" type="primary" plain :loading="loading" @click="reload">查询</el-button>

        <div class="spacer" />

        <span class="stream-state" :class="streamState">
          <i class="dot" />{{ streamStateText }}
        </span>
        <el-switch v-model="realtime" size="small" active-text="实时" @change="toggleRealtime" />
        <el-switch v-model="autoScroll" size="small" active-text="自动滚动" />
        <el-button size="small" @click="clear">清空</el-button>
      </div>

      <div class="meta">
        <span>显示 <b>{{ logs.length }}</b> 条</span>
        <span v-if="isFiltering" class="hit">命中 <b>{{ matchInfo.matched }}</b> / 扫描 {{ matchInfo.scanned }}</span>
        <span>缓冲 {{ stats.memorySize ?? 0 }} / {{ stats.memoryCapacity ?? 0 }}</span>
        <span>累计写入 {{ stats.totalAppended ?? 0 }}</span>
        <span v-if="stats.evicted">已淘汰 {{ stats.evicted }}</span>
        <span v-if="stats.asyncDropped">异步丢弃 {{ stats.asyncDropped }}</span>
        <span>队列积压 {{ stats.asyncQueueSize ?? 0 }}</span>
        <span>根级别 {{ stats.rootLevel ?? '-' }}</span>
        <span>订阅 {{ stats.subscribers ?? 0 }}</span>
        <span
          v-for="(count, lv) in stats.levelCounts || {}"
          :key="lv"
          class="level-count"
          :class="'lv-' + String(lv).toLowerCase()"
        >{{ lv }} {{ count }}</span>
        <span class="channel-count">
          通道：系统 {{ stats.channelCounts?.SYSTEM ?? 0 }} / 操作 {{ stats.channelCounts?.OPERATION ?? 0 }} / 登录 {{ stats.channelCounts?.LOGIN ?? 0 }}
        </span>
      </div>
    </el-card>

    <!-- 日志面板 -->
    <el-card shadow="never" class="console-card" :body-style="{ padding: '0' }">
      <div ref="consoleRef" class="console">
        <div v-if="!logs.length" class="empty">
          {{ isFiltering ? '没有匹配的日志：试试更短的关键字，或点「清空」后再筛' : '暂无日志。点击下方「演示」区的按钮生成一些，或刷新页面看启动日志。' }}
        </div>
        <template v-for="item in logs" :key="item.seq">
          <div class="line" :class="'lv-' + item.level.toLowerCase()">
            <span class="time">{{ item.time.slice(11) }}</span>
            <span class="lv">{{ item.level }}</span>
            <span
              class="logger clickable"
              :title="item.logger + '（点击按此 logger 过滤）'"
              @click="filterByLogger(item.logger)"
            >{{ item.shortLogger }}</span>
            <span
              v-if="item.traceId"
              class="trace"
              title="点击按 traceId 过滤"
              @click="filterByTrace(item.traceId)"
            >{{ item.traceId }}</span>
            <span v-else class="trace muted">-</span>
            <span class="msg">{{ item.message }}</span>
            <span v-if="item.throwable" class="stack-btn" @click="toggleStack(item.seq)">
              {{ expanded.has(item.seq) ? '收起' : '堆栈' }}
            </span>
          </div>
          <pre v-if="item.throwable && expanded.has(item.seq)" class="stack">{{ item.throwable }}</pre>
        </template>
      </div>
    </el-card>

    <!-- 演示区：把框架能力变成可点的按钮 -->
    <el-card shadow="never" :body-style="{ padding: '12px' }">
      <div class="toolbar">
        <el-select v-model="demo.level" size="small" style="width: 110px">
          <el-option v-for="lv in LEVELS" :key="lv" :label="lv" :value="lv" />
        </el-select>
        <el-input
          v-model="demo.message"
          size="small"
          placeholder="日志内容，支持 {} 占位符"
          style="width: 300px"
          @keyup.enter="writeOne"
        />
        <el-button size="small" @click="writeOne">打一条日志</el-button>
        <el-button size="small" type="primary" :loading="running" @click="runScenario">
          模拟资源生成链路
        </el-button>
        <el-button size="small" type="warning" :loading="running" @click="throwError">抛一个异常</el-button>
        <el-button size="small" @click="burst(100)">压测 100 条</el-button>
        <el-button size="small" @click="burst(2000)">压测 2000 条</el-button>
      </div>
      <div class="hint">
        日志同时输出到：控制台、<code>backend/data/logs/app-yyyy-MM-dd.log</code>、下方内存缓冲（页面）。
        级别不满足的日志连参数都不会被拼接，开销接近于零。
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  burstDemoLogs,
  clearLogs,
  getLogStats,
  queryLogs,
  runDemoScenario,
  throwDemoException,
  writeDemoLog
} from '../api'

const LEVELS = ['DEBUG', 'INFO', 'WARN', 'ERROR']
const WEIGHT = { DEBUG: 10, INFO: 20, WARN: 30, ERROR: 40 }
const MAX_ROWS = 1000

/**
 * 通道筛选。系统日志页默认只看 SYSTEM，避免业务写操作混进来；
 * 想追原始日志行时可以切到「全部通道」。
 */
const CHANNELS = [
  { value: 'SYSTEM', label: '系统日志' },
  { value: 'OPERATION', label: '操作日志' },
  { value: 'LOGIN', label: '登录日志' },
  { value: '', label: '全部通道' }
]

const logs = ref([])
const loading = ref(false)
const running = ref(false)
const realtime = ref(true)
const autoScroll = ref(true)
const stats = ref({})
const matchInfo = ref({ scanned: 0, matched: 0 })
const streamState = ref('closed')
const expanded = ref(new Set())
const consoleRef = ref(null)

const filter = reactive({ channel: 'SYSTEM', level: '', keyword: '', logger: '' })
const demo = reactive({ level: 'INFO', message: '演示日志：学生 {} 打开了资源 {}' })

let eventSource = null
let statsTimer = null
let reloadTimer = null

const streamStateText = computed(() => ({
  open: '已连接',
  connecting: '连接中',
  closed: '未连接'
}[streamState.value] || '未连接'))

/** 是否有筛选条件生效，决定「命中 N 条」与空状态文案 */
const isFiltering = computed(() => !!(filter.level || filter.keyword.trim() || filter.logger.trim()))

// ---------------------------------------------------------------------------
// 数据
// ---------------------------------------------------------------------------

/**
 * 本地过滤：实时流收到的是全量日志，必须与后端 /api/logs 的规则逐条对齐，
 * 否则会出现「查询结果对、新推来的日志却不符合条件」的撕裂感。
 * 对齐点：logger 用包含匹配（支持短名）、关键字含异常堆栈、多关键字同时命中。
 */
function matches(item) {
  // 通道是粗筛：系统 / 操作 / 登录，先决定「这是哪一类日志」
  if (filter.channel && item.channel !== filter.channel) return false

  if (filter.level && (WEIGHT[item.level] ?? 0) < WEIGHT[filter.level]) return false

  if (filter.logger) {
    const kw = filter.logger.trim().toLowerCase()
    const name = (item.logger || '').toLowerCase()
    const shortName = (item.shortLogger || '').toLowerCase()
    if (!name.includes(kw) && !shortName.includes(kw)) return false
  }

  if (filter.keyword) {
    const terms = filter.keyword.trim().toLowerCase().split(/\s+/).filter(Boolean)
    const hay = `${item.message || ''}\n${item.logger || ''}\n${item.traceId || ''}\n${item.throwable || ''}`
      .toLowerCase()
    if (!terms.every((term) => hay.includes(term))) return false
  }
  return true
}

function merge(incoming) {
  if (!incoming || !incoming.length) return
  const map = new Map(logs.value.map((item) => [item.seq, item]))
  let added = 0
  for (const item of incoming) {
    // seq 去重：历史接口与实时流可能给出同一条日志
    if (map.has(item.seq) || !matches(item)) continue
    map.set(item.seq, item)
    added++
  }
  if (!added) return
  const sorted = Array.from(map.values()).sort((a, b) => a.seq - b.seq)
  logs.value = sorted.slice(-MAX_ROWS)
  if (autoScroll.value) scrollToBottom()
}

async function reload() {
  loading.value = true
  try {
    const res = await queryLogs({
      channel: filter.channel || undefined,
      level: filter.level || undefined,
      keyword: filter.keyword || undefined,
      logger: filter.logger || undefined,
      limit: 500
    })
    // 后端已按条件过滤，本地再过一遍同一套规则，保证与实时流表现一致
    logs.value = (res.data?.items || []).filter(matches).slice(-MAX_ROWS)
    matchInfo.value = { scanned: res.data?.scanned ?? 0, matched: res.data?.matched ?? 0 }
    if (autoScroll.value) scrollToBottom()
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  try {
    const res = await getLogStats()
    stats.value = res.data || {}
  } catch {
    // 统计失败不影响主功能
  }
}

function scrollToBottom() {
  nextTick(() => {
    const el = consoleRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

// ---------------------------------------------------------------------------
// 实时流
// ---------------------------------------------------------------------------

function connect() {
  disconnect()
  if (!realtime.value) {
    streamState.value = 'closed'
    return
  }
  streamState.value = 'connecting'
  eventSource = new EventSource('/api/logs/stream')
  eventSource.onopen = () => { streamState.value = 'open' }
  eventSource.addEventListener('ready', () => { streamState.value = 'open' })
  eventSource.addEventListener('logs', (evt) => {
    try {
      merge(JSON.parse(evt.data))
    } catch {
      // 单条坏包直接丢弃，不影响后续
    }
  })
  // EventSource 自带重连，这里只更新状态，不手工重连
  eventSource.onerror = () => { streamState.value = 'closed' }
}

function disconnect() {
  if (eventSource) {
    eventSource.close()
    eventSource = null
  }
}

function toggleRealtime(value) {
  if (value) connect()
  else disconnect()
}

// ---------------------------------------------------------------------------
// 交互
// ---------------------------------------------------------------------------

function toggleStack(seq) {
  if (expanded.value.has(seq)) expanded.value.delete(seq)
  else expanded.value.add(seq)
}

function filterByTrace(traceId) {
  filter.keyword = traceId
}

/** 点 logger 列即可筛该来源，省得手敲全名 */
function filterByLogger(loggerName) {
  filter.logger = loggerName
}

// 筛选条件一变就自动查询（300ms 防抖），不用再按回车
watch(
  () => [filter.channel, filter.level, filter.keyword, filter.logger],
  () => {
    if (reloadTimer) clearTimeout(reloadTimer)
    reloadTimer = setTimeout(reload, 300)
  }
)

async function clear() {
  await clearLogs()
  logs.value = []
  expanded.value.clear()
  await loadStats()
  ElMessage.success('已清空页面缓冲（文件日志保留）')
}

async function writeOne() {
  const res = await writeDemoLog({ level: demo.level, message: demo.message })
  ElMessage.success(`已写入 ${res.data?.level} 日志`)
}

async function runScenario() {
  running.value = true
  try {
    const res = await runDemoScenario()
    ElMessage.success(`链路演示完成：${(res.data || []).join(' → ')}`)
  } finally {
    running.value = false
  }
}

async function throwError() {
  running.value = true
  try {
    // 预期是 500：这里只关心日志里有没有完整堆栈
    await throwDemoException()
  } catch {
    // 全局异常处理器已记录日志，前端不再重复提示
  } finally {
    running.value = false
  }
}

async function burst(count) {
  const res = await burstDemoLogs(count)
  ElMessage.success(`已写入 ${res.data?.written} 条，观察缓冲与队列指标`)
  loadStats()
}

// ---------------------------------------------------------------------------

onMounted(async () => {
  // 先连实时流再拉历史：两段用 seq 去重，避免中间漏掉日志
  connect()
  await reload()
  await loadStats()
  statsTimer = setInterval(loadStats, 3000)
})

onBeforeUnmount(() => {
  disconnect()
  if (statsTimer) clearInterval(statsTimer)
  if (reloadTimer) clearTimeout(reloadTimer)
})
</script>

<style scoped>
.log-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.spacer {
  flex: 1;
}

.meta {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #909399;
}

.level-count {
  font-variant-numeric: tabular-nums;
}

.channel-count {
  font-variant-numeric: tabular-nums;
}

.console-card {
  flex: 1;
  min-height: 0;
}

.console {
  height: calc(100vh - 460px);
  min-height: 260px;
  overflow: auto;
  background: #1b1d23;
  color: #d4d7dd;
  font-family: Consolas, 'JetBrains Mono', Menlo, monospace;
  font-size: 12px;
  line-height: 1.7;
  padding: 8px 12px;
}

.line {
  display: flex;
  gap: 8px;
  padding: 1px 0;
  border-radius: 2px;
  white-space: pre-wrap;
  word-break: break-word;
}

.line:hover {
  background: rgba(255, 255, 255, 0.05);
}

.time {
  flex: 0 0 80px;
  color: #7f8698;
}

.lv {
  flex: 0 0 46px;
  font-weight: 600;
}

.logger {
  flex: 0 0 160px;
  color: #8ab4f8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.logger.clickable {
  cursor: pointer;
}

.logger.clickable:hover {
  text-decoration: underline;
}

.hit {
  color: #409eff;
}

.trace {
  flex: 0 0 96px;
  color: #b39ddb;
  cursor: pointer;
}

.trace.muted {
  color: #4a4f5c;
  cursor: default;
}

.msg {
  flex: 1;
}

.stack-btn {
  flex: 0 0 auto;
  color: #8ab4f8;
  cursor: pointer;
}

.stack {
  margin: 4px 0 8px 86px;
  padding: 8px 10px;
  background: #262a33;
  border-left: 2px solid #ff6b6b;
  color: #ffb3b3;
  white-space: pre-wrap;
  font-size: 11px;
  line-height: 1.6;
}

.empty {
  padding: 32px;
  text-align: center;
  color: #6b7280;
}

.stream-state {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: #909399;
}

.stream-state .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c0c4cc;
  display: inline-block;
}

.stream-state.open .dot {
  background: #67c23a;
}

.stream-state.connecting .dot {
  background: #e6a23c;
}

.lv-error .lv,
.lv-error .msg {
  color: #ff6b6b;
}

.lv-warn .lv,
.lv-warn .msg {
  color: #ffb454;
}

.lv-info .lv {
  color: #4ec9b0;
}

.lv-debug .lv {
  color: #7dcfff;
}

.lv-trace .lv {
  color: #8b93a7;
}

.level-count.lv-error {
  color: #f56c6c;
}

.level-count.lv-warn {
  color: #e6a23c;
}

.hint {
  margin-top: 10px;
  font-size: 12px;
  color: #909399;
  line-height: 1.7;
}

.hint code {
  background: #f4f4f5;
  padding: 1px 4px;
  border-radius: 3px;
  color: #606266;
}
</style>
