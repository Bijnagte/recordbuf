package io.github.bijnagte.petstore.graphql;

import bijnagte.recordbuf.graphql.Inputs;
import graphql.schema.DataFetchingEnvironment;
import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderId;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import jakarta.validation.Validator;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

/**
 * GraphQL access to orders: the {@code order} query, the {@code placeOrder} and {@code
 * advanceOrder} mutations and {@code watchOrder}, the subscription that mirrors the gRPC {@code
 * WatchOrder} stream. {@code Order.pets} is not written here: it is generated from the {@code ref}
 * option on {@code OrderData.pet_ids}.
 */
@Controller
class OrderGraphQlController {

  private final OrderService orders;
  private final Validator validator;

  OrderGraphQlController(OrderService orders, Validator validator) {
    this.orders = orders;
    this.validator = validator;
  }

  @QueryMapping
  Order order(@Argument UUID id) {
    return orders.get(OrderId.builder().id(id).build());
  }

  /**
   * Reads {@code PlaceOrderRequestInput} into the {@code PlaceOrderRequest} record, then validates
   * it: the {@code not_empty} constraint on {@code petIds} is enforced here, not by the read.
   */
  @MutationMapping
  Order placeOrder(DataFetchingEnvironment env) {
    PlaceOrderRequest request = Inputs.argument(env, "input", PlaceOrderRequest.class);
    return orders.place(GraphQlValidation.validated(validator, request));
  }

  /** Reads {@code AdvanceOrderRequestInput} into the {@code AdvanceOrderRequest} record. */
  @MutationMapping
  Order advanceOrder(DataFetchingEnvironment env) {
    AdvanceOrderRequest request = Inputs.argument(env, "input", AdvanceOrderRequest.class);
    return orders.advance(request, request.status());
  }

  /**
   * Streams the order's current status, then each change, and completes once it is delivered. An
   * order that is already delivered gets that one update and completes. Cancelling the subscription
   * unregisters the watcher.
   */
  @SubscriptionMapping
  Flux<OrderStatusUpdate> watchOrder(@Argument UUID orderId) {
    return Flux.create(sink -> {
      Runnable stop =
          orders.watch(
              OrderId.builder().id(orderId).build(),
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
