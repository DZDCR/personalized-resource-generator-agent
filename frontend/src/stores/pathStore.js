import { defineStore } from 'pinia'
import { ref } from 'vue'
import { generatePath } from '../api'

export const usePathStore = defineStore('path', () => {
  const studentId = '1'
  const steps = ref([])
  const activeStep = ref(0)
  const estimatedMinutes = ref({})
  const loading = ref(false)
  const error = ref('')
  const lastTarget = ref('')

  async function generate(targetTopic) {
    const target = targetTopic.trim()
    if (!target) return
    lastTarget.value = target
    loading.value = true
    error.value = ''
    try {
      const res = await generatePath(studentId, target)
      steps.value = res.data.stepOrder || []
      estimatedMinutes.value = res.data.estimatedMinutes || {}
    } catch (e) {
      error.value = e?.message || '路径生成失败，请稍后重试'
    } finally {
      loading.value = false
    }
  }

  function retry() {
    if (lastTarget.value) {
      generate(lastTarget.value)
    }
  }

  return { steps, activeStep, estimatedMinutes, loading, error, generate, retry }
})
