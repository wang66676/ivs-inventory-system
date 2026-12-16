package com.ivs.app.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** 金融事件或放款冲正需要人工处理的异常任务。 */
@Entity
@Table(name = "finance_exception_task", schema = "ivs")
public class FinanceExceptionTask {
    @Id UUID id;
    @Column(name = "application_id") UUID applicationId;
    @Column(name = "application_no", length = 100) String applicationNo;
    @Column(name = "order_no", length = 120) String orderNo;
    @Column(length = 80) String vin;
    @Column(name = "event_id", length = 120) String eventId;
    @Column(name = "event_type", length = 100) String eventType;
    @Column(nullable = false, length = 500) String reason;
    @Column(name = "payload_json") String payloadJson;
    @Column(nullable = false, length = 20) String status;
    @Column(name = "resolution_action", length = 40) String resolutionAction;
    @Column(name = "resolution_remark", length = 500) String resolutionRemark;
    @Column(name = "resolved_by") UUID resolvedBy;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "resolved_at") Instant resolvedAt;

    protected FinanceExceptionTask() {
    }

    public static FinanceExceptionTask create(UUID applicationId, String applicationNo, String orderNo, String vin,
                                              String eventId, String eventType, String reason, String payloadJson) {
        FinanceExceptionTask task = new FinanceExceptionTask();
        task.id = UUID.randomUUID();
        task.applicationId = applicationId;
        task.applicationNo = applicationNo;
        task.orderNo = orderNo;
        task.vin = vin;
        task.eventId = eventId;
        task.eventType = eventType;
        task.reason = reason == null || reason.isBlank() ? "需要人工核查" : reason.substring(0, Math.min(reason.length(), 500));
        task.payloadJson = payloadJson;
        task.status = "OPEN";
        task.createdAt = Instant.now();
        return task;
    }

    void resolve(String status, String action, String remark, UUID operatorId) {
        this.status = status;
        this.resolutionAction = action;
        this.resolutionRemark = remark == null ? null : remark.substring(0, Math.min(remark.length(), 500));
        this.resolvedBy = operatorId;
        this.resolvedAt = Instant.now();
    }

    @PrePersist void prePersist() {
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = Instant.now();
        if (status == null) status = "OPEN";
    }

    public UUID getId() { return id; }
    public UUID getApplicationId() { return applicationId; }
    public String getApplicationNo() { return applicationNo; }
    public String getOrderNo() { return orderNo; }
    public String getVin() { return vin; }
    public String getEventId() { return eventId; }
    public String getEventType() { return eventType; }
    public String getReason() { return reason; }
    public String getPayloadJson() { return payloadJson; }
    public String getStatus() { return status; }
    public String getResolutionAction() { return resolutionAction; }
    public String getResolutionRemark() { return resolutionRemark; }
    public UUID getResolvedBy() { return resolvedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
