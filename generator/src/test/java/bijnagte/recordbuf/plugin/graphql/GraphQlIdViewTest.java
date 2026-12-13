package bijnagte.recordbuf.plugin.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.core.ViewSchemas;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * U9 of the message view composition plan: federation keys, entity lookups, edges and loaders over
 * id views, on the id view file ({@link ViewSchemas#ids()}). The schema and wiring are generated,
 * compiled in memory with a driver and run through graphql-java, as in {@link
 * GraphQlWiringExecutionTest}. It covers AE6 (a two-leaf key and a repeated ref of composite ids),
 * key normalization, a stub keyed by an id view, and the unchanged scalar key beside them.
 */
class GraphQlIdViewTest {

  private static final String DRIVER =
      """
      package e2e;

      import bijnagte.recordbuf.graphql.DataLoaders;
      import bijnagte.recordbuf.graphql.RecordbufGraphQl;
      import bijnagte.recordbuf.graphql.Scalars;
      import graphql.ExecutionInput;
      import graphql.GraphQL;
      import graphql.schema.GraphQLScalarType;
      import graphql.schema.GraphQLSchema;
      import graphql.schema.idl.RuntimeWiring;
      import graphql.schema.idl.SchemaGenerator;
      import graphql.schema.idl.SchemaParser;
      import graphql.schema.idl.TypeDefinitionRegistry;
      import java.util.ArrayList;
      import java.util.LinkedHashMap;
      import java.util.List;
      import java.util.Map;
      import java.util.Set;
      import java.util.concurrent.CompletableFuture;
      import org.dataloader.DataLoaderRegistry;
      import shop.Animal;
      import shop.AnimalId;
      import shop.IdsGraphQlWiring;
      import shop.KeeperId;
      import shop.Legacy;
      import shop.OrderId;
      import shop.OrderLine;
      import shop.OrderLineId;
      import shop.Pet;
      import shop.PetId;
      import shop.Visit;

      public final class Driver {
        private static final String ROOT_SDL =
            \"""
            directive @key(fields: String!, resolvable: Boolean = true) repeatable on OBJECT | INTERFACE
            scalar _Any
            union _Entity = Pet | Animal | OrderLine | Keeper | Legacy
            type Query { visits: [Visit!]! _entities(representations: [_Any!]!): [_Entity]! }
            \""";

        // AnimalId t1/a with an unknown varint field 9 = 1
        private static final byte[] DECODED_A =
            {0x0A, 0x02, 't', '1', 0x12, 0x01, 'a', 0x48, 0x01};

        public static final List<Set<?>> ANIMAL_BATCHES = new ArrayList<>();

        static AnimalId animalId(String tenant, String id) {
          return AnimalId.builder().tenantId(tenant).id(id).build();
        }

        static List<Visit> visits() throws Exception {
          AnimalId decoded = AnimalId.fromBytes(DECODED_A);
          return List.of(
              Visit.builder()
                  .animalIds(List.of(decoded, animalId("t2", "a"), animalId("t1", "gone")))
                  .starId(decoded)
                  .keeperId(KeeperId.builder().id("k1").build())
                  .keeperIds(List.of(KeeperId.builder().id("k2").build()))
                  .petId(PetId.builder().id("p1").build())
                  .legacyId("l1")
                  .build(),
              Visit.builder().build());
        }

        public static Map<String, Object> run() {
          TypeDefinitionRegistry registry = new SchemaParser().parse(ROOT_SDL);
          try (var scalars = new java.io.InputStreamReader(RecordbufGraphQl.scalarsSchemaStream())) {
            registry.merge(new SchemaParser().parse(scalars));
          } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
          }
          registry.merge(new SchemaParser().parse(Schemas.IDS));
          IdsGraphQlWiring ids = new IdsGraphQlWiring();
          RuntimeWiring wiring =
              RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), ids)
                  .scalar(GraphQLScalarType.newScalar(Scalars.JSON).name("_Any").build())
                  .type(
                      "Query",
                      type ->
                          type.dataFetcher("visits", env -> visits())
                              .dataFetcher("_entities", RecordbufGraphQl.entitiesFetcher(ids)))
                  .type("_Entity", type -> type.typeResolver(RecordbufGraphQl.entityTypeResolver(ids)))
                  .build();
          GraphQLSchema schema = new SchemaGenerator().makeExecutableSchema(registry, wiring);
          Map<String, Object> out = new LinkedHashMap<>();
          ANIMAL_BATCHES.clear();
          out.put(
              "visits",
              execute(
                  schema,
                  "{ visits { animals { name } star { name } keeper { id } keepers { id }"
                      + " pet { id name } legacy { id } } }"));
          out.put("visitBatches", ANIMAL_BATCHES.size());
          ANIMAL_BATCHES.clear();
          out.put(
              "entities",
              execute(
                  schema,
                  "{ _entities(representations: ["
                      + "{__typename: \\"Animal\\", tenantId: \\"t1\\", id: \\"a\\", name: \\"x\\"},"
                      + " {__typename: \\"Animal\\", tenantId: \\"t2\\", id: \\"a\\"},"
                      + " {__typename: \\"Pet\\", id: \\"p1\\"},"
                      + " {__typename: \\"OrderLine\\", order: \\"o1\\", line: 2},"
                      + " {__typename: \\"Keeper\\", id: \\"k9\\"},"
                      + " {__typename: \\"Legacy\\", id: \\"l1\\"}]) {"
                      + " __typename ... on Animal { tenantId id name } ... on Pet { id name }"
                      + " ... on OrderLine { order line quantity } ... on Keeper { id }"
                      + " ... on Legacy { id } } }"));
          out.put("entityBatches", ANIMAL_BATCHES.size());
          out.put(
              "missingLeaf",
              execute(
                  schema,
                  "{ _entities(representations: [{__typename: \\"Animal\\", id: \\"a\\"}]) {"
                      + " ... on Animal { name } } }"));
          return out;
        }

        private static Map<String, Object> execute(GraphQLSchema schema, String query) {
          Map<AnimalId, Animal> animals = new LinkedHashMap<>();
          for (AnimalId id : List.of(animalId("t1", "a"), animalId("t2", "a"))) {
            animals.put(id, Animal.builder().animalId(id).name(id.tenantId() + "/" + id.id()).build());
          }
          DataLoaderRegistry loaders = new DataLoaderRegistry();
          DataLoaders.<AnimalId, Animal>register(
              loaders,
              Animal.class,
              keys -> {
                ANIMAL_BATCHES.add(Set.copyOf(keys));
                Map<AnimalId, Animal> found = new LinkedHashMap<>();
                keys.forEach(key -> {
                  Animal animal = animals.get(key);
                  if (animal != null) {
                    found.put(key, animal);
                  }
                });
                return CompletableFuture.completedFuture(found);
              });
          DataLoaders.<PetId, Pet>register(
              loaders,
              Pet.class,
              keys -> {
                Map<PetId, Pet> found = new LinkedHashMap<>();
                keys.forEach(key -> found.put(key, Pet.builder().petId(key).name("pet-" + key.id()).build()));
                return CompletableFuture.completedFuture(found);
              });
          DataLoaders.<OrderLineId, OrderLine>register(
              loaders,
              OrderLine.class,
              keys -> {
                Map<OrderLineId, OrderLine> found = new LinkedHashMap<>();
                OrderLineId known =
                    OrderLineId.builder().orderId(OrderId.builder().order("o1").build()).line(2).build();
                if (keys.contains(known)) {
                  found.put(known, OrderLine.builder().orderLineId(known).quantity(7).build());
                }
                return CompletableFuture.completedFuture(found);
              });
          DataLoaders.<String, Legacy>register(
              loaders,
              Legacy.class,
              keys -> {
                Map<String, Legacy> found = new LinkedHashMap<>();
                keys.forEach(key -> found.put(key, Legacy.builder().id(key).build()));
                return CompletableFuture.completedFuture(found);
              });
          return GraphQL.newGraphQL(schema)
              .build()
              .execute(
                  ExecutionInput.newExecutionInput().query(query).dataLoaderRegistry(loaders).build())
              .toSpecification();
        }
      }
      """;

  private static @Nullable Map<String, String> generated;
  private static @Nullable Map<?, ?> results;

  private static synchronized Map<String, String> generated() {
    if (generated == null) {
      generated = GraphQlFixtures.generateViews(List.of(ViewSchemas.ids()), ViewSchemas.IDS);
    }
    return generated;
  }

  private static String sdl() {
    return Objects.requireNonNull(generated().get("graphql/shop/ids.graphqls"), "ids.graphqls");
  }

  private static String wiring() {
    return ViewSchemas.oneLine(
        Objects.requireNonNull(generated().get("shop/IdsGraphQlWiring.java"), "the wiring"));
  }

  private static synchronized Map<?, ?> results() throws Exception {
    if (results == null) {
      Map<String, String> sources = new LinkedHashMap<>(generated());
      sources.put(
          "e2e/Schemas.java",
          "package e2e;\nfinal class Schemas {\n  static final String IDS = "
              + javaString(sdl())
              + ";\n  private Schemas() {}\n}\n");
      results = ViewSchemas.compileAndRun(sources, DRIVER);
    }
    return results;
  }

  private static String javaString(String text) {
    return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
  }

  private static Map<?, ?> result(String name) throws Exception {
    return (Map<?, ?>) Objects.requireNonNull(results().get(name), name);
  }

  private static @Nullable Object at(@Nullable Object root, Object... path) {
    @Nullable Object current = root;
    for (Object step : path) {
      Objects.requireNonNull(current, "null before " + step);
      current =
          step instanceof Integer index
              ? ((List<?>) current).get(index)
              : ((Map<?, ?>) current).get(step);
    }
    return current;
  }

  // --- SDL ---

  @Test
  void aTwoLeafIdViewKeyListsBothFlatLeaves() {
    assertTrue(
        sdl().contains("type Animal implements AnimalIdView @key(fields: \"tenantId id\")"), sdl());
  }

  @Test
  void aSingleLeafAndANestedIdViewKeyListTheirFlatLeaves() {
    assertTrue(sdl().contains("@key(fields: \"id\") {\n  id: String!\n  name: String!"), sdl());
    assertTrue(
        sdl().contains("type OrderLine implements OrderLineIdView @key(fields: \"order line\")"),
        sdl());
    assertTrue(
        sdl()
            .contains(
                "type Keeper implements KeeperIdView @key(fields: \"id\", resolvable: false)"),
        sdl());
  }

  @Test
  void aScalarKeyIsUnchanged() {
    assertTrue(sdl().contains("type Legacy @key(fields: \"id\") {"), sdl());
  }

  // --- wiring ---

  @Test
  void anIdViewEntityIsHandledByTheViewKeyedHandler() {
    assertTrue(
        wiring()
            .contains(
                "EntityHandler.loadedByView( Animal.class, List.of(\"tenantId\", \"id\"),"
                    + " AnimalId.class, AnimalId::toKey)"),
        wiring());
    assertTrue(
        wiring()
            .contains(
                "EntityHandler.stubByView( Keeper.class, List.of(\"id\"), KeeperId.class,"
                    + " KeeperId::toKey, key -> Keeper.builder().keeperId(key).build())"),
        wiring());
    assertTrue(
        wiring().contains("EntityHandler.loaded(Legacy.class, \"id\", String.class)"), wiring());
  }

  @Test
  void edgesNormalizeIdViewsBeforeTheLoaderAndScalarEdgesAreUnchanged() {
    assertTrue(
        wiring().contains(".animalIds().stream() .map(AnimalId::toKey) .toList()"), wiring());
    assertTrue(
        wiring()
            .contains(
                "AnimalId id = Sources.source(env, Visit.class).starId(); return id == null ? null"
                    + " : Edges.loadOne(env, Animal.class, id.toKey());"),
        wiring());
    assertTrue(
        wiring()
            .contains(
                "String id = Sources.source(env, Visit.class).legacyId(); return id.isEmpty() ?"
                    + " null : Edges.loadOne(env, Legacy.class, id);"),
        wiring());
  }

  // --- execution ---

  @Test
  void aRepeatedRefOfCompositeIdsResolvesThroughOneLoadManyEvenForAKeyWithUnknownFields()
      throws Exception {
    Map<?, ?> visits = result("visits");
    Object data = visits.get("data");

    assertEquals(
        Arrays.asList(Map.of("name", "t1/a"), Map.of("name", "t2/a"), null),
        at(data, "visits", 0, "animals"));
    assertEquals(Map.of("name", "t1/a"), at(data, "visits", 0, "star"));
    assertEquals(1, results().get("visitBatches"));
    List<?> errors = (List<?>) Objects.requireNonNull(visits.get("errors"));
    assertEquals(1, errors.size(), String.valueOf(errors));
    assertEquals(List.of("visits", 0, "animals", 2), at(errors, 0, "path"));
  }

  @Test
  void stubAndSingleLeafAndScalarEdgesResolve() throws Exception {
    Object data = result("visits").get("data");

    assertEquals(Map.of("id", "k1"), at(data, "visits", 0, "keeper"));
    assertEquals(List.of(Map.of("id", "k2")), at(data, "visits", 0, "keepers"));
    assertEquals(Map.of("id", "p1", "name", "pet-p1"), at(data, "visits", 0, "pet"));
    assertEquals(Map.of("id", "l1"), at(data, "visits", 0, "legacy"));
    Map<String, Object> empty = new LinkedHashMap<>();
    for (String edge : List.of("animals", "star", "keeper", "keepers", "pet", "legacy")) {
      empty.put(edge, edge.endsWith("s") ? List.of() : null);
    }
    assertEquals(empty, at(data, "visits", 1));
  }

  @Test
  void entityRepresentationsOfIdViewKeysLoadStubAndKeepTheScalarPath() throws Exception {
    Map<?, ?> entities = result("entities");
    assertEquals(null, entities.get("errors"), String.valueOf(entities));
    Object data = entities.get("data");

    Map<String, Object> animal = new LinkedHashMap<>();
    animal.put("__typename", "Animal");
    animal.put("tenantId", "t1");
    animal.put("id", "a");
    animal.put("name", "t1/a");
    assertEquals(animal, at(data, "_entities", 0));
    assertEquals("t2/a", at(data, "_entities", 1, "name"));
    assertEquals(1, results().get("entityBatches"));
    assertEquals(
        Map.of("__typename", "Pet", "id", "p1", "name", "pet-p1"), at(data, "_entities", 2));
    assertEquals(
        Map.of("__typename", "OrderLine", "order", "o1", "line", 2, "quantity", 7),
        at(data, "_entities", 3));
    assertEquals(Map.of("__typename", "Keeper", "id", "k9"), at(data, "_entities", 4));
    assertEquals(Map.of("__typename", "Legacy", "id", "l1"), at(data, "_entities", 5));
  }

  @Test
  void aRepresentationMissingAKeyLeafIsAnError() throws Exception {
    Map<?, ?> missing = result("missingLeaf");

    assertEquals(null, at(missing.get("data"), "_entities", 0));
    List<?> errors = (List<?>) Objects.requireNonNull(missing.get("errors"));
    assertTrue(String.valueOf(at(errors, 0, "message")).contains("tenantId"), errors.toString());
  }
}
