import request from './request'

export interface KpiCard {
  label: string
  value: string
  unit: string
  icon?: string
}

export interface RecentTask {
  title: string
  status: string
  deadline: string
  submitted: number
  rate: number
  total?: number
}

export interface DashboardOverview {
  kpiCards: KpiCard[]
  recentTasks: RecentTask[]
  todoCount: number
  warningCount: number
}

export function getDashboardOverview() {
  return request.get<any, { code: number; data: DashboardOverview }>('/api/teacher/dashboard/overview')
}
