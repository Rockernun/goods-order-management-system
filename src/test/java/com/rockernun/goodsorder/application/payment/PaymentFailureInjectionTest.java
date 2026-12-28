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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

/**
 * AC-2.11: 결제 반영(R17)의 변경 하나가 실패하면 결제 시도의 승인·주문의 PAID·수량 이동을 모두 되돌린다.
 * 받아들인 한계 2(Spec 01): 1단계가 커밋한 결제 시도는 REQUESTED로 남는다. R7이 그 주문의 새 결제를 막는다.
 */
@ExtendWith(OutputCaptureExtension.class)
class PaymentFailureInjectionTest extends PersistenceAdapterTest {

    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired PlaceOrder placeOrder;
    @Autowired RequestPayment requestPayment;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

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
    @DisplayName("AC-2.11 결제 반영의 한정 판매 UPDATE가 실패하면 3단계 전체가 롤백된다 — 결제 시도 REQUESTED 유지, 주문 PENDING_PAYMENT, 수량 그대로 (받아들인 한계 2)")
    void applyStageFailureRollsBackThirdStage() {
        OrderPlaced placed = placeOrder.place(new BuyerId("buyer-fail"), 1);
        Long orderId = placed.orderId();

        // 3단계의 "구매 현황 → 주문·시도(orderStore.flush()) → 한정 판매" 중 마지막 UPDATE가 실패하도록 주입.
        // 앞 두 변경(BP pending→confirmed, Order.PAID + PaymentAttempt.APPROVED)이 flush로 이미
        // DB에 반영된 상태에서 3단계 트랜잭션 롤백이 짚인다. placeOrder의 reservePendingQuantity는
        // 그대로 real method로 돌아 주문을 만든다.
        doThrow(new RuntimeException("주입된 결제 반영 실패"))
                .when(saleStore).confirmPayment(anyLong(), anyInt());

        assertThatThrownBy(() -> requestPayment.request(
                new BuyerId("buyer-fail"), orderId, PgApprovalStatus.APPROVED))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("주입된 결제 반영 실패");

        tx.execute(s -> {
            // 받아들인 한계 2: 1단계가 커밋한 결제 시도는 REQUESTED로 남는다 (APPROVED가 아니다).
            Object[] paRow = (Object[]) em.createNativeQuery(
                            "SELECT status, pg_transaction_id FROM payment_attempt WHERE order_id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();
            assertThat((String) paRow[0]).as("결제 시도 REQUESTED 유지").isEqualTo("REQUESTED");
            assertThat((String) paRow[1]).as("pg_transaction_id는 3단계 롤백으로 저장되지 않음").isNull();

            // 주문은 PENDING_PAYMENT로 되돌아간다.
            String orderStatus = (String) em.createNativeQuery(
                            "SELECT status FROM orders WHERE id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();
            assertThat(orderStatus).as("주문 PENDING_PAYMENT로 롤백").isEqualTo("PENDING_PAYMENT");

            // 한정 판매·구매 현황 수량은 주문 받기 직후 값 그대로 (pending=1, confirmed=0).
            Object[] saleRow = (Object[]) em.createNativeQuery(
                            "SELECT pending_quantity, confirmed_quantity FROM limited_sale WHERE id = 1")
                    .getSingleResult();
            assertThat(((Number) saleRow[0]).intValue()).as("Sale.pending 1").isEqualTo(1);
            assertThat(((Number) saleRow[1]).intValue()).as("Sale.confirmed 0").isZero();

            Object[] bpRow = (Object[]) em.createNativeQuery(
                            "SELECT pending_quantity, confirmed_quantity FROM buyer_purchase WHERE buyer_id = 'buyer-fail'")
                    .getSingleResult();
            assertThat(((Number) bpRow[0]).intValue()).as("BP.pending 1 (3단계 롤백으로 confirm 안 됨)").isEqualTo(1);
            assertThat(((Number) bpRow[1]).intValue()).as("BP.confirmed 0").isZero();

            return null;
        });
    }

    @Test
    @DisplayName("ADR-0015 3단계 실패 시 로그에 orderId·paymentAttemptId·pgTransactionId가 남는다 (슬라이스 3 PG 재조회의 입력)")
    void failureLogIncludesIds(CapturedOutput output) {
        OrderPlaced placed = placeOrder.place(new BuyerId("buyer-log"), 1);
        Long orderId = placed.orderId();

        doThrow(new RuntimeException("주입된 결제 반영 실패"))
                .when(saleStore).confirmPayment(anyLong(), anyInt());

        assertThatThrownBy(() -> requestPayment.request(
                new BuyerId("buyer-log"), orderId, PgApprovalStatus.APPROVED))
                .isInstanceOf(RuntimeException.class);

        // 1단계가 커밋한 결제 시도의 ID (REQUESTED로 남아 있다).
        Long paymentAttemptId = ((Number) em.createNativeQuery(
                        "SELECT id FROM payment_attempt WHERE order_id = :id AND status = 'REQUESTED'")
                .setParameter("id", orderId)
                .getSingleResult()).longValue();

        assertThat(output.getAll())
                .as("로그에 orderId가 실제 값으로 남아야 한다")
                .contains("orderId=" + orderId);
        assertThat(output.getAll())
                .as("로그에 paymentAttemptId가 DB의 실제 ID로 남아야 한다 (null 아님)")
                .contains("paymentAttemptId=" + paymentAttemptId);
        assertThat(output.getAll())
                .as("로그에 PG 거래 ID가 남아 슬라이스 3 재조회의 입력이 된다")
                .contains("pgTransactionId=PG-");
    }
}
