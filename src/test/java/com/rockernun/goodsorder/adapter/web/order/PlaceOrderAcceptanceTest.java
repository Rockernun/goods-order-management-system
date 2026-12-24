package com.rockernun.goodsorder.adapter.web.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.order.OrderJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.purchase.BuyerPurchaseJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 주문하기 API의 수용 테스트(Spec 01 목표 1).
 * 시드 LimitedSale(id=1, allocated=100, purchase_limit=1, price=30_000, saleStartAt=2020-01-01Z)을 쓴다.
 * Clock은 @MockitoBean으로 교체해 판매 시작 시각 경계(AC-1.2)를 제어한다.
 */
@AutoConfigureMockMvc
class PlaceOrderAcceptanceTest extends PersistenceAdapterTest {

    private static final Long SEED_SALE_ID = 1L;
    private static final Instant SALE_START = Instant.parse("2020-01-01T00:00:00Z");
    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired OrderJpaRepository orderRepo;
    @Autowired LimitedSaleJpaRepository saleRepo;
    @Autowired BuyerPurchaseJpaRepository bpRepo;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @MockitoBean Clock clock;

    @BeforeEach
    void defaultClockAfterSaleStart() {
        given(clock.instant()).willReturn(AFTER_SALE_START);
    }

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM buyer_purchase").executeUpdate();
            em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 0 WHERE id = 1").executeUpdate();

