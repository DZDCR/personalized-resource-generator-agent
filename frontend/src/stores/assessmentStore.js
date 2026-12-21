import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { weeklyAssessment } from '../api'
import { useAuthStore } from './authStore'

export const useAssessmentStore = defineStore('assessment', () => {
  const auth = useAuthStore()
  const studentId = computed(() => auth.studentId)
  const report = ref(null)
  const loading = ref(false)
  const error = ref('')

  async function load() {
    if (!studentId.value) {
      report.value = null
      error.value = '当前账号未绑定学生档案'
      return
    }
    loading.value = true
    error.value = ''
    try {
      const res = await weeklyAssessment(studentId.value)
      report.value = res.data
    } catch (e) {
      error.value = e?.message || '评估加载失败，请稍后重试'
    } finally {
      loading.value = false
    }
  }

  return { studentId, report, loading, error, load }
})
