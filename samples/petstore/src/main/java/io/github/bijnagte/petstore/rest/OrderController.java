package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.OrderStatusChange;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for orders. */
@RestController
@RequestMapping("/orders")
public class OrderController {

  private final OrderService orders;

  OrderController(OrderService orders) {
    this.orders = orders;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Order place(@Valid @RequestBody PlaceOrderRequest request) {
    return orders.place(request);
  }

  @GetMapping("/{id}")
  Order get(@PathVariable String id) {
    return orders.get(orderId(id));
  }

  /**
   * Moves an order to the status in the body. The body is the {@code OrderStatusChange} view, just
   * {@code {"status": ...}}; the endpoint composes the {@code AdvanceOrderRequest} the gRPC and
   * GraphQL callers send from it and the order id in the path.
   */
  @PostMapping("/{id}/status")
  Order advance(@PathVariable String id, @RequestBody OrderStatusChange change) {
    AdvanceOrderRequest request =
        AdvanceOrderRequest.builder().orderId(orderId(id)).change(change).build();
    return orders.advance(request, request.status());
  }

  private static OrderId orderId(String id) {
    return OrderId.builder().id(UUID.fromString(id)).build();
  }
}
