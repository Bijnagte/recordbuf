package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.model.OrderId;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * What the shared GraphQL scenarios do not cover on the code-first API, with its data created over
 * REST by the target's fixtures: every case of the {@code kind} union, the queries that need no
 * {@code kind}, the view interfaces, {@code createPet} and {@code updatePet} with the flat oneof
 * input SmallRye derives, {@code placeOrder} with {@code PetIdInput}s, the malformed id, the {@code
 * Order.pets} edge over several orders, and the watcher released on cancel (which needs the app's
 * internals).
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

  /**
   * The seeded pets are a dog, a cat and a bird, so each member of the {@code PetDataKind} union.
   */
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

  /** SmallRye makes each view interface the record implements a GraphQL interface. */
  @Test
  void petImplementsItsViewInterfaces() {
    JsonNode data =
        new GraphQlClient(target())
            .execute(
                """
                {
                  __type(name: "Pet") { interfaces { name } }
                  pets { ... on PetIdView { id } ... on PetDataView { name } }
                }
                """)
            .assertNoErrors()
            .data();

    List<String> interfaces = new ArrayList<>();
    for (JsonNode type : data.at("/__type/interfaces")) {
      interfaces.add(type.path("name").asString());
    }
    assertEquals(
        List.of("PetDataView", "PetIdView", "PetMetadataView"),
        interfaces.stream().sorted().toList());
    assertFalse(data.at("/pets/0/id").asString().isEmpty(), data.toString());
    assertFalse(data.at("/pets/0/name").asString().isEmpty(), data.toString());
  }

  /**
   * {@code createPet} takes a {@code PetDataInput} and {@code updatePet} the flat {@code
   * UpdatePetRequestInput}. SmallRye derives the oneof flat, so the input sets the member ({@code
   * dog}) directly; the shared scenarios send {@code kind} as a {@code @oneOf} object and stay
   * disabled.
   */
  @Test
  void createPetAndUpdatePetTakeTheFlatOneofInput() {
    GraphQlClient graphQl = new GraphQlClient(target());
    Map<String, Object> dog = Map.of("breed", "Beagle", "goodBoy", true);

    JsonNode created =
        graphQl
            .execute(
                """
                mutation($input: PetDataInput!) {
                  createPet(input: $input) {
                    id name status priceCents addedAt kind { __typename ... on Dog { breed } }
                  }
                }
                """,
                Map.of("input", Map.of("name", "Flat", "dog", dog, "priceCents", 12_000)))
            .assertNoErrors()
            .data()
            .path("createPet");
    assertEquals("Flat", created.path("name").asString());
    assertEquals("PET_STATUS_AVAILABLE", created.path("status").asString());
    assertEquals("Beagle", created.at("/kind/breed").asString());

    String id = created.path("id").asString();
    JsonNode updated =
        graphQl
            .execute(
                """
                mutation($input: UpdatePetRequestInput!) {
                  updatePet(input: $input) { id name addedAt updatedAt kind { __typename } }
                }
                """,
                Map.of(
                    "input",
                    Map.of(
                        "id",
                        id,
                        "name",
                        "Flatter",
                        "kind",
                        "cat",
                        "cat",
                        Map.of("breed", "Tabby", "indoor", true))))
            .assertNoErrors()
            .data()
            .path("updatePet");
    assertEquals(id, updated.path("id").asString());
    assertEquals("Flatter", updated.path("name").asString());
    assertEquals("Cat", updated.at("/kind/__typename").asString());
    assertEquals(created.path("addedAt"), updated.path("addedAt"));
    assertTrue(updated.path("updatedAt").isString(), updated.toString());
  }

  /** {@code placeOrder} without {@code attributes}: each pet id is a {@code PetIdInput}. */
  @Test
  void placeOrderTakesPetIdInputs() {
    String pet = target().fixtures().createPet("Ordered");

    JsonNode order =
        new GraphQlClient(target())
            .execute(
                """
                mutation($input: PlaceOrderRequestInput!) {
                  placeOrder(input: $input) { status petIds { id } pets { name } }
                }
                """,
                Map.of("input", Map.of("petIds", List.of(Map.of("id", pet)))))
            .assertNoErrors()
            .data()
            .path("placeOrder");

    assertEquals("ORDER_STATUS_PLACED", order.path("status").asString());
    assertEquals(pet, order.at("/petIds/0/id").asString());
    assertEquals("Ordered", order.at("/pets/0/name").asString());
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
    OrderId order = orderId(target.fixtures().newOrder("Finished"));

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \"" + order.id() + "\") { status } }")) {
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
    OrderId order = orderId(target.fixtures().newOrder("Dropped"));

    try (SubscriptionTransport.Subscription subscription =
        target
            .subscriptions()
            .open(
                target.httpBase(),
                "subscription { watchOrder(orderId: \"" + order.id() + "\") { status } }")) {
      subscription.awaitFirst(Duration.ofSeconds(30));
      assertEquals(1, orderService.watcherCount(order));
    }

    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (orderService.watcherCount(order) > 0 && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    assertEquals(0, orderService.watcherCount(order));
  }

  private static OrderId orderId(String id) {
    return OrderId.builder().id(UUID.fromString(id)).build();
  }
}
