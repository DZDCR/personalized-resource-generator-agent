import request from './request'

/**
 * 文件上传相关接口。
 *
 * 大文件走 nginx → tusd → RustFS，前端由 @uppy/tus 直接与 `/files/` 交互，
 * 这里的接口只负责配置、凭证、小文件批量写、列表、下载与删除。
 * 身份由服务端的 HttpOnly 会话 Cookie 决定，前端不传 studentId。
 */

/** tus 端点、分片大小、文件限制与批量导入限额 */
export function getUploadConfig() {
  return request.get('/upload/config')
}

/** 签发上传凭证（同时下发会话 Cookie） */
export function createUploadToken() {
  return request.post('/upload/token')
}

/** 小文件批量直传：一次 multipart 请求写入多个文件 */
export function uploadBatch(formData) {
  return request.post('/upload/batch', formData)
}

/** 秒传检查：按文件内容 SHA-256 查询，命中则由服务端直接登记一条已完成记录 */
export function checkInstantUpload(payload) {
  return request.post('/upload/check', payload)
}

/** 当前会话已上传的文件列表 */
export function listUploadFiles() {
  return request.get('/upload/files')
}

/** 下载地址：交给浏览器直接打开，支持 Range 与断点续传 */
export function downloadUrl(id) {
  return `/api/upload/files/${id}/download`
}

export function deleteUploadFile(id) {
  return request.delete(`/upload/files/${id}`)
}
