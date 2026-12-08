package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetRepository;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.smallrye.graphql.api.Subscription;
import io.smallrye.mutiny.Multi;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.Id;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.NonNull;
import org.eclipse.microprofile.graphql.Query;
import org.eclipse.microprofile.graphql.Source;

/**
 * The order part of the GraphQL API, written code-first: the {@code order} query, the {@code
 * Order.pets} edge and the {@code watchOrder} subscription.
 */
@GraphQLApi
public class OrderGraphQlApi {

  private final OrderService orders;
  private final PetRepository pets;

  OrderGraphQlApi(OrderService orders, PetRepository pets) {
    this.orders = orders;
    this.pets = pets;
  }

  /**
   * Finds an order.
   *
   * @param id the order id, a {@code String} for the reason given on {@code PetGraphQlApi.pet}
   * @return the order
   */
  @Query
  public Order order(@Name("id") @NonNull @Id String id) {
    return orders.get(UUID.fromString(id));
  }

  /**
   * The {@code Order.pets} edge. Taking a {@code List<Order>} as the source makes SmallRye batch
   * it: one call resolves the pets of every order in the selection, and the result has one list per
   * order. A pet that no longer exists is {@code null} in its list.
   *
   * @param orders the orders whose pets are wanted
   * @return the pets of each order, in the same order
   */
  public List<List<Pet>> pets(@Source List<Order> orders) {
    return orders.stream()
        .map(order -> order.petIds().stream().map(id -> pets.findById(id).orElse(null)).toList())
        .toList();
  }

  /**
   * Watches an order: its current status first, then every change, completing once it is delivered.
   *
   * @param orderId the order id
   * @return the status updates
   */
  @Subscription
  public Multi<@NonNull OrderStatusUpdate> watchOrder(
      @Name("orderId") @NonNull @Id String orderId) {
    return Multi.createFrom()
        .emitter(emitter -> {
          Runnable stop;
          try {
            stop =
                orders.watch(
                    UUID.fromString(orderId),
                    update -> {
                      emitter.emit(update);
                      if (update.status() == OrderStatus.ORDER_STATUS_DELIVERED) {
                        emitter.complete();
                      }
                    });
          } catch (RuntimeException e) {
            emitter.fail(e);
            return;
          }
          emitter.onTermination(stop::run);
        });
  }
}
