<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">日志控制台</h1>
        <p class="page-subtitle">按级别与关键字筛选运行日志，支持实时流、级别热更新与演示链路。</p>
      </div>
    </header>

    <div class="log-page">
      <!-- 工具条：筛选 + 实时控制 -->
    <el-card shadow="never" :body-style="{ padding: '16px' }">
      <!-- 后端没返回通道信息时，说明它还是旧版本：直接说清楚，别让人以为筛选坏了 -->
      <el-alert
        v-if="stats.memorySize !== undefined && !stats.channelCounts"
        type="warning"
        :closable="false"
        show-icon
        title="后端未返回通道信息（仍是旧版本），请重启后端后再使用分栏筛选"
        style="margin-bottom: 10px"
      />

      <!-- 通道分栏：把同一份日志流按用途切开，回答「这是谁的事」 -->
      <div class="channel-tabs">
        <button
          v-for="tab in CHANNELS"
          :key="tab.value"
          class="channel-tab"
          :class="{ active: filter.channel === tab.value }"
          :title="tab.desc"
          @click="filter.channel = tab.value"
        >
          {{ tab.label }}
          <em>{{ channelCount(tab) }}</em>
        </button>
      </div>

      <div class="toolbar">
        <el-select
          v-model="filter.level"
          size="small"
          clearable
          aria-label="日志级别筛选"
          placeholder="全部级别"
          style="width: 130px"
        >
          <el-option v-for="lv in LEVELS" :key="lv" :label="lv + ' 及以上'" :value="lv" />
        </el-select>
        <el-input
          v-model="filter.keyword"
          size="small"
          clearable
          aria-label="日志关键字搜索"
          placeholder="搜索消息 / 异常堆栈 / logger / traceId"
          style="width: 270px"
        />
        <el-input
          v-model="filter.logger"
          size="small"
          clearable
          aria-label="日志 logger 筛选"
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
    <el-card shadow="never" :body-style="{ padding: '16px' }">
      <div class="toolbar">
        <el-select v-model="demo.level" size="small" aria-label="演示日志级别" style="width: 110px">
          <el-option v-for="lv in LEVELS" :key="lv" :label="lv" :value="lv" />
        </el-select>
        <el-input
          v-model="demo.message"
          size="small"
          aria-label="演示日志内容"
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
        实时日志同时输出到：控制台、自研框架文件 <code>backend/data/logs/app-yyyy-MM-dd.log</code> 与页面内存缓冲。
        SLF4J / @Slf4j 日志经 logback 输出到 <code>system.log</code>（全量）与 <code>error.log</code>（仅 ERROR，含堆栈），格式统一带 traceId。
      </div>
    </el-card>

    <!-- 历史日志文件：内存缓冲重启即失，这里直接查落盘文件 -->
    <el-card shadow="never" :body-style="{ padding: '16px' }">
      <template #header>
        <div class="panel-head">
          <span>历史日志文件（logback 的 system.log / error.log 与自研框架的 app-*.log，落盘可追溯）</span>
          <el-button size="small" :loading="fileLoading" @click="loadLogFiles">刷新文件列表</el-button>
        </div>
      </template>
      <div class="toolbar" style="margin-bottom: 10px">
        <el-select v-model="fileFilter.name" size="small" placeholder="选择日志文件" style="width: 240px" @change="readSelectedFile">
          <el-option v-for="f in logFiles" :key="f.name" :label="`${f.name}（${formatSize(f.size)}）`" :value="f.name" />
        </el-select>
        <el-select v-model="fileFilter.level" size="small" clearable placeholder="全部级别" style="width: 120px">
          <el-option v-for="lv in LEVELS" :key="lv" :label="lv + ' 及以上'" :value="lv" />
        </el-select>
        <el-input
          v-model="fileFilter.keyword"
          size="small"
          clearable
          placeholder="文件内关键字，如 traceId / 异常类名"
          style="width: 250px"
          @keyup.enter="readSelectedFile"
        />
        <el-button size="small" type="primary" plain :loading="fileLoading" @click="readSelectedFile">读取文件</el-button>
        <span v-if="fileResult" class="meta-inline">
          共 {{ fileResult.totalRecords }} 条记录，命中 {{ fileResult.matched }} 条，显示最后 {{ fileResult.items.length }} 条
        </span>
      </div>
      <pre v-if="fileResult && fileResult.items.length" class="file-log">{{ fileResult.items.join('\n\n') }}</pre>
      <div v-else class="empty file-empty">{{ fileResult ? '没有匹配的记录' : '选择日志文件后点击「读取文件」' }}</div>
    </el-card>

    <!-- 持久化操作日志：AOP 切面写入数据库 -->
    <el-card shadow="never" :body-style="{ padding: '16px' }">
      <template #header>
        <div class="panel-head">
          <span>持久化操作日志（AOP 切面写入 sys_operation_log，重启后仍可查询）</span>
          <el-button size="small" :loading="opLoading" @click="loadOperationLogs">刷新</el-button>
        </div>
      </template>
      <div class="toolbar" style="margin-bottom: 10px">
        <el-input v-model="opFilter.keyword" size="small" clearable placeholder="关键字：动作 / URI / traceId / 参数" style="width: 240px" @keyup.enter="reloadOperationLogs" />
        <el-input v-model="opFilter.username" size="small" clearable placeholder="操作人" style="width: 120px" @keyup.enter="reloadOperationLogs" />
        <el-input v-model="opFilter.module" size="small" clearable placeholder="模块，如 资源管理" style="width: 150px" @keyup.enter="reloadOperationLogs" />
        <el-select v-model="opFilter.success" size="small" clearable placeholder="全部结果" style="width: 110px">
          <el-option label="成功" :value="true" />
          <el-option label="失败" :value="false" />
        </el-select>
        <el-button size="small" type="primary" plain @click="reloadOperationLogs">查询</el-button>
      </div>
      <el-table :data="operationLogs" size="small" max-height="300" empty-text="暂无操作日志：调用任意写接口（如审核 / 发布资源）后由切面自动记录">
        <el-table-column label="时间" width="165">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="username" label="操作人" width="100" />
        <el-table-column prop="module" label="模块" width="100" />
        <el-table-column prop="action" label="动作" width="150" show-overflow-tooltip />
        <el-table-column label="请求" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">{{ row.httpMethod }} {{ row.requestUri }}</template>
        </el-table-column>
        <el-table-column label="结果" width="76">
          <template #default="{ row }">
            <el-tag size="small" :type="row.success ? 'success' : 'danger'">{{ row.success ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="costMs" label="耗时(ms)" width="90" />
        <el-table-column label="traceId" width="120">
          <template #default="{ row }">
            <span v-if="row.traceId" class="trace" title="点击在上方实时日志中筛选该 traceId" @click="filter.keyword = row.traceId">{{ row.traceId }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="meta" style="margin-top: 8px">
        <span>共 {{ opTotal }} 条</span>
        <el-pagination
          size="small"
          layout="prev, pager, next"
          :total="opTotal"
          :page-size="opPage.size"
          :current-page="opPage.page + 1"
          @current-change="onOpPageChange"
        />
      </div>
    </el-card>

    <!-- 数据变更日志与恢复 -->
    <el-card shadow="never" :body-style="{ padding: '16px' }">
      <template #header>
        <div class="panel-head">
          <span>数据变更日志与恢复（记录变更前后字段，可按日志把记录恢复到变更前）</span>
          <el-button size="small" :loading="changeLoading" @click="loadDataChanges">刷新</el-button>
        </div>
      </template>
      <el-table :data="dataChanges" size="small" max-height="300" empty-text="暂无数据变更：审核 / 发布资源、启停用户后自动记录">
        <el-table-column label="时间" width="165">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="tableName" label="表" width="105" />
        <el-table-column prop="rowId" label="行 ID" width="70" />
        <el-table-column prop="summary" label="变更摘要" min-width="190" show-overflow-tooltip />
        <el-table-column prop="operator" label="操作人" width="95" />
        <el-table-column label="变更前 → 变更后" min-width="230">
          <template #default="{ row }">
            <span class="diff">{{ row.beforeJson }} → {{ row.afterJson }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="82">
          <template #default="{ row }">
            <el-tag size="small" :type="row.restored ? 'info' : 'warning'">{{ row.restored ? '已恢复' : '可恢复' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="92">
          <template #default="{ row }">
            <el-button
              size="small"
              type="warning"
              plain
              :disabled="row.restored"
              :loading="restoringId === row.id"
              @click="restoreChange(row)"
            >恢复</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="meta" style="margin-top: 8px">
        <span>共 {{ changeTotal }} 条</span>
        <el-pagination
          size="small"
          layout="prev, pager, next"
          :total="changeTotal"
          :page-size="changePage.size"
          :current-page="changePage.page + 1"
          @current-change="onChangePageChange"
        />
      </div>
    </el-card>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  burstDemoLogs,
  clearLogs,
  getLogStats,
  listLogFiles,
  queryDataChanges,
  queryLogs,
  queryOperationLogs,
  readLogFile,
  restoreDataChange,
  runDemoScenario,
  throwDemoException,
  writeDemoLog
} from '../../api'
import { openSse } from '../../api/sse'
import { tokenStore } from '../../api/token'

const LEVELS = ['DEBUG', 'INFO', 'WARN', 'ERROR']
const WEIGHT = { DEBUG: 10, INFO: 20, WARN: 30, ERROR: 40 }
const MAX_ROWS = 1000

/**
 * 通道分栏。value 为空串表示「全部」，其余与后端 LogChannel 枚举一一对应。
 * 分类由后端推导（见 LogChannel.of），前端只负责按 channel 字段筛。
 */
const CHANNELS = [
  { value: '', label: '全部', desc: '不区分通道' },
  { value: 'SYSTEM', label: '系统日志', desc: '框架、Spring、异常、HTTP 访问记录' },
  { value: 'OPERATION', label: '操作日志', desc: '消息、资源、上传等业务变更' },
  { value: 'LOGIN', label: '登录日志', desc: '身份签发、会话失效、验签失败' }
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

const filter = reactive({ channel: '', level: '', keyword: '', logger: '' })
const demo = reactive({ level: 'INFO', message: '演示日志：学生 {} 打开了资源 {}' })

// 历史日志文件
const logFiles = ref([])
const fileLoading = ref(false)
const fileResult = ref(null)
const fileFilter = reactive({ name: '', level: '', keyword: '' })

// 持久化操作日志（AOP 写入）
const operationLogs = ref([])
const opTotal = ref(0)
const opLoading = ref(false)
const opPage = reactive({ page: 0, size: 8 })
const opFilter = reactive({ keyword: '', username: '', module: '', success: '' })

// 数据变更日志与恢复
const dataChanges = ref([])
const changeTotal = ref(0)
const changeLoading = ref(false)
const restoringId = ref(null)
const changePage = reactive({ page: 0, size: 8 })

let closeStream = null
let statsTimer = null
let reloadTimer = null

const streamStateText = computed(() => ({
  open: '已连接',
  connecting: '连接中',
  closed: '未连接'
}[streamState.value] || '未连接'))

/** 是否有筛选条件生效，决定「命中 N 条」与空状态文案 */
const isFiltering = computed(() => !!(filter.channel || filter.level || filter.keyword.trim() || filter.logger.trim()))

/**
 * 标签上的计数来自后端 stats.channelCounts（基于全量缓冲）。
 * 不能用当前列表统计——筛过之后「操作 0 条」会让标签自相矛盾。
 */
function channelCount(tab) {
  if (!tab.value) return stats.value.memorySize || 0
  return (stats.value.channelCounts || {})[tab.value] || 0
}

// ---------------------------------------------------------------------------
// 数据
// ---------------------------------------------------------------------------

/**
 * 本地过滤：实时流收到的是全量日志，必须与后端 /api/logs 的规则逐条对齐，
 * 否则会出现「查询结果对、新推来的日志却不符合条件」的撕裂感。
 * 对齐点：logger 用包含匹配（支持短名）、关键字含异常堆栈、多关键字同时命中。
 */
function matches(item) {
  // 通道判断放在最前面：它是「看哪一类日志」的粗筛，比级别和关键字更先决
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
    // 后端已按条件过滤，这里再过一遍本地规则：两条路径必须用同一套判断，
    // 否则会出现「查询结果里有的日志，实时流推来时却被过滤掉」的撕裂感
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
  closeStream = openSse('/api/logs/stream', {
    getToken: () => tokenStore.get(),
    onOpen: () => { streamState.value = 'open' },
    onEvent: (name, payload) => {
      if (name === 'ready') {
        streamState.value = 'open'
        return
      }
      if (name === 'logs') {
        merge(Array.isArray(payload) ? payload : payload ? [payload] : [])
      }
    },
    onError: () => { streamState.value = 'closed' }
  })
}

function disconnect() {
  if (closeStream) {
    closeStream()
    closeStream = null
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
// 历史日志文件 / 操作日志 / 数据变更恢复
// ---------------------------------------------------------------------------

function cleanParams(obj) {
  const result = {}
  Object.entries(obj).forEach(([key, value]) => {
    if (value !== '' && value !== null && value !== undefined) result[key] = value
  })
  return result
}

function formatDateTime(value) {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function formatSize(bytes) {
  if (bytes === null || bytes === undefined) return '-'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

async function loadLogFiles() {
  fileLoading.value = true
  try {
    const res = await listLogFiles()
    logFiles.value = res.data || []
    if (!fileFilter.name && logFiles.value.length) {
      fileFilter.name = logFiles.value[0].name
      await readSelectedFile()
    }
  } catch {
    // 后端未启动时静默，不影响实时日志区域
  } finally {
    fileLoading.value = false
  }
}

async function readSelectedFile() {
  if (!fileFilter.name) {
    fileResult.value = null
    return
  }
  fileLoading.value = true
  try {
    const params = { limit: 300 }
    if (fileFilter.level) params.level = fileFilter.level
    if (fileFilter.keyword.trim()) params.keyword = fileFilter.keyword.trim()
    const res = await readLogFile(fileFilter.name, params)
    fileResult.value = res.data || null
  } catch {
    fileResult.value = null
  } finally {
    fileLoading.value = false
  }
}

async function loadOperationLogs() {
  opLoading.value = true
  try {
    const res = await queryOperationLogs(cleanParams({ ...opFilter, page: opPage.page, size: opPage.size }))
    operationLogs.value = res.data?.items || []
    opTotal.value = res.data?.total || 0
  } catch {
    // 数据库不可用时保持上一份结果
  } finally {
    opLoading.value = false
  }
}

function reloadOperationLogs() {
  opPage.page = 0
  loadOperationLogs()
}

function onOpPageChange(page) {
  opPage.page = page - 1
  loadOperationLogs()
}

async function loadDataChanges() {
  changeLoading.value = true
  try {
    const res = await queryDataChanges(cleanParams({ page: changePage.page, size: changePage.size }))
    dataChanges.value = res.data?.items || []
    changeTotal.value = res.data?.total || 0
  } catch {
    // 同上
  } finally {
    changeLoading.value = false
  }
}

function onChangePageChange(page) {
  changePage.page = page - 1
  loadDataChanges()
}

async function restoreChange(row) {
  try {
    await ElMessageBox.confirm(
      `确定按变更日志 #${row.id} 把 ${row.tableName} 第 ${row.rowId} 行恢复为变更前的值吗？`,
      '根据日志恢复数据',
      { type: 'warning', confirmButtonText: '确认恢复', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  restoringId.value = row.id
  try {
    const res = await restoreDataChange(row.id)
    const fields = JSON.stringify(res.data?.restoredFields || {})
    ElMessage.success(`已把 ${res.data?.tableName} #${res.data?.rowId} 恢复为 ${fields}`)
    await loadDataChanges()
  } catch {
    // 失败提示由 axios 拦截器统一弹出
  } finally {
    restoringId.value = null
  }
}

// ---------------------------------------------------------------------------

onMounted(async () => {
  // 先连实时流再拉历史：两段用 seq 去重，避免中间漏掉日志
  connect()
  await reload()
  await loadStats()
  loadLogFiles()
  loadOperationLogs()
  loadDataChanges()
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
  gap: 16px;
}

/* 通道分栏：胶囊按钮，选中态用主题色填充，计数弱化为次要信息 */
.channel-tabs {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 10px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.channel-tab {
  display: inline-flex;
  align-items: center;
  padding: 3px 12px;
  font-size: 12px;
  line-height: 20px;
  color: var(--el-text-color-regular);
  background: transparent;
  border: 1px solid var(--el-border-color);
  border-radius: 14px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.channel-tab:hover {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary-light-5);
}

.channel-tab.active {
  color: #fff;
  background: var(--el-color-primary);
  border-color: var(--el-color-primary);
}

.channel-tab em {
  margin-left: 5px;
  font-size: 11px;
  font-style: normal;
  opacity: 0.72;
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
  margin-top: 8px;
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.level-count {
  font-variant-numeric: tabular-nums;
}

.console-card {
  flex: 1;
  min-height: 0;
}

.console {
  height: calc(100vh - 400px);
  min-height: 300px;
  overflow: auto;
  background: var(--log-bg);
  color: var(--log-text);
  font-family: Consolas, 'JetBrains Mono', Menlo, monospace;
  font-size: var(--text-xs);
  line-height: 1.7;
  padding: 8px 16px;
}

.line {
  display: flex;
  gap: 8px;
  padding: 4px 0;
  border-radius: 2px;
  white-space: pre-wrap;
  word-break: break-word;
}

.line:hover {
  background: var(--log-hover-bg);
}

.time {
  flex: 0 0 80px;
  color: var(--log-text-muted);
}

.lv {
  flex: 0 0 46px;
  font-weight: var(--font-weight-semibold);
}

.logger {
  flex: 0 0 160px;
  color: var(--log-info);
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
  color: var(--log-info-strong);
}

.trace {
  flex: 0 0 96px;
  color: var(--log-accent);
  cursor: pointer;
}

.trace.muted {
  color: var(--log-text-muted);
  cursor: default;
}

.msg {
  flex: 1;
}

.stack-btn {
  flex: 0 0 auto;
  color: var(--log-info);
  cursor: pointer;
}

.stack {
  margin: 8px 0 8px 88px;
  padding: 8px 8px;
  background: var(--log-bg-soft);
  border-left: 2px solid var(--log-error);
  color: var(--log-error-text);
  white-space: pre-wrap;
  font-size: var(--text-xs);
  line-height: 1.6;
}

.empty {
  padding: 32px;
  text-align: center;
  color: var(--log-dim);
}

.stream-state {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.stream-state .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--log-scrollbar);
  display: inline-block;
}

.stream-state.open .dot {
  background: var(--log-level-info);
}

.stream-state.connecting .dot {
  background: var(--log-level-warn);
}

.lv-error .lv,
.lv-error .msg {
  color: var(--log-error);
}

.lv-warn .lv,
.lv-warn .msg {
  color: var(--log-number);
}

.lv-info .lv {
  color: var(--log-string);
}

.lv-debug .lv {
  color: var(--log-key);
}

.lv-trace .lv {
  color: var(--log-punct);
}

.level-count.lv-error {
  color: var(--color-danger);
}

.level-count.lv-warn {
  color: var(--color-warning);
}

.hint {
  margin-top: 8px;
  font-size: var(--text-xs);
  color: var(--color-text-muted);
  line-height: 1.7;
}

.hint code {
  background: var(--log-chip-bg);
  padding: 4px 8px;
  border-radius: 3px;
  color: var(--log-chip-text);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: var(--text-sm);
  font-weight: 600;
}

.meta-inline {
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.file-log {
  max-height: 260px;
  overflow: auto;
  margin: 0;
  padding: 10px;
  background: #0f172a;
  color: #e2e8f0;
  font-size: 12px;
  line-height: 1.6;
  border-radius: 6px;
  white-space: pre-wrap;
  word-break: break-all;
}

.file-empty {
  padding: 16px;
}

.diff {
  font-size: var(--text-xs);
  color: var(--color-text-regular, var(--el-text-color-regular));
  word-break: break-all;
}
</style>
