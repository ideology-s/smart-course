import { createRouter, createWebHistory } from 'vue-router'
import commonRoutes, { fallbackRoute } from './common'
import studentRoutes from './student'
import teacherRoutes from './teacher'

const router = createRouter({
  history: createWebHistory(),
  routes: [...commonRoutes, ...studentRoutes, ...teacherRoutes, fallbackRoute],
})

type StoredUser = {
  userType?: 'STUDENT' | 'TEACHER'
}

const publicPaths = new Set(['/login', '/register', '/forgot-password'])

function readStoredUser(): StoredUser | null {
  try {
    return JSON.parse((localStorage.getItem('user') || sessionStorage.getItem('user')) || 'null')
  } catch {
    return null
  }
}

function userHomePath(user: StoredUser | null) {
  return user?.userType === 'TEACHER' ? '/teacher' : '/student/home'
}

router.beforeEach((to) => {
  const token = localStorage.getItem('token') || sessionStorage.getItem('token')
  const user = readStoredUser()

  if (publicPaths.has(to.path)) {
    return token && user ? userHomePath(user) : true
  }

  if (!token || !user) {
    return '/login'
  }

  if (to.path.startsWith('/teacher') && user.userType !== 'TEACHER') {
    return '/student/home'
  }

  if (to.path.startsWith('/student') && user.userType !== 'STUDENT') {
    return '/teacher'
  }

  return true
})

export default router
