package com.ivs.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ivs.app.finance.FinanceApi;
import com.ivs.app.finance.FinanceApiClient;
import com.ivs.app.finance.FinanceSignature;
import com.ivs.masterdata.CustomerType;
import com.ivs.masterdata.SerialStatus;
import com.ivs.masterdata.SupplierType;
import com.ivs.masterdata.WarehouseType;
import com.ivs.masterdata.api.MasterdataApi;
import com.ivs.masterdata.product.TrackingMode;
import com.ivs.procurement.purchase.api.ProcurementApi;
import com.ivs.sales.order.api.SalesApi;
import com.ivs.sales.settlement.ReceivableStatus;
import com.ivs.sales.settlement.ReceiptStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 金融分期 v1.3.2：融资申请、Webhook 验签幂等、完整事件链、放款核销和冲正人工处理。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ivs.finance.integration.enabled=true",
        "ivs.finance.integration.base-url=http://127.0.0.1:5100",
        "ivs.finance.integration.integration-key=test-integration-key",
        "ivs.finance.integration.signing-secret=test-signing-secret",
        "ivs.finance.integration.store-code=TEST01",
        "ivs.finance.integration.poll-enabled=false",
        "ivs.finance.integration.initial-delay-ms=3600000",
        "ivs.finance.integration.reconcile-cron=-"
})
@ActiveProfiles("test")
class FinanceIntegrationIntegrationTest {
    private static final String INTEGRATION_KEY = "test-integration-key";
    private static final String SIGNING_SECRET = "test-signing-secret";

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;
    @MockBean private FinanceApiClient financeApiClient;

    @BeforeEach
    void setUp() {
        TestDatabaseCleaner.clean(jdbcTemplate);
        TestAuthSupport.authenticate(restTemplate);
    }

