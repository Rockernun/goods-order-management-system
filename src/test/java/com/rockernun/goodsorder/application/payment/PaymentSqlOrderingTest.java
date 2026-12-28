package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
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

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

/**
 * ADR-0014의 결제 반영 SQL 순서 — "구매 현황 → 주문(cascade로 결제 시도) → 한정 판매".
 * save(managed)는 SQL을 안 보내므로 orderStore.flush()가 그 자리에 들어 있다.
 * saleStore.confirmPayment가 불리는 순간 orders 행이 이미 X lock으로 잠겨 있는지를
 * 별도 커넥션의 SELECT ... FOR UPDATE NOWAIT로 짚는다.
 * NOWAIT이 즉시 실패(MySQL 3572)하면 "flush가 잘 돌아 주문 UPDATE가 먼저 나갔다"의 증거.
 */
class PaymentSqlOrderingTest extends PersistenceAdapterTest {

    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired PlaceOrder placeOrder;
    @Autowired RequestPayment requestPayment;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired DataSource dataSource;

    @MockitoBean Clock clock;
    @MockitoSpyBean LimitedSaleStore saleStore;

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
    @DisplayName("ADR-0014 saleStore.confirmPayment 호출 시점에 orders 행이 이미 X lock (orderStore.flush()가 Order·PaymentAttempt UPDATE·INSERT를 먼저 보낸다)")
    void ordersAreLockedWhenSaleConfirmIsCalled() {
        OrderPlaced placed = placeOrder.place(new BuyerId("buyer-sql-order"), 1);
        Long orderId = placed.orderId();

        AtomicReference<SQLException> nowaitFailure = new AtomicReference<>();

        doAnswer(invocation -> {
            try (Connection conn = dataSource.getConnection()) {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT id FROM orders WHERE id = ? FOR UPDATE NOWAIT")) {
                    ps.setLong(1, orderId);
                    ps.executeQuery();
                }
                conn.commit();
            } catch (SQLException e) {
                nowaitFailure.set(e);
            }
            return invocation.callRealMethod();
        }).when(saleStore).confirmPayment(anyLong(), anyInt());

        requestPayment.request(new BuyerId("buyer-sql-order"), orderId, PgApprovalStatus.APPROVED);

        SQLException failure = nowaitFailure.get();
        assertThat((Throwable) failure)
                .as("orders 행이 이미 X lock이어야 — NOWAIT이 MySQL 3572(ER_LOCK_NOWAIT)로 실패해야 한다")
                .isNotNull();
        assertThat(failure.getErrorCode())
                .as("MySQL ER_LOCK_NOWAIT(3572)")
                .isEqualTo(3572);
    }
}
