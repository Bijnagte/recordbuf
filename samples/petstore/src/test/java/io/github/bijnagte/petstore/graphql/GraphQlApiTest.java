package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderIdView;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PetData;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.graphql.test.tester.GraphQlTester;
import reactor.core.Disposable;

/**
 * The GraphQL tests that need the app's internals: the generated schema resource and the watcher
 * count of the {@code watchOrder} subscription. The black-box GraphQL scenarios live in {@code
 * samples/scenarios/src/graphql} and run through the {@code SpringGraphQl*ScenariosTest} classes.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.grpc.server.port=0",
      "spring.grpc.server.inprocess.name=petstore-graphql"
    })
@AutoConfigureGraphQlTester
class GraphQlApiTest {

  @Autowired GraphQlTester graphQl;

  @Autowired PetService pets;

  @Autowired OrderService orders;

  private Pet newPet(String name) {
    return pets.create(
        PetData.builder()
            .name(name)
            .kind(Bird.builder().species("Parrot").canTalk(true).build())
            .build());
  }

  private Order placeOrder(Pet... ordered) {
    return orders.place(
        PlaceOrderRequest.builder()
            .petIds(List.of(ordered).stream().map(Pet::toPetId).toList())
            .build());
  }

  @Test
  void generatedSchemaHasInputTypesAndNoOutputTypeForInputOnlyRequests() throws IOException {
    Resource[] files =
        new PathMatchingResourcePatternResolver()
            .getResources("classpath*:graphql/**/petstore.graphqls");
    assertEquals(1, files.length);
    String sdl = files[0].getContentAsString(StandardCharsets.UTF_8);

    assertTrue(sdl.contains("input PetDataInput {"), sdl);
    assertTrue(sdl.contains("input PetDataKindInput @oneOf {"), sdl);
    assertTrue(sdl.contains("input UpdatePetRequestInput {"), sdl);
    assertTrue(sdl.contains("input PlaceOrderRequestInput {"), sdl);
    assertFalse(sdl.contains("input PetInput"), sdl);
    assertFalse(sdl.contains("type GetPetRequest"), sdl);
    assertFalse(sdl.contains("type PlaceOrderRequest"), sdl);
    assertTrue(
        sdl.contains("type Pet implements PetIdView & PetDataView & PetMetadataView @key"), sdl);
  }

  /** The scenario suite checks the updates; the app must also release the watcher at the end. */
  @Test
  void completingTheSubscriptionUnregistersTheWatcher() throws Exception {
    Order order = placeOrder(newPet("Watched"));
    CompletableFuture<String> current = new CompletableFuture<>();

    CompletableFuture<List<String>> statuses =
        graphQl
            .document(watchOrderSubscription(order))
            .executeSubscription()
            .toFlux("watchOrder.status", String.class)
            .doOnNext(current::complete)
            .collectList()
            .toFuture();
    assertEquals("ORDER_STATUS_PLACED", current.get(10, TimeUnit.SECONDS));

    orders.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

    assertEquals(
        List.of("ORDER_STATUS_PLACED", "ORDER_STATUS_DELIVERED"),
        statuses.get(10, TimeUnit.SECONDS));
    awaitWatchers(order, 0);
  }

  @Test
  void watchingADeliveredOrderSendsItsStatusOnceAndCompletes() throws Exception {
    Order order = placeOrder(newPet("Delivered"));
    orders.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

    List<String> statuses =
        graphQl
            .document(watchOrderSubscription(order))
            .executeSubscription()
            .toFlux("watchOrder.status", String.class)
            .collectList()
            .toFuture()
            .get(10, TimeUnit.SECONDS);

    assertEquals(List.of("ORDER_STATUS_DELIVERED"), statuses);
    awaitWatchers(order, 0);
  }

  @Test
  void cancellingTheSubscriptionUnregistersTheWatcher() throws Exception {
    Order order = placeOrder(newPet("Cancelled"));
    CompletableFuture<String> current = new CompletableFuture<>();

    Disposable subscription =
        graphQl
            .document(watchOrderSubscription(order))
            .executeSubscription()
            .toFlux("watchOrder.status", String.class)
            .doOnNext(current::complete)
            .subscribe();
    assertEquals("ORDER_STATUS_PLACED", current.get(10, TimeUnit.SECONDS));
    assertEquals(1, orders.watcherCount(order));

    subscription.dispose();

    awaitWatchers(order, 0);
  }

  private static String watchOrderSubscription(OrderIdView order) {
    return "subscription { watchOrder(orderId: \"" + order.id() + "\") { status } }";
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
