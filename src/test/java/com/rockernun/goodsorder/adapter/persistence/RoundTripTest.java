package com.rockernun.goodsorder.adapter.persistence;

import com.rockernun.goodsorder.adapter.persistence.order.OrderJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.OrderStatus;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0018 결정 C 아래에서는 변환 코드가 없지만, @Entity 한 애너테이션과 orm.xml 매핑이
 * 정확히 맞물려 들어가는지를 "저장 → 다시 읽어도 모든 필드가 같다"로 짚는다.
 * saleStartAt은 마이크로초 정밀도로 둘러본다 — 매핑에서 정밀도를 잃으면 이 테스트가 잡는다.
 */
class RoundTripTest extends PersistenceAdapterTest {

    @Autowired
    LimitedSaleJpaRepository saleRepository;

    @Autowired
    OrderJpaRepository orderRepository;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    EntityManager em;

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM limited_sale WHERE id != 1").executeUpdate();

            return null;
        });
    }

    @Test
    @DisplayName("ADR-0018 LimitedSale 왕복: saleStartAt은 마이크로초 정밀도로 저장·복원된다")
    void limitedSaleRoundTrip() {
        Instant saleStart = Instant.parse("2027-01-01T00:00:00.123456Z");

        Product product = new Product("SKU-X", "Round Trip Goods");

        Long id = tx.execute(s -> {
            LimitedSale sale = new LimitedSale(product, 45_000L, saleStart, 200, 3);

            saleRepository.save(sale);

            return sale.getId();
        });

        LimitedSale reloaded = tx.execute(s -> {
            em.clear();

            return saleRepository.findById(id).orElseThrow();
        });

        assertThat(reloaded.getProduct()).isEqualTo(product);
        assertThat(reloaded.getSalePrice()).isEqualTo(45_000L);
        assertThat(reloaded.getSaleStartAt()).isEqualTo(saleStart);
        assertThat(reloaded.getAllocatedQuantity()).isEqualTo(200);
        assertThat(reloaded.getPurchaseLimit()).isEqualTo(3);
        assertThat(reloaded.getPendingQuantity()).isZero();
        assertThat(reloaded.getConfirmedQuantity()).isZero();
    }

    @Test
    @DisplayName("ADR-0018 Order 왕복: 결제 시도 목록·BuyerId·상태·version이 저장·복원된다")
    void orderRoundTrip() {
        Long saleId = tx.execute(s -> {
            LimitedSale sale = new LimitedSale(
                    new Product("SKU-Y", "Test"),
                    30_000L,
                    Instant.parse("2020-01-01T00:00:00Z"),
                    100,
                    5);

            saleRepository.save(sale);

            return sale.getId();
        });

        Long id = tx.execute(s -> {
            Order order = new Order(new BuyerId("buyer-x"), saleId, 2, 30_000L);

            order.createPaymentAttempt();

            orderRepository.save(order);

            return order.getId();
        });

        // 단언은 트랜잭션 안에서 — paymentAttempts가 LAZY 컬렉션이라 세션 밖에서 터치하면 LazyInit.
        tx.execute(s -> {
            em.clear();

            Order reloaded = orderRepository.findById(id).orElseThrow();

            assertThat(reloaded.getBuyerId()).isEqualTo(new BuyerId("buyer-x"));
            assertThat(reloaded.getLimitedSaleId()).isEqualTo(saleId);
            assertThat(reloaded.getOrderQuantity()).isEqualTo(2);
            assertThat(reloaded.getSalePriceAtOrder()).isEqualTo(30_000L);
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(reloaded.getVersion()).isNotNull();

            List<PaymentAttempt> attempts = reloaded.getPaymentAttempts();

            assertThat(attempts).hasSize(1);

            PaymentAttempt attempt = attempts.getFirst();

            assertThat(attempt.getPaymentAmount()).isEqualTo(60_000L);  // 2 × 30_000
            assertThat(attempt.getStatus()).isEqualTo(PaymentAttemptStatus.REQUESTED);
            assertThat(attempt.getPgTransactionId()).isNull();

            return null;
        });
    }
}
