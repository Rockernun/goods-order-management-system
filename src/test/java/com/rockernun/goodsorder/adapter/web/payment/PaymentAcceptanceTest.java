package com.rockernun.goodsorder.adapter.web.payment;

import com.jayway.jsonpath.JsonPath;
import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.required.ApprovePayment;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.BDDMockito;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 결제하기 API 수용 테스트(Spec 01 목표 2). 거부 경로부터 짚는다.
 * 시드 LimitedSale(id=1, allocated=100, purchase_limit=1, price=30_000, saleStartAt=2020-01-01Z)을 쓴다.
 */
@AutoConfigureMockMvc
class PaymentAcceptanceTest extends PersistenceAdapterTest {

    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @MockitoBean Clock clock;
    @MockitoSpyBean ApprovePayment approvePayment;
    /**
     * 작업 7에서 결제 반영 커밋 뒤 RequestOutbound.request가 불려 주문 상태가 OUTBOUND_REQUESTED로
     * 바뀐다. 이 테스트들의 단언은 "결제 반영까지의 상태(PAID/PENDING_PAYMENT)"만 짚으므로, 출고
     * 유스케이스를 Mock으로 끊고 결제 유스케이스까지만 집중한다.
     */
    @MockitoBean RequestOutbound requestOutbound;

    @BeforeEach
    void defaultClockAfterSaleStart() {
        BDDMockito.given(clock.instant()).willReturn(AFTER_SALE_START);
        BDDMockito.given(requestOutbound.request(ArgumentMatchers.anyLong()))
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

    /**
     * 주문 하나를 만든 뒤 그 orderId를 돌려준다.
     * POST /orders로 만들어 실제 주문 흐름을 그대로 쓴다.
     */
    private long placeOrderAs(String buyerId) throws Exception {
        String response = mockMvc.perform(post("/orders")
                        .header("X-Buyer-Id", buyerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return JsonPath.parse(response).read("$.orderId", Number.class).longValue();
    }

    @Nested
    class AC_1_1_1_10_구매자_ID_헤더_결제 {

        @Test
        @DisplayName("AC-1.1 결제 API에 X-Buyer-Id 헤더 없음 → 400 BUYER_ID_REQUIRED")
        void missingHeaderIsRejected() throws Exception {
            long orderId = placeOrderAs("buyer-h");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BUYER_ID_REQUIRED"));
        }

        @Test
        @DisplayName("AC-1.1 X-Buyer-Id 공백만 → 400 BUYER_ID_REQUIRED")
        void whitespaceHeaderIsRejected() throws Exception {
            long orderId = placeOrderAs("buyer-w");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "   ")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BUYER_ID_REQUIRED"));
        }

        @Test
        @DisplayName("AC-1.10 X-Buyer-Id 형식 불량(언더스코어 포함) → 400 INVALID_BUYER_ID")
        void invalidCharactersInHeader() throws Exception {
            long orderId = placeOrderAs("buyer-f");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer_bad")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_BUYER_ID"));
        }
    }

    @Nested
    class AC_2_2_다른_구매자 {

        @Test
        @DisplayName("AC-2.2 다른 구매자의 결제 요청은 404 ORDER_NOT_FOUND")
        void differentBuyerIsRejected() throws Exception {
            long orderId = placeOrderAs("buyer-a");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-b")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        }
    }

    @Nested
    class AC_4_4_다른_구매자와_없는_주문의_응답이_같다 {

