package com.rockernun.goodsorder.adapter.web.order;

import com.rockernun.goodsorder.adapter.web.ErrorResponse;
import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/orders")
class OrderController {

    private final PlaceOrder placeOrder;

    OrderController(PlaceOrder placeOrder) {
        this.placeOrder = placeOrder;
    }

    @PostMapping
    ResponseEntity<OrderCreatedResponse> place(
            @RequestHeader(name = "X-Buyer-Id", required = false) String buyerIdHeader,
            @RequestBody PlaceOrderRequest request) {
        BuyerId buyerId = new BuyerId(buyerIdHeader);  // AC-1.1, AC-1.10 (여기서 throw)

        OrderPlaced placed = placeOrder.place(buyerId, request.quantity());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new OrderCreatedResponse(placed.orderId(), placed.status().name()));
    }

    /**
     * 본문 파싱 실패(1.5, null, "abc" 등)를 400 INVALID_QUANTITY로 매핑한다.
     * 전역 @RestControllerAdvice가 아니라 주문 API에만 건다 — 다른 API의 본문 파싱 오류가
     * "주문 수량"으로 잘못 설명되지 않게 하기 위함.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleBodyParseFailure(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("INVALID_QUANTITY", "주문 수량은 1 이상의 정수여야 한다."));
    }
}
