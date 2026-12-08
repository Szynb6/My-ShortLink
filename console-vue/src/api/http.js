import axios from 'axios'
import { clearAuth, getAuth } from '@/utils/auth'

const http = axios.create({
  baseURL: '',
  timeout: 15000
})

http.interceptors.request.use((config) => {
  const { username, token } = getAuth()
  if (username && token) {
    config.headers.username = username
    config.headers.token = token
  }
  return config
})

function handleTokenInvalid() {
  clearAuth()
  if (window.location.pathname !== '/login') {
    window.location.assign('/login')
  }
}

http.interceptors.response.use(
  (response) => {
    if (response.config.responseType === 'blob') {
      return response
    }
    const payload = response.data
    if (payload && typeof payload === 'object' && 'code' in payload) {
      if (payload.code === '0') {
        return payload.data
      }
      const message = payload.message || `请求失败（错误码：${payload.code}）`
      if (message === 'Token validation error') {
        handleTokenInvalid()
      }
      const err = new Error(message)
      err.code = payload.code
      return Promise.reject(err)
    }
    return payload
  },
  (error) => {
    if (error.response?.status === 401) {
      handleTokenInvalid()
    }
    const message =
      error.response?.data?.message || error.message || '网络请求失败，请检查网关或后端服务是否启动'
    return Promise.reject(new Error(message))
  }
)

export default http