        @Test
        @DisplayName("AC-4.4 다른 구매자의 주문과 없는 주문의 응답(상태·code·메시지·body)이 완전히 같다")
        void otherBuyerAndMissingOrderProduceSameResponse() throws Exception {
            long otherBuyerOrderId = placeOrderAs("buyer-a");
            long missingOrderId = 999_999L;

            MvcResult other = mockMvc.perform(post("/orders/" + otherBuyerOrderId + "/payments")
                            .header("X-Buyer-Id", "buyer-b")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                    .andReturn();

            MvcResult missing = mockMvc.perform(post("/orders/" + missingOrderId + "/payments")
                            .header("X-Buyer-Id", "buyer-b")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"))
                    .andReturn();

            assertThat(missing.getResponse().getStatus()).isEqualTo(other.getResponse().getStatus());
            assertThat(missing.getResponse().getContentAsString())
                    .as("body가 완전히 같다 (주문이 있는지를 다른 구매자에게 알리지 않는다)")
                    .isEqualTo(other.getResponse().getContentAsString());
        }
    }

    @Nested
    class AC_2_1_결제_대기가_아닌_주문 {

        @Test
        @DisplayName("AC-2.1 PAID 상태의 주문에 결제 요청은 409 ORDER_NOT_PENDING_PAYMENT")
        void paidOrderIsRejected() throws Exception {
            long orderId = placeOrderAs("buyer-paid");

            tx.execute(s -> {
                em.createNativeQuery("UPDATE orders SET status = 'PAID' WHERE id = :id")
                        .setParameter("id", orderId)
                        .executeUpdate();

                return null;
            });

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-paid")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_PENDING_PAYMENT"));
        }
    }

    @Nested
    class AC_2_5_PG_승인_경로 {

        @Test
        @DisplayName("AC-2.5·AC-2.6 PG 승인: 주문 PAID, pending→confirmed 이동 (한정 판매·구매 현황 모두)")
        void approvedByPg() throws Exception {
            long orderId = placeOrderAs("buyer-approve");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-approve")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paymentAttemptId").exists())
                    .andExpect(jsonPath("$.pgApprovalStatus").value("APPROVED"))
                    .andExpect(jsonPath("$.orderStatus").value("PAID"));

            tx.execute(s -> {
                // R5: 주문은 PAID.
                String orderStatus = (String) em.createNativeQuery(
                                "SELECT status FROM orders WHERE id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult();

                assertThat(orderStatus).isEqualTo("PAID");

                // 결제 시도: APPROVED, pgTransactionId NOT NULL, payment_amount = 30_000 × 1 = 30_000 (AC-2.4).
                Object[] paRow = (Object[]) em.createNativeQuery(
                                "SELECT status, pg_transaction_id, payment_amount FROM payment_attempt WHERE order_id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult();

                assertThat((String) paRow[0]).isEqualTo("APPROVED");
                assertThat((String) paRow[1]).isNotBlank().startsWith("PG-");
                assertThat(((Number) paRow[2]).longValue()).isEqualTo(30_000L);

                // R8: 한정 판매의 pending→confirmed 이동.
                Object[] saleRow = (Object[]) em.createNativeQuery(
                                "SELECT pending_quantity, confirmed_quantity FROM limited_sale WHERE id = 1")
                        .getSingleResult();

                assertThat(((Number) saleRow[0]).intValue()).as("Sale.pending 0").isZero();
                assertThat(((Number) saleRow[1]).intValue()).as("Sale.confirmed 1").isEqualTo(1);

                // R8: 구매 현황의 pending→confirmed 이동.
                Object[] bpRow = (Object[]) em.createNativeQuery(
                                "SELECT pending_quantity, confirmed_quantity FROM buyer_purchase WHERE buyer_id = 'buyer-approve'")
                        .getSingleResult();

                assertThat(((Number) bpRow[0]).intValue()).as("BP.pending 0").isZero();
                assertThat(((Number) bpRow[1]).intValue()).as("BP.confirmed 1").isEqualTo(1);

                return null;
            });
        }
    }

    @Nested
    class AC_2_8_거절_뒤_재결제_묶음 {

        @Test
        @DisplayName("AC-2.8·2.12·2.13 거절 뒤 다시 결제: 새 결제 시도가 생기고, 거절된 시도는 지워지지 않으며, 승인 뒤 주문 PAID + 수량 이동")
        void declinedThenApproved() throws Exception {
            long orderId = placeOrderAs("buyer-retry");

            // 첫 결제: 거절
            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-retry")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"DECLINED\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.pgApprovalStatus").value("DECLINED"))
                    .andExpect(jsonPath("$.orderStatus").value("PENDING_PAYMENT"));

            // 두 번째 결제: 승인 (AC-2.8: 다시 결제할 수 있다)
            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-retry")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.pgApprovalStatus").value("APPROVED"))
                    .andExpect(jsonPath("$.orderStatus").value("PAID"));

