<template>
  <div class="audit-page">
    <el-card shadow="never" :body-style="{ padding: '12px' }">
      <div class="toolbar">
        <el-input
          v-if="canAudit"
          v-model="filter.username"
          size="small"
          clearable
          placeholder="用户名"
          style="width: 150px"
          @keyup.enter="search"
        />
        <el-select
          v-model="filter.eventType"
          size="small"
          clearable
          placeholder="全部事件"
          style="width: 190px"
          @change="search"
        >
          <el-option v-for="code in eventTypes" :key="code" :label="label(code)" :value="code" />
        </el-select>
        <el-select
          v-model="filter.success"
          size="small"
          clearable
          placeholder="全部结果"
          style="width: 120px"
          @change="search"
        >
          <el-option label="成功" :value="true" />
          <el-option label="失败" :value="false" />
        </el-select>
        <el-select v-model="range" size="small" style="width: 120px" @change="search">
          <el-option label="今天" value="today" />
          <el-option label="近 7 天" value="7d" />
          <el-option label="近 30 天" value="30d" />
          <el-option label="全部" value="all" />
        </el-select>
        <el-button size="small" type="primary" plain :loading="loading" @click="search">查询</el-button>

        <div class="spacer" />
        <span class="scope">{{ scopeHint }}</span>
      </div>
    </el-card>

    <el-card shadow="never" :body-style="{ padding: '0' }">
      <el-table
        v-loading="loading"
        :data="items"
        size="small"
        height="calc(100vh - 340px)"
        :empty-text="emptyText"
      >
        <el-table-column type="expand" width="40">
          <template #default="{ row }">
            <div class="expand">
              <div><span class="label">事件编码</span>{{ row.eventType }}</div>
              <div><span class="label">详情</span>{{ row.detail || '-' }}</div>
              <div><span class="label">IP</span>{{ row.ip || '-' }}</div>
              <div><span class="label">客户端</span>{{ row.userAgent || '-' }}</div>
              <div><span class="label">用户 ID</span>{{ row.userId ?? '-' }}</div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="165">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="事件" min-width="170">
          <template #default="{ row }">
            <span class="event-name">{{ label(row.eventType) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="用户" width="95">
          <template #default="{ row }">{{ row.username || '-' }}</template>
        </el-table-column>
        <el-table-column label="结果" width="68">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'" size="small" effect="plain">
              {{ row.success ? '成功' : '失败' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <span class="total">共 {{ total }} 条</span>
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :page-sizes="[20, 50, 100]"
          :total="total"
          layout="sizes, prev, pager, next"
          small
          @current-change="load"
          @size-change="onSizeChange"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { getAuditEventTypes, getAuditLogs } from '../api/logs'
import { useAuthStore } from '../stores/authStore'

const props = defineProps({
  category: { type: String, required: true }
})

const auth = useAuthStore()
const canAudit = computed(() => auth.hasPerm('rbac:audit:read'))
const isLogin = computed(() => props.category === 'LOGIN')
const scopeHint = computed(() => {
  if (!isLogin.value) {
    return canAudit.value ? '全部业务与管理操作记录' : '仅管理员或审计员可见'
  }
  return canAudit.value ? '全部账号的登录与会话记录' : '仅显示你自己的登录记录'
})

const EVENT_LABELS = {
  LOGIN_PASSWORD_SUCCESS: '密码登录成功',
  LOGIN_PASSWORD_FAIL: '密码登录失败',
  LOGIN_OTP_SUCCESS: '验证码登录成功',
  LOGIN_OTP_FAIL: '验证码登录失败',
  LOGIN_SSO_SUCCESS: '单点登录成功',
  LOGIN_LOCKED: '账号锁定',
  LOGOUT: '退出登录',
  TOKEN_REFRESH: '令牌刷新',
  REGISTER: '注册账号',
  PASSWORD_RESET: '重置密码',
  PASSWORD_CHANGE: '修改密码',
  ROLE_ASSIGN: '分配角色',
  ROLE_CREATE: '创建角色',
  ROLE_UPDATE: '修改角色',
  ROLE_DELETE: '删除角色',
  ROLE_PERMISSION_ASSIGN: '角色授权',
  ROLE_SWITCH: '切换角色',
  PERMISSION_CREATE: '创建权限',
  PERMISSION_UPDATE: '修改权限',
  PERMISSION_DELETE: '删除权限',
  CONSTRAINT_CREATE: '创建约束',
  CONSTRAINT_UPDATE: '修改约束',
  CONSTRAINT_DELETE: '删除约束',
  USER_CREATE: '创建用户',
  USER_STATUS: '启用/禁用用户',
  USER_UNLOCK: '解锁用户',
  USER_PASSWORD_RESET: '重置用户密码',
  CHAT_SEND: '发送对话消息',
  TUTOR_ASK: '向 AI 提问',
  RESOURCE_GENERATE: '生成学习资源',
  PATH_GENERATE: '生成学习路径',
  QUIZ_SUBMIT: '提交随堂测验',
  TELEMETRY_REPORT: '上报学习行为',
  IM_CREATE_DIRECT: '发起私聊',
  IM_CREATE_GROUP: '创建群聊',
  IM_SEND: '发送聊天消息',
  IM_READ: '标记会话已读',
  UPLOAD_TOKEN: '申请上传凭证',
  UPLOAD_BATCH: '批量登记上传文件',
  UPLOAD_DELETE: '删除上传文件',
  PROMPT_RELOAD: '重载提示词',
  API_OPERATION: '业务操作'
}

const loading = ref(false)
const denied = ref(false)
const items = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const range = ref('7d')
const eventTypes = ref([])
const filter = reactive({ username: '', eventType: '', success: null })

const emptyText = computed(() => {
  if (denied.value) {
    return '需要管理员或审计员权限才能查看操作日志'
  }
  return '暂无日志'
})

function label(code) {
  return EVENT_LABELS[code] || code || '-'
}

function formatTime(value) {
  if (!value) {
    return '-'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return date.toLocaleString('zh-CN', { hour12: false }).replace(/\//g, '-')
}

/** 时间范围换算成后端要的 ISO 时间点。 */
function timeRange() {
  const now = new Date()
  const start = new Date(now)
  if (range.value === 'today') {
    start.setHours(0, 0, 0, 0)
  } else if (range.value === '7d') {
    start.setDate(start.getDate() - 7)
  } else if (range.value === '30d') {
    start.setDate(start.getDate() - 30)
  } else {
    return {}
  }
  return { from: start.toISOString(), to: now.toISOString() }
}

async function load() {
  loading.value = true
  try {
    const { from, to } = timeRange()
    const res = await getAuditLogs({
      category: props.category,
      username: canAudit.value ? filter.username || undefined : undefined,
      eventType: filter.eventType || undefined,
      success: typeof filter.success === 'boolean' ? filter.success : undefined,
      from,
      to,
      page: page.value - 1,
      size: size.value
    })
    items.value = res.data?.items || []
    total.value = res.data?.total || 0
    denied.value = false
  } catch (error) {
    items.value = []
    total.value = 0
    denied.value = error.code === 403
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function onSizeChange() {
  page.value = 1
  load()
}

onMounted(async () => {
  try {
    const res = await getAuditEventTypes(props.category)
    eventTypes.value = res.data || []
  } catch {
    eventTypes.value = []
  }
  await load()
})
</script>

<style scoped>
.audit-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.spacer {
  flex: 1;
}

.scope {
  font-size: 12px;
  color: #909399;
}

.event-name {
  color: #0f172a;
}

.expand {
  padding: 6px 16px 10px 46px;
  display: grid;
  gap: 4px;
  font-size: 12px;
  color: #606266;
  line-height: 1.7;
  word-break: break-all;
}

.expand .label {
  display: inline-block;
  width: 70px;
  color: #909399;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-top: 1px solid #f0f2f5;
}

.total {
  font-size: 12px;
  color: #909399;
}
</style>
