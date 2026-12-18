package com.rockernun.goodsorder.domain.purchase;

import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BuyerPurchaseTest {

    private static final Long SALE_ID = 1L;
    private static final BuyerId BUYER = new BuyerId("buyer-1");

    @Nested
    class R8_결제_승인_뒤_수량_이동 {

        @Test
        @DisplayName("R8 승인 뒤 구매 현황의 확보 수량이 판매 확정 수량으로 옮겨진다")
        void movesPendingToConfirmed() {
            BuyerPurchase purchase = new BuyerPurchase(SALE_ID, BUYER);

            purchase.reserve(1);

            purchase.confirmPayment(1);

            assertThat(purchase.getPendingQuantity()).isZero();

            assertThat(purchase.getConfirmedQuantity()).isEqualTo(1);
        }
    }
}
