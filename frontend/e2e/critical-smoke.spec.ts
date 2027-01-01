import { expect, test, type Page } from '@playwright/test'

const username = process.env.E2E_USERNAME || 'admin'
const password = process.env.E2E_PASSWORD || 'admin123'

async function login(page: Page) {
  await page.goto('/login')
  await page.getByPlaceholder('请输入用户名').fill(username)
  await page.getByPlaceholder('请输入密码').fill(password)
  await page.getByRole('button', { name: '登 录', exact: true }).click()
  await expect(page).toHaveURL(/\/dashboard$/, { timeout: 30000 })
}

test('登录页可查看试用期与本机安装码', async ({ page }) => {
  await page.goto('/login')
  await page.getByRole('button', { name: '软件授权 / 购买延期', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('软件授权与授权文件', { exact: true })).toBeVisible()
  await expect(dialog.getByText('本机软件码', { exact: true })).toBeVisible()
  await expect(dialog.getByText('导入授权文件', { exact: true })).toBeVisible()
  await expect(dialog).toContainText('691288299@qq.com')
})

test('授权状态接口不可用时仍显示说明和重试入口', async ({ page }) => {
  await page.route('**/api/platform/license/status', (route) => route.fulfill({
    status: 503,
    contentType: 'application/json',
    body: JSON.stringify({ message: '授权服务不可用' }),
  }))
  await page.goto('/login')
  await page.getByRole('button', { name: '软件授权 / 购买延期', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('暂时无法读取授权状态')
  await expect(dialog).toContainText('授权服务不可用')
  await expect(dialog).toContainText('691288299@qq.com')
  await expect(dialog.getByRole('button', { name: '重新检测授权状态', exact: true })).toBeVisible()
})

test.describe.configure({ mode: 'serial' })
test('登录、付款入口重定向和关键业务页面冒烟', async ({ page }) => {
  test.setTimeout(300000)
  const errors: string[] = []
  page.on('console', (message) => { if (message.type() === 'error') errors.push(message.text()) })
  page.on('pageerror', (error) => errors.push(error.message))
  await login(page)

  await page.goto('/billing/payments')
  await expect(page).toHaveURL(/\/procurement\/payables$/)
  await expect(page.locator('body')).not.toContainText('业务功能待实现')

  const routes = [
    '/masterdata/products', '/procurement/orders', '/procurement/receipts',
    '/procurement/invoices', '/procurement/battery-invoices', '/procurement/payables', '/procurement/battery-payables', '/inventory/dashboard', '/inventory/statistics',
    '/inventory/vin', '/sales/orders', '/sales/deliveries', '/retail/records',
    '/policy/pre-entitlements', '/policy/entitlements', '/policy/claims',
    '/policy/fund-pool', '/billing/sales-invoices', '/procurement/red-invoices', '/procurement/offsets', '/billing/refunds', '/reports/monthly', '/system/approval-tasks',
    '/system/health', '/system/license', '/system/delete-requests',
  ]
  for (const route of routes) {
    await page.goto(route)
    await expect(page.locator('body')).not.toContainText('页面框架已建立')
    await expect(page.locator('body')).not.toContainText('业务功能待实现')
  }
  expect(errors).toEqual([])
})

test('进项蓝字发票字段和日期选择可用', async ({ page }) => {
  await login(page)
  await page.goto('/procurement/invoices')
  await page.getByRole('button', { name: '单张登记蓝字', exact: true }).click()
  await expect(page.getByTitle('发票类型', { exact: true })).toBeVisible()
  await expect(page.getByTitle('发票号码', { exact: true })).toBeVisible()
  await expect(page.getByTitle('发票金额（价税合计）', { exact: true })).toBeVisible()
  await expect(page.getByTitle('开票日期', { exact: true })).toBeVisible()
  await expect(page.getByPlaceholder('选择年月日')).toBeVisible()
})

test('销项发票支持 PDF 上传识别入口', async ({ page }) => {
  await login(page)
  await page.goto('/billing/sales-invoices')
  await page.getByRole('button', { name: '单张开票', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.locator('button').filter({ hasText: '上传销项发票 PDF 并自动识别' })).toBeVisible()
  await expect(dialog.getByText('销售订单编号', { exact: true })).toBeVisible()
  await expect(dialog.getByText('VIN/SN（可多选）', { exact: true })).toBeVisible()
})

test('进项蓝字发票支持一次多选 PDF 批量上传', async ({ page }) => {
  await login(page)
  await page.goto('/procurement/invoices')
  await page.getByRole('button', { name: '批量上传蓝字', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('批量上传并登记进项蓝字发票', { exact: true })).toBeVisible()
  await expect(dialog.locator('input[type="file"]')).toHaveAttribute('multiple', '')
  await expect(dialog.locator('input[type="file"]')).toHaveAttribute('accept', /application\/pdf/)
})

test('销项蓝字发票支持一次多选 PDF 批量上传', async ({ page }) => {
  await login(page)
  await page.goto('/billing/sales-invoices')
  await page.getByRole('button', { name: '批量上传蓝字发票', exact: true }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('批量上传并登记销项蓝字发票', { exact: true })).toBeVisible()
  await expect(dialog.locator('input[type="file"]')).toHaveAttribute('multiple', '')
  await expect(dialog.locator('input[type="file"]')).toHaveAttribute('accept', /application\/pdf/)
})
test('整车批量入库无采购单时自动创建采购单并收货', async ({ page }) => {
  test.setTimeout(120000)
  await login(page)
  const token = await page.evaluate(() => localStorage.getItem('ivs_token'))
  const headers = { Authorization: `Bearer ${token}` }
  const suffix = Date.now().toString()
  const supplierName = `E2E整车厂-${suffix}`
  const warehouseName = `E2E整车仓-${suffix}`
  const productName = `E2E自动入库整车-${suffix}`
  const orderNo = `CG${new Date().toISOString().slice(2, 10).replace(/-/g, '')}${suffix.slice(-6)}`
  const vin = `LZZE2E${suffix.slice(-11)}`
  const supplier = await page.request.post('/api/ivs/suppliers', {
    headers, data: { name: supplierName, supplierType: 'VEHICLE_OEM' },
  })
  expect(supplier.ok()).toBeTruthy()
  const warehouse = await page.request.post('/api/ivs/warehouses', {
    headers, data: { code: `E2E-WH-${suffix.slice(-8)}`, name: warehouseName, type: 'MAIN' },
  })
  expect(warehouse.ok()).toBeTruthy()
  const category = await page.request.post('/api/ivs/product-categories', {
    headers, data: { code: `E2E-CAT-${suffix.slice(-8)}`, name: `E2E整车-${suffix}`,
      trackingMode: 'SERIAL', statusTemplate: 'VEHICLE', unit: '台', sortOrder: 0 },
  })
  expect(category.ok()).toBeTruthy()
  const categoryBody = await category.json()
  const product = await page.request.post('/api/ivs/products', {
    headers, data: { name: productName, categoryId: categoryBody.id, unit: '台', minPrice: 300000,
      purchasePriceRef: 350000 },
  })
  expect(product.ok()).toBeTruthy()

  const csv = [
    '订单编号,供应商,车系/商品,配置,VIN/SN,采购价,收货仓库,申请合格证日期',
    `${orderNo},${supplierName},${productName},标准配置,${vin},350000,${warehouseName},2026-11-19`,
  ].join('\n')
  await page.goto('/procurement/receipts')
  await page.locator('input[type="file"][accept*=".csv"]').setInputFiles({
    name: `receipt-${suffix}.csv`, mimeType: 'text/csv', buffer: Buffer.from(csv, 'utf8'),
  })
  const preview = page.locator('.ant-modal-content:visible').filter({ hasText: '整车收货导入预览' })
  await expect(preview.getByText('整车收货导入预览', { exact: true })).toBeVisible({ timeout: 60000 })
  await expect(preview.locator('tbody')).toContainText('自动创建并审核采购单后收货')
  await expect(preview.getByText(vin, { exact: true })).toBeVisible()
  await preview.getByRole('button', { name: '确认导入有效项' }).click()
  await expect(page.getByText(/已批量导入 1 台车辆/)).toBeVisible({ timeout: 60000 })

  const created = await page.request.get(`/api/ivs/purchase-orders?keyword=${encodeURIComponent(orderNo)}`, { headers })
  expect(created.ok()).toBeTruthy()
  const orders = await created.json()
  expect(orders.some((order: any) => order.externalOrderNo === orderNo)).toBeTruthy()
})

test('整车批量入库自动审核草稿且重复项不影响其他VIN', async ({ page }) => {
  test.setTimeout(120000)
  await login(page)
  const token = await page.evaluate(() => localStorage.getItem('ivs_token'))
  const headers = { Authorization: `Bearer ${token}` }
  const suffix = Date.now().toString()
  const supplierName = `E2E批量车厂-${suffix}`
  const warehouseName = `E2E批量仓-${suffix}`
  const productName = `E2E批量整车-${suffix}`
  const orderNo = `CGDRAFT${suffix.slice(-10)}`
  const vin1 = `LZZBATCH${suffix.slice(-10)}`
  const vin2 = `LZZUNIQUE${suffix.slice(-9)}`
  const supplier = await page.request.post('/api/ivs/suppliers', {
    headers, data: { name: supplierName, supplierType: 'VEHICLE_OEM' },
  })
  expect(supplier.ok()).toBeTruthy()
  const warehouse = await page.request.post('/api/ivs/warehouses', {
    headers, data: { code: `E2E-BWH-${suffix.slice(-8)}`, name: warehouseName, type: 'MAIN' },
  })
  expect(warehouse.ok()).toBeTruthy()
  const warehouseBody = await warehouse.json()
  const category = await page.request.post('/api/ivs/product-categories', {
    headers, data: { code: `E2E-BCAT-${suffix.slice(-8)}`, name: `E2E批量整车-${suffix}`,
      trackingMode: 'SERIAL', statusTemplate: 'VEHICLE', unit: '台', sortOrder: 0 },
  })
  expect(category.ok()).toBeTruthy()
  const categoryBody = await category.json()
  const product = await page.request.post('/api/ivs/products', {
    headers, data: { name: productName, categoryId: categoryBody.id, unit: '台', minPrice: 300000,
      purchasePriceRef: 350000 },
  })
  expect(product.ok()).toBeTruthy()
  const productBody = await product.json()
  const order = await page.request.post('/api/ivs/purchase-orders', {
    headers, data: {
      supplierId: (await supplier.json()).id,
      externalOrderNo: orderNo,
      warehouseId: warehouseBody.id,
      lines: [{ productId: productBody.id, quantity: 3, unitPrice: 350000, configText: '标准配置' }],
    },
  })
  expect(order.ok()).toBeTruthy()
  expect((await order.json()).status).toBe('DRAFT')

  const csv = [
    '订单编号,供应商,车系/商品,配置,VIN/SN,采购价,收货仓库,申请合格证日期',
    `${orderNo},${supplierName},${productName},标准配置,${vin1},350000,${warehouseName},2026-11-20`,
    `${orderNo},${supplierName},${productName},标准配置,${vin1},350000,${warehouseName},2026-11-20`,
    `${orderNo},${supplierName},${productName},标准配置,${vin2},350000,${warehouseName},2026-11-20`,
  ].join('\n')
  await page.goto('/procurement/receipts')
  await page.locator('input[type="file"][accept*=".csv"]').setInputFiles({
    name: `receipt-draft-${suffix}.csv`, mimeType: 'text/csv', buffer: Buffer.from(csv, 'utf8'),
  })
  const preview = page.locator('.ant-modal-content:visible').filter({ hasText: '整车收货导入预览' })
  await expect(preview.getByText('整车收货导入预览', { exact: true })).toBeVisible({ timeout: 60000 })
  await expect(preview).toContainText('VIN/SN 重复')
  await expect(preview.getByText(vin2, { exact: true })).toBeVisible()
  await preview.getByRole('button', { name: '确认导入有效项' }).click()
  await expect(page.getByText(/已导入 2 台/)).toBeVisible({ timeout: 60000 })

  const updated = await page.request.get(`/api/ivs/purchase-orders?keyword=${encodeURIComponent(orderNo)}`, { headers })
  expect(updated.ok()).toBeTruthy()
  const orders = await updated.json()
  expect(orders.find((item: any) => item.externalOrderNo === orderNo)?.status).toBe('PARTIALLY_RECEIVED')
  const receiptResponse = await page.request.get('/api/ivs/purchase-receipts', { headers })
  const receipts = await receiptResponse.json()
  const importedSerials = receipts.flatMap((receipt: any) => receipt.lines.flatMap((line: any) => line.serialNos || []))
  expect(importedSerials).toContain(vin1)
  expect(importedSerials).toContain(vin2)

  await page.goto('/procurement/orders')
  const orderRow = page.getByRole('row').filter({ hasText: orderNo }).filter({ hasText: '标准配置' }).first()
  await orderRow.getByText('收货', { exact: true }).click()
  const receiveDialog = page.getByRole('dialog')
  await expect(receiveDialog.getByText('商品', { exact: true })).toBeVisible()
  await expect(receiveDialog.getByText('配置', { exact: true })).toBeVisible()
  await expect(receiveDialog.getByText('电池信息', { exact: true })).toHaveCount(0)
})
test('车系VIN库存使用采购配置且数量可查看VIN与采购订单', async ({ page }) => {
  await login(page)
  const token = await page.evaluate(() => localStorage.getItem('ivs_token'))
  const headers = { Authorization: `Bearer ${token}` }
  const detailsResponse = await page.request.get('/api/ivs/inventory/vehicle-series-detail', { headers })
  expect(detailsResponse.ok()).toBeTruthy()
  const details = await detailsResponse.json()
  expect(details.length).toBeGreaterThan(0)
  const target = details[details.length - 1]
  await page.goto('/inventory/dashboard')
  const row = page.getByRole('row').filter({ hasText: target.series }).filter({ hasText: target.config })
  await expect(row).toBeVisible()
  await row.locator('button').first().click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText(target.serialNo, { exact: true })).toBeVisible()
  await expect(dialog.getByText(target.purchaseOrderNo, { exact: true })).toBeVisible()
})
test('整车销售订单支持客户筛选和统计看板入口', async ({ page }) => {
  await login(page)
  await page.goto('/sales/orders')
  await expect(page.getByText('按客户筛选', { exact: true })).toBeVisible()
  await page.goto('/inventory/statistics')
  await expect(page.getByText('按月筛选', { exact: true })).toBeVisible()
  await expect(page.getByText('按年筛选', { exact: true })).toBeVisible()
  await expect(page.getByText('采购数量', { exact: true }).first()).toBeVisible()
  await expect(page.getByText('按仓库类型统计', { exact: true })).toBeVisible()
  await expect(page.getByText('统计区间', { exact: true })).toHaveCount(0)
})
test('整车销售订单导入支持车系匹配和成交单价', async ({ page }) => {
  await login(page)
  const token = await page.evaluate(() => localStorage.getItem('ivs_token'))
  const headers = { Authorization: `Bearer ${token}` }
  const suffix = Date.now().toString()
  const series = `E2E导入车系-${suffix}`
  const productName = `E2E导入商品-${suffix}`
  const orderNo = `XS202611${suffix.slice(-6)}`
  const customerName = `E2E导入新客户-${suffix}`
  const category = await page.request.post('/api/ivs/product-categories', {
    headers, data: { code: `E2E-SALES-${suffix.slice(-8)}`, name: `E2E销售导入-${suffix}`,
      trackingMode: 'QUANTITY', statusTemplate: 'SIMPLE', unit: '台', sortOrder: 0 },
  })
  expect(category.ok()).toBeTruthy()
  const categoryBody = await category.json()
  const warehouse = await page.request.post('/api/ivs/warehouses', {
    headers, data: { code: `E2E-SWH-${suffix.slice(-8)}`, name: `E2E销售仓-${suffix}`, type: 'MAIN' },
  })
  expect(warehouse.ok()).toBeTruthy()
  const warehouseBody = await warehouse.json()
  const product = await page.request.post('/api/ivs/products', {
    headers, data: { name: productName, series, categoryId: categoryBody.id, unit: '台',
      minPrice: 100000, purchasePriceRef: 90000, salePriceGuide: 120000 },
  })
  expect(product.ok()).toBeTruthy()
  const csv = [
    '销售订单编号,客户名称,仓库,车系,数量,成交单价,VIN/SN,备注',
    `${orderNo},${customerName},E2E销售仓-${suffix},${series},1,120000,,E2E车系导入`,
  ].join('\n')
  await page.goto('/sales/orders')
  await page.locator('input[type="file"][accept*=".csv"]').setInputFiles({
    name: `sales-import-${suffix}.csv`, mimeType: 'text/csv', buffer: Buffer.from(csv, 'utf8'),
  })
  await expect(page.getByText('已批量导入 1 张销售订单')).toBeVisible({ timeout: 60000 })
  const created = await page.request.get(`/api/ivs/sales-orders?keyword=${encodeURIComponent(orderNo)}`, { headers })
  expect(created.ok()).toBeTruthy()
  const orders = await created.json()
  expect(orders.some((order: any) => order.externalOrderNo === orderNo
    && order.customerName === customerName)).toBeTruthy()
  const customersResponse = await page.request.get('/api/ivs/customers', { headers })
  expect(customersResponse.ok()).toBeTruthy()
  const customers = await customersResponse.json()
  expect(customers.some((customer: any) => customer.name === customerName)).toBeTruthy()
})
test('新建销售订单显示手工客户自动同步入口', async ({ page }) => {
  await login(page)
  await page.goto('/sales/orders')
  await page.getByRole('button', { name: /^新\s*建\s*销\s*售\s*订\s*单$/ }).click()
  const dialog = page.getByRole('dialog')
  await dialog.getByText('手工输入客户', { exact: true }).click()
  await expect(dialog.getByText('客户名称已存在时自动复用，不存在时自动新增到客户模块。')).toBeVisible()
})
test('整车收货支持VIN搜索且电池库存模块可隐藏', async ({ page }) => {
  await login(page)
  await page.goto('/procurement/receipts')
  await expect(page.getByPlaceholder('搜索 VIN/SN', { exact: true })).toBeVisible()
  await page.goto('/procurement/battery-receipts')
  const batteryHeaders = page.locator('.ant-table-thead')
  for (const title of ['电池箱制造商', '电池包制造商', '电池能量', '电池 SN', '采购单价', '收货仓库', 'B-BOX', '状态']) {
    await expect(batteryHeaders.getByText(title, { exact: true })).toBeVisible()
  }

  await page.getByRole('button', { name: /系统管理员/ }).click()
  await page.getByText('模块显示设置', { exact: true }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('模块显示设置', { exact: true })).toBeVisible()
  for (const title of ['电池库存查询', '电池 SN 库存', '电池库存台账', '电池库存锁定']) {
    await expect(dialog.getByText(title, { exact: true })).toBeVisible()
  }
})
test('普通用户可查看版本更新内容', async ({ page }) => {
  await login(page)
  const token = await page.evaluate(() => localStorage.getItem('ivs_token'))
  const username = `upd_${Date.now()}`
  const created = await page.request.post('/api/platform/users', {
    headers: { Authorization: `Bearer ${token}` },
    data: {
      username, displayName: '版本查看测试用户', password: 'Update12345',
      dataScope: 'SELF', roles: ['SALES'],
    },
  })
  expect(created.ok()).toBeTruthy()

  await page.evaluate(() => localStorage.clear())
  await page.goto('/login')
  await page.getByPlaceholder('请输入用户名').fill(username)
  await page.getByPlaceholder('请输入密码').fill('Update12345')
  await page.getByRole('button', { name: '登 录', exact: true }).click()
  await expect(page).toHaveURL(/\/dashboard$/, { timeout: 30000 })

  await page.goto('/system/update')
  await expect(page).toHaveURL(/\/system\/update$/)
  await expect(page.getByText('在线检查更新', { exact: true })).toBeVisible()
  await expect(page.getByText('当前版本', { exact: true })).toBeVisible()
  await expect(page.getByText('线上最新版本', { exact: true })).toBeVisible()
})
test('全站表格分页支持10条20条50条选择', async ({ page }) => {
  await login(page)
  await page.goto('/masterdata/products')
  const pagination = page.locator('.ant-pagination-options')
  await expect(pagination).toBeVisible()
  await pagination.locator('.ant-select').click()
  const options = page.locator('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option-content')
  await expect(options).toContainText(['10 / page', '20 / page', '50 / page'])
  await expect(pagination.locator('.ant-select-selection-item')).toContainText('10 / page')
})
test('政策红字发票按 VIN/SN 冲减应付入口可用', async ({ page }) => {
  await login(page)
  await page.goto('/procurement/red-invoices')
  await expect(page.getByPlaceholder('搜索 VIN/SN', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: /^登\s*记\s*返\s*利\s*红\s*字$/ }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('VIN/SN（输入部分号码匹配已确认申报）', { exact: true })).toBeVisible()
  await expect(dialog.getByText('红字金额（手工输入）', { exact: true })).toBeVisible()
  await expect(dialog.getByText('关联申报单（按 VIN/SN 自动关联）', { exact: true })).toBeVisible()
  await page.goto('/procurement/offsets')
  await expect(page.getByText('政策红字返利合计', { exact: true })).toBeVisible()
  await expect(page.getByText('政策返利红字发票', { exact: true })).toBeVisible()
})

test('政策草稿支持编辑并按月度季度半年年度选择周期', async ({ page }) => {
  await login(page)
  const token = await page.evaluate(() => localStorage.getItem('ivs_token'))
  const name = `E2E-政策-${Date.now()}`
  const today = new Date()
  const from = today.toISOString().slice(0, 10)
  const to = new Date(today.getTime() + 30 * 86400000).toISOString().slice(0, 10)
  const created = await page.request.post('/api/ivs/policies', {
    headers: { Authorization: `Bearer ${token}` },
    data: {
      name, policyType: 'PHASE_SUBSIDY', benefitType: 'AMOUNT', benefitValue: 1000,
      effFrom: from, effTo: to, referenceDateType: 'RETAIL_DATE', claimCycle: 'MONTHLY',
      claimCutoffDay: 5, priority: 0, stackingRule: 'ADDITIVE', limitType: 'AMOUNT', totalAmount: 10000,
    },
  })
  expect(created.ok()).toBeTruthy()
  await page.goto('/policy/policies')
  const row = page.getByRole('row').filter({ hasText: name })
  await expect(row).toBeVisible()
  await row.getByRole('button', { name: /^编\s*辑$/ }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('编辑政策草稿', { exact: true })).toBeVisible()
  const cycleItem = dialog.locator('.ant-form-item').filter({ hasText: '申报周期' })
  await cycleItem.locator('.ant-select').click()
  const options = page.locator('.ant-select-dropdown:not(.ant-select-dropdown-hidden) .ant-select-item-option-content')
  await expect(options).toContainText(['月度', '季度', '半年', '年度'])
})
test('实销登记支持同一次选择多个 VIN/SN', async ({ page }) => {
  await login(page)
  await page.goto('/retail/records')
  await page.getByRole('button', { name: /^登\s*记\s*实\s*销$/ }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('一张终端发票对应多台车时可一次选择多个 VIN/SN', { exact: true })).toBeVisible()
  await expect(dialog.locator('.ant-select-multiple')).toBeVisible()
  await expect(dialog.getByPlaceholder('多台车按 VIN/SN 顺序填写，用逗号分隔')).toBeVisible()
})

test('系统健康检查可加载并执行备份恢复验证', async ({ page }) => {
  test.setTimeout(120000)
  await login(page)
  await page.goto('/system/health')

  await expect(page.getByRole('button', { name: '立即备份并验证恢复', exact: true })).toBeVisible()
  await page.getByRole('button', { name: '立即备份并验证恢复', exact: true }).click()
  await expect(page.getByText(/备份完成并已通过恢复验证/)).toBeVisible({ timeout: 90000 })
  await expect(page.getByText('通过', { exact: true })).toBeVisible()
})
