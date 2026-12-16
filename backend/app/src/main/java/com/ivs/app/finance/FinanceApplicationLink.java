package com.ivs.app.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/** 进销存销售订单与金融系统融资申请的关联。 */
@Entity
@Table(name = "finance_application_link", schema = "ivs")
public class FinanceApplicationLink {
    @Id UUID id;
    @Column(name = "sales_order_id", nullable = false) UUID salesOrderId;
    @Column(name = "sales_order_no", nullable = false, length = 80) String salesOrderNo;
    @Column(name = "sales_order_line_id", nullable = false) UUID salesOrderLineId;
    @Column(name = "serial_id", nullable = false) UUID serialId;
    @Column(name = "customer_id", nullable = false) UUID customerId;
    @Column(name = "customer_external_id", nullable = false, length = 100) String customerExternalId;
    @Column(name = "vehicle_external_id", nullable = false, length = 100) String vehicleExternalId;
    @Column(nullable = false, length = 80) String vin;
    @Column(name = "finance_order_no", nullable = false, length = 120) String financeOrderNo;
    @Column(name = "store_code", nullable = false, length = 60) String storeCode;
    @Column(name = "finance_company_code", nullable = false, length = 80) String financeCompanyCode;
    @Column(name = "finance_company_name", length = 200) String financeCompanyName;
    @Column(name = "finance_product_code", nullable = false, length = 80) String financeProductCode;
    @Column(name = "finance_product_name", length = 200) String financeProductName;
    @Column(name = "sale_price", nullable = false, precision = 18, scale = 2) BigDecimal salePrice;
    @Column(name = "down_payment", nullable = false, precision = 18, scale = 2) BigDecimal downPayment;
    @Column(name = "requested_amount", nullable = false, precision = 18, scale = 2) BigDecimal requestedAmount;
    @Column(name = "approved_amount", precision = 18, scale = 2) BigDecimal approvedAmount;
    @Column(name = "loan_amount", precision = 18, scale = 2) BigDecimal loanAmount;
    @Column(name = "term_months", nullable = false) int termMonths;
    @Column(name = "loan_type", nullable = false, length = 30) String loanType;
    @Column(name = "nominal_rate", nullable = false, precision = 10, scale = 4) BigDecimal nominalRate;
    @Column(name = "customer_rebate_amount", nullable = false, precision = 18, scale = 2) BigDecimal customerRebateAmount;
    @Column(name = "repayment_mode", nullable = false, length = 30) String repaymentMode;
    @Column(name = "fees_json") String feesJson;
    @Column(name = "gps_device_no", length = 100) String gpsDeviceNo;
    @Column(name = "insurance_policy_no", length = 100) String insurancePolicyNo;
    @Column(length = 300) String remark;
    @Column(name = "application_no", length = 100) String applicationNo;
    @Column(name = "scheme_no", length = 100) String schemeNo;
    @Column(name = "application_status", nullable = false, length = 40) String applicationStatus;
    @Column(name = "approval_status", length = 40) String approvalStatus;
    @Column(name = "rejection_reason", length = 500) String rejectionReason;
    @Column(name = "contract_no", length = 100) String contractNo;
    @Column(name = "contract_status", length = 40) String contractStatus;
    @Column(name = "contract_effective_at") Instant contractEffectiveAt;
    @Column(name = "disbursement_status", length = 40) String disbursementStatus;
    @Column(name = "disbursed_amount", precision = 18, scale = 2) BigDecimal disbursedAmount;
    @Column(name = "disbursed_at") Instant disbursedAt;
    @Column(name = "bank_serial_no", length = 120) String bankSerialNo;
    @Column(name = "disbursement_receipt_id") UUID disbursementReceiptId;
    @Column(name = "cancellation_status", length = 40) String cancellationStatus;
    @Column(name = "cancel_reason", length = 300) String cancelReason;
    @Column(name = "cancelled_at") Instant cancelledAt;
    @Column(name = "last_event_id", length = 120) String lastEventId;
    @Column(name = "last_event_occurred_at") Instant lastEventOccurredAt;
    @Column(name = "last_external_version") Integer lastExternalVersion;
    @Column(name = "sync_error", length = 500) String syncError;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
    @Version @Column(nullable = false) long version;

