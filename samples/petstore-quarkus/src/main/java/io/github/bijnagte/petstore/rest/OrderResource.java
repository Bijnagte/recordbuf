package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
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
    return orders.get(id);
  }

  /**
   * Moves an order to the status in the body. The body is the generated {@code
   * AdvanceOrderRequest}; the id in the path wins over any {@code orderId} in the body.
   */
  @POST
  @Path("/{id}/status")
  public Order advance(@RestPath UUID id, AdvanceOrderRequest request) {
    return orders.advance(id, request.status());
  }
}
