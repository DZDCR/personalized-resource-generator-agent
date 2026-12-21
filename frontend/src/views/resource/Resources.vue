<!-- Web应用界面设计 + Web全文检索 -->
<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1 class="page-title">学习资源</h1>
        <p class="page-subtitle">
          多智能体生成的六类学习资源，支持倒排索引检索、关键词高亮与服务端筛选排序。
        </p>
      </div>
    </header>

    <el-card shadow="never">
      <template #header>多智能体资源生成</template>
      <form class="generate-form" @submit.prevent="handleGenerate">
        <div class="field">
          <label class="form-label required" for="generate-topic">学习主题</label>
          <el-input
            id="generate-topic"
            ref="topicInputRef"
            v-model="topic"
            maxlength="80"
            placeholder="如：递归算法"
            :disabled="resourceStore.generating"
            :class="{ 'is-invalid': topicError }"
            @input="topicError = ''"
          />
          <p v-if="topicError" class="form-error" role="alert">{{ topicError }}</p>
          <p v-else class="form-hint">
            生成文档 / 思维导图 / 题库 / 拓展阅读 / 视频脚本 / 代码案例六类资源。
          </p>
        </div>
        <el-button
          type="primary"
          native-type="submit"
          :loading="resourceStore.generating"
          :disabled="resourceStore.generating || !topic.trim()"
        >
          {{ resourceStore.generating ? '生成中…' : '生成全套资源' }}
        </el-button>
      </form>
    </el-card>

    <WsProgress :taskId="resourceStore.currentTaskId" />

    <el-card shadow="never">
      <div class="search-head">
        <div>
          <h2 class="section-title">全文检索</h2>
          <p class="form-hint">输入关键词后自动检索；筛选、排序与游标翻页都在服务端完成。</p>
        </div>
        <span v-if="!loading && !error" class="search-meta">
          共 <strong>{{ total }}</strong> 条 · {{ tookMs }} ms
        </span>
      </div>

      <form class="search-form" role="search" @submit.prevent="applySearch(true)">
        <div class="search-field">
          <label class="form-label" for="resource-search">搜索资源</label>
          <el-autocomplete
            id="resource-search"
            v-model="keyword"
            class="search-input"
            aria-label="搜索资源"
            :fetch-suggestions="fetchSuggestions"
            :debounce="300"
            :trigger-on-focus="false"
            clearable
            placeholder="输入关键词，如：递归 / 栈 / 复杂度"
            @select="handleSuggestionSelect"
          >
            <template #default="{ item }">
              <span class="suggestion-text">{{ item.value }}</span>
              <span class="suggestion-count">{{ item.count }} 篇</span>
            </template>
          </el-autocomplete>
        </div>

        <div class="filter-field">
          <label class="form-label" for="filter-type">资源类型</label>
          <el-select
            id="filter-type"
            v-model="filters.type"
            aria-label="按资源类型筛选"
            placeholder="全部类型"
            clearable
            @change="applySearch(true)"
          >
            <el-option
              v-for="option in typeOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </div>

        <div class="filter-field">
          <label class="form-label" for="filter-difficulty">难度</label>
          <el-select
            id="filter-difficulty"
            v-model="filters.difficulty"
            aria-label="按难度筛选"
            placeholder="全部难度"
            clearable
            @change="applySearch(true)"
          >
            <el-option
              v-for="option in difficultyOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </div>

        <div class="filter-field">
          <label class="form-label" for="filter-sort">排序</label>
          <el-select
            id="filter-sort"
            v-model="filters.sort"
            aria-label="排序方式"
            @change="applySearch(true)"
          >
            <el-option label="相关度优先" value="relevance" />
            <el-option label="最新优先" value="latest" />
          </el-select>
        </div>

        <el-button type="primary" native-type="submit" :loading="loading">搜索</el-button>
        <el-button :disabled="loading" @click="resetFilters">重置</el-button>
      </form>

      <div v-if="activeFilterLabels.length" class="active-filters">
        <span class="active-filter-label">当前筛选：</span>
        <el-tag
          v-for="chip in activeFilterLabels"
          :key="chip.key"
          closable
          size="small"
          @close="removeFilter(chip.key)"
        >
          {{ chip.label }}
        </el-tag>
      </div>

      <p v-if="didYouMean && !loading" class="did-you-mean" role="status">
        没有找到直接匹配的资源，您是不是要找：
        <button type="button" class="link-button" @click="useSuggestion(didYouMean)">
          {{ didYouMean }}
        </button>
      </p>

      <StatePanel v-if="loading" state="loading" description="正在检索资源…" />
      <StatePanel
        v-else-if="error"
        state="error"
        title="检索失败"
        :description="error"
        @retry="applySearch(false)"
      />
      <StatePanel
        v-else-if="!items.length"
        state="empty"
        :title="emptyTitle"
        :description="emptyDescription"
      >
        <template #action>
          <el-button v-if="activeFilterLabels.length" @click="resetFilters">清空筛选</el-button>
          <el-button v-else type="primary" @click="focusTopicInput">先创建一个学习主题</el-button>
        </template>
      </StatePanel>

      <template v-else>
        <ul class="result-list">
          <li
            v-for="item in items"
            :key="item.id"
            class="result-item"
            :class="{ 'is-new': isNewResource(item.id) }"
          >
            <div class="result-head">
              <el-tag size="small" :type="tagType(item.type)">{{ typeLabel(item.type) }}</el-tag>
              <el-tag v-if="isNewResource(item.id)" size="small" type="success" effect="dark">
                新生成
              </el-tag>
              <h3 class="result-title search-hit" v-html="item.topicHighlight || escapeHtml(item.topic)" />
            </div>
            <p class="result-snippet" v-html="item.snippet || '暂无正文摘要'" />
            <div class="result-meta">
              <span>难度：{{ difficultyLabel(item.difficulty) }}</span>
              <span>创建时间：{{ formatTime(item.createdAt) }}</span>
              <span>相关度：{{ item.score }}</span>
              <el-button size="small" text type="primary" @click="openResource(item)">打开资源</el-button>
              <el-link
                v-if="item.type === 'VIDEO_SCRIPT'"
                type="primary"
                :href="videoSearchUrl(item.topic)"
                target="_blank"
                rel="noopener noreferrer"
              >
                去视频网站看相关视频
              </el-link>
            </div>
          </li>
        </ul>

        <footer class="pager">
          <span class="pager-info">第 {{ pageIndex + 1 }} 页 · 共 {{ total }} 条</span>
          <el-button :disabled="pageIndex === 0 || loading" @click="prevPage">上一页</el-button>
          <el-button :disabled="!nextCursor || loading" @click="nextPage">下一页</el-button>
        </footer>
      </template>
    </el-card>

    <!-- 资源详情：打开即上报 resource_open，标记完成上报 resource_complete（Kafka 实时推荐的信号来源） -->
    <el-dialog v-model="detailDialog" :title="detail?.topic || '资源详情'" width="720px">
      <template v-if="detail">
        <div class="detail-head">
          <el-tag size="small" :type="tagType(detail.type)">{{ typeLabel(detail.type) }}</el-tag>
          <el-tag v-if="detail.difficulty" size="small" effect="plain">
            难度：{{ difficultyLabel(detail.difficulty) }}
          </el-tag>
          <span class="detail-meta">创建于 {{ formatTime(detail.createdAt) }}</span>
        </div>
        <div v-if="detail.type === 'VIDEO_SCRIPT' && videoSiteLinks.length" class="video-site-links">
          <span class="video-site-label">去视频网站看相关讲解：</span>
          <a
            v-for="site in videoSiteLinks"
            :key="site.name"
            :href="site.url"
            class="video-site-link"
            target="_blank"
            rel="noopener noreferrer"
          >
            {{ site.name }}
          </a>
        </div>
        <!-- 按资源类型渲染：题库用 QuizCard、导图用 MindmapViewer、代码用 CodeBlock -->
        <template v-if="detail.type === 'QUIZ'">
          <div v-if="quizItems.length" class="quiz-list">
            <QuizCard
              v-for="(item, index) in quizItems"
              :key="item.id || index"
              :item="item"
              :index="index + 1"
              @submit="(payload) => handleQuizAnswer(index, payload)"
            />
          </div>
          <p v-else class="detail-text">{{ detailText }}</p>
          <div v-if="quizResult" class="quiz-result">
            <strong>判分结果：{{ quizResult.score }} 分（{{ quizResult.correctCount }}/{{ quizResult.total }}）</strong>
            <p>{{ quizResult.message }}</p>
            <ul class="quiz-result-list">
              <li v-for="item in quizResult.items" :key="item.index" :class="{ wrong: !item.correct }">
                第 {{ item.index + 1 }} 题：{{ item.correct ? '正确' : '错误' }}
                <span v-if="!item.correct">（正确答案：{{ item.expected }}）</span>
                <span class="quiz-judge">{{ item.judge }}</span>
                <div v-if="item.explanation" class="quiz-explain">{{ item.explanation }}</div>
              </li>
            </ul>
          </div>
        </template>
        <template v-else-if="detail.type === 'MINDMAP'">
          <MindmapViewer v-if="mindmapTree" :jsonTree="mindmapTree" />
          <p v-else class="detail-text">{{ detailText }}</p>
        </template>
        <template v-else-if="detail.type === 'CODE'">
          <div v-if="codeCases.length" class="code-list">
            <div v-for="(item, index) in codeCases" :key="index" class="code-case">
              <p class="code-scene">{{ item.scene || `案例 ${index + 1}` }}</p>
              <CodeBlock :language="item.language || 'text'" :code="item.code || ''" />
              <p v-if="item.runExample" class="code-meta">运行示例：{{ item.runExample }}</p>
              <p v-if="item.variation" class="code-meta">变式：{{ item.variation }}</p>
            </div>
          </div>
          <p v-else class="detail-text">{{ detailText }}</p>
        </template>
        <template v-else-if="detail.type === 'VIDEO_SCRIPT'">
          <div v-if="videoSegments.length" class="video-script-list">
            <div v-for="(segment, index) in videoSegments" :key="index" class="video-segment">
              <div class="video-segment-head">
                <span class="video-segment-no">镜头 {{ segment.segmentNo ?? index + 1 }}</span>
                <span class="video-segment-title">{{ segment.title || '未命名片段' }}</span>
                <span v-if="segment.durationSec" class="video-segment-duration">
                  {{ segment.durationSec }} 秒
                </span>
              </div>
              <p v-if="segment.sceneType" class="video-segment-meta">场景：{{ segment.sceneType }}</p>
              <p v-if="segment.narration" class="detail-text">旁白：{{ segment.narration }}</p>
              <p v-if="segment.visualSuggestion" class="video-segment-meta">
                画面：{{ segment.visualSuggestion }}
              </p>
            </div>
          </div>
          <p v-else class="detail-text">{{ detailText }}</p>
        </template>
        <p v-else class="detail-text">{{ detailText }}</p>
        <p class="detail-hint">
          打开与完成都会被投递到 Kafka（learning.event），实时推荐会在下一次行为后重新计算。
        </p>
      </template>
      <StatePanel v-else state="loading" description="正在打开资源…" />
      <template #footer>
        <el-button @click="detailDialog = false">关闭</el-button>
        <el-button
          v-if="detail?.type === 'QUIZ'"
          type="primary"
          :loading="quizSubmitting"
          :disabled="!allAnswered || Boolean(quizResult)"
          @click="submitQuizAnswers"
        >
          {{ quizResult ? '已提交' : `提交练习（${answeredCount}/${quizItems.length}）` }}
        </el-button>
        <el-button type="primary" :disabled="!detail" @click="completeResource">标记为已完成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getResourceDetail,
  recordLearningEvent,
  searchResources,
  submitQuiz,
  suggestResources
} from '../../api'
import { useResourceStore } from '../../stores/resourceStore'
import StatePanel from '../../components/StatePanel.vue'
import WsProgress from '../../components/WsProgress.vue'
import QuizCard from '../../components/QuizCard.vue'
import MindmapViewer from '../../components/MindmapViewer.vue'
import CodeBlock from '../../components/CodeBlock.vue'

