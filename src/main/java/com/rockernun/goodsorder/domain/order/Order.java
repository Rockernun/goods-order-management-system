package com.rockernun.goodsorder.domain.order;

import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.Entity;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

    private Long id;
    private Long version;
    private BuyerId buyerId;
    private Long limitedSaleId;
    private int orderQuantity;
    private long salePriceAtOrder;
    private OrderStatus status;
    private List<PaymentAttempt> paymentAttempts;

    public Order(BuyerId buyerId, Long limitedSaleId, int orderQuantity, long salePriceAtOrder) {
        if (orderQuantity < 1) {
            throw new InvalidQuantityException();
        }
        this.buyerId = buyerId;
        this.limitedSaleId = limitedSaleId;
        this.orderQuantity = orderQuantity;
        this.salePriceAtOrder = salePriceAtOrder;
        this.status = OrderStatus.PENDING_PAYMENT;
        this.paymentAttempts = new ArrayList<>();
    }

    public List<PaymentAttempt> getPaymentAttempts() {
        return Collections.unmodifiableList(paymentAttempts);
    }

    public PaymentAttempt createPaymentAttempt() {
        if (status != OrderStatus.PENDING_PAYMENT) {
            throw new OrderNotPendingPaymentException();
        }
        if (hasPaymentInProgress()) {
            throw new PaymentInProgressException();
        }
        long amount = (long) orderQuantity * salePriceAtOrder;
        PaymentAttempt attempt = new PaymentAttempt(amount);
        paymentAttempts.add(attempt);
        return attempt;
    }

    public void applyPaymentApproval(String pgTransactionId) {
        PaymentAttempt inProgress = findInProgressAttempt();
        inProgress.approve(pgTransactionId);
        markPaid();
    }

    public void applyPaymentDecline() {
        PaymentAttempt inProgress = findInProgressAttempt();
        inProgress.decline();
        // R9: 주문 상태는 결제 대기에 남는다.
    }

    public void markOutboundRequested() {
        if (status != OrderStatus.PAID) {
            throw new OrderStateTransitionException();
        }
        this.status = OrderStatus.OUTBOUND_REQUESTED;
    }

    private PaymentAttempt findInProgressAttempt() {
        // R7로 진행 중인 결제 시도는 최대 하나다.
        return paymentAttempts.stream()
                .filter(a -> a.getStatus() == PaymentAttemptStatus.REQUESTED)
                .findFirst()
                .orElseThrow(NoPaymentAttemptInProgressException::new);
    }

    private boolean hasPaymentInProgress() {
        return paymentAttempts.stream()
                .anyMatch(a -> a.getStatus() == PaymentAttemptStatus.REQUESTED);
    }

    private void markPaid() {
        if (status != OrderStatus.PENDING_PAYMENT) {
            throw new OrderStateTransitionException();
        }
        this.status = OrderStatus.PAID;
    }
}