    protected FinanceApplicationLink() {
    }

    public static FinanceApplicationLink create(UUID orderId, String orderNo, UUID lineId, UUID serialId,
                                                UUID customerId, String financeOrderNo, String storeCode,
                                                String companyCode, String companyName,
                                                String productCode, String productName,
                                                BigDecimal salePrice, BigDecimal downPayment, BigDecimal loanAmount,
                                                int termMonths, String loanType, BigDecimal nominalRate,
                                                BigDecimal customerRebate, String repaymentMode, String feesJson,
                                                String gpsDeviceNo, String insurancePolicyNo, String remark) {
        FinanceApplicationLink link = new FinanceApplicationLink();
        link.id = UUID.randomUUID();
        link.salesOrderId = orderId;
        link.salesOrderNo = orderNo;
        link.salesOrderLineId = lineId;
        link.serialId = serialId;
        link.customerId = customerId;
        link.customerExternalId = customerId.toString();
        link.vehicleExternalId = serialId.toString();
        link.financeOrderNo = financeOrderNo;
        link.storeCode = storeCode;
        link.financeCompanyCode = companyCode;
        link.financeCompanyName = normalize(companyName);
        link.financeProductCode = productCode;
        link.financeProductName = normalize(productName);
        link.salePrice = money(salePrice);
        link.downPayment = money(downPayment);
        link.requestedAmount = money(loanAmount);
        link.loanAmount = money(loanAmount);
        link.termMonths = termMonths;
        link.loanType = loanType;
        link.nominalRate = rate(nominalRate);
        link.customerRebateAmount = money(customerRebate);
        link.repaymentMode = repaymentMode;
        link.feesJson = feesJson;
        link.gpsDeviceNo = normalize(gpsDeviceNo);
        link.insurancePolicyNo = normalize(insurancePolicyNo);
        link.remark = normalize(remark);
        link.applicationStatus = "not_submitted";
        link.createdAt = Instant.now();
        link.updatedAt = link.createdAt;
        return link;
    }

    void updateRequest(UUID lineId, UUID serialId, String financeOrderNo, String companyCode, String companyName,
                       String productCode, String productName, BigDecimal salePrice, BigDecimal downPayment,
                       BigDecimal loanAmount, int termMonths, String loanType, BigDecimal nominalRate,
                       BigDecimal customerRebate, String repaymentMode, String feesJson,
                       String gpsDeviceNo, String insurancePolicyNo, String remark) {
        this.salesOrderLineId = lineId;
        this.serialId = serialId;
        this.vehicleExternalId = serialId.toString();
        this.financeOrderNo = financeOrderNo;
        this.financeCompanyCode = companyCode;
        this.financeCompanyName = normalize(companyName);
        this.financeProductCode = productCode;
        this.financeProductName = normalize(productName);
        this.salePrice = money(salePrice);
        this.downPayment = money(downPayment);
        this.requestedAmount = money(loanAmount);
        this.loanAmount = money(loanAmount);
        this.termMonths = termMonths;
        this.loanType = loanType;
        this.nominalRate = rate(nominalRate);
        this.customerRebateAmount = money(customerRebate);
        this.repaymentMode = repaymentMode;
        this.feesJson = feesJson;
        this.gpsDeviceNo = normalize(gpsDeviceNo);
        this.insurancePolicyNo = normalize(insurancePolicyNo);
        this.remark = normalize(remark);
        this.syncError = null;
        this.updatedAt = Instant.now();
    }

    void setVin(String vin) { this.vin = normalize(vin); }

    void markSubmitting() {
        this.applicationStatus = "submitting";
        this.syncError = null;
        this.updatedAt = Instant.now();
    }

    void markSyncFailed(String message) {
        this.syncError = truncate(message == null ? "金融系统同步失败" : message, 500);
        if (this.applicationNo == null) this.applicationStatus = "sync_failed";
        this.updatedAt = Instant.now();
    }

    void applyCreated(String applicationNo, String schemeNo, String status, Integer externalVersion) {
        this.applicationNo = normalize(applicationNo);
        this.schemeNo = normalize(schemeNo);
        this.applicationStatus = normalizeStatus(status, "submitted");
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.syncError = null;
        this.updatedAt = Instant.now();
    }

