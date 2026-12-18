package com.rockernun.goodsorder.domain.shared;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BuyerId {

    private String value;

    public BuyerId(String value) {
        this.value = value;
    }
}
