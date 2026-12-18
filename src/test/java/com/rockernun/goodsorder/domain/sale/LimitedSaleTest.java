package com.rockernun.goodsorder.domain.sale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Nested
    class R8_결제_승인_뒤_수량_이동 {

        @Test
        @DisplayName("R8 승인 뒤 한정 판매의 확보 수량이 판매 확정 수량으로 옮겨진다")
        void movesPendingToConfirmed() {
            LimitedSale sale = newSale();

            sale.reserve(1);

            sale.confirmPayment(1);

            assertThat(sale.getPendingQuantity()).isZero();

            assertThat(sale.getConfirmedQuantity()).isEqualTo(1);
        }
    }
}
