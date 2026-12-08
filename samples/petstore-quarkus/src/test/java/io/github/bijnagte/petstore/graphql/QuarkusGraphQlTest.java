package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import io.github.bijnagte.petstore.scenarios.GraphQlClient;
import io.github.bijnagte.petstore.scenarios.HttpCalls;
import io.github.bijnagte.petstore.scenarios.PetStoreTarget;
import io.github.bijnagte.petstore.scenarios.QuarkusTarget;
import io.github.bijnagte.petstore.scenarios.ScenarioJson;
import io.github.bijnagte.petstore.scenarios.SubscriptionTransport;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * What the code-first GraphQL API serves, with its data created over REST. The shared GraphQL
 * scenarios create theirs through mutations that SmallRye cannot build (see the Quarkus bindings in
 * {@code scenarios/}); these tests cover the parts it can: the queries, the {@code Order.pets}
 * edge, {@code deletePet}, the {@code watchOrder} subscription and the watcher released on cancel.
 */
@QuarkusTest
class QuarkusGraphQlTest {

  @TestHTTPResource URL http;

  @Inject OrderService orderService;

  private PetStoreTarget target() {
    return QuarkusTarget.of(http);
  }

  private Pet createPet(String name) {
    HttpCalls.Reply reply =
        new HttpCalls(target())
            .post(
                "/pets",
                ScenarioJson.write(
                    Pet.builder()
                        .name(name)
                        .kind(Bird.builder().species("Parrot").canTalk(true).build())
                        .build()));
    assertTrue(reply.isSuccess(), reply.status() + " " + reply.body());
    return reply.as(Pet.class);
  }

  private Order placeOrder(Pet... pets) {
    HttpCalls.Reply reply =
        new HttpCalls(target())
            .post(
                "/orders",
                ScenarioJson.write(
                    PlaceOrderRequest.builder()
                        .petIds(List.of(pets).stream().map(Pet::id).toList())
                        .build()));
    assertTrue(reply.isSuccess(), reply.status() + " " + reply.body());
    return reply.as(Order.class);
  }

  private void advance(Order order, String status) {
    HttpCalls.Reply reply =
        new HttpCalls(target())
            .post("/orders/" + order.id() + "/status", "{\"status\":\"" + status + "\"}");
    assertTrue(reply.isSuccess(), reply.status() + " " + reply.body());
  }

  @Test
  void petsQueryReturnsTheSeededPetsWithLongAndDateTime() {
    JsonNode pets =
        new GraphQlClient(target())
            .execute("{ pets { id name priceCents addedAt tags status } }")
            .assertNoErrors()
            .data()
            .path("pets");

    JsonNode rex = null;
    for (JsonNode pet : pets) {
      if ("Rex".equals(pet.path("name").asString())) {
        rex = pet;
      }
    }
    assertFalse(rex == null, pets.toString());
    assertEquals(25_000L, rex.path("priceCents").asLong());
    assertTrue(rex.path("priceCents").isIntegralNumber(), rex.toString());
    assertTrue(Instant.parse(rex.path("addedAt").asString()).isAfter(Instant.EPOCH));
    assertEquals("PET_STATUS_AVAILABLE", rex.path("status").asString());
    assertEquals("friendly", rex.path("tags").path(0).asString());
  }

  @Test
  void petQueryFindsAPetByItsId() {
    Pet created = createPet("Findable");

    JsonNode pet =
        new GraphQlClient(target())
            .execute(
                "query($id: ID!) { pet(id: $id) { id name } }",
                Map.of("id", created.id().toString()))
            .assertNoErrors()
            .data()
            .path("pet");

    assertEquals("Findable", pet.path("name").asString());
    assertEquals(created.id().toString(), pet.path("id").asString());
  }

