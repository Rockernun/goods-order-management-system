package com.rockernun.goodsorder.adapter.persistence;

import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class SeedDataTest extends PersistenceAdapterTest {

    @Autowired
    LimitedSaleJpaRepository saleRepository;

    @Test
    @DisplayName("Spec 01 전제 / Plan 01 작업 4: V3 시드 LimitedSale — 판매 할당량 100, 구매 한도 1, 판매 가격 30,000원")
    void seedLimitedSalePresent() {
        LimitedSale seed = saleRepository.findById(1L).orElseThrow();

        assertThat(seed.getAllocatedQuantity()).isEqualTo(100);
        assertThat(seed.getPurchaseLimit()).isEqualTo(1);
        assertThat(seed.getSalePrice()).isEqualTo(30_000L);
        assertThat(seed.getPendingQuantity()).isZero();
        assertThat(seed.getConfirmedQuantity()).isZero();
        assertThat(seed.getProduct().getSku()).isEqualTo("SKU-001");
        assertThat(seed.getProduct().getName()).isEqualTo("Limited Goods");
        // V3의 '2020-01-01 00:00:00.000000'을 UTC로 저장했는지 확인(Domain 01: saleStartAt은 UTC로 저장).
        // RoundTripTest는 같은 변환을 왕복하므로 UTC 저장 여부를 못 본다. 이 단언이 V3의 리터럴을 짚는다.
        assertThat(seed.getSaleStartAt()).isEqualTo(Instant.parse("2020-01-01T00:00:00Z"));
    }
}
