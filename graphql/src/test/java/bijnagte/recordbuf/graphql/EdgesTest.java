package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    Object data = result.getData();
    assertEquals(Map.of("name", "pet-a"), TestGraphQl.at(data, "orders", 0, "pets", 0));
    assertNull(TestGraphQl.at(data, "orders", 0, "pets", 1));
    assertEquals(Map.of("name", "pet-c"), TestGraphQl.at(data, "orders", 0, "pets", 2));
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

    assertNull(TestGraphQl.at(result.getData(), "orders", 0, "favorite"));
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
}
