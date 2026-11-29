package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import graphql.ExecutionResult;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;
import org.junit.jupiter.api.Test;

class FederationTest {

  record Pet(UUID id, String name) {}

  record Customer(String id) {}

  private static final String SDL =
      """
      type Query { pet(id: String!): Pet }
      type Pet @key(fields: "id") { id: String name: String }
      type Customer @key(fields: "id", resolvable: false) { id: String }
      """;

  private static final UUID KNOWN_A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
  private static final UUID KNOWN_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
  private static final UUID UNKNOWN = UUID.fromString("00000000-0000-0000-0000-0000000000ff");

  private static final class PetLoader implements MappedBatchLoader<UUID, Pet> {
    final List<Set<UUID>> batches = new ArrayList<>();

    @Override
    public CompletableFuture<Map<UUID, Pet>> load(Set<UUID> keys) {
      batches.add(keys);
      Map<UUID, Pet> found = new HashMap<>();
      for (UUID key : keys) {
        if (!key.equals(UNKNOWN)) {
          found.put(key, new Pet(key, "pet-" + key.getLeastSignificantBits()));
        }
      }
      return CompletableFuture.completedFuture(found);
    }
  }

  /** Wires the entities the way generated code does: Pet loaded by UUID, Customer a stub. */
  private static final class TestWiring implements GraphQlFileWiring {
    @Override
    public void configure(RuntimeWiring.Builder wiring) {
      wiring
          .type("Query", type -> type.dataFetcher("pet", env -> null))
          .type(
              "Pet",
              type ->
                  type.dataFetcher("id", env -> Sources.source(env, Pet.class).id().toString())
                      .dataFetcher("name", env -> Sources.source(env, Pet.class).name()))
          .type(
              "Customer",
              type -> type.dataFetcher("id", env -> Sources.source(env, Customer.class).id()));
    }

    @Override
    public Map<String, EntityHandler<?>> entities() {
      return Map.of(
          "Pet", EntityHandler.loaded(Pet.class, "id", UUID.class),
          "Customer", EntityHandler.stub(Customer.class, "id", String.class, Customer::new));
    }
  }

  private static GraphQLSchema schema() throws IOException {
    TypeDefinitionRegistry registry = TestGraphQl.registry(SDL);
    try (Reader federation =
        new InputStreamReader(RecordbufGraphQl.federationSchemaStream(), StandardCharsets.UTF_8)) {
      registry.merge(new SchemaParser().parse(federation));
    }
    GraphQlFileWiring fileWiring = new TestWiring();
    RuntimeWiring wiring =
        RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), fileWiring).build();
    return RecordbufGraphQl.federated(registry, wiring, fileWiring);
  }

  @Test
  void federatedSchemaHasEntitiesAndServiceWithTheKeyInTheSdl() throws IOException {
    GraphQLSchema schema = schema();

    assertNotNull(schema.getQueryType().getFieldDefinition("_entities"));
    assertNotNull(schema.getQueryType().getFieldDefinition("_service"));
    ExecutionResult result =
        TestGraphQl.execute(schema, new DataLoaderRegistry(), "{ _service { sdl } }");
    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    String sdl =
        Objects.requireNonNull((String) TestGraphQl.at(result.getData(), "_service", "sdl"));
    // Apollo prints directive arguments as `fields : "id"` and adds the default `resolvable`.
    assertTrue(sdl.contains("type Pet @key(fields : \"id\", resolvable : true)"), sdl);
    assertTrue(sdl.contains("type Customer @key(fields : \"id\", resolvable : false)"), sdl);
  }

  @Test
  void entityRepresentationsResolveThroughTheLoaderInOneBatch() throws IOException {
    PetLoader loader = new PetLoader();
    DataLoaderRegistry loaders = DataLoaders.register(new DataLoaderRegistry(), Pet.class, loader);

    ExecutionResult result =
        TestGraphQl.execute(
            schema(),
            loaders,
            "{ _entities(representations: [{__typename: \"Pet\", id: \"%s\"}, {__typename: \"Pet\", id: \"%s\"}]) { ... on Pet { id name } } }"
                .formatted(KNOWN_A, KNOWN_B));

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        Map.of("id", KNOWN_A.toString(), "name", "pet-10"),
        TestGraphQl.at(result.getData(), "_entities", 0));
    assertEquals(
        Map.of("id", KNOWN_B.toString(), "name", "pet-11"),
        TestGraphQl.at(result.getData(), "_entities", 1));
    assertEquals(1, loader.batches.size());
    assertEquals(Set.of(KNOWN_A, KNOWN_B), loader.batches.get(0));
  }

  @Test
  void entityWithoutAPetIsNullWithAnErrorNamingTheId() throws IOException {
    DataLoaderRegistry loaders =
        DataLoaders.register(new DataLoaderRegistry(), Pet.class, new PetLoader());

    ExecutionResult result =
        TestGraphQl.execute(
            schema(),
            loaders,
            "{ _entities(representations: [{__typename: \"Pet\", id: \"%s\"}, {__typename: \"Pet\", id: \"%s\"}]) { ... on Pet { name } } }"
                .formatted(KNOWN_A, UNKNOWN));

    assertNotNull(TestGraphQl.at(result.getData(), "_entities", 0));
    assertNull(TestGraphQl.at(result.getData(), "_entities", 1));
    assertEquals(1, result.getErrors().size());
    assertTrue(result.getErrors().get(0).getMessage().contains(UNKNOWN.toString()));
    assertEquals(List.of("_entities", 1), result.getErrors().get(0).getPath());
  }

  @Test
  void unknownTypenameIsAnErrorResult() throws IOException {
    ExecutionResult result =
        TestGraphQl.execute(
            schema(),
            new DataLoaderRegistry(),
            "{ _entities(representations: [{__typename: \"Nope\", id: \"1\"}]) { ... on Pet { name } } }");

    assertNull(TestGraphQl.at(result.getData(), "_entities", 0));
    assertEquals(1, result.getErrors().size());
    assertTrue(result.getErrors().get(0).getMessage().contains("Nope"));
  }

  @Test
  void invalidKeyIsAnErrorResultNamingTheField() throws IOException {
    ExecutionResult result =
        TestGraphQl.execute(
            schema(),
            new DataLoaderRegistry(),
            "{ _entities(representations: [{__typename: \"Pet\", id: \"not-a-uuid\"}]) { ... on Pet { name } } }");

    assertNull(TestGraphQl.at(result.getData(), "_entities", 0));
    assertEquals(1, result.getErrors().size());
    assertTrue(result.getErrors().get(0).getMessage().contains("Invalid id"));
  }

  @Test
  void stubEntityIsBuiltFromTheKeyWithoutAnyLoader() throws IOException {
    ExecutionResult result =
        TestGraphQl.execute(
            schema(),
            new DataLoaderRegistry(),
            "{ _entities(representations: [{__typename: \"Customer\", id: \"c-1\"}]) { ... on Customer { id } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(Map.of("id", "c-1"), TestGraphQl.at(result.getData(), "_entities", 0));
  }
}
