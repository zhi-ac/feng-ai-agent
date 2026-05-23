/**
 * 获取 API 基础地址
 * 开发环境: http://localhost:8123
 * 生产环境: 空（使用相对路径 /api）
 */
export function getApiBaseUrl() {
  return import.meta.env.VITE_API_BASE_URL || ''
}