  @Test
  void aMissingPetIsANotFoundErrorAndAMalformedIdIsABadRequest() {
    GraphQlClient graphQl = new GraphQlClient(target());

    GraphQlClient.Response missing =
        graphQl.execute(
            "query($id: ID!) { pet(id: $id) { name } }",
            Map.of("id", UUID.randomUUID().toString()));
    GraphQlClient.Response malformed =
        graphQl.execute("query($id: ID!) { pet(id: $id) { name } }", Map.of("id", "not-a-uuid"));

    assertEquals("NOT_FOUND", missing.classification(0));
    assertTrue(missing.data().path("pet").isNull(), missing.body().toString());
    assertEquals("BAD_REQUEST", malformed.classification(0));
  }

  /** One query asks for two orders' pets; SmallRye batches the edge into one call. */
  @Test
  void orderPetsEdgeResolvesEachOrdersPets() {
    Pet first = createPet("First");
    Pet second = createPet("Second");
    Order both = placeOrder(first, second);
    Order justSecond = placeOrder(second);

    JsonNode data =
        new GraphQlClient(target())
            .execute(
                """
                query($a: ID!, $b: ID!) {
                  both: order(id: $a) { status attributes { key value } pets { name } }
                  one: order(id: $b) { pets { name } }
                }
                """,
                Map.of("a", both.id().toString(), "b", justSecond.id().toString()))
            .assertNoErrors()
            .data();

    assertEquals("ORDER_STATUS_PLACED", data.at("/both/status").asString());
    assertEquals("First", data.at("/both/pets/0/name").asString());
    assertEquals("Second", data.at("/both/pets/1/name").asString());
    assertEquals(1, data.at("/one/pets").size());
    assertEquals("Second", data.at("/one/pets/0/name").asString());
  }

  @Test
  void deletePetMutationRemovesThePet() {
    Pet doomed = createPet("Doomed");

    JsonNode deleted =
        new GraphQlClient(target())
            .execute(
                "mutation($id: ID!) { deletePet(id: $id) }", Map.of("id", doomed.id().toString()))
            .assertNoErrors()
            .data();

    assertTrue(deleted.path("deletePet").asBoolean());
    assertEquals(404, new HttpCalls(target()).get("/pets/" + doomed.id()).status());
  }

  /**
   * The first update is the order's current status; three status changes (over REST, which shares
   * the store) reach the watcher as three more, and the stream ends on {@code DELIVERED}.
   */
  @Test
  void watchOrderEmitsTheCurrentStatusThenEachChangeAndCompletesWhenDelivered() {
    PetStoreTarget target = target();
    Order order = placeOrder(createPet("Watched"));

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \""
                    + order.id()
                    + "\") { orderId status } }")) {
      JsonNode first = subscription.awaitFirst(Duration.ofSeconds(30));
      assertEquals("ORDER_STATUS_PLACED", first.at("/data/watchOrder/status").asString());
      for (String status :
          List.of("ORDER_STATUS_PACKED", "ORDER_STATUS_SHIPPED", "ORDER_STATUS_DELIVERED")) {
        advance(order, status);
      }

      List<JsonNode> updates = subscription.awaitCompletion(Duration.ofSeconds(30));

      assertEquals(
          List.of(
              "ORDER_STATUS_PLACED",
              "ORDER_STATUS_PACKED",
              "ORDER_STATUS_SHIPPED",
              "ORDER_STATUS_DELIVERED"),
          updates.stream().map(u -> u.at("/data/watchOrder/status").asString()).toList());
      assertEquals(order.id().toString(), updates.get(0).at("/data/watchOrder/orderId").asString());
    }
  }

  /** Closing the WebSocket cancels the subscription, which releases the order's watcher. */
  @Test
  void cancellingASubscriptionUnregistersTheWatcher() throws InterruptedException {
    PetStoreTarget target = target();
    Order order = placeOrder(createPet("Dropped"));

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \"" + order.id() + "\") { status } }")) {
      subscription.awaitFirst(Duration.ofSeconds(30));
      assertEquals(1, orderService.watcherCount(order.id()));
    }

    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (orderService.watcherCount(order.id()) > 0 && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertEquals(0, orderService.watcherCount(order.id()));
  }
}
