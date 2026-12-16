<template>
  <div>
    <a-card :bordered="false">
      <a-alert type="info" show-icon style="margin-bottom:12px"
               message="金融分期由金融公司直接向经销商放款：订单出库后生成销售应收，金融放款确认事件按订单核销应收；放款冲正不自动释放已交车 VIN，必须人工核查处理。" />
      <a-space wrap style="margin-bottom:12px">
        <a-button v-if="canManage" type="primary" @click="openCreate">登记融资申请</a-button>
        <a-button :loading="loading" @click="reload">刷新</a-button>
        <a-button v-if="canManage" :loading="polling" @click="pollNow">立即拉取事件</a-button>
        <a-button v-if="canManage" :loading="reconciling" @click="reconcileNow">校准融资申请</a-button>
        <span class="hint">Webhook 回调：<code>{{ status?.webhookPath || '/callbacks/finance/events' }}</code></span>
      </a-space>

      <a-row :gutter="12" style="margin-bottom:12px">
        <a-col :xs="12" :md="6">
          <a-card size="small"><a-statistic title="金融接口" :value="status?.configured ? '已配置' : '未配置'" /></a-card>
        </a-col>
        <a-col :xs="12" :md="6">
          <a-card size="small"><a-statistic title="事件游标" :value="status?.lastCursor || '尚未拉取'" /></a-card>
        </a-col>
        <a-col :xs="12" :md="6">
          <a-card size="small"><a-statistic title="待处理异常" :value="status?.openExceptionCount ?? 0" /></a-card>
        </a-col>
        <a-col :xs="12" :md="6">
          <a-card size="small"><a-statistic title="待核销放款" :value="status?.pendingDisbursementCount ?? 0" /></a-card>
        </a-col>
      </a-row>

      <a-tabs v-model:activeKey="activeTab">
        <a-tab-pane key="applications" tab="融资申请">
          <a-table v-resizable-columns :data-source="applications" :columns="applicationColumns" row-key="id"
                   size="middle" :pagination="tablePagination" :scroll="{ x: 1850 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'finance'">
                <div>{{ record.financeCompanyName || record.financeCompanyCode }}</div>
                <div class="hint">{{ record.financeProductName || record.financeProductCode }}</div>
              </template>
              <template v-else-if="column.key === 'loan'">
                <div>申请：{{ money(record.requestedAmount) }}</div>
                <div class="hint">批准：{{ money(record.approvedAmount) }}</div>
              </template>
              <template v-else-if="column.key === 'applicationStatus'">
                <a-tag :color="statusColor(record.applicationStatus)">{{ statusText(record.applicationStatus) }}</a-tag>
                <div v-if="record.syncError" class="hint" style="color:#cf1322">{{ record.syncError }}</div>
              </template>
              <template v-else-if="column.key === 'contract'">
                <div>{{ statusText(record.contractStatus) }}</div>
                <div class="hint">{{ record.contractNo || '-' }}</div>
              </template>
              <template v-else-if="column.key === 'disbursement'">
                <a-tag :color="disbursementColor(record.disbursementStatus)">{{ statusText(record.disbursementStatus) }}</a-tag>
                <div class="hint">{{ money(record.disbursedAmount) }}</div>
              </template>
              <template v-else-if="column.key === 'actions'">
                <a-space wrap>
                  <a v-if="canManage && record.applicationNo" @click="refresh(record)">刷新</a>
                  <a v-if="canManage && canCancel(record)" danger @click="openCancel(record)">撤销</a>
                  <span v-if="!record.applicationNo && record.syncError">可重新登记提交</span>
                </a-space>
              </template>
            </template>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="exceptions" tab="异常处置">
          <a-table v-resizable-columns :data-source="exceptions" :columns="exceptionColumns" row-key="id"
                   size="middle" :pagination="tablePagination" :scroll="{ x: 1450 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'status'">
                <a-tag :color="record.status === 'OPEN' ? 'red' : record.status === 'RESOLVED' ? 'green' : 'default'">
                  {{ exceptionStatusText(record.status) }}
                </a-tag>
              </template>
              <template v-else-if="column.key === 'createdAt'">{{ dateTime(record.createdAt) }}</template>
              <template v-else-if="column.key === 'actions'">
                <a-space v-if="record.status === 'OPEN' && canManage" wrap>
                  <a @click="openResolve(record, 'ACKNOWLEDGE')">确认已核查</a>
                  <a @click="openResolve(record, 'REJECT')">无需冲回</a>
                  <a danger @click="openResolve(record, 'REVERSE_RECEIPT')">冲回金融收款</a>
                </a-space>
                <div v-else class="hint">{{ record.resolutionAction || '-' }} {{ record.resolutionRemark || '' }}</div>
              </template>
            </template>
          </a-table>
        </a-tab-pane>

        <a-tab-pane key="events" tab="入站事件">
          <a-table v-resizable-columns :data-source="events" :columns="eventColumns" row-key="id"
                   size="middle" :pagination="tablePagination" :scroll="{ x: 1600 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'processingStatus'">
                <a-tag :color="record.processingStatus === 'PROCESSED' ? 'green' : record.processingStatus === 'FAILED' ? 'red' : 'blue'">
                  {{ record.processingStatus }}
                </a-tag>
              </template>
              <template v-else-if="column.key === 'occurredAt'">{{ dateTime(record.occurredAt) }}</template>
              <template v-else-if="column.key === 'receivedAt'">{{ dateTime(record.receivedAt) }}</template>
              <template v-else-if="column.key === 'eventType'">
                <div>{{ record.eventType }}</div>
                <div v-if="record.errorMessage" class="hint" style="color:#cf1322">{{ record.errorMessage }}</div>
              </template>
            </template>
          </a-table>
        </a-tab-pane>
      </a-tabs>
    </a-card>

    <a-modal v-model:open="formOpen" title="登记融资申请" :confirm-loading="saving" ok-text="提交金融系统"
             cancel-text="取消" width="980px" @ok="submitApplication">
      <a-form layout="vertical">
        <a-row :gutter="12">
          <a-col :span="12">
            <a-form-item label="金融分期销售订单" required>
              <a-select v-model:value="form.salesOrderId" :options="financeOrderOptions" show-search
                        option-filter-prop="label" placeholder="选择结算方式为金融分期的销售订单"
                        @change="onOrderChange" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="VIN / SN" required>
              <a-select v-model:value="form.serialId" :options="serialOptions" show-search
                        option-filter-prop="label" placeholder="选择本订单项下的 VIN/SN"
                        @change="onSerialChange" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item label="车辆成交价"><a-input :value="money(selectedSalePrice)" readonly /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="首付金额" required><MoneyInput v-model:value="form.downPayment" :min="0" :precision="2" style="width:100%" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="贷款金额" required><MoneyInput v-model:value="form.loanAmount" :min="0.01" :precision="2" style="width:100%" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="6"><a-form-item label="金融公司编码" required><a-input v-model:value="form.financeCompanyCode" placeholder="例如 FC001" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item label="金融公司名称"><a-input v-model:value="form.financeCompanyName" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item label="金融产品编码" required><a-input v-model:value="form.financeProductCode" placeholder="例如 FP001" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item label="金融产品名称"><a-input v-model:value="form.financeProductName" /></a-form-item></a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="6">
            <a-form-item label="贷款期限（月）" required>
              <a-input-number v-model:value="form.termMonths" :min="1" :max="48" :precision="0" style="width:100%" />
            </a-form-item>
          </a-col>
          <a-col :span="6">
            <a-form-item label="贷款类型">
              <a-select v-model:value="form.loanType" :options="loanTypeOptions" />
            </a-form-item>
          </a-col>
          <a-col :span="6"><a-form-item label="客户年化利率（%）"><a-input-number v-model:value="form.nominalRate" :min="0" :precision="4" style="width:100%" /></a-form-item></a-col>
          <a-col :span="6">
            <a-form-item label="还款方式">
              <a-select v-model:value="form.repaymentMode" :options="repaymentOptions" />
            </a-form-item>
          </a-col>
        </a-row>
        <a-row :gutter="12">
          <a-col :span="6"><a-form-item label="客户返利金额"><MoneyInput v-model:value="form.customerRebateAmount" :min="0" :precision="2" style="width:100%" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item label="GPS 设备号"><a-input v-model:value="form.gpsDeviceNo" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item label="保险单号"><a-input v-model:value="form.insurancePolicyNo" /></a-form-item></a-col>
          <a-col :span="6"><a-form-item label="门店编码"><a-input :value="status?.storeCode || ''" readonly /></a-form-item></a-col>
        </a-row>
        <a-form-item label="备注"><a-textarea v-model:value="form.remark" :rows="2" /></a-form-item>
        <a-alert v-if="form.loanAmount && selectedSalePrice && Number(form.loanAmount) > Math.max(selectedSalePrice - Number(form.downPayment || 0), 0)"
                 type="warning" show-icon :message="`贷款金额不能超过成交价减首付：${money(Math.max(selectedSalePrice - Number(form.downPayment || 0), 0))}`" />
      </a-form>
    </a-modal>

    <a-modal v-model:open="cancelOpen" title="撤销融资申请" :confirm-loading="saving" ok-text="确认撤销"
             cancel-text="取消" @ok="submitCancel">
      <a-form layout="vertical">
        <a-form-item label="申请编号"><a-input :value="cancelTarget?.applicationNo" readonly /></a-form-item>
        <a-form-item label="撤销原因" required><a-textarea v-model:value="cancelReason" :rows="3" /></a-form-item>
        <a-alert type="warning" show-icon message="已签约、已放款或已出库的融资申请不能自动释放车辆，需走放款冲正或人工处理流程。" />
      </a-form>
    </a-modal>

    <a-modal v-model:open="exceptionOpen" title="金融异常人工处置" :confirm-loading="saving" ok-text="确认处置"
             cancel-text="取消" @ok="submitResolve">
      <a-form layout="vertical">
        <a-form-item label="关联订单 / VIN">
          <a-input :value="`${resolveTarget?.orderNo || '-'} / ${resolveTarget?.vin || '-'}`" readonly />
        </a-form-item>
        <a-form-item label="异常原因"><a-textarea :value="resolveTarget?.reason" readonly :rows="3" /></a-form-item>
        <a-form-item label="处置动作" required>
          <a-select v-model:value="resolveAction" :options="exceptionActionOptions" />
        </a-form-item>
        <a-form-item label="处置说明" :required="resolveAction === 'REVERSE_RECEIPT'">
          <a-textarea v-model:value="resolveRemark" :rows="3" placeholder="请填写人工核查结论" />
        </a-form-item>
        <a-alert v-if="resolveAction === 'REVERSE_RECEIPT'" type="warning" show-icon
                 message="冲回金融收款会恢复该销售订单应收余额，但不会自动释放已交付车辆或撤销出库。" />
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { message } from 'ant-design-vue'
import dayjs from 'dayjs'
import MoneyInput from '../../components/MoneyInput.vue'
import { financeApi } from '../../api/finance'
import { salesApi } from '../../api/sales'
import { serialApi } from '../../api/masterdata'
import { useAuthStore } from '../../stores/auth'
import { FINANCE_STATUS_LABELS } from '../../types/finance'
import type {
  FinanceApplication,
  FinanceExceptionTask,
  FinanceInboundEvent,
  FinanceIntegrationStatus,
  FinancePollResult,
} from '../../types/finance'
import type { ProductSerial } from '../../types/masterdata'
import type { SalesOrder } from '../../types/sales'

