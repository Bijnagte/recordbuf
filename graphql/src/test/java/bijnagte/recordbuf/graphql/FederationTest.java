package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import graphql.ExecutionResult;
import graphql.execution.TypeResolutionParameters;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLSchema;
import graphql.schema.TypeResolver;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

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
    String sdl = TestGraphQl.data(result).at("/_service/sdl").stringValue();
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
    JsonNode data = TestGraphQl.data(result);
    assertEquals(
        TestGraphQl.json("{\"id\":\"%s\",\"name\":\"pet-10\"}".formatted(KNOWN_A)),
        data.at("/_entities/0"));
    assertEquals(
        TestGraphQl.json("{\"id\":\"%s\",\"name\":\"pet-11\"}".formatted(KNOWN_B)),
        data.at("/_entities/1"));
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

    JsonNode data = TestGraphQl.data(result);
    assertTrue(data.at("/_entities/0").isObject());
    assertTrue(data.at("/_entities/1").isNull());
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

    assertTrue(TestGraphQl.data(result).at("/_entities/0").isNull());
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

    assertTrue(TestGraphQl.data(result).at("/_entities/0").isNull());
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
    assertEquals(TestGraphQl.json("{\"id\":\"c-1\"}"), TestGraphQl.data(result).at("/_entities/0"));
  }

  /**
   * The two factories wired by hand, the way a framework that owns the federation transform does.
   */
  private static GraphQLSchema schemaFromFactories() {
    TypeDefinitionRegistry registry =
        TestGraphQl.registry(
            """
            scalar _Any
            union _Entity = Pet | Customer
            type Query { pet(id: String!): Pet _entities(representations: [_Any!]!): [_Entity]! }
            type Pet { id: String name: String }
            type Customer { id: String }
            """);
    GraphQlFileWiring fileWiring = new TestWiring();
    RuntimeWiring wiring =
        RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), fileWiring)
            .scalar(GraphQLScalarType.newScalar(Scalars.JSON).name("_Any").build())
            .type(
                "Query",
                type -> type.dataFetcher("_entities", RecordbufGraphQl.entitiesFetcher(fileWiring)))
            .type(
                "_Entity",
                type -> type.typeResolver(RecordbufGraphQl.entityTypeResolver(fileWiring)))
            .build();
    return new SchemaGenerator().makeExecutableSchema(registry, wiring);
  }

  @Test
  void entitiesFetcherResolvesTwoEntityTypesLikeTheFederatedSchema() throws IOException {
    String query =
        "{ _entities(representations: [{__typename: \"Pet\", id: \"%s\"}, {__typename: \"Customer\", id: \"c-1\"}, {__typename: \"Pet\", id: \"%s\"}]) { __typename ... on Pet { id name } ... on Customer { id } } }"
            .formatted(KNOWN_A, KNOWN_B);
    PetLoader federatedLoader = new PetLoader();
    PetLoader factoryLoader = new PetLoader();

    ExecutionResult federated =
        TestGraphQl.execute(
            schema(),
            DataLoaders.register(new DataLoaderRegistry(), Pet.class, federatedLoader),
            query);
    ExecutionResult viaFactories =
        TestGraphQl.execute(
            schemaFromFactories(),
            DataLoaders.register(new DataLoaderRegistry(), Pet.class, factoryLoader),
            query);

    assertTrue(viaFactories.getErrors().isEmpty(), viaFactories.getErrors().toString());
    assertEquals(TestGraphQl.data(federated), TestGraphQl.data(viaFactories));
    assertEquals(
        TestGraphQl.json("{\"__typename\":\"Customer\",\"id\":\"c-1\"}"),
        TestGraphQl.data(viaFactories).at("/_entities/1"));
    assertEquals(1, factoryLoader.batches.size());
    assertEquals(Set.of(KNOWN_A, KNOWN_B), factoryLoader.batches.get(0));
  }

  @Test
  void entityTypeResolverMapsARecordToItsTypeName() {
    GraphQLSchema schema = schemaFromFactories();
    TypeResolver resolver = RecordbufGraphQl.entityTypeResolver(new TestWiring());

    assertEquals("Pet", resolver(resolver, schema, new Pet(KNOWN_A, "a")));
    assertEquals("Customer", resolver(resolver, schema, new Customer("c-1")));
    assertNull(resolver(resolver, schema, "not an entity"));
  }

  private static @Nullable String resolver(
      TypeResolver resolver, GraphQLSchema schema, Object entity) {
    GraphQLObjectType type =
        resolver.getType(
            TypeResolutionParameters.newParameters().value(entity).schema(schema).build());
    return type == null ? null : type.getName();
  }

  @Test
  void bothFactoriesRejectATypeWiredTwice() {
    GraphQlFileWiring first = new TestWiring();
    GraphQlFileWiring second = new TestWiring();

    assertThrows(
        IllegalArgumentException.class, () -> RecordbufGraphQl.entitiesFetcher(first, second));
    assertThrows(
        IllegalArgumentException.class, () -> RecordbufGraphQl.entityTypeResolver(first, second));
  }

  // --- entities keyed by an id view (U9 of the view composition plan) ---

  /**
   * A two-leaf id view standing in for a generated one: its JSON creator leaves a carrier set, as a
   * decoded record's may be, and {@code toKey()} drops it, so only a normalized key equals the
   * loader's.
   */
  record AnimalId(String tenantId, String id, @Nullable Map<String, Object> extras) {
    @JsonCreator
    AnimalId(@JsonProperty("tenantId") String tenantId, @JsonProperty("id") String id) {
      this(tenantId, id, Map.of());
    }

    AnimalId toKey() {
      return extras == null ? this : new AnimalId(tenantId, id, null);
    }
  }

  record Animal(AnimalId animalId, String name) {}

  record Keeper(AnimalId keeperId) {}

  private static final String VIEW_SDL =
      """
      type Query { animal: Animal }
      type Animal @key(fields: "tenantId id") { tenantId: String id: String name: String }
      type Keeper @key(fields: "tenantId id", resolvable: false) { tenantId: String id: String }
      """;

  private static final class AnimalLoader implements MappedBatchLoader<AnimalId, Animal> {
    final List<Set<AnimalId>> batches = new ArrayList<>();

    @Override
    public CompletableFuture<Map<AnimalId, Animal>> load(Set<AnimalId> keys) {
      batches.add(keys);
      Map<AnimalId, Animal> found = new HashMap<>();
      for (AnimalId key : keys) {
        if (!key.id().equals("gone")) {
          found.put(key, new Animal(key, key.tenantId() + "/" + key.id()));
        }
      }
      return CompletableFuture.completedFuture(found);
    }
  }

  private static final class ViewWiring implements GraphQlFileWiring {
    @Override
    public void configure(RuntimeWiring.Builder wiring) {
      wiring
          .type("Query", type -> type.dataFetcher("animal", env -> null))
          .type(
              "Animal",
              type ->
                  type.dataFetcher(
                          "tenantId",
                          env -> Sources.source(env, Animal.class).animalId().tenantId())
                      .dataFetcher("id", env -> Sources.source(env, Animal.class).animalId().id())
                      .dataFetcher("name", env -> Sources.source(env, Animal.class).name()))
          .type(
              "Keeper",
              type ->
                  type.dataFetcher(
                          "tenantId",
                          env -> Sources.source(env, Keeper.class).keeperId().tenantId())
                      .dataFetcher("id", env -> Sources.source(env, Keeper.class).keeperId().id()));
    }

    @Override
    public Map<String, EntityHandler<?>> entities() {
      return Map.of(
          "Animal",
          EntityHandler.loadedByView(
              Animal.class, List.of("tenantId", "id"), AnimalId.class, AnimalId::toKey),
          "Keeper",
          EntityHandler.stubByView(
              Keeper.class,
              List.of("tenantId", "id"),
              AnimalId.class,
              AnimalId::toKey,
              Keeper::new));
    }
  }

  private static GraphQLSchema viewSchema() throws IOException {
    TypeDefinitionRegistry registry = TestGraphQl.registry(VIEW_SDL);
    try (Reader federation =
        new InputStreamReader(RecordbufGraphQl.federationSchemaStream(), StandardCharsets.UTF_8)) {
      registry.merge(new SchemaParser().parse(federation));
    }
    GraphQlFileWiring fileWiring = new ViewWiring();
    RuntimeWiring wiring =
        RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), fileWiring).build();
    return RecordbufGraphQl.federated(registry, wiring, fileWiring);
  }

  @Test
  void viewKeyedRepresentationsLoadThroughTheLoaderByTheNormalizedView() throws IOException {
    AnimalLoader loader = new AnimalLoader();
    DataLoaderRegistry loaders =
        DataLoaders.register(new DataLoaderRegistry(), Animal.class, loader);

    ExecutionResult result =
        TestGraphQl.execute(
            viewSchema(),
            loaders,
            "{ _entities(representations: [{__typename: \"Animal\", tenantId: \"t1\", id: \"a\","
                + " extra: 1}, {__typename: \"Animal\", tenantId: \"t2\", id: \"a\"}]) {"
                + " ... on Animal { tenantId id name } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = TestGraphQl.data(result);
    assertEquals(
        TestGraphQl.json("{\"tenantId\":\"t1\",\"id\":\"a\",\"name\":\"t1/a\"}"),
        data.at("/_entities/0"));
    assertEquals("t2/a", data.at("/_entities/1/name").stringValue());
    assertEquals(1, loader.batches.size());
    assertEquals(
        Set.of(new AnimalId("t1", "a", null), new AnimalId("t2", "a", null)),
        loader.batches.get(0));
  }

  @Test
  void viewKeyedRepresentationMissingALeafIsAnErrorNamingIt() throws IOException {
    AnimalLoader loader = new AnimalLoader();

    ExecutionResult result =
        TestGraphQl.execute(
            viewSchema(),
            DataLoaders.register(new DataLoaderRegistry(), Animal.class, loader),
            "{ _entities(representations: [{__typename: \"Animal\", id: \"a\"}]) {"
                + " ... on Animal { name } } }");

    assertTrue(TestGraphQl.data(result).at("/_entities/0").isNull());
    assertEquals(1, result.getErrors().size());
    assertTrue(result.getErrors().get(0).getMessage().contains("tenantId"), result.toString());
    assertTrue(loader.batches.isEmpty());
  }

  @Test
  void viewKeyedRepresentationThatIsNoViewIsAnInvalidKeyError() throws IOException {
    ExecutionResult result =
        TestGraphQl.execute(
            viewSchema(),
            new DataLoaderRegistry(),
            "{ _entities(representations: [{__typename: \"Animal\", tenantId: {a: 1}, id:"
                + " \"a\"}]) { ... on Animal { name } } }");

    assertTrue(TestGraphQl.data(result).at("/_entities/0").isNull());
    assertEquals(1, result.getErrors().size());
    assertTrue(
        result.getErrors().get(0).getMessage().contains("Invalid tenantId id for Animal"),
        result.getErrors().toString());
  }

  @Test
  void viewKeyedStubIsBuiltFromTheConvertedViewWithoutAnyLoader() throws IOException {
    ExecutionResult result =
        TestGraphQl.execute(
            viewSchema(),
            new DataLoaderRegistry(),
            "{ _entities(representations: [{__typename: \"Keeper\", tenantId: \"t1\", id:"
                + " \"k\"}]) { ... on Keeper { tenantId id } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        TestGraphQl.json("{\"tenantId\":\"t1\",\"id\":\"k\"}"),
        TestGraphQl.data(result).at("/_entities/0"));
  }

  @Test
  void viewKeyedHandlersReportTheirKeyFields() {
    EntityHandler<?> animal = Objects.requireNonNull(new ViewWiring().entities().get("Animal"));

    assertEquals("tenantId id", animal.keyField());
    assertEquals(List.of("tenantId", "id"), animal.keyFields());
    assertThrows(
        IllegalArgumentException.class,
        () -> EntityHandler.loadedByView(Animal.class, List.of(), AnimalId.class, AnimalId::toKey));
  }

  @Test
  void federatedSdlListsEveryLeafOfAViewKey() throws IOException {
    ExecutionResult result =
        TestGraphQl.execute(viewSchema(), new DataLoaderRegistry(), "{ _service { sdl } }");

    String sdl = TestGraphQl.data(result).at("/_service/sdl").stringValue();
    assertTrue(sdl.contains("type Animal @key(fields : \"tenantId id\", resolvable : true)"), sdl);
  }
}