            return null;
        });
    }

    @Nested
    class AC_1_1_구매자_ID_헤더 {

        @Test
        @DisplayName("AC-1.1 X-Buyer-Id 헤더가 없으면 400 BUYER_ID_REQUIRED")
        void missingHeader() throws Exception {
            mockMvc.perform(post("/orders")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BUYER_ID_REQUIRED"));
        }

        @Test
        @DisplayName("AC-1.1 X-Buyer-Id가 빈 문자열이면 400 BUYER_ID_REQUIRED")
        void emptyHeader() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BUYER_ID_REQUIRED"));
        }

        @Test
        @DisplayName("AC-1.1 X-Buyer-Id가 공백뿐이면 400 BUYER_ID_REQUIRED")
        void whitespaceHeader() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "   ")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BUYER_ID_REQUIRED"));
        }
    }

    @Nested
    class AC_1_10_구매자_ID_형식 {

        @Test
        @DisplayName("AC-1.10 영문·숫자·하이픈이 아닌 문자가 있으면 400 INVALID_BUYER_ID")
        void invalidCharacters() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer_1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_BUYER_ID"));
        }

        @Test
        @DisplayName("AC-1.10 65자 이상이면 400 INVALID_BUYER_ID")
        void tooLong() throws Exception {
            String s65 = "a".repeat(65);

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", s65)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_BUYER_ID"));
        }
    }

    @Nested
    class AC_1_2_판매_시작_시각_경계 {

        @Test
        @DisplayName("AC-1.2 판매 시작 직전은 409 SALE_NOT_STARTED")
        void beforeSaleStart() throws Exception {
            given(clock.instant()).willReturn(SALE_START.minusMillis(1));

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-before")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SALE_NOT_STARTED"));
        }

        @Test
        @DisplayName("AC-1.2 판매 시작과 같은 순간은 받는다 (201)")
        void atSaleStart() throws Exception {
            given(clock.instant()).willReturn(SALE_START);

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-at-start")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"));
        }

        @Test
        @DisplayName("AC-1.2 판매 시작 직후는 받는다 (201)")
        void afterSaleStart() throws Exception {
            given(clock.instant()).willReturn(SALE_START.plusMillis(1));

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-after")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"));
        }
    }

    @Nested
    class AC_1_3_주문_수량 {

        @Test
        @DisplayName("AC-1.3 주문 수량 0은 400 INVALID_QUANTITY")
        void zero() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-zero")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":0}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
        }

        @Test
        @DisplayName("AC-1.3 주문 수량 음수는 400 INVALID_QUANTITY")
        void negative() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-neg")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":-1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
        }

        @Test
        @DisplayName("AC-1.3 주문 수량 1.5(실수)는 400 INVALID_QUANTITY — Jackson이 정수로 자르지 않는다")
        void floatIsRejected() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-float")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1.5}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
        }

        @Test
        @DisplayName("AC-1.3 주문 수량이 null이면 400 INVALID_QUANTITY (code도 매핑된다)")
        void nullIsRejected() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-null")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":null}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
        }

        @Test
        @DisplayName("AC-1.3 주문 수량이 문자열이면 400 INVALID_QUANTITY (code도 매핑된다)")
        void stringIsRejected() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-str")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":\"abc\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
        }

        @Test
        @DisplayName("AC-1.3 주문 수량 필드가 없는 빈 본문은 400 INVALID_QUANTITY")
        void missingFieldIsRejected() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-empty")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUANTITY"));
        }
    }

    @Nested
    class AC_1_4_남은_수량_부족 {

        @Test
        @DisplayName("AC-1.4 남은 수량이 주문 수량보다 적으면 409 INSUFFICIENT_QUANTITY")
        void insufficientQuantity() throws Exception {
            // 시드 sale: allocated=100. pending을 100으로 올려 remaining=0으로 만든다.
            // 그러면 R2 (purchase_limit=1, qty=1)는 통과하지만 R1 (remaining >= 1)이 실패해야 한다.
            tx.execute(s -> {
                em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 100 WHERE id = 1").executeUpdate();

                return null;
            });

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-sold-out")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INSUFFICIENT_QUANTITY"));

            // R16: 실패 시 전체 롤백. 1-A에서 BP 행은 ensureExists로 커밋됐으므로 존재하고,
            // 주문 트랜잭션의 조건부 UPDATE는 Sale.reserve 실패로 롤백되어 pending=0 그대로.
            tx.execute(s -> {
                assertThat(orderRepo.count()).isZero();

                BuyerPurchase bp = bpRepo
                        .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-sold-out"))
                        .orElseThrow();
                assertThat(bp.getPendingQuantity()).isZero();
                assertThat(bp.getConfirmedQuantity()).isZero();

                return null;
            });
        }
    }

    @Nested
    class AC_1_5_구매_한도 {

        @Test
        @DisplayName("AC-1.5 행이 없는 구매자가 한도보다 많이 주문해도 409 PURCHASE_LIMIT_EXCEEDED (수량 2, 한도 1)")
        void rowAbsentOverLimitRejected() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-first-over-limit")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":2}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PURCHASE_LIMIT_EXCEEDED"));

            tx.execute(s -> {
                assertThat(orderRepo.count()).as("주문 0건").isZero();

                LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();
                assertThat(sale.getPendingQuantity()).as("한정 판매 확보 0").isZero();

                BuyerPurchase bp = bpRepo
                        .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-first-over-limit"))
                        .orElseThrow(() -> new AssertionError(
                                "BP 행은 ensureExists에서 커밋됐어야 한다(ADR-0021)."));
                assertThat(bp.getPendingQuantity()).as("BP 확보 0").isZero();
                assertThat(bp.getConfirmedQuantity()).as("BP 확정 0").isZero();

                return null;
            });
        }

        @Test
        @DisplayName("AC-1.5 같은 구매자의 두 번째 주문은 409 PURCHASE_LIMIT_EXCEEDED")
        void purchaseLimitExceeded() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-limit")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-limit")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PURCHASE_LIMIT_EXCEEDED"));

            // 첫 주문의 pending은 그대로 1, LimitedSale.pending도 1.
            tx.execute(s -> {
                LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();

                assertThat(sale.getPendingQuantity()).isEqualTo(1);

                BuyerPurchase bp = bpRepo
                        .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-limit"))
                        .orElseThrow();

                assertThat(bp.getPendingQuantity()).isEqualTo(1);

                return null;
            });
        }
    }

    @Nested
    class ADR_0021_구매자_ID_대소문자 {

        @Test
        @DisplayName("ADR-0021 'buyer-1'과 'BUYER-1'은 다른 구매자다 — 두 주문 모두 201, BP 행도 두 개")
        void caseSensitiveBuyerIds() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-case")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "BUYER-CASE")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isCreated());

            tx.execute(s -> {
                assertThat(orderRepo.count()).as("두 주문").isEqualTo(2);

                assertThat(bpRepo.findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-case")))
                        .as("소문자 BP 행 존재").isPresent();
                assertThat(bpRepo.findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("BUYER-CASE")))
                        .as("대문자 BP 행 존재").isPresent();

                LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();
                assertThat(sale.getPendingQuantity()).isEqualTo(2);

                return null;
            });
        }
    }

    @Nested
    class AC_1_6_1_7_성공_경로 {

        @Test
        @DisplayName("AC-1.6·AC-1.7 성공 시 pending이 1씩 늘고 주문은 PENDING_PAYMENT로 저장된다")
        void success() throws Exception {
            mockMvc.perform(post("/orders")
                            .header("X-Buyer-Id", "buyer-happy")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\":1}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.orderId").exists())
                    .andExpect(jsonPath("$.status").value("PENDING_PAYMENT"));

            tx.execute(s -> {
                LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();

                assertThat(sale.getPendingQuantity()).isEqualTo(1);       // AC-1.6 한정 판매
                assertThat(sale.getConfirmedQuantity()).isZero();

                BuyerPurchase bp = bpRepo
                        .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-happy"))
                        .orElseThrow();

                assertThat(bp.getPendingQuantity()).isEqualTo(1);         // AC-1.6 구매 현황
                assertThat(bp.getConfirmedQuantity()).isZero();

                assertThat(orderRepo.findAll())
                        .hasSize(1)
                        .allMatch(o -> o.getStatus() == OrderStatus.PENDING_PAYMENT);   // AC-1.7

                return null;
            });
        }
    }
}
