/**
 * 带 Authorization 头的 SSE 客户端。
 *
 * <p>浏览器原生 EventSource 只能带 Cookie，无法携带 JWT 访问令牌；
 * 管理员大屏的接口需要鉴权，所以改用 fetch + ReadableStream 手动解析 SSE。
 * 返回的函数用于关闭连接并取消重连。</p>
 */
export function openSse(url, { getToken, onEvent, onOpen, onError, retryMs = 3000 } = {}) {
  let closed = false
  let controller = null
  let retryTimer = null
  let attempt = 0

  async function connect() {
    if (closed) return
    controller = new AbortController()
    try {
      const token = getToken?.()
      const response = await fetch(url, {
        method: 'GET',
        headers: {
          Accept: 'text/event-stream',
          ...(token ? { Authorization: `Bearer ${token}` } : {})
        },
        credentials: 'same-origin',
        cache: 'no-store',
        signal: controller.signal
      })
      if (!response.ok || !response.body) {
        throw new Error(`SSE 连接失败（${response.status}）`)
      }

      attempt = 0
      onOpen?.()

      const reader = response.body.getReader()
      const decoder = new TextDecoder('utf-8')
      let buffer = ''
      let eventName = 'message'
      let dataLines = []

      const dispatch = () => {
        if (dataLines.length) {
          const raw = dataLines.join('\n')
          let data = raw
          try {
            data = JSON.parse(raw)
          } catch {
            // 非 JSON 数据按原文交给调用方
          }
          onEvent?.(eventName, data)
        }
        eventName = 'message'
        dataLines = []
      }

      const handleLine = (line) => {
        if (line === '') {
          dispatch()
          return
        }
        if (line.startsWith(':')) return
        const index = line.indexOf(':')
        const field = index === -1 ? line : line.slice(0, index)
        let value = index === -1 ? '' : line.slice(index + 1)
        if (value.startsWith(' ')) value = value.slice(1)
        if (field === 'event') eventName = value
        else if (field === 'data') dataLines.push(value)
      }

      while (!closed) {
        const { value, done } = await reader.read()
        if (done) break
        buffer += decoder.decode(value, { stream: true })
        let newline = buffer.indexOf('\n')
        while (newline >= 0) {
          let line = buffer.slice(0, newline)
          buffer = buffer.slice(newline + 1)
          if (line.endsWith('\r')) line = line.slice(0, -1)
          handleLine(line)
          newline = buffer.indexOf('\n')
        }
      }
      if (!closed) throw new Error('SSE 连接已结束')
    } catch (error) {
      if (!closed && error?.name !== 'AbortError') onError?.(error)
    } finally {
      controller = null
      if (!closed) {
        attempt += 1
        retryTimer = setTimeout(connect, Math.min(15000, retryMs * attempt))
      }
    }
  }

  connect()

  return () => {
    closed = true
    if (retryTimer) clearTimeout(retryTimer)
    controller?.abort()
  }
}
