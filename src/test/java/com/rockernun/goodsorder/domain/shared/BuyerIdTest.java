package com.rockernun.goodsorder.domain.shared;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BuyerIdTest {

    @Nested
    class ADR_0019_값_동등성 {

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

    @Nested
    class AC_1_1_빈_공백_거부 {

        @Test
        @DisplayName("AC-1.1 BuyerId 값이 null이면 BuyerIdRequiredException")
        void rejectsNull() {
            assertThatThrownBy(() -> new BuyerId(null))
                    .isInstanceOf(BuyerIdRequiredException.class);
        }

        @Test
        @DisplayName("AC-1.1 BuyerId 값이 빈 문자열이면 BuyerIdRequiredException")
        void rejectsEmpty() {
            assertThatThrownBy(() -> new BuyerId(""))
                    .isInstanceOf(BuyerIdRequiredException.class);
        }

        @Test
        @DisplayName("AC-1.1 BuyerId 값이 공백뿐이면 BuyerIdRequiredException")
        void rejectsWhitespace() {
            assertThatThrownBy(() -> new BuyerId("   "))
                    .isInstanceOf(BuyerIdRequiredException.class);
        }
    }

    @Nested
    class AC_1_10_형식_검증 {

        @Test
        @DisplayName("AC-1.10 영문·숫자·하이픈이 아닌 문자가 있으면 InvalidBuyerIdException")
        void rejectsInvalidChars() {
            assertThatThrownBy(() -> new BuyerId("buyer_1"))
                    .isInstanceOf(InvalidBuyerIdException.class);
            assertThatThrownBy(() -> new BuyerId("buyer 1"))
                    .isInstanceOf(InvalidBuyerIdException.class);
            assertThatThrownBy(() -> new BuyerId("구매자"))
                    .isInstanceOf(InvalidBuyerIdException.class);
        }

        @Test
        @DisplayName("AC-1.10 65자 이상이면 InvalidBuyerIdException")
        void rejectsTooLong() {
            String s65 = "a".repeat(65);

            assertThatThrownBy(() -> new BuyerId(s65))
                    .isInstanceOf(InvalidBuyerIdException.class);
        }

        @Test
        @DisplayName("AC-1.10 1자부터 64자까지 영문·숫자·하이픈은 받는다")
        void acceptsValid() {
            assertThatCode(() -> new BuyerId("a")).doesNotThrowAnyException();
            assertThatCode(() -> new BuyerId("buyer-1")).doesNotThrowAnyException();
            assertThatCode(() -> new BuyerId("Buyer-ABC-123")).doesNotThrowAnyException();
            assertThatCode(() -> new BuyerId("a".repeat(64))).doesNotThrowAnyException();
        }
    }
}
