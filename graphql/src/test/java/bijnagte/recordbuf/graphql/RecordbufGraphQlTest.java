package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.json.DynamicWkt;
import bijnagte.recordbuf.runtime.Bytes;
import graphql.ExecutionResult;
import graphql.language.DirectiveDefinition;
import graphql.language.DirectiveLocation;
import graphql.language.ScalarTypeDefinition;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.Test;

class RecordbufGraphQlTest {

  private static final String SDL =
      """
      type Query { sample: Sample! }
      type Sample { big: Long! at: DateTime! span: Duration! data: Bytes! extra: JSON }
      """;

  private static String text(URL url) throws IOException {
    try (InputStream in = url.openStream()) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void configureAppliesTheSharedScalarsAndTheFileWiring() {
    GraphQlFileWiring wiring =
        builder ->
            builder
                .type("Query", type -> type.dataFetcher("sample", env -> new Object()))
                .type(
                    "Sample",
                    type ->
                        type.dataFetcher("big", env -> Long.MIN_VALUE)
                            .dataFetcher("at", env -> Instant.EPOCH)
                            .dataFetcher("span", env -> Duration.ofMillis(-3500))
                            .dataFetcher(
                                "data",
                                env -> Bytes.of(new byte[] {0, 1, 127, (byte) 128, (byte) 255}))
                            .dataFetcher(
                                "extra",
                                env -> DynamicWkt.MAPPER.createObjectNode().put("k", "v")));

    ExecutionResult result =
        TestGraphQl.execute(
            TestGraphQl.schema(SDL, wiring),
            new DataLoaderRegistry(),
            "{ sample { big at span data extra } }");

    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    assertEquals(
        TestGraphQl.json(
            """
            {"big":-9223372036854775808,"at":"1970-01-01T00:00:00Z","span":"PT-3.5S",\
            "data":"AAF/gP8=","extra":{"k":"v"}}
            """),
        TestGraphQl.data(result).at("/sample"));
  }

  @Test
  void scalarsResourceDeclaresExactlyTheRuntimeScalars() throws IOException {
    TypeDefinitionRegistry registry =
        new SchemaParser().parse(text(RecordbufGraphQl.scalarsSchemaUrl()));

    Set<String> declared =
        registry.scalars().values().stream()
            .map(ScalarTypeDefinition::getName)
            .filter(name -> !Set.of("Int", "Float", "String", "Boolean", "ID").contains(name))
            .collect(Collectors.toSet());
    assertEquals(
        Set.of(
            "Long",
            "DateTime",
            "Duration",
            "Bytes",
            "JSON",
            "Date",
            "LocalTime",
            "LocalDateTime",
            "DecimalString",
            "IntegerString"),
        declared);
  }

  @Test
  void scalarsResourceDeclaresTheMapEntryDirectiveForInputObjects() throws IOException {
    TypeDefinitionRegistry registry =
        new SchemaParser().parse(text(RecordbufGraphQl.scalarsSchemaUrl()));

    DirectiveDefinition directive =
        registry.getDirectiveDefinition("recordbufMapEntry").orElseThrow();

    assertEquals(
        Set.of("INPUT_OBJECT"),
        directive.getDirectiveLocations().stream()
            .map(DirectiveLocation::getName)
            .collect(Collectors.toSet()));
  }

  @Test
  void schemaStreamsMatchTheUrls() throws IOException {
    try (InputStream scalars = RecordbufGraphQl.scalarsSchemaStream();
        InputStream federation = RecordbufGraphQl.federationSchemaStream()) {
      assertEquals(
          text(RecordbufGraphQl.scalarsSchemaUrl()),
          new String(scalars.readAllBytes(), StandardCharsets.UTF_8));
      assertEquals(
          text(RecordbufGraphQl.federationSchemaUrl()),
          new String(federation.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  @Test
  void federationResourceLinksFederationV25WithKey() throws IOException {
    String federation = text(RecordbufGraphQl.federationSchemaUrl());

    assertNotNull(federation);
    assertTrue(federation.contains("https://specs.apollo.dev/federation/v2.5"), federation);
    assertTrue(federation.contains("@key"), federation);
  }

  @Test
  void mergingEntitiesRejectsATypeWiredTwice() {
    GraphQlFileWiring first = new EntityWiring("Pet", String.class);
    GraphQlFileWiring second = new EntityWiring("Pet", Integer.class);

    assertThrows(IllegalArgumentException.class, () -> Entities.merge(first, second));
  }

  @Test
  void mergingEntitiesRejectsARecordClassSharedByTwoTypes() {
    GraphQlFileWiring first = new EntityWiring("Pet", String.class);
    GraphQlFileWiring second = new EntityWiring("Animal", String.class);

    assertThrows(IllegalArgumentException.class, () -> Entities.merge(first, second));
  }

  @Test
  void mergingEntitiesCombinesDistinctTypes() {
    Map<String, EntityHandler<?>> merged =
        Entities.merge(
            new EntityWiring("Pet", String.class), new EntityWiring("Order", Integer.class));

    assertEquals(Set.of("Pet", "Order"), merged.keySet());
  }

  /** A file wiring that only declares one entity handler. */
  private record EntityWiring(String typeName, Class<?> recordClass) implements GraphQlFileWiring {
    @Override
    public void configure(RuntimeWiring.Builder wiring) {}

    @Override
    public Map<String, EntityHandler<?>> entities() {
      return Map.of(typeName, EntityHandler.loaded(recordClass, "id", String.class));
    }
  }
}
