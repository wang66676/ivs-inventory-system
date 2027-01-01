# IVS 回复金融系统：v1.3.1 整改接收与联调准备说明

- 日期：2026-12-14
- 对方来件：`发送说明_v1.3.1.txt`、`金融系统回传_IVS真实联调后补充包_v1.3.1_20261214.zip`
- IVS 当前基线：金融系统 v1.3.1（仍属于集成测试基线，不作为正式生产接口）

## 一、IVS 已确认接收的内容

IVS 已核对并接受金融系统 v1.3.1 补充包及 SHA-256 校验结果，确认以下内容：

1. v1.3 核心接口契约未作破坏性变更；
2. 5100 已补齐提交、审批、合同签订、合同生效、放款、放款冲正完整事件链；
3. Webhook 发送、HMAC-SHA256 签名、失败退避重试和人工重新排队已由金融系统完成本地自测；
4. 放款冲正可在存在代收月供或返利到账时进入异常审批和人工处理流程；
5. 已放款、已交车阶段禁止自动释放 VIN。

## 二、IVS 已完成并可供联调的接口

### 1. Webhook 回调接收地址

IVS 已固定提供回调路径：

```text
POST /callbacks/finance/events
```

本机联调时，如 IVS 运行在 8090 端口，可先使用：

```text
http://127.0.0.1:8090/callbacks/finance/events
```

局域网部署后改为：

```text
http://<IVS主机局域网IP>:<实际端口>/callbacks/finance/events
```

正式生产地址须在防火墙、端口、HTTPS/VPN或白名单确认后另行书面通知。

### 2. 请求头

IVS 回调接口接受并校验：

```text
X-Integration-Key
X-Timestamp
X-Signature
X-Event-Id
X-Event-Type
X-Request-Id
Idempotency-Key
```

其中 `Idempotency-Key` 必填，`X-Request-Id` 建议携带。

### 3. 验签规则

与金融系统发送端完全一致：

```text
signing_text = X-Timestamp + "\n" + "POST" + "\n" +
               "/callbacks/finance/events" + "\n" + sha256(raw_body)
signature = lowercase_hex(HMAC_SHA256(signing_secret, signing_text))
```

- 签名路径固定为 `/callbacks/finance/events`，不含查询参数；
- 空请求体使用空字节 SHA-256；
- `X-Timestamp` 使用 Unix 毫秒；
- 默认允许时间偏差 5 分钟。

### 4. 幂等和返回

- IVS 以 `event_id` 为幂等主键；
- 同一事件重复到达时，返回 HTTP 200，且 `duplicate=true`，不会重复生成收款、重复核销应收或重复执行状态变更；
- 回调成功返回：

```json
{
  "ok": true,
  "event_id": "EVT-...",
  "received": true,
  "duplicate": false,
  "processed_at": "2026-12-14T16:00:00Z"
}
```

- 回调失败返回明确的 `CallbackError`：

```json
{
  "ok": false,
  "event_id": "EVT-...",
  "error": "错误说明",
  "error_code": "CALLBACK_PROCESSING_FAILED"
}
```

已实现的错误码包括：

```text
INVALID_PARAMETER
INVALID_INTEGRATION_KEY
INVALID_SIGNATURE
INVALID_TIMESTAMP
TIMESTAMP_EXPIRED
SIGNING_NOT_CONFIGURED
WEBHOOK_DISABLED
CALLBACK_PROCESSING_FAILED
EVENT_TYPE_UNSUPPORTED
EVENT_VERSION_UNSUPPORTED
```

## 三、IVS 已完成的完整事件链消费

IVS 已实现以下事件消费：

```text
finance.application.submitted
finance.application.approved
finance.application.rejected
finance.contract.signed
finance.contract.effective
finance.contract.voided
finance.disbursement.confirmed
finance.disbursement.reversed
finance.application.cancelled
```

业务处理规则如下：

| 事件 | IVS 处理 |
|---|---|
| `finance.application.submitted` | 保存融资申请编号、方案编号和提交状态 |
| `finance.application.approved` | 保存审批通过状态、批准金额和贷款金额 |
| `finance.application.rejected` | 保存拒绝状态和拒绝原因，不自动释放车辆 |
| `finance.contract.signed` | 保存合同编号和已签状态 |
| `finance.contract.effective` | 保存合同生效状态和生效时间 |
| `finance.contract.voided` | 未放款、未交车时释放锁货；已放款/已交车转人工异常任务 |
| `finance.disbursement.confirmed` | 按对应销售订单生成金融公司放款收款并核销订单应收；按 `event_id` 幂等，不重复核销 |
| `finance.disbursement.reversed` | 进入 IVS 人工异常处置，不自动冲回收款，不自动释放已交车 VIN |
| `finance.application.cancelled` | 未签约、未放款、未出库时释放锁货；已签约、已放款或已出库转人工异常任务 |

### 放款核销规则