    @Test
    void 融资申请完整事件链放款核销冲正人工处理与Webhook幂等() throws Exception {
        when(financeApiClient.syncOrder(anyMap(), anyString())).thenReturn(objectMapper.createObjectNode()
                .put("order_no", "SO-FIN-001"));
        JsonNode created = objectMapper.readTree("""
                {"application_no":"FA-TEST-0001","scheme_no":"FS-TEST-0001",
                 "application_status":"submitted","version":1}
                """);
        when(financeApiClient.createApplication(anyMap(), anyString())).thenReturn(created);

        MasterdataApi.CategoryView vehicle = createCategory("VEHICLE-FIN", "整车", TrackingMode.SERIAL,
                "VEHICLE", "台");
        MasterdataApi.ProductView product = createProduct("Q3 金融版", vehicle.id(), "台", "某厂", "Q3", "T31",
                new BigDecimal("430000"), new BigDecimal("460000"));
        MasterdataApi.WarehouseView warehouse = createWarehouse("WH-FIN", "整车仓");
        MasterdataApi.SupplierView oem = createSupplier("金融测试整车厂", SupplierType.VEHICLE_OEM);
        MasterdataApi.CustomerView customer = createCustomer("金融测试客户", CustomerType.COMPANY,
                new BigDecimal("5000000"), 30);
        MasterdataApi.SerialView serial = createSerial("LZZFIN20260000001", product.id());
        purchaseAndReceive(oem, warehouse, product, serial);

        SalesApi.SalesOrderView order = createFinanceOrder(customer, warehouse, product, serial,
                new BigDecimal("460000"), new BigDecimal("60000"));
        order = post("/api/ivs/sales-orders/" + order.id() + "/confirm", Map.of(), SalesApi.SalesOrderView.class);
        order = post("/api/ivs/sales-orders/" + order.id() + "/lock", Map.of(), SalesApi.SalesOrderView.class);
        Map<String, Object> submit = new LinkedHashMap<>();
        submit.put("salesOrderId", order.id().toString());
        submit.put("serialId", serial.id().toString());
        submit.put("financeCompanyCode", "FC001");
        submit.put("financeCompanyName", "示例金融公司");
        submit.put("financeProductCode", "FP001");
        submit.put("financeProductName", "标准车贷");
        submit.put("downPayment", 60000);
        submit.put("loanAmount", 400000);
        submit.put("termMonths", 24);
        submit.put("loanType", "corporate");
        submit.put("nominalRate", 6.5);
        submit.put("repaymentMode", "direct");
        submit.put("fees", List.of());
        submit.put("gpsDeviceNo", "GPS-FIN-001");
        submit.put("insurancePolicyNo", "POL-FIN-001");
        FinanceApi.FinanceApplicationView application = post("/api/ivs/finance/applications", submit,
                FinanceApi.FinanceApplicationView.class);
        assertThat(application.applicationNo()).isEqualTo("FA-TEST-0001");
        assertThat(application.applicationStatus()).isEqualTo("submitted");
        assertThat(application.loanAmount()).isEqualByComparingTo("400000.00");
        assertThat(application.vin()).isEqualTo(serial.serialNo());
        assertThat(application.orderStatus()).isEqualTo("CONFIRMED");
        ArgumentCaptor<Map<String, Object>> syncCaptor = ArgumentCaptor.forClass(Map.class);
        verify(financeApiClient).syncOrder(syncCaptor.capture(), anyString());
        Map<String, Object> syncPayload = syncCaptor.getValue();
        assertThat(syncPayload.get("source_system")).isEqualTo("ivs");
        @SuppressWarnings("unchecked")
        Map<String, Object> syncedOrder = (Map<String, Object>) syncPayload.get("order");
        assertThat(syncedOrder.get("status")).isEqualTo("confirmed");

        Map<String, Object> deliver = new HashMap<>();
        deliver.put("warehouseId", warehouse.id().toString());
        deliver.put("lines", List.of(Map.of(
                "orderLineId", order.lines().get(0).id().toString(),
                "serialIds", List.of(serial.id().toString()))));
        SalesApi.SalesDeliveryView delivery = post("/api/ivs/sales-orders/" + order.id() + "/deliver",
                deliver, SalesApi.SalesDeliveryView.class);
        assertThat(delivery.amount()).isEqualByComparingTo("460000.00");
        assertThat(getSerial(serial.id()).status()).isEqualTo(SerialStatus.DELIVERED);

        String orderNo = order.externalOrderNo() == null || order.externalOrderNo().isBlank()
                ? order.orderNo() : order.externalOrderNo();
        JsonNode submittedEvent = event("EVT-FIN-001", "finance.application.submitted", 1,
                "2026-12-14T10:00:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                null, serial.serialNo(), "submitted", Map.of("requested_amount", 400000));
        ResponseEntity<Map> first = sendWebhook(submittedEvent);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).containsEntry("duplicate", false).containsEntry("received", true);
        ResponseEntity<Map> duplicate = sendWebhook(submittedEvent);
        assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(duplicate.getBody()).containsEntry("duplicate", true);
        assertThat(webhookEventsCount("EVT-FIN-001")).isEqualTo(1);

        sendEventAndAssertOk(event("EVT-FIN-002", "finance.application.approved", 2,
                "2026-12-14T10:30:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                null, serial.serialNo(), "approved",
                Map.of("requested_amount", 400000, "approved_amount", 400000, "loan_amount", 400000)));
        sendEventAndAssertOk(event("EVT-FIN-003", "finance.contract.signed", 3,
                "2026-12-14T10:40:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                "CT-FIN-001", serial.serialNo(), "contract_signed", Map.of("contract_status", "signed")));
        sendEventAndAssertOk(event("EVT-FIN-004", "finance.contract.effective", 4,
                "2026-12-14T11:00:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                "CT-FIN-001", serial.serialNo(), "contract_effective",
                Map.of("contract_status", "effective",
                        "contract_effective_at", "2026-12-14T11:00:00+08:00")));
        sendEventAndAssertOk(event("EVT-FIN-005", "finance.disbursement.confirmed", 5,
                "2026-12-14T14:00:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                "CT-FIN-001", serial.serialNo(), "disbursed",
                Map.of("approved_amount", 400000, "disbursed_amount", 400000,
                        "disbursed_at", "2026-12-14T14:00:00+08:00",
                        "bank_serial_no", "BANK-FLOW-0001")));
        sendEventAndAssertOk(event("EVT-FIN-006", "finance.disbursement.reversed", 6,
                "2026-12-14T15:00:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                "CT-FIN-001", serial.serialNo(), "reversed",
                Map.of("reversal_reason", "金融公司测试冲正", "exception_resolution", "已审批")));

        FinanceApi.FinanceApplicationView afterEvents = get(
                "/api/ivs/finance/applications/" + application.id(), FinanceApi.FinanceApplicationView.class);
        assertThat(afterEvents.approvalStatus()).isEqualTo("approved");
        assertThat(afterEvents.contractStatus()).isEqualTo("effective");
        assertThat(afterEvents.disbursementStatus()).isEqualTo("reversed");
        assertThat(afterEvents.disbursementReceiptId()).isNotNull();
        assertThat(afterEvents.lastExternalVersion()).isEqualTo(6);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from ivs.receipt where method = 'FINANCE_DISBURSEMENT'", Integer.class)).isEqualTo(1);
        SalesApi.ReceiptView[] receipts = get("/api/ivs/receipts", SalesApi.ReceiptView[].class);
        assertThat(receipts).hasSize(1);
        assertThat(receipts[0].method().name()).isEqualTo("FINANCE_DISBURSEMENT");
        assertThat(receipts[0].amount()).isEqualByComparingTo("400000.00");
        assertThat(receipts[0].allocations()).singleElement()
                .satisfies(allocation -> assertThat(allocation.amount()).isEqualByComparingTo("400000.00"));
        SalesApi.ReceivableView[] receivables = get("/api/ivs/receivables?customerId=" + customer.id(),
                SalesApi.ReceivableView[].class);
        assertThat(receivables[0].status()).isEqualTo(ReceivableStatus.PARTIALLY_SETTLED);
        assertThat(receivables[0].outstanding()).isEqualByComparingTo("60000.00");

        FinanceApi.FinanceExceptionView[] exceptions = get("/api/ivs/finance/exceptions?status=OPEN",
                FinanceApi.FinanceExceptionView[].class);
        assertThat(exceptions).singleElement().satisfies(task -> {
            assertThat(task.eventType()).isEqualTo("finance.disbursement.reversed");
            assertThat(task.reason()).contains("放款冲正");
        });
        assertThat(getSerial(serial.id()).status()).isEqualTo(SerialStatus.DELIVERED);

        FinanceApi.FinanceExceptionView resolved = post(
                "/api/ivs/finance/exceptions/" + exceptions[0].id() + "/resolve",
                Map.of("action", "REVERSE_RECEIPT", "remark", "人工核实后冲回金融放款收款"),
                FinanceApi.FinanceExceptionView.class);
        assertThat(resolved.status()).isEqualTo("RESOLVED");
        assertThat(resolved.resolutionAction()).isEqualTo("REVERSE_RECEIPT");
        assertThat(jdbcTemplate.queryForObject(
                "select status from ivs.receipt where method = 'FINANCE_DISBURSEMENT'", String.class))
                .isEqualTo(ReceiptStatus.REVERSED.name());
        receivables = get("/api/ivs/receivables?customerId=" + customer.id(), SalesApi.ReceivableView[].class);
        assertThat(receivables[0].status()).isEqualTo(ReceivableStatus.OPEN);
        assertThat(receivables[0].outstanding()).isEqualByComparingTo("460000.00");

        ObjectNode pollEvents = objectMapper.createObjectNode();
        pollEvents.set("items", objectMapper.createArrayNode().add(submittedEvent));
        pollEvents.put("next_cursor", "EVT-FIN-001");
        pollEvents.put("has_more", false);
        when(financeApiClient.getEvents(isNull(), anyInt())).thenReturn(pollEvents);
        ObjectNode emptyEvents = objectMapper.createObjectNode();
        emptyEvents.set("items", objectMapper.createArrayNode());
        emptyEvents.put("has_more", false);
        when(financeApiClient.getEvents(eq("EVT-FIN-001"), anyInt())).thenReturn(emptyEvents);
        FinanceApi.FinancePollResultView firstPoll = post("/api/ivs/finance/poll", Map.of(),
                FinanceApi.FinancePollResultView.class);
        assertThat(firstPoll.processed()).isZero();
        assertThat(firstPoll.duplicates()).isEqualTo(1);
        assertThat(firstPoll.cursor()).isEqualTo("EVT-FIN-001");
        FinanceApi.FinancePollResultView secondPoll = post("/api/ivs/finance/poll", Map.of(),
                FinanceApi.FinancePollResultView.class);
        assertThat(secondPoll.fetched()).isZero();
        FinanceApi.FinanceIntegrationStatusView status = get("/api/ivs/finance/status",
                FinanceApi.FinanceIntegrationStatusView.class);
        assertThat(status.configured()).isTrue();
        assertThat(status.lastCursor()).isEqualTo("EVT-FIN-001");

        JsonNode badEvent = event("EVT-BAD-SIG", "finance.application.approved", 7,
                "2026-12-14T16:00:00+08:00", orderNo, "FA-TEST-0001", "FS-TEST-0001",
                null, serial.serialNo(), "approved", Map.of("approved_amount", 400000));
        ResponseEntity<FinanceApi.FinanceCallbackError> badSig = sendWebhookForError(badEvent, "deadbeef",
                currentTimestamp());
        assertThat(badSig.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(badSig.getBody()).isNotNull();
        assertThat(badSig.getBody().errorCode()).isEqualTo("INVALID_SIGNATURE");

        String expired = String.valueOf(System.currentTimeMillis() - 3600000L);
        ResponseEntity<FinanceApi.FinanceCallbackError> expiredResponse = sendWebhookForError(badEvent,
                sign(badEvent, expired), expired);
        assertThat(expiredResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(expiredResponse.getBody()).isNotNull();
        assertThat(expiredResponse.getBody().errorCode()).isEqualTo("TIMESTAMP_EXPIRED");
        assertThat(webhookEventsCount("EVT-BAD-SIG")).isZero();
    }


    @Test
    void 未签约融资撤销自动释放锁定而已签约撤销进入人工处置() throws Exception {
        MasterdataApi.CategoryView vehicle = createCategory("VEHICLE-FIN-CANCEL", "整车", TrackingMode.SERIAL,
                "VEHICLE", "台");
        MasterdataApi.ProductView product = createProduct("Q5 金融撤销版", vehicle.id(), "台", "某厂", "Q5", "T41",
                new BigDecimal("430000"), new BigDecimal("460000"));
        MasterdataApi.WarehouseView warehouse = createWarehouse("WH-FIN-CANCEL", "整车仓");
        MasterdataApi.SupplierView oem = createSupplier("金融撤销测试整车厂", SupplierType.VEHICLE_OEM);
        MasterdataApi.CustomerView customer = createCustomer("金融撤销测试客户", CustomerType.COMPANY,
                new BigDecimal("5000000"), 30);
        MasterdataApi.SerialView serial1 = createSerial("LZZFIN20260000011", product.id());
        MasterdataApi.SerialView serial2 = createSerial("LZZFIN20260000012", product.id());
        purchaseAndReceive(oem, warehouse, product, serial1);
        purchaseAndReceive(oem, warehouse, product, serial2);
        when(financeApiClient.syncOrder(anyMap(), anyString())).thenReturn(objectMapper.createObjectNode());
        JsonNode created1 = objectMapper.readTree("""
                {"application_no":"FA-AUTO-1","scheme_no":"FS-AUTO-1","application_status":"submitted","version":1}
                """);
        when(financeApiClient.createApplication(anyMap(), anyString())).thenReturn(created1);

        SalesApi.SalesOrderView order1 = createFinanceOrder(customer, warehouse, product, serial1,
                new BigDecimal("460000"), new BigDecimal("60000"));
        order1 = post("/api/ivs/sales-orders/" + order1.id() + "/confirm", Map.of(), SalesApi.SalesOrderView.class);
        order1 = post("/api/ivs/sales-orders/" + order1.id() + "/lock", Map.of(), SalesApi.SalesOrderView.class);
        assertThat(getSerial(serial1.id()).status()).isEqualTo(SerialStatus.LOCKED);
        Map<String, Object> submit1 = submitPayload(order1.id(), serial1.id());
        FinanceApi.FinanceApplicationView app1 = post("/api/ivs/finance/applications", submit1,
                FinanceApi.FinanceApplicationView.class);
        String orderNo1 = order1.externalOrderNo() == null || order1.externalOrderNo().isBlank()
                ? order1.orderNo() : order1.externalOrderNo();
        sendEventAndAssertOk(event("EVT-CANCEL-AUTO", "finance.application.cancelled", 1,
                "2026-12-14T16:30:00+08:00", orderNo1, app1.applicationNo(), app1.schemeNo(),
                null, serial1.serialNo(), "cancelled", Map.of("cancel_reason", "客户改为全款")));
        assertThat(getSerial(serial1.id()).status()).isEqualTo(SerialStatus.IN_STOCK);
        SalesApi.SalesOrderView releasedOrder = get("/api/ivs/sales-orders/" + order1.id(),
                SalesApi.SalesOrderView.class);
        assertThat(releasedOrder.lockedAt()).isNull();
        assertThat(get("/api/ivs/finance/exceptions?status=OPEN", FinanceApi.FinanceExceptionView[].class)).isEmpty();

        JsonNode created2 = objectMapper.readTree("""
                {"application_no":"FA-MANUAL-2","scheme_no":"FS-MANUAL-2","application_status":"submitted","version":1}
                """);
        when(financeApiClient.createApplication(anyMap(), anyString())).thenReturn(created2);
        SalesApi.SalesOrderView order2 = createFinanceOrder(customer, warehouse, product, serial2,
                new BigDecimal("460000"), new BigDecimal("60000"));
        order2 = post("/api/ivs/sales-orders/" + order2.id() + "/confirm", Map.of(), SalesApi.SalesOrderView.class);
        order2 = post("/api/ivs/sales-orders/" + order2.id() + "/lock", Map.of(), SalesApi.SalesOrderView.class);
        Map<String, Object> submit2 = submitPayload(order2.id(), serial2.id());
        FinanceApi.FinanceApplicationView app2 = post("/api/ivs/finance/applications", submit2,
                FinanceApi.FinanceApplicationView.class);
        String orderNo2 = order2.externalOrderNo() == null || order2.externalOrderNo().isBlank()
                ? order2.orderNo() : order2.externalOrderNo();
        sendEventAndAssertOk(event("EVT-MANUAL-1", "finance.contract.signed", 2,
                "2026-12-14T16:40:00+08:00", orderNo2, app2.applicationNo(), app2.schemeNo(),
                "CT-MANUAL-2", serial2.serialNo(), "contract_signed", Map.of("contract_status", "signed")));
        sendEventAndAssertOk(event("EVT-MANUAL-2", "finance.application.cancelled", 3,
                "2026-12-14T16:50:00+08:00", orderNo2, app2.applicationNo(), app2.schemeNo(),
                "CT-MANUAL-2", serial2.serialNo(), "cancelled", Map.of("cancel_reason", "合同签署后申请撤销")));
        assertThat(getSerial(serial2.id()).status()).isEqualTo(SerialStatus.LOCKED);
        SalesApi.SalesOrderView stillLocked = get("/api/ivs/sales-orders/" + order2.id(),
                SalesApi.SalesOrderView.class);
        assertThat(stillLocked.lockedAt()).isNotNull();
        FinanceApi.FinanceExceptionView[] manual = get("/api/ivs/finance/exceptions?status=OPEN",
                FinanceApi.FinanceExceptionView[].class);
        assertThat(manual).singleElement().satisfies(task -> {
            assertThat(task.orderNo()).isEqualTo(orderNo2);
            assertThat(task.eventType()).isEqualTo("finance.application.cancelled");
        });
    }

    private Map<String, Object> submitPayload(UUID orderId, UUID serialId) {
        Map<String, Object> submit = new LinkedHashMap<>();
        submit.put("salesOrderId", orderId.toString());
        submit.put("serialId", serialId.toString());
        submit.put("financeCompanyCode", "FC001");
        submit.put("financeCompanyName", "示例金融公司");
        submit.put("financeProductCode", "FP001");
        submit.put("financeProductName", "标准车贷");
        submit.put("downPayment", 60000);
        submit.put("loanAmount", 400000);
        submit.put("termMonths", 24);
        submit.put("loanType", "corporate");
        submit.put("nominalRate", 6.5);
        submit.put("repaymentMode", "direct");
        submit.put("fees", List.of());
        return submit;
    }

    private JsonNode event(String eventId, String eventType, int version, String occurredAt, String orderNo,
                           String applicationNo, String schemeNo, String contractNo, String vin,
                           String status, Map<String, Object> payload) {
        Map<String, Object> business = new LinkedHashMap<>();
        business.put("order_no", orderNo);
        business.put("application_no", applicationNo);
        business.put("scheme_no", schemeNo);
        if (contractNo != null) business.put("contract_no", contractNo);
        if (vin != null) business.put("vin", vin);
        business.put("status", status);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("event_id", eventId);
        root.put("event_type", eventType);
        root.put("event_version", version);
        root.put("occurred_at", occurredAt);
        root.put("source_system", "ivs_finance");
        root.put("store_code", "TEST01");
        root.put("business", business);
        root.put("payload", payload);
        return objectMapper.valueToTree(root);
    }

    private void sendEventAndAssertOk(JsonNode event) throws Exception {
        ResponseEntity<Map> response = sendWebhook(event);
        assertThat(response.getStatusCode()).as(event.path("event_type").asText() + " -> " + response.getBody())
                .isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("ok", true).containsEntry("duplicate", false);
    }

    private ResponseEntity<Map> sendWebhook(JsonNode event) throws Exception {
        String timestamp = currentTimestamp();
        return sendWebhookRaw(event, sign(event, timestamp), timestamp);
    }

    private ResponseEntity<Map> sendWebhookRaw(JsonNode event, String signature, String timestamp) throws Exception {
        String body = objectMapper.writeValueAsString(event);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Integration-Key", INTEGRATION_KEY);
        headers.set("X-Timestamp", timestamp);
        headers.set("X-Signature", signature);
        headers.set("X-Event-Id", event.path("event_id").asText());
        headers.set("X-Event-Type", event.path("event_type").asText());
        headers.set("Idempotency-Key", event.path("event_id").asText());
        headers.set("X-Request-Id", "IVS-TEST-" + UUID.randomUUID());
        return restTemplate.exchange("/callbacks/finance/events", HttpMethod.POST,
                new HttpEntity<>(body, headers), Map.class);
    }

    private ResponseEntity<FinanceApi.FinanceCallbackError> sendWebhookForError(JsonNode event, String signature,
                                                                           String timestamp) throws Exception {
        String body = objectMapper.writeValueAsString(event);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Integration-Key", INTEGRATION_KEY);
        headers.set("X-Timestamp", timestamp);
        headers.set("X-Signature", signature);
        headers.set("X-Event-Id", event.path("event_id").asText());
        headers.set("X-Event-Type", event.path("event_type").asText());
        headers.set("Idempotency-Key", event.path("event_id").asText());
        headers.set("X-Request-Id", "IVS-TEST-" + UUID.randomUUID());
        return restTemplate.exchange("/callbacks/finance/events", HttpMethod.POST,
                new HttpEntity<>(body, headers), FinanceApi.FinanceCallbackError.class);
    }

    private String sign(JsonNode event) throws Exception {
        return sign(event, currentTimestamp());
    }

    private String sign(JsonNode event, String timestamp) throws Exception {
        byte[] raw = objectMapper.writeValueAsBytes(event);
        return FinanceSignature.sign(SIGNING_SECRET, timestamp, "POST", "/callbacks/finance/events", raw);
    }

    private static String currentTimestamp() {
        return String.valueOf(System.currentTimeMillis());
    }

    private int webhookEventsCount(String eventId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from ivs.finance_inbound_event where event_id = ?", Integer.class, eventId);
        return count == null ? 0 : count;
    }

    private SalesApi.SalesOrderView createFinanceOrder(MasterdataApi.CustomerView customer,
                                                       MasterdataApi.WarehouseView warehouse,
                                                       MasterdataApi.ProductView product,
                                                       MasterdataApi.SerialView serial,
                                                       BigDecimal salePrice, BigDecimal downPayment) {
        Map<String, Object> body = new HashMap<>();
        body.put("customerId", customer.id().toString());
        body.put("warehouseId", warehouse.id().toString());
        body.put("paymentMode", "FINANCE");
        body.put("downPayment", downPayment);
        body.put("installmentCount", 0);
        body.put("lines", List.of(Map.of(
                "productId", product.id().toString(),
                "quantity", 1,
                "unitPrice", salePrice,
                "serialIds", List.of(serial.id().toString())
        )));
        return post("/api/ivs/sales-orders", body, SalesApi.SalesOrderView.class);
    }

    private MasterdataApi.CategoryView createCategory(String code, String name, TrackingMode mode,
                                                      String template, String unit) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", code);
        body.put("name", name);
        body.put("trackingMode", mode.name());
        body.put("statusTemplate", template);
        body.put("unit", unit);
        body.put("sortOrder", 0);
        return post("/api/ivs/product-categories", body, MasterdataApi.CategoryView.class);
    }

    private MasterdataApi.ProductView createProduct(String name, UUID categoryId, String unit, String brand,
                                                    String series, String model, BigDecimal minPrice,
                                                    BigDecimal guidePrice) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId.toString());
        body.put("unit", unit);
        body.put("brand", brand);
        body.put("series", series);
        body.put("model", model);
        body.put("minPrice", minPrice);
        body.put("salePriceGuide", guidePrice);
        return post("/api/ivs/products", body, MasterdataApi.ProductView.class);
    }

    private MasterdataApi.WarehouseView createWarehouse(String code, String name) {
        return post("/api/ivs/warehouses", Map.of("code", code, "name", name,
                "type", WarehouseType.MAIN.name()), MasterdataApi.WarehouseView.class);
    }

    private MasterdataApi.SupplierView createSupplier(String name, SupplierType type) {
        return post("/api/ivs/suppliers", Map.of("name", name, "supplierType", type.name()),
                MasterdataApi.SupplierView.class);
    }

    private MasterdataApi.CustomerView createCustomer(String name, CustomerType type, BigDecimal creditLimit,
                                                      int termDays) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("customerType", type.name());
        body.put("creditLimit", creditLimit);
        return post("/api/ivs/customers", body, MasterdataApi.CustomerView.class);
    }

