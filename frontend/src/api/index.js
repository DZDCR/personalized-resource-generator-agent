import request from './request'

export function sendChat(studentId, message, mode) {
  return request.post('/chat', { studentId, message, mode })
}

export function getProfile(studentId) {
  return request.get(`/profile/${studentId}`)
}

export function generateResources(studentId, topic, resourceTypes) {
  return request.post('/resources/generate', { studentId, topic, resourceTypes })
}

/**
 * 查询生成任务状态（Redis）。
 * WebSocket 只能推进度、不保证可达，页面的「任务是否结束」以这里为准；
 * silent 避免轮询过程中的偶发 404（任务刚入队还没写状态）弹出一串错误提示。
 */
export function getTaskStatus(taskId) {
  return request.get(`/resources/task/${taskId}`, { silent: true })
}

export function listResources(studentId) {
  return request.get(`/resources/${studentId}`)
}

/** 资源详情（打开资源时展示正文，并上报 resource_open 行为） */
export function getResourceDetail(id) {
  return request.get(`/resources/detail/${id}`)
}

/** 全文检索：筛选、排序、游标分页均由后端倒排索引完成。 */
export function searchResources(params) {
  return request.get('/resources/search', { params })
}

/** 搜索框下拉联想。 */
export function suggestResources(prefix, limit = 8) {
  return request.get('/resources/suggest', { params: { prefix, limit } })
}

export function generatePath(studentId, targetTopic) {
  return request.post('/path/generate', { studentId, targetTopic })
}

export function getCurrentPath(studentId) {
  return request.get(`/path/${studentId}`)
}

export function completePathNode(nodeId, studentId) {
  return request.post(`/path/node/${nodeId}/done`, null, { params: { studentId } })
}

export function submitQuiz(payload) {
  return request.post('/quiz/submit', payload)
}

export function askTutor(studentId, question) {
  return request.post(`/tutor/ask?studentId=${studentId}&question=${encodeURIComponent(question)}`)
}

export function weeklyAssessment(studentId) {
  return request.get(`/assessment/${studentId}/weekly`)
}

// ---------------------------------------------------------------------------
// 实时聊天（IM）
// ---------------------------------------------------------------------------

export function listImUsers() {
  return request.get('/im/demo/users')
}

export function listImConversations(studentId) {
  return request.get('/im/conversations', { params: { studentId } })
}

export function getImMessages(conversationId, studentId, afterSeq = 0, limit = 50) {
  return request.get(`/im/conversations/${conversationId}/messages`, {
    params: { studentId, afterSeq, limit }
  })
}

export function sendImMessage(conversationId, payload) {
  return request.post(`/im/conversations/${conversationId}/messages`, payload)
}

export function markImRead(conversationId, studentId, seq) {
  return request.post(`/im/conversations/${conversationId}/read`, { studentId, seq })
}

export function createImGroup(payload) {
  return request.post('/im/conversations/group', payload)
}

export function createImDirect(payload) {
  return request.post('/im/conversations/direct', payload)
}

// ---------------------------------------------------------------------------
// 日志框架（自研实现，见 backend/.../logging）
// ---------------------------------------------------------------------------

/** 查询最近日志：level 为最小级别，afterSeq 用于增量拉取 */
export function queryLogs(params) {
  return request.get('/logs', { params })
}

/** 框架运行状态：级别、缓冲水位、异步队列积压与丢弃量 */
export function getLogStats() {
  return request.get('/logs/stats')
}

/** 清空页面缓冲（不影响文件日志） */
export function clearLogs() {
  return request.delete('/logs')
}

/** 运行期修改某个包/类的日志级别 */
export function setLogLevel(name, level) {
  return request.post('/logs/level', null, { params: { name, level } })
}

/** 打一条指定级别的演示日志 */
export function writeDemoLog(payload) {
  return request.post('/logs/demo', payload)
}

/** 模拟一次完整的资源生成链路（多 logger + 多级别 + 异常 + 同一 traceId） */
export function runDemoScenario() {
  return request.post('/logs/demo/scenario')
}

/** 抛出未捕获异常，验证堆栈捕获与全局异常处理 */
export function throwDemoException() {
  return request.post('/logs/demo/exception')
}

/** 批量写日志，观察环形缓冲淘汰与异步队列表现 */
export function burstDemoLogs(count) {
  return request.post('/logs/demo/burst', null, { params: { count } })
}

/** 查看各级别的实际生效值（演示级别继承） */
export function getLogLevels() {
  return request.get('/logs/demo/levels')
}

