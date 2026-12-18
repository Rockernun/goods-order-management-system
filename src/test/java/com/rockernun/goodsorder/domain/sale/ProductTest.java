package com.rockernun.goodsorder.domain.sale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProductTest {

    @Test
    @DisplayName("ADR-0019 Product는 sku와 name이 같으면 같다")
    void sameFieldsAreEqual() {
        Product a = new Product("SKU-1", "Limited Goods");
        Product b = new Product("SKU-1", "Limited Goods");

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    @DisplayName("ADR-0019 Product는 sku가 다르면 다르다")
    void differentSkuIsNotEqual() {
        Product a = new Product("SKU-1", "Limited Goods");
        Product b = new Product("SKU-2", "Limited Goods");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("ADR-0019 Product는 name이 다르면 다르다")
    void differentNameIsNotEqual() {
        Product a = new Product("SKU-1", "Limited Goods");
        Product b = new Product("SKU-1", "Other Goods");

        assertThat(a).isNotEqualTo(b);
    }
}