const auth = useAuthStore()
const canManage = computed(() => auth.can('IVS_WRITE') || auth.can('IVS_FINANCE_READ'))
const activeTab = ref('applications')
const status = ref<FinanceIntegrationStatus>()
const applications = ref<FinanceApplication[]>([])
const exceptions = ref<FinanceExceptionTask[]>([])
const events = ref<FinanceInboundEvent[]>([])
const orders = ref<SalesOrder[]>([])
const serials = ref<ProductSerial[]>([])
const loading = ref(false)
const polling = ref(false)
const reconciling = ref(false)
const saving = ref(false)

const tablePagination = { pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'] }
const loanTypeOptions = [
  { value: 'personal', label: '个人贷款' },
  { value: 'corporate', label: '企业贷款' },
]
const repaymentOptions = [
  { value: 'direct', label: '客户直接还款' },
  { value: 'dealer_collect', label: '经销商代收' },
]
const exceptionActionOptions = [
  { value: 'ACKNOWLEDGE', label: '确认已核查（不修改财务）' },
  { value: 'REJECT', label: '无需冲回（保留现有收款）' },
  { value: 'REVERSE_RECEIPT', label: '冲回金融放款收款与应收' },
]

const applicationColumns = [
  { title: '订单编号', key: 'salesOrderNo', dataIndex: 'salesOrderNo', width: 150 },
  { title: 'VIN / SN', key: 'vin', dataIndex: 'vin', width: 180 },
  { title: '金融公司 / 产品', key: 'finance', width: 220 },
  { title: '成交价', key: 'salePrice', dataIndex: 'salePrice', width: 120, align: 'right' },
  { title: '首付', key: 'downPayment', dataIndex: 'downPayment', width: 110, align: 'right' },
  { title: '贷款金额', key: 'loan', width: 160, align: 'right' },
  { title: '融资申请编号', key: 'applicationNo', dataIndex: 'applicationNo', width: 170 },
  { title: '申请状态', key: 'applicationStatus', width: 140 },
  { title: '合同', key: 'contract', width: 150 },
  { title: '放款', key: 'disbursement', width: 150 },
  { title: '操作', key: 'actions', width: 130, fixed: 'right' },
]
const exceptionColumns = [
  { title: '订单编号', key: 'orderNo', dataIndex: 'orderNo', width: 150 },
  { title: 'VIN / SN', key: 'vin', dataIndex: 'vin', width: 180 },
  { title: '融资申请编号', key: 'applicationNo', dataIndex: 'applicationNo', width: 170 },
  { title: '事件类型', key: 'eventType', dataIndex: 'eventType', width: 210 },
  { title: '异常原因', key: 'reason', dataIndex: 'reason', width: 340 },
  { title: '处置状态', key: 'status', width: 100 },
  { title: '创建时间', key: 'createdAt', width: 150 },
  { title: '操作', key: 'actions', width: 250, fixed: 'right' },
]
const eventColumns = [
  { title: '事件编号', key: 'eventId', dataIndex: 'eventId', width: 180 },
  { title: '事件类型', key: 'eventType', width: 240 },
  { title: '版本', key: 'eventVersion', dataIndex: 'eventVersion', width: 70, align: 'right' },
  { title: '发生时间', key: 'occurredAt', width: 160 },
  { title: '订单编号', key: 'orderNo', dataIndex: 'orderNo', width: 150 },
  { title: '申请编号', key: 'applicationNo', dataIndex: 'applicationNo', width: 170 },
  { title: 'VIN / SN', key: 'vin', dataIndex: 'vin', width: 180 },
  { title: '通道', key: 'channel', dataIndex: 'channel', width: 90 },
  { title: '处理状态', key: 'processingStatus', width: 110 },
  { title: '接收时间', key: 'receivedAt', width: 160 },
]

const formOpen = ref(false)
const cancelOpen = ref(false)
const exceptionOpen = ref(false)
const cancelTarget = ref<FinanceApplication>()
const cancelReason = ref('')
const resolveTarget = ref<FinanceExceptionTask>()
const resolveAction = ref('ACKNOWLEDGE')
const resolveRemark = ref('')

const form = reactive<Record<string, any>>({
  salesOrderId: undefined,
  serialId: undefined,
  downPayment: 0,
  loanAmount: undefined,
  financeCompanyCode: '',
  financeCompanyName: '',
  financeProductCode: '',
  financeProductName: '',
  termMonths: 24,
  loanType: 'corporate',
  nominalRate: 6.5,
  customerRebateAmount: 0,
  repaymentMode: 'direct',
  gpsDeviceNo: '',
  insurancePolicyNo: '',
  remark: '',
})

const financeOrders = computed(() => orders.value.filter((order) =>
  order.paymentMode === 'FINANCE'
  && ['CONFIRMED', 'PARTIALLY_DELIVERED', 'DELIVERED'].includes(order.status)))
const financeOrderOptions = computed(() => financeOrders.value.map((order) => ({
  value: order.id,
  label: `${order.externalOrderNo || order.orderNo} · ${order.customerName} · ${money(order.totalAmount)}`,
})))
const selectedOrder = computed(() => orders.value.find((order) => order.id === form.salesOrderId))
const serialOptions = computed(() => {
  if (!selectedOrder.value) return []
  const ids = new Set(selectedOrder.value.lines.flatMap((line) => line.serialIds || []))
  return serials.value.filter((serial) => ids.has(serial.id))
    .map((serial) => ({ value: serial.id, label: serial.serialNo }))
})
const selectedOrderLine = computed(() => selectedOrder.value?.lines
  .find((line) => (line.serialIds || []).includes(form.serialId)))
const selectedSalePrice = computed(() => Number(selectedOrderLine.value?.unitPrice || 0))

function money(value?: number | null) {
  if (value == null || Number.isNaN(Number(value))) return '-'
  return `¥${Number(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

function dateTime(value?: string) {
  return value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '-'
}

function statusText(value?: string) {
  if (!value) return '-'
  return FINANCE_STATUS_LABELS[value] || value
}

function statusColor(value?: string) {
  if (!value) return 'default'
  if (['approved', 'contract_effective', 'disbursed'].includes(value)) return 'green'
  if (['rejected', 'reversed', 'cancelled', 'voided', 'sync_failed'].includes(value)) return 'red'
  if (['submitted', 'contract_signed', 'ready_for_disbursement'].includes(value)) return 'blue'
  return 'default'
}

function disbursementColor(value?: string) {
  if (value === 'disbursed') return 'green'
  if (value === 'reversed') return 'red'
  if (value === 'pending') return 'orange'
  return 'default'
}

function exceptionStatusText(value?: string) {
  if (value === 'OPEN') return '待处理'
  if (value === 'RESOLVED') return '已处置'
  if (value === 'REJECTED') return '已驳回'
  return value || '-'
}

function canCancel(record: FinanceApplication) {
  return !['disbursed', 'reversed', 'cancelled', 'voided'].includes(record.applicationStatus)
    && !['DELIVERED', 'CLOSED', 'CANCELLED'].includes(record.orderStatus || '')
}

async function reload() {
  loading.value = true
  try {
    const [statusData, applicationData, exceptionData, eventData] = await Promise.all([
      financeApi.status(),
      financeApi.applications(),
      financeApi.exceptions(),
      financeApi.events(),
    ])
    status.value = statusData
    applications.value = applicationData
    exceptions.value = exceptionData
    events.value = eventData
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

async function openCreate() {
  try {
    const [orderData, serialData] = await Promise.all([salesApi.orders(), serialApi.list()])
    orders.value = orderData
    serials.value = serialData
  } catch (error) {
    message.error((error as Error).message)
    return
  }
  Object.assign(form, {
    salesOrderId: undefined,
    serialId: undefined,
    downPayment: 0,
    loanAmount: undefined,
    financeCompanyCode: '',
    financeCompanyName: '',
    financeProductCode: '',
    financeProductName: '',
    termMonths: 24,
    loanType: 'corporate',
    nominalRate: 6.5,
    customerRebateAmount: 0,
    repaymentMode: 'direct',
    gpsDeviceNo: '',
    insurancePolicyNo: '',
    remark: '',
  })
  formOpen.value = true
}

function onOrderChange(orderId: string) {
  form.serialId = undefined
  form.loanAmount = undefined
  const order = orders.value.find((item) => item.id === orderId)
  form.downPayment = Number(order?.downPayment || 0)
  if (order && order.customerType === 'INDIVIDUAL') form.loanType = 'personal'
}

function onSerialChange() {
  const order = selectedOrder.value
  const price = selectedSalePrice.value
  form.downPayment = Number(order?.downPayment || 0)
  form.loanAmount = Math.max(price - Number(form.downPayment || 0), 0)
}

async function submitApplication() {
  if (!form.salesOrderId || !form.serialId) {
    message.warning('请选择金融分期销售订单和 VIN/SN')
    return
  }
  if (!String(form.financeCompanyCode || '').trim() || !String(form.financeProductCode || '').trim()) {
    message.warning('请填写金融公司编码和金融产品编码')
    return
  }
  if (!(selectedSalePrice.value > 0)) {
    message.warning('销售订单成交价必须大于 0')
    return
  }
  if (Number(form.downPayment || 0) < 0 || Number(form.downPayment || 0) >= selectedSalePrice.value) {
    message.warning('首付金额必须大于等于 0 且小于成交价')
    return
  }
  if (!(Number(form.loanAmount) > 0) || Number(form.loanAmount) > selectedSalePrice.value - Number(form.downPayment || 0)) {
    message.warning('贷款金额必须大于 0 且不超过成交价减首付')
    return
  }
  if (!(Number(form.termMonths) >= 1 && Number(form.termMonths) <= 48)) {
    message.warning('贷款期限必须在 1 到 48 个月之间')
    return
  }
  saving.value = true
  try {
    const result = await financeApi.submitApplication({
      salesOrderId: form.salesOrderId,
      serialId: form.serialId,
      financeCompanyCode: form.financeCompanyCode.trim(),
      financeCompanyName: form.financeCompanyName || null,
      financeProductCode: form.financeProductCode.trim(),
      financeProductName: form.financeProductName || null,
      downPayment: Number(form.downPayment || 0),
      loanAmount: Number(form.loanAmount),
      termMonths: Number(form.termMonths),
      loanType: form.loanType,
      nominalRate: Number(form.nominalRate || 0),
      customerRebateAmount: Number(form.customerRebateAmount || 0),
      repaymentMode: form.repaymentMode,
      fees: [],
      gpsDeviceNo: form.gpsDeviceNo || null,
      insurancePolicyNo: form.insurancePolicyNo || null,
      remark: form.remark || null,
    })
    message.success(`融资申请已提交：${result.applicationNo || result.applicationStatus}`)
    formOpen.value = false
    await reload()
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

async function refresh(record: FinanceApplication) {
  try {
    await financeApi.refreshApplication(record.id)
    message.success('融资申请状态已刷新')
    await reload()
  } catch (error) {
    message.error((error as Error).message)
  }
}

function openCancel(record: FinanceApplication) {
  cancelTarget.value = record
  cancelReason.value = ''
  cancelOpen.value = true
}

async function submitCancel() {
  if (!cancelTarget.value) return
  if (cancelReason.value.trim().length < 2) {
    message.warning('请填写撤销原因')
    return
  }
  saving.value = true
  try {
    await financeApi.cancelApplication(cancelTarget.value.id, {
      reason: cancelReason.value.trim(),
      requestedBy: auth.user?.username,
    })
    message.success('撤销申请已提交金融系统，等待撤销事件确认')
    cancelOpen.value = false
    await reload()
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

function openResolve(task: FinanceExceptionTask, action: string) {
  resolveTarget.value = task
  resolveAction.value = action
  resolveRemark.value = ''
  exceptionOpen.value = true
}

async function submitResolve() {
  if (!resolveTarget.value) return
  if (resolveAction.value === 'REVERSE_RECEIPT' && resolveRemark.value.trim().length < 2) {
    message.warning('冲回金融放款收款时必须填写处置说明')
    return
  }
  saving.value = true
  try {
    await financeApi.resolveException(resolveTarget.value.id, {
      action: resolveAction.value,
      remark: resolveRemark.value.trim() || undefined,
    })
    message.success('异常任务已处置')
    exceptionOpen.value = false
    await reload()
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

async function pollNow() {
  polling.value = true
  try {
    const result: FinancePollResult = await financeApi.poll()
    if (result.error) message.warning(`事件拉取存在失败：${result.error}`)
    else message.success(`拉取 ${result.fetched} 条，处理 ${result.processed} 条，重复 ${result.duplicates} 条`)
    await reload()
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    polling.value = false
  }
}

async function reconcileNow() {
  reconciling.value = true
  try {
    const result = await financeApi.reconcile()
    if (result.error) message.warning(`校准存在失败：${result.error}`)
    else message.success(`校准完成：${result.processed} 笔融资申请`)
    await reload()
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    reconciling.value = false
  }
}

onMounted(reload)
</script>
