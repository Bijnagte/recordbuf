package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.OrderStatusChange;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.Status;
import jakarta.validation.Validator;
import java.util.UUID;

/** REST endpoints for orders. */
@Controller("/orders")
class OrderController {

  private final OrderService orders;
  private final Validator validator;

  OrderController(OrderService orders, Validator validator) {
    this.orders = orders;
    this.validator = validator;
  }

  @Post
  @Status(HttpStatus.CREATED)
  Order place(@Body PlaceOrderRequest request) {
    return orders.place(RestValidation.validated(validator, request));
  }

  @Get("/{id}")
  Order get(@PathVariable String id) {
    return orders.get(orderId(id));
  }

  /**
   * Moves an order to the status in the body. The body is the {@code OrderStatusChange} view, just
   * {@code {"status": ...}}; the endpoint composes the {@code AdvanceOrderRequest} the gRPC and
   * GraphQL callers send from it and the order id in the path.
   */
  @Post("/{id}/status")
  Order advance(@PathVariable String id, @Body OrderStatusChange change) {
    AdvanceOrderRequest request =
        AdvanceOrderRequest.builder().orderId(orderId(id)).change(change).build();
    return orders.advance(request, request.status());
  }

  private static OrderId orderId(String id) {
    return OrderId.builder().id(UUID.fromString(id)).build();
  }
}
