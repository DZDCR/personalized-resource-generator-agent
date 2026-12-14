import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { completePathNode, generatePath, getCurrentPath, recordLearningEvent } from '../api'
import { useAuthStore } from './authStore'

export const usePathStore = defineStore('path', () => {
  const auth = useAuthStore()
  const studentId = computed(() => auth.studentId)
  const steps = ref([])
  const activeStep = ref(0)
  const estimatedMinutes = ref({})
  const loading = ref(false)
  const error = ref('')
  const lastTarget = ref('')

  async function generate(targetTopic) {
    const target = targetTopic.trim()
    if (!target) return
    if (!studentId.value) {
      error.value = '当前账号未绑定学生档案'
      return
    }
    lastTarget.value = target
    loading.value = true
    error.value = ''
    try {
      const res = await generatePath(studentId.value, target)
      steps.value = res.data.stepOrder || []
      estimatedMinutes.value = res.data.estimatedMinutes || {}
    } catch (e) {
      error.value = e?.message || '路径生成失败，请稍后重试'
    } finally {
      loading.value = false
    }
  }

  /** 加载当前进行中的路径（来自 learning_paths / path_nodes） */
  async function loadCurrent() {
    if (!studentId.value) return
    loading.value = true
    error.value = ''
    try {
      const res = await getCurrentPath(studentId.value)
      steps.value = res.data.steps || []
      estimatedMinutes.value = res.data.estimatedMinutes || {}
      lastTarget.value = res.data.target || lastTarget.value
    } catch (e) {
      error.value = e?.message || '路径加载失败'
    } finally {
      loading.value = false
    }
  }

  /** 完成节点：落库、解锁下一节点，并上报 path_node_done 学习事件 */
  async function completeNode(step) {
    if (!step?.id || !studentId.value) return
    const res = await completePathNode(step.id, studentId.value)
    // 后端会解锁当前最早的 LOCKED 节点；前端同步该状态，避免必须刷新页面才能看到下一节点。
    const nextLocked = steps.value
      .filter((item) => item.status === 'LOCKED' && item.id !== step.id)
      .sort((a, b) => (a.orderIndex ?? Number.MAX_SAFE_INTEGER) - (b.orderIndex ?? Number.MAX_SAFE_INTEGER))[0]
    steps.value = steps.value.map((item) => {
      if (item.id === step.id) return { ...item, status: res.data.status }
      if (nextLocked && item.id === nextLocked.id) return { ...item, status: 'AVAILABLE' }
      return item
    })
    recordLearningEvent(studentId.value, 'path_node_done', {
      nodeId: step.id,
      topic: step.topic
    }).catch(() => {})
  }

  function retry() {
    if (lastTarget.value) {
      generate(lastTarget.value)
    }
  }

  return {
    studentId,
    steps,
    activeStep,
    estimatedMinutes,
    loading,
    error,
    generate,
    loadCurrent,
    completeNode,
    retry
  }
})
