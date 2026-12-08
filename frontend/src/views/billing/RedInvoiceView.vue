<template>
  <div>
    <a-card :bordered="false">
      <a-alert type="warning" show-icon style="margin-bottom:12px"
               message="输入部分 VIN/SN 后自动匹配申报单、厂家和原蓝票；红字金额手工填写且必须等于申报单厂家确认额。登记后优先按 VIN/SN 冲减对应整车供应商应付，无法冲减的剩余金额才进入返利资金池。" />
      <a-space wrap style="margin-bottom:12px">
        <a-button v-if="canWrite" type="primary" @click="openCreate">登记返利红字</a-button>
        <a-button @click="reload">刷新</a-button>
        <a-select v-model:value="supplierId" :options="supplierOptions" allow-clear show-search
                  placeholder="按厂家筛选" style="width:240px" />
        <a-input v-model:value="filterVin" allow-clear placeholder="搜索 VIN/SN" style="width:220px" />
      </a-space>
      <a-table :data-source="filteredRows" :columns="columns" row-key="id" size="middle"
               :pagination="{ pageSize: 15 }" :scroll="{ x: 1800 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'supplier'">{{ supplierName(record.supplierId) }}</template>
          <template v-else-if="column.key === 'amount'">{{ money(record.amount) }}</template>
          <template v-else-if="column.key === 'payableApplied'">{{ money(record.payableAppliedAmount) }}</template>
          <template v-else-if="column.key === 'fundPool'">{{ money(record.fundPoolAmount) }}</template>
          <template v-else-if="column.key === 'tax'">{{ money(record.taxAmount) }}（{{ rate(record.taxRate) }}）</template>
          <template v-else-if="column.key === 'type'"><a-tag color="red">进项红字</a-tag></template>
          <template v-else-if="column.key === 'claim'">
            <span v-if="record.claimId">{{ claimLabel(record.claimId) }}</span>
            <span v-else class="sub">未关联申报单</span>
          </template>
          <template v-else-if="column.key === 'serialNos'">
            <a-space v-if="record.serialNos?.length" wrap size="small">
              <a-tag v-for="serialNo in record.serialNos" :key="serialNo">{{ serialNo }}</a-tag>
            </a-space>
            <span v-else>-</span>
          </template>
          <template v-else-if="column.key === 'issuedAt'">{{ formatDate(record.issuedAt) }}</template>
          <template v-else-if="column.key === 'pdf'">
            <a-button v-if="record.pdfFileName" type="link" size="small" style="padding:0" @click="downloadPdf(record)">
              {{ record.pdfFileName }}
            </a-button>
            <span v-else>-</span>
          </template>
          <template v-else-if="column.key === 'createdAt'">{{ formatTime(record.createdAt) }}</template>
        </template>
      </a-table>
    </a-card>

    <a-modal v-model:open="formOpen" title="登记返利红字发票" :confirm-loading="saving" ok-text="登记并冲减应付"
             cancel-text="取消" width="680px" @ok="save">
      <a-form layout="vertical">
        <a-upload :before-upload="extractPdf" :show-upload-list="false" accept=".pdf,application/pdf"
                  :disabled="extracting">
          <a-button :loading="extracting">上传电子发票 PDF 并自动识别</a-button>
        </a-upload>
        <a-alert v-if="pdfExtraction" class="pdf-alert" :type="pdfExtraction.textExtracted ? 'info' : 'warning'"
                 show-icon :message="pdfExtraction.warning" />
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item label="关联申报单（按 VIN/SN 自动关联）">
              <a-select v-model:value="form.claimId" :options="claimOptions" allow-clear show-search
                        placeholder="输入 VIN/SN 后自动关联，也可手工选择"
                        :disabled="!!form.serialNos?.length" @change="onClaimChange" />
            </a-form-item>
          </a-col>
          <a-col :span="24">
            <a-form-item label="VIN/SN（输入部分号码匹配已确认申报）" required>
              <a-select v-model:value="form.serialNos" mode="multiple" :options="vinMatchOptions"
                        :filter-option="false" show-search
                        placeholder="输入部分 VIN/SN 搜索并自动关联申报单、厂家和原蓝票"
                        :not-found-content="vinSearchKeyword ? '未找到匹配的已确认 VIN/SN' : '请输入部分 VIN/SN'"
                        @search="onVinSearch" @select="onVinSelect" />
            </a-form-item>
            <a-col :span="24" v-if="form.claimId">
              <a-alert type="success" show-icon style="margin-bottom:12px"
                       :message="autoLinkMessage" />
            </a-col>
          </a-col>
          <a-col :span="12">
            <a-form-item label="OEM 厂家（自动关联）" required>
              <a-select v-model:value="form.supplierId" :options="supplierOptions" show-search
                        :disabled="!!form.claimId" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="红字金额（手工输入）" required>
              <MoneyInput v-model:value="form.amount" :min="0.01" :precision="2"
                          placeholder="请输入红字金额" style="width:100%" />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="税率"><a-input-number v-model:value="form.taxRate" :min="0" :max="1" :step="0.01" :precision="4" style="width:100%" /></a-form-item>
          </a-col>
          <a-col :span="12"><a-form-item label="开票日期" required><a-date-picker v-model:value="form.issuedAt" format="YYYY-MM-DD" placeholder="选择年月日" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="原蓝票号（自动带出）"><a-input v-model:value="form.originalInvoiceNo" placeholder="匹配 VIN/SN 后自动带出，可修改" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="厂家外部票号（自动带出）"><a-input v-model:value="form.externalInvoiceNo" placeholder="匹配 VIN/SN 后自动带出，可修改" /></a-form-item></a-col>
          <a-col :span="24"><a-form-item label="备注"><a-textarea v-model:value="form.remark" :rows="2" /></a-form-item></a-col>
        </a-row>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { message } from 'ant-design-vue'
