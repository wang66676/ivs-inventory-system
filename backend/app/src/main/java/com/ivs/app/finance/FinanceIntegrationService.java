package com.ivs.app.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ivs.masterdata.partner.Customer;
import com.ivs.masterdata.partner.CustomerRepository;
import com.ivs.masterdata.product.Product;
import com.ivs.masterdata.product.ProductRepository;
import com.ivs.masterdata.serial.ProductSerial;
import com.ivs.masterdata.serial.ProductSerialService;
import com.ivs.sales.order.PaymentMode;
import com.ivs.sales.order.SalesOrder;
import com.ivs.sales.order.SalesOrderApplicationService;
import com.ivs.sales.order.SalesOrderLine;
import com.ivs.sales.order.SalesOrderLineRepository;
import com.ivs.sales.order.SalesOrderRepository;
import com.ivs.sales.order.SalesOrderStatus;
import com.ivs.sales.order.api.SalesApi;
import com.ivs.sales.settlement.ReceiptApplicationService;
import com.ivs.shared.error.ConflictException;
import com.ivs.shared.error.NotFoundException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 金融分期集成编排：融资申请、Webhook 验签结果消费、轮询游标、放款核销与人工异常任务。
 *
 * <p>跨模块动作只在 app 层编排；销售模块通过公开 service/port 提供应收核销和锁货释放能力。</p>
 */
@Service
public class FinanceIntegrationService {
    public static final String WEBHOOK_PATH = "/callbacks/finance/events";
    private static final String CURSOR_KEY = "FINANCE_EVENTS";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> EVENT_TYPES = Set.of(
            "finance.application.submitted",
            "finance.application.approved",
            "finance.application.rejected",
            "finance.contract.signed",
            "finance.contract.effective",
            "finance.contract.voided",
            "finance.disbursement.confirmed",
            "finance.disbursement.reversed",
            "finance.application.cancelled"
    );

    private final FinanceIntegrationProperties properties;
    private final FinanceApiClient client;
    private final FinanceApplicationLinkRepository linkRepository;
    private final FinanceInboundEventRepository eventRepository;
    private final FinanceIntegrationCursorRepository cursorRepository;
    private final FinanceExceptionTaskRepository exceptionRepository;
    private final SalesOrderRepository orderRepository;
    private final SalesOrderLineRepository orderLineRepository;
    private final SalesOrderApplicationService orderService;
    private final ReceiptApplicationService receiptService;
    private final ProductSerialService serialService;
    private final CustomerRepository customerRepository;
    private final ProductRepository productRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate failedTx;
    private volatile int consecutiveFailures;
    private volatile long nextAttemptEpochMs;

