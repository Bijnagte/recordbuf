package io.github.bijnagte.petstore.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bijnagte.petstore.domain.OrderService;
import io.github.bijnagte.petstore.domain.PetService;
import io.github.bijnagte.petstore.model.Bird;
import io.github.bijnagte.petstore.model.Dog;
import io.github.bijnagte.petstore.model.Order;
import io.github.bijnagte.petstore.model.OrderStatus;
import io.github.bijnagte.petstore.model.Pet;
import io.github.bijnagte.petstore.model.PlaceOrderRequest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.tester.AutoConfigureGraphQlTester;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.graphql.test.tester.GraphQlTester;
import reactor.core.Disposable;

/**
 * The GraphQL transport over the same services as REST and gRPC: the generated schema and wiring,
 * the {@code Order.pets} edge, the federation entities, the mutations that read generated input
 * types into the records, and the {@code watchOrder} subscription.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.grpc.server.port=0",
      "spring.grpc.server.inprocess.name=petstore-graphql"
    })
@AutoConfigureGraphQlTester
class GraphQlApiTest {

  @LocalServerPort int port;

  @Autowired GraphQlTester graphQl;

  @Autowired PetService pets;

  @Autowired OrderService orders;

  private Pet newPet(String name) {
    return pets.create(
        Pet.builder()
            .name(name)
            .kind(Bird.builder().species("Parrot").canTalk(true).build())
            .build());
  }

  private Order placeOrder(Pet... ordered) {
    return orders.place(
        PlaceOrderRequest.builder()
            .petIds(List.of(ordered).stream().map(Pet::id).toList())
            .build());
  }

  @Test
  void petsQueryReturnsTheGeneratedTypesWithFragmentsLongAndDateTime() {
    List<Map<String, Object>> result =
        graphQl
            .document(
                """
                fragment PetFields on Pet {
                  id
                  name
                  priceCents
                  addedAt
                  kind { __typename ...DogFields }
                }
                fragment DogFields on Dog { breed }
                { pets { ...PetFields } }
                """)
            .execute()
            .path("pets")
            .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
            .get();

    Map<String, Object> rex =
        result.stream().filter(pet -> "Rex".equals(pet.get("name"))).findFirst().orElseThrow();
    assertEquals(25_000L, assertInstanceOf(Number.class, rex.get("priceCents")).longValue());
    assertNotNull(Instant.parse((String) rex.get("addedAt")));
    assertEquals(Map.of("__typename", "Dog", "breed", "Labrador"), rex.get("kind"));
    assertTrue(result.stream().anyMatch(pet -> "Tom".equals(pet.get("name"))));
    assertTrue(result.stream().anyMatch(pet -> "Tweety".equals(pet.get("name"))));
  }

  /** Covers AE2: a deleted pet is null in place, with one error naming its id. */
  @Test
  void orderEdgeReturnsNullAndAnErrorForADeletedPet() {
    Pet kept = newPet("Kept");
    Pet gone = newPet("Gone");
    Order order = placeOrder(kept, gone);
    pets.delete(gone.id());

    graphQl
        .document("query($id: ID!) { order(id: $id) { pets { name } } }")
        .variable("id", order.id().toString())
        .execute()
        .errors()
        .satisfy(errors -> {
          assertEquals(1, errors.size());
          assertTrue(errors.get(0).getMessage().contains(gone.id().toString()));
        })
        .path("order.pets[0].name")
        .entity(String.class)
        .isEqualTo("Kept")
        .path("order.pets[1]")
        .valueIsNull();
  }

  @Test
  void aMissingPetIsANotFoundError() {
    graphQl
        .document("query($id: ID!) { pet(id: $id) { name } }")
        .variable("id", UUID.randomUUID().toString())
        .execute()
        .errors()
        .expect(error -> "NOT_FOUND".equals(error.getErrorType().toString()))
        .verify()
        .path("pet")
        .valueIsNull();
  }

  /** Covers AE5: entity lookups for Pet and Order, and a subgraph SDL that carries both keys. */
  @Test
  void entityLookupsAndSubgraphSchemaAreServed() {
    Pet pet = newPet("Federated");
    Order order = placeOrder(pet);

    graphQl
        .document(
            """
            query($representations: [_Any!]!) {
              _entities(representations: $representations) {
                __typename
                ... on Pet { name }
                ... on Order { pets { name } }
              }
            }
            """)
        .variable(
            "representations",
            List.of(
                Map.of("__typename", "Pet", "id", pet.id().toString()),
                Map.of("__typename", "Order", "id", order.id().toString())))
        .execute()
        .errors()
        .verify()
        .path("_entities[0].name")
        .entity(String.class)
        .isEqualTo("Federated")
        .path("_entities[1].__typename")
        .entity(String.class)
        .isEqualTo("Order")
        .path("_entities[1].pets[0].name")
        .entity(String.class)
        .isEqualTo("Federated");

    String sdl =
        graphQl
            .document("{ _service { sdl } }")
            .execute()
            .path("_service.sdl")
            .entity(String.class)
            .get();
    assertTrue(sdl.contains("type Pet @key(fields : \"id\""), sdl);
    assertTrue(sdl.contains("type Order @key(fields : \"id\""), sdl);
  }

  private static final String CREATE_PET =
      """
      mutation($input: PetInput!) {
        createPet(input: $input) {
          id
          name
          status
          priceCents
          tags
          addedAt
          kind { __typename ... on Dog { breed goodBoy } }
        }
      }
      """;

  private static Map<String, Object> dogInput(String name) {
    return Map.of(
        "name",
        name,
        "kind",
        Map.of("dog", Map.of("breed", "Beagle", "goodBoy", true)),
        "priceCents",
        12_000,
        "tags",
        List.of("friendly", "small"));
  }

  /**
   * The stored record equals what the service (the same call the gRPC {@code CreatePet} makes)
   * stores for the same data; only the id and the added-at time the service assigns differ.
   */
  @Test
  void createPetReadsTheInputIntoTheRecordTheServiceStores() {
    Map<String, Object> created =
        graphQl
            .document(CREATE_PET)
            .variable("input", dogInput("Buddy"))
            .execute()
            .errors()
            .verify()
            .path("createPet")
            .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
            .get();

    assertEquals("Buddy", created.get("name"));
    assertEquals("PET_STATUS_AVAILABLE", created.get("status"));
    assertEquals(12_000L, assertInstanceOf(Number.class, created.get("priceCents")).longValue());
    assertEquals(List.of("friendly", "small"), created.get("tags"));
    assertEquals(
        Map.of("__typename", "Dog", "breed", "Beagle", "goodBoy", true), created.get("kind"));
    Pet stored = pets.get(UUID.fromString((String) created.get("id")));
    Pet viaService =
        pets.create(
            Pet.builder()
                .name("Buddy")
                .kind(Dog.builder().breed("Beagle").goodBoy(true).build())
                .priceCents(12_000)
                .tags(List.of("friendly", "small"))
                .build());
    assertEquals(withoutAssignedFields(viaService), withoutAssignedFields(stored));
  }

  private static Pet withoutAssignedFields(Pet pet) {
    return pet.toBuilder().id(null).addedAt(null).build();
  }

  @Test
  void updatePetChangesASeededPetAndALaterQuerySeesIt() {
    Pet seeded = newPet("Before");
    Map<String, Object> input = new HashMap<>(dogInput("After"));
    input.put("id", seeded.id().toString());

    graphQl
        .document(
            """
            mutation($input: PetInput!) {
              updatePet(input: $input) { id name kind { __typename } }
            }
            """)
        .variable("input", input)
        .execute()
        .errors()
        .verify()
        .path("updatePet.name")
        .entity(String.class)
        .isEqualTo("After")
        .path("updatePet.kind.__typename")
        .entity(String.class)
        .isEqualTo("Dog");

    graphQl
        .document("query($id: ID!) { pet(id: $id) { name priceCents kind { __typename } } }")
        .variable("id", seeded.id().toString())
        .execute()
        .path("pet.name")
        .entity(String.class)
        .isEqualTo("After")
        .path("pet.priceCents")
        .entity(Long.class)
        .isEqualTo(12_000L)
        .path("pet.kind.__typename")
        .entity(String.class)
        .isEqualTo("Dog");
  }

  @Test
  void deletePetRemovesThePet() {
    Pet doomed = newPet("Doomed");

    graphQl
        .document("mutation($id: ID!) { deletePet(id: $id) }")
        .variable("id", doomed.id().toString())
        .execute()
        .errors()
        .verify()
        .path("deletePet")
        .entity(Boolean.class)
        .isEqualTo(true);

    assertTrue(pets.list().stream().noneMatch(pet -> doomed.id().equals(pet.id())));
  }

  @Test
  void placeOrderTakesPetIdsAndAttributesAndResolvesThePetsEdge() {
    Pet first = newPet("First");
    Pet second = newPet("Second");

    graphQl
        .document(
            """
            mutation($input: PlaceOrderRequestInput!) {
              placeOrder(input: $input) {
                id
                status
                attributes { key value }
                pets { name }
              }
            }
            """)
        .variable(
            "input",
            Map.of(
                "petIds",
                List.of(first.id().toString(), second.id().toString()),
                "attributes",
                List.of(Map.of("key", "gift", "value", "yes"))))
        .execute()
        .errors()
        .verify()
        .path("placeOrder.status")
        .entity(String.class)
        .isEqualTo("ORDER_STATUS_PLACED")
        .path("placeOrder.attributes[0].key")
        .entity(String.class)
        .isEqualTo("gift")
        .path("placeOrder.attributes[0].value")
        .entity(String.class)
        .isEqualTo("yes")
        .path("placeOrder.pets[0].name")
        .entity(String.class)
        .isEqualTo("First")
        .path("placeOrder.pets[1].name")
        .entity(String.class)
        .isEqualTo("Second")
        .path("placeOrder.id")
        .entity(String.class)
        .satisfies(id ->
            assertEquals(Map.of("gift", "yes"), orders.get(UUID.fromString(id)).attributes()));
  }

  @Test
  void advanceOrderMutationReturnsTheNewStatus() {
    Order order = placeOrder(newPet("Shipped"));

    graphQl
        .document(
            """
            mutation($input: AdvanceOrderRequestInput!) {
              advanceOrder(input: $input) { id status }
            }
            """)
        .variable(
            "input", Map.of("orderId", order.id().toString(), "status", "ORDER_STATUS_PACKED"))
        .execute()
        .errors()
        .verify()
        .path("advanceOrder.status")
        .entity(String.class)
        .isEqualTo("ORDER_STATUS_PACKED");

    assertEquals(OrderStatus.ORDER_STATUS_PACKED, orders.get(order.id()).status());
  }

  /** The read enforces only not_null, so the app's Validator reports {@code not_empty}. */
  @Test
  void placeOrderWithNoPetIdsFailsTheNotEmptyConstraint() {
    int ordersBefore = orders.events().size();

    graphQl
        .document(
            """
            mutation($input: PlaceOrderRequestInput!) {
              placeOrder(input: $input) { id }
            }
            """)
        .variable("input", Map.of("petIds", List.of()))
        .execute()
        .errors()
        .satisfy(errors -> {
          assertEquals(1, errors.size());
          assertEquals("BAD_REQUEST", errors.get(0).getErrorType().toString());
          assertTrue(errors.get(0).getMessage().contains("petIds"), errors.get(0).getMessage());
        });
    assertEquals(ordersBefore, orders.events().size());
  }

  @Test
  void createPetWithAMalformedIdNamesTheInputPath() {
    Map<String, Object> input = new HashMap<>(dogInput("Broken"));
    input.put("id", "not-a-uuid");

    graphQl
        .document(CREATE_PET)
        .variable("input", input)
        .execute()
        .errors()
        .satisfy(errors -> {
          assertEquals(1, errors.size());
          assertEquals("BAD_REQUEST", errors.get(0).getErrorType().toString());
          assertTrue(errors.get(0).getMessage().contains("input.id"), errors.get(0).getMessage());
          assertEquals(List.of("input.id"), errors.get(0).getExtensions().get("inputPaths"));
        });
  }

  @Test
  void createPetWithTwoKindsSetIsRejectedByOneOf() {
    int petsBefore = pets.list().size();
    Map<String, Object> input =
        Map.of(
            "name",
            "Both",
            "kind",
            Map.of(
                "dog", Map.of("breed", "Beagle"),
                "cat", Map.of("breed", "Siamese")));

    graphQl
        .document(CREATE_PET)
        .variable("input", input)
        .execute()
        .errors()
        .satisfy(errors -> {
          assertEquals(1, errors.size());
          assertTrue(
              errors.get(0).getMessage().contains("Exactly one key must be specified"),
              errors.get(0).getMessage());
        });
    assertEquals(petsBefore, pets.list().size());
  }

  @Test
  void generatedSchemaHasInputTypesAndNoOutputTypeForInputOnlyRequests() throws IOException {
    Resource[] files =
        new PathMatchingResourcePatternResolver()
            .getResources("classpath*:graphql/**/petstore.graphqls");
    assertEquals(1, files.length);
    String sdl = files[0].getContentAsString(StandardCharsets.UTF_8);

    assertTrue(sdl.contains("input PetInput {"), sdl);
    assertTrue(sdl.contains("input PetKindInput @oneOf {"), sdl);
    assertTrue(sdl.contains("input PlaceOrderRequestInput {"), sdl);
    assertFalse(sdl.contains("type GetPetRequest"), sdl);
    assertFalse(sdl.contains("type PlaceOrderRequest"), sdl);
    assertTrue(sdl.contains("type Pet @key"), sdl);
  }

  @Test
  void watchOrderEmitsUpdatesAndCompletesWhenDelivered() throws Exception {
    Order order = placeOrder(newPet("Watched"));

    CompletableFuture<List<String>> statuses =
        graphQl
            .document(watchOrderSubscription(order.id()))
            .executeSubscription()
            .toFlux("watchOrder.status", String.class)
            .collectList()
            .toFuture();
    awaitWatchers(order.id(), 1);

    orders.advance(order.id(), OrderStatus.ORDER_STATUS_SHIPPED);
    orders.advance(order.id(), OrderStatus.ORDER_STATUS_DELIVERED);

    assertEquals(
        List.of("ORDER_STATUS_SHIPPED", "ORDER_STATUS_DELIVERED"),
        statuses.get(10, TimeUnit.SECONDS));
    awaitWatchers(order.id(), 0);
  }

  @Test
  void cancellingTheSubscriptionUnregistersTheWatcher() throws Exception {
    Order order = placeOrder(newPet("Cancelled"));

    Disposable subscription =
        graphQl
            .document(watchOrderSubscription(order.id()))
            .executeSubscription()
            .toFlux("watchOrder.status", String.class)
            .subscribe();
    awaitWatchers(order.id(), 1);

    subscription.dispose();

    awaitWatchers(order.id(), 0);
  }

  /** KTD15: the subscription is served as server-sent events on the {@code /graphql} endpoint. */
  @Test
  void subscriptionIsServedAsServerSentEventsOverHttp() throws Exception {
    Order order = placeOrder(newPet("Streamed"));
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/graphql"))
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"query\":\""
                        + watchOrderSubscription(order.id()).replace("\"", "\\\"")
                        + "\"}"))
            .build();

    CompletableFuture<SseResponse> response =
        HttpClient.newHttpClient()
            .sendAsync(request, HttpResponse.BodyHandlers.ofLines())
            .thenApply(r ->
                new SseResponse(
                    r.statusCode(),
                    r.headers().firstValue("Content-Type").orElse(""),
                    r.body().toList()));
    awaitWatchers(order.id(), 1);
    orders.advance(order.id(), OrderStatus.ORDER_STATUS_DELIVERED);

    SseResponse sse = response.get(10, TimeUnit.SECONDS);

    assertEquals(200, sse.status());
    assertTrue(sse.contentType().startsWith("text/event-stream"), sse.contentType());
    assertTrue(
        sse.lines().stream()
            .anyMatch(line -> line.startsWith("data:") && line.contains("ORDER_STATUS_DELIVERED")),
        sse.lines().toString());
  }

  private record SseResponse(int status, String contentType, List<String> lines) {}

  private static String watchOrderSubscription(UUID orderId) {
    return "subscription { watchOrder(orderId: \"" + orderId + "\") { status } }";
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
