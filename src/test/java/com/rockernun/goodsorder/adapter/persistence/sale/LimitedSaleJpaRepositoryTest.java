package com.rockernun.goodsorder.adapter.persistence.sale;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.sale.Product;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class LimitedSaleJpaRepositoryTest extends PersistenceAdapterTest {

    @Autowired
    LimitedSaleJpaRepository repository;

    @Autowired
    EntityManager entityManager;

    private LimitedSale saveSale(int allocated) {
        LimitedSale sale = new LimitedSale(
                new Product("TEST-SKU", "Test Goods"),
                30_000L,
                Instant.parse("2020-01-01T00:00:00Z"),
                allocated,
                1
        );

        repository.save(sale);

        entityManager.flush();

        entityManager.clear();

        return sale;
    }

    private LimitedSale reload(Long id) {
        entityManager.flush();
        entityManager.clear();

        return repository.findById(id).orElseThrow();
    }

    @Test
    @DisplayName("R1 남은 수량이 주문 수량보다 많으면 조건부 UPDATE가 행 하나를 바꾼다")
    void reservesWhenEnough() {
        LimitedSale sale = saveSale(100);

        int updated = repository.reservePendingQuantity(sale.getId(), 1);

        assertThat(updated).isEqualTo(1);
        assertThat(reload(sale.getId()).getPendingQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R1 남은 수량이 주문 수량보다 적으면 조건부 UPDATE가 바꾼 행이 0이다")
    void refusesWhenNotEnough() {
        LimitedSale sale = saveSale(1);

        repository.reservePendingQuantity(sale.getId(), 1);  // 1 → 1 확보, 남은 0

        int updated = repository.reservePendingQuantity(sale.getId(), 1);

        assertThat(updated).isZero();
        assertThat(reload(sale.getId()).getPendingQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R8 confirmPayment는 확보 수량을 판매 확정 수량으로 옮긴다")
    void confirmPaymentMovesPendingToConfirmed() {
        LimitedSale sale = saveSale(100);

        repository.reservePendingQuantity(sale.getId(), 1);

        int updated = repository.confirmPayment(sale.getId(), 1);

        assertThat(updated).isEqualTo(1);

        LimitedSale reloaded = reload(sale.getId());

        assertThat(reloaded.getPendingQuantity()).isZero();
        assertThat(reloaded.getConfirmedQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R8 확보 수량이 주문 수량보다 적으면 confirmPayment가 바꾼 행이 0이다")
    void confirmPaymentRefusesWhenPendingTooSmall() {
        LimitedSale sale = saveSale(100);
        // reserve 안 함: pending = 0

        int updated = repository.confirmPayment(sale.getId(), 1);

        assertThat(updated).isZero();
    }
}
