import { createSHA256 } from 'hash-wasm'

const NATIVE_LIMIT = 32 * 1024 * 1024
const READ_CHUNK = 8 * 1024 * 1024

function toHex(buffer) {
  return Array.from(new Uint8Array(buffer))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('')
}

/**
 * 计算文件内容 SHA-256（十六进制小写）。
 *
 * 小文件直接用浏览器原生 Web Crypto 一次算完；大文件用 hash-wasm 增量计算，
 * 每次只读 8MB 分片，避免把 5GB 文件整块读进内存，并让出主线程保持界面可响应。
 *
 * @param {File|Blob} file
 * @param {(ratio: number) => void} [onProgress] 进度回调，0~1
 * @returns {Promise<string>}
 */
export async function fileSha256(file, onProgress) {
  if (!file || !file.size) {
    return ''
  }
  if (file.size <= NATIVE_LIMIT && globalThis.crypto?.subtle) {
    onProgress?.(0.2)
    const digest = await crypto.subtle.digest('SHA-256', await file.arrayBuffer())
    onProgress?.(1)
    return toHex(digest)
  }
  const hasher = await createSHA256()
  hasher.init()
  for (let offset = 0; offset < file.size; offset += READ_CHUNK) {
    const slice = file.slice(offset, Math.min(offset + READ_CHUNK, file.size))
    hasher.update(new Uint8Array(await slice.arrayBuffer()))
    onProgress?.(Math.min(1, (offset + READ_CHUNK) / file.size))
    // 给界面一点喘息时间，避免长时间占住主线程
    await new Promise((resolve) => setTimeout(resolve, 0))
  }
  const hex = hasher.digest('hex')
  onProgress?.(1)
  return hex
}