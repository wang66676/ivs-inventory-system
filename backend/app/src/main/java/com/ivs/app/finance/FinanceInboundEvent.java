package com.ivs.app.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** 金融系统入站事件：轮询和 Webhook 共用同一张幂等事件表。 */
@Entity
@Table(name = "finance_inbound_event", schema = "ivs")
public class FinanceInboundEvent {
    @Id UUID id;
    @Column(name = "event_id", nullable = false, unique = true, length = 120) String eventId;
    @Column(name = "event_type", nullable = false, length = 100) String eventType;
    @Column(name = "event_version") Integer eventVersion;
    @Column(name = "occurred_at") Instant occurredAt;
    @Column(name = "source_system", length = 80) String sourceSystem;
    @Column(name = "store_code", length = 60) String storeCode;
    @Column(name = "order_no", length = 120) String orderNo;
    @Column(name = "application_no", length = 100) String applicationNo;
    @Column(name = "scheme_no", length = 100) String schemeNo;
    @Column(name = "contract_no", length = 100) String contractNo;
    @Column(length = 80) String vin;
    @Column(name = "event_status", length = 40) String eventStatus;
    @Column(name = "payload_json", nullable = false) String payloadJson;
    @Column(nullable = false, length = 20) String channel;
    @Column(name = "processing_status", nullable = false, length = 20) String processingStatus;
    @Column(name = "error_message", length = 500) String errorMessage;
    @Column(name = "received_at", nullable = false) Instant receivedAt;
    @Column(name = "processed_at") Instant processedAt;

    protected FinanceInboundEvent() {
    }

    public static FinanceInboundEvent create(String eventId, String eventType, Integer eventVersion,
                                              Instant occurredAt, String sourceSystem, String storeCode,
                                              String orderNo, String applicationNo, String schemeNo,
                                              String contractNo, String vin, String eventStatus,
                                              String payloadJson, String channel) {
        FinanceInboundEvent event = new FinanceInboundEvent();
        event.id = UUID.randomUUID();
        event.eventId = eventId;
        event.eventType = eventType;
        event.eventVersion = eventVersion;
        event.occurredAt = occurredAt;
        event.sourceSystem = sourceSystem;
        event.storeCode = storeCode;
        event.orderNo = orderNo;
        event.applicationNo = applicationNo;
        event.schemeNo = schemeNo;
        event.contractNo = contractNo;
        event.vin = vin;
        event.eventStatus = eventStatus;
        event.payloadJson = payloadJson == null ? "{}" : payloadJson;
        event.channel = channel;
        event.processingStatus = "RECEIVED";
        event.receivedAt = Instant.now();
        return event;
    }

    void markProcessed() {
        this.processingStatus = "PROCESSED";
        this.errorMessage = null;
        this.processedAt = Instant.now();
    }

    void markFailed(String message) {
        this.processingStatus = "FAILED";
        this.errorMessage = message == null ? "事件处理失败" : message.substring(0, Math.min(message.length(), 500));
        this.processedAt = Instant.now();
    }

    boolean processed() {
        return "PROCESSED".equals(processingStatus);
    }

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (receivedAt == null) receivedAt = Instant.now();
        if (processingStatus == null) processingStatus = "RECEIVED";
    }

    public UUID getId() { return id; }
    public String getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public Integer getEventVersion() { return eventVersion; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getSourceSystem() { return sourceSystem; }
    public String getStoreCode() { return storeCode; }
    public String getOrderNo() { return orderNo; }
    public String getApplicationNo() { return applicationNo; }
    public String getSchemeNo() { return schemeNo; }
    public String getContractNo() { return contractNo; }
    public String getVin() { return vin; }
    public String getEventStatus() { return eventStatus; }
    public String getPayloadJson() { return payloadJson; }
    public String getChannel() { return channel; }
    public String getProcessingStatus() { return processingStatus; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getProcessedAt() { return processedAt; }
}
