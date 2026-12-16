package com.ivs.app.finance;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 金融系统 v1.3.1 统一 HMAC-SHA256 签名规则。 */
public final class FinanceSignature {
    public static final String EMPTY_BODY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private FinanceSignature() {
    }

    public static String sha256Hex(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body == null ? new byte[0] : body));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    public static String signingPath(String pathOrUrl) {
        URI uri = URI.create(pathOrUrl);
        return uri.getRawPath() == null || uri.getRawPath().isBlank() ? "/" : uri.getRawPath();
    }

    public static String sign(String secret, String timestamp, String method, String pathOrUrl, byte[] body) {
        String canonical = timestamp + "\n" + method.toUpperCase() + "\n" + signingPath(pathOrUrl) + "\n" + sha256Hex(body);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("HMAC-SHA256 不可用", exception);
        }
    }

    public static boolean verify(String secret, String timestamp, String method, String pathOrUrl,
                                 byte[] body, String signature) {
        if (signature == null || signature.isBlank()) return false;
        String expected = sign(secret, timestamp, method, pathOrUrl, body);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
    }
}