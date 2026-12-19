package com.rockernun.goodsorder.adapter.persistence.sale;

import com.rockernun.goodsorder.domain.sale.LimitedSale;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LimitedSaleJpaRepository extends JpaRepository<LimitedSale, Long> {

    /**
     * R1 (ADR-0003): 남은 수량이 주문 수량 이상일 때만 확보 수량을 늘린다.
     * 바뀐 행 수를 반환한다. 0이면 조건을 어겨서 UPDATE가 적용되지 않았다.
     */
    @Modifying
    @Query("UPDATE LimitedSale s SET s.pendingQuantity = s.pendingQuantity + :qty " +
           "WHERE s.id = :id " +
           "AND s.allocatedQuantity - s.pendingQuantity - s.confirmedQuantity >= :qty")
    int reservePendingQuantity(@Param("id") Long id, @Param("qty") int qty);

    /**
     * R8 (ADR-0015): 승인 뒤 확보 수량을 판매 확정 수량으로 옮긴다.
     * 확보 수량이 주문 수량 이상일 때만 바꾼다. 바뀐 행 0은 "확보가 없다"는 뜻.
     */
    @Modifying
    @Query("UPDATE LimitedSale s SET s.pendingQuantity = s.pendingQuantity - :qty, " +
           "s.confirmedQuantity = s.confirmedQuantity + :qty " +
           "WHERE s.id = :id AND s.pendingQuantity >= :qty")
    int confirmPayment(@Param("id") Long id, @Param("qty") int qty);
}