/** 日志目录下可查看的落盘文件（logback 的 system.log / error.log + 自研框架的 app-*.log） */
export function listLogFiles() {
  return request.get('/logs/files')
}

/** 读取某个日志文件尾部内容，可按最低级别与关键字过滤 */
export function readLogFile(name, params) {
  return request.get(`/logs/files/${encodeURIComponent(name)}`, { params })
}

/** 持久化操作日志（AOP 切面写入 sys_operation_log） */
export function queryOperationLogs(params) {
  return request.get('/operation-logs', { params })
}

/** 数据变更日志（记录变更前后字段，可按日志恢复） */
export function queryDataChanges(params) {
  return request.get('/data-changes', { params })
}

/** 按变更日志把记录恢复为变更前的值 */
export function restoreDataChange(id) {
  return request.post(`/data-changes/${id}/restore`)
}

// ---------------------------------------------------------------------------
// 学习行为埋点（写入 learning_events，同时投递 Kafka 供实时推荐消费）
// ---------------------------------------------------------------------------

export function recordLearningEvent(studentId, eventType, payload) {
  return request.post(`/telemetry/${studentId}/${eventType}`, payload)
}

// ---------------------------------------------------------------------------
// 实时推荐（Kafka 消费端算出，读路径是 Redis 缓存）
// ---------------------------------------------------------------------------

/** limit 为 0 表示用后端默认条数 */
export function getRecommendations(studentId, limit = 0) {
  return request.get(`/recommendations/${studentId}`, { params: { limit } })
}

/** 跳过缓存，立刻按当前兴趣窗口重算 */
export function refreshRecommendations(studentId, limit = 0) {
  return request.post(`/recommendations/${studentId}/refresh`, null, { params: { limit } })
}

/** 推荐负反馈：不感兴趣，7 天内不再召回该资源 */
export function submitRecommendationFeedback(studentId, resourceId, reason = 'not_interested') {
  return request.post(`/recommendations/${studentId}/feedback`, { resourceId, reason })
}

// ---------------------------------------------------------------------------
// 管理员大屏：业务数据大屏 + 安全运维大屏（均由前端管理员菜单进入）
// ---------------------------------------------------------------------------

/** 业务数据大屏：学生、资源、画像、题库、评估、路径、聊天、任务的真实聚合。 */
export function getBusinessDashboard() {
  return request.get('/admin/dashboard/business')
}

/** 安全运维大屏：账号状态、今日登录成功/失败、审计事件与最近安全记录。 */
export function getSecurityMetrics() {
  return request.get('/ops/security/metrics', { silent: true })
}

/** 队列趋势：minutes 回看区间，bucketSeconds 桶宽。 */
export function getMqMetricsHistory(params) {
  return request.get('/ops/mq/metrics/history', { params })
}

/** 采样器状态：采样间隔、保留时长、SSE 订阅数。 */
export function getSamplerStatus() {
  return request.get('/ops/mq/metrics/sampler')
}

// ---------------------------------------------------------------------------
// 动态菜单与数据字典（MyBatis-Plus 维护的配置数据）
// ---------------------------------------------------------------------------

/** 当前登录用户可见的动态菜单树 */
export function getMenus() {
  return request.get('/menus', { silent: true })
}

/** 读取某个字典类型的启用项，例如 difficulty / resource_type */
export function getDictionaryItems(typeCode) {
  return request.get(`/dict/${encodeURIComponent(typeCode)}`)
}

export function listDictTypes() {
  return request.get('/admin/dictionaries')
}

export function createDictType(payload) {
  return request.post('/admin/dictionaries', payload)
}

export function updateDictType(id, payload) {
  return request.put(`/admin/dictionaries/${id}`, payload)
}

export function deleteDictType(id) {
  return request.delete(`/admin/dictionaries/${id}`)
}

export function listDictItems(typeCode) {
  return request.get(`/admin/dictionaries/${encodeURIComponent(typeCode)}/items`)
}

export function createDictItem(typeCode, payload) {
  return request.post(`/admin/dictionaries/${encodeURIComponent(typeCode)}/items`, payload)
}

export function updateDictItem(id, payload) {
  return request.put(`/admin/dictionaries/items/${id}`, payload)
}

export function deleteDictItem(id) {
  return request.delete(`/admin/dictionaries/items/${id}`)
}

export function listAdminMenus() {
  return request.get('/admin/menus')
}

export function createAdminMenu(payload) {
  return request.post('/admin/menus', payload)
}

export function updateAdminMenu(id, payload) {
  return request.put(`/admin/menus/${id}`, payload)
}

export function deleteAdminMenu(id) {
  return request.delete(`/admin/menus/${id}`)
}