import dayjs from 'dayjs'
import { purchaseInvoiceApi } from '../../api/billing'
import { policyApi } from '../../api/policy'
import { supplierApi } from '../../api/masterdata'
import { useAuthStore } from '../../stores/auth'
import type { OemClaim } from '../../types/policy'
import type { PurchaseInvoicePdfExtraction, PurchaseRedInvoice } from '../../types/billing'
import type { Supplier } from '../../types/masterdata'

const auth = useAuthStore()
const canWrite = auth.can('IVS_INVOICE_REDFLUSH')
const rows = ref<PurchaseRedInvoice[]>([])
const allInvoices = ref<PurchaseRedInvoice[]>([])
const claims = ref<OemClaim[]>([])
const filterVin = ref('')
const vinSearchKeyword = ref('')
const supplierId = ref<string | undefined>()
const supplierOptions = ref<{ label: string; value: string }[]>([])
const supplierNames = ref<Record<string, string>>({})
const suppliers = ref<Supplier[]>([])
const extracting = ref(false)
const pdfExtraction = ref<PurchaseInvoicePdfExtraction>()
const formOpen = ref(false)
const saving = ref(false)
const form = reactive<Record<string, any>>({})

const claimOptions = computed(() => claims.value.filter((claim) => ["CONFIRMED", "PARTIALLY_CONFIRMED"].includes(claim.status)).map((claim) => ({
  label: `${claim.claimNo} · ${claim.supplierName || ''} · ${money(claim.confirmedAmount)}`,
  value: claim.id,
})))
interface VinMatchCandidate {
  serialNo: string
  claimId: string
  claimNo: string
  supplierId: string
  supplierName: string
  confirmedAmount: number
}
const vinCandidates = computed<VinMatchCandidate[]>(() => {
  const seen = new Set<string>()
  const result: VinMatchCandidate[] = []
  for (const claim of claims.value) {
    if (!['CONFIRMED', 'PARTIALLY_CONFIRMED'].includes(claim.status)) continue
    const amountBySerial = new Map<string, number>()
    for (const line of claim.lines || []) {
      const serialNo = normalizeVin(line.serialNo)
      if (!serialNo || Number(line.confirmedAmount || 0) <= 0) continue
      amountBySerial.set(serialNo, (amountBySerial.get(serialNo) || 0) + Number(line.confirmedAmount || 0))
    }
    for (const [serialNo, confirmedAmount] of amountBySerial) {
      if (seen.has(serialNo)) continue
      seen.add(serialNo)
      result.push({
        serialNo, claimId: claim.id, claimNo: claim.claimNo, supplierId: claim.supplierId,
        supplierName: claim.supplierName || supplierName(claim.supplierId), confirmedAmount,
      })
    }
  }
  return result
})
const vinMatchOptions = computed(() => {
  const keyword = normalizeVin(vinSearchKeyword.value)
  return vinCandidates.value
    .filter((item) => !keyword || item.serialNo.includes(keyword))
    .slice(0, 80)
    .map((item) => ({
      label: `${item.serialNo} · ${item.claimNo} · ${item.supplierName} · 确认返利 ${money(item.confirmedAmount)}`,
      value: item.serialNo,
    }))
})
const filteredRows = computed(() => {
  const keyword = normalizeVin(filterVin.value)
  return rows.value.filter((row) =>
    (!supplierId.value || row.supplierId === supplierId.value)
    && (!keyword || row.serialNos?.some((serialNo) => normalizeVin(serialNo).includes(keyword))))
})
const autoLinkMessage = computed(() => {
  const claim = claims.value.find((item) => item.id === form.claimId)
  if (!claim) return ''
  return `已关联申报单 ${claim.claimNo}，厂家 ${claim.supplierName || supplierName(claim.supplierId)}；`
    + `自动带入 ${form.serialNos?.length || 0} 个 VIN/SN，请手工填写红字金额后登记。`
})
const columns = [
  { title: '类型', key: 'type', width: 100 },
  { title: '厂家', key: 'supplier', width: 190 },
  { title: '红字金额', key: 'amount', width: 130 },
  { title: '冲减应付', key: 'payableApplied', width: 130 },
  { title: '剩余入池', key: 'fundPool', width: 130 },
  { title: '税额', key: 'tax', width: 170 },
  { title: '原蓝票号', key: 'originalInvoiceNo', dataIndex: 'originalInvoiceNo', width: 150 },
  { title: '外部票号', key: 'externalInvoiceNo', dataIndex: 'externalInvoiceNo', width: 150 },
  { title: 'VIN/SN', key: 'serialNos', width: 240 },
  { title: '关联申报单', key: 'claim', width: 180 },
  { title: '开票日期', key: 'issuedAt', width: 130 },
  { title: '电子发票', key: 'pdf', width: 180 },
]

