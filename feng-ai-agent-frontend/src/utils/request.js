import axios from 'axios'
import { getApiBaseUrl } from './api'

const request = axios.create({
  baseURL: getApiBaseUrl() + '/api',
  timeout: 60000,
})

export default request
