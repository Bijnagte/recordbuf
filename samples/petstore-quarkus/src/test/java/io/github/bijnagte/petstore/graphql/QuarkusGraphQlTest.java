package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.scenarios.GraphQlClient;
import io.github.bijnagte.petstore.scenarios.PetStoreFixtures;
import io.github.bijnagte.petstore.scenarios.PetStoreTarget;
import io.github.bijnagte.petstore.scenarios.QuarkusTarget;
import io.github.bijnagte.petstore.scenarios.SubscriptionTransport;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * What the shared GraphQL scenarios do not cover on the code-first API, with its data created over
 * REST by the target's fixtures: every case of the {@code kind} union, the queries that need no
 * {@code kind}, the malformed id, the {@code Order.pets} edge over several orders, and the watcher
 * released on cancel (which needs the app's internals).
 */
@QuarkusTest
class QuarkusGraphQlTest {

  @TestHTTPResource URL http;

  @Inject OrderService orderService;

  private PetStoreTarget target() {
    return QuarkusTarget.of(http);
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

  /** The seeded pets are a dog, a cat and a bird, so each member of the {@code PetKind} union. */
  @Test
  void kindResolvesEveryMemberOfThePetKindUnion() {
    JsonNode pets =
        new GraphQlClient(target())
            .execute(
                """
                {
                  pets {
                    name
                    kind {
                      __typename
                      ... on Dog { breed }
                      ... on Cat { indoor }
                      ... on Bird { species }
                    }
                  }
                }
                """)
            .assertNoErrors()
            .data()
            .path("pets");

    Map<String, JsonNode> kinds = new HashMap<>();
    for (JsonNode pet : pets) {
      kinds.put(pet.path("name").asString(), pet.path("kind"));
    }
    assertEquals("Dog", kinds.get("Rex").path("__typename").asString());
    assertEquals("Cat", kinds.get("Tom").path("__typename").asString());
    assertEquals("Bird", kinds.get("Tweety").path("__typename").asString());
  }

  @Test
  void petQueryFindsAPetByItsId() {
    String created = target().fixtures().createPet("Findable");

    JsonNode pet =
        new GraphQlClient(target())
            .execute("query($id: ID!) { pet(id: $id) { id name } }", Map.of("id", created))
            .assertNoErrors()
            .data()
            .path("pet");

    assertEquals("Findable", pet.path("name").asString());
    assertEquals(created, pet.path("id").asString());
  }

  /** The shared scenarios cover the not-found error; this is the malformed id. */
  @Test
  void aMalformedPetIdIsABadRequest() {
    GraphQlClient.Response malformed =
        new GraphQlClient(target())
            .execute("query($id: ID!) { pet(id: $id) { name } }", Map.of("id", "not-a-uuid"));

    assertEquals("BAD_REQUEST", malformed.classification(0));
  }

  /** One query asks for two orders' pets. */
  @Test
  void orderPetsEdgeResolvesEachOrdersPets() {
    PetStoreFixtures fixtures = target().fixtures();
    String first = fixtures.createPet("First");
    String second = fixtures.createPet("Second");
    String both = fixtures.placeOrder(first, second);
    String justSecond = fixtures.placeOrder(second);

    JsonNode data =
        new GraphQlClient(target())
            .execute(
                """
                query($a: ID!, $b: ID!) {
                  both: order(id: $a) { status attributes { key value } pets { name } }
                  one: order(id: $b) { pets { name } }
                }
                """,
                Map.of("a", both, "b", justSecond))
            .assertNoErrors()
            .data();

    assertEquals("ORDER_STATUS_PLACED", data.at("/both/status").asString());
    assertEquals("First", data.at("/both/pets/0/name").asString());
    assertEquals("Second", data.at("/both/pets/1/name").asString());
    assertEquals(1, data.at("/one/pets").size());
    assertEquals("Second", data.at("/one/pets/0/name").asString());
  }

  /** The stream completes at DELIVERED, and the watcher goes with it. */
  @Test
  void completingASubscriptionUnregistersTheWatcher() throws InterruptedException {
    PetStoreTarget target = target();
    UUID order = UUID.fromString(target.fixtures().newOrder("Finished"));

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \"" + order + "\") { status } }")) {
      subscription.awaitFirst(Duration.ofSeconds(30));
      assertEquals(1, orderService.watcherCount(order));

      orderService.advance(order, OrderStatus.ORDER_STATUS_DELIVERED);

      assertEquals(2, subscription.awaitCompletion(Duration.ofSeconds(30)).size());
    }

    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (orderService.watcherCount(order) > 0 && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertEquals(0, orderService.watcherCount(order));
  }

  /** Closing the WebSocket cancels the subscription, which releases the order's watcher. */
  @Test
  void cancellingASubscriptionUnregistersTheWatcher() throws InterruptedException {
    PetStoreTarget target = target();
    UUID order = UUID.fromString(target.fixtures().newOrder("Dropped"));

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \"" + order + "\") { status } }")) {
      subscription.awaitFirst(Duration.ofSeconds(30));
      assertEquals(1, orderService.watcherCount(order));
    }

    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (orderService.watcherCount(order) > 0 && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertEquals(0, orderService.watcherCount(order));
  }
}
