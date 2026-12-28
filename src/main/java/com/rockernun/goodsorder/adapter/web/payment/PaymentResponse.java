package com.rockernun.goodsorder.adapter.web.payment;

public record PaymentResponse(
        Long paymentAttemptId,
        String pgApprovalStatus,
        String orderStatus
) {
}