    public FinanceIntegrationService(FinanceIntegrationProperties properties, FinanceApiClient client,
                                     FinanceApplicationLinkRepository linkRepository,
                                     FinanceInboundEventRepository eventRepository,
                                     FinanceIntegrationCursorRepository cursorRepository,
                                     FinanceExceptionTaskRepository exceptionRepository,
                                     SalesOrderRepository orderRepository,
                                     SalesOrderLineRepository orderLineRepository,
                                     SalesOrderApplicationService orderService,
                                     ReceiptApplicationService receiptService,
                                     ProductSerialService serialService,
                                     CustomerRepository customerRepository,
                                     ProductRepository productRepository,
                                     ObjectMapper objectMapper,
                                     PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.client = client;
        this.linkRepository = linkRepository;
        this.eventRepository = eventRepository;
        this.cursorRepository = cursorRepository;
        this.exceptionRepository = exceptionRepository;
        this.orderRepository = orderRepository;
        this.orderLineRepository = orderLineRepository;
        this.orderService = orderService;
        this.receiptService = receiptService;
        this.serialService = serialService;
        this.customerRepository = customerRepository;
        this.productRepository = productRepository;
        this.objectMapper = objectMapper;
        this.writeTx = new TransactionTemplate(transactionManager);
        this.failedTx = new TransactionTemplate(transactionManager);
        this.failedTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public List<FinanceApi.FinanceApplicationView> listApplications() {
        return linkRepository.findAllByOrderByCreatedAtDesc().stream().map(this::toView).toList();
    }

    public FinanceApi.FinanceApplicationView getApplication(UUID id) {
        return toView(findLink(id));
    }

    /** 将已确认的金融分期销售订单提交金融系统，重复提交使用稳定幂等键。 */
    public FinanceApi.FinanceApplicationView submitApplication(FinanceApi.SubmitFinanceApplicationCommand command) {
        requireConfigured();
        if (command == null || command.salesOrderId() == null || command.serialId() == null) {
            throw new ConflictException("FINANCE_APPLICATION_INVALID", "请选择销售订单和 VIN/SN");
        }
        SalesOrder order = orderRepository.findById(command.salesOrderId())
                .orElseThrow(() -> new NotFoundException("销售订单", command.salesOrderId()));
        if (order.getStatus() != SalesOrderStatus.CONFIRMED
                && order.getStatus() != SalesOrderStatus.PARTIALLY_DELIVERED
                && order.getStatus() != SalesOrderStatus.DELIVERED) {
            throw new ConflictException("FINANCE_ORDER_STATUS_INVALID", "只有已确认且未取消的销售订单可以提交融资申请");
        }
        if (order.getPaymentMode() != PaymentMode.FINANCE) {
            throw new ConflictException("FINANCE_PAYMENT_MODE_REQUIRED", "请先将销售订单结算方式设置为金融分期（金融公司放款）");
        }
        SalesOrderLine orderLine = findOrderLine(order.getId(), command.serialId());
        ProductSerial serial = serialService.find(command.serialId());
        Product product = productRepository.findById(orderLine.getProductId())
                .orElseThrow(() -> new NotFoundException("商品", orderLine.getProductId()));
        Customer customer = customerRepository.findById(order.getCustomerId())
                .orElseThrow(() -> new NotFoundException("客户", order.getCustomerId()));
        String financeOrderNo = displayOrderNo(order);
        String vin = serial.getSerialNo();
        FinanceApplicationLink existing = linkRepository.findBySalesOrderIdAndVin(order.getId(), vin).orElse(null);
        if (existing != null && existing.getApplicationNo() != null
                && !"sync_failed".equals(existing.getApplicationStatus())) {
            return toView(existing);
        }
        BigDecimal salePrice = money(orderLine.getUnitPrice());
        BigDecimal downPayment = money(command.downPayment() == null ? BigDecimal.ZERO : command.downPayment());
        BigDecimal loanAmount = command.loanAmount() == null ? salePrice.subtract(downPayment) : money(command.loanAmount());
        validateLoanRequest(salePrice, downPayment, loanAmount, command.termMonths(), command.nominalRate());
        String companyCode = required(command.financeCompanyCode(), "金融公司编码");
        String productCode = required(command.financeProductCode(), "金融产品编码");
        String loanType = normalizeLoanType(command.loanType(), customer);
        String repaymentMode = normalizeRepaymentMode(command.repaymentMode());
        BigDecimal nominalRate = command.nominalRate() == null ? BigDecimal.ZERO : command.nominalRate();
        BigDecimal customerRebate = money(command.customerRebateAmount() == null ? BigDecimal.ZERO : command.customerRebateAmount());
        String feesJson = writeJson(command.fees() == null ? List.of() : command.fees());
        String remark = normalize(command.remark());

        FinanceApplicationLink link = existing == null
                ? FinanceApplicationLink.create(order.getId(), financeOrderNo, orderLine.getId(), serial.getId(),
                        customer.getId(), financeOrderNo, properties.getStoreCode(), companyCode,
                        normalize(command.financeCompanyName()), productCode, normalize(command.financeProductName()),
                        salePrice, downPayment, loanAmount, command.termMonths(), loanType, nominalRate,
                        customerRebate, repaymentMode, feesJson, command.gpsDeviceNo(), command.insurancePolicyNo(), remark)
                : existing;
        if (link.getVin() == null) link.setVin(vin);
        if (existing != null) {
            link.updateRequest(orderLine.getId(), serial.getId(), financeOrderNo, companyCode,
                    normalize(command.financeCompanyName()), productCode, normalize(command.financeProductName()),
                    salePrice, downPayment, loanAmount, command.termMonths(), loanType, nominalRate,
                    customerRebate, repaymentMode, feesJson, command.gpsDeviceNo(), command.insurancePolicyNo(), remark);
        }
        link.markSubmitting();
        link = linkRepository.saveAndFlush(link);
        try {
            Map<String, Object> syncPayload = syncOrderPayload(order, customer, serial, product, salePrice);
            client.syncOrder(syncPayload, "IVS-FIN-SYNC-" + link.getId());
            Map<String, Object> createPayload = createApplicationPayload(link);
            JsonNode data = client.createApplication(createPayload, "IVS-FIN-APP-" + link.getId());
            link.applyCreated(text(data, "application_no"), text(data, "scheme_no"),
                    text(data, "application_status", "status"), integer(data, "version"));
            link.setSyncError(null);
            link = linkRepository.saveAndFlush(link);
            return toView(link);
        } catch (RuntimeException exception) {
            link.markSyncFailed(exception.getMessage());
            linkRepository.save(link);
            throw exception;
        }
    }

    /** 主动向金融系统刷新申请状态；放款成功后也会补做订单应收核销。 */
    public FinanceApi.FinanceApplicationView refreshApplication(UUID id) {
        requireConfigured();
        FinanceApplicationLink link = findLink(id);
        if (link.getApplicationNo() == null || link.getApplicationNo().isBlank()) {
            throw new ConflictException("FINANCE_APPLICATION_NOT_SUBMITTED", "该融资申请尚未获得金融系统申请编号");
        }
        JsonNode data = client.getApplication(link.getApplicationNo());
        FinanceApi.FinanceApplicationView result = writeTx.execute(status -> {
            FinanceApplicationLink current = findLink(id);
            applySnapshot(current, data);
            linkRepository.save(current);
            settleDisbursement(current);
            return toView(current);
        });
        return result == null ? toView(link) : result;
    }

    public FinanceApi.FinanceApplicationView updateApplication(UUID id,
                                                               FinanceApi.UpdateFinanceApplicationCommand command) {
        requireConfigured();
        FinanceApplicationLink link = findLink(id);
        if (link.getApplicationNo() == null || link.getApplicationNo().isBlank()) {
            throw new ConflictException("FINANCE_APPLICATION_NOT_SUBMITTED", "尚未提交金融系统，请重新提交");
        }
        String status = String.valueOf(link.getApplicationStatus()).toLowerCase();
        if (Set.of("disbursed", "reversed", "cancelled", "voided").contains(status)) {
            throw new ConflictException("APPLICATION_STATUS_LOCKED", "当前融资状态不允许修改");
        }
        BigDecimal salePrice = link.getSalePrice();
        BigDecimal downPayment = command.downPayment() == null ? link.getDownPayment() : money(command.downPayment());
        BigDecimal loanAmount = command.loanAmount() == null ? link.getLoanAmount() : money(command.loanAmount());
        int termMonths = command.termMonths() <= 0 ? link.getTermMonths() : command.termMonths();
        BigDecimal nominalRate = command.nominalRate() == null ? link.getNominalRate() : command.nominalRate();
        validateLoanRequest(salePrice, downPayment, loanAmount, termMonths, nominalRate);
        String changeReason = normalize(command.changeReason());
        BigDecimal oldLoan = link.getLoanAmount() == null ? link.getRequestedAmount() : link.getLoanAmount();
        boolean amountChanged = downPayment.compareTo(link.getDownPayment()) != 0
                || loanAmount.compareTo(oldLoan) != 0
                || termMonths != link.getTermMonths()
                || nominalRate.compareTo(link.getNominalRate()) != 0;
        if (amountChanged && changeReason == null) {
            throw new ConflictException("CHANGE_REASON_REQUIRED", "修改金额、期限或利率时必须填写变更原因");
        }
        Customer customer = customerRepository.findById(link.getCustomerId()).orElse(null);
        String loanType = normalizeLoanType(command.loanType(), customer);
        String repaymentMode = normalizeRepaymentMode(command.repaymentMode());
        BigDecimal customerRebate = command.customerRebateAmount() == null
                ? link.getCustomerRebateAmount() : money(command.customerRebateAmount());
        String feesJson = writeJson(command.fees() == null ? List.of() : command.fees());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("down_payment", downPayment);
        payload.put("loan_amount", loanAmount);
        payload.put("term_months", termMonths);
        payload.put("loan_type", loanType);
        payload.put("nominal_rate", nominalRate);
        payload.put("customer_rebate_amount", customerRebate);
        payload.put("repayment_mode", repaymentMode);
        payload.put("fees", command.fees() == null ? List.of() : command.fees());
        putIfPresent(payload, "finance_company_code", normalize(command.financeCompanyCode()));
        putIfPresent(payload, "finance_product_code", normalize(command.financeProductCode()));
        putIfPresent(payload, "gps_device_no", normalize(command.gpsDeviceNo()));
        putIfPresent(payload, "insurance_policy_no", normalize(command.insurancePolicyNo()));
        putIfPresent(payload, "remark", normalize(command.remark()));
        putIfPresent(payload, "change_reason", changeReason);
        client.updateApplication(link.getApplicationNo(), payload,
                "IVS-FIN-UPD-" + link.getId() + "-" + System.currentTimeMillis());
        JsonNode data = client.getApplication(link.getApplicationNo());
        FinanceApi.FinanceApplicationView view = writeTx.execute(statusTx -> {
            FinanceApplicationLink current = findLink(id);
            current.updateRequest(current.getSalesOrderLineId(), current.getSerialId(), current.getFinanceOrderNo(),
                    command.financeCompanyCode() == null ? current.getFinanceCompanyCode() : command.financeCompanyCode(),
                    command.financeCompanyName() == null ? current.getFinanceCompanyName() : command.financeCompanyName(),
                    command.financeProductCode() == null ? current.getFinanceProductCode() : command.financeProductCode(),
                    command.financeProductName() == null ? current.getFinanceProductName() : command.financeProductName(),
                    salePrice, downPayment, loanAmount, termMonths, loanType, nominalRate, customerRebate,
                    repaymentMode, feesJson, command.gpsDeviceNo() == null ? current.getGpsDeviceNo() : command.gpsDeviceNo(),
                    command.insurancePolicyNo() == null ? current.getInsurancePolicyNo() : command.insurancePolicyNo(),
                    command.remark() == null ? current.getRemark() : command.remark());
            applySnapshot(current, data);
            linkRepository.save(current);
            settleDisbursement(current);
            return toView(current);
        });
        return view == null ? toView(link) : view;
    }

    public FinanceApi.FinanceApplicationView cancelApplication(UUID id,
                                                               FinanceApi.CancelFinanceApplicationCommand command) {
        requireConfigured();
        FinanceApplicationLink link = findLink(id);
        String reason = required(command == null ? null : command.reason(), "撤销原因");
        SalesOrder order = orderRepository.findById(link.getSalesOrderId()).orElse(null);
        if ("disbursed".equalsIgnoreCase(link.getDisbursementStatus()) || link.getDisbursementReceiptId() != null
                || (order != null && isDelivered(order))) {
            throw new ConflictException("APPLICATION_CANNOT_CANCEL",
                    "已放款或已交车订单不能直接撤销融资申请，请走放款冲正/人工处理");
        }
        if (link.getApplicationNo() == null || link.getApplicationNo().isBlank()) {
            FinanceApi.FinanceApplicationView view = writeTx.execute(status -> {
                FinanceApplicationLink current = findLink(id);
                current.applyCancellation("cancelled", reason, Instant.now(), null);
                linkRepository.save(current);
                releaseOrderLockIfAllowed(current, null, "finance_application.cancelled", null);
                return toView(current);
            });
            return view == null ? toView(link) : view;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cancel_reason", reason);
        putIfPresent(payload, "requested_by", normalize(command.requestedBy()));
        putIfPresent(payload, "remark", normalize(command.remark()));
        client.cancelApplication(link.getApplicationNo(), payload,
                "IVS-FIN-CANCEL-" + link.getId() + "-" + Math.abs(reason.hashCode()));
        JsonNode data = client.getApplication(link.getApplicationNo());
        FinanceApi.FinanceApplicationView view = writeTx.execute(status -> {
            FinanceApplicationLink current = findLink(id);
            applySnapshot(current, data);
            if (current.getCancellationStatus() == null) {
                current.applyCancellation("cancelled", reason, Instant.now(), null);
            }
            linkRepository.save(current);
            return toView(current);
        });
        return view == null ? toView(link) : view;
    }

    public FinanceApi.FinanceIntegrationStatusView status() {
        FinanceIntegrationCursor cursor = cursorRepository.findById(CURSOR_KEY).orElse(null);
        long open = exceptionRepository.findByStatusOrderByCreatedAtDesc("OPEN").size();
        long pending = linkRepository.findByDisbursementStatusAndDisbursementReceiptIdIsNull("disbursed").size();
        return new FinanceApi.FinanceIntegrationStatusView(properties.isConfigured(), properties.isEnabled(),
                properties.isPollEnabled(), properties.isWebhookEnabled(), properties.getBaseUrl(),
                properties.getStoreCode(), WEBHOOK_PATH,
                cursor == null ? null : cursor.getCursorValue(),
                cursor == null ? null : cursor.getUpdatedAt(),
                open, pending, consecutiveFailures);
    }

    public List<FinanceApi.FinanceEventView> listEvents() {
        return eventRepository.findAllByOrderByReceivedAtDesc().stream()
                .map(FinanceApi.FinanceEventView::from).toList();
    }

    public List<FinanceApi.FinanceExceptionView> listExceptions(String status) {
        List<FinanceExceptionTask> tasks = status == null || status.isBlank()
                ? exceptionRepository.findAllByOrderByCreatedAtDesc()
                : exceptionRepository.findByStatusOrderByCreatedAtDesc(status.trim().toUpperCase());
        return tasks.stream().map(FinanceApi.FinanceExceptionView::from).toList();
    }

    public FinanceApi.FinanceExceptionView resolveException(UUID id, FinanceApi.ResolveExceptionCommand command,
                                                            UUID operatorId) {
        String action = command == null || command.action() == null ? "" : command.action().trim().toUpperCase();
        String remark = command == null ? null : normalize(command.remark());
        if (!Set.of("ACKNOWLEDGE", "REJECT", "REVERSE_RECEIPT").contains(action)) {
            throw new ConflictException("FINANCE_EXCEPTION_ACTION_INVALID",
                    "处置动作仅支持：确认、拒绝、冲回金融放款收款");
        }
        if ("REVERSE_RECEIPT".equals(action) && (remark == null || remark.length() < 2)) {
            throw new ConflictException("FINANCE_EXCEPTION_REMARK_REQUIRED", "冲回金融放款收款时必须填写处置说明");
        }
        FinanceApi.FinanceExceptionView view = writeTx.execute(status -> {
            FinanceExceptionTask task = exceptionRepository.findByIdForUpdate(id)
                    .orElseThrow(() -> new NotFoundException("金融异常任务", id));
            if (!"OPEN".equals(task.getStatus())) {
                throw new ConflictException("FINANCE_EXCEPTION_ALREADY_RESOLVED", "该异常任务已处置");
            }
            if ("REVERSE_RECEIPT".equals(action)) {
                FinanceApplicationLink link = task.getApplicationId() == null ? null
                        : linkRepository.findById(task.getApplicationId()).orElse(null);
                if (link == null || link.getDisbursementReceiptId() == null) {
                    throw new ConflictException("FINANCE_RECEIPT_NOT_FOUND",
                            "该异常没有可冲回的金融放款收款记录");
                }
                receiptService.reverseFinanceReceipt(link.getDisbursementReceiptId(), remark);
                link.setSyncError(null);
                linkRepository.save(link);
            }
            String nextStatus = "REJECT".equals(action) ? "REJECTED" : "RESOLVED";
            task.resolve(nextStatus, action, remark, operatorId);
            exceptionRepository.save(task);
            return FinanceApi.FinanceExceptionView.from(task);
        });
        return view;
    }

    public FinanceApi.FinancePollResultView pollOnce() {
        requireConfigured();
        String cursor = currentCursor();
        int fetched = 0, processed = 0, duplicates = 0, failed = 0;
        boolean hasMore = false;
        String error = null;
        for (int batch = 0; batch < 50; batch++) {
            JsonNode data;
            try {
                data = client.getEvents(cursor, properties.getEventLimit());
            } catch (ConflictException exception) {
                if ("CURSOR_EXPIRED".equals(exception.code())) {
                    resetCursor();
                    cursor = null;
                    continue;
                }
                error = exception.getMessage();
                failed++;
                break;
            } catch (RuntimeException exception) {
                error = exception.getMessage();
                failed++;
                break;
            }
            JsonNode items = data.path("items");
            hasMore = data.path("has_more").asBoolean(false);
            if (!items.isArray() || items.isEmpty()) break;
            boolean pageFailed = false;
            for (JsonNode item : items) {
                fetched++;
                try {
                    ProcessOutcome outcome = processEvent(item, writeJson(item), "POLL");
                    if (outcome.duplicate()) duplicates++; else processed++;
                    cursor = outcome.eventId();
                    saveCursor(cursor);
                } catch (RuntimeException exception) {
                    failed++;
                    error = exception.getMessage();
                    pageFailed = true;
                    break;
                }
            }
            if (pageFailed || !hasMore) break;
        }
        return new FinanceApi.FinancePollResultView(fetched, processed, duplicates, failed, cursor, hasMore, error);
    }

    @Scheduled(fixedDelayString = "${ivs.finance.integration.poll-interval-ms:60000}",
            initialDelayString = "${ivs.finance.integration.initial-delay-ms:15000}")
    public void scheduledPoll() {
        if (!properties.isConfigured() || !properties.isPollEnabled()) return;
        long now = System.currentTimeMillis();
        if (now < nextAttemptEpochMs) return;
        try {
            FinanceApi.FinancePollResultView result = pollOnce();
            if (result.failed() > 0) {
                consecutiveFailures++;
                nextAttemptEpochMs = now + backoffMillis(consecutiveFailures);
            } else {
                consecutiveFailures = 0;
                nextAttemptEpochMs = 0;
                settlePendingDisbursements();
            }
        } catch (RuntimeException exception) {
            consecutiveFailures++;
            nextAttemptEpochMs = now + backoffMillis(consecutiveFailures);
        }
    }

    @Scheduled(fixedDelayString = "${ivs.finance.integration.poll-interval-ms:60000}",
            initialDelayString = "${ivs.finance.integration.initial-delay-ms:15000}")
    public void scheduledPendingSettlement() {
        if (!properties.isConfigured()) return;
        settlePendingDisbursements();
    }

    @Scheduled(cron = "${ivs.finance.integration.reconcile-cron:0 15 2 * * *}")
    public void scheduledReconcile() {
        if (!properties.isConfigured()) return;
        try {
            reconcileApplications();
        } catch (RuntimeException ignored) {
            // 每日校准失败不终止服务，下一次调度继续尝试。
        }
    }

    public FinanceApi.FinancePollResultView reconcileApplications() {
        requireConfigured();
        int fetched = 0, processed = 0, failed = 0;
        String cursor = null;
        boolean hasMore = true;
        String error = null;
        Instant since = Instant.now().minus(Duration.ofDays(1));
        for (int batch = 0; batch < 20 && hasMore; batch++) {
            JsonNode data;
            try {
                data = client.listApplications(null, since.toString(), cursor, properties.getEventLimit());
            } catch (RuntimeException exception) {
                return new FinanceApi.FinancePollResultView(fetched, processed, 0, failed + 1, cursor, false,
                        exception.getMessage());
            }
            JsonNode items = data.path("items");
            hasMore = data.path("has_more").asBoolean(false);
            if (!items.isArray() || items.isEmpty()) break;
            for (JsonNode item : items) {
                fetched++;
                try {
                    String applicationNo = text(item, "application_no");
                    FinanceApplicationLink link = applicationNo == null ? null
                            : linkRepository.findByApplicationNo(applicationNo).orElse(null);
                    if (link == null) continue;
                    writeTx.executeWithoutResult(status -> {
                        FinanceApplicationLink current = findLink(link.getId());
                        applySnapshot(current, item);
                        linkRepository.save(current);
                        settleDisbursement(current);
                    });
                    processed++;
                } catch (RuntimeException exception) {
                    failed++;
                    error = exception.getMessage();
                }
            }
            cursor = text(data, "next_cursor");
            if (cursor == null) break;
        }
        settlePendingDisbursements();
        return new FinanceApi.FinancePollResultView(fetched, processed, 0, failed, cursor, hasMore, error);
    }

    public void settlePendingDisbursements() {
        if (!properties.isConfigured()) return;
        for (FinanceApplicationLink candidate : linkRepository
                .findByDisbursementStatusAndDisbursementReceiptIdIsNull("disbursed")) {
            try {
                writeTx.executeWithoutResult(status -> {
                    FinanceApplicationLink link = findLink(candidate.getId());
                    settleDisbursement(link);
                    linkRepository.save(link);
                });
            } catch (RuntimeException ignored) {
                // 单笔异常不影响其他订单；后续轮询或人工任务继续处理。
            }
        }
    }

    /** Webhook 回调总入口：验签通过后调用，重复 event_id 返回成功但不重复处理业务。 */
    public synchronized FinanceApi.FinanceCallbackAck handleCallback(JsonNode event, String rawBody) {
        if (!properties.isConfigured()) {
            throw new FinanceCallbackException(text(event, "event_id"), "SIGNING_NOT_CONFIGURED",
                    "进销存尚未配置金融接口签名密钥", 500);
        }
        if (!properties.isWebhookEnabled()) {
            throw new FinanceCallbackException(text(event, "event_id"), "WEBHOOK_DISABLED",
                    "进销存已关闭金融 Webhook 接收", 503);
        }
        EventMeta meta = validateEvent(event);
        ProcessOutcome outcome;
        try {
            outcome = processEvent(event, rawBody == null ? writeJson(event) : rawBody, "WEBHOOK");
        } catch (FinanceCallbackException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new FinanceCallbackException(meta.eventId(), "CALLBACK_PROCESSING_FAILED",
                    messageOf(exception), 500);
        }
        return new FinanceApi.FinanceCallbackAck(true, meta.eventId(), true, outcome.duplicate(), outcome.processedAt());
    }

    public void verifyWebhookRequest(String integrationKey, String timestamp, String signature, byte[] rawBody) {
        if (!properties.isConfigured()) {
            throw new FinanceCallbackException(null, "SIGNING_NOT_CONFIGURED", "进销存尚未配置金融接口签名密钥", 503);
        }
        if (integrationKey == null || !integrationKey.equals(properties.getIntegrationKey())) {
            throw new FinanceCallbackException(null, "INVALID_INTEGRATION_KEY", "集成密钥无效", 401);
        }
        if (timestamp == null || timestamp.isBlank()) {
            throw new FinanceCallbackException(null, "INVALID_TIMESTAMP", "缺少 X-Timestamp", 400);
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException exception) {
            throw new FinanceCallbackException(null, "INVALID_TIMESTAMP", "X-Timestamp 必须是 Unix 毫秒时间戳", 400);
        }
        if (Math.abs(System.currentTimeMillis() - ts) > properties.getSignatureMaxSkewMs()) {
            throw new FinanceCallbackException(null, "TIMESTAMP_EXPIRED", "时间戳超出允许偏差，请校准服务器时间", 409);
        }
        if (!FinanceSignature.verify(properties.getSigningSecret(), timestamp.trim(), "POST", WEBHOOK_PATH,
                rawBody, signature)) {
            throw new FinanceCallbackException(null, "INVALID_SIGNATURE", "签名无效", 401);
        }
    }

    public boolean verifyWebhook(String integrationKey, String timestamp, String signature, byte[] rawBody) {
        try {
            verifyWebhookRequest(integrationKey, timestamp, signature, rawBody);
            return true;
        } catch (FinanceCallbackException exception) {
            return false;
        }
    }

    private ProcessOutcome processEvent(JsonNode root, String rawJson, String channel) {
        EventMeta meta = validateEvent(root);
        try {
            ProcessOutcome outcome = writeTx.execute(status -> {
                FinanceInboundEvent event = eventRepository.findByEventId(meta.eventId()).orElse(null);
                boolean duplicate = event != null;
                if (event != null && event.processed()) {
                    return new ProcessOutcome(true, event.getEventId(), event.getProcessedAt());
                }
                if (event == null) {
                    event = FinanceInboundEvent.create(meta.eventId(), meta.eventType(), meta.eventVersion(),
                            meta.occurredAt(), meta.sourceSystem(), meta.storeCode(), meta.orderNo(),
                            meta.applicationNo(), meta.schemeNo(), meta.contractNo(), meta.vin(),
                            meta.eventStatus(), rawJson, channel);
                    event = eventRepository.saveAndFlush(event);
                }
                applyBusinessEvent(meta, root, event, rawJson);
                event.markProcessed();
                eventRepository.save(event);
                return new ProcessOutcome(duplicate, event.getEventId(), event.getProcessedAt());
            });
            if (outcome == null) {
                throw new ConflictException("FINANCE_EVENT_PROCESSING_FAILED", "金融事件未能完成处理");
            }
            return outcome;
        } catch (FinanceCallbackException exception) {
            recordFailedEvent(meta, rawJson, channel, exception.getMessage());
            throw exception;
        } catch (RuntimeException exception) {
            recordFailedEvent(meta, rawJson, channel, messageOf(exception));
            throw new FinanceCallbackException(meta.eventId(), "CALLBACK_PROCESSING_FAILED",
                    messageOf(exception), 500);
        }
    }

    private void recordFailedEvent(EventMeta meta, String rawJson, String channel, String message) {
        try {
            failedTx.executeWithoutResult(status -> {
                FinanceInboundEvent event = eventRepository.findByEventId(meta.eventId()).orElse(null);
                if (event == null) {
                    event = FinanceInboundEvent.create(meta.eventId(), meta.eventType(), meta.eventVersion(),
                            meta.occurredAt(), meta.sourceSystem(), meta.storeCode(), meta.orderNo(),
                            meta.applicationNo(), meta.schemeNo(), meta.contractNo(), meta.vin(),
                            meta.eventStatus(), rawJson, channel);
                }
                event.markFailed(message);
                eventRepository.save(event);
            });
        } catch (RuntimeException ignored) {
            // 记录失败日志本身失败时仍把原错误返回给调用方。
        }
    }

    private void applyBusinessEvent(EventMeta meta, JsonNode root, FinanceInboundEvent inbound, String rawJson) {
        JsonNode payload = root.path("payload");
        FinanceApplicationLink link = resolveLink(meta);
        if (link == null) {
            throw new ConflictException("FINANCE_APPLICATION_NOT_FOUND",
                    "未找到融资申请关联：" + (meta.applicationNo() == null ? meta.orderNo() : meta.applicationNo()));
        }
        if (link.isStaleEvent(meta.eventVersion(), meta.occurredAt())) {
            return;
        }
        if (meta.applicationNo() != null && link.getApplicationNo() == null) link.setApplicationNo(meta.applicationNo());
        if (meta.schemeNo() != null && link.getSchemeNo() == null) link.setSchemeNo(meta.schemeNo());
        link.markEventProcessed(meta.eventId(), meta.eventVersion(), meta.occurredAt());
        switch (meta.eventType()) {
            case "finance.application.submitted" -> link.applyCreated(meta.applicationNo(), meta.schemeNo(),
                    defaultStatus(meta.eventStatus(), "submitted"), meta.eventVersion());
            case "finance.application.approved" -> link.applyApproval(
                    defaultStatus(meta.eventStatus(), "approved"), decimal(payload, "approved_amount"),
                    decimal(payload, "loan_amount"), meta.eventVersion());
            case "finance.application.rejected" -> link.applyRejection(
                    defaultStatus(meta.eventStatus(), "rejected"),
                    firstText(payload, "reject_reason", "rejection_reason", "reason", "remark"), meta.eventVersion());
            case "finance.contract.signed" -> link.applyContract(meta.contractNo(),
                    firstText(payload, "contract_status") == null ? "signed" : firstText(payload, "contract_status"),
                    null, "contract_signed", meta.eventVersion());
            case "finance.contract.effective" -> {
                Instant effectiveAt = parseInstant(firstText(payload, "contract_effective_at"));
                link.applyContract(meta.contractNo(), "effective",
                        effectiveAt == null ? meta.occurredAt() : effectiveAt, "contract_effective", meta.eventVersion());
            }
            case "finance.contract.voided" -> {
                String reason = firstText(payload, "void_reason", "reason", "remark");
                link.applyContractVoided(reason, meta.occurredAt(), meta.eventVersion());
                handleContractEnded(link, meta, rawJson, reason == null ? "金融合同已作废" : reason);
            }
            case "finance.disbursement.confirmed" -> {
                BigDecimal amount = decimal(payload, "disbursed_amount");
                if (amount == null || amount.signum() <= 0) {
                    throw new FinanceCallbackException(meta.eventId(), "INVALID_PARAMETER",
                            "放款确认事件缺少有效放款金额", 400);
                }
                Instant at = parseInstant(firstText(payload, "disbursed_at"));
                String bankSerial = firstText(payload, "bank_serial_no", "bank_serial", "bank_reference", "bank_flow_no");
                link.applyDisbursement("disbursed", amount, at == null ? meta.occurredAt() : at,
                        bankSerial, meta.eventVersion());
                settleDisbursement(link);
            }
            case "finance.disbursement.reversed" -> {
                String reason = firstText(payload, "reversal_reason", "reason", "exception_reason", "remark");
                link.applyDisbursementReversed(reason, meta.occurredAt(), meta.eventVersion());
                ensureException(link, meta.eventId(), meta.eventType(),
                        "金融系统已确认放款冲正，请人工核查是否冲回金融放款收款/应收；系统不会自动释放已交车 VIN",
                        rawJson);
            }
            case "finance.application.cancelled" -> {
                String reason = firstText(payload, "cancel_reason", "reason", "remark");
                link.applyCancellation(defaultStatus(meta.eventStatus(), "cancelled"),
                        reason, meta.occurredAt(), meta.eventVersion());
                handleCancellation(link, meta, rawJson);
            }
            default -> throw new FinanceCallbackException(meta.eventId(), "EVENT_TYPE_UNSUPPORTED",
                    "不支持的事件类型：" + meta.eventType(), 400);
        }
        linkRepository.save(link);
    }

    private void settleDisbursement(FinanceApplicationLink link) {
        if (link.getDisbursementReceiptId() != null || !"disbursed".equalsIgnoreCase(link.getDisbursementStatus())) {
            return;
        }
        SalesOrder order = orderRepository.findById(link.getSalesOrderId()).orElse(null);
        if (order == null) {
            ensureException(link, link.getLastEventId(), "finance.disbursement.confirmed",
                    "放款对应销售订单不存在，请人工核查", null);
            return;
        }
        if (order.getStatus() == SalesOrderStatus.CANCELLED) {
            ensureException(link, link.getLastEventId(), "finance.disbursement.confirmed",
                    "销售订单已取消但收到金融放款，请人工处理退款或恢复订单", null);
            return;
        }
        LocalDate receivedDate = link.getDisbursedAt() == null ? LocalDate.now(BUSINESS_ZONE)
                : link.getDisbursedAt().atZone(BUSINESS_ZONE).toLocalDate();
        String remark = "金融公司放款"
                + (link.getApplicationNo() == null ? "" : " " + link.getApplicationNo())
                + (link.getBankSerialNo() == null ? "" : " 流水号 " + link.getBankSerialNo());
        try {
            Optional<SalesApi.ReceiptView> receipt = receiptService.settleFinanceDisbursement(
                    link.getSalesOrderId(), link.getDisbursedAmount(), receivedDate, remark);
            if (receipt.isPresent()) {
                link.setDisbursementReceiptId(receipt.get().id());
                link.setSyncError(null);
            }
        } catch (ConflictException exception) {
            if ("FINANCE_DISBURSEMENT_EXCEEDS_OUTSTANDING".equals(exception.code())) {
                link.setSyncError(exception.getMessage());
                ensureException(link, link.getLastEventId(), "finance.disbursement.confirmed",
                        exception.getMessage(), null);
            } else {
                throw exception;
            }
        }
    }

    private void handleCancellation(FinanceApplicationLink link, EventMeta meta, String rawJson) {
        SalesOrder order = orderRepository.findById(link.getSalesOrderId()).orElse(null);
        boolean delivered = order != null && isDelivered(order);
        boolean disbursed = "disbursed".equalsIgnoreCase(link.getDisbursementStatus())
                || link.getDisbursementReceiptId() != null;
        boolean contractCommitted = "signed".equalsIgnoreCase(link.getContractStatus())
                || "effective".equalsIgnoreCase(link.getContractStatus());
        if (delivered || disbursed || contractCommitted) {
            ensureException(link, meta.eventId(), meta.eventType(),
                    "融资申请撤销发生在已签约、已放款或已出库阶段，请人工核查是否冲销收款及处理车辆", rawJson);
            return;
        }
        releaseOrderLockIfAllowed(link, meta.eventId(), meta.eventType(), rawJson);
    }

    private void handleContractEnded(FinanceApplicationLink link, EventMeta meta, String rawJson, String reason) {
        SalesOrder order = orderRepository.findById(link.getSalesOrderId()).orElse(null);
        boolean delivered = order != null && isDelivered(order);
        boolean disbursed = "disbursed".equalsIgnoreCase(link.getDisbursementStatus())
                || link.getDisbursementReceiptId() != null;
        if (delivered || disbursed) {
            ensureException(link, meta.eventId(), meta.eventType(),
                    "合同作废发生在已放款或已出库阶段，请人工处理：" + reason, rawJson);
            return;
        }
        releaseOrderLockIfAllowed(link, meta.eventId(), meta.eventType(), rawJson);
    }

    private void releaseOrderLockIfAllowed(FinanceApplicationLink link, String eventId, String eventType,
                                           String payloadJson) {
        try {
            orderService.releaseLockForFinanceCancellation(link.getSalesOrderId(), "金融申请撤销/合同作废");
        } catch (ConflictException exception) {
            ensureException(link, eventId, eventType, exception.getMessage(), payloadJson);
        }
    }

    private void ensureException(FinanceApplicationLink link, String eventId, String eventType,
                                 String reason, String payloadJson) {
        if (eventId != null && !eventId.isBlank()
                && exceptionRepository.findFirstByEventIdAndEventTypeOrderByCreatedAtDesc(eventId, eventType).isPresent()) {
            return;
        }
        if ((eventId == null || eventId.isBlank()) && exceptionRepository
                .findFirstByApplicationIdAndStatusOrderByCreatedAtDesc(link.getId(), "OPEN").isPresent()) {
            return;
        }
        exceptionRepository.save(FinanceExceptionTask.create(link.getId(), link.getApplicationNo(),
                link.getSalesOrderNo(), link.getVin(), eventId, eventType, reason, payloadJson));
    }

    private FinanceApplicationLink resolveLink(EventMeta meta) {
        FinanceApplicationLink link = null;
        if (meta.applicationNo() != null) {
            link = linkRepository.findByApplicationNo(meta.applicationNo()).orElse(null);
        }
        if (link == null && meta.orderNo() != null && meta.vin() != null) {
            link = linkRepository.findFirstByFinanceOrderNoAndVinOrderByCreatedAtDesc(meta.orderNo(), meta.vin())
                    .orElse(null);
        }
        if (link == null && meta.orderNo() != null) {
            link = linkRepository.findFirstByFinanceOrderNoOrderByCreatedAtDesc(meta.orderNo()).orElse(null);
        }
        return link;
    }

    private void applySnapshot(FinanceApplicationLink link, JsonNode data) {
        if (data == null || !data.isObject()) return;
        String snapshotApplicationNo = text(data, "application_no");
        String snapshotSchemeNo = text(data, "scheme_no");
        if (snapshotApplicationNo != null) link.setApplicationNo(snapshotApplicationNo);
        if (snapshotSchemeNo != null) link.setSchemeNo(snapshotSchemeNo);
        Integer version = integer(data, "version");
        String appStatus = text(data, "application_status");
        String approvalStatus = text(data, "approval_status");
        BigDecimal approvedAmount = decimal(data, "approved_amount");
        BigDecimal loanAmount = decimal(data, "loan_amount");
        if ("approved".equalsIgnoreCase(approvalStatus)
                || ("approved".equalsIgnoreCase(appStatus) && approvedAmount != null)) {
            link.applyApproval(appStatus == null ? "approved" : appStatus, approvedAmount, loanAmount, version);
        } else if ("rejected".equalsIgnoreCase(approvalStatus)) {
            link.applyRejection(appStatus == null ? "rejected" : appStatus,
                    text(data, "rejection_reason", "reject_reason", "cancel_reason"), version);
        } else if (appStatus != null) {
            link.setApplicationStatus(appStatus);
        }
        String contractStatus = text(data, "contract_status");
        if (contractStatus != null) {
            link.applyContract(text(data, "contract_no"), contractStatus,
                    parseInstant(text(data, "contract_effective_at")), null, version);
        }
        String disbursementStatus = text(data, "disbursement_status");
        if ("disbursed".equalsIgnoreCase(disbursementStatus)) {
            link.applyDisbursement("disbursed", decimal(data, "disbursed_amount"),
                    parseInstant(text(data, "disbursed_at")), null, version);
        } else if ("reversed".equalsIgnoreCase(disbursementStatus)) {
            link.applyDisbursementReversed("金融系统返回放款已冲正",
                    parseInstant(text(data, "disbursed_at")), version);
            ensureException(link, null, "finance.disbursement.reversed",
                    "金融系统显示放款已冲正，请人工核查是否冲回金融放款收款/应收", null);
        } else if (disbursementStatus != null) {
            link.applyDisbursementStatus(disbursementStatus);
        }
        String cancellationStatus = text(data, "cancellation_status");
        if (cancellationStatus != null && !"none".equalsIgnoreCase(cancellationStatus)) {
            link.applyCancellation(cancellationStatus, text(data, "cancel_reason"),
                    parseInstant(text(data, "cancelled_at")), version);
        }
        link.applySnapshotVersion(version);
    }

    private EventMeta validateEvent(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new FinanceCallbackException(null, "INVALID_PARAMETER", "回调报文必须是 JSON 对象", 400);
        }
        String eventId = text(root, "event_id");
        if (eventId == null) {
            throw new FinanceCallbackException(null, "INVALID_PARAMETER", "缺少 event_id", 400);
        }
        String eventType = text(root, "event_type");
        if (eventType == null) {
            throw new FinanceCallbackException(eventId, "INVALID_PARAMETER", "缺少 event_type", 400);
        }
        if (!EVENT_TYPES.contains(eventType)) {
            throw new FinanceCallbackException(eventId, "EVENT_TYPE_UNSUPPORTED", "不支持的事件类型：" + eventType, 400);
        }
        JsonNode versionNode = root.path("event_version");
        if (!versionNode.isInt() || versionNode.asInt() < 1) {
            throw new FinanceCallbackException(eventId, "EVENT_VERSION_UNSUPPORTED",
                    "event_version 必须为大于 0 的整数", 400);
        }
        Instant occurredAt = parseInstant(text(root, "occurred_at"));
        if (occurredAt == null) {
            throw new FinanceCallbackException(eventId, "INVALID_PARAMETER", "occurred_at 不是有效时间", 400);
        }
        String sourceSystem = required(text(root, "source_system"), "source_system");
        String storeCode = required(text(root, "store_code"), "store_code");
        JsonNode business = root.path("business");
        if (!business.isObject()) {
            throw new FinanceCallbackException(eventId, "INVALID_PARAMETER", "缺少 business 对象", 400);
        }
        String orderNo = required(text(business, "order_no"), "business.order_no");
        String applicationNo = text(business, "application_no");
        if (applicationNo == null) {
            throw new FinanceCallbackException(eventId, "INVALID_PARAMETER", "缺少 business.application_no", 400);
        }
        return new EventMeta(eventId, eventType, versionNode.asInt(), occurredAt, sourceSystem, storeCode,
                orderNo, applicationNo, text(business, "scheme_no"), text(business, "contract_no"),
                text(business, "vin"), text(business, "status"));
    }

    private Map<String, Object> syncOrderPayload(SalesOrder order, Customer customer, ProductSerial serial,
                                                 Product product, BigDecimal salePrice) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source_system", "ivs");
        payload.put("store_code", properties.getStoreCode());
        Map<String, Object> customerMap = new LinkedHashMap<>();
        customerMap.put("external_id", customer.getId().toString());
        customerMap.put("name", customer.getName());
        putIfPresent(customerMap, "phone", customer.getContactPhone());
        payload.put("customer", customerMap);
        Map<String, Object> vehicleMap = new LinkedHashMap<>();
        vehicleMap.put("external_id", serial.getId().toString());
        vehicleMap.put("vin", serial.getSerialNo());
        vehicleMap.put("model", product.getName());
        if (serial.getPurchasePrice() != null) vehicleMap.put("purchase_cost", serial.getPurchasePrice());
        vehicleMap.put("status", order.isLocked() ? "locked" : "available");
        payload.put("vehicle", vehicleMap);
        Map<String, Object> orderMap = new LinkedHashMap<>();
        orderMap.put("external_id", order.getId().toString());
        orderMap.put("order_no", displayOrderNo(order));
        orderMap.put("sale_price", salePrice);
        orderMap.put("status", order.getStatus().name().toLowerCase());
        payload.put("order", orderMap);
        return payload;
    }

