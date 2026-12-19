package com.rockernun.goodsorder.domain.sale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimitedSaleTest {

    private static final Instant SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    private LimitedSale newSale() {
        return new LimitedSale(new Product("SKU-1", "Limited Goods"), 30_000L, SALE_START, 100, 1);
    }

    @Nested
    class R3_판매_시작_시각_경계 {

        @Test
        @DisplayName("R3 판매 시작 시각 직전에 주문을 거부한다")
        void rejectsBeforeStart() {
            LimitedSale sale = newSale();

            Clock beforeSaleStart = Clock.fixed(SALE_START.minusMillis(1), ZoneOffset.UTC);

            assertThatThrownBy(() -> sale.verifyStarted(beforeSaleStart))
                    .isInstanceOf(SaleNotStartedException.class);
        }

        @Test
        @DisplayName("R3 판매 시작 시각과 같은 순간에 주문을 받는다")
        void acceptsAtStart() {
            LimitedSale sale = newSale();

            Clock atSaleStart = Clock.fixed(SALE_START, ZoneOffset.UTC);

            assertThatCode(() -> sale.verifyStarted(atSaleStart)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("R3 판매 시작 시각 직후에 주문을 받는다")
        void acceptsAfterStart() {
            LimitedSale sale = newSale();

            Clock afterSaleStart = Clock.fixed(SALE_START.plusMillis(1), ZoneOffset.UTC);

            assertThatCode(() -> sale.verifyStarted(afterSaleStart)).doesNotThrowAnyException();
        }
    }

    // R8(확보 → 판매 확정 수량 이동)은 어댑터 UPDATE에서 짚는다(Domain 01 R8, Plan 01 작업 4).
    // 도메인의 reserve·confirmPayment 메서드는 제거됐다.
}
