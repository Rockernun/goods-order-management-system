package com.rockernun.goodsorder.adapter.persistence;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V4 마이그레이션이 buyer_id 컬럼을 ascii_bin으로 바꿨는지를 information_schema.COLUMNS로 짚는다.
 * caseSensitiveBuyerIds 수용 테스트는 collation이 바뀌지 않아도 다른 이유로 녹색일 수 있으므로
 * 스키마 메타를 직접 본다(ADR-0021).
 */
@Transactional
class SchemaCollationTest extends PersistenceAdapterTest {

    @Autowired EntityManager em;

    @Test
    @DisplayName("ADR-0021 buyer_purchase.buyer_id는 ascii_bin collation")
    void buyerPurchaseBuyerIdIsAsciiBin() {
        String collation = (String) em.createNativeQuery(
                "SELECT COLLATION_NAME FROM information_schema.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'buyer_purchase' AND COLUMN_NAME = 'buyer_id'"
        ).getSingleResult();

        assertThat(collation).isEqualTo("ascii_bin");
    }

    @Test
    @DisplayName("ADR-0021 orders.buyer_id는 ascii_bin collation")
    void ordersBuyerIdIsAsciiBin() {
        String collation = (String) em.createNativeQuery(
                "SELECT COLLATION_NAME FROM information_schema.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'buyer_id'"
        ).getSingleResult();

        assertThat(collation).isEqualTo("ascii_bin");
    }
}
