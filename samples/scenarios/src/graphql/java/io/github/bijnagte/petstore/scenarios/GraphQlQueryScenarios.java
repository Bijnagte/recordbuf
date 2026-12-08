package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

/**
 * GraphQL queries over the generated schema: fragments on the {@code kind} union, the {@code Long}
 * and {@code DateTime} scalars, the {@code Order.pets} edge and the not-found error.
 */
public abstract class GraphQlQueryScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  private GraphQlClient graphQl() {
    return new GraphQlClient(target());
  }

  @Test
  void petsQueryReturnsTheGeneratedTypesWithFragmentsLongAndDateTime() {
    JsonNode pets =
        graphQl()
            .execute(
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
            .assertNoErrors()
            .data()
            .path("pets");

    JsonNode rex = named(pets, "Rex");
    assertEquals(25_000L, rex.path("priceCents").asLong());
    assertTrue(rex.path("priceCents").isIntegralNumber(), rex.toString());
    assertNotNull(Instant.parse(rex.path("addedAt").asString()));
    assertEquals("Dog", rex.path("kind").path("__typename").asString());
    assertEquals("Labrador", rex.path("kind").path("breed").asString());
    assertFalse(named(pets, "Tom").isMissingNode());
    assertFalse(named(pets, "Tweety").isMissingNode());
  }

  private static JsonNode named(JsonNode pets, String name) {
    for (JsonNode pet : pets) {
      if (name.equals(pet.path("name").asString())) {
        return pet;
      }
    }
    return MissingNode.getInstance();
  }

  /** Covers AE2: a deleted pet is null in place, with one error naming its id. */
  @Test
  void orderEdgeReturnsNullAndAnErrorForADeletedPet() {
    GraphQlClient graphQl = graphQl();
    String kept = GraphQlData.createPet(graphQl, "Kept");
    String gone = GraphQlData.createPet(graphQl, "Gone");
    String order = GraphQlData.placeOrder(graphQl, kept, gone);
    graphQl
        .execute("mutation($id: ID!) { deletePet(id: $id) }", Map.of("id", gone))
        .assertNoErrors();

    GraphQlClient.Response response =
        graphQl.execute(
            "query($id: ID!) { order(id: $id) { pets { name } } }", Map.of("id", order));

    assertEquals(1, response.errors().size(), response.body().toString());
    assertTrue(response.message(0).contains(gone), response.message(0));
    assertEquals("Kept", response.data().at("/order/pets/0/name").asString());
    assertTrue(response.data().at("/order/pets/1").isNull(), response.body().toString());
  }

  @Test
  void aMissingPetIsANotFoundError() {
    GraphQlClient.Response response =
        graphQl()
            .execute(
                "query($id: ID!) { pet(id: $id) { name } }",
                Map.of("id", UUID.randomUUID().toString()));

    assertEquals(1, response.errors().size(), response.body().toString());
    assertEquals("NOT_FOUND", response.classification(0));
    assertTrue(response.data().path("pet").isNull(), response.body().toString());
  }
}
