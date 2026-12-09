package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.domain.NotFoundException;
import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetRepository;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.smallrye.graphql.api.Subscription;
import io.smallrye.graphql.api.federation.Resolver;
import io.smallrye.mutiny.Multi;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.GraphQLException;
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
   * Resolves an {@code Order} for a federation {@code _entities} lookup.
   *
   * @param id the order id, as the router sends it in the representation
   * @return the order
   */
  @Resolver
  public Order resolveOrder(@Name("id") @NonNull @Id String id) {
    return orders.get(UUID.fromString(id));
  }

  /**
   * The {@code Order.pets} edge, resolved per order. A pet that no longer exists is {@code null} in
   * the list, and SmallRye reports one error naming it: a {@link GraphQLException} carries the
   * partial list, which SmallRye returns as the field's data next to the error. The batched form
   * ({@code @Source List<Order>}) cannot do this, because an exception there fails every order's
   * list at once.
   *
   * @param order the order whose pets are wanted
   * @return the pets, in the order's {@code petIds} order
   * @throws GraphQLException when a pet is missing, with the pets that were found as partial
   *     results
   */
  public List<Pet> pets(@Source Order order) throws GraphQLException {
    List<Pet> found = new ArrayList<>();
    NotFoundException firstMissing = null;
    for (UUID id : order.petIds()) {
      Pet pet = pets.findById(id).orElse(null);
      if (pet == null && firstMissing == null) {
        firstMissing = new NotFoundException("pet", id.toString());
      }
      found.add(pet);
    }
    if (firstMissing != null) {
      throw new GraphQLException(firstMissing.getMessage(), firstMissing, found);
    }
    return found;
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
