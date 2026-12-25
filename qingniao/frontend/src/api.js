import axios from 'axios'
import { store, clearSession } from './store'
import router from './router'

const api = axios.create({ baseURL: '', timeout: 30000 })

api.interceptors.request.use(cfg => {
  if (store.token) cfg.headers.Authorization = 'Bearer ' + store.token
  return cfg
})

api.interceptors.response.use(
  res => res.data,
  async err => {
    const isLoginCall = (err.config?.url || '').includes('/api/auth/login')
    if (err.response?.status === 401 && !isLoginCall) {
      clearSession()
      if (router.currentRoute.value.path !== '/login') {
        router.push('/login').catch(() => {})
      }
    }
    let msg = ''
    const data = err.response?.data
    if (data instanceof Blob) {
      try {
        const parsed = JSON.parse(await data.text())
        msg = parsed.error || parsed.message || ''
      } catch { /* 非 JSON 响应 */ }
    } else if (data && typeof data === 'object') {
      msg = data.error || data.message || ''
    }
    if (!msg) {
      if (err.code === 'ECONNABORTED') msg = '请求超时，请检查网络后重试'
      else if (!err.response) msg = '网络连接异常，请确认后端服务已启动'
      else msg = '服务繁忙，请稍后重试'
    }
    return Promise.reject(new Error(msg))
  }
)

export default api
