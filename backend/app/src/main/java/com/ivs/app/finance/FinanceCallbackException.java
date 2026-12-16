package com.ivs.app.finance;

/** Webhook 回调处理异常，返回稳定的 CallbackError 结构。 */
public final class FinanceCallbackException extends RuntimeException {
    private final String eventId;
    private final String errorCode;
    private final int httpStatus;

    public FinanceCallbackException(String eventId, String errorCode, String message, int httpStatus) {
        super(message);
        this.eventId = eventId;
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public FinanceCallbackException(String eventId, String errorCode, String message) {
        this(eventId, errorCode, message, 500);
    }

    public String eventId() { return eventId; }
    public String errorCode() { return errorCode; }
    public int httpStatus() { return httpStatus; }
}
