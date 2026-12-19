package com.rockernun.goodsorder.adapter.persistence.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.sale.Product;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.persistence.OptimisticLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderJpaRepositoryTest extends PersistenceAdapterTest {

    @Autowired
    OrderJpaRepository orderRepository;

    @Autowired
    LimitedSaleJpaRepository saleRepository;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    EntityManager em;

    @AfterEach
    void cleanup() {
        // payment_attempt → orders → limited_sale 순서로 지운다 (FK 제약을 거스르지 않도록).
        // 시드 데이터(limited_sale.id = 1)는 건드리지 않는다.
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM limited_sale WHERE id != 1").executeUpdate();

            return null;
        });
    }

    private Long saveSale() {
        return tx.execute(s -> {
            LimitedSale sale = new LimitedSale(
                    new Product("TEST-SKU", "Test"),
                    30_000L,
                    Instant.parse("2020-01-01T00:00:00Z"),
                    100,
                    1);

            saleRepository.save(sale);

            return sale.getId();
        });
    }

    private Long saveOrder(Long saleId) {
        return tx.execute(s -> {
            Order order = new Order(new BuyerId("buyer-1"), saleId, 1, 30_000L);

            orderRepository.save(order);

            return order.getId();
        });
    }

    @Test
    @DisplayName("R14 결제 시도가 있는 주문은 지울 수 없다 (FK가 막는다)")
    void cannotDeleteOrderWithPaymentAttempts() {
        Long saleId = saveSale();

        Long orderId = tx.execute(s -> {
            Order order = new Order(new BuyerId("buyer-1"), saleId, 1, 30_000L);

            order.createPaymentAttempt();

            orderRepository.save(order);

            return order.getId();
        });

        assertThatThrownBy(() -> tx.execute(s -> {
            orderRepository.deleteById(orderId);

            orderRepository.flush();

            return null;
        })).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("R15 같은 PG 거래 ID를 두 결제 시도에 넣으면 유니크 제약으로 실패한다")
    void uniquePgTransactionId() {
        Long saleId = saveSale();

        tx.execute(s -> {
            Order o1 = new Order(new BuyerId("buyer-1"), saleId, 1, 30_000L);

            o1.createPaymentAttempt();

            o1.applyPaymentApproval("txn-1");

            orderRepository.saveAndFlush(o1);

            return null;
        });

        assertThatThrownBy(() -> tx.execute(s -> {
            Order o2 = new Order(new BuyerId("buyer-2"), saleId, 1, 30_000L);

            o2.createPaymentAttempt();

            o2.applyPaymentApproval("txn-1");  // 같은 PG 거래 ID

            orderRepository.saveAndFlush(o2);

            return null;
        })).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("R7 같은 주문을 두 트랜잭션이 고치면 늦은 쪽이 낙관적 락 충돌로 실패한다")
    void optimisticLockConflict() {
        Long saleId = saveSale();
        Long orderId = saveOrder(saleId);

        // 두 트랜잭션에서 같은 주문을 각각 로드(두 번째는 version을 아직 모름)
        Order first = tx.execute(s -> orderRepository.findById(orderId).orElseThrow());
        Order second = tx.execute(s -> orderRepository.findById(orderId).orElseThrow());

        assertThat(first.getVersion()).isEqualTo(second.getVersion());

        // 첫 번째 트랜잭션이 먼저 커밋 (version 올라감)
        tx.execute(s -> {
            Order managed = em.merge(first);

            managed.createPaymentAttempt();

            return null;
        });

        // 두 번째 트랜잭션이 낡은 version으로 저장 시도 → 충돌
        assertThatThrownBy(() -> tx.execute(s -> {
            Order managed = em.merge(second);

            managed.createPaymentAttempt();

            return null;
        })).isInstanceOf(OptimisticLockException.class);
    }
}
