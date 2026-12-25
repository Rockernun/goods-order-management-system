package com.rockernun.goodsorder.adapter.web;

import com.rockernun.goodsorder.application.order.InsufficientQuantityException;
import com.rockernun.goodsorder.application.order.PurchaseLimitExceededException;
import com.rockernun.goodsorder.domain.order.InvalidQuantityException;
import com.rockernun.goodsorder.domain.sale.SaleNotStartedException;
import com.rockernun.goodsorder.domain.shared.BuyerIdRequiredException;
import com.rockernun.goodsorder.domain.shared.InvalidBuyerIdException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 도메인·애플리케이션 예외를 HTTP 응답으로 매핑한다(ADR-0020 흐름).
 * - 입력 형식 오류: 400 Bad Request.
 * - 비즈니스 거부:   409 Conflict.
 * Spec 01의 "거부 사유 코드" 열을 그대로 code에 담는다.
 */
@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(BuyerIdRequiredException.class)
    ResponseEntity<ErrorResponse> handle(BuyerIdRequiredException e) {
        return bad("BUYER_ID_REQUIRED", "구매자 ID 헤더가 없거나 빈 문자열이거나 공백뿐이다.");
    }

    @ExceptionHandler(InvalidBuyerIdException.class)
    ResponseEntity<ErrorResponse> handle(InvalidBuyerIdException e) {
        return bad("INVALID_BUYER_ID", "구매자 ID는 1자 이상 64자 이하의 영문·숫자·하이픈이어야 한다.");
    }

    @ExceptionHandler(InvalidQuantityException.class)
    ResponseEntity<ErrorResponse> handle(InvalidQuantityException e) {
        return bad("INVALID_QUANTITY", "주문 수량은 1 이상의 정수여야 한다.");
    }

    @ExceptionHandler(SaleNotStartedException.class)
    ResponseEntity<ErrorResponse> handle(SaleNotStartedException e) {
        return conflict("SALE_NOT_STARTED", "요청 시각이 판매 시작 시각보다 이르다.");
    }

    @ExceptionHandler(InsufficientQuantityException.class)
    ResponseEntity<ErrorResponse> handle(InsufficientQuantityException e) {
        return conflict("INSUFFICIENT_QUANTITY", "남은 수량이 주문 수량보다 적다.");
    }

    @ExceptionHandler(PurchaseLimitExceededException.class)
    ResponseEntity<ErrorResponse> handle(PurchaseLimitExceededException e) {
        return conflict("PURCHASE_LIMIT_EXCEEDED", "구매 한도를 넘는다.");
    }

    private static ResponseEntity<ErrorResponse> bad(String code, String message) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse(code, message));
    }

    private static ResponseEntity<ErrorResponse> conflict(String code, String message) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(code, message));
    }
}
