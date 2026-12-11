import axios from 'axios'
import { ElMessage } from 'element-plus'

const request = axios.create({ baseURL: '/api', timeout: 60000 })

request.interceptors.response.use(
  (response) => {
    const body = response.data
    if (body && body.code !== 0) {
      ElMessage.error(body.message || '请求失败')
      return Promise.reject(new Error(body.message))
    }
    return response.data
  },
  (error) => {
    const message =
      error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT'
        ? '请求超时，请稍后重试'
        : !error.response
          ? '网络连接失败，请确认后端服务已启动'
          : error.response.data?.message || `请求失败（${error.response.status}）`
    ElMessage.error(message)
    error.userMessage = message
    return Promise.reject(error)
  }
)

export default request