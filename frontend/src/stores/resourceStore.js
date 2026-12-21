import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { generateResources, getTaskStatus, listResources } from '../api'
import { useAuthStore } from './authStore'

/** 任务状态轮询间隔；WebSocket 只负责展示进度，终态判断以轮询为准。 */
const TASK_POLL_INTERVAL = 1500
/** 兜底上限：生成链路卡死时不能让按钮永久禁用。 */
const TASK_TIMEOUT = 5 * 60 * 1000

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

export const useResourceStore = defineStore('resource', () => {
  const auth = useAuthStore()
  /** 当前登录学生（管理员/教师可切换演示身份） */
  const studentId = computed(() => auth.studentId)
  const list = ref([])
  const generating = ref(false)
  const currentTaskId = ref(null)
  /** 当前生成任务的状态：QUEUED / RUNNING / DONE / FAILED */
  const taskStatus = ref(null)
  /** 本次生成新增的资源 id，用于在检索列表里高亮 */
  const newResourceIds = ref([])

  async function refresh() {
    if (!studentId.value) {
      list.value = []
      return
    }
    const res = await listResources(studentId.value)
    list.value = res.data || []
  }

  /**
   * 轮询任务状态直到进入终态。
   *
   * <p>状态查询本身失败（网络抖动、任务刚入队状态还没落 Redis）不算任务失败，
   * 继续重试；只有拿到 DONE / FAILED 才返回。
   */
  async function waitForTask(taskId) {
    const deadline = Date.now() + TASK_TIMEOUT
    while (Date.now() < deadline) {
      try {
        const res = await getTaskStatus(taskId)
        const status = res.data?.status
        if (status) taskStatus.value = status
        if (status === 'DONE' || status === 'FAILED') return status
      } catch (e) {
        // 忽略单次查询失败，交给下一轮
      }
      await sleep(TASK_POLL_INTERVAL)
    }
    throw new Error('任务状态查询超时，请稍后在列表中刷新确认')
  }

  async function generate(topic) {
    if (!studentId.value) throw new Error('当前账号未绑定学生档案')
    generating.value = true
    newResourceIds.value = []
    taskStatus.value = 'QUEUED'
    try {
      const before = new Set(list.value.map((item) => item.id))
      const res = await generateResources(studentId.value, topic, [])
      currentTaskId.value = res.data.taskId
      // 接口返回只代表「已入队」。生成期间必须保持禁用，
      // 否则用户再点一次会重复提交整套生成任务。
      const status = await waitForTask(currentTaskId.value)
      if (status === 'FAILED') throw new Error('资源生成失败，请稍后重试')
      await refresh()
      newResourceIds.value = list.value
        .filter((item) => !before.has(item.id))
        .map((item) => item.id)
    } finally {
      generating.value = false
    }
  }

  function clearNewResources() {
    newResourceIds.value = []
  }

  return {
    studentId,
    list,
    generating,
    currentTaskId,
    taskStatus,
    newResourceIds,
    refresh,
    generate,
    clearNewResources
  }
})
