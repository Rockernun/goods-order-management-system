package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.NoSuchElementException;

/**
 * 주문하기 유스케이스 구현(ADR-0020 네이밍 관습: 동사구 인터페이스 + ~Service 구현).
 * R16(한 트랜잭션), ADR-0014(구매 현황 → 주문 저장 → 한정 판매의 순서).
 */
@Service
public class PlaceOrderService implements PlaceOrder {

    // 슬라이스 1에서는 한정 판매가 1건이다(Spec 01 전제, 결정 5). 시드 데이터의 id=1.
    private static final Long LIMITED_SALE_ID = 1L;

    private final LimitedSaleStore saleStore;
    private final BuyerPurchaseStore buyerPurchaseStore;
    private final OrderStore orderStore;
    private final Clock clock;

    public PlaceOrderService(
            LimitedSaleStore saleStore,
            BuyerPurchaseStore buyerPurchaseStore,
            OrderStore orderStore,
            Clock clock) {
        this.saleStore = saleStore;
        this.buyerPurchaseStore = buyerPurchaseStore;
        this.orderStore = orderStore;
        this.clock = clock;
    }

    @Override
    @Transactional
    public OrderPlaced place(BuyerId buyerId, int orderQuantity) {
        LimitedSale sale = saleStore.findById(LIMITED_SALE_ID)
                .orElseThrow(() -> new NoSuchElementException("한정 판매가 시드되지 않았다. V3 마이그레이션 확인."));

        sale.verifyStarted(clock);  // R3 (SALE_NOT_STARTED)

        Order order = new Order(buyerId, sale.getId(), orderQuantity, sale.getSalePrice());  // R4 (INVALID_QUANTITY)

        // ADR-0014 순서: 구매 현황 → 주문 저장 → 한정 판매.
        BuyerPurchase buyerPurchase = buyerPurchaseStore.findOrCreate(sale.getId(), buyerId);

        int bpUpdated = buyerPurchaseStore.reservePendingQuantity(
                buyerPurchase.getId(), orderQuantity, sale.getPurchaseLimit());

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
