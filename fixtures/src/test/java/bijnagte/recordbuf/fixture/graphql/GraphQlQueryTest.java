package bijnagte.recordbuf.fixture.graphql;

import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.at;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.EdgesFixture.CountingPetLoader;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;

/**
 * R20 (GraphQL bridge, U5): queries over built records, through plain graphql-java and the
 * generated wiring of {@code graphql_edges.proto}. Covers AE1 (unions and wrapper cases), maps,
 * leaves, AE2 (batched edges with a missing id) and the empty-message placeholder.
 */
class GraphQlQueryTest {

  private static final GraphQLSchema SCHEMA = EdgesFixture.plainSchema();

  private static ExecutionResult run(String query) {
    return GraphQlSchemas.execute(SCHEMA, new DataLoaderRegistry(), query);
  }

  private static ExecutionResult run(String query, CountingPetLoader petLoader) {
    return GraphQlSchemas.execute(SCHEMA, EdgesFixture.loadersWith(petLoader), query);
  }

  // --- AE1: unions ---

  @Test
  void aUnionOfMessagesReturnsTheFieldsOfTheCaseThatIsSet() {
    ExecutionResult result =
        run(
            """
            { pets { displayName kind {
                __typename
                ... on Dog { breed }
                ... on Cat { indoor }
                ... on Bird { species }
            } } }
            """);

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    Object data = result.getData();
    assertEquals(Map.of("__typename", "Dog", "breed", "lab"), at(data, "pets", 0, "kind"));
    assertEquals(Map.of("__typename", "Cat", "indoor", true), at(data, "pets", 1, "kind"));
    assertEquals(Map.of("__typename", "Bird", "species", "parrot"), at(data, "pets", 2, "kind"));
    assertNull(at(data, "pets", 5, "kind"), "no case set");
  }

