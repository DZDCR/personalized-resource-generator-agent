import request from './request'

/** 登录日志 / 操作日志：分页查询认证审计表。 */
export const getAuditLogs = (params) => request.get('/logs/center/audit', { params })

/** 某一分类下可选的事件类型（用于筛选下拉）。 */
export const getAuditEventTypes = (category) =>
  request.get('/logs/center/audit/event-types', { params: { category }, silent: true })