const resourceStore = useResourceStore()
const route = useRoute()
const router = useRouter()

const topic = ref('')
const topicError = ref('')
const topicInputRef = ref(null)

const keyword = ref('')
const filters = reactive({ type: '', difficulty: '', sort: 'relevance' })
const items = ref([])
const total = ref(0)
const tookMs = ref(0)
const nextCursor = ref(null)
const didYouMean = ref(null)
const loading = ref(false)
const error = ref('')
const pageIndex = ref(0)
const cursorStack = ref([null])

const detailDialog = ref(false)
const detail = ref(null)

/** 资源正文是 JSON；解析失败就原样展示，不能白屏 */
const detailParsed = computed(() => {
  const content = detail.value?.contentJson
  if (!content) return null
  try {
    return JSON.parse(content)
  } catch {
    return content
  }
})

const detailText = computed(() => {
  const parsed = detailParsed.value
  if (parsed == null) return '该资源没有正文内容。'
  if (typeof parsed === 'string') return parsed
  if (typeof parsed !== 'object') return String(parsed)
  // 六类资源的结构化字段：
  // DOC -> markdown / title，READING -> markdownContent / title，
  // 旧版演示数据或降级产物 -> text，其它兼容字段 -> content / summary / description。
  return (
    parsed.markdown ||
    parsed.markdownContent ||
    parsed.text ||
    parsed.content ||
    parsed.summary ||
    parsed.description ||
    JSON.stringify(parsed, null, 2)
  )
})