  @Test
  void aScalarAndAnEnumCaseAreServedAsWrapperObjectsWithASingleValueField() {
    ExecutionResult result =
        run(
            """
            { pets { kind {
                __typename
                ... on PetKindSku { sku: value }
                ... on PetKindCondition { condition: value }
            } } }
            """);

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        Map.of("__typename", "PetKindSku", "sku", "SKU-1"),
        at(result.getData(), "pets", 3, "kind"));
    assertEquals(
        Map.of("__typename", "PetKindCondition", "condition", "STATUS_SOLD"),
        at(result.getData(), "pets", 4, "kind"));
  }

  @Test
  void aMessageUsedByTwoCasesOfOneOneofWrapsBothCases() {
    ExecutionResult result =
        run(
            """
            { duos { pair {
                __typename
                ... on DuoPairLeft { left: value { label } }
                ... on DuoPairRight { right: value { label } }
            } } }
            """);

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        Map.of("__typename", "DuoPairLeft", "left", Map.of("label", "gold")),
        at(result.getData(), "duos", 0, "pair"));
    assertEquals(
        Map.of("__typename", "DuoPairRight", "right", Map.of("label", "tin")),
        at(result.getData(), "duos", 1, "pair"));
    assertNull(at(result.getData(), "duos", 2, "pair"));
  }

  // --- leaves, renames, ignored fields (AE4) ---

  @Test
  void leavesAreRenderedTheWayTheJacksonSurfaceRendersThem() {
    ExecutionResult result =
        run("{ pets { id displayName status addedAt tags priceCents nickname } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    Object rex = at(result.getData(), "pets", 0);
    assertEquals("00000000-0000-0000-0000-000000000001", at(rex, "id"));
    assertEquals("Rex", at(rex, "displayName"));
    assertEquals("STATUS_AVAILABLE", at(rex, "status"));
    assertEquals("1970-01-01T00:00:00Z", at(rex, "addedAt"));
    assertEquals(List.of("a", "b"), at(rex, "tags"));
    assertEquals(Long.MIN_VALUE, ((Number) at(rex, "priceCents")).longValue());
    assertEquals("rexy", at(rex, "nickname"));
    Object tom = at(result.getData(), "pets", 1);
    assertEquals("STATUS_UNSPECIFIED", at(tom, "status"), "a proto3 enum is never null");
    assertNull(at(tom, "nickname"), "an unset optional is null");
  }

  @Test
  void aRenamedFieldIsServedUnderItsJsonNameAndAnIgnoredFieldIsNotInTheSchema() {
    assertTrue(run("{ pets { displayName } }").getErrors().isEmpty());
    assertFalse(run("{ pets { name } }").getErrors().isEmpty(), "the proto name is replaced");
    assertFalse(run("{ pets { internalNote } }").getErrors().isEmpty(), "json_ignored");
    assertFalse(run("{ pets { internal_note } }").getErrors().isEmpty(), "json_ignored");
  }

  // --- maps ---

  @Test
  void aMapIsAListOfEntryObjectsInInsertionOrder() {
    ExecutionResult result =
        run(
            "{ orders { attributes { key value } cats { key value { indoor } } byUid { key value } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    Object first = at(result.getData(), "orders", 0);
    assertEquals(
        List.of(
            Map.of("key", "zeta", "value", "last-declared-first"),
            Map.of("key", "alpha", "value", "second")),
        at(first, "attributes"));
    assertEquals(
        List.of(
            Map.of("key", "tabby", "value", Map.of("indoor", true)),
            Map.of("key", "stray", "value", Map.of("indoor", false))),
        at(first, "cats"));
    assertEquals(
        List.of(Map.of("key", "00000000-0000-0000-0000-000000000001", "value", "rex-owner")),
        at(first, "byUid"),
        "a formatted key is rendered as its string");
    assertEquals(List.of(), at(result.getData(), "orders", 1, "attributes"), "an empty map is []");
  }

  // --- AE2: edges ---

  @Test
  void edgesBatchIntoOneLoaderCallAndAMissingIdIsNullPlusOneErrorNamingIt() {
    CountingPetLoader loader = new CountingPetLoader();

    ExecutionResult result = run("{ orders { petIds pets { displayName } } }", loader);

    assertEquals(1, loader.batches.size(), loader.batches.toString());
    assertEquals(
        Set.of(EdgesFixture.REX, EdgesFixture.GONE, EdgesFixture.TOM), loader.batches.get(0));
    Object data = result.getData();
    assertEquals(Map.of("displayName", "Rex"), at(data, "orders", 0, "pets", 0));
    assertNull(at(data, "orders", 0, "pets", 1), "the deleted pet stays in place as null");
    assertEquals(Map.of("displayName", "Tom"), at(data, "orders", 0, "pets", 2));
    assertEquals(List.of(Map.of("displayName", "Tom")), at(data, "orders", 1, "pets"));
    assertEquals(List.of(), at(data, "orders", 2, "pets"), "no ids, no edge targets");
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    GraphQLError error = result.getErrors().get(0);
    assertTrue(error.getMessage().contains(EdgesFixture.GONE.toString()), error.getMessage());
    assertEquals(List.of("orders", 0, "pets", 1), error.getPath());
  }

  @Test
  void aToOneEdgeWithAMissingIdIsNullPlusAnErrorAndAnAbsentIdIsNullWithoutOne() {
    CountingPetLoader loader = new CountingPetLoader();

    ExecutionResult result = run("{ orders { leadPet { displayName } } }", loader);

    assertEquals(1, loader.batches.size(), loader.batches.toString());
    assertEquals(Set.of(EdgesFixture.REX, EdgesFixture.GONE), loader.batches.get(0));
    Object data = result.getData();
    assertEquals(Map.of("displayName", "Rex"), at(data, "orders", 0, "leadPet"));
    assertNull(at(data, "orders", 1, "leadPet"));
    assertNull(at(data, "orders", 2, "leadPet"), "an optional id that is not set has no edge");
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    assertTrue(result.getErrors().get(0).getMessage().contains(EdgesFixture.GONE.toString()));
    assertEquals(List.of("orders", 1, "leadPet"), result.getErrors().get(0).getPath());
  }

  @Test
  void theRawIdFieldsStayInTheSchemaNextToTheEdges() {
    ExecutionResult result = run("{ orders { leadPetId customerId } }", new CountingPetLoader());

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        "00000000-0000-0000-0000-000000000001", at(result.getData(), "orders", 0, "leadPetId"));
    assertEquals("c-1", at(result.getData(), "orders", 0, "customerId"));
  }

  // --- empty message ---

  @Test
  void anEmptyMessageHasAPlaceholderFieldThatIsAlwaysNull() {
    ExecutionResult result = run("{ orders { marker { _ } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertTrue(((Map<?, ?>) at(result.getData(), "orders", 0, "marker")).containsKey("_"));
    assertNull(at(result.getData(), "orders", 0, "marker", "_"));
    assertNull(at(result.getData(), "orders", 1, "marker"), "an unset message field is null");
  }
}
