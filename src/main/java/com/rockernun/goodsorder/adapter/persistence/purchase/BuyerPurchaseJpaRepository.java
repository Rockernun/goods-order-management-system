package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BuyerPurchaseJpaRepository extends JpaRepository<BuyerPurchase, Long> {

    Optional<BuyerPurchase> findByLimitedSaleIdAndBuyerId(Long limitedSaleId, BuyerId buyerId);

    /**
     * (한정 판매, 구매자) 행을 "있으면 그대로, 없으면 만든다"의 네이티브 쿼리.
     * MySQL의 INSERT IGNORE는 유니크 충돌을 조용히 무시한다 — 유니크 충돌로 전체 트랜잭션이 롤백되지 않는다(ADR-0013).
     */
    @Modifying
    @Query(value = "INSERT IGNORE INTO buyer_purchase (limited_sale_id, buyer_id, pending_quantity, confirmed_quantity) " +
                   "VALUES (:saleId, :buyerId, 0, 0)",
           nativeQuery = true)
    int insertIfAbsent(@Param("saleId") Long saleId, @Param("buyerId") String buyerId);

    /**
     * R2 (ADR-0013): (확보 + 확정 + 주문 수량)이 구매 한도 이하일 때만 확보 수량을 늘린다.
     * 구매 한도는 호출자가 인자로 넘긴다. limited_sale 서브쿼리를 쓰면 InnoDB가 그 행에 S 락을 쥐어
     * ADR-0014 순서로 두 주문이 교차할 때 데드락이 난다(1213).
     * 바뀐 행 수를 반환한다. 0이면 조건을 어긴다.
     */
    @Modifying
    @Query("UPDATE BuyerPurchase bp SET bp.pendingQuantity = bp.pendingQuantity + :qty " +
           "WHERE bp.id = :id " +
           "AND bp.pendingQuantity + bp.confirmedQuantity + :qty <= :purchaseLimit")
    int reservePendingQuantity(@Param("id") Long id, @Param("qty") int qty, @Param("purchaseLimit") int purchaseLimit);

    /**
     * R8 (ADR-0015): 승인 뒤 확보 수량을 판매 확정 수량으로 옮긴다.
     * 확보 수량이 주문 수량 이상일 때만 바꾼다. 바뀐 행 0은 "확보가 없다"는 뜻.
     */
    @Modifying
    @Query("UPDATE BuyerPurchase bp SET bp.pendingQuantity = bp.pendingQuantity - :qty, " +
           "bp.confirmedQuantity = bp.confirmedQuantity + :qty " +
           "WHERE bp.id = :id AND bp.pendingQuantity >= :qty")
    int confirmPayment(@Param("id") Long id, @Param("qty") int qty);
}
