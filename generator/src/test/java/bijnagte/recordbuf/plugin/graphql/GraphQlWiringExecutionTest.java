package bijnagte.recordbuf.plugin.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.graphql.EntityHandler;
import bijnagte.recordbuf.graphql.GraphQlFileWiring;
import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.tools.Diagnostic.Kind;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * U4 of the GraphQL bridge plan, compile-and-run proof: the whole pipeline runs over the shop
 * schema (records, schema, wiring), the output is compiled in memory against the runtime modules,
 * and queries run through graphql-java over records a hand-written driver builds. It covers AE1
 * (unions and wrapper cases), maps, leaf rendering, edges including a missing id (AE2's batching),
 * and a stub edge (AE6). The fixtures module repeats this under the full gates in U5.
 */
class GraphQlWiringExecutionTest {

  /** Builds records and runs queries; compiled together with the generated sources. */
  private static final String DRIVER =
      """
      package e2e;

      import bijnagte.recordbuf.graphql.DataLoaders;
      import bijnagte.recordbuf.graphql.RecordbufGraphQl;
      import bijnagte.recordbuf.runtime.Bytes;
      import bijnagte.recordbuf.runtime.FieldMask;
      import graphql.ExecutionInput;
      import graphql.GraphQL;
      import graphql.schema.idl.RuntimeWiring;
      import graphql.schema.idl.SchemaGenerator;
      import graphql.schema.idl.SchemaParser;
      import graphql.schema.idl.TypeDefinitionRegistry;
      import java.time.Duration;
      import java.time.Instant;
      import java.util.ArrayList;
      import java.util.LinkedHashMap;
      import java.util.List;
      import java.util.Map;
      import java.util.Set;
      import java.util.UUID;
      import java.util.concurrent.CompletableFuture;
      import org.dataloader.DataLoaderRegistry;
      import other.Badge;
      import other.OtherGraphQlWiring;
      import shop.Bird;
      import shop.Cat;
      import shop.Dog;
      import shop.Order;
      import shop.Pet;
      import shop.PetStatus;
      import shop.ShopGraphQlWiring;
      import shop.Specimen;
      import tools.jackson.databind.json.JsonMapper;

      public final class Driver {
        public static final List<Set<UUID>> BATCHES = new ArrayList<>();
        public static final UUID REX = UUID.fromString("00000000-0000-0000-0000-000000000001");
        public static final UUID TOM = UUID.fromString("00000000-0000-0000-0000-000000000002");
        public static final UUID GONE = UUID.fromString("00000000-0000-0000-0000-00000000000f");

        private static final String QUERY_SDL =
            \"\"\"
            directive @key(fields: String!, resolvable: Boolean = true) repeatable on OBJECT | INTERFACE
            type Query { pets: [Pet!]! orders: [Order!]! specimens: [Specimen!]! }
            \"\"\";

        private static Pet pet(UUID id, String name, Pet.Kind kind) {
          return Pet.builder().id(id).name(name).kind(kind).build();
        }

        static List<Pet> pets() {
          Pet rex =
              Pet.builder()
                  .id(REX)
                  .name("Rex")
                  .kind(Dog.builder().breed("lab").build())
                  .status(PetStatus.PET_STATUS_AVAILABLE)
                  .addedAt(Instant.EPOCH)
                  .tags(List.of("a", "b"))
                  .priceCents(Long.MIN_VALUE)
                  .nickname("rexy")
                  .build();
          return List.of(
              rex,
              pet(TOM, "Tom", Cat.builder().indoor(true).build()),
              pet(UUID.randomUUID(), "Polly", Bird.builder().species("parrot").build()),
              pet(UUID.randomUUID(), "Sku", new Pet.Kind.SkuValue("SKU-1")),
              pet(UUID.randomUUID(), "Cond", PetStatus.PET_STATUS_AVAILABLE),
              pet(
                  UUID.randomUUID(),
                  "Badged",
                  new Pet.Kind.BadgeValue(Badge.builder().label("gold").build())),
              pet(UUID.randomUUID(), "Plain", null));
        }

        static List<Specimen> specimens() {
          return List.of(
              Specimen.builder()
                  .legs(-1)
                  .avatar(Bytes.of(new byte[] {0, 1, 127, (byte) 128, (byte) 255}))
                  .rating(5)
                  .scores(List.of(1.5))
                  .mask(FieldMask.of("user.display_name"))
                  .extra(JsonMapper.builder().build().createObjectNode().put("k", 1))
                  .lifespan(Duration.ofMillis(-3500))
                  .labels(List.of("x"))
                  .build(),
              Specimen.builder().build());
        }

        static List<Order> orders() {
          Map<String, Cat> cats = new LinkedHashMap<>();
          cats.put("c", Cat.builder().indoor(true).build());
          return List.of(
              Order.builder()
                  .id(UUID.randomUUID())
                  .petIds(List.of(REX, TOM))
                  .customerId("c1")
                  .attributes(Map.of("k", "v"))
                  .cats(cats)
                  .build(),
              Order.builder()
                  .id(UUID.randomUUID())
                  .petIds(List.of(TOM, GONE))
                  .customerId("c2")
                  .build());
        }

        public static Map<String, Object> execute(String query, List<String> sdls) {
          TypeDefinitionRegistry registry = new SchemaParser().parse(QUERY_SDL);
          try (var scalars = new java.io.InputStreamReader(RecordbufGraphQl.scalarsSchemaStream())) {
            registry.merge(new SchemaParser().parse(scalars));
          } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
          }
          for (String sdl : sdls) {
            registry.merge(new SchemaParser().parse(sdl));
          }
          RuntimeWiring wiring =
              RecordbufGraphQl.configure(
                      RuntimeWiring.newRuntimeWiring(),
                      new ShopGraphQlWiring(),
                      new OtherGraphQlWiring())
                  .type(
                      "Query",
                      type ->
                          type.dataFetcher("pets", env -> pets())
                              .dataFetcher("orders", env -> orders())
                              .dataFetcher("specimens", env -> specimens()))
                  .build();
          var schema = new SchemaGenerator().makeExecutableSchema(registry, wiring);
          DataLoaderRegistry loaders = new DataLoaderRegistry();
          DataLoaders.<UUID, Pet>register(
              loaders,
              Pet.class,
              ids -> {
                BATCHES.add(ids);
                Map<UUID, Pet> found = new LinkedHashMap<>();
                for (Pet pet : pets()) {
                  if (ids.contains(pet.id())) {
                    found.put(pet.id(), pet);
                  }
                }
                return CompletableFuture.completedFuture(found);
              });
          return GraphQL.newGraphQL(schema)
              .build()
              .execute(
                  ExecutionInput.newExecutionInput()
                      .query(query)
                      .dataLoaderRegistry(loaders)
                      .build())
              .toSpecification();
        }
      }
      """;

  private static Path classes;
  private static ClassLoader loader;
  private static List<String> schemas;
  private static CodeGeneratorResponse response;

  @BeforeAll
  static void generateCompileAndLoad() throws Exception {
    response =
        new CodeGenerator()
            .generate(
                GraphQlFixtures.request(
                    "graphql=on,avro=off",
                    List.of(GraphQlFixtures.SHOP_FILE, GraphQlFixtures.OTHER_FILE),
                    GraphQlFixtures.shop(),
                    GraphQlFixtures.otherFile()));
    schemas =
        response.getFileList().stream()
            .filter(f -> f.getName().endsWith(".graphqls"))
            .map(CodeGeneratorResponse.File::getContent)
            .toList();

    List<JavaFileObject> units = new ArrayList<>();
    for (CodeGeneratorResponse.File f : response.getFileList()) {
      if (f.getName().endsWith(".java")) {
        units.add(source(f.getName(), f.getContent()));
      }
    }
    units.add(source("e2e/Driver.java", DRIVER));

    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not a JRE) is required for this test");
    var diagnostics = new DiagnosticCollector<JavaFileObject>();
    var fileManager = compiler.getStandardFileManager(diagnostics, null, null);
    fileManager.setLocation(
        StandardLocation.CLASS_PATH,
        Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(File::new)
            .toList());
    classes = Files.createTempDirectory("recordbuf-graphql-e2e");
    boolean ok =
        compiler
            .getTask(
                null,
                fileManager,
                diagnostics,
                List.of("-d", classes.toString(), "-proc:none", "-Xlint:all", "-Xlint:-processing"),
                null,
                units)
            .call();
    assertTrue(ok, "the generated sources must compile:\n" + diagnostics.getDiagnostics());
    assertTrue(
        diagnostics.getDiagnostics().stream().noneMatch(d -> d.getKind() == Kind.WARNING),
        "the generated sources must compile without warnings:\n" + diagnostics.getDiagnostics());
    loader =
        new URLClassLoader(
            new URL[] {classes.toUri().toURL()}, GraphQlWiringExecutionTest.class.getClassLoader());
  }

  @AfterAll
  static void closeLoader() throws IOException {
    if (loader instanceof URLClassLoader closeable) {
      closeable.close();
    }
  }

  private static JavaFileObject source(String path, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> execute(String query) throws Exception {
    try {
      return (Map<String, Object>)
          loader
              .loadClass("e2e.Driver")
              .getMethod("execute", String.class, List.class)
              .invoke(null, query, schemas);
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof Exception cause) {
        throw cause;
      }
      throw e;
    }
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

  private static final String PET_QUERY =
      """
      { pets {
          id displayName status addedAt tags priceCents nickname
          kind {
            __typename
            ... on Dog { breed }
            ... on Cat { indoor }
            ... on Bird { species }
            ... on PetKindSku { sku: value }
            ... on PetKindCondition { condition: value }
            ... on Badge { label }
          }
      } }
      """;

  private static final String SPECIMEN_QUERY =
      """
      { specimens { legs avatar rating mask extra scores lifespan labels } }
      """;

  // --- the compiled output ---

  @Test
  void theGeneratedSourcesCompileWithoutWarnings() throws Exception {
    assertNotNull(loader.loadClass("shop.ShopGraphQlWiring"));
  }

  // --- AE1: unions ---

  @Test
  void aUnionResolvesIdentityMessagesWrappedScalarsEnumsAndUnwrappedMessages() throws Exception {
    Map<String, Object> result = execute(PET_QUERY);

    assertEquals(null, result.get("errors"), String.valueOf(result));
    Object data = result.get("data");
    assertEquals(Map.of("__typename", "Dog", "breed", "lab"), at(data, "pets", 0, "kind"));
    assertEquals(Map.of("__typename", "Cat", "indoor", true), at(data, "pets", 1, "kind"));
    assertEquals(Map.of("__typename", "Bird", "species", "parrot"), at(data, "pets", 2, "kind"));
    assertEquals(Map.of("__typename", "PetKindSku", "sku", "SKU-1"), at(data, "pets", 3, "kind"));
    assertEquals(
        Map.of("__typename", "PetKindCondition", "condition", "PET_STATUS_AVAILABLE"),
        at(data, "pets", 4, "kind"));
    assertEquals(Map.of("__typename", "Badge", "label", "gold"), at(data, "pets", 5, "kind"));
    assertEquals(null, at(data, "pets", 6, "kind"));
  }

  // --- leaves (KTD7) ---

  @Test
  void leavesRenderTheWayTheJacksonSurfaceRendersThem() throws Exception {
    Map<String, Object> result = execute(PET_QUERY);

    Object rex = at(result.get("data"), "pets", 0);
    assertEquals("00000000-0000-0000-0000-000000000001", at(rex, "id"));
    assertEquals("Rex", at(rex, "displayName"));
    assertEquals("PET_STATUS_AVAILABLE", at(rex, "status"));
    assertEquals("1970-01-01T00:00:00Z", at(rex, "addedAt"));
    assertEquals(List.of("a", "b"), at(rex, "tags"));
    assertEquals(
        Long.MIN_VALUE, ((Number) Objects.requireNonNull(at(rex, "priceCents"))).longValue());
    assertEquals("rexy", at(rex, "nickname"));
  }

  @Test
  void bytesMasksDurationsAndDynamicValuesRenderAsJackson() throws Exception {
    Map<String, Object> result = execute(SPECIMEN_QUERY);

    assertEquals(null, result.get("errors"), String.valueOf(result));
    Object full = at(result.get("data"), "specimens", 0);
    assertEquals(-1, at(full, "legs"));
    assertEquals("AAF/gP8=", at(full, "avatar"));
    assertEquals(5, at(full, "rating"));
    assertEquals(List.of("user.displayName"), at(full, "mask"));
    assertEquals(Map.of("k", 1), at(full, "extra"));
    assertEquals(List.of(1.5), at(full, "scores"));
    assertEquals("PT-3.5S", at(full, "lifespan"));
    assertEquals(List.of("x"), at(full, "labels"));
  }

  @Test
  void anUnsetEnumAndAnUnsetOptionalRenderAsTheirDefaults() throws Exception {
    Map<String, Object> result = execute(PET_QUERY);

    Object tom = at(result.get("data"), "pets", 1);
    assertEquals("PET_STATUS_UNSPECIFIED", at(tom, "status"));
    assertEquals(null, at(tom, "nickname"));
  }

  @Test
  void anUnsetWrapperAndDynamicValueRenderAsNull() throws Exception {
    Map<String, Object> result = execute(SPECIMEN_QUERY);

    Object empty = at(result.get("data"), "specimens", 1);
    assertEquals(null, at(empty, "rating"));
    assertEquals(null, at(empty, "extra"));
    assertEquals(List.of(), at(empty, "scores"));
  }

  // --- maps, edges (AE2), stubs (AE6) ---

  @Test
  void edgesBatchIntoOneLoaderCallAndAMissingIdIsNullPlusAnError() throws Exception {
    Class<?> driver = loader.loadClass("e2e.Driver");
    @SuppressWarnings("unchecked")
    List<?> batches = (List<?>) driver.getField("BATCHES").get(null);
    batches.clear();

    Map<String, Object> result =
        execute("{ orders { petIds pets { displayName } customer { id } } }");

    assertEquals(1, batches.size(), batches.toString());
    assertEquals(3, ((Collection<?>) batches.get(0)).size());
    Object data = result.get("data");
    assertEquals(
        List.of("Rex", "Tom"),
        List.of(
            at(data, "orders", 0, "pets", 0, "displayName"),
            at(data, "orders", 0, "pets", 1, "displayName")));
    assertEquals("Tom", at(data, "orders", 1, "pets", 0, "displayName"));
    assertEquals(null, at(data, "orders", 1, "pets", 1));
    List<?> errors = (List<?>) Objects.requireNonNull(result.get("errors"));
    assertEquals(1, errors.size(), String.valueOf(errors));
    String message = (String) Objects.requireNonNull(at(errors, 0, "message"));
    assertTrue(message.contains("00000000-0000-0000-0000-00000000000f"), message);
    assertEquals(List.of("orders", 1, "pets", 1), at(errors, 0, "path"));
  }

  @Test
  void aStubEdgeIsBuiltFromTheIdWithoutALoader() throws Exception {
    Map<String, Object> result = execute("{ orders { customer { id } } }");

    assertEquals(null, result.get("errors"), String.valueOf(result));
    assertEquals("c1", at(result.get("data"), "orders", 0, "customer", "id"));
    assertEquals("c2", at(result.get("data"), "orders", 1, "customer", "id"));
  }

  @Test
  void aMapIsServedAsEntryObjects() throws Exception {
    Map<String, Object> result =
        execute("{ orders { attributes { key value } cats { key value { indoor } } } }");

    assertEquals(null, result.get("errors"), String.valueOf(result));
    Object data = result.get("data");
    assertEquals(Map.of("key", "k", "value", "v"), at(data, "orders", 0, "attributes", 0));
    assertEquals(
        Map.of("key", "c", "value", Map.of("indoor", true)), at(data, "orders", 0, "cats", 0));
    assertEquals(List.of(), at(data, "orders", 1, "attributes"));
  }

  // --- entities ---

  @Test
  void theWiringServesOneEntityHandlerPerEntityMessage() throws Exception {
    GraphQlFileWiring shop =
        (GraphQlFileWiring)
            loader.loadClass("shop.ShopGraphQlWiring").getConstructor().newInstance();
    GraphQlFileWiring other =
        (GraphQlFileWiring)
            loader.loadClass("other.OtherGraphQlWiring").getConstructor().newInstance();

    Map<String, EntityHandler<?>> entities = shop.entities();

    assertEquals(Set.of("Pet", "Order", "Customer"), entities.keySet());
    assertEquals("shop.Pet", Objects.requireNonNull(entities.get("Pet")).recordClass().getName());
    assertEquals("id", Objects.requireNonNull(entities.get("Pet")).keyField());
    assertEquals(
        "shop.Customer", Objects.requireNonNull(entities.get("Customer")).recordClass().getName());
    assertTrue(other.entities().isEmpty());
  }
}
