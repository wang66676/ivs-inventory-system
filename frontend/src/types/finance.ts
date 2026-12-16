export interface FinanceApplication {
  id: string
  salesOrderId: string
  salesOrderNo: string
  orderStatus?: string
  salesOrderLineId: string
  serialId: string
  vin: string
  customerId: string
  financeOrderNo: string
  storeCode: string
  financeCompanyCode: string
  financeCompanyName?: string
  financeProductCode: string
  financeProductName?: string
  salePrice: number
  downPayment: number
  requestedAmount: number
  approvedAmount?: number
  loanAmount?: number
  termMonths: number
  loanType: string
  nominalRate: number
  customerRebateAmount: number
  repaymentMode: string
  feesJson?: string
  gpsDeviceNo?: string
  insurancePolicyNo?: string
  remark?: string
  applicationNo?: string
  schemeNo?: string
  applicationStatus: string
  approvalStatus?: string
  rejectionReason?: string
  contractNo?: string
  contractStatus?: string
  contractEffectiveAt?: string
  disbursementStatus?: string
  disbursedAmount?: number
  disbursedAt?: string
  bankSerialNo?: string
  disbursementReceiptId?: string
  cancellationStatus?: string
  cancelReason?: string
  cancelledAt?: string
  lastEventId?: string
  lastEventOccurredAt?: string
  lastExternalVersion?: number
  syncError?: string
  createdAt: string
  updatedAt: string
}

export interface FinanceInboundEvent {
  id: string
  eventId: string
  eventType: string
  eventVersion?: number
  occurredAt?: string
  sourceSystem?: string
  storeCode?: string
  orderNo?: string
  applicationNo?: string
  schemeNo?: string
  contractNo?: string
  vin?: string
  eventStatus?: string
  channel: string
  processingStatus: string
  errorMessage?: string
  receivedAt: string
  processedAt?: string
}

export interface FinanceExceptionTask {
  id: string
  applicationId?: string
  applicationNo?: string
  orderNo?: string
  vin?: string
  eventId?: string
  eventType?: string
  reason: string
  payloadJson?: string
  status: 'OPEN' | 'RESOLVED' | 'REJECTED' | string
  resolutionAction?: string
  resolutionRemark?: string
  resolvedBy?: string
  createdAt: string
  resolvedAt?: string
}

export interface FinanceIntegrationStatus {
  configured: boolean
  enabled: boolean
  pollEnabled: boolean
  webhookEnabled: boolean
  baseUrl?: string
  storeCode?: string
  webhookPath: string
  lastCursor?: string
  cursorUpdatedAt?: string
  openExceptionCount: number
  pendingDisbursementCount: number
  scheduleFailureCount: number
}

export interface FinancePollResult {
  fetched: number
  processed: number
  duplicates: number
  failed: number
  cursor?: string
  hasMore: boolean
  error?: string
}

export const FINANCE_STATUS_LABELS: Record<string, string> = {
  not_submitted: '未提交',
  sync_failed: '同步失败',
  submitting: '提交中',
  draft: '草稿',
  submitted: '已提交',
  approved: '已批准',
  rejected: '已拒绝',
  contract_pending: '待签合同',
  contract_signed: '合同已签',
  contract_effective: '合同已生效',
  ready_for_disbursement: '待放款',
  disbursed: '已放款',
  reversed: '已冲正',
  cancelled: '已撤销',
  voided: '已作废',
}
