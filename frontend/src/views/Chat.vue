<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">对话学习</h1>
        <p class="page-subtitle">用自然语言描述你的专业、目标和问题，系统会构建画像并给出针对性回复。</p>
      </div>
    </header>

    <el-card shadow="never">
      <template #header>学习画像</template>
      <form class="profile-form" @submit.prevent="handleLoadProfile">
        <div class="field">
          <label class="form-label required" for="student-id">当前学生</label>
          <el-select
            v-if="auth.canSwitchStudent"
            id="student-id"
            :model-value="auth.demoStudentId"
            placeholder="选择演示学生"
            @change="handleDemoChange"
          >
            <el-option
              value=""
              :label="`我的身份（#${auth.user?.studentId ?? '-'}）`"
            />
            <el-option
              v-for="student in demoStudents"
              :key="student.id"
              :value="String(student.id)"
              :label="`${student.name || student.studentNo}（#${student.id}）`"
            />
          </el-select>
          <el-input
            v-else
            id="student-id"
            :model-value="auth.studentId || '未绑定学生档案'"
            readonly
          />
          <p v-if="auth.canSwitchStudent" class="form-hint">
            管理员/教师切换后，资源、画像、评估、路径、推荐都会按该学生读取。
          </p>
        </div>
        <el-button
          type="primary"
          native-type="submit"
          :loading="chatStore.profileLoading"
          :disabled="chatStore.profileLoading"
        >
          加载画像
        </el-button>
        <el-tag v-if="chatStore.profile" type="success">
          画像已加载 v{{ chatStore.profile?.meta?.version ?? '-' }} ·
          置信度 {{ chatStore.profile?.meta?.confidence ?? 0 }}
        </el-tag>
      </form>
      <div v-if="chatStore.profileError" class="inline-error" role="alert">
        <span>{{ chatStore.profileError }}</span>
        <el-button link type="primary" @click="chatStore.loadProfile">重试</el-button>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header>对话式学习</template>

      <div ref="messageListRef" class="messages" aria-live="polite">
        <div
          v-for="(message, index) in chatStore.messages"
          :key="index"
          class="message"
          :class="message.role"
        >
          <div class="message-role">{{ message.role === 'assistant' ? '智能体' : '我' }}</div>
          <div class="message-text">{{ message.text }}</div>
        </div>

        <div v-if="chatStore.loading" class="message assistant">
          <div class="message-role">智能体</div>
          <div class="message-text typing">
            <span class="spinner" aria-hidden="true" />
            正在生成回复…
          </div>
        </div>

        <el-empty
          v-if="!chatStore.messages.length && !chatStore.loading"
          description="发送一条消息，开始构建学习画像"
          :image-size="72"
        />
      </div>

      <div v-if="chatStore.error" class="inline-error" role="alert">
        <span>{{ chatStore.error }}</span>
        <el-button link type="primary" @click="chatStore.retry">重试</el-button>
      </div>

      <form class="chat-form" @submit.prevent="handleSend">
        <div class="field">
          <label class="form-label required" for="chat-input">你的问题</label>
          <el-input
            id="chat-input"
            v-model="input"
            maxlength="1000"
            placeholder="例如：我是计算机专业大二学生，想系统学习递归"
            :disabled="chatStore.loading"
            :class="{ 'is-invalid': inputError }"
            @input="inputError = ''"
          />
          <p v-if="inputError" class="form-error" role="alert">{{ inputError }}</p>
          <p v-else class="form-hint">按 Enter 发送；回复由画像或辅导 Agent 生成。</p>
        </div>
        <el-button
          type="primary"
          native-type="submit"
          :loading="chatStore.loading"
          :disabled="chatStore.loading || !input.trim()"
        >
          发送
        </el-button>
      </form>
    </el-card>
  </div>
</template>

<script setup>
import { nextTick, onMounted, ref, watch } from 'vue'
import { getDemoStudents } from '../api/auth'
import { useAuthStore } from '../stores/authStore'
import { useChatStore } from '../stores/chatStore'

const auth = useAuthStore()
const chatStore = useChatStore()
const input = ref('')
const inputError = ref('')
const messageListRef = ref(null)
const demoStudents = ref([])

function handleLoadProfile() {
  chatStore.loadProfile()
}

async function handleDemoChange(value) {
  auth.setDemoStudent(value)
  chatStore.messages = []
  await chatStore.loadProfile()
}

async function loadDemoStudents() {
  if (!auth.canSwitchStudent) return
  try {
    const res = await getDemoStudents()
    demoStudents.value = res.data || []
  } catch {
    demoStudents.value = []
  }
}

onMounted(async () => {
  if (auth.studentId) await chatStore.loadProfile()
  await loadDemoStudents()
})

function handleSend() {
  const text = input.value.trim()
  if (!text) {
    inputError.value = '请输入问题后再发送'
    return
  }
  inputError.value = ''
  chatStore.send(text)
  input.value = ''
}

watch(
  () => [chatStore.messages.length, chatStore.loading],
  async () => {
    await nextTick()
    const element = messageListRef.value
    if (element) {
      element.scrollTop = element.scrollHeight
    }
  }
)
</script>

<style scoped>
.profile-form,
.chat-form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: var(--space-2);
}

.profile-form .field {
  flex: 0 1 220px;
  min-width: 180px;
}

.chat-form .field {
  flex: 1 1 320px;
  min-width: 240px;
}

.profile-form :deep(.el-button),
.chat-form :deep(.el-button) {
  /* 触屏可点区域下限 44×44 */
  min-width: 44px;
  min-height: 44px;
}

.is-invalid :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--color-danger) inset;
}

.inline-error {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-danger-border);
  border-radius: var(--radius-sm);
  background: var(--color-danger-soft);
  color: var(--color-danger);
  font-size: var(--text-sm);
}

.messages {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  max-height: 480px;
  overflow-y: auto;
  padding: var(--space-1);
}

.message {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-1);
}

.message.user {
  align-items: flex-end;
}

.message-role {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.message-text {
  max-width: min(720px, 92%);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border-soft);
  border-radius: var(--radius-md);
  background: var(--color-surface-soft);
  color: var(--color-text);
  font-size: var(--text-sm);
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.message.user .message-text {
  border-color: var(--color-primary-border);
  background: var(--color-primary-soft);
  color: var(--color-text);
}

.typing {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-muted);
}

.spinner {
  width: 12px;
  height: 12px;
  border: 2px solid var(--color-border);
  border-top-color: var(--color-primary);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 640px) {
  .profile-form :deep(.el-button),
  .chat-form :deep(.el-button) {
    width: 100%;
  }
}
</style>
