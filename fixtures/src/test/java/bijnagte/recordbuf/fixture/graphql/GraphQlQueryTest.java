package bijnagte.recordbuf.fixture.graphql;

import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.data;
import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.EdgesFixture.CountingPetLoader;
import bijnagte.recordbuf.fixture.graphql.EdgesFixture.CountingProductLoader;
import bijnagte.recordbuf.fixture.graphqledges.rec.Product;
import bijnagte.recordbuf.graphql.DataLoaders;
import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.Set;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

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
    JsonNode data = data(result);
    assertEquals(json("{\"__typename\":\"Dog\",\"breed\":\"lab\"}"), data.at("/pets/0/kind"));
    assertEquals(json("{\"__typename\":\"Cat\",\"indoor\":true}"), data.at("/pets/1/kind"));
    assertEquals(json("{\"__typename\":\"Bird\",\"species\":\"parrot\"}"), data.at("/pets/2/kind"));
    assertTrue(data.at("/pets/5/kind").isNull(), "no case set");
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
    JsonNode data = data(result);
    assertEquals(
        json("{\"__typename\":\"PetKindSku\",\"sku\":\"SKU-1\"}"), data.at("/pets/3/kind"));
    assertEquals(
        json("{\"__typename\":\"PetKindCondition\",\"condition\":\"STATUS_SOLD\"}"),
        data.at("/pets/4/kind"));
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
    JsonNode data = data(result);
    assertEquals(
        json("{\"__typename\":\"DuoPairLeft\",\"left\":{\"label\":\"gold\"}}"),
        data.at("/duos/0/pair"));
    assertEquals(
        json("{\"__typename\":\"DuoPairRight\",\"right\":{\"label\":\"tin\"}}"),
        data.at("/duos/1/pair"));
    assertTrue(data.at("/duos/2/pair").isNull());
  }

  // --- leaves, renames, ignored fields (AE4) ---

  @Test
  void leavesAreRenderedTheWayTheJacksonSurfaceRendersThem() {
    ExecutionResult result =
        run("{ pets { id displayName status addedAt tags priceCents nickname } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode rex = data(result).at("/pets/0");
    assertEquals("00000000-0000-0000-0000-000000000001", rex.at("/id").stringValue());
    assertEquals("Rex", rex.at("/displayName").stringValue());
    assertEquals("STATUS_AVAILABLE", rex.at("/status").stringValue());
    assertEquals("1970-01-01T00:00:00Z", rex.at("/addedAt").stringValue());
    assertEquals(json("[\"a\",\"b\"]"), rex.at("/tags"));
    assertTrue(rex.at("/priceCents").isIntegralNumber());
    assertEquals(Long.MIN_VALUE, rex.at("/priceCents").longValue());
    assertEquals("rexy", rex.at("/nickname").stringValue());
    JsonNode tom = data(result).at("/pets/1");
    assertEquals(
        "STATUS_UNSPECIFIED", tom.at("/status").stringValue(), "a proto3 enum is never null");
    assertTrue(tom.at("/nickname").isNull(), "an unset optional is null");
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
    JsonNode data = data(result);
    JsonNode first = data.at("/orders/0");
    assertEquals(
        json(
            "[{\"key\":\"zeta\",\"value\":\"last-declared-first\"},"
                + "{\"key\":\"alpha\",\"value\":\"second\"}]"),
        first.at("/attributes"));
    assertEquals(
        json(
            "[{\"key\":\"tabby\",\"value\":{\"indoor\":true}},"
                + "{\"key\":\"stray\",\"value\":{\"indoor\":false}}]"),
        first.at("/cats"));
    assertEquals(
        json("[{\"key\":\"00000000-0000-0000-0000-000000000001\",\"value\":\"rex-owner\"}]"),
        first.at("/byUid"),
        "a formatted key is rendered as its string");
    assertEquals(json("[]"), data.at("/orders/1/attributes"), "an empty map is []");
  }

  // --- AE2: edges ---

  @Test
  void edgesBatchIntoOneLoaderCallAndAMissingIdIsNullPlusOneErrorNamingIt() {
    CountingPetLoader loader = new CountingPetLoader();

    ExecutionResult result = run("{ orders { petIds pets { displayName } } }", loader);

    assertEquals(1, loader.batches.size(), loader.batches.toString());
    assertEquals(
        Set.of(EdgesFixture.REX, EdgesFixture.GONE, EdgesFixture.TOM), loader.batches.get(0));
    JsonNode data = data(result);
    assertEquals(json("{\"displayName\":\"Rex\"}"), data.at("/orders/0/pets/0"));
    assertTrue(data.at("/orders/0/pets/1").isNull(), "the deleted pet stays in place as null");
    assertEquals(json("{\"displayName\":\"Tom\"}"), data.at("/orders/0/pets/2"));
    assertEquals(json("[{\"displayName\":\"Tom\"}]"), data.at("/orders/1/pets"));
    assertEquals(json("[]"), data.at("/orders/2/pets"), "no ids, no edge targets");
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
    JsonNode data = data(result);
    assertEquals(json("{\"displayName\":\"Rex\"}"), data.at("/orders/0/leadPet"));
    assertTrue(data.at("/orders/1/leadPet").isNull());
    assertTrue(data.at("/orders/2/leadPet").isNull(), "an optional id that is not set has no edge");
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    assertTrue(result.getErrors().get(0).getMessage().contains(EdgesFixture.GONE.toString()));
    assertEquals(List.of("orders", 1, "leadPet"), result.getErrors().get(0).getPath());
  }

  @Test
  void theRawIdFieldsStayInTheSchemaNextToTheEdges() {
    ExecutionResult result = run("{ orders { leadPetId customerId } }", new CountingPetLoader());

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = data(result);
    assertEquals(
        "00000000-0000-0000-0000-000000000001", data.at("/orders/0/leadPetId").stringValue());
    assertEquals("c-1", data.at("/orders/0/customerId").stringValue());
  }

  // --- empty message ---

  @Test
  void anEmptyMessageHasAPlaceholderFieldThatIsAlwaysNull() {
    ExecutionResult result = run("{ orders { marker { _ } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = data(result);
    assertTrue(data.at("/orders/0/marker").has("_"));
    assertTrue(data.at("/orders/0/marker/_").isNull());
    assertTrue(data.at("/orders/1/marker").isNull(), "an unset message field is null");
  }

  // --- a ref keyed by another field, and unset ids ---

  @Test
  void aRefToAnotherKeyReadsTheLoaderNamedForThatKey() {
    CountingProductLoader bySku = new CountingProductLoader(true);
    DataLoaderRegistry registry =
        DataLoaders.register(new DataLoaderRegistry(), Product.class, "sku", bySku);

    ExecutionResult result =
        GraphQlSchemas.execute(SCHEMA, registry, "{ orders { productBySku { title } } }");

    assertEquals(1, bySku.batches.size(), bySku.batches.toString());
    assertEquals(Set.of("SKU-1", "SKU-404"), bySku.batches.get(0));
    JsonNode data = data(result);
    assertEquals(json("{\"title\":\"Bone\"}"), data.at("/orders/0/productBySku"));
    assertTrue(data.at("/orders/1/productBySku").isNull());
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    assertTrue(result.getErrors().get(0).getMessage().contains("SKU-404"));
    assertEquals(List.of("orders", 1, "productBySku"), result.getErrors().get(0).getPath());
  }

  @Test
  void aKeyedRefDoesNotReadTheTargetsDefaultLoaderAndNamesTheLoaderItNeeds() {
    CountingProductLoader byId = new CountingProductLoader(false);
    DataLoaderRegistry registry =
        DataLoaders.register(new DataLoaderRegistry(), Product.class, byId);

    ExecutionResult result =
        GraphQlSchemas.execute(SCHEMA, registry, "{ orders { productBySku { title } } }");

    assertTrue(byId.batches.isEmpty(), "the default loader must not serve a keyed edge");
    assertFalse(result.getErrors().isEmpty());
    assertTrue(
        result.getErrors().get(0).getMessage().contains(Product.class.getName() + "#sku"),
        result.getErrors().get(0).getMessage());
  }

  @Test
  void aRefWithoutAKeyOverrideReadsTheTargetsDefaultLoader() {
    CountingProductLoader byId = new CountingProductLoader(false);
    DataLoaderRegistry registry =
        DataLoaders.register(new DataLoaderRegistry(), Product.class, byId);

    ExecutionResult result =
        GraphQlSchemas.execute(SCHEMA, registry, "{ orders { product { title } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(1, byId.batches.size(), byId.batches.toString());
    assertEquals(Set.of("p-1"), byId.batches.get(0), "only the set id is looked up");
    assertEquals(json("{\"title\":\"Bone\"}"), data(result).at("/orders/0/product"));
  }

  @Test
  void anIdAtItsProtoDefaultIsNullWithoutAnErrorOrALoaderCall() {
    CountingProductLoader bySku = new CountingProductLoader(true);
    CountingProductLoader byId = new CountingProductLoader(false);
    DataLoaderRegistry registry = new DataLoaderRegistry();
    DataLoaders.register(registry, Product.class, "sku", bySku);
    DataLoaders.register(registry, Product.class, byId);

    ExecutionResult result =
        GraphQlSchemas.execute(
            SCHEMA,
            registry,
            "{ orders { productBySku { title } product { title } customer { id } } }");

    JsonNode data = data(result);
    assertTrue(data.at("/orders/2/productBySku").isNull());
    assertTrue(data.at("/orders/2/product").isNull());
    assertTrue(data.at("/orders/3/customer").isNull(), "an unset stub id has no edge either");
    assertFalse(bySku.batches.get(0).contains(""), bySku.batches.toString());
    assertFalse(byId.batches.get(0).contains(""), byId.batches.toString());
    assertEquals(1, result.getErrors().size(), "only the missing SKU-404 is an error");
  }

  // --- json_oneof ---

  @Test
  void aOneofRenamedWithJsonOneofIsTheGraphQlUnionFieldNameToo() {
    ExecutionResult result =
        run("{ selections { pick { __typename ... on Fish { tank } ... on Frog { wet } } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = data(result);
    assertEquals(
        json("{\"__typename\":\"Fish\",\"tank\":\"reef\"}"), data.at("/selections/0/pick"));
    assertEquals(json("{\"__typename\":\"Frog\",\"wet\":true}"), data.at("/selections/1/pick"));
    assertTrue(data.at("/selections/2/pick").isNull());
    assertTrue(
        run("{ selections { choice { __typename } } }").getErrors().size() > 0,
        "the oneof's own name is not a field once json_oneof renames it");
  }
}
