import { http } from './http'
import type {
  FinanceApplication,
  FinanceExceptionTask,
  FinanceInboundEvent,
  FinanceIntegrationStatus,
  FinancePollResult,
} from '../types/finance'

export const financeApi = {
  status: () => http.get<FinanceIntegrationStatus>('/ivs/finance/status').then((r) => r.data),
  applications: () => http.get<FinanceApplication[]>('/ivs/finance/applications').then((r) => r.data),
  application: (id: string) => http.get<FinanceApplication>(`/ivs/finance/applications/${id}`).then((r) => r.data),
  submitApplication: (body: Record<string, unknown>) =>
    http.post<FinanceApplication>('/ivs/finance/applications', body).then((r) => r.data),
  refreshApplication: (id: string) =>
    http.post<FinanceApplication>(`/ivs/finance/applications/${id}/refresh`).then((r) => r.data),
  updateApplication: (id: string, body: Record<string, unknown>) =>
    http.put<FinanceApplication>(`/ivs/finance/applications/${id}`, body).then((r) => r.data),
  cancelApplication: (id: string, body: Record<string, unknown>) =>
    http.post<FinanceApplication>(`/ivs/finance/applications/${id}/cancel`, body).then((r) => r.data),
  events: () => http.get<FinanceInboundEvent[]>('/ivs/finance/events').then((r) => r.data),
  exceptions: (status?: string) =>
    http.get<FinanceExceptionTask[]>('/ivs/finance/exceptions', { params: status ? { status } : undefined }).then((r) => r.data),
  resolveException: (id: string, body: { action: string; remark?: string }) =>
    http.post<FinanceExceptionTask>(`/ivs/finance/exceptions/${id}/resolve`, body).then((r) => r.data),
  poll: () => http.post<FinancePollResult>('/ivs/finance/poll').then((r) => r.data),
  reconcile: () => http.post<FinancePollResult>('/ivs/finance/reconcile').then((r) => r.data),
}
