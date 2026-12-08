package io.github.bijnagte.petstore.rest;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.OrderEvent;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import java.util.List;

/**
 * Shows the order events. They are stored as Avro, so every event returned here was decoded from
 * Avro bytes first.
 */
@Controller("/events")
class EventController {

  private final OrderService orders;

  EventController(OrderService orders) {
    this.orders = orders;
  }

  @Get
  List<OrderEvent> events() {
    return orders.events();
  }
}
