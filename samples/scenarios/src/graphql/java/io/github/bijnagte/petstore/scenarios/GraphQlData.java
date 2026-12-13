package io.github.bijnagte.petstore.scenarios;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** The mutation documents and inputs the GraphQL scenarios share. */
final class GraphQlData {

  private GraphQlData() {}

  static final String CREATE_PET =
      """
      mutation($input: PetDataInput!) {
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

  /** Moves an order to a status through the {@code advanceOrder} mutation. */
  static GraphQlClient.Response advanceOrder(GraphQlClient graphQl, String orderId, String status) {
    return graphQl.execute(
        """
        mutation($input: AdvanceOrderRequestInput!) {
          advanceOrder(input: $input) { id status }
        }
        """,
        Map.of("input", Map.of("id", orderId, "status", status)));
  }

  /**
   * Pet ids as a {@code [PetIdInput!]}: each id is a {@code PetId}, so in a list it stays an object
   * (a singular id view is flat, as in {@code AdvanceOrderRequestInput.id}).
   */
  static List<Map<String, Object>> petIdInputs(String... petIds) {
    return Arrays.stream(petIds).map(id -> Map.<String, Object>of("id", id)).toList();
  }

  static int petCount(GraphQlClient graphQl) {
    return graphQl.execute("{ pets { id } }").assertNoErrors().data().path("pets").size();
  }
}