const quizItems = computed(() => {
  if (detail.value?.type !== 'QUIZ' || !detailParsed.value || typeof detailParsed.value !== 'object') {
    return []
  }
  return Array.isArray(detailParsed.value.items) ? detailParsed.value.items : []
})

const mindmapTree = computed(() => {
  const parsed = detailParsed.value
  if (!parsed) return ''
  if (typeof parsed === 'string') return parsed
  if (typeof parsed !== 'object') return ''
  if (parsed.jsonTree != null) return parsed.jsonTree
  if (parsed.root != null) return parsed.root
  if (Array.isArray(parsed)) return parsed
  // 只有 text 摘要的旧数据不强行渲染成“节点”，交给 detailText 兜底展示。
  const looksLikeTree = parsed.children || parsed.content || parsed.title || parsed.name || parsed.label || parsed.topic
  return looksLikeTree ? parsed : ''
})

const codeCases = computed(() => {
  const parsed = detailParsed.value
  if (!parsed || typeof parsed !== 'object') return []
  return Array.isArray(parsed.cases) ? parsed.cases : []
})

const videoSegments = computed(() => {
  const parsed = detailParsed.value
  if (!parsed || typeof parsed !== 'object') return []
  return Array.isArray(parsed.segments) ? parsed.segments : []
})