    void setApplicationNo(String applicationNo) {
        this.applicationNo = normalize(applicationNo);
        this.updatedAt = Instant.now();
    }

    void setSchemeNo(String schemeNo) {
        this.schemeNo = normalize(schemeNo);
        this.updatedAt = Instant.now();
    }

    void setApplicationStatus(String status) {
        this.applicationStatus = normalizeStatus(status, this.applicationStatus);
        this.updatedAt = Instant.now();
    }

    void applyApproval(String status, BigDecimal approvedAmount, BigDecimal loanAmount, Integer externalVersion) {
        this.applicationStatus = normalizeStatus(status, "approved");
        this.approvalStatus = "approved";
        this.approvedAmount = moneyOrNull(approvedAmount);
        if (loanAmount != null) this.loanAmount = money(loanAmount);
        this.rejectionReason = null;
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }

    void applyRejection(String status, String reason, Integer externalVersion) {
        this.applicationStatus = normalizeStatus(status, "rejected");
        this.approvalStatus = "rejected";
        this.rejectionReason = truncate(normalize(reason), 500);
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }

    void applyContract(String contractNo, String contractStatus, Instant effectiveAt,
                       String applicationStatus, Integer externalVersion) {
        if (contractNo != null) this.contractNo = normalize(contractNo);
        this.contractStatus = normalizeStatus(contractStatus, this.contractStatus);
        if (effectiveAt != null) this.contractEffectiveAt = effectiveAt;
        if (applicationStatus != null) this.applicationStatus = normalizeStatus(applicationStatus, this.applicationStatus);
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }

    void applyDisbursementStatus(String status) {
        this.disbursementStatus = normalizeStatus(status, this.disbursementStatus);
        this.updatedAt = Instant.now();
    }

    void applySnapshotVersion(Integer externalVersion) {
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }
    void applyDisbursement(String status, BigDecimal amount, Instant at, String bankSerialNo,
                           Integer externalVersion) {
        this.disbursementStatus = normalizeStatus(status, "disbursed");
        this.disbursedAmount = moneyOrNull(amount);
        if (at != null) this.disbursedAt = at;
        if (bankSerialNo != null) this.bankSerialNo = normalize(bankSerialNo);
        this.applicationStatus = "disbursed";
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.syncError = null;
        this.updatedAt = Instant.now();
    }

    void applyDisbursementReversed(String reason, Instant at, Integer externalVersion) {
        this.disbursementStatus = "reversed";
        this.applicationStatus = "reversed";
        this.syncError = truncate(normalize(reason), 500);
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }

    void applyCancellation(String status, String reason, Instant cancelledAt, Integer externalVersion) {
        this.cancellationStatus = normalizeStatus(status, "cancelled");
        this.applicationStatus = "cancelled";
        this.cancelReason = truncate(normalize(reason), 300);
        if (cancelledAt != null) this.cancelledAt = cancelledAt;
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }

    void applyContractVoided(String reason, Instant at, Integer externalVersion) {
        this.contractStatus = "voided";
        this.applicationStatus = "voided";
        this.syncError = truncate(normalize(reason), 500);
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        this.updatedAt = Instant.now();
    }

    void markEventProcessed(String eventId, Integer externalVersion, Instant occurredAt) {
        this.lastEventId = normalize(eventId);
        if (externalVersion != null) this.lastExternalVersion = externalVersion;
        if (occurredAt != null) this.lastEventOccurredAt = occurredAt;
        this.updatedAt = Instant.now();
    }

    boolean isStaleEvent(Integer externalVersion, Instant occurredAt) {
        if (externalVersion != null && lastExternalVersion != null) {
            if (externalVersion < lastExternalVersion) return true;
            if (externalVersion.equals(lastExternalVersion) && occurredAt != null
                    && lastEventOccurredAt != null && occurredAt.isBefore(lastEventOccurredAt)) {
                return true;
            }
        }
        return false;
    }

    void setDisbursementReceiptId(UUID receiptId) {
        this.disbursementReceiptId = receiptId;
        this.updatedAt = Instant.now();
    }

