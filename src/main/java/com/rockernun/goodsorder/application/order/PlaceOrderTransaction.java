package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주문 트랜잭션(R16, ADR-0014 순서).
 * <p>
 * PlaceOrderService가 ensureExists 커밋 뒤 이 메서드를 호출한다. 여기서부터 한 트랜잭션이다.
 * BP 조건부 UPDATE → Order 저장 → Sale 확보 수량 증가. 셋 중 하나라도 실패하면 셋 모두 롤백된다.
 */
@Component
class PlaceOrderTransaction {

    private final BuyerPurchaseStore buyerPurchaseStore;
    private final OrderStore orderStore;
    private final LimitedSaleStore saleStore;

    PlaceOrderTransaction(
            BuyerPurchaseStore buyerPurchaseStore,
            OrderStore orderStore,
            LimitedSaleStore saleStore) {
        this.buyerPurchaseStore = buyerPurchaseStore;
        this.orderStore = orderStore;
        this.saleStore = saleStore;
    }

    @Transactional
    public OrderPlaced reserveAndSave(LimitedSale sale, BuyerId buyerId, int orderQuantity, Order order) {
        int bpUpdated = buyerPurchaseStore.reservePendingQuantity(
                sale.getId(), buyerId, orderQuantity, sale.getPurchaseLimit());

        if (bpUpdated == 0) {
            throw new PurchaseLimitExceededException();
        }

        Order saved = orderStore.save(order);

        int saleUpdated = saleStore.reservePendingQuantity(sale.getId(), orderQuantity);

        if (saleUpdated == 0) {
            throw new InsufficientQuantityException();
        }

        return new OrderPlaced(saved.getId(), saved.getStatus());
    }
}
