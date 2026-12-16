package com.ivs.sales.order;

/** 销售结算方式：全款、内部客户分期（以租代售）或由金融公司直接向经销商放款。 */
public enum PaymentMode {
    CASH,
    INSTALLMENT,
    FINANCE
}
