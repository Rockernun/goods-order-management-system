package com.rockernun.goodsorder.domain.shared;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BuyerId {

    private String value;

    public BuyerId(String value) {
        this.value = value;
    }
}
