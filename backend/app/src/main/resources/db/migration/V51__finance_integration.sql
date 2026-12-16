-- V51：金融分期系统对接（融资申请、入站事件、游标、异常任务）
CREATE TABLE ivs.finance_application_link (
    id uuid PRIMARY KEY,
    sales_order_id uuid NOT NULL,
    sales_order_no varchar(80) NOT NULL,
    sales_order_line_id uuid NOT NULL,
    serial_id uuid NOT NULL,
    customer_id uuid NOT NULL,
    customer_external_id varchar(100) NOT NULL,
    vehicle_external_id varchar(100) NOT NULL,
    vin varchar(80) NOT NULL,
    finance_order_no varchar(120) NOT NULL,
    store_code varchar(60) NOT NULL,
    finance_company_code varchar(80) NOT NULL,
    finance_company_name varchar(200),
    finance_product_code varchar(80) NOT NULL,
    finance_product_name varchar(200),
    sale_price numeric(18,2) NOT NULL,
    down_payment numeric(18,2) NOT NULL,
    requested_amount numeric(18,2) NOT NULL,
    approved_amount numeric(18,2),
    loan_amount numeric(18,2),
    term_months integer NOT NULL,
    loan_type varchar(30) NOT NULL,
    nominal_rate numeric(10,4) NOT NULL,
    customer_rebate_amount numeric(18,2) NOT NULL DEFAULT 0,
    repayment_mode varchar(30) NOT NULL,
    fees_json text,
    gps_device_no varchar(100),
    insurance_policy_no varchar(100),
    remark varchar(300),
    application_no varchar(100),
    scheme_no varchar(100),
    application_status varchar(40) NOT NULL,
    approval_status varchar(40),
    rejection_reason varchar(500),
    contract_no varchar(100),
    contract_status varchar(40),
    contract_effective_at timestamp with time zone,
    disbursement_status varchar(40),
    disbursed_amount numeric(18,2),
    disbursed_at timestamp with time zone,
    bank_serial_no varchar(120),
    disbursement_receipt_id uuid,
    cancellation_status varchar(40),
    cancel_reason varchar(300),
    cancelled_at timestamp with time zone,
    last_event_id varchar(120),
    last_event_occurred_at timestamp with time zone,
    last_external_version integer,
    sync_error varchar(500),
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    version bigint NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uk_finance_app_order_vin ON ivs.finance_application_link (sales_order_id, vin);
CREATE UNIQUE INDEX uk_finance_app_no ON ivs.finance_application_link (application_no);
CREATE INDEX idx_finance_app_order ON ivs.finance_application_link (sales_order_id);
CREATE INDEX idx_finance_app_status ON ivs.finance_application_link (application_status, updated_at);

CREATE TABLE ivs.finance_inbound_event (
    id uuid PRIMARY KEY,
    event_id varchar(120) NOT NULL,
    event_type varchar(100) NOT NULL,
    event_version integer,
    occurred_at timestamp with time zone,
    source_system varchar(80),
    store_code varchar(60),
    order_no varchar(120),
    application_no varchar(100),
    scheme_no varchar(100),
    contract_no varchar(100),
    vin varchar(80),
    event_status varchar(40),
    payload_json text NOT NULL,
    channel varchar(20) NOT NULL,
    processing_status varchar(20) NOT NULL,
    error_message varchar(500),
    received_at timestamp with time zone NOT NULL,
    processed_at timestamp with time zone
);
CREATE UNIQUE INDEX uk_finance_event_id ON ivs.finance_inbound_event (event_id);
CREATE INDEX idx_finance_event_app ON ivs.finance_inbound_event (application_no, received_at);

CREATE TABLE ivs.finance_integration_cursor (
    cursor_key varchar(80) PRIMARY KEY,
    cursor_value varchar(150),
    updated_at timestamp with time zone NOT NULL
);

CREATE TABLE ivs.finance_exception_task (
    id uuid PRIMARY KEY,
    application_id uuid,
    application_no varchar(100),
    order_no varchar(120),
    vin varchar(80),
    event_id varchar(120),
    event_type varchar(100),
    reason varchar(500) NOT NULL,
    payload_json text,
    status varchar(20) NOT NULL,
    resolution_action varchar(40),
    resolution_remark varchar(500),
    resolved_by uuid,
    created_at timestamp with time zone NOT NULL,
    resolved_at timestamp with time zone
);
CREATE INDEX idx_finance_exception_status ON ivs.finance_exception_task (status, created_at);