            tx.execute(s -> {
                // AC-2.13 (R14): 거절된 결제 시도는 지워지지 않고 남는다.
                Long declinedCount = ((Number) em.createNativeQuery(
                                "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id AND status = 'DECLINED'")
                        .setParameter("id", orderId)
                        .getSingleResult()).longValue();

                assertThat(declinedCount).as("거절된 결제 시도 유지").isEqualTo(1L);

                // AC-2.12 (R13): 다시 결제하면 새 시도. 승인된 시도가 1개.
                Long approvedCount = ((Number) em.createNativeQuery(
                                "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id AND status = 'APPROVED'")
                        .setParameter("id", orderId)
                        .getSingleResult()).longValue();

                assertThat(approvedCount).as("승인된 결제 시도 1건").isEqualTo(1L);

                // 총 2개(이전 시도를 다시 쓰지 않았다).
                Long totalCount = ((Number) em.createNativeQuery(
                                "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult()).longValue();

                assertThat(totalCount).as("결제 시도 총 2개").isEqualTo(2L);

                // AC-2.5: 주문은 PAID.
                String orderStatus = (String) em.createNativeQuery(
                                "SELECT status FROM orders WHERE id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult();

                assertThat(orderStatus).isEqualTo("PAID");

                // AC-2.6: pending→confirmed 이동 (두 번째 결제가 승인이므로).
                Object[] saleRow = (Object[]) em.createNativeQuery(
                                "SELECT pending_quantity, confirmed_quantity FROM limited_sale WHERE id = 1")
                        .getSingleResult();

                assertThat(((Number) saleRow[0]).intValue()).as("Sale.pending 0").isZero();
                assertThat(((Number) saleRow[1]).intValue()).as("Sale.confirmed 1").isEqualTo(1);

                return null;
            });
        }
    }

    @Nested
    class AC_2_9_요청_바디의_금액_무시 {

        @Test
        @DisplayName("AC-2.9 요청 바디에 amount·paymentAmount·price가 있어도 결제 금액은 주문 시점의 식(R11)으로 정해진다")
        void bodyAmountIsIgnored() throws Exception {
            long orderId = placeOrderAs("buyer-ac29");

            // 바디에 터무니없는 금액 세 필드를 넣는다. Spring Boot 기본
            // (spring.jackson.deserialization.fail-on-unknown-properties=false)로
            // 모르는 필드는 무시된다. PaymentRequest는 pgApprovalStatus만 받는다.
            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-ac29")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\","
                                    + "\"amount\":1,"
                                    + "\"paymentAmount\":999999999,"
                                    + "\"price\":-500}"))
                    .andExpect(status().isOk());

            tx.execute(s -> {
                long paAmount = ((Number) em.createNativeQuery(
                                "SELECT payment_amount FROM payment_attempt WHERE order_id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult()).longValue();

                assertThat(paAmount)
                        .as("바디의 1·999_999_999·-500 어느 값도 아닌, R11 식으로 계산된 30_000")
                        .isEqualTo(30_000L);

                return null;
            });
        }

        @Test
        @DisplayName("ADR-0006 / Spec 01 AI가 고른 곳 13: 요청 바디가 {}이면 400, 결제 시도는 0건 (PG 스텁 전용 입력의 필수 체크)")
        void emptyBodyIsRejected() throws Exception {
            long orderId = placeOrderAs("buyer-empty-body");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-empty-body")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest());

            tx.execute(s -> {
                Long count = ((Number) em.createNativeQuery(
                                "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult()).longValue();

                assertThat(count).as("결제 시도 0건").isZero();

                return null;
            });
        }

        @Test
        @DisplayName("ADR-0006 pgApprovalStatus가 null이면 400, 결제 시도는 0건")
        void nullPgApprovalStatusIsRejected() throws Exception {
            long orderId = placeOrderAs("buyer-null-pg");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-null-pg")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":null}"))
                    .andExpect(status().isBadRequest());

            tx.execute(s -> {
                Long count = ((Number) em.createNativeQuery(
                                "SELECT COUNT(*) FROM payment_attempt WHERE order_id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult()).longValue();

                assertThat(count).as("결제 시도 0건").isZero();

                return null;
            });
        }
    }

    @Nested
    class AC_2_10_PG가_받는_금액 {

        @Test
        @DisplayName("AC-2.10 PG 포트에 전달된 amount = 결제 시도의 결제 금액 (= salePrice × orderQuantity)")
        void pgReceivesPaymentAttemptAmount() throws Exception {
            long orderId = placeOrderAs("buyer-ac210");

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-ac210")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                    .andExpect(status().isOk());

            ArgumentCaptor<Long> amountCaptor = ArgumentCaptor.forClass(Long.class);

            Mockito.verify(approvePayment)
                    .approve(ArgumentMatchers.anyLong(),
                            amountCaptor.capture(),
                            ArgumentMatchers.eq(PgApprovalStatus.APPROVED));

            // 결제 시도의 payment_amount도 함께 확인한다(AC-2.4: 주문 시점 가격 × 수량).
            long paAmount = ((Number) em.createNativeQuery(
                            "SELECT payment_amount FROM payment_attempt WHERE order_id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult()).longValue();

            assertThat(paAmount).as("AC-2.4 결제 금액 = 30_000 × 1").isEqualTo(30_000L);
            assertThat(amountCaptor.getValue()).as("AC-2.10 PG가 받은 amount = 결제 시도의 payment_amount").isEqualTo(paAmount);
        }
    }

    @Nested
    class AC_2_7_PG_거절_경로 {

        @Test
        @DisplayName("AC-2.7 PG가 거절하면 주문은 PENDING_PAYMENT 그대로, 결제 시도만 DECLINED, 수량 변화 없음")
        void declinedByPg() throws Exception {
            long orderId = placeOrderAs("buyer-decline");

            // 요청 전 시드/주문 수량 확인: pending=1, confirmed=0, BP.pending=1
            tx.execute(s -> {
                Object[] saleRow = (Object[]) em.createNativeQuery(
                        "SELECT pending_quantity, confirmed_quantity FROM limited_sale WHERE id = 1")
                        .getSingleResult();

                assertThat(((Number) saleRow[0]).intValue()).isEqualTo(1);
                assertThat(((Number) saleRow[1]).intValue()).isZero();

                return null;
            });

            mockMvc.perform(post("/orders/" + orderId + "/payments")
                            .header("X-Buyer-Id", "buyer-decline")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pgApprovalStatus\":\"DECLINED\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paymentAttemptId").exists())
                    .andExpect(jsonPath("$.pgApprovalStatus").value("DECLINED"))
                    .andExpect(jsonPath("$.orderStatus").value("PENDING_PAYMENT"));

            tx.execute(s -> {
                // R9: 주문은 PENDING_PAYMENT 그대로.
                String orderStatus = (String) em.createNativeQuery(
                        "SELECT status FROM orders WHERE id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult();

                assertThat(orderStatus).isEqualTo("PENDING_PAYMENT");

                // R14: 거절된 결제 시도가 DECLINED로 남음.
                Object[] paRow = (Object[]) em.createNativeQuery(
                        "SELECT status, payment_amount FROM payment_attempt WHERE order_id = :id")
                        .setParameter("id", orderId)
                        .getSingleResult();

                assertThat((String) paRow[0]).isEqualTo("DECLINED");
                assertThat(((Number) paRow[1]).longValue()).isEqualTo(30_000L);  // AC-2.4: 30_000 × 1

                // 수량 변화 없음: pending=1(주문으로 만든 값), confirmed=0.
                Object[] saleRow = (Object[]) em.createNativeQuery(
                        "SELECT pending_quantity, confirmed_quantity FROM limited_sale WHERE id = 1")
                        .getSingleResult();

                assertThat(((Number) saleRow[0]).intValue()).isEqualTo(1);
                assertThat(((Number) saleRow[1]).intValue()).isZero();

                return null;
            });
        }
    }
}
