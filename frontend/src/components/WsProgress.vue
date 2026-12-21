<template>
  <el-drawer v-model="visible" title="资源生成进度" size="320px" :close-on-click-modal="false">
    <div v-if="items.length" class="progress-list">
      <div v-for="(item, i) in items" :key="i" class="progress-item">
        <div class="item-header">
          <span class="agent-name">{{ item.agentName }}</span>
          <el-tag :type="statusType(item.status)" size="small">{{ item.status }}</el-tag>
        </div>
        <div class="item-message">{{ item.message }}</div>
        <el-progress
          v-if="item.status === 'RUNNING'"
          :percentage="60"
          :indeterminate="true"
          :show-text="false"
          style="margin-top: 4px"
        />
      </div>
    </div>
    <el-empty
      v-else
      :description="fallback ? '正在查询任务状态…' : '等待任务开始...'"
      :image-size="80"
    />
    <p v-if="fallback" class="fallback-hint">实时连接不可用，已切换为轮询任务状态。</p>
  </el-drawer>
</template>

<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { getTaskStatus } from '../api'

const props = defineProps({
  taskId: { type: String, default: null }
})

const emit = defineEmits(['done'])

const visible = ref(false)
const items = ref([])
/** WebSocket 不可用后置为 true，界面提示已切轮询 */
const fallback = ref(false)

let ws = null
let pollTimer = null
let finished = false

watch(
  () => props.taskId,
  (id) => {
    stopAll()
    visible.value = false
    items.value = []
    finished = false
    if (!id) return
    visible.value = true
    connect(id)
  }
)

onBeforeUnmount(stopAll)

function connect(taskId) {
  try {
    ws = new WebSocket(`ws://${location.host}/ws/progress?taskId=${taskId}`)
  } catch (e) {
    startPolling(taskId)
    return
  }
  ws.onmessage = (e) => {
    try {
      const data = JSON.parse(e.data)
      if (data.agentName === 'orchestrator' && data.status === 'DONE') {
        finish('DONE')
      }
      upsert(data)
    } catch {}
  }
  // 断开/报错时进度不会再前进；改为轮询任务状态，
  // 否则抽屉会一直停在「等待任务开始」，用户不知道任务其实已经结束。
  ws.onerror = () => startPolling(taskId)
  ws.onclose = () => {
    if (!finished) startPolling(taskId)
  }
}

/** WebSocket 失效后的兜底：按固定间隔查询任务状态。 */
function startPolling(taskId) {
  if (pollTimer || finished) return
  fallback.value = true
  const tick = async () => {
    try {
      const res = await getTaskStatus(taskId)
      const data = res.data || {}
      const status = data.status || 'UNKNOWN'
      upsert({ agentName: '任务状态', status, message: statusMessage(status, data.error) })
      if (status === 'DONE' || status === 'FAILED') finish(status)
    } catch (e) {
      upsert({ agentName: '任务状态', status: 'UNKNOWN', message: '状态查询失败，稍后自动重试…' })
    }
  }
  tick()
  pollTimer = setInterval(tick, 2000)
}

function upsert(data) {
  if (!data || !data.agentName) return
  const idx = items.value.findIndex((x) => x.agentName === data.agentName)
  if (idx >= 0) Object.assign(items.value[idx], data)
  else items.value.push(data)
}

function statusMessage(status, error) {
  if (status === 'QUEUED') return '任务已排队，等待工作线程…'
  if (status === 'RUNNING') return '智能体正在生成资源…'
  if (status === 'DONE') return '全部资源已生成'
  if (status === 'FAILED') return error || '生成失败'
  return '状态未知，继续查询中…'
}

function finish(status) {
  if (finished) return
  finished = true
  clearPoll()
  emit('done', status)
  setTimeout(() => {
    visible.value = false
  }, 2000)
}

function stopAll() {
  if (ws) {
    ws.onerror = null
    ws.onclose = null
    ws.close()
    ws = null
  }
  clearPoll()
}

function clearPoll() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function statusType(status) {
  const map = { DONE: 'success', FAILED: 'danger', RUNNING: 'warning', QUEUED: 'info' }
  return map[status] || 'info'
}
</script>

<style scoped>
.progress-item { padding: 8px 0; border-bottom: 1px solid var(--color-border-soft); }
.item-header { display: flex; justify-content: space-between; align-items: center; }
.agent-name { font-weight: var(--font-weight-medium); }
.item-message { font-size: var(--text-xs); color: var(--color-text-muted); margin-top: 8px; }
.fallback-hint { margin-top: 8px; font-size: var(--text-xs); color: var(--color-text-muted); }
</style>
