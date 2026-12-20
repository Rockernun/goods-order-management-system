package com.rockernun.goodsorder.adapter.persistence.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.PaymentAttempt;
import com.rockernun.goodsorder.domain.order.PaymentAttemptStatus;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.sale.Product;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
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
    PlatformTransactionManager transactionManager;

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
    @DisplayName("R11 이미 저장된 주문에 결제 시도를 더해 saveAndFlush하면 paymentAmount와 status가 그대로 저장된다 (merge cascade)")
    void addsPaymentAttemptAndPersistsItsFields() {
        Long saleId = saveSale();

        Long orderId = saveOrder(saleId);  // 결제 시도 없이 저장 (version = 0)

        tx.execute(s -> {
            Order order = orderRepository.findById(orderId).orElseThrow();

            order.createPaymentAttempt();

            orderRepository.saveAndFlush(order);

            return null;
        });

        long amount = tx.execute(s -> {
            em.clear();

            Order reloaded = orderRepository.findById(orderId).orElseThrow();

            return reloaded.getPaymentAttempts().getFirst().getPaymentAmount();
        });

        PaymentAttemptStatus status = tx.execute(s -> {
            em.clear();

            Order reloaded = orderRepository.findById(orderId).orElseThrow();

            return reloaded.getPaymentAttempts().getFirst().getStatus();
        });

        assertThat(amount).isEqualTo(30_000L);
        assertThat(status).isEqualTo(PaymentAttemptStatus.REQUESTED);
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
    @DisplayName("R7 ADR-0015 운영 경로: 바깥 트랜잭션이 Order를 쥔 사이 REQUIRES_NEW가 먼저 커밋하면 바깥은 낙관적 락 충돌로 실패하고 결제 시도는 하나만 남는다")
    void optimisticLockConflictOperationalPath() {
        Long saleId = saveSale();
        Long orderId = saveOrder(saleId);

        TransactionTemplate innerTx = new TransactionTemplate(transactionManager);
        innerTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> tx.execute(status -> {
            Order outer = orderRepository.findById(orderId).orElseThrow();

            // 다른 트랜잭션(REQUIRES_NEW)이 같은 Order에 결제 시도를 더하고 먼저 커밋 (version 올림)
            innerTx.execute(innerStatus -> {
                Order inner = orderRepository.findById(orderId).orElseThrow();

                inner.createPaymentAttempt();

                orderRepository.saveAndFlush(inner);
                return null;
            });

            // 바깥도 결제 시도를 더하고 커밋 시도 → 낡은 version으로 UPDATE → 충돌
            outer.createPaymentAttempt();

            orderRepository.saveAndFlush(outer);

            return null;
        })).isInstanceOf(ObjectOptimisticLockingFailureException.class);

        // ADR-0015 결과 절: R7이 그 주문의 새 결제를 막으므로 이중 결제는 생기지 않는다.
        // 바깥 트랜잭션이 롤백돼 결제 시도는 inner가 만든 하나만 남는다.
        int count = tx.execute(s -> orderRepository.findById(orderId).orElseThrow().getPaymentAttempts().size());

        long amount = tx.execute(s -> orderRepository.findById(orderId).orElseThrow().getPaymentAttempts().getFirst().getPaymentAmount());

        PaymentAttemptStatus status = tx.execute(s -> orderRepository.findById(orderId).orElseThrow().getPaymentAttempts().getFirst().getStatus());

        assertThat(count).isEqualTo(1);
        assertThat(amount).isEqualTo(30_000L);
        assertThat(status).isEqualTo(PaymentAttemptStatus.REQUESTED);
    }
}
