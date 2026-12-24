package com.rockernun.goodsorder.application.order.port.required;

import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.shared.BuyerId;

/**
 * BuyerPurchase 저장소의 required 포트(ADR-0020). 어댑터가 구현한다.
 */
public interface BuyerPurchaseStore {

    /**
     * 구매 현황 행을 확보한다. 없으면 만들고(유니크 충돌은 재조회로 해소), 있으면 그대로 돌려준다.
     * ADR-0013: "한정 판매와 구매자 ID에 유니크 제약을 둬서, 두 요청이 동시에 만들어도 행은 하나만 생기게 한다."
     */
    BuyerPurchase findOrCreate(Long limitedSaleId, BuyerId buyerId);

    /**
     * R2 (ADR-0013): 조건부 UPDATE로 확보 수량을 늘린다. 구매 한도는 호출자가 인자로 넘긴다
     * (서브쿼리로 limited_sale을 읽으면 ADR-0014 교차에서 데드락 — 작업 4 리뷰 round 1).
     * 바뀐 행 수를 반환한다. 0이면 한도 초과.
     */
    int reservePendingQuantity(Long buyerPurchaseId, int quantity, int purchaseLimit);
}
