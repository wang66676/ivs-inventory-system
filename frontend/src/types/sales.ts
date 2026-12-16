export type SalesOrderStatus = 'DRAFT' | 'CONFIRMED' | 'PARTIALLY_DELIVERED' | 'DELIVERED' | 'CLOSED' | 'CANCELLED'
export type PaymentMode = 'CASH' | 'INSTALLMENT' | 'FINANCE'
export type ReceivableStatus = 'OPEN' | 'PARTIALLY_SETTLED' | 'SETTLED' | 'OVERDUE'
export type PaymentMethod = 'BANK_TRANSFER' | 'CASH' | 'ACCEPTANCE_BILL' | 'DEPOSIT_OFFSET' | 'FINANCE_DISBURSEMENT' | 'OTHER'
export type InvoiceStatus = 'DRAFT' | 'ISSUED' | 'VOID' | 'RED_FLUSHED'
export type InvoiceType = 'BLUE' | 'RED'

export interface SalesOrderLine {
  id: string
  lineNo: number
  productId: string
  productNo: string
  productName: string
  categoryCode: string
  categoryName?: string
  trackingMode: 'QUANTITY' | 'SERIAL'
  quantity: number
  deliveredQuantity: number
  remainingQuantity: number
  unitPrice: number
  minPrice?: number
  taxRate?: number
  amount: number
  batteryBoxManufacturer?: string
  batteryBoxModel?: string
  batteryBoxUnitPrice?: number
  batteryPackManufacturer?: string
  batteryEnergyKwh?: number
  batteryPackUnitPrice?: number
  belowMinPrice: boolean
  serialIds: string[]
  remainingSerialIds: string[]
  remark?: string
}

export interface SalesOrder {
  id: string
  orderNo: string
  externalOrderNo?: string
  customerId: string
  customerName: string
  customerType: string
  warehouseId?: string
  warehouseName?: string
  status: SalesOrderStatus
  businessScope?: 'VEHICLE' | 'BATTERY'
  paymentMode?: PaymentMode
  downPayment?: number
  installmentCount?: number
  firstDueDate?: string
  totalAmount: number
  priceApprovalRequired: boolean
  priceApproved: boolean
  lockedAt?: string
  remark?: string
  createdAt: string
  ownerId?: string
  lines: SalesOrderLine[]
}

export interface SalesDeliveryLine {
  id: string
  productId: string
  productNo: string
  productName: string
  quantity: number
  unitPrice: number
  costAmount: number
  serialIds: string[]
}

export interface SalesDelivery {
  id: string
  deliveryNo: string
  orderId: string
  orderNo: string
  customerId: string
  customerName: string
  warehouseId: string
  warehouseName: string
  status: string
  businessScope?: 'VEHICLE' | 'BATTERY'
  deliveredAt: string
  amount: number
  costAmount: number
  grossProfit: number
  remark?: string
  lines: SalesDeliveryLine[]
}

export interface Receivable {
  id: string
  receivableNo: string
  customerId: string
  customerName: string
  orderId?: string
  orderNo?: string
  deliveryId?: string
  amount: number
  receivedAmount: number
  outstanding: number
  status: ReceivableStatus
  dueDate?: string
  createdAt: string
}

export interface ReceiptAllocation {
  receivableId: string
  receivableNo: string
  orderNo?: string
  amount: number
}

export interface Receipt {
  id: string
  receiptNo: string
  customerId: string
  customerName: string
  amount: number
  method: PaymentMethod
  receivedAt: string
  remark?: string
  allocations: ReceiptAllocation[]
}

export interface AgingBucket {
  label: string
  count: number
  amount: number
}

export interface InstallmentSchedule {
  id: string
  periodNo: number
  receivableId: string
  receivableNo: string
  dueDate: string
  amount: number
  receivedAmount: number
  outstanding: number
  status: ReceivableStatus
  overdueDays: number
}

export interface InstallmentPlan {
  id: string
  planNo: string
  orderId: string
  orderNo?: string
  customerId: string
  customerName: string
  totalAmount: number
  downPayment: number
  financedAmount: number
  installmentCount: number
  firstDueDate: string
  status: 'ACTIVE' | 'SETTLED' | 'CANCELLED'
  receivedAmount: number
  outstanding: number
  overdueAmount: number
  nextDueDate?: string
  createdAt: string
  schedules: InstallmentSchedule[]
}

export interface Invoice {
  id: string
  invoiceNo: string
  direction: 'OUT' | 'IN'
  type: InvoiceType
  orderId?: string
  orderNo?: string
  deliveryId?: string
  serialNos: string[]
  customerId: string
  customerName: string
  amount: number
  taxRate?: number
  taxAmount?: number
  status: InvoiceStatus
  originalInvoiceId?: string
  externalInvoiceNo?: string
  invoiceType?: string
  pdfFileName?: string
  issuedAt?: string
  createdAt: string
  remark?: string
}

export const SALES_STATUS_LABELS: Record<SalesOrderStatus, string> = {
  DRAFT: '草稿',
  CONFIRMED: '已确认',
  PARTIALLY_DELIVERED: '部分出库',
  DELIVERED: '已出库',
  CLOSED: '已关闭（款货两清）',
  CANCELLED: '已取消',
}

export const SALES_STATUS_COLORS: Record<SalesOrderStatus, string> = {
  DRAFT: 'default',
  CONFIRMED: 'blue',
  PARTIALLY_DELIVERED: 'orange',
  DELIVERED: 'green',
  CLOSED: 'purple',
  CANCELLED: 'red',
}

export const RECEIVABLE_STATUS_LABELS: Record<ReceivableStatus, string> = {
  OPEN: '未收',
  PARTIALLY_SETTLED: '部分核销',
  SETTLED: '已结清',
  OVERDUE: '逾期',
}

export const RECEIVABLE_STATUS_COLORS: Record<ReceivableStatus, string> = {
  OPEN: 'orange',
  PARTIALLY_SETTLED: 'blue',
  SETTLED: 'green',
  OVERDUE: 'red',
}

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
  BANK_TRANSFER: '银行转账',
  CASH: '现金',
  ACCEPTANCE_BILL: '承兑汇票',
  DEPOSIT_OFFSET: '租赁押金抵扣',
  FINANCE_DISBURSEMENT: '金融公司放款',
  OTHER: '其他',
}

export const INVOICE_STATUS_LABELS: Record<InvoiceStatus, string> = {
  DRAFT: '草稿',
  ISSUED: '已开具',
  VOID: '已作废',
  RED_FLUSHED: '已红冲',
}

export const INVOICE_STATUS_COLORS: Record<InvoiceStatus, string> = {
  DRAFT: 'default',
  ISSUED: 'green',
  VOID: 'red',
  RED_FLUSHED: 'orange',
}

export const INVOICE_TYPE_LABELS: Record<InvoiceType, string> = {
  BLUE: '蓝票',
  RED: '红字发票',
}
export interface SalesInvoicePdfExtraction {
  storageKey: string
  fileName: string
  rawText?: string
  invoiceNo?: string
  invoiceType?: string
  type?: 'BLUE' | 'RED'
  amount?: number
  taxAmount?: number
  taxRate?: number
  issuedAt?: string
  sellerName?: string
  sellerTaxNo?: string
  buyerName?: string
  buyerTaxNo?: string
  vinCandidates: string[]
  orderNoCandidates: string[]
  orderId?: string
  orderNo?: string
  customerId?: string
  customerName?: string
  confidence: number
  textExtracted: boolean
  warning: string
}
