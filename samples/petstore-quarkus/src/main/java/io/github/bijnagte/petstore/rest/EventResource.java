package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.OrderEvent;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import java.util.List;

/**
 * Shows the order events. They are stored as Avro, so every event returned here was decoded from
 * Avro bytes first.
 */
@Path("/events")
class EventResource {

  private final OrderService orders;

  EventResource(OrderService orders) {
    this.orders = orders;
  }

  @GET
  public List<OrderEvent> events() {
    return orders.events();
  }
}
