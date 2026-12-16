package com.ivs.app.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/** 金融系统 Webhook 回调入口：使用集成 Key + HMAC-SHA256 验签，event_id 幂等。 */
@RestController
@RequestMapping("/callbacks/finance")
public class FinanceWebhookController {
    private final FinanceIntegrationService service;
    private final ObjectMapper objectMapper;

    public FinanceWebhookController(FinanceIntegrationService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/events")
    public ResponseEntity<?> receive(@RequestHeader(value = "X-Integration-Key", required = false) String integrationKey,
                                     @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
                                     @RequestHeader(value = "X-Signature", required = false) String signature,
                                     @RequestHeader(value = "X-Event-Id", required = false) String eventIdHeader,
                                     @RequestHeader(value = "X-Event-Type", required = false) String eventTypeHeader,
                                     @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                     @RequestBody(required = false) byte[] rawBody) {
        byte[] body = rawBody == null ? new byte[0] : rawBody;
        try {
            service.verifyWebhookRequest(integrationKey, timestamp, signature, body);
        } catch (FinanceCallbackException exception) {
            return error(eventIdHeader, exception);
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(new String(body, StandardCharsets.UTF_8));
        } catch (Exception exception) {
            return error(eventIdHeader, new FinanceCallbackException(eventIdHeader, "INVALID_PARAMETER",
                    "请求体不是有效 JSON", 400));
        }
        String bodyEventId = root == null ? null : text(root, "event_id");
        String bodyEventType = root == null ? null : text(root, "event_type");
        String responseEventId = bodyEventId != null ? bodyEventId : eventIdHeader;
        if (eventIdHeader == null || eventIdHeader.isBlank()
                || bodyEventId == null || !eventIdHeader.equals(bodyEventId)) {
            return error(responseEventId, new FinanceCallbackException(responseEventId, "INVALID_PARAMETER",
                    "X-Event-Id 必须与请求体 event_id 一致", 400));
        }
        if (eventTypeHeader == null || eventTypeHeader.isBlank()
                || bodyEventType == null || !eventTypeHeader.equals(bodyEventType)) {
            return error(responseEventId, new FinanceCallbackException(responseEventId, "INVALID_PARAMETER",
                    "X-Event-Type 必须与请求体 event_type 一致", 400));
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return error(responseEventId, new FinanceCallbackException(responseEventId, "INVALID_PARAMETER",
                    "缺少 Idempotency-Key", 400));
        }
        try {
            FinanceApi.FinanceCallbackAck ack = service.handleCallback(root, new String(body, StandardCharsets.UTF_8));
            return ResponseEntity.ok(ack);
        } catch (FinanceCallbackException exception) {
            return error(responseEventId, exception);
        } catch (RuntimeException exception) {
            return error(responseEventId, new FinanceCallbackException(responseEventId, "CALLBACK_PROCESSING_FAILED",
                    exception.getMessage() == null ? "回调业务处理失败" : exception.getMessage(), 500));
        }
    }

    private ResponseEntity<FinanceApi.FinanceCallbackError> error(String eventId, FinanceCallbackException exception) {
        HttpStatus status = HttpStatus.resolve(exception.httpStatus());
        if (status == null) status = HttpStatus.INTERNAL_SERVER_ERROR;
        String id = exception.eventId() == null ? eventId : exception.eventId();
        return ResponseEntity.status(status).body(new FinanceApi.FinanceCallbackError(false, id,
                exception.getMessage(), exception.errorCode()));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() || value.asText("").isBlank() ? null : value.asText().trim();
    }
}
