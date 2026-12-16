package com.ivs.app.finance;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 金融分期系统接口配置。密钥只从环境变量或本机安全配置注入，不写入仓库。 */
@Component
@ConfigurationProperties(prefix = "ivs.finance.integration")
public class FinanceIntegrationProperties {
    private boolean enabled;
    private String baseUrl = "";
    private String integrationKey = "";
    private String signingSecret = "";
    private String storeCode = "HQ";
    private boolean pollEnabled;
    private long pollIntervalMs = 60000;
    private long initialDelayMs = 15000;
    private int eventLimit = 100;
    private long signatureMaxSkewMs = 300000;
    private String reconcileCron = "0 15 2 * * *";
    private boolean webhookEnabled = true;

    public boolean isConfigured() {
        return enabled && baseUrl != null && !baseUrl.isBlank()
                && integrationKey != null && !integrationKey.isBlank()
                && signingSecret != null && !signingSecret.isBlank();
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getIntegrationKey() { return integrationKey; }
    public void setIntegrationKey(String integrationKey) { this.integrationKey = integrationKey; }
    public String getSigningSecret() { return signingSecret; }
    public void setSigningSecret(String signingSecret) { this.signingSecret = signingSecret; }
    public String getStoreCode() { return storeCode; }
    public void setStoreCode(String storeCode) { this.storeCode = storeCode; }
    public boolean isPollEnabled() { return pollEnabled; }
    public void setPollEnabled(boolean pollEnabled) { this.pollEnabled = pollEnabled; }
    public long getPollIntervalMs() { return pollIntervalMs; }
    public void setPollIntervalMs(long pollIntervalMs) { this.pollIntervalMs = pollIntervalMs; }
    public long getInitialDelayMs() { return initialDelayMs; }
    public void setInitialDelayMs(long initialDelayMs) { this.initialDelayMs = initialDelayMs; }
    public int getEventLimit() { return eventLimit; }
    public void setEventLimit(int eventLimit) { this.eventLimit = eventLimit; }
    public long getSignatureMaxSkewMs() { return signatureMaxSkewMs; }
    public String getReconcileCron() { return reconcileCron; }
    public void setReconcileCron(String reconcileCron) { this.reconcileCron = reconcileCron; }
    public void setSignatureMaxSkewMs(long signatureMaxSkewMs) { this.signatureMaxSkewMs = signatureMaxSkewMs; }
    public boolean isWebhookEnabled() { return webhookEnabled; }
    public void setWebhookEnabled(boolean webhookEnabled) { this.webhookEnabled = webhookEnabled; }
}