    void setSyncError(String value) {
        this.syncError = truncate(normalize(value), 500);
        this.updatedAt = Instant.now();
    }

    @PrePersist void prePersist() {
        Instant now = Instant.now();
        if (id == null) id = UUID.randomUUID();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        if (applicationStatus == null) applicationStatus = "not_submitted";
        if (customerRebateAmount == null) customerRebateAmount = money(BigDecimal.ZERO);
        if (requestedAmount == null) requestedAmount = money(BigDecimal.ZERO);
        if (salePrice == null) salePrice = money(BigDecimal.ZERO);
        if (downPayment == null) downPayment = money(BigDecimal.ZERO);
        if (nominalRate == null) nominalRate = rate(BigDecimal.ZERO);
    }

    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getSalesOrderId() { return salesOrderId; }
    public String getSalesOrderNo() { return salesOrderNo; }
    public UUID getSalesOrderLineId() { return salesOrderLineId; }
    public UUID getSerialId() { return serialId; }
    public UUID getCustomerId() { return customerId; }
    public String getCustomerExternalId() { return customerExternalId; }
    public String getVehicleExternalId() { return vehicleExternalId; }
    public String getVin() { return vin; }
    public String getFinanceOrderNo() { return financeOrderNo; }
    public String getStoreCode() { return storeCode; }
    public String getFinanceCompanyCode() { return financeCompanyCode; }
    public String getFinanceCompanyName() { return financeCompanyName; }
    public String getFinanceProductCode() { return financeProductCode; }
    public String getFinanceProductName() { return financeProductName; }
    public BigDecimal getSalePrice() { return salePrice; }
    public BigDecimal getDownPayment() { return downPayment; }
    public BigDecimal getRequestedAmount() { return requestedAmount; }
    public BigDecimal getApprovedAmount() { return approvedAmount; }
    public BigDecimal getLoanAmount() { return loanAmount; }
    public int getTermMonths() { return termMonths; }
    public String getLoanType() { return loanType; }
    public BigDecimal getNominalRate() { return nominalRate; }
    public BigDecimal getCustomerRebateAmount() { return customerRebateAmount; }
    public String getRepaymentMode() { return repaymentMode; }
    public String getFeesJson() { return feesJson; }
    public String getGpsDeviceNo() { return gpsDeviceNo; }
    public String getInsurancePolicyNo() { return insurancePolicyNo; }
    public String getRemark() { return remark; }
    public String getApplicationNo() { return applicationNo; }
    public String getSchemeNo() { return schemeNo; }
    public String getApplicationStatus() { return applicationStatus; }
    public String getApprovalStatus() { return approvalStatus; }
    public String getRejectionReason() { return rejectionReason; }
    public String getContractNo() { return contractNo; }
    public String getContractStatus() { return contractStatus; }
    public Instant getContractEffectiveAt() { return contractEffectiveAt; }
    public String getDisbursementStatus() { return disbursementStatus; }
    public BigDecimal getDisbursedAmount() { return disbursedAmount; }
    public Instant getDisbursedAt() { return disbursedAt; }
    public String getBankSerialNo() { return bankSerialNo; }
    public UUID getDisbursementReceiptId() { return disbursementReceiptId; }
    public String getCancellationStatus() { return cancellationStatus; }
    public String getCancelReason() { return cancelReason; }
    public Instant getCancelledAt() { return cancelledAt; }
    public String getLastEventId() { return lastEventId; }
    public Instant getLastEventOccurredAt() { return lastEventOccurredAt; }
    public Integer getLastExternalVersion() { return lastExternalVersion; }
    public String getSyncError() { return syncError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }

    private static String normalize(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static String normalizeStatus(String value, String fallback) {
        String normalized = normalize(value);
        return normalized == null ? fallback : normalized.toLowerCase();
    }
    private static String truncate(String value, int max) {
        return value == null ? null : value.substring(0, Math.min(value.length(), max));
    }
    private static BigDecimal money(BigDecimal value) { return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP); }
    private static BigDecimal moneyOrNull(BigDecimal value) { return value == null ? null : money(value); }
    private static BigDecimal rate(BigDecimal value) { return (value == null ? BigDecimal.ZERO : value).setScale(4, RoundingMode.HALF_UP); }
}
