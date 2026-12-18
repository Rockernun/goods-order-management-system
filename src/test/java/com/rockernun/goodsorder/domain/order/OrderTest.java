package com.rockernun.goodsorder.domain.order;

import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    private static final BuyerId BUYER = new BuyerId("buyer-1");
    private static final Long SALE_ID = 1L;
    private static final long SALE_PRICE = 30_000L;

    private Order newOrder() {
        return new Order(BUYER, SALE_ID, 1, SALE_PRICE);
    }

    private Order newApprovedOrder() {
        Order order = newOrder();

        order.createPaymentAttempt();

        order.applyPaymentApproval("txn-1");

        return order;
    }

    @Nested
    class R4_주문_수량 {

        @Test
        @DisplayName("R4 주문 수량 0은 거부한다")
        void rejectsZero() {
            assertThatThrownBy(() -> new Order(BUYER, SALE_ID, 0, SALE_PRICE))
                    .isInstanceOf(InvalidQuantityException.class);
        }

        @Test
        @DisplayName("R4 주문 수량 음수는 거부한다")
        void rejectsNegative() {
            assertThatThrownBy(() -> new Order(BUYER, SALE_ID, -1, SALE_PRICE))
                    .isInstanceOf(InvalidQuantityException.class);
        }

        @Test
        @DisplayName("R4 주문 수량 1은 받는다")
        void acceptsOne() {
            assertThatCode(() -> new Order(BUYER, SALE_ID, 1, SALE_PRICE))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    class R5_상태_전이 {

        @Test
        @DisplayName("R5 결제 승인 반영으로 결제 대기 주문이 결제 완료로 바뀐다")
        void pendingToPaidViaApproval() {
            Order order = newOrder();
            order.createPaymentAttempt();

            order.applyPaymentApproval("txn-1");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        }

        @Test
        @DisplayName("R5 결제 완료 주문은 출고 요청됨으로 바뀐다")
        void paidToOutboundRequested() {
            Order order = newApprovedOrder();

            order.markOutboundRequested();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.OUTBOUND_REQUESTED);
        }
    }

    @Nested
    class R6_R7_새_결제_시도 {

        @Test
        @DisplayName("R6 결제 완료 주문에는 새 결제 시도를 만들 수 없다")
        void r6PaidCannotCreateNewAttempt() {
            Order order = newApprovedOrder();

            assertThatThrownBy(order::createPaymentAttempt)
                    .isInstanceOf(OrderNotPendingPaymentException.class);
        }

        @Test
        @DisplayName("R6 출고 요청됨 주문에는 새 결제 시도를 만들 수 없다")
        void r6OutboundRequestedCannotCreateNewAttempt() {
            Order order = newApprovedOrder();
            order.markOutboundRequested();

            assertThatThrownBy(order::createPaymentAttempt)
                    .isInstanceOf(OrderNotPendingPaymentException.class);
        }

        @Test
        @DisplayName("R7 진행 중인 결제 시도가 있으면 새 결제 시도를 만들 수 없다")
        void r7InProgressBlocksNewAttempt() {
            Order order = newOrder();
            order.createPaymentAttempt();

            assertThatThrownBy(order::createPaymentAttempt)
                    .isInstanceOf(PaymentInProgressException.class);
        }

        @Test
        @DisplayName("R6·R7 결제 대기이고 진행 중 결제 시도가 없으면 새 결제 시도를 만들 수 있다")
        void canCreateWhenPendingAndNoInProgress() {
            Order order = newOrder();

            PaymentAttempt attempt = order.createPaymentAttempt();

            assertThat(attempt.getStatus()).isEqualTo(PaymentAttemptStatus.REQUESTED);
            assertThat(order.getPaymentAttempts()).hasSize(1);
        }
    }

    @Nested
    class R8_R9_결제_승인_거절_반영 {

        @Test
        @DisplayName("R8 승인 뒤 주문은 결제 완료이고 결제 시도는 승인이다")
        void approvalMovesOrderToPaidAndAttemptToApproved() {
            Order order = newOrder();
            PaymentAttempt attempt = order.createPaymentAttempt();

            order.applyPaymentApproval("txn-1");

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(attempt.getStatus()).isEqualTo(PaymentAttemptStatus.APPROVED);
            assertThat(attempt.getPgTransactionId()).isEqualTo("txn-1");
        }

        @Test
        @DisplayName("R9 거절 뒤 주문은 결제 대기에 남고 결제 시도는 거절이다")
        void declineKeepsOrderPendingAndMarksAttemptDeclined() {
            Order order = newOrder();
            PaymentAttempt attempt = order.createPaymentAttempt();

            order.applyPaymentDecline();

            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(attempt.getStatus()).isEqualTo(PaymentAttemptStatus.DECLINED);
        }
    }

    @Nested
    class 진행_중_결제_시도_없이_반영 {

        @Test
        @DisplayName("ADR-0015 진행 중인 결제 시도가 없으면 결제 승인을 반영할 수 없다")
        void approvalRequiresInProgressAttempt() {
            Order order = newOrder();

            assertThatThrownBy(() -> order.applyPaymentApproval("txn-1"))
                    .isInstanceOf(NoPaymentAttemptInProgressException.class);
        }

        @Test
        @DisplayName("ADR-0015 진행 중인 결제 시도가 없으면 결제 거절을 반영할 수 없다")
        void declineRequiresInProgressAttempt() {
            Order order = newOrder();

            assertThatThrownBy(order::applyPaymentDecline)
                    .isInstanceOf(NoPaymentAttemptInProgressException.class);
        }

        @Test
        @DisplayName("ADR-0015 결제 완료 뒤에는 진행 중인 결제 시도가 없으므로 다시 승인을 반영할 수 없다")
        void cannotReapproveAfterPaid() {
            Order order = newApprovedOrder();

            assertThatThrownBy(() -> order.applyPaymentApproval("txn-2"))
                    .isInstanceOf(NoPaymentAttemptInProgressException.class);
        }
    }

    @Nested
    class R10_출고_요청_전환 {

        @Test
        @DisplayName("R10 결제 대기 주문은 출고 요청됨으로 바뀌지 않는다")
        void pendingCannotBeOutboundRequested() {
            Order order = newOrder();

            assertThatThrownBy(order::markOutboundRequested)
                    .isInstanceOf(OrderStateTransitionException.class);
        }

        @Test
        @DisplayName("R10 이미 출고 요청됨인 주문은 다시 출고 요청됨으로 바뀌지 않는다")
        void outboundRequestedCannotBeOutboundRequestedAgain() {
            Order order = newApprovedOrder();
            order.markOutboundRequested();

            assertThatThrownBy(order::markOutboundRequested)
                    .isInstanceOf(OrderStateTransitionException.class);
        }
    }

    @Nested
    class R11_결제_금액 {

        @Test
        @DisplayName("R11 결제 금액은 주문할 때의 판매 가격과 주문 수량의 곱이다 (수량 1)")
        void priceTimesQuantityForOne() {
            Order order = new Order(BUYER, SALE_ID, 1, 30_000L);

            PaymentAttempt attempt = order.createPaymentAttempt();

            assertThat(attempt.getPaymentAmount()).isEqualTo(30_000L);
        }

        @Test
        @DisplayName("R11 결제 금액은 주문할 때의 판매 가격과 주문 수량의 곱이다 (수량 3)")
        void priceTimesQuantityForThree() {
            Order order = new Order(BUYER, SALE_ID, 3, 30_000L);

            PaymentAttempt attempt = order.createPaymentAttempt();

            assertThat(attempt.getPaymentAmount()).isEqualTo(30_000L * 3);
        }
    }

    @Nested
    class R13_R14_다시_결제 {

        @Test
        @DisplayName("R13 다시 결제하면 새 결제 시도가 요청됨 상태로 만들어진다")
        void retryCreatesNewAttempt() {
            Order order = newOrder();
            PaymentAttempt first = order.createPaymentAttempt();
            order.applyPaymentDecline();

            PaymentAttempt second = order.createPaymentAttempt();

            assertThat(second).isNotSameAs(first);
            assertThat(second.getStatus()).isEqualTo(PaymentAttemptStatus.REQUESTED);
        }

        @Test
        @DisplayName("R14 거절된 결제 시도는 목록에 남는다")
        void declinedAttemptIsRetained() {
            Order order = newOrder();
            order.createPaymentAttempt();
            order.applyPaymentDecline();
            order.createPaymentAttempt();

            assertThat(order.getPaymentAttempts()).hasSize(2);
            assertThat(order.getPaymentAttempts().getFirst().getStatus())
                    .isEqualTo(PaymentAttemptStatus.DECLINED);
        }
    }
}
