package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import graphql.language.Document;
import graphql.language.ObjectTypeDefinition;
import graphql.language.StringValue;
import graphql.parser.Parser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Apollo Federation: {@code _entities} lookups for {@code Pet} and {@code Order}, and a subgraph
 * SDL that carries both keys. A framework that does not serve the federation fields can leave this
 * class out.
 */
public abstract class GraphQlFederationScenarios {

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  /** Covers AE5: entity lookups for Pet and Order, and a subgraph SDL that carries both keys. */
  @Test
  void entityLookupsAndSubgraphSchemaAreServed() {
    GraphQlClient graphQl = new GraphQlClient(target());
    String pet = target().fixtures().createPet("Federated");
    String order = target().fixtures().placeOrder(pet);

    GraphQlClient.Response entities =
        graphQl
            .execute(
                """
                query($representations: [_Any!]!) {
                  _entities(representations: $representations) {
                    __typename
                    ... on Pet { name }
                    ... on Order { pets { name } }
                  }
                }
                """,
                Map.of(
                    "representations",
                    List.of(
                        Map.of("__typename", "Pet", "id", pet),
                        Map.of("__typename", "Order", "id", order))))
            .assertNoErrors();
    assertEquals("Federated", entities.data().at("/_entities/0/name").asString());
    assertEquals("Order", entities.data().at("/_entities/1/__typename").asString());
    assertEquals("Federated", entities.data().at("/_entities/1/pets/0/name").asString());

    String sdl =
        graphQl
            .execute("{ _service { sdl } }")
            .assertNoErrors()
            .data()
            .at("/_service/sdl")
            .asString();
    Document schema = Parser.parse(sdl);
    assertKeyedById(schema, "Pet");
    assertKeyedById(schema, "Order");
  }

  /** Reads the SDL as a document, so printer spacing and directive order do not matter. */
  private static void assertKeyedById(Document schema, String typeName) {
    ObjectTypeDefinition type =
        schema.getDefinitionsOfType(ObjectTypeDefinition.class).stream()
            .filter(definition -> definition.getName().equals(typeName))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no type " + typeName + " in " + schema));
    List<String> keys =
        type.getDirectives("key").stream()
            .map(key -> key.getArgument("fields").getValue())
            .map(value -> ((StringValue) value).getValue())
            .toList();
    assertEquals(List.of("id"), keys, typeName);
  }
}
