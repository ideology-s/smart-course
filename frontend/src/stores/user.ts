import { reactive, readonly } from 'vue'
import { login as loginApi, register as registerApi, getMe } from '../api/auth'
import type { LoginParams, RegisterParams, UserInfo } from '../api/auth'

interface UserState {
  token: string
  user: UserInfo | null
  loading: boolean
}

const readAuthStorage = () => {
  const storage = localStorage.getItem('token') ? localStorage : sessionStorage
  return {
    token: storage.getItem('token') || '',
    user: JSON.parse(storage.getItem('user') || 'null') as UserInfo | null,
  }
}

const initialAuth = readAuthStorage()

const state = reactive<UserState>({
  token: initialAuth.token,
  user: initialAuth.user,
  loading: false,
})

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

function clearStorage(storage: Storage) {
  storage.removeItem('token')
  storage.removeItem('user')
}

function clearAuth() {
  state.token = ''
  state.user = null
  clearStorage(localStorage)
  clearStorage(sessionStorage)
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
  if (!state.token) return null
  try {
    const res = await getMe()
    setUser(res.data, Boolean(localStorage.getItem('token')))
    return res.data
  } catch {
    clearAuth()
    return null
  }
}

function logout() {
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
