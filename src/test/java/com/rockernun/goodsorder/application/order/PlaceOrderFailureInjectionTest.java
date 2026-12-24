package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.order.OrderJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.purchase.BuyerPurchaseJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * AC-1.11: 주문·BP·Sale의 수량 변화는 한 트랜잭션 안에서 함께 일어난다(R16).
 * ADR-0014 순서(BP ensure → BP reserve → Order save → Sale reserve) 중 두 자리에서의 실패를 주입해
 * 주문 트랜잭션의 롤백이 BP·Order·Sale 세 곳의 변화를 모두 되돌리는지 짚는다.
 * <p>
 * 1-A 재설계(ADR-0021)에서 ensureExists는 짧은 자기 트랜잭션으로 커밋된다. 그래서 주문 트랜잭션이
 * 롤백돼도 BP 행 자체는 남고, 그 안의 pending/confirmed 수량만 되돌아간다.
 */
class PlaceOrderFailureInjectionTest extends PersistenceAdapterTest {

    private static final Long SEED_SALE_ID = 1L;

    @Autowired PlaceOrder placeOrder;
    @Autowired OrderJpaRepository orderRepo;
    @Autowired LimitedSaleJpaRepository saleRepo;
    @Autowired BuyerPurchaseJpaRepository bpRepo;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @MockitoBean OrderStore orderStore;
    @MockitoSpyBean LimitedSaleStore saleStore;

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
    @DisplayName("AC-1.11 Order 저장이 실패하면 BP의 확보 수량이 0으로 되돌아가고 주문은 없다 (Sale은 ADR-0014 순서상 아직 건드리지 않았다)")
    void ac111_rollsBackBuyerPurchaseWhenOrderStoreThrows() {
        when(orderStore.save(any(Order.class))).thenThrow(new RuntimeException("주입된 저장 실패"));

        assertThatThrownBy(() -> placeOrder.place(new BuyerId("buyer-order-fail"), 1))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("주입된 저장 실패");

        tx.execute(s -> {
            assertThat(orderRepo.count()).as("주문 0건").isZero();

            BuyerPurchase bp = bpRepo
                    .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-order-fail"))
                    .orElseThrow(() -> new AssertionError(
                            "BP 행은 ensureExists에서 커밋됐어야 한다(1-A). 지금은 UPSERT 설계라 통째로 롤백됐다."));

            assertThat(bp.getPendingQuantity()).as("BP 확보 수량 롤백").isZero();
            assertThat(bp.getConfirmedQuantity()).as("BP 확정 수량 변화 없음").isZero();

            return null;
        });
    }

    @Test
    @DisplayName("AC-1.11 Sale 확보가 실패하면 BP와 주문이 모두 되돌아간다")
    void ac111_rollsBackEverythingWhenSaleReserveReturnsZero() {
        doReturn(0).when(saleStore).reservePendingQuantity(anyLong(), anyInt());

        assertThatThrownBy(() -> placeOrder.place(new BuyerId("buyer-sale-fail"), 1))
                .isInstanceOf(InsufficientQuantityException.class);

        tx.execute(s -> {
            assertThat(orderRepo.count()).as("주문 0건").isZero();

            BuyerPurchase bp = bpRepo
                    .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-sale-fail"))
                    .orElseThrow(() -> new AssertionError(
                            "BP 행은 ensureExists에서 커밋됐어야 한다(1-A)."));

            assertThat(bp.getPendingQuantity()).as("BP 확보 수량 롤백").isZero();
            assertThat(bp.getConfirmedQuantity()).as("BP 확정 수량 변화 없음").isZero();

            LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();
            assertThat(sale.getPendingQuantity()).as("Sale.pending 변화 없음 (Mock으로 실제 UPDATE는 안 돌았다)").isZero();

            return null;
        });
    }
}