const VIDEO_SITES = [
  {
    name: '哔哩哔哩',
    buildUrl: (query) => `https://search.bilibili.com/all?keyword=${encodeURIComponent(query)}`
  },
  {
    name: 'YouTube',
    buildUrl: (query) => `https://www.youtube.com/results?search_query=${encodeURIComponent(query)}`
  },
  {
    name: '中国大学MOOC',
    buildUrl: (query) => `https://www.icourse163.org/search.htm?search=${encodeURIComponent(query)}#/`
  },
  {
    name: '腾讯视频',
    buildUrl: (query) => `https://v.qq.com/x/search/?q=${encodeURIComponent(query)}`
  }
]

function videoQuery(topic) {
  return `${String(topic || '').trim()} 教程`.trim()
}

function videoSearchUrl(topic) {
  return VIDEO_SITES[0].buildUrl(videoQuery(topic))
}

const videoSiteLinks = computed(() => {
  const topic = detail.value?.topic
  if (!topic) return []
  const query = videoQuery(topic)
  return VIDEO_SITES.map((site) => ({ name: site.name, url: site.buildUrl(query) }))
})

const quizAnswers = ref({})
const quizResult = ref(null)
const quizSubmitting = ref(false)
const quizStartedAt = ref(0)
const answeredCount = computed(() => Object.keys(quizAnswers.value).length)
const allAnswered = computed(
  () => quizItems.value.length > 0 && answeredCount.value === quizItems.value.length
)

function handleQuizAnswer(index, payload) {
  quizAnswers.value = { ...quizAnswers.value, [index]: payload }
}

