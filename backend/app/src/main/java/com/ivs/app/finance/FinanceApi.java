package com.ivs.app.finance;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 金融分期模块对外 API 契约。 */
public final class FinanceApi {
    private FinanceApi() {
    }

    public record SubmitFinanceApplicationCommand(
            UUID salesOrderId, UUID serialId,
            String financeCompanyCode, String financeCompanyName,
            String financeProductCode, String financeProductName,
            BigDecimal downPayment, BigDecimal loanAmount, int termMonths,
            String loanType, BigDecimal nominalRate, BigDecimal customerRebateAmount,
            String repaymentMode, List<Map<String, Object>> fees,
            String gpsDeviceNo, String insurancePolicyNo, String remark
    ) {
    }

    public record UpdateFinanceApplicationCommand(
            BigDecimal downPayment, BigDecimal loanAmount, int termMonths,
            String loanType, BigDecimal nominalRate, BigDecimal customerRebateAmount,
            String repaymentMode, List<Map<String, Object>> fees,
            String financeCompanyCode, String financeCompanyName,
            String financeProductCode, String financeProductName,
            String gpsDeviceNo, String insurancePolicyNo, String remark,
            String changeReason
    ) {
    }

    public record CancelFinanceApplicationCommand(String reason, String requestedBy, String remark) {
    }

    public record ResolveExceptionCommand(String action, String remark) {
    }

    public record FinanceApplicationView(
            UUID id, UUID salesOrderId, String salesOrderNo, String orderStatus, UUID salesOrderLineId,
            UUID serialId, String vin, UUID customerId, String financeOrderNo, String storeCode,
            String financeCompanyCode, String financeCompanyName, String financeProductCode, String financeProductName,
            BigDecimal salePrice, BigDecimal downPayment, BigDecimal requestedAmount, BigDecimal approvedAmount,
            BigDecimal loanAmount, int termMonths, String loanType, BigDecimal nominalRate,
            BigDecimal customerRebateAmount, String repaymentMode, String feesJson,
            String gpsDeviceNo, String insurancePolicyNo, String remark,
            String applicationNo, String schemeNo, String applicationStatus, String approvalStatus,
            String rejectionReason, String contractNo, String contractStatus, Instant contractEffectiveAt,
            String disbursementStatus, BigDecimal disbursedAmount, Instant disbursedAt, String bankSerialNo,
            UUID disbursementReceiptId, String cancellationStatus, String cancelReason, Instant cancelledAt,
            String lastEventId, Instant lastEventOccurredAt, Integer lastExternalVersion, String syncError,
            Instant createdAt, Instant updatedAt
    ) {
        public static FinanceApplicationView from(FinanceApplicationLink link, String orderStatus) {
            return new FinanceApplicationView(link.getId(), link.getSalesOrderId(), link.getSalesOrderNo(),
                    orderStatus, link.getSalesOrderLineId(), link.getSerialId(), link.getVin(), link.getCustomerId(),
                    link.getFinanceOrderNo(), link.getStoreCode(), link.getFinanceCompanyCode(),
                    link.getFinanceCompanyName(), link.getFinanceProductCode(), link.getFinanceProductName(),
                    link.getSalePrice(), link.getDownPayment(), link.getRequestedAmount(), link.getApprovedAmount(),
                    link.getLoanAmount(), link.getTermMonths(), link.getLoanType(), link.getNominalRate(),
                    link.getCustomerRebateAmount(), link.getRepaymentMode(), link.getFeesJson(),
                    link.getGpsDeviceNo(), link.getInsurancePolicyNo(), link.getRemark(), link.getApplicationNo(),
                    link.getSchemeNo(), link.getApplicationStatus(), link.getApprovalStatus(), link.getRejectionReason(),
                    link.getContractNo(), link.getContractStatus(), link.getContractEffectiveAt(),
                    link.getDisbursementStatus(), link.getDisbursedAmount(), link.getDisbursedAt(),
                    link.getBankSerialNo(), link.getDisbursementReceiptId(), link.getCancellationStatus(),
                    link.getCancelReason(), link.getCancelledAt(), link.getLastEventId(), link.getLastEventOccurredAt(),
                    link.getLastExternalVersion(), link.getSyncError(), link.getCreatedAt(), link.getUpdatedAt());
        }
    }

    public record FinanceEventView(
            UUID id, String eventId, String eventType, Integer eventVersion, Instant occurredAt,
            String sourceSystem, String storeCode, String orderNo, String applicationNo, String schemeNo,
            String contractNo, String vin, String eventStatus, String channel, String processingStatus,
            String errorMessage, Instant receivedAt, Instant processedAt
    ) {
        public static FinanceEventView from(FinanceInboundEvent event) {
            return new FinanceEventView(event.getId(), event.getEventId(), event.getEventType(),
                    event.getEventVersion(), event.getOccurredAt(), event.getSourceSystem(), event.getStoreCode(),
                    event.getOrderNo(), event.getApplicationNo(), event.getSchemeNo(), event.getContractNo(),
                    event.getVin(), event.getEventStatus(), event.getChannel(), event.getProcessingStatus(),
                    event.getErrorMessage(), event.getReceivedAt(), event.getProcessedAt());
        }
    }

    public record FinanceExceptionView(
            UUID id, UUID applicationId, String applicationNo, String orderNo, String vin,
            String eventId, String eventType, String reason, String payloadJson, String status,
            String resolutionAction, String resolutionRemark, UUID resolvedBy, Instant createdAt, Instant resolvedAt
    ) {
        public static FinanceExceptionView from(FinanceExceptionTask task) {
            return new FinanceExceptionView(task.getId(), task.getApplicationId(), task.getApplicationNo(),
                    task.getOrderNo(), task.getVin(), task.getEventId(), task.getEventType(), task.getReason(),
                    task.getPayloadJson(), task.getStatus(), task.getResolutionAction(),
                    task.getResolutionRemark(), task.getResolvedBy(), task.getCreatedAt(), task.getResolvedAt());
        }
    }

    public record FinanceIntegrationStatusView(
            boolean configured, boolean enabled, boolean pollEnabled, boolean webhookEnabled,
            String baseUrl, String storeCode, String webhookPath, String lastCursor, Instant cursorUpdatedAt,
            long openExceptionCount, long pendingDisbursementCount, int scheduleFailureCount
    ) {
    }

    public record FinancePollResultView(
            int fetched, int processed, int duplicates, int failed,
            String cursor, boolean hasMore, String error
    ) {
    }

    public record FinanceCallbackAck(boolean ok, String eventId, boolean received, boolean duplicate,
                                     Instant processedAt) {
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record FinanceCallbackError(boolean ok, String eventId, String error, String errorCode) {
    }
}
