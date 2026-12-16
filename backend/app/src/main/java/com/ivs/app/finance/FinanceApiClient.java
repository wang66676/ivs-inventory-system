package com.ivs.app.finance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ivs.shared.error.ConflictException;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** 金融系统 HTTP 客户端。所有调用统一带 Key、时间戳、HMAC 签名和请求编号。 */
@Component
public class FinanceApiClient {
    private final FinanceIntegrationProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public FinanceApiClient(FinanceIntegrationProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public boolean configured() {
        return properties.isConfigured();
    }

    public JsonNode health() {
        return request("GET", "/api/health", null, null, false);
    }

    public JsonNode syncOrder(Map<String, Object> payload, String idempotencyKey) {
        return request("POST", "/api/integration/orders/upsert", payload, idempotencyKey, true);
    }

    public JsonNode createApplication(Map<String, Object> payload, String idempotencyKey) {
        return request("POST", "/api/integration/v1/finance-applications", payload, idempotencyKey, true);
    }

    public JsonNode getApplication(String applicationNo) {
        return request("GET", "/api/integration/v1/finance-applications/"
                + encode(applicationNo), null, null, true);
    }

    public JsonNode updateApplication(String applicationNo, Map<String, Object> payload, String idempotencyKey) {
        return request("PATCH", "/api/integration/v1/finance-applications/" + encode(applicationNo),
                payload, idempotencyKey, true);
    }

    public JsonNode cancelApplication(String applicationNo, Map<String, Object> payload, String idempotencyKey) {
        return request("POST", "/api/integration/v1/finance-applications/" + encode(applicationNo) + "/cancel",
                payload, idempotencyKey, true);
    }

    public JsonNode getEvents(String afterCursor, int limit) {
        StringBuilder path = new StringBuilder("/api/integration/v1/finance-events?limit=")
                .append(Math.max(1, Math.min(limit, 200)));
        if (afterCursor != null && !afterCursor.isBlank()) {
            path.append("&after_cursor=").append(encode(afterCursor));
        }
        return request("GET", path.toString(), null, null, true);
    }

    public JsonNode listApplications(String orderNo, String updatedSince, String cursor, int limit) {
        StringBuilder path = new StringBuilder("/api/integration/v1/finance-applications?limit=")
                .append(Math.max(1, Math.min(limit, 200)));
        if (orderNo != null && !orderNo.isBlank()) {
            path.append("&order_no=").append(encode(orderNo.trim()));
        }
        if (updatedSince != null && !updatedSince.isBlank()) {
            path.append("&updated_since=").append(encode(updatedSince.trim()));
        }
        if (cursor != null && !cursor.isBlank()) {
            path.append("&cursor=").append(encode(cursor.trim()));
        }
        return request("GET", path.toString(), null, null, true);
    }
    private JsonNode request(String method, String path, Object payload, String idempotencyKey,
                             boolean requireConfigured) {
        if (requireConfigured && !properties.isConfigured()) {
            throw new ConflictException("FINANCE_INTEGRATION_NOT_CONFIGURED",
                    "金融分期接口尚未配置，请设置 IVS_FINANCE_BASE_URL、集成 Key 和签名密钥");
        }
        try {
            byte[] body = payload == null ? new byte[0] : objectMapper.writeValueAsBytes(payload);
            String timestamp = String.valueOf(Instant.now().toEpochMilli());
            String signature = FinanceSignature.sign(properties.getSigningSecret(), timestamp, method, path, body);
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(trimSlash(properties.getBaseUrl()) + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("X-Integration-Key", properties.getIntegrationKey())
                    .header("X-Timestamp", timestamp)
                    .header("X-Signature", signature)
                    .header("X-Request-Id", "IVS-FIN-" + UUID.randomUUID())
                    .header("Accept", "application/json");
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                builder.header("Idempotency-Key", idempotencyKey);
            }
            if (body.length > 0) {
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<byte[]> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            String text = new String(response.body(), StandardCharsets.UTF_8);
            JsonNode root;
            try {
                root = text.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(text);
            } catch (Exception parseError) {
                root = objectMapper.createObjectNode().put("raw", text);
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String code = root.path("error_code").asText("FINANCE_API_HTTP_" + response.statusCode());
                String message = root.path("error").asText(root.path("message").asText("金融系统返回 HTTP " + response.statusCode()));
                throw new ConflictException(code, "金融系统：" + message);
            }
            if (root.has("ok") && !root.path("ok").asBoolean(true)) {
                String code = root.path("error_code").asText("FINANCE_API_ERROR");
                throw new ConflictException(code, "金融系统：" + root.path("error").asText("请求失败"));
            }
            return root.has("data") ? root.path("data") : root;
        } catch (ConflictException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ConflictException("FINANCE_API_UNAVAILABLE",
                    "无法连接金融分期系统：" + exception.getMessage());
        }
    }

    private String trimSlash(String value) {
        if (value == null) return "";
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}