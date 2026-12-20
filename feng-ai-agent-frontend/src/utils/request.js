import axios from 'axios'
import { getApiBaseUrl } from './api'

const request = axios.create({
  baseURL: getApiBaseUrl() + '/api',
  timeout: 60000,
  // Session Cookie 认证：开发环境前后端跨端口，必须显式带 Cookie
  withCredentials: true,
})

// 401 统一跳登录（带回跳地址）；登录/注册接口的 401 是"密码错误"，由页面自己展示；
// /auth/me 的 401 是"游客"的正常结果，由 loadMe() 按未登录处理，不能触发整页跳转
request.interceptors.response.use(
  (res) => res,
  (error) => {
    const status = error?.response?.status
    const url = error?.config?.url || ''
    const isAuthApi = url.includes('/auth/login') || url.includes('/auth/register') || url.includes('/auth/me')
    if (status === 401 && !isAuthApi && !window.location.pathname.startsWith('/login')) {
      const redirect = encodeURIComponent(window.location.pathname + window.location.search)
      window.location.href = `/login?redirect=${redirect}`
    }
    return Promise.reject(error)
  },
)

export default request
