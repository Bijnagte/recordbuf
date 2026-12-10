package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.scenarios.GraphQlWsSubscriptions;
import io.github.bijnagte.petstore.scenarios.SubscriptionTransport;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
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
            Pet.builder()
                .name("Watched")
                .kind(Bird.builder().species("Parrot").canTalk(true).build())
                .build());
    return orders.place(PlaceOrderRequest.builder().petIds(List.of(pet.id())).build());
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
      assertEquals(1, orders.watcherCount(order.id()));

      orders.advance(order.id(), OrderStatus.ORDER_STATUS_DELIVERED);

      assertEquals(2, subscription.awaitCompletion(Duration.ofSeconds(10)).size());
      awaitWatchers(order.id(), 0);
    }
  }

  @Test
  void cancellingTheSubscriptionUnregistersTheWatcher() throws Exception {
    Order order = placeOrder();

    SubscriptionTransport.Subscription subscription = watch(order);
    subscription.awaitFirst(Duration.ofSeconds(10));
    assertEquals(1, orders.watcherCount(order.id()));

    subscription.close();

    awaitWatchers(order.id(), 0);
  }

  private void awaitWatchers(UUID orderId, int expected) throws InterruptedException {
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