/** 一次性提交全部答案：判分、落 quiz_records 与画像回写都在后端完成 */
async function submitQuizAnswers() {
  if (!detail.value || !allAnswered.value || quizResult.value) return
  quizSubmitting.value = true
  try {
    const durationSec = quizStartedAt.value
      ? Math.max(1, Math.round((Date.now() - quizStartedAt.value) / 1000))
      : undefined
    const res = await submitQuiz({
      studentId: resourceStore.studentId,
      resourceId: detail.value.id,
      answers: quizItems.value.map((_, index) => quizAnswers.value[index]?.answer ?? ''),
      durationSec
    })
    quizResult.value = res.data
    ElMessage.success(`练习已判分：${res.data.score} 分`)
    recordLearningEvent(resourceStore.studentId, 'quiz_submit', {
      resourceId: detail.value.id,
      topic: detail.value.topic,
      score: res.data.score
    }).catch(() => {})
  } catch (e) {
    ElMessage.error(e?.userMessage || e?.message || '判分失败，请稍后重试')
  } finally {
    quizSubmitting.value = false
  }
}

/** 打开资源：拉详情并上报 resource_open（Kafka 学习行为事件） */
async function openResource(item) {
  detail.value = null
  quizAnswers.value = {}
  quizResult.value = null
  quizStartedAt.value = 0
  detailDialog.value = true
  try {
    const res = await getResourceDetail(item.id)
    detail.value = res.data || null
  } catch {
    detailDialog.value = false
    return
  }
  if (detail.value?.type === 'QUIZ') {
    quizStartedAt.value = Date.now()
  }
  reportBehaviour('resource_open')
}

function completeResource() {
  if (!detail.value) return
  reportBehaviour('resource_complete')
  ElMessage.success('已标记完成，实时推荐会按这次行为重新计算')
  detailDialog.value = false
}

/**
 * 上报学习行为。载荷全部取资源表里的真实字段，
 * 不用前端猜出来的标签去喂兴趣窗口。
 */
function reportBehaviour(eventType) {
  const resource = detail.value
  if (!resource) return
  recordLearningEvent(resourceStore.studentId, eventType, {
    resourceId: resource.id,
    topic: resource.topic,
    difficulty: resource.difficulty,
    resourceType: resource.type,
    knowledgePoints: knowledgePoints(resource.metaJson)
  }).catch(() => {})
}

function knowledgePoints(metaJson) {
  if (!metaJson) return []
  try {
    const parsed = JSON.parse(metaJson)
    if (Array.isArray(parsed)) return parsed.filter((item) => typeof item === 'string')
    return Array.isArray(parsed?.knowledgePoints) ? parsed.knowledgePoints : []
  } catch {
    return []
  }
}

const typeOptions = [
  { value: 'DOC', label: '课程文档' },
  { value: 'MINDMAP', label: '思维导图' },
  { value: 'QUIZ', label: '题库' },
  { value: 'READING', label: '拓展阅读' },
  { value: 'VIDEO_SCRIPT', label: '视频脚本' },
  { value: 'CODE', label: '代码案例' }
]

const difficultyOptions = [
  { value: 'easy', label: '入门' },
  { value: 'medium', label: '进阶' },
  { value: 'hard', label: '挑战' }
]

const tagTypes = {
  DOC: '',
  MINDMAP: 'success',
  QUIZ: 'warning',
  READING: 'info',
  VIDEO_SCRIPT: 'danger',
  CODE: 'primary'
}

const labels = Object.fromEntries(typeOptions.map((option) => [option.value, option.label]))
const difficultyLabels = Object.fromEntries(
  difficultyOptions.map((option) => [option.value, option.label])
)

const hasFilters = computed(
  () =>
    !!keyword.value.trim() ||
    !!filters.type ||
    !!filters.difficulty ||
    filters.sort !== 'relevance'
)

const activeFilterLabels = computed(() => {
  const chips = []
  if (keyword.value.trim()) {
    chips.push({ key: 'keyword', label: `关键词：${keyword.value.trim()}` })
  }
  if (filters.type) {
    chips.push({ key: 'type', label: `类型：${typeLabel(filters.type)}` })
  }
  if (filters.difficulty) {
    chips.push({ key: 'difficulty', label: `难度：${difficultyLabel(filters.difficulty)}` })
  }
  if (filters.sort !== 'relevance') {
    chips.push({ key: 'sort', label: '排序：最新优先' })
  }
  return chips
})

