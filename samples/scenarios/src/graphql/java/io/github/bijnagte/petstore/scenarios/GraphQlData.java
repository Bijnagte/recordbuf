package io.github.bijnagte.petstore.scenarios;

import java.util.List;
import java.util.Map;

/** Creates pets and orders through the GraphQL mutations, so each scenario owns its data. */
final class GraphQlData {

  private GraphQlData() {}

  static final String CREATE_PET =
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

  static Map<String, Object> dogInput(String name) {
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

  /** Creates a parrot and returns its id. */
  static String createPet(GraphQlClient graphQl, String name) {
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

  /** Places an order for the pets and returns its id. */
  static String placeOrder(GraphQlClient graphQl, String... petIds) {
    return graphQl
        .execute(
            "mutation($input: PlaceOrderRequestInput!) { placeOrder(input: $input) { id } }",
            Map.of("input", Map.of("petIds", List.of(petIds))))
        .assertNoErrors()
        .data()
        .at("/placeOrder/id")
        .asString();
  }

  /** Creates a pet and an order for it, and returns the order id. */
  static String newOrder(GraphQlClient graphQl, String petName) {
    return placeOrder(graphQl, createPet(graphQl, petName));
  }

  /** Moves an order to a status through {@code advanceOrder}. */
  static GraphQlClient.Response advanceOrder(GraphQlClient graphQl, String orderId, String status) {
    return graphQl.execute(
        """
        mutation($input: AdvanceOrderRequestInput!) {
          advanceOrder(input: $input) { id status }
        }
        """,
        Map.of("input", Map.of("orderId", orderId, "status", status)));
  }

  static int petCount(GraphQlClient graphQl) {
    return graphQl.execute("{ pets { id } }").assertNoErrors().data().path("pets").size();
  }
}
