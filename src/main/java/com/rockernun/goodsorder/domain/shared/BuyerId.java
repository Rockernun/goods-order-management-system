package com.rockernun.goodsorder.domain.shared;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.regex.Pattern;

// 도메인 필드에 initializer를 두지 않는다. 기본값은 생성자에서만 세팅한다.
// 이유는 ADR-0018 결과 절 참고(Hibernate의 merge-cascade 없는 자식 복제본과 섞여 조용한 침해를 만든다).
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BuyerId {

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9-]{1,64}$");

    private String value;

    public BuyerId(String value) {
        if (value == null || value.isBlank()) {
            throw new BuyerIdRequiredException();
        }
        if (!FORMAT.matcher(value).matches()) {
            throw new InvalidBuyerIdException();
        }
        this.value = value;
    }
}