const emptyDescription = computed(() => {
  if (hasFilters.value) {
    return keyword.value.trim()
      ? `没有找到“${keyword.value.trim()}”相关资源，试试更短的关键词，或清空筛选条件。`
      : '当前筛选条件下没有资源，清空筛选后再试。'
  }
  return '还没有生成过资源。先在上方输入学习主题，生成一套六类资源。'
})

const emptyTitle = computed(() =>
  hasFilters.value ? '没有找到匹配资源' : '暂无学习资源'
)

let requestSeq = 0
let autoSearchTimer = null
let programmaticKeyword = null

function typeLabel(type) {
  return labels[type] || type || '未知类型'
}

function difficultyLabel(difficulty) {
  return difficultyLabels[difficulty] || difficulty || '未标注'
}

function tagType(type) {
  return tagTypes[type] ?? ''
}

function formatTime(value) {
  if (!value) return '-'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleString('zh-CN')
}

function escapeHtml(value) {
  return String(value || '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;')
}

function focusTopicInput() {
  topicInputRef.value?.focus?.()
}

/** 本次任务新生成的资源：列表里打高亮，方便用户直接定位。 */
function isNewResource(id) {
  return resourceStore.newResourceIds.includes(id)
}

function handleGenerate() {
  if (resourceStore.generating) return
  if (!topic.value.trim()) {
    topicError.value = '请输入学习主题'
    focusTopicInput()
    return
  }
  topicError.value = ''
  resourceStore
    .generate(topic.value.trim())
    // generate 会等到任务进入 DONE 才 resolve，这里再检索就能拿到新资源；
    // 切到「最新优先」保证新资源在第一页（否则可能被翻页挤到后面看不到）
    .then(() => {
      filters.sort = 'latest'
      applySearch(true)
    })
    .catch(() => {})
}

function fetchSuggestions(queryString, callback) {
  const prefix = queryString.trim()
  if (!prefix) {
    callback([])
    return
  }
  suggestResources(prefix, 8)
    .then((res) => {
      callback((res.data || []).map((item) => ({ value: item.text, count: item.count })))
    })
    .catch(() => callback([]))
}

function setKeyword(value) {
  programmaticKeyword = value
  keyword.value = value
}

function handleSuggestionSelect(item) {
  setKeyword(item.value)
  applySearch(true)
}

function useSuggestion(value) {
  setKeyword(value)
  applySearch(true)
}

function applySearch(reset) {
  clearTimeout(autoSearchTimer)
  if (reset) {
    cursorStack.value = [null]
    pageIndex.value = 0
  }
  loadPage(cursorStack.value[pageIndex.value])
}

