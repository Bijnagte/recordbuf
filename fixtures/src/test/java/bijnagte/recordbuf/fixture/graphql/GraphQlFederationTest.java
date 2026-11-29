package bijnagte.recordbuf.fixture.graphql;

import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.data;
import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.EdgesFixture.CountingPetLoader;
import bijnagte.recordbuf.fixture.graphqledges.rec.Order;
import bijnagte.recordbuf.graphql.DataLoaders;
import graphql.ExecutionResult;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * R20 (GraphQL bridge, U5): federation over the generated wiring of {@code graphql_edges.proto}.
 * Covers AE5 (entity lookups through the loader edges use, in one batch, unknown id as null plus an
 * error) and AE6 (a stub edge with no loader, a non-resolvable key in the subgraph SDL).
 */
class GraphQlFederationTest {

  private static final GraphQLSchema SCHEMA = EdgesFixture.federatedSchema();

  private static String petRepresentations(UUID... ids) {
    StringBuilder representations = new StringBuilder();
    for (UUID id : ids) {
      representations.append("{__typename: \"Pet\", id: \"").append(id).append("\"} ");
    }
    return "{ _entities(representations: ["
        + representations
        + "]) { ... on Pet { id displayName } } }";
  }

  // --- AE5 ---

  @Test
  void entityLookupsGoThroughTheSameLoaderEdgesUseAndBatchIntoOneCall() {
    CountingPetLoader loader = new CountingPetLoader();
    DataLoaderRegistry loaders = EdgesFixture.loadersWith(loader);

    ExecutionResult entities =
        GraphQlSchemas.execute(
            SCHEMA, loaders, petRepresentations(EdgesFixture.TOM, EdgesFixture.POLLY));

    assertTrue(entities.getErrors().isEmpty(), entities.getErrors().toString());
    JsonNode entityData = data(entities);
    assertEquals(
        json("{\"id\":\"%s\",\"displayName\":\"Tom\"}".formatted(EdgesFixture.TOM)),
        entityData.at("/_entities/0"));
    assertEquals(
        json("{\"id\":\"%s\",\"displayName\":\"Polly\"}".formatted(EdgesFixture.POLLY)),
        entityData.at("/_entities/1"));
    assertEquals(List.of(Set.of(EdgesFixture.TOM, EdgesFixture.POLLY)), loader.batches);

    // The Order.pets edge reads the very same loader registration.
    ExecutionResult edges =
        GraphQlSchemas.execute(SCHEMA, loaders, "{ orders { pets { displayName } } }");

    assertEquals(2, loader.batches.size(), "the edge query called the same loader");
    // Tom is not asked for again: the entity lookup already loaded him through the same loader.
    assertEquals(Set.of(EdgesFixture.REX, EdgesFixture.GONE), loader.batches.get(1));
    assertEquals(json("{\"displayName\":\"Rex\"}"), data(edges).at("/orders/0/pets/0"));
  }

  @Test
  void anEntityWhoseIdHasNoRecordIsNullWithAnErrorNamingTheId() {
    CountingPetLoader loader = new CountingPetLoader();

    ExecutionResult result =
        GraphQlSchemas.execute(
            SCHEMA,
            EdgesFixture.loadersWith(loader),
            petRepresentations(EdgesFixture.REX, EdgesFixture.GONE));

    JsonNode data = data(result);
    assertTrue(data.at("/_entities/0").isObject());
    assertTrue(data.at("/_entities/1").isNull());
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    assertTrue(result.getErrors().get(0).getMessage().contains(EdgesFixture.GONE.toString()));
    assertEquals(List.of("_entities", 1), result.getErrors().get(0).getPath());
    assertEquals(1, loader.batches.size());
  }

  @Test
  void anEntityResolvesToARecordWhoseOwnEdgesStillWork() {
    CountingPetLoader petLoader = new CountingPetLoader();
    DataLoaderRegistry loaders = EdgesFixture.loadersWith(petLoader);
    Order first = EdgesFixture.orders().get(0);
    DataLoaders.<UUID, Order>register(
        loaders,
        Order.class,
        ids ->
            CompletableFuture.completedFuture(
                ids.contains(first.id()) ? Map.of(first.id(), first) : Map.of()));

    ExecutionResult result =
        GraphQlSchemas.execute(
            SCHEMA,
            loaders,
            "{ _entities(representations: [{__typename: \"Order\", id: \"%s\"}]) { ... on Order { id leadPet { displayName } } } }"
                .formatted(first.id()));

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = data(result);
    assertEquals(first.id().toString(), data.at("/_entities/0/id").stringValue());
    assertEquals(json("{\"displayName\":\"Rex\"}"), data.at("/_entities/0/leadPet"));
  }

  // --- AE6 ---

  @Test
  void aStubEdgeIsBuiltFromTheIdWithNoLoaderRegistered() {
    ExecutionResult result =
        GraphQlSchemas.execute(SCHEMA, new DataLoaderRegistry(), "{ orders { customer { id } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = data(result);
    assertEquals(json("{\"id\":\"c-1\"}"), data.at("/orders/0/customer"));
    assertEquals(json("{\"id\":\"c-2\"}"), data.at("/orders/1/customer"));
    assertEquals(json("{\"id\":\"c-3\"}"), data.at("/orders/2/customer"));
  }

  @Test
  void aStubEntityRepresentationIsBuiltFromTheKeyWithNoLoaderRegistered() {
    ExecutionResult result =
        GraphQlSchemas.execute(
            SCHEMA,
            new DataLoaderRegistry(),
            "{ _entities(representations: [{__typename: \"Customer\", id: \"c-9\"}]) { ... on Customer { id } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(json("{\"id\":\"c-9\"}"), data(result).at("/_entities/0"));
  }

  @Test
  void theSubgraphSdlMarksTheStubNonResolvableAndTheEntitiesResolvable() {
    ExecutionResult result =
        GraphQlSchemas.execute(SCHEMA, new DataLoaderRegistry(), "{ _service { sdl } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    String sdl = data(result).at("/_service/sdl").stringValue();
    // Apollo prints directive arguments as `fields : "id"` and adds the default `resolvable`.
    assertTrue(sdl.contains("type Customer @key(fields : \"id\", resolvable : false)"), sdl);
    assertTrue(sdl.contains("type Pet @key(fields : \"id\", resolvable : true)"), sdl);
    assertTrue(sdl.contains("type Order @key(fields : \"id\", resolvable : true)"), sdl);
  }
}
