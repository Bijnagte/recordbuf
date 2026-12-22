package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.OrderStatusChange;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponseSchema;
import org.jboss.resteasy.reactive.ResponseStatus;
import org.jboss.resteasy.reactive.RestPath;

/** REST endpoints for orders. */
@Path("/orders")
@Produces(MediaType.APPLICATION_JSON)
class OrderResource {

  private final OrderService orders;

  OrderResource(OrderService orders) {
    this.orders = orders;
  }

  @POST
  @ResponseStatus(201)
  @APIResponseSchema(value = Order.class, responseCode = "201")
  public Order place(@Valid PlaceOrderRequest request) {
    return orders.place(request);
  }

  @GET
  @Path("/{id}")
  public Order get(@RestPath UUID id) {
    return orders.get(orderId(id));
  }

  /**
   * Moves an order to the status in the body. The body is the {@code OrderStatusChange} view, just
   * {@code {"status": ...}}; the endpoint composes the {@code AdvanceOrderRequest} the gRPC and
   * GraphQL callers send from it and the order id in the path.
   */
  @POST
  @Path("/{id}/status")
  public Order advance(@RestPath UUID id, OrderStatusChange change) {
    AdvanceOrderRequest request =
        AdvanceOrderRequest.builder().orderId(orderId(id)).change(change).build();
    return orders.advance(request, request.status());
  }

  private static OrderId orderId(UUID id) {
    return OrderId.builder().id(id).build();
  }
}
