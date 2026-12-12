import { defineStore } from 'pinia'
import { ref } from 'vue'
import { weeklyAssessment } from '../api'

export const useAssessmentStore = defineStore('assessment', () => {
  const studentId = '1'
  const report = ref(null)
  const loading = ref(false)
  const error = ref('')

  async function load() {
    loading.value = true
    error.value = ''
    try {
      const res = await weeklyAssessment(studentId)
      report.value = res.data
    } catch (e) {
      error.value = e?.message || '评估加载失败，请稍后重试'
    } finally {
      loading.value = false
    }
  }

  return { report, loading, error, load }
})