async function loadPage(cursor) {
  const seq = ++requestSeq
  loading.value = true
  error.value = ''
  didYouMean.value = null
  try {
    const res = await searchResources({
      keyword: keyword.value.trim() || undefined,
      type: filters.type || undefined,
      difficulty: filters.difficulty || undefined,
      sort: filters.sort,
      cursor: cursor || undefined,
      size: 10,
      studentId: resourceStore.studentId
    })
    if (seq !== requestSeq) return
    const data = res.data || {}
    items.value = data.items || []
    total.value = data.total || 0
    nextCursor.value = data.nextCursor || null
    didYouMean.value = data.didYouMean || null
    tookMs.value = data.tookMs || 0
    syncUrl()
  } catch (e) {
    if (seq !== requestSeq) return
    items.value = []
    total.value = 0
    nextCursor.value = null
    error.value = e?.userMessage || e?.message || '检索失败，请稍后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

/** 当前检索状态 → URL query：筛选条件 + 页码 + 当前页游标。 */
function buildQuery() {
  const query = {}
  const keywordValue = keyword.value.trim()
  if (keywordValue) query.keyword = keywordValue
  if (filters.type) query.type = filters.type
  if (filters.difficulty) query.difficulty = filters.difficulty
  if (filters.sort !== 'relevance') query.sort = filters.sort
  if (pageIndex.value > 0) query.page = String(pageIndex.value + 1)
  const cursor = cursorStack.value[pageIndex.value]
  if (cursor) query.cursor = cursor
  return query
}

function queryEquals(left, right) {
  const keys = new Set([...Object.keys(left), ...Object.keys(right)])
  for (const key of keys) {
    if ((left[key] ?? '') !== (right[key] ?? '')) return false
  }
  return true
}

/**
 * 状态写回 URL。筛选与翻页都走 push，
 * 这样浏览器后退能逐条回退到上一次的筛选/页码。
 */
function syncUrl() {
  const query = buildQuery()
  if (queryEquals(query, route.query)) return
  router.push({ query })
}

/** URL → 页面状态；游标回填到本地栈，供「上一页」使用。 */
function applyQuery(query) {
  setKeyword(typeof query.keyword === 'string' ? query.keyword : '')
  filters.type = typeof query.type === 'string' ? query.type : ''
  filters.difficulty = typeof query.difficulty === 'string' ? query.difficulty : ''
  filters.sort = query.sort === 'latest' ? 'latest' : 'relevance'

  const cursor = typeof query.cursor === 'string' ? query.cursor : null
  const page = Math.max(1, Number.parseInt(query.page, 10) || 1)
  if (!cursor || page <= 1) {
    cursorStack.value = [null]
    pageIndex.value = 0
    return
  }
  const known = cursorStack.value.indexOf(cursor)
  if (known > 0) {
    cursorStack.value = cursorStack.value.slice(0, known + 1)
    pageIndex.value = known
    return
  }
  cursorStack.value = [null, cursor]
  pageIndex.value = 1
}

function nextPage() {
  if (!nextCursor.value) return
  cursorStack.value = [...cursorStack.value.slice(0, pageIndex.value + 1), nextCursor.value]
  pageIndex.value += 1
  loadPage(nextCursor.value)
}

function prevPage() {
  if (pageIndex.value === 0) return
  pageIndex.value -= 1
  loadPage(cursorStack.value[pageIndex.value])
}

function resetFilters() {
  setKeyword('')
  filters.type = ''
  filters.difficulty = ''
  filters.sort = 'relevance'
  applySearch(true)
}

function removeFilter(key) {
  if (key === 'keyword') {
    setKeyword('')
  } else if (key === 'type') {
    filters.type = ''
  } else if (key === 'difficulty') {
    filters.difficulty = ''
  } else if (key === 'sort') {
    filters.sort = 'relevance'
  }
  applySearch(true)
}

watch(keyword, (value) => {
  if (programmaticKeyword !== null && value === programmaticKeyword) {
    programmaticKeyword = null
    return
  }
  programmaticKeyword = null
  clearTimeout(autoSearchTimer)
  autoSearchTimer = setTimeout(() => applySearch(true), 300)
})

// 浏览器前进/后退时从 URL 还原状态并重新检索；
// 自身 push 产生的变化被 queryEquals 忽略，避免重复请求。
watch(
  () => route.query,
  (query) => {
    if (queryEquals(buildQuery(), query)) return
    applyQuery(query)
    loadPage(cursorStack.value[pageIndex.value])
  }
)

onMounted(async () => {
  // 从推荐页跳转过来时带 open=<资源id>：先按 URL 还原检索状态，再直接打开该资源详情。
  // 先记下 id，因为 loadPage 会把筛选状态写回 URL，open 参数随后会被清理。
  const requestedOpenId = Number(route.query.open)
  applyQuery(route.query)
  await loadPage(cursorStack.value[pageIndex.value])
  if (Number.isFinite(requestedOpenId) && requestedOpenId > 0) {
    await openResource({ id: requestedOpenId })
  }
})

onBeforeUnmount(() => {
  clearTimeout(autoSearchTimer)
})
</script>

<style scoped>
.generate-form {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: var(--space-2);
}

.generate-form .field {
  flex: 1 1 280px;
  min-width: 240px;
}

.generate-form :deep(.el-button) {
  min-height: 44px;
}

.is-invalid :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--color-danger) inset;
}

.search-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.search-meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.search-meta strong {
  color: var(--color-text);
  font-size: var(--text-sm);
}

.search-form {
  display: grid;
  grid-template-columns: minmax(240px, 1fr) repeat(3, minmax(140px, 180px)) auto auto;
  gap: var(--space-2);
  align-items: end;
}

.search-field {
  min-width: 0;
}