    private Map<String, Object> createApplicationPayload(FinanceApplicationLink link) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("store_code", link.getStoreCode());
        payload.put("order_no", link.getFinanceOrderNo());
        payload.put("customer_external_id", link.getCustomerExternalId());
        payload.put("vehicle_external_id", link.getVehicleExternalId());
        payload.put("vin", link.getVin());
        payload.put("sale_price", link.getSalePrice());
        payload.put("down_payment", link.getDownPayment());
        payload.put("loan_amount", link.getLoanAmount() == null ? link.getRequestedAmount() : link.getLoanAmount());
        payload.put("term_months", link.getTermMonths());
        payload.put("loan_type", link.getLoanType());
        payload.put("finance_company_code", link.getFinanceCompanyCode());
        payload.put("finance_product_code", link.getFinanceProductCode());
        payload.put("nominal_rate", link.getNominalRate());
        payload.put("customer_rebate_amount", link.getCustomerRebateAmount());
        payload.put("repayment_mode", link.getRepaymentMode());
        payload.put("fees", parseJsonArray(link.getFeesJson()));
        putIfPresent(payload, "remark", link.getRemark());
        putIfPresent(payload, "gps_device_no", link.getGpsDeviceNo());
        putIfPresent(payload, "insurance_policy_no", link.getInsurancePolicyNo());
        return payload;
    }

    private void validateLoanRequest(BigDecimal salePrice, BigDecimal downPayment, BigDecimal loanAmount,
                                     int termMonths, BigDecimal nominalRate) {
        if (salePrice == null || salePrice.signum() <= 0) {
            throw new ConflictException("FINANCE_SALE_PRICE_INVALID", "销售订单成交价必须大于 0");
        }
        if (downPayment == null || downPayment.signum() < 0 || downPayment.compareTo(salePrice) >= 0) {
            throw new ConflictException("FINANCE_DOWN_PAYMENT_INVALID", "首付款必须大于等于 0 且小于车辆成交价");
        }
        BigDecimal maxLoan = salePrice.subtract(downPayment);
        if (loanAmount == null || loanAmount.signum() <= 0 || loanAmount.compareTo(maxLoan) > 0) {
            throw new ConflictException("FINANCE_LOAN_AMOUNT_INVALID",
                    "贷款金额必须大于 0 且不超过成交价减首付：" + maxLoan.toPlainString());
        }
        if (termMonths < 1 || termMonths > 48) {
            throw new ConflictException("FINANCE_TERM_INVALID", "贷款期限必须在 1 到 48 个月之间");
        }
        if (nominalRate == null || nominalRate.signum() < 0) {
            throw new ConflictException("FINANCE_RATE_INVALID", "客户年化利率不能为负数");
        }
    }

    private SalesOrderLine findOrderLine(UUID orderId, UUID serialId) {
        Set<UUID> requested = Set.of(serialId);
        return orderLineRepository.findByOrderIdOrderByLineNoAsc(orderId).stream()
                .filter(line -> parseUuidList(line.getSerialIds()).stream().anyMatch(requested::contains))
                .findFirst()
                .orElseThrow(() -> new ConflictException("FINANCE_SERIAL_NOT_IN_ORDER",
                        "所选 VIN/SN 不属于该销售订单明细"));
    }

    private FinanceApplicationLink findLink(UUID id) {
        return linkRepository.findById(id).orElseThrow(() -> new NotFoundException("融资申请关联", id));
    }

    private FinanceApi.FinanceApplicationView toView(FinanceApplicationLink link) {
        String orderStatus = orderRepository.findById(link.getSalesOrderId())
                .map(order -> order.getStatus().name()).orElse(null);
        return FinanceApi.FinanceApplicationView.from(link, orderStatus);
    }

    private String currentCursor() {
        return cursorRepository.findById(CURSOR_KEY).map(FinanceIntegrationCursor::getCursorValue).orElse(null);
    }

    private void saveCursor(String value) {
        if (value == null || value.isBlank()) return;
        FinanceIntegrationCursor cursor = cursorRepository.findById(CURSOR_KEY)
                .orElseGet(() -> FinanceIntegrationCursor.create(CURSOR_KEY, value));
        cursor.update(value);
        cursorRepository.save(cursor);
    }

    private void resetCursor() {
        cursorRepository.findById(CURSOR_KEY).ifPresent(cursorRepository::delete);
    }

    private void requireConfigured() {
        if (!properties.isConfigured()) {
            throw new ConflictException("FINANCE_INTEGRATION_NOT_CONFIGURED",
                    "金融分期接口尚未配置，请设置 IVS_FINANCE_BASE_URL、集成 Key 和签名密钥");
        }
    }

    private static boolean isDelivered(SalesOrder order) {
        return order.getStatus() == SalesOrderStatus.PARTIALLY_DELIVERED
                || order.getStatus() == SalesOrderStatus.DELIVERED
                || order.getStatus() == SalesOrderStatus.CLOSED;
    }

    private static String displayOrderNo(SalesOrder order) {
        return order.getExternalOrderNo() == null || order.getExternalOrderNo().isBlank()
                ? order.getOrderNo() : order.getExternalOrderNo().trim();
    }

    private static void putIfPresent(Map<String, Object> map, String key, Object value) {
        if (value != null) map.put(key, value);
    }

    private static String normalizeLoanType(String value, Customer customer) {
        String normalized = normalize(value);
        if (normalized == null) {
            return customer != null && customer.getCustomerType() != null
                    && !"INDIVIDUAL".equals(customer.getCustomerType().name()) ? "corporate" : "personal";
        }
        normalized = normalized.toLowerCase();
        if (!Set.of("personal", "corporate").contains(normalized)) {
            throw new ConflictException("FINANCE_LOAN_TYPE_INVALID", "贷款类型仅支持 personal 或 corporate");
        }
        return normalized;
    }

    private static String normalizeRepaymentMode(String value) {
        String normalized = normalize(value);
        if (normalized == null) return "direct";
        normalized = normalized.toLowerCase();
        if (!Set.of("direct", "dealer_collect").contains(normalized)) {
            throw new ConflictException("FINANCE_REPAYMENT_MODE_INVALID", "还款方式仅支持 direct 或 dealer_collect");
        }
        return normalized;
    }

    private static String required(String value, String field) {
        String normalized = normalize(value);
        if (normalized == null) {
            throw new ConflictException("FINANCE_PARAMETER_REQUIRED", "缺少必填字段：" + field);
        }
        return normalized;
    }

    private static String normalize(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String defaultStatus(String value, String fallback) {
        String normalized = normalize(value);
        return normalized == null ? fallback : normalized.toLowerCase();
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private static String text(JsonNode node, String... names) {
        if (node == null || !node.isObject()) return null;
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && !value.isNull() && !value.asText("").isBlank()) {
                return value.asText().trim();
            }
        }
        return null;
    }

    private static String firstText(JsonNode node, String... names) {
        return text(node, names);
    }

    private static BigDecimal decimal(JsonNode node, String name) {
        if (node == null || !node.isObject()) return null;
        JsonNode value = node.get(name);
        if (value == null || value.isNull() || value.asText("").isBlank()) return null;
        try {
            return value.isNumber() ? value.decimalValue() : new BigDecimal(value.asText().trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Integer integer(JsonNode node, String name) {
        if (node == null || !node.isObject()) return null;
        JsonNode value = node.get(name);
        if (value == null || value.isNull()) return null;
        try {
            return value.isNumber() ? value.asInt() : Integer.parseInt(value.asText().trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Instant parseInstant(String value) {
        String normalized = normalize(value);
        if (normalized == null) return null;
        try {
            return OffsetDateTime.parse(normalized, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return Instant.parse(normalized);
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    .atZone(BUSINESS_ZONE).toInstant();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String messageOf(Throwable throwable) {
        if (throwable == null) return "未知错误";
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }

    private static long backoffMillis(int failures) {
        return switch (Math.min(failures, 5)) {
            case 1 -> 5_000L;
            case 2 -> 15_000L;
            case 3 -> 60_000L;
            default -> 300_000L;
        };
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new ConflictException("FINANCE_JSON_INVALID", "JSON 序列化失败：" + exception.getMessage());
        }
    }

    private List<Object> parseJsonArray(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<Object>>() { });
        } catch (Exception exception) {
            return List.of();
        }
    }

    private List<UUID> parseUuidList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> raw = objectMapper.readValue(json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<String>>() { });
            List<UUID> result = new ArrayList<>();
            for (String value : raw) {
                try { result.add(UUID.fromString(value)); } catch (Exception ignored) { }
            }
            return result;
        } catch (Exception exception) {
            return List.of();
        }
    }

    private record EventMeta(String eventId, String eventType, int eventVersion, Instant occurredAt,
                             String sourceSystem, String storeCode, String orderNo, String applicationNo,
                             String schemeNo, String contractNo, String vin, String eventStatus) {
    }

    private record ProcessOutcome(boolean duplicate, String eventId, Instant processedAt) {
    }
}
