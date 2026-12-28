package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.application.payment.port.required.ApprovePayment;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

/**
 * ADR-0015의 트랜잭션 가드 두 자리:
 * (1) 바깥 트랜잭션 안에서 request를 부르면 IllegalTransactionStateException. @Transactional(NEVER)가 짚는다.
 * (2) PG 포트 호출 중에는 활성 트랜잭션이 없다. NEVER는 바깥에서 들어오는 트랜잭션만 막는다 —
 *     PG 호출이 1단계/3단계 빈 안으로 "옮겨지는 실수"는 이 테스트가 잡는다.
 */
class PaymentTxGuardTest extends PersistenceAdapterTest {

    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired PlaceOrder placeOrder;
    @Autowired RequestPayment requestPayment;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @MockitoBean Clock clock;
    @MockitoSpyBean ApprovePayment approvePayment;

    @BeforeEach
    void defaultClockAfterSaleStart() {
        org.mockito.BDDMockito.given(clock.instant()).willReturn(AFTER_SALE_START);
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
    @DisplayName("ADR-0015 바깥 트랜잭션 안에서 request를 호출하면 IllegalTransactionStateException이 터진다")
    void requestRejectsIfCalledInsideTransaction() {
        assertThatThrownBy(() -> tx.execute(status -> {
            requestPayment.request(new BuyerId("buyer-tx-guard"), 999L, PgApprovalStatus.APPROVED);

            return null;
        })).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("ADR-0015 PG 포트가 불리는 순간에는 활성 트랜잭션이 없다 (2단계는 트랜잭션 밖)")
    void pgCalledOutsideTransaction() {
        OrderPlaced placed = placeOrder.place(new BuyerId("buyer-pg-tx"), 1);
        Long orderId = placed.orderId();

        AtomicBoolean activeAtPgCall = new AtomicBoolean(true);  // default true — PG가 안 불리면 true로 남아 red가 뜬다

        doAnswer(invocation -> {
            activeAtPgCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(approvePayment).approve(anyLong(), anyLong(), any(PgApprovalStatus.class));

        requestPayment.request(new BuyerId("buyer-pg-tx"), orderId, PgApprovalStatus.APPROVED);

        assertThat(activeAtPgCall.get())
                .as("PG 호출이 1단계/3단계 빈 안으로 옮겨지면 활성 트랜잭션 true가 된다")
                .isFalse();
    }
}
