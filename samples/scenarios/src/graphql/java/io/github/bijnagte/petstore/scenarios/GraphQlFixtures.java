package io.github.bijnagte.petstore.scenarios;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Creates the data through the GraphQL mutations. A pet store that serves them uses this, which
 * also keeps the mutations exercised by every scenario that needs data.
 */
public final class GraphQlFixtures implements PetStoreFixtures {

  private final GraphQlClient graphQl;

  /**
   * Creates the fixtures.
   *
   * @param httpBase the base URI of the HTTP server
   */
  public GraphQlFixtures(URI httpBase) {
    this.graphQl = new GraphQlClient(httpBase);
  }

  @Override
  public String createPet(String name) {
    Map<String, Object> input =
        Map.of("name", name, "kind", Map.of("bird", Map.of("species", "Parrot", "canTalk", true)));
    return graphQl
        .execute(
            "mutation($input: PetInput!) { createPet(input: $input) { id } }",
            Map.of("input", input))
        .assertNoErrors()
        .data()
        .at("/createPet/id")
        .asString();
  }

  @Override
  public void deletePet(String petId) {
    graphQl
        .execute("mutation($id: ID!) { deletePet(id: $id) }", Map.of("id", petId))
        .assertNoErrors();
  }

  @Override
  public String placeOrder(String... petIds) {
    return graphQl
        .execute(
            "mutation($input: PlaceOrderRequestInput!) { placeOrder(input: $input) { id } }",
            Map.of("input", Map.of("petIds", List.of(petIds))))
        .assertNoErrors()
        .data()
        .at("/placeOrder/id")
        .asString();
  }

  @Override
  public void advanceOrder(String orderId, String status) {
    GraphQlData.advanceOrder(graphQl, orderId, status).assertNoErrors();
  }
}
