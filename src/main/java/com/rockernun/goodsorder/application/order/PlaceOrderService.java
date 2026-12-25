package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.NoSuchElementException;

/**
 * 주문 받기 유스케이스(ADR-0020 네이밍 관습: 동사구 인터페이스 + ~Service 구현).
 * <p>
 * ADR-0021의 두 트랜잭션 분리:
 * <ol>
 *   <li>R3·R4를 먼저 확인한다(판매 시작 시각, 주문 수량). 트랜잭션 없이, Spring Data의 자동 readOnly 트랜잭션에서 판매를 읽는다.</li>
 *   <li>ensureExists를 호출해 BP 행만 짧은 자기 트랜잭션으로 커밋한다.</li>
 *   <li>PlaceOrderTransaction에 위임해 주문 트랜잭션(BP 조건부 UPDATE → Order save → Sale reserve)을 돈다.</li>
 * </ol>
 * 두 트랜잭션은 차례로 돈다. 중첩(REQUIRES_NEW) 아니다 — 커넥션 풀 잠김이 없다.
 */
@Service
public class PlaceOrderService implements PlaceOrder {

    // 슬라이스 1에서는 한정 판매가 1건이다(Spec 01 전제, 결정 5). 시드 데이터의 id=1.
    private static final Long LIMITED_SALE_ID = 1L;

    private final LimitedSaleStore saleStore;
    private final BuyerPurchaseStore buyerPurchaseStore;
    private final PlaceOrderTransaction placeOrderTransaction;
    private final Clock clock;

    public PlaceOrderService(
            LimitedSaleStore saleStore,
            BuyerPurchaseStore buyerPurchaseStore,
            PlaceOrderTransaction placeOrderTransaction,
            Clock clock) {
        this.saleStore = saleStore;
        this.buyerPurchaseStore = buyerPurchaseStore;
        this.placeOrderTransaction = placeOrderTransaction;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public OrderPlaced place(BuyerId buyerId, int orderQuantity) {
        // Propagation.NEVER: 바깥 트랜잭션에서 호출되면 IllegalTransactionStateException.
        // 바깥 트랜잭션에 ensureExists가 합류하면 1-A가 막은 품절 데드락이 조용히 돌아온다(ADR-0021).
        LimitedSale sale = saleStore.findById(LIMITED_SALE_ID)
                .orElseThrow(() -> new NoSuchElementException("한정 판매가 시드되지 않았다. V3 마이그레이션 확인."));

        sale.verifyStarted(clock);  // R3 (SALE_NOT_STARTED)

        Order order = new Order(buyerId, sale.getId(), orderQuantity, sale.getSalePrice());  // R4 (INVALID_QUANTITY)

        // ensureExists는 짧은 자기 트랜잭션으로 커밋한다. 주문 트랜잭션 밖이다.
        buyerPurchaseStore.ensureExists(sale.getId(), buyerId);

        return placeOrderTransaction.reserveAndSave(sale, buyerId, orderQuantity, order);
    }
}
