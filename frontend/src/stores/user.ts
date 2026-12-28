import { readonly } from 'vue'
import { authState as state, clearAuth, storedToken } from './authStorage'
import { login as loginApi, register as registerApi, getMe } from '../api/auth'
import type { LoginParams, RegisterParams, UserInfo } from '../api/auth'

function authStorage(remember = true) {
  return remember ? localStorage : sessionStorage
}

function setToken(token: string, remember = true) {
  state.token = token
  authStorage(remember).setItem('token', token)
}

function setUser(user: UserInfo, remember = true) {
  state.user = user
  authStorage(remember).setItem('user', JSON.stringify(user))
}

async function login(params: LoginParams, remember = true) {
  state.loading = true
  try {
    const res = await loginApi(params)
    clearAuth()
    setToken(res.data.token, remember)
    setUser(res.data.user, remember)
    return res.data.user
  } finally {
    state.loading = false
  }
}

async function register(params: RegisterParams) {
  state.loading = true
  try {
    const res = await registerApi(params)
    return res.data
  } finally {
    state.loading = false
  }
}

async function fetchUser() {
  const token = state.token
  if (!token) return null
  try {
    const res = await getMe()
    if (token !== storedToken()) return null
    setUser(res.data, Boolean(localStorage.getItem('token')))
    return res.data
  } catch {
    if (token === storedToken()) clearAuth()
    return null
  }
}

function logout() {
  if (state.token && typeof window.fetch === 'function') {
    void window.fetch((import.meta.env.VITE_API_BASE_URL || '') + '/api/auth/logout', {
      method:'POST', headers: {Authorization:'Bearer ' + state.token}, keepalive:true,
    }).catch(() => undefined)
  }
  clearAuth()
  window.location.href = '/login'
}

export function useUserStore() {
  return {
    state: readonly(state),
    login,
    register,
    fetchUser,
    logout,
    clearAuth,
  }
}