    private MasterdataApi.SerialView createSerial(String serialNo, UUID productId) {
        return post("/api/ivs/product-serials", Map.of("serialNo", serialNo, "productId", productId.toString()),
                MasterdataApi.SerialView.class);
    }

    private MasterdataApi.SerialView getSerial(UUID serialId) {
        return get("/api/ivs/product-serials/" + serialId, MasterdataApi.SerialView.class);
    }

    private void purchaseAndReceive(MasterdataApi.SupplierView supplier, MasterdataApi.WarehouseView warehouse,
                                    MasterdataApi.ProductView product, MasterdataApi.SerialView serial) {
        ProcurementApi.PurchaseOrderView order = post("/api/ivs/purchase-orders", Map.of(
                "supplierId", supplier.id().toString(),
                "warehouseId", warehouse.id().toString(),
                "lines", List.of(Map.of("productId", product.id().toString(), "quantity", 1,
                        "unitPrice", 420000))), ProcurementApi.PurchaseOrderView.class);
        order = post("/api/ivs/purchase-orders/" + order.id() + "/approve", Map.of(),
                ProcurementApi.PurchaseOrderView.class);
        post("/api/ivs/purchase-orders/" + order.id() + "/receive", Map.of(
                "warehouseId", warehouse.id().toString(),
                "lines", List.of(Map.of("orderLineId", order.lines().get(0).id().toString(),
                        "serialNos", List.of(serial.serialNo())))),
                ProcurementApi.PurchaseReceiptView.class);
    }

    private <T> T post(String url, Map<String, Object> body, Class<T> type) {
        ResponseEntity<T> response = restTemplate.postForEntity(url, body, type);
        assertThat(response.getStatusCode().is2xxSuccessful()).as(url + " -> " + response.getBody()).isTrue();
        return response.getBody();
    }

    private <T> T get(String url, Class<T> type) {
        ResponseEntity<T> response = restTemplate.getForEntity(url, type);
        assertThat(response.getStatusCode().is2xxSuccessful()).as(url + " -> " + response.getBody()).isTrue();
        return response.getBody();
    }
}
