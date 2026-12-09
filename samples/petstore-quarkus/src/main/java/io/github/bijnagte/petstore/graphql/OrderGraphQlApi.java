package io.github.bijnagte.petstore.graphql;

import io.github.bijnagte.petstore.config.ValidationConfig.GrpcValidator;
import io.github.bijnagte.petstore.domain.NotFoundException;
import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetRepository;
import io.github.bijnagte.petstore.model.AdvanceOrderRequest;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.OrderStatusUpdate;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.smallrye.graphql.api.Subscription;
import io.smallrye.graphql.api.federation.Resolver;
import io.smallrye.mutiny.Multi;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.eclipse.microprofile.graphql.GraphQLApi;
import org.eclipse.microprofile.graphql.GraphQLException;
import org.eclipse.microprofile.graphql.Id;
import org.eclipse.microprofile.graphql.Mutation;
import org.eclipse.microprofile.graphql.Name;
import org.eclipse.microprofile.graphql.NonNull;
import org.eclipse.microprofile.graphql.Query;
import org.eclipse.microprofile.graphql.Source;

/**
 * The order part of the GraphQL API, written code-first: the {@code order} query, the {@code
 * Order.pets} edge, the {@code placeOrder} and {@code advanceOrder} mutations and the {@code
 * watchOrder} subscription. The mutations take the generated request records as input types:
 * SmallRye reads each record's public {@code @JsonCreator} ({@code fromJson}), which has no carrier
 * parameter.
 */
@GraphQLApi
public class OrderGraphQlApi {

  private final OrderService orders;
  private final PetRepository pets;
  private final Validator validator;

  OrderGraphQlApi(OrderService orders, PetRepository pets, @GrpcValidator Validator validator) {
    this.orders = orders;
    this.pets = pets;
    this.validator = validator;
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
   * Places an order. The record is validated here, not with {@code @Valid}: the JSON read enforces
   * only {@code not_null}, so an empty {@code petIds} violates {@code not_empty} only when a
   * validator runs, and a {@code ConstraintViolationException} thrown from a data fetcher is
   * rendered by SmallRye as its own {@code ValidationError}, where the other samples answer {@code
   * BAD_REQUEST}. The violations leave as an {@link IllegalArgumentException}, which {@code
   * ClassificationExtension} classifies as {@code BAD_REQUEST}. A request that carries {@code
   * attributes} fails inside SmallRye (see the sample's README, "Gaps"): SmallRye 3.0.0.Beta9 and
   * 3.0.0 set a {@code Map} input field by reflection, which a record's final field refuses.
   *
   * @param input the pets to order, as the generated {@code PlaceOrderRequestInput}
   * @return the stored order
   * @throws IllegalArgumentException when the request violates a constraint
   */
  @Mutation
  public Order placeOrder(@Name("input") PlaceOrderRequest input) {
    Set<ConstraintViolation<PlaceOrderRequest>> violations = validator.validate(input);
    if (!violations.isEmpty()) {
      throw new IllegalArgumentException(
          violations.stream()
              .map(v -> "input." + v.getPropertyPath() + ": " + v.getMessage())
              .sorted()
              .collect(Collectors.joining("; ")));
    }
    return orders.place(input);
  }

  /**
   * Moves an order to a status.
   *
   * @param input the order id and the new status, as the generated {@code AdvanceOrderRequestInput}
   * @return the updated order
   */
  @Mutation
  public Order advanceOrder(@Name("input") AdvanceOrderRequest input) {
    return orders.advance(input.orderId(), input.status());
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
