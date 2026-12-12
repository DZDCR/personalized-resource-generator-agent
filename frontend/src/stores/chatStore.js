import { defineStore } from 'pinia'
import { ref } from 'vue'
import { sendChat, getProfile } from '../api'

export const useChatStore = defineStore('chat', () => {
  const studentId = ref('1')
  const profile = ref(null)
  const messages = ref([])
  const loading = ref(false)
  const profileLoading = ref(false)
  const error = ref('')
  const profileError = ref('')
  const lastQuestion = ref('')

  async function loadProfile() {
    profileLoading.value = true
    profileError.value = ''
    try {
      const res = await getProfile(studentId.value)
      profile.value = res.data
    } catch (e) {
      profileError.value = e?.message || '画像加载失败'
    } finally {
      profileLoading.value = false
    }
  }

  async function send(text) {
    const value = text.trim()
    if (!value || loading.value) return
    messages.value.push({ role: 'user', text: value })
    lastQuestion.value = value
    await requestReply(value)
  }

  async function requestReply(value) {
    loading.value = true
    error.value = ''
    try {
      const res = await sendChat(studentId.value, value)
      messages.value.push({ role: 'assistant', text: res.data.reply })
      if (res.data.mode === 'PROFILE_BUILDING') {
        await loadProfile()
      }
    } catch (e) {
      error.value = e?.message || '回复生成失败，请稍后重试'
    } finally {
      loading.value = false
    }
  }

  /** 失败后重试上一条问题，不重复插入用户气泡。 */
  function retry() {
    if (lastQuestion.value && !loading.value) {
      requestReply(lastQuestion.value)
    }
  }

  return {
    studentId,
    profile,
    messages,
    loading,
    profileLoading,
    error,
    profileError,
    loadProfile,
    send,
    retry
  }
})
