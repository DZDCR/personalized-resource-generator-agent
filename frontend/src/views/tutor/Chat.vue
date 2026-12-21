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
          <el-input
            id="student-id"
            :model-value="auth.studentId ? `#${auth.studentId} · ${auth.displayName}` : '当前账号未绑定学生档案'"
            readonly
          />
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
      <div v-if="chatStore.profileLoading" class="profile-loading">正在读取画像…</div>
      <template v-else-if="chatStore.profile">
        <div class="profile-summary">
          <div class="profile-summary-item">
            <span class="profile-summary-label">画像状态</span>
            <el-tag :type="profileComplete ? 'success' : 'warning'" size="small">
              {{ profileComplete ? '已完成' : '构建中' }}
            </el-tag>
          </div>
          <div class="profile-summary-item">
            <span class="profile-summary-label">版本</span>
            <strong>v{{ profileMeta.version ?? '-' }}</strong>
          </div>
          <div class="profile-summary-item">
            <span class="profile-summary-label">置信度</span>
            <strong>{{ confidencePercent }}%</strong>
          </div>
          <div class="profile-summary-item">
            <span class="profile-summary-label">难度档</span>
            <el-tag size="small" effect="plain">{{ difficultyLabel(profileMeta.difficulty_level) }}</el-tag>
          </div>
        </div>
        <el-progress
          :percentage="confidencePercent"
          :show-text="false"
          :stroke-width="8"
          class="profile-progress"
        />
        <div v-if="profileDimensionEntries.length" class="profile-grid">
          <section
            v-for="dimension in profileDimensionEntries"
            :key="dimension.key"
            class="profile-dimension"
          >
            <h3 class="profile-dimension-title">{{ dimension.label }}</h3>
            <dl class="profile-fields">
              <template v-for="field in dimension.fields" :key="field.key">
                <dt>{{ field.label }}</dt>
                <dd>
                  <template v-if="Array.isArray(field.value)">
                    <el-tag
                      v-for="(value, index) in field.value"
                      :key="`${field.key}-${index}`"
                      size="small"
                      effect="plain"
                      class="profile-value-tag"
                    >
                      {{ value }}
                    </el-tag>
                    <span v-if="!field.value.length" class="profile-empty-value">暂无</span>
                  </template>
                  <span v-else>{{ field.value }}</span>
                </dd>
              </template>
            </dl>
          </section>
        </div>
        <p v-else class="profile-empty">
          画像中暂无具体维度数据，继续在下方对话中补充专业、目标和学习习惯。
        </p>
      </template>
      <p v-else class="profile-empty">尚未加载画像，点击“加载画像”或直接发送一条学习需求。</p>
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
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '../../stores/authStore'
import { useChatStore } from '../../stores/chatStore'

const auth = useAuthStore()
const chatStore = useChatStore()
const input = ref('')
const inputError = ref('')
const messageListRef = ref(null)

const DIMENSION_LABELS = {
  basic_info: '基本信息',
  knowledge_base: '知识基础',
  cognitive_style: '认知风格',
  learning_pace: '学习节奏',
  error_preferences: '易错偏好',
  motivation: '学习动机',
  collaboration: '协作偏好',
  behaviors: '学习行为'
}

const DIMENSION_ORDER = [
  'basic_info',
  'knowledge_base',
  'cognitive_style',
  'learning_pace',
  'error_preferences',
  'motivation',
  'collaboration',
  'behaviors'
]

const FIELD_LABELS = {
  major: '专业',
  grade: '年级',
  learning_goal: '学习目标',
  weekly_available_hours: '每周可用时长（小时）',
  available_duration: '可用时长',
  best_study_time: '最佳学习时间',
  mastery: '掌握度',
  assessment_trend: '评估趋势',
  weak_chapters: '薄弱章节',
  weak_points: '薄弱知识点',
  exposure: '行为曝光',
  error_type: '易错类型',
  high_frequency_point: '高频错点',
  high_frequency: '高频错点',
  preference: '偏好',
  note: '备注',
  motivation_type: '动机类型',
  learning_motivation: '学习动机',
  motivation: '学习动机',
  goal: '目标',
  goal_direction: '目标方向',
  preferred_session_pattern: '学习节奏偏好',
  single_session_duration_minutes: '单次专注时长（分钟）',
  resource_complete_count: '完成资源数',
  last_knowledge_point_count: '最近知识点数',
  recent_topics: '最近学习主题',
  quiz_count: '练习次数',
  last_quiz_score: '最近练习得分'
}

