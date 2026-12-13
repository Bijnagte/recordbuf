package bijnagte.recordbuf.fixture.graphql;

import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.data;
import static bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import bijnagte.recordbuf.fixture.graphqlviews.rec.AdmitAnimalRequest;
import bijnagte.recordbuf.fixture.graphqlviews.rec.Animal;
import bijnagte.recordbuf.fixture.graphqlviews.rec.Keeper;
import bijnagte.recordbuf.fixture.graphqlviews.rec.Naming;
import bijnagte.recordbuf.fixture.graphqlviews.rec.TenantAnimalId;
import bijnagte.recordbuf.fixture.graphqlviews.rec.Visit;
import bijnagte.recordbuf.graphql.DataLoaders;
import bijnagte.recordbuf.graphql.Inputs;
import graphql.ExecutionResult;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedOutputType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Views over GraphQL (U10 of the view composition plan), on {@code graphql_views.proto} and the
 * views it flattens from {@code graphql_views_parts.proto}: the SDL view interfaces and the types
 * that implement them, a fragment on a view interface whose implementations live in both files
 * (resolved through the class-based type resolver {@code RecordbufGraphQl.configure} merges), the
 * two-leaf id view entity {@code Animal} under federation (AE6), a repeated and a singular ref
 * typed as the id view, and a flat input mutation.
 */
class GraphQlViewTest {

  private static final Map<String, SchemaFile> FILES = GraphQlSchemas.generatedFiles();

  private static final SchemaFile VIEWS =
      FILES.get("graphql/bijnagte/recordbuf/fixture/graphqlviews/rec/graphql_views.graphqls");

  private static final String ROOTS =
      """
      type Query { named: [NamingView!]! visits: [Visit!]! }
      type Mutation { admit(input: AdmitAnimalRequestInput!): Animal }
      """;

  private static final TenantAnimalId T1_A = animalId("t1", "a");
  private static final TenantAnimalId T2_A = animalId("t2", "a");
  private static final TenantAnimalId GONE = animalId("t1", "gone");

  private final AtomicReference<AdmitAnimalRequest> admitted = new AtomicReference<>();
  private final GraphQLSchema schema = schema();

  private static TenantAnimalId animalId(String tenant, String id) {
    return TenantAnimalId.builder().tenantId(tenant).id(id).build();
  }

  private static Naming naming(String name) {
    return Naming.builder().name(name).build();
  }

  private static Animal animal(TenantAnimalId id, String name, int legs) {
    return Animal.builder().animalId(id).naming(naming(name)).legs(legs).build();
  }

  /** The animals the loader finds: t1/a and t2/a. */
  private static Map<TenantAnimalId, Animal> storedAnimals() {
    Map<TenantAnimalId, Animal> stored = new LinkedHashMap<>();
    stored.put(T1_A, animal(T1_A, "Rex", 4));
    stored.put(T2_A, animal(T2_A, "Tweety", 2));
    return stored;
  }

  /** An {@code Animal} batch loader keyed by the id view that records each batch it is given. */
  private static final class CountingAnimalLoader
      implements MappedBatchLoader<TenantAnimalId, Animal> {
    final List<Set<TenantAnimalId>> batches = new ArrayList<>();

    @Override
    public CompletableFuture<Map<TenantAnimalId, Animal>> load(Set<TenantAnimalId> keys) {
      batches.add(Set.copyOf(keys));
      Map<TenantAnimalId, Animal> found = new LinkedHashMap<>();
      storedAnimals()
          .forEach((key, animal) -> {
            if (keys.contains(key)) {
              found.put(key, animal);
            }
          });
      return CompletableFuture.completedFuture(found);
    }
  }

  private static DataLoaderRegistry loadersWith(CountingAnimalLoader loader) {
    return DataLoaders.register(new DataLoaderRegistry(), Animal.class, loader);
  }