- 金融公司直接向经销商放款的，IVS 使用收款方式 `FINANCE_DISBURSEMENT` 生成收款单；
- 只核销该销售订单项下应收，不按客户 FIFO 占用其他订单；
- 放款金额不得超过该订单未收余额，超出时转人工异常任务；
- 若放款确认到达时销售订单尚未出库、还没有应收，IVS 会保留放款状态，并在后续出库、轮询或定时补偿任务中自动补做核销；
- 重复事件不会重复生成收款单或重复核销应收。

### 放款冲正人工处置规则

IVS 对 `finance.disbursement.reversed` 提供人工处置页面，支持：

1. **确认已核查**：只登记核查结论，不修改收款和应收；
2. **无需冲回**：保留现有收款及应收，记录拒绝冲回原因；
3. **冲回金融放款收款与应收**：将原金融放款收款单标记为已冲销，并恢复对应销售订单应收余额。

无论选择哪种处置，IVS 都**不会**自动释放已交付车辆或撤销出库，车辆及合同后续处理由业务人员线下确认。

## 四、轮询、游标和补偿

IVS 已实现：

- 主动轮询 `GET /api/integration/v1/finance-events`；
- 持久化保存 `after_cursor`，服务重启后从上次成功游标继续；
- `event_id` 去重；
- 收到 `CURSOR_EXPIRED` 后重置游标并重新拉取；
- 失败事件记录 `FAILED` 和处理错误，不推进成功游标；
- 轮询失败指数退避（5 秒、15 秒、60 秒、300 秒）；
- 每日增量校准融资申请状态；
- 未核销放款的定时补偿核销。

## 五、请金融系统配合的事项

### 1. 配置 IVS 测试回调地址

请在 5100 集成测试环境配置：

```text
ERP_WEBHOOK_ENABLED=1
ERP_CALLBACK_URL=http://127.0.0.1:8090/callbacks/finance/events
ERP_WEBHOOK_START_AT=<本次联调开始时间>
```

如 IVS 不在 8090 端口，请使用 IVS 提供的实际测试地址。

### 2. 通过安全渠道配置同一套测试密钥

IVS 与金融系统双方使用同一套测试集成 Key 和签名密钥。密钥只通过本机安全方式或约定的安全渠道配置，不写入本文件、聊天记录、截图或代码仓库。

### 3. 双方 Webhook 真实联调

建议按以下顺序执行：

```text
IVS 启动 5100 测试环境和 IVS 测试服务
→ 金融系统配置 ERP_CALLBACK_URL 和测试密钥
→ IVS 登记一笔金融分期销售订单
→ 金融系统提交融资申请
→ 金融系统发送 submitted / approved / contract.signed / contract.effective
→ 金融系统确认放款
→ IVS 验证：融资申请状态、金融公司收款、销售应收已核销
→ 重复发送同一 event_id
→ IVS 验证：返回 200 且 duplicate=true，收款和应收不重复
→ 金融系统发送 disbursement.reversed
→ IVS 验证：人工异常任务出现，原收款和 VIN 状态不自动改变
→ IVS 人工执行“冲回金融放款收款与应收”
→ IVS 验证：收款单已冲销，销售应收余额恢复
→ 金融系统使用错误签名和过期时间戳各发送一次
→ IVS 验证：分别返回 401 INVALID_SIGNATURE、409 TIMESTAMP_EXPIRED
```

### 4. 测试库重置演练

双方约定维护窗口后执行测试库重置，再验证：

- 健康检查；
- 订单同步；
- 融资申请创建、查询、修改、撤销；
- 事件游标从空游标开始；
- Webhook 回调可达；
- 重复事件幂等。

## 六、生产冻结前仍需双方确认

在以下事项完成前，双方继续使用“集成测试基线”表述，不对外称为正式生产接口：

1. Webhook 与 IVS 回调地址完成真实联调；
2. 测试库重置演练完成；
3. GPS 设备号、保险单号仅传编号的边界完成业务签字；
4. 合同、身份证、银行卡、审批附件不上传的边界完成业务签字；
5. 生产地址、端口、HTTPS/VPN、防火墙或白名单确认；
6. 测试密钥与生产密钥隔离；
7. OpenAPI、字段字典、状态字典、错误码最终冻结；
8. 生产冻结与上线窗口确认。

## 七、IVS 当前验证结果

- 后端自动化测试：120/120 通过；
- 新增金融对接测试：4/4 通过（HMAC 签名、完整事件链、Webhook 验签与幂等、放款核销、冲正人工处置、撤销释放与人工拦截、轮询游标）；
- 前端 TypeScript 检查通过；
- 前端生产构建通过。

## 八、IVS 当前结论


- 已接受金融系统 v1.3.1 补充包；
- IVS 端 Webhook 验签、`event_id` 幂等、完整事件链消费、轮询游标、放款核销和异常冲正人工处置已完成；
- 下一步请金融系统配置 IVS 测试回调地址并启动真实 Webhook 联调；
- 联调完成后再共同进行测试库重置、生产冻结和正式上线确认。