function money(value?: number) { return value == null ? '-' : `¥${Number(value).toLocaleString('zh-CN', { minimumFractionDigits: 2 })}` }
function rate(value?: number) { return value == null ? '-' : `${(Number(value) * 100).toFixed(2)}%` }
function supplierName(id: string) { return supplierNames.value[id] || id }
function claimLabel(id: string) { return claims.value.find((claim) => claim.id === id)?.claimNo || id }
function formatDate(value?: string) { return value ? dayjs(value).format('YYYY-MM-DD') : '-' }
function formatTime(value: string) { return value ? value.replace('T', ' ').slice(0, 19) : '-' }
function normalizeVin(value?: string | null) { return String(value || '').trim().toUpperCase() }
function claimConfirmedSerials(claim: OemClaim) {
  return [...new Set((claim.lines || [])
    .filter((line) => Number(line.confirmedAmount || 0) > 0)
    .map((line) => normalizeVin(line.serialNo))
    .filter(Boolean))]
}
function autoLinkClaim(claim?: OemClaim) {
  if (!claim) return
  form.claimId = claim.id
  form.supplierId = claim.supplierId
  form.serialNos = claimConfirmedSerials(claim)
  const serialSet = new Set(form.serialNos)
  const sourceInvoices = allInvoices.value.filter((invoice) => invoice.type === 'BLUE'
    && invoice.supplierId === claim.supplierId
    && invoice.serialNos?.some((serialNo) => serialSet.has(normalizeVin(serialNo))))
  const externalNos = [...new Set(sourceInvoices.map((invoice) => invoice.externalInvoiceNo).filter(Boolean))] as string[]
  const internalNos = [...new Set(sourceInvoices.map((invoice) => invoice.invoiceNo).filter(Boolean))]
  form.originalInvoiceNo = externalNos.join('、') || internalNos.join('、')
  form.externalInvoiceNo = externalNos.join('、')
  message.info(`已按 VIN/SN 自动关联申报单 ${claim.claimNo} 和厂家`)
}
function onVinSearch(value: string) { vinSearchKeyword.value = value }
function onVinSelect(serialNo: string) {
  const candidate = vinCandidates.value.find((item) => item.serialNo === normalizeVin(serialNo))
  if (!candidate) return
  autoLinkClaim(claims.value.find((item) => item.id === candidate.claimId))
}

function openCreate() {
  Object.keys(form).forEach((key) => delete form[key])
  Object.assign(form, { taxRate: 0.13, amount: undefined, issuedAt: dayjs(), serialNos: [] })
  vinSearchKeyword.value = ''
  pdfExtraction.value = undefined
  formOpen.value = true
}