const COGNITIVE_STYLE_LABELS = {
  visual: '视觉型',
  auditory: '听觉型',
  kinesthetic: '动觉型',
  reading: '阅读型'
}

const DIFFICULTY_LABELS = {
  easy: '入门',
  medium: '进阶',
  hard: '挑战'
}

const profileMeta = computed(() => chatStore.profile?.meta || {})
const profileComplete = computed(() => profileMeta.value.profile_complete === true)
const confidencePercent = computed(() => {
  const value = Number(profileMeta.value.confidence)
  if (!Number.isFinite(value)) return 0
  return Math.round(Math.max(0, Math.min(1, value)) * 100)
})

const profileDimensionEntries = computed(() => {
  const profile = chatStore.profile
  if (!profile) return []
  const dimensions = { ...(profile.dimensions || {}) }
  if (profile.behaviors && typeof profile.behaviors === 'object') {
    dimensions.behaviors = profile.behaviors
  }
  return Object.entries(dimensions)
    .filter(([key]) => key !== 'meta')
    .map(([key, value]) => {
      const label = DIMENSION_LABELS[key] || key
      const fields = []
      if (value && typeof value === 'object' && !Array.isArray(value)) {
        for (const [fieldKey, fieldValue] of Object.entries(value)) {
          fields.push({
            key: fieldKey,
            label: FIELD_LABELS[fieldKey] || fieldKey,
            value: formatProfileValue(fieldValue, fieldKey)
          })
        }
      } else {
        fields.push({
          key,
          label: '当前',
          value: formatProfileValue(value, key)
        })
      }
      if (!fields.length) {
        fields.push({ key: 'empty', label: '内容', value: '暂无' })
      }
      return { key, label, fields }
    })
    .sort((a, b) => {
      const ai = DIMENSION_ORDER.indexOf(a.key)
      const bi = DIMENSION_ORDER.indexOf(b.key)
      return (ai === -1 ? 99 : ai) - (bi === -1 ? 99 : bi)
    })
})

function difficultyLabel(level) {
  return DIFFICULTY_LABELS[level] || level || '-'
}

function formatProfileScalar(value, fieldKey = '') {
  if (value == null || value === '') return '暂无'
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (fieldKey === 'cognitive_style' || fieldKey === 'primary') {
    return COGNITIVE_STYLE_LABELS[value] || String(value)
  }
  if (fieldKey.includes('difficulty')) {
    return DIFFICULTY_LABELS[value] || String(value)
  }
  return String(value)
}

function formatProfileValue(value, fieldKey = '') {
  if (Array.isArray(value)) {
    return value.map((item) => formatProfileScalar(item, fieldKey)).filter((item) => item !== '')
  }
  if (value && typeof value === 'object') {
    return JSON.stringify(value)
  }
  return formatProfileScalar(value, fieldKey)
}

async function handleLoadProfile() {
  await chatStore.loadProfile()
  if (chatStore.profileError) {
    ElMessage.error(chatStore.profileError)
    return
  }
  if (profileDimensionEntries.value.length) {
    ElMessage.success('画像已加载')
  } else {
    ElMessage.warning('当前账号暂无画像数据，请先在下方对话中补充信息')
  }
}

watch(
  () => auth.studentId,
  async (id, previous) => {
    if (id === previous) return
    // 登录账号变化时先清掉上一个账号的画像和对话，再加载当前账号的画像。
    chatStore.reset()
    if (id) await chatStore.loadProfile()
  },
  { immediate: true }
)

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

.profile-loading,
.profile-empty {
  margin-top: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.profile-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 20px;
  margin-top: var(--space-3);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border-soft);
}

.profile-summary-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--color-text);
  font-size: var(--text-sm);
}

.profile-summary-label {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.profile-progress {
  margin-top: 10px;
}

.profile-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 12px;
  margin-top: 12px;
}

.profile-dimension {
  padding: 12px;
  border: 1px solid var(--color-border-soft);
  border-radius: var(--radius-md);
  background: var(--color-surface-soft);
}

.profile-dimension-title {
  margin: 0 0 8px;
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--font-weight-semibold);
}

.profile-fields {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 5px 10px;
  margin: 0;
  font-size: var(--text-xs);
}

.profile-fields dt {
  color: var(--color-text-muted);
  white-space: nowrap;
}

.profile-fields dd {
  margin: 0;
  color: var(--color-text-secondary);
  line-height: 1.6;
  word-break: break-word;
}

.profile-value-tag {
  margin: 0 4px 2px 0;
}

.profile-empty-value {
  color: var(--color-text-muted);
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
