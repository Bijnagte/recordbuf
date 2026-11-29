package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

/**
 * GraphQL access to orders: the {@code order} query and {@code watchOrder}, the subscription that
 * mirrors the gRPC {@code WatchOrder} stream. {@code Order.pets} is not written here: it is
 * generated from the {@code ref} option on {@code Order.pet_ids}.
 */
@Controller
class OrderGraphQlController {

  private final OrderService orders;

  OrderGraphQlController(OrderService orders) {
    this.orders = orders;
  }

  @QueryMapping
  Order order(@Argument UUID id) {
    return orders.get(id);
  }

  /**
   * Streams the order's later status changes and completes once it is delivered. Cancelling the
   * subscription unregisters the watcher.
   */
  @SubscriptionMapping
  Flux<OrderStatusUpdate> watchOrder(@Argument UUID orderId) {
    return Flux.create(sink -> {
      Runnable stop =
          orders.watch(
              orderId,
              update -> {
                sink.next(update);
                if (update.status() == OrderStatus.ORDER_STATUS_DELIVERED) {
                  sink.complete();
                }
              });
      sink.onDispose(stop::run);
    });
  }
}
