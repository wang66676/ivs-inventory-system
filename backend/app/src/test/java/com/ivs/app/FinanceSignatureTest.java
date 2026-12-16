package com.ivs.app;

import com.ivs.app.finance.FinanceSignature;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class FinanceSignatureTest {
    @Test
    void 签名使用时间戳方法路径和请求体哈希且查询参数不参与签名() {
        byte[] body = "{\"order_no\":\"SO-000123\"}".getBytes(StandardCharsets.UTF_8);
        String signature = FinanceSignature.sign("unit-test-secret", "1796788800000", "post",
                "/api/integration/v1/finance-applications?ignored=yes", body);
        assertThat(signature).hasSize(64);
        assertThat(FinanceSignature.verify("unit-test-secret", "1796788800000", "POST",
                "/api/integration/v1/finance-applications", body, signature)).isTrue();
        assertThat(FinanceSignature.verify("unit-test-secret", "1796788800000", "POST",
                "/api/integration/v1/finance-applications", body, "00" + signature.substring(2))).isFalse();
    }

    @Test
    void 空请求体使用空字节SHA256() {
        assertThat(FinanceSignature.sha256Hex(new byte[0])).isEqualTo(FinanceSignature.EMPTY_BODY_SHA256);
        String signature = FinanceSignature.sign("unit-test-secret", "1796788800000", "GET",
                "/api/integration/v1/finance-events?limit=100", null);
        assertThat(FinanceSignature.verify("unit-test-secret", "1796788800000", "GET",
                "/api/integration/v1/finance-events", new byte[0], signature)).isTrue();
    }
}