.filter-field {
  min-width: 0;
}

.search-form :deep(.el-button) {
  /* 触屏可点区域下限 44×44 */
  min-width: 44px;
  min-height: 44px;
}

.suggestion-text {
  color: var(--color-text);
}

.suggestion-count {
  float: right;
  margin-left: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.active-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
  margin-top: var(--space-2);
}

.active-filter-label {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.did-you-mean {
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--color-warning-soft);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.link-button {
  border: 0;
  background: none;
  color: var(--color-primary);
  cursor: pointer;
  font-size: inherit;
  font-weight: var(--font-weight-semibold);
  text-decoration: underline;
}

.link-button:hover {
  color: var(--color-primary-strong);
}

.result-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-top: var(--space-3);
  padding: 0;
  list-style: none;
}

.result-item {
  padding: var(--space-3);
  border: 1px solid var(--color-border-soft);
  border-radius: var(--radius-md);
  background: var(--color-surface);
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.result-item:hover {
  border-color: var(--color-primary-border);
  box-shadow: var(--shadow-md);
}

.result-item.is-new {
  border-color: var(--color-success);
  background: var(--color-success-soft, var(--color-surface));
}

.result-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.result-title {
  font-size: var(--text-base);
  font-weight: var(--font-weight-semibold);
}

.result-snippet {
  display: -webkit-box;
  overflow: hidden;
  margin-top: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  line-height: 1.7;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
}

.result-meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  margin-top: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.pager {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.pager-info {
  margin-right: auto;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

@media (max-width: 1100px) {
  .search-form {
    grid-template-columns: 1fr 1fr;
  }
}

@media (max-width: 640px) {
  .search-form {
    grid-template-columns: 1fr;
  }

  .search-form :deep(.el-button) {
    width: 100%;
  }

  .pager {
    justify-content: stretch;
  }

  .pager .el-button {
    flex: 1;
  }
}

/* 资源详情弹窗 */
.detail-head {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  flex-wrap: wrap;
  margin-bottom: var(--space-2);
}

.detail-meta {
  margin-left: auto;
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.detail-text {
  font-size: var(--text-sm);
  line-height: 1.9;
  color: var(--color-text-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.detail-hint {
  margin-top: var(--space-3);
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.quiz-list {
  max-height: 520px;
  overflow-y: auto;
  padding-right: var(--space-1);
}

.quiz-result {
  margin-top: var(--space-3);
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--color-surface-soft);
  font-size: var(--text-sm);
}

.quiz-result-list {
  margin: var(--space-2) 0 0;
  padding-left: var(--space-4);
  line-height: 1.8;
}

.quiz-result-list li.wrong {
  color: var(--color-danger);
}

.quiz-judge {
  margin-left: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.quiz-explain {
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.code-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  max-height: 520px;
  overflow-y: auto;
}

.code-case {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.code-scene {
  font-size: var(--text-sm);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
}

.code-meta {
  font-size: var(--text-xs);
  color: var(--color-text-muted);
  white-space: pre-wrap;
}

.video-site-links {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin: 10px 0 12px;
}

.video-site-label {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.video-site-link {
  display: inline-flex;
  align-items: center;
  padding: 2px 10px;
  border: 1px solid var(--color-primary);
  border-radius: 999px;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: var(--text-xs);
  line-height: 1.6;
  text-decoration: none;
}

.video-site-link:hover {
  filter: brightness(0.96);
}

.video-script-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  max-height: 520px;
  overflow-y: auto;
}

.video-segment {
  padding: var(--space-3);
  border: 1px solid var(--color-border-soft);
  border-radius: var(--radius-md);
  background: var(--color-surface-soft);
}

.video-segment-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-1);
}

.video-segment-no {
  font-size: var(--text-xs);
  font-weight: var(--font-weight-bold);
  color: var(--color-primary);
}

.video-segment-title {
  font-size: var(--text-sm);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text);
}

.video-segment-duration {
  margin-left: auto;
  font-size: var(--text-xs);
  color: var(--color-text-muted);
}

.video-segment-meta {
  margin-top: var(--space-1);
  font-size: var(--text-xs);
  line-height: 1.7;
  color: var(--color-text-muted);
  white-space: pre-wrap;
}
</style>
