package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderIdView;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.scenarios.GraphQlWsSubscriptions;
import io.github.bijnagte.petstore.scenarios.SubscriptionTransport;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/**
 * The GraphQL subscription tests that need the app's internals: the watcher count of {@code
 * watchOrder}. The scenario suite checks the updates over graphql-ws; the app must also release its
 * watcher when the stream ends or the client goes away.
 */
@MicronautTest
class GraphQlSubscriptionWatcherTest {

  @Inject EmbeddedServer http;

  @Inject PetService pets;

  @Inject OrderService orders;

  private Order placeOrder() {
    Pet pet =
        pets.create(
            PetData.builder()
                .name("Watched")
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
    return orders.place(PlaceOrderRequest.builder().petIds(List.of(pet.toPetId())).build());
  }

  private SubscriptionTransport.Subscription watch(Order order) {
    return new GraphQlWsSubscriptions()
        .open(
            http.getURI(),
            "subscription { watchOrder(orderId: \"" + order.id() + "\") { status } }");
  }

  @Test
  void completingTheSubscriptionUnregistersTheWatcher() throws Exception {
    Order order = placeOrder();

    try (SubscriptionTransport.Subscription subscription = watch(order)) {
      subscription.awaitFirst(Duration.ofSeconds(10));
      assertEquals(1, orders.watcherCount(order));

      orders.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

      assertEquals(2, subscription.awaitCompletion(Duration.ofSeconds(10)).size());
      awaitWatchers(order, 0);
    }
  }

  @Test
  void cancellingTheSubscriptionUnregistersTheWatcher() throws Exception {
    Order order = placeOrder();

    SubscriptionTransport.Subscription subscription = watch(order);
    subscription.awaitFirst(Duration.ofSeconds(10));
    assertEquals(1, orders.watcherCount(order));

    subscription.close();

    awaitWatchers(order, 0);
  }

  private void awaitWatchers(OrderIdView orderId, int expected) throws InterruptedException {
    await(() -> orders.watcherCount(orderId) == expected);
    assertEquals(expected, orders.watcherCount(orderId));
  }

  private static void await(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
      Thread.sleep(20);
    }
  }
}