  /**
   * A value of each implementation of {@code NamingView}: the composites {@code Animal} and {@code
   * Keeper} of {@code graphql_views.proto} and the view record {@code Naming} of the parts file.
   */
  private static List<Object> named() {
    return List.of(
        animal(T1_A, "Rex", 4),
        Keeper.builder()
            .id("k1")
            .naming(Naming.builder().name("Sam").nickname("sammy").build())
            .build(),
        naming("Plain"));
  }

  private static List<Visit> visits() {
    return List.of(
        Visit.builder().animalIds(List.of(T1_A, T2_A, GONE)).starId(T2_A).build(),
        Visit.builder().build());
  }

  private GraphQLSchema schema() {
    return GraphQlSchemas.build(
        GraphQlSchemas.withDependencies(VIEWS, FILES),
        ROOTS,
        wiring ->
            wiring
                .type(
                    "Query",
                    type ->
                        type.dataFetcher("named", env -> named())
                            .dataFetcher("visits", env -> visits()))
                .type(
                    "Mutation",
                    type ->
                        type.dataFetcher(
                            "admit",
                            env -> {
                              AdmitAnimalRequest request =
                                  Inputs.argument(env, "input", AdmitAnimalRequest.class);
                              admitted.set(request);
                              Naming naming = request.naming();
                              return Animal.builder()
                                  .animalId(request.animalId())
                                  .naming(naming == null ? naming("unnamed") : naming)
                                  .legs(request.legs())
                                  .build();
                            })),
        true);
  }

  private ExecutionResult run(DataLoaderRegistry loaders, String query) {
    return GraphQlSchemas.execute(schema, loaders, query);
  }

  // --- the schema ---

  @Test
  void theViewFileDeclaresTheInterfacesAndTheCompositesOfTheOtherFileImplementThem() {
    assertInstanceOf(GraphQLInterfaceType.class, schema.getType("TenantAnimalIdView"));
    assertInstanceOf(GraphQLInterfaceType.class, schema.getType("NamingView"));

    assertEquals(
        List.of("TenantAnimalIdView", "NamingView"),
        interfaceNames(schema.getObjectType("Animal")));
    assertEquals(List.of("NamingView"), interfaceNames(schema.getObjectType("Keeper")));
    assertEquals(List.of("NamingView"), interfaceNames(schema.getObjectType("Naming")));
    assertEquals(
        List.of("TenantAnimalIdView"), interfaceNames(schema.getObjectType("TenantAnimalId")));
    assertEquals(List.of(), interfaceNames(schema.getObjectType("Visit")));
  }

  private static List<String> interfaceNames(GraphQLObjectType type) {
    return type.getInterfaces().stream().map(GraphQLNamedOutputType::getName).toList();
  }

  @Test
  void aCompositeObjectTypeIsFlat() {
    List<String> fields =
        schema.getObjectType("Animal").getFieldDefinitions().stream()
            .map(field -> field.getName())
            .toList();

    assertEquals(List.of("tenantId", "id", "name", "nickname", "legs"), fields);
  }

  @Test
  void aCompositeInputTypeIsFlatWithNoInterface() {
    GraphQLInputObjectType input =
        assertInstanceOf(GraphQLInputObjectType.class, schema.getType("AdmitAnimalRequestInput"));

    assertEquals(
        List.of("tenantId", "id", "name", "nickname", "legs"),
        input.getFieldDefinitions().stream().map(GraphQLInputObjectField::getName).toList());
    assertNull(schema.getType("AdmitAnimalRequest"), "input-only: no object type");
  }

  // --- a fragment on a view interface ---

