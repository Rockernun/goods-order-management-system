package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.order.OrderJpaRepository;
import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import com.rockernun.goodsorder.application.payment.port.provided.PaymentRequested;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.application.payment.port.required.ApprovePayment;
import com.rockernun.goodsorder.domain.order.OrderNotPendingPaymentException;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.order.PaymentInProgressException;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 결제하기의 동시성 테스트(AC-2.3). HTTP 레이어 없이 RequestPayment를 직접 호출해
 * ADR-0015의 "PG 승인은 한 번만" + 1단계의 ConcurrencyFailureException 경로를 짚는다.
 */
class PaymentConcurrencyTest extends PersistenceAdapterTest {

    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired PlaceOrder placeOrder;
    @Autowired RequestPayment requestPayment;
    @Autowired OrderJpaRepository orderRepo;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @MockitoBean Clock clock;
    @MockitoSpyBean ApprovePayment approvePayment;
    /**
     * 작업 7에서 결제 반영 커밋 뒤 RequestOutbound.request가 불려 주문 상태가 OUTBOUND_REQUESTED로
     * 바뀐다. 동시 결제 10건에서도 출고 요청은 **한 번**이어야 한다 — 아래 verify(times(1))로 짚는다.
     * 반환값은 PAID로 고정해 DB의 "주문 PAID" 단언을 그대로 통과시킨다 — 결제 유스케이스의 동시성
     * 사실(승인 1번, 결제 시도 1개)만 이 테스트의 관심.
     */
    @MockitoBean RequestOutbound requestOutbound;

    @BeforeEach
    void defaultClockAfterSaleStart() {
        org.mockito.BDDMockito.given(clock.instant()).willReturn(AFTER_SALE_START);
        org.mockito.BDDMockito.given(requestOutbound.request(anyLong()))
                .willReturn(OrderStatus.PAID);
    }

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM buyer_purchase").executeUpdate();
            em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 0, confirmed_quantity = 0 WHERE id = 1").executeUpdate();

            return null;
        });
    }

    @Test
    @DisplayName("AC-2.3 같은 주문 동시 결제 10건: PG 승인 1번, 결제 시도 1개, 진행 중 0개, 주문 PAID, 나머지는 PAYMENT_IN_PROGRESS 또는 ORDER_NOT_PENDING_PAYMENT")
    void concurrent10RequestsSingleApproval() throws Exception {
        BuyerId buyerId = new BuyerId("buyer-concurrent");
        OrderPlaced placed = placeOrder.place(buyerId, 1);
        Long orderId = placed.orderId();

        int threadCount = 10;

        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);

        AtomicInteger approvedCount = new AtomicInteger();
        AtomicInteger paymentInProgress = new AtomicInteger();
        AtomicInteger orderNotPending = new AtomicInteger();
        AtomicInteger otherError = new AtomicInteger();

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        try {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        start.await();

                        PaymentRequested result = requestPayment.request(buyerId, orderId, PgApprovalStatus.APPROVED);

                        if (result.pgApprovalStatus() == PgApprovalStatus.APPROVED) {
                            approvedCount.incrementAndGet();
                        } else {
                            otherError.incrementAndGet();
                        }
                    } catch (PaymentInProgressException e) {
                        paymentInProgress.incrementAndGet();
                    } catch (OrderNotPendingPaymentException e) {
                        orderNotPending.incrementAndGet();
                    } catch (Throwable t) {
                        otherError.incrementAndGet();
                    } finally {
                        done.countDown();
                    }
                });
            }

            start.countDown();

            boolean finished = done.await(30, TimeUnit.SECONDS);

            assertThat(finished).as("10 스레드가 30초 안에 끝나지 않았다").isTrue();
        } finally {
            executor.shutdown();

            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(approvedCount.get()).as("승인 1건").isEqualTo(1);
        assertThat(paymentInProgress.get() + orderNotPending.get()).as("나머지 9건은 둘 중 하나").isEqualTo(9);
        assertThat(otherError.get()).as("예기치 못한 예외 수").isZero();

        // PG 승인은 한 번만
        verify(approvePayment, times(1)).approve(anyLong(), anyLong(), eq(PgApprovalStatus.APPROVED));

        // R12: 같은 주문의 동시 결제 10건에도 출고 요청은 한 번만 (ADR-0016).
        verify(requestOutbound, times(1)).request(eq(orderId));

        tx.execute(s -> {
            Long attemptCount = ((Number) em.createNativeQuery(
                            "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult()).longValue();

            assertThat(attemptCount).as("결제 시도 1개").isEqualTo(1L);

            Long inProgressCount = ((Number) em.createNativeQuery(
                            "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id AND status = 'REQUESTED'")
                    .setParameter("id", orderId)
                    .getSingleResult()).longValue();

            assertThat(inProgressCount).as("진행 중 결제 시도 0개").isZero();

            String orderStatus = (String) em.createNativeQuery(
                            "SELECT status FROM orders WHERE id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();

            assertThat(orderStatus).as("주문 PAID").isEqualTo(OrderStatus.PAID.name());

            Object[] saleRow = (Object[]) em.createNativeQuery(
                            "SELECT pending_quantity, confirmed_quantity FROM limited_sale WHERE id = 1")
                    .getSingleResult();

            assertThat(((Number) saleRow[0]).intValue()).as("Sale.pending 0").isZero();
            assertThat(((Number) saleRow[1]).intValue()).as("Sale.confirmed 1").isEqualTo(1);

            Object[] bpRow = (Object[]) em.createNativeQuery(
                            "SELECT pending_quantity, confirmed_quantity FROM buyer_purchase WHERE buyer_id = 'buyer-concurrent'")
                    .getSingleResult();

            assertThat(((Number) bpRow[0]).intValue()).as("BP.pending 0").isZero();
            assertThat(((Number) bpRow[1]).intValue()).as("BP.confirmed 1").isEqualTo(1);

            return null;
        });
    }
}
