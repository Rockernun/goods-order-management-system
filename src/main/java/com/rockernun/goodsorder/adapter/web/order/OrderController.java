package com.rockernun.goodsorder.adapter.web.order;

import com.rockernun.goodsorder.application.order.port.provided.OrderPlaced;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
}
