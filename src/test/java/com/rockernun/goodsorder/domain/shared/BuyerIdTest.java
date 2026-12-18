package com.rockernun.goodsorder.domain.shared;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BuyerIdTest {

    @Test
    @DisplayName("ADR-0019 BuyerId는 값이 같으면 같다")
    void sameValueIsEqual() {
        BuyerId a = new BuyerId("buyer-1");
        BuyerId b = new BuyerId("buyer-1");

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
    }

    @Test
    @DisplayName("ADR-0019 BuyerId는 값이 다르면 다르다")
    void differentValueIsNotEqual() {
        BuyerId a = new BuyerId("buyer-1");
        BuyerId b = new BuyerId("buyer-2");

        assertThat(a).isNotEqualTo(b);
    }
}
