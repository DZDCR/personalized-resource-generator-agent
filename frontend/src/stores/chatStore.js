import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { sendChat, getProfile, recordLearningEvent } from '../api'
import { useAuthStore } from './authStore'

export const useChatStore = defineStore('chat', () => {
  const auth = useAuthStore()
  /** 当前登录学生（管理员/教师可切换演示身份） */
  const studentId = computed(() => auth.studentId)
  const profile = ref(null)
  const messages = ref([])
  const loading = ref(false)
  const profileLoading = ref(false)
  const error = ref('')
  const profileError = ref('')
  const lastQuestion = ref('')
  const lastMode = ref('CHAT')

  function profileComplete() {
    return profile.value?.meta?.profile_complete === true
  }

  async function loadProfile() {
    if (!studentId.value) {
      profileError.value = '当前账号未绑定学生档案'
      return
    }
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
    if (!studentId.value) {
      error.value = '当前账号未绑定学生档案'
      return
    }
    loading.value = true
    error.value = ''
    try {
      // 画像未完成时显式进入 PROFILE 模式，让 ProfileAgent 真正抽取并落库；
      // 完成后回到自由对话（CHAT），画像继续由学习行为更新。
      const mode = profileComplete() ? 'CHAT' : 'PROFILE'
      lastMode.value = mode
      const res = await sendChat(studentId.value, value, mode)
      messages.value.push({ role: 'assistant', text: res.data.reply })
      if (res.data.mode === 'PROFILE_BUILDING') {
        await loadProfile()
      }
      if (mode === 'CHAT') {
        recordLearningEvent(studentId.value, 'tutor_question', { text: value }).catch(() => {})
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
    lastMode,
    loadProfile,
    send,
    retry
  }
})
