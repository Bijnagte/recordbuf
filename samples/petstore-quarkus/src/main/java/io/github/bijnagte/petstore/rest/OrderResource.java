package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.util.UUID;
import org.jboss.resteasy.reactive.ResponseStatus;
import org.jboss.resteasy.reactive.RestPath;

/** REST endpoints for orders. */
@Path("/orders")
class OrderResource {

  private final OrderService orders;

  OrderResource(OrderService orders) {
    this.orders = orders;
  }

  @POST
  @ResponseStatus(201)
  public Order place(@Valid PlaceOrderRequest request) {
    return orders.place(request);
  }

  @GET
  @Path("/{id}")
  public Order get(@RestPath UUID id) {
    return orders.get(orderId(id));
  }

  /**
   * Moves an order to the status in the body. The body is the generated {@code
   * AdvanceOrderRequest}, whose flat JSON carries the order's {@code id} (required) and the {@code
   * status}; the id in the path wins over the one in the body.
   */
  @POST
  @Path("/{id}/status")
  public Order advance(@RestPath UUID id, AdvanceOrderRequest request) {
    return orders.advance(orderId(id), request.status());
  }

  private static OrderId orderId(UUID id) {
    return OrderId.builder().id(id).build();
  }
}
