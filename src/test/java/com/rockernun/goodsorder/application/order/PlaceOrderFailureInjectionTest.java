package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.purchase.BuyerPurchaseJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * AC-1.11: 주문·BP·Sale의 수량 변화는 한 트랜잭션 안에서 함께 일어난다(R16).
 * Order 저장이 실패하면 그 앞의 BP 확보까지 모두 롤백되어야 한다.
 */
class PlaceOrderFailureInjectionTest extends PersistenceAdapterTest {

    private static final Long SEED_SALE_ID = 1L;

    @Autowired PlaceOrder placeOrder;
    @MockitoBean OrderStore orderStore;
    @Autowired LimitedSaleJpaRepository saleRepo;
    @Autowired BuyerPurchaseJpaRepository bpRepo;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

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

    @Test
    @DisplayName("AC-1.11 Order 저장이 실패하면 BP와 Sale의 확보 수량 변경이 모두 롤백된다")
    void ac111_rollsBackEverythingWhenOrderStoreThrows() {
        when(orderStore.save(any(Order.class))).thenThrow(new RuntimeException("주입된 저장 실패"));

        assertThatThrownBy(() -> placeOrder.place(new BuyerId("buyer-1"), 1))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("주입된 저장 실패");

        tx.execute(s -> {
            LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();

            assertThat(sale.getPendingQuantity()).as("Sale.pending이 롤백됐다").isZero();

            boolean bpExists = bpRepo
                    .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-1"))
                    .isPresent();

            assertThat(bpExists).as("BP의 UPSERT도 롤백됐다 (행 자체가 없다)").isFalse();

            return null;
        });
    }
}