  @Test
  void aFragmentOnAViewInterfaceResolvesEachImplementationAcrossFiles() {
    ExecutionResult result =
        run(
            new DataLoaderRegistry(),
            "{ named { __typename ... on NamingView { name nickname }"
                + " ... on Animal { tenantId legs } ... on Keeper { id } } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        json(
            """
            [
              {"__typename": "Animal", "name": "Rex", "nickname": null, "tenantId": "t1", "legs": 4},
              {"__typename": "Keeper", "name": "Sam", "nickname": "sammy", "id": "k1"},
              {"__typename": "Naming", "name": "Plain", "nickname": null}
            ]
            """),
        data(result).at("/named"));
  }

  // --- AE6: a two-leaf id view entity ---

  @Test
  void aTwoLeafIdViewEntityResolvesThroughItsLoaderInOneBatch() {
    CountingAnimalLoader loader = new CountingAnimalLoader();

    ExecutionResult result =
        run(
            loadersWith(loader),
            "{ _entities(representations: ["
                + "{__typename: \"Animal\", tenantId: \"t1\", id: \"a\"},"
                + " {__typename: \"Animal\", tenantId: \"t2\", id: \"a\"},"
                + " {__typename: \"Animal\", tenantId: \"t1\", id: \"gone\"}]) {"
                + " ... on Animal { tenantId id name } } }");

    JsonNode entities = data(result).at("/_entities");
    assertEquals(json("{\"tenantId\":\"t1\",\"id\":\"a\",\"name\":\"Rex\"}"), entities.get(0));
    assertEquals(json("{\"tenantId\":\"t2\",\"id\":\"a\",\"name\":\"Tweety\"}"), entities.get(1));
    assertTrue(entities.get(2).isNull());
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    assertEquals(List.of("_entities", 2), result.getErrors().get(0).getPath());
    assertEquals(List.of(Set.of(T1_A, T2_A, GONE)), loader.batches);
  }

  @Test
  void theSubgraphSdlKeysTheEntityByBothFlatLeaves() {
    ExecutionResult result = run(new DataLoaderRegistry(), "{ _service { sdl } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    String sdl = data(result).at("/_service/sdl").stringValue();
    // Apollo prints the interfaces sorted, directive arguments as `fields : ...` and adds the
    // default `resolvable`.
    assertTrue(
        sdl.contains(
            "type Animal implements NamingView & TenantAnimalIdView"
                + " @key(fields : \"tenantId id\", resolvable : true)"),
        sdl);
  }

  // --- refs typed as the id view ---

  @Test
  void aRepeatedIdViewRefResolvesThroughOneLoadManyAndTheSingularRefSharesTheBatch() {
    CountingAnimalLoader loader = new CountingAnimalLoader();

    ExecutionResult result =
        run(loadersWith(loader), "{ visits { animals { name } star { name } } }");

    JsonNode visits = data(result).at("/visits");
    assertEquals(json("[{\"name\":\"Rex\"},{\"name\":\"Tweety\"},null]"), visits.at("/0/animals"));
    assertEquals(json("{\"name\":\"Tweety\"}"), visits.at("/0/star"));
    assertEquals(json("{\"animals\":[],\"star\":null}"), visits.get(1));
    assertEquals(List.of(Set.of(T1_A, T2_A, GONE)), loader.batches);
    assertEquals(1, result.getErrors().size(), result.getErrors().toString());
    assertEquals(List.of("visits", 0, "animals", 2), result.getErrors().get(0).getPath());
  }

  // --- a flat input ---

  @Test
  void aFlatInputBuildsEachViewFromItsLeaves() {
    ExecutionResult result =
        run(
            new DataLoaderRegistry(),
            "mutation { admit(input: {tenantId: \"t3\", id: \"c\", name: \"Nemo\", legs: 0})"
                + " { tenantId id name legs } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        AdmitAnimalRequest.builder().animalId(animalId("t3", "c")).naming(naming("Nemo")).build(),
        admitted.get());
    assertEquals(
        json("{\"tenantId\":\"t3\",\"id\":\"c\",\"name\":\"Nemo\",\"legs\":0}"),
        data(result).at("/admit"));
  }

  @Test
  void aFlatInputWithNoLeafOfANullableViewLeavesItNull() {
    ExecutionResult result =
        run(
            new DataLoaderRegistry(),
            "mutation { admit(input: {tenantId: \"t3\", id: \"d\", legs: 6}) { name legs } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertNull(admitted.get().naming());
    assertEquals(animalId("t3", "d"), admitted.get().animalId());
    assertEquals(json("{\"name\":\"unnamed\",\"legs\":6}"), data(result).at("/admit"));
  }
}
