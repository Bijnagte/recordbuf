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
import io.github.bijnagte.petstore.scenarios.SseSubscriptions;
import io.github.bijnagte.petstore.scenarios.SubscriptionTransport;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The subscription test that needs the app's internals: the watcher count of {@code watchOrder}.
 * The scenario suite checks the updates over server-sent events; the app must also release its
 * watcher when the stream ends or the client goes away.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DgsSubscriptionWatcherTest {

  @LocalServerPort int port;

  @Autowired PetService pets;

  @Autowired OrderService orders;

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
    return new SseSubscriptions()
        .open(
            URI.create("http://localhost:" + port),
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

  /**
   * A servlet only notices that an SSE client went away when it next writes to it, so the watcher
   * is released by an update after the client closed (the first write may still land in the socket
   * buffer), not at the close itself.
   */
  @Test
  void aClosedClientIsReleasedByTheNextUpdate() throws Exception {
    Order order = placeOrder();

    SubscriptionTransport.Subscription subscription = watch(order);
    subscription.awaitFirst(Duration.ofSeconds(10));
    assertEquals(1, orders.watcherCount(order));

    subscription.close();
    await(() -> {
      orders.advance(order, OrderStatus.ORDER_STATUS_PACKED);
      return orders.watcherCount(order) == 0;
    });

    assertEquals(0, orders.watcherCount(order));
    assertEquals(
        OrderStatus.ORDER_STATUS_SHIPPED,
        orders.advance(order, OrderStatus.ORDER_STATUS_SHIPPED).status());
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
