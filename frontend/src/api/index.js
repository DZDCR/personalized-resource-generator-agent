import request from './request'

export function sendChat(studentId, message) {
  return request.post('/chat', { studentId, message })
}

export function getProfile(studentId) {
  return request.get(`/profile/${studentId}`)
}

export function generateResources(studentId, topic, resourceTypes) {
  return request.post('/resources/generate', { studentId, topic, resourceTypes })
}

export function listResources(studentId) {
  return request.get(`/resources/${studentId}`)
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