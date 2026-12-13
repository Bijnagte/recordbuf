package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * GraphQL mutations that read the generated input types into the records: {@code createPet} (a
 * {@code PetDataInput}), {@code updatePet} (the flat {@code UpdatePetRequestInput}), {@code
 * deletePet}, {@code placeOrder} (its pet ids a list of {@code PetIdInput}) and {@code
 * advanceOrder}, the {@code not_empty} violation, a malformed id and the {@code @oneOf} {@code
 * kind} input. A framework that does not bind these inputs can leave this class out. Each scenario
 * sends its subject mutation itself; the data it needs first comes from {@link PetStoreFixtures}.
 */
public abstract class GraphQlMutationScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  private GraphQlClient graphQl() {
    return new GraphQlClient(target());
  }

  /** What a later query sees is what the mutation stored. */
  @Test
  void createPetReadsTheInputIntoTheRecordTheServiceStores() {
    GraphQlClient graphQl = graphQl();

    JsonNode created =
        graphQl
            .execute(GraphQlData.CREATE_PET, Map.of("input", GraphQlData.dogInput("Buddy")))
            .assertNoErrors()
            .data()
            .path("createPet");

    assertEquals("Buddy", created.path("name").asString());
    assertEquals("PET_STATUS_AVAILABLE", created.path("status").asString());
    assertEquals(12_000L, created.path("priceCents").asLong());
    assertEquals("friendly", created.path("tags").path(0).asString());
    assertEquals("small", created.path("tags").path(1).asString());
    assertEquals("Dog", created.path("kind").path("__typename").asString());
    assertEquals("Beagle", created.path("kind").path("breed").asString());
    assertTrue(created.path("kind").path("goodBoy").asBoolean());
    JsonNode stored =
        graphQl
            .execute(
                """
                query($id: ID!) {
                  pet(id: $id) {
                    id name status priceCents tags addedAt
                    kind { __typename ... on Dog { breed goodBoy } }
                  }
                }
                """,
                Map.of("id", created.path("id").asString()))
            .assertNoErrors()
            .data()
            .path("pet");
    assertEquals(created, stored);
  }

  @Test
  void updatePetChangesASeededPetAndALaterQuerySeesIt() {
    GraphQlClient graphQl = graphQl();
    String id = target().fixtures().createPet("Before");
    Map<String, Object> input = new HashMap<>(GraphQlData.dogInput("After"));
    input.put("id", id);

    GraphQlClient.Response updated =
        graphQl
            .execute(
                """
                mutation($input: UpdatePetRequestInput!) {
                  updatePet(input: $input) { id name addedAt updatedAt kind { __typename } }
                }
                """,
                Map.of("input", input))
            .assertNoErrors();
    assertEquals("After", updated.data().at("/updatePet/name").asString());
    assertEquals("Dog", updated.data().at("/updatePet/kind/__typename").asString());
    assertEquals(id, updated.data().at("/updatePet/id").asString());
    assertTrue(updated.data().at("/updatePet/updatedAt").isString(), updated.body().toString());

    GraphQlClient.Response later =
        graphQl
            .execute(
                "query($id: ID!) { pet(id: $id) { name priceCents kind { __typename } } }",
                Map.of("id", id))
            .assertNoErrors();
    assertEquals("After", later.data().at("/pet/name").asString());
    assertEquals(12_000L, later.data().at("/pet/priceCents").asLong());
    assertEquals("Dog", later.data().at("/pet/kind/__typename").asString());
  }

  @Test
  void deletePetRemovesThePet() {
    GraphQlClient graphQl = graphQl();
    String id = target().fixtures().createPet("Doomed");

    GraphQlClient.Response deleted =
        graphQl
            .execute("mutation($id: ID!) { deletePet(id: $id) }", Map.of("id", id))
            .assertNoErrors();

    assertTrue(deleted.data().path("deletePet").asBoolean());
    JsonNode pets = graphQl.execute("{ pets { id } }").assertNoErrors().data().path("pets");
    for (JsonNode pet : pets) {
      assertTrue(!id.equals(pet.path("id").asString()), "pet is still listed: " + id);
    }
  }

  @Test
  void placeOrderTakesPetIdsAndAttributesAndResolvesThePetsEdge() {
    GraphQlClient graphQl = graphQl();
    String first = target().fixtures().createPet("First");
    String second = target().fixtures().createPet("Second");

    GraphQlClient.Response placed =
        graphQl
            .execute(
                """
                mutation($input: PlaceOrderRequestInput!) {
                  placeOrder(input: $input) {
                    id
                    status
                    attributes { key value }
                    pets { name }
                  }
                }
                """,
                Map.of(
                    "input",
                    Map.of(
                        "petIds",
                        GraphQlData.petIdInputs(first, second),
                        "attributes",
                        List.of(Map.of("key", "gift", "value", "yes")))))
            .assertNoErrors();

    JsonNode order = placed.data().path("placeOrder");
    assertEquals("ORDER_STATUS_PLACED", order.path("status").asString());
    assertEquals("gift", order.at("/attributes/0/key").asString());
    assertEquals("yes", order.at("/attributes/0/value").asString());
    assertEquals("First", order.at("/pets/0/name").asString());
    assertEquals("Second", order.at("/pets/1/name").asString());
    JsonNode stored =
        graphQl
            .execute(
                "query($id: ID!) { order(id: $id) { attributes { key value } } }",
                Map.of("id", order.path("id").asString()))
            .assertNoErrors()
            .data()
            .path("order");
    assertEquals(1, stored.path("attributes").size());
    assertEquals("gift", stored.at("/attributes/0/key").asString());
    assertEquals("yes", stored.at("/attributes/0/value").asString());
  }

  @Test
  void advanceOrderMutationReturnsTheNewStatus() {
    GraphQlClient graphQl = graphQl();
    String order = target().fixtures().newOrder("Shipped");

    GraphQlClient.Response advanced =
        GraphQlData.advanceOrder(graphQl, order, "ORDER_STATUS_PACKED").assertNoErrors();

    assertEquals("ORDER_STATUS_PACKED", advanced.data().at("/advanceOrder/status").asString());
    assertEquals(
        "ORDER_STATUS_PACKED",
        graphQl
            .execute("query($id: ID!) { order(id: $id) { status } }", Map.of("id", order))
            .assertNoErrors()
            .data()
            .at("/order/status")
            .asString());
  }

  /** The read enforces only not_null, so the app's Validator reports {@code not_empty}. */
  @Test
  void placeOrderWithNoPetIdsFailsTheNotEmptyConstraint() {
    GraphQlClient.Response response =
        graphQl()
            .execute(
                """
                mutation($input: PlaceOrderRequestInput!) {
                  placeOrder(input: $input) { id }
                }
                """,
                Map.of("input", Map.of("petIds", List.of())));

    assertEquals(1, response.errors().size(), response.body().toString());
    assertEquals("BAD_REQUEST", response.classification(0));
    assertTrue(response.message(0).contains("petIds"), response.message(0));
  }

  /** The id is flat in {@code UpdatePetRequestInput}, so its input path is {@code input.id}. */
  @Test
  void updatePetWithAMalformedIdNamesTheInputPath() {
    Map<String, Object> input = new HashMap<>(GraphQlData.dogInput("Broken"));
    input.put("id", "not-a-uuid");

    GraphQlClient.Response response =
        graphQl()
            .execute(
                """
                mutation($input: UpdatePetRequestInput!) {
                  updatePet(input: $input) { id }
                }
                """,
                Map.of("input", input));

    assertEquals(1, response.errors().size(), response.body().toString());
    assertEquals("BAD_REQUEST", response.classification(0));
    assertTrue(response.message(0).contains("input.id"), response.message(0));
    JsonNode paths = response.errors().path(0).path("extensions").path("inputPaths");
    assertEquals(1, paths.size(), paths.toString());
    assertEquals("input.id", paths.path(0).asString());
  }

  @Test
  void createPetWithTwoKindsSetIsRejectedByOneOf() {
    GraphQlClient graphQl = graphQl();
    int petsBefore = GraphQlData.petCount(graphQl);
    Map<String, Object> input =
        Map.of(
            "name",
            "Both",
            "kind",
            Map.of(
                "dog", Map.of("breed", "Beagle"),
                "cat", Map.of("breed", "Siamese")));

    GraphQlClient.Response response =
        graphQl.execute(GraphQlData.CREATE_PET, Map.of("input", input));

    assertEquals(1, response.errors().size(), response.body().toString());
    // graphql-java rejects the variable before any fetcher runs, so it is a validation error, not
    // one of the app's classifications. The wording is graphql-java's; pin only what it means.
    assertEquals("ValidationError", response.classification(0));
    assertTrue(
        response.message(0).toLowerCase(Locale.ROOT).contains("exactly one"), response.message(0));
    assertEquals(petsBefore, GraphQlData.petCount(graphQl));
  }
}