function onClaimChange(claimId?: string) {
  autoLinkClaim(claims.value.find((item) => item.id === claimId))
}

async function extractPdf(file: File) {
  extracting.value = true
  try {
    const result = await purchaseInvoiceApi.extractPdf(file)
    pdfExtraction.value = result
    form.pdfFileName = result.fileName
    form.pdfStorageKey = result.storageKey
    form.extractedText = result.rawText || ''
    if (result.invoiceNo) form.externalInvoiceNo = result.invoiceNo
    if (result.amount != null) form.amount = Number(result.amount)
    if (result.taxRate != null) form.taxRate = result.taxRate
    if (result.issuedAt) form.issuedAt = dayjs(result.issuedAt)
    const matchedSupplier = suppliers.value.find((item) =>
      (result.sellerTaxNo && item.taxNo && item.taxNo.toUpperCase() === result.sellerTaxNo.toUpperCase()) ||
      (result.sellerName && item.name && (item.name.includes(result.sellerName) || result.sellerName.includes(item.name))))
    if (matchedSupplier) form.supplierId = matchedSupplier.id
    if (result.type === 'BLUE') message.warning('识别为蓝字发票，请确认当前登记的是红字发票')
    else message.success('PDF 已识别，请核对票面字段后再登记')
  } catch (error) {
    message.error((error as Error).message)
  } finally {
    extracting.value = false
  }
  return false
}

async function downloadPdf(record: PurchaseRedInvoice) {
  try {
    const blob = await purchaseInvoiceApi.downloadPdf(record.id)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = record.pdfFileName || `${record.invoiceNo}.pdf`
    document.body.appendChild(link)
    link.click()
    link.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (error) { message.error((error as Error).message) }
}

async function save() {
  if (!form.supplierId || !form.amount || Number(form.amount) <= 0) {
    message.warning('请选择厂家并填写红字金额'); return
  }
  if (!form.serialNos?.length) { message.warning('请至少选择一个对应 VIN/SN'); return }
  if (!form.issuedAt) { message.warning('请选择开票日期'); return }
  if (form.claimId) {
    const claim = claims.value.find((item) => item.id === form.claimId)
    if (claim && Number(form.amount) !== Number(claim.confirmedAmount)) {
      message.warning(`红字金额必须等于厂家确认额 ${money(claim.confirmedAmount)}`); return
    }
  }
  saving.value = true
  try {
    const invoice = await purchaseInvoiceApi.registerRed({
      supplierId: form.supplierId, amount: form.amount, taxRate: form.taxRate,
      originalInvoiceNo: form.originalInvoiceNo || null, externalInvoiceNo: form.externalInvoiceNo || null,
      serialNos: form.serialNos,
      claimId: form.claimId || null,
      issuedAt: dayjs(form.issuedAt).startOf('day').toDate().toISOString(),
      pdfFileName: form.pdfFileName || null,
      pdfStorageKey: form.pdfStorageKey || null,
      extractedText: form.extractedText || null,
      remark: form.remark || null,
    })
    message.success(`红字 ${invoice.invoiceNo} 已登记：冲减应付 ${money(invoice.payableAppliedAmount)}，剩余入池 ${money(invoice.fundPoolAmount)}`)
    formOpen.value = false
    await reload()
  } catch (error) { message.error((error as Error).message) } finally { saving.value = false }
}

async function reload() {
  try {
    const [invoiceRows, claimRows] = await Promise.all([
      purchaseInvoiceApi.list(),
      policyApi.claims(),
    ])
    allInvoices.value = invoiceRows
    rows.value = invoiceRows.filter((invoice) => invoice.type === 'RED')
    claims.value = claimRows
  } catch (error) { message.error((error as Error).message) }
}

onMounted(async () => {
  try {
    const supplierRows = await supplierApi.list({ supplierType: 'VEHICLE_OEM' })
    suppliers.value = supplierRows
    supplierNames.value = Object.fromEntries(supplierRows.map((item) => [item.id, item.name]))
    supplierOptions.value = supplierRows.map((item) => ({ label: `${item.name}（${item.code}）`, value: item.id }))
  } catch { /* ignore */ }
  await reload()
})
</script>

<style scoped>
.sub { color: #8b96a8; font-size: 12px; }
.pdf-alert { margin: 12px 0; }
</style>
