package com.rockernun.goodsorder.adapter.web.payment;

import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;

public record PaymentRequest(PgApprovalStatus pgApprovalStatus) {
}
