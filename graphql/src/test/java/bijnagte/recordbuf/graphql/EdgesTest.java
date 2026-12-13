package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import graphql.ExecutionResult;
import graphql.GraphQLError;
import graphql.schema.GraphQLSchema;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class EdgesTest {

  record Pet(String id, String name) {}

  record Order(String id, List<String> petIds, @Nullable String favoritePetId) {}

  private static final String SDL =
      """
      type Query { orders: [Order!]! }
      type Order { id: String! pets: [Pet]! favorite: Pet }
      type Pet { name: String! }
      """;

  /** Records every batch the loader receives, and returns only the pets it knows. */
  private static final class PetLoader implements MappedBatchLoader<String, Pet> {
    final List<Set<String>> batches = new ArrayList<>();
    private final Map<String, Pet> known = new HashMap<>();

    PetLoader(String... knownIds) {
      for (String id : knownIds) {
        known.put(id, new Pet(id, "pet-" + id));
      }
    }

    @Override
    public CompletableFuture<Map<String, Pet>> load(Set<String> keys) {
      batches.add(keys);
      Map<String, Pet> found = new HashMap<>();
      keys.forEach(key -> {
        if (known.containsKey(key)) {
          found.put(key, known.get(key));
        }
      });
      return CompletableFuture.completedFuture(found);
    }
  }

  private static GraphQLSchema schema(List<Order> orders) {
    GraphQlFileWiring wiring =
        builder ->
            builder
                .type("Query", type -> type.dataFetcher("orders", env -> orders))
                .type(
                    "Order",
                    type ->
                        type.dataFetcher("id", env -> Sources.source(env, Order.class).id())
                            .dataFetcher(
                                "pets",
                                env ->
                                    Edges.loadMany(
                                        env, Pet.class, Sources.source(env, Order.class).petIds()))
                            .dataFetcher(
                                "favorite",
                                env ->
                                    Edges.loadOne(
                                        env,
                                        Pet.class,
                                        Sources.source(env, Order.class).favoritePetId())))
                .type(
                    "Pet",
                    type -> type.dataFetcher("name", env -> Sources.source(env, Pet.class).name()));
    return TestGraphQl.schema(SDL, wiring);
  }

  private static DataLoaderRegistry registryWith(PetLoader loader) {
    return DataLoaders.register(new DataLoaderRegistry(), Pet.class, loader);
  }

  @Test
  void toManyKeepsIdOrderWithNullAndOneErrorForTheMissingId() {
    PetLoader loader = new PetLoader("a", "c");
    GraphQLSchema schema = schema(List.of(new Order("o1", List.of("a", "b", "c"), null)));

    ExecutionResult result =
        TestGraphQl.execute(schema, registryWith(loader), "{ orders { pets { name } } }");

    JsonNode data = TestGraphQl.data(result);
    assertEquals(TestGraphQl.json("{\"name\":\"pet-a\"}"), data.at("/orders/0/pets/0"));
    assertTrue(data.at("/orders/0/pets/1").isNull());
    assertEquals(TestGraphQl.json("{\"name\":\"pet-c\"}"), data.at("/orders/0/pets/2"));
    assertEquals(1, result.getErrors().size());
    GraphQLError error = result.getErrors().get(0);
    assertTrue(error.getMessage().contains("Pet"), error.getMessage());
    assertTrue(error.getMessage().contains("b"), error.getMessage());
    assertEquals(List.of("orders", 0, "pets", 1), error.getPath());
  }

  @Test
  void toOneMissingIdIsNullWithOneError() {
    PetLoader loader = new PetLoader("a");
    GraphQLSchema schema = schema(List.of(new Order("o1", List.of(), "zz")));

    ExecutionResult result =
        TestGraphQl.execute(schema, registryWith(loader), "{ orders { favorite { name } } }");

    assertTrue(TestGraphQl.data(result).at("/orders/0/favorite").isNull());
    assertEquals(1, result.getErrors().size());
    assertTrue(result.getErrors().get(0).getMessage().contains("zz"));
    assertEquals(List.of("orders", 0, "favorite"), result.getErrors().get(0).getPath());
  }

  @Test
  void toOneWithoutAnIdIsNullWithoutErrorOrLoaderCall() {
    PetLoader loader = new PetLoader("a");
    GraphQLSchema schema = schema(List.of(new Order("o1", List.of(), null)));

    ExecutionResult result =
        TestGraphQl.execute(schema, registryWith(loader), "{ orders { favorite { name } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertTrue(loader.batches.isEmpty());
  }

  @Test
  void overlappingFetchesInOneRequestHitTheLoaderOnce() {
    PetLoader loader = new PetLoader("a", "b", "c");
    GraphQLSchema schema =
        schema(
            List.of(
                new Order("o1", List.of("a", "b"), null),
                new Order("o2", List.of("b", "c"), null)));

    ExecutionResult result =
        TestGraphQl.execute(schema, registryWith(loader), "{ orders { pets { name } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(1, loader.batches.size());
    assertEquals(Set.of("a", "b", "c"), loader.batches.get(0));
  }

  @Test
  void missingLoaderRegistrationFailsWithAHelpfulMessage() {
    GraphQLSchema schema = schema(List.of(new Order("o1", List.of("a"), null)));

    ExecutionResult result =
        TestGraphQl.execute(schema, new DataLoaderRegistry(), "{ orders { pets { name } } }");

    assertEquals(1, result.getErrors().size());
    assertTrue(
        result.getErrors().get(0).getMessage().contains("DataLoaders.register"),
        result.getErrors().get(0).getMessage());
  }

  @Test
  void registerStoresTheLoaderUnderTheRecordClassName() {
    DataLoaderRegistry registry = new DataLoaderRegistry();

    DataLoaders.register(registry, Pet.class, new PetLoader());

    assertEquals(Pet.class.getName(), DataLoaders.name(Pet.class));
    assertEquals(Set.of(Pet.class.getName()), Set.copyOf(registry.getKeys()));
  }

  /** A pet looked up by its sku rather than its id. */
  record Sku(String sku, String name) {}

  private static final String SKU_SDL =
      """
      type Query { orders: [Order!]! }
      type Order { id: String! pets: [Sku]! favorite: Sku }
      type Sku { name: String! }
      """;

  private static GraphQLSchema skuSchema(List<Order> orders) {
    String loaderName = DataLoaders.name(Sku.class, "sku");
    GraphQlFileWiring wiring =
        builder ->
            builder
                .type("Query", type -> type.dataFetcher("orders", env -> orders))
                .type(
                    "Order",
                    type ->
                        type.dataFetcher(
                                "pets",
                                env ->
                                    Edges.loadMany(
                                        env,
                                        Sku.class,
                                        Sources.source(env, Order.class).petIds(),
                                        loaderName))
                            .dataFetcher(
                                "favorite",
                                env ->
                                    Edges.loadOne(
                                        env,
                                        Sku.class,
                                        Sources.source(env, Order.class).favoritePetId(),
                                        loaderName)))
                .type(
                    "Sku",
                    type -> type.dataFetcher("name", env -> Sources.source(env, Sku.class).name()));
    return TestGraphQl.schema(SKU_SDL, wiring);
  }

  private static MappedBatchLoader<String, Sku> skuLoader(List<Set<String>> batches) {
    return keys -> {
      batches.add(keys);
      Map<String, Sku> found = new HashMap<>();
      keys.forEach(key -> found.put(key, new Sku(key, "sku-" + key)));
      return CompletableFuture.completedFuture(found);
    };
  }

  @Test
  void aKeyedNameIsTheClassNameAndTheKeyField() {
    assertEquals(Sku.class.getName() + "#sku", DataLoaders.name(Sku.class, "sku"));
  }

  @Test
  void registerWithAKeyFieldStoresTheLoaderUnderTheKeyedName() {
    DataLoaderRegistry registry = new DataLoaderRegistry();

    DataLoaders.register(registry, Sku.class, "sku", skuLoader(new ArrayList<>()));

    assertEquals(Set.of(Sku.class.getName() + "#sku"), Set.copyOf(registry.getKeys()));
  }

  @Test
  void edgesWithALoaderNameReadTheKeyedLoader() {
    List<Set<String>> batches = new ArrayList<>();
    DataLoaderRegistry registry =
        DataLoaders.register(new DataLoaderRegistry(), Sku.class, "sku", skuLoader(batches));
    GraphQLSchema schema = skuSchema(List.of(new Order("o1", List.of("x", "y"), "z")));

    ExecutionResult result =
        TestGraphQl.execute(schema, registry, "{ orders { pets { name } favorite { name } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    JsonNode data = TestGraphQl.data(result);
    assertEquals(TestGraphQl.json("{\"name\":\"sku-x\"}"), data.at("/orders/0/pets/0"));
    assertEquals(TestGraphQl.json("{\"name\":\"sku-z\"}"), data.at("/orders/0/favorite"));
    assertEquals(1, batches.size());
    assertEquals(Set.of("x", "y", "z"), batches.get(0));
  }

  @Test
  void aLoaderUnderTheDefaultNameDoesNotServeAKeyedEdge() {
    DataLoaderRegistry registry =
        DataLoaders.register(
            new DataLoaderRegistry(),
            Sku.class,
            (MappedBatchLoader<String, Sku>) keys -> CompletableFuture.completedFuture(Map.of()));
    GraphQLSchema schema = skuSchema(List.of(new Order("o1", List.of("x"), null)));

    ExecutionResult result = TestGraphQl.execute(schema, registry, "{ orders { pets { name } } }");

    assertEquals(1, result.getErrors().size());
    String message = result.getErrors().get(0).getMessage();
    assertTrue(message.contains("\"" + Sku.class.getName() + "#sku\""), message);
    assertTrue(
        message.contains("DataLoaders.register(registry, Sku.class, \"sku\", loader)"), message);
  }

  @Test
  void aMissingDefaultLoaderNamesTheExactLoaderExpected() {
    GraphQLSchema schema = schema(List.of(new Order("o1", List.of("a"), null)));

    ExecutionResult result =
        TestGraphQl.execute(schema, new DataLoaderRegistry(), "{ orders { pets { name } } }");

    String message = result.getErrors().get(0).getMessage();
    assertTrue(message.contains("\"" + Pet.class.getName() + "\""), message);
  }

  // --- composite id view keys (U9 of the view composition plan) ---

  /** A two-leaf id view key, as a generated edge passes it after {@code toKey()}. */
  record AnimalId(String tenantId, String id) {}

  record Animal(AnimalId animalId, String name) {}

  record Zoo(List<AnimalId> animalIds) {}

  @Test
  void toManyOverCompositeIdViewsBatchesOnceAndKeepsOrder() {
    List<Set<AnimalId>> batches = new ArrayList<>();
    MappedBatchLoader<AnimalId, Animal> loader =
        keys -> {
          batches.add(keys);
          Map<AnimalId, Animal> found = new HashMap<>();
          keys.forEach(key -> {
            if (!key.id().equals("gone")) {
              found.put(key, new Animal(key, key.tenantId() + "/" + key.id()));
            }
          });
          return CompletableFuture.completedFuture(found);
        };
    List<AnimalId> ids =
        List.of(new AnimalId("t1", "a"), new AnimalId("t1", "gone"), new AnimalId("t2", "a"));
    GraphQlFileWiring wiring =
        builder ->
            builder
                .type("Query", type -> type.dataFetcher("zoos", env -> List.of(new Zoo(ids))))
                .type(
                    "Zoo",
                    type ->
                        type.dataFetcher(
                            "animals",
                            env ->
                                Edges.loadMany(
                                    env, Animal.class, Sources.source(env, Zoo.class).animalIds())))
                .type(
                    "Animal",
                    type ->
                        type.dataFetcher("name", env -> Sources.source(env, Animal.class).name()));
    GraphQLSchema schema =
        TestGraphQl.schema(
            """
            type Query { zoos: [Zoo!]! }
            type Zoo { animals: [Animal]! }
            type Animal { name: String! }
            """,
            wiring);

    ExecutionResult result =
        TestGraphQl.execute(
            schema,
            DataLoaders.register(new DataLoaderRegistry(), Animal.class, loader),
            "{ zoos { animals { name } } }");

    JsonNode data = TestGraphQl.data(result);
    assertEquals("t1/a", data.at("/zoos/0/animals/0/name").stringValue());
    assertTrue(data.at("/zoos/0/animals/1").isNull());
    assertEquals("t2/a", data.at("/zoos/0/animals/2/name").stringValue());
    assertEquals(1, batches.size());
    assertEquals(Set.copyOf(ids), batches.get(0));
    assertEquals(1, result.getErrors().size());
    assertTrue(
        result.getErrors().get(0).getMessage().contains("gone"),
        result.getErrors().get(0).getMessage());
  }
}
