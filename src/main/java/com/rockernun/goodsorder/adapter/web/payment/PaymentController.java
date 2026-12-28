package com.rockernun.goodsorder.adapter.web.payment;

import com.rockernun.goodsorder.application.payment.port.provided.PaymentRequested;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders/{orderId}/payments")
class PaymentController {

    private final RequestPayment requestPayment;

    PaymentController(RequestPayment requestPayment) {
        this.requestPayment = requestPayment;
    }

    @PostMapping
    ResponseEntity<PaymentResponse> request(
            @PathVariable Long orderId,
            @RequestHeader(name = "X-Buyer-Id", required = false) String buyerIdHeader,
            @RequestBody PaymentRequest request) {
        BuyerId buyerId = new BuyerId(buyerIdHeader);  // AC-1.1, AC-1.10 (여기서 throw)

        PaymentRequested result = requestPayment.request(buyerId, orderId, request.pgApprovalStatus());

        return ResponseEntity.ok(new PaymentResponse(
                result.paymentAttemptId(),
                result.pgApprovalStatus().name(),
                result.orderStatus().name()));
    }
}
