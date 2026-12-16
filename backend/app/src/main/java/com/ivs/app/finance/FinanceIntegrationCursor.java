package com.ivs.app.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** 持久化金融事件游标，服务重启后从上次成功事件继续。 */
@Entity
@Table(name = "finance_integration_cursor", schema = "ivs")
public class FinanceIntegrationCursor {
    @Id
    @Column(name = "cursor_key", length = 80)
    String cursorKey;
    @Column(name = "cursor_value", length = 150)
    String cursorValue;
    @Column(name = "updated_at", nullable = false)
    Instant updatedAt;

    protected FinanceIntegrationCursor() {
    }

    public static FinanceIntegrationCursor create(String key, String value) {
        FinanceIntegrationCursor cursor = new FinanceIntegrationCursor();
        cursor.cursorKey = key;
        cursor.cursorValue = value;
        cursor.updatedAt = Instant.now();
        return cursor;
    }

    void update(String value) {
        this.cursorValue = value;
        this.updatedAt = Instant.now();
    }

    public String getCursorKey() { return cursorKey; }
    public String getCursorValue() { return cursorValue; }
    public Instant getUpdatedAt() { return updatedAt; }
}
