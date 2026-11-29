package bijnagte.recordbuf.fixture.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.graphql.GraphQlSchemas.SchemaFile;
import graphql.ExecutionResult;
import graphql.schema.GraphQLSchema;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.dataloader.DataLoaderRegistry;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * R19/R20 (GraphQL bridge, U5): every {@code .graphqls} file the fixtures generate (the vendored
 * conformance proto's included) builds an executable schema with its generated wiring, the schemas
 * of the files it depends on and the runtime scalars. The wiring classes compiling at all is the
 * NullAway / Error Prone / Checkstyle / {@code -Werror} half of R19.
 */
class GraphQlSchemaBuildTest {

  private static final Map<String, SchemaFile> FILES = GraphQlSchemas.generatedFiles();

  private static final String CONFORMANCE =
      "graphql/com/google/protobuf_test_messages/proto3/rec/test_messages_proto3.graphqls";

  @Test
  void everyFixtureFileWithTheBridgeOnIsGenerated() {
    assertTrue(FILES.size() > 40, "generated schema files: " + FILES.keySet());
    assertTrue(FILES.containsKey(CONFORMANCE), "the vendored conformance proto: " + FILES.keySet());
    assertTrue(
        FILES.containsKey(
            "graphql/bijnagte/recordbuf/fixture/graphqledges/rec/graphql_edges.graphqls"));
  }

  @Test
  void aFileThatOptsOutOfTheBridgeHasNoSchemaAndNoWiring() {
    assertTrue(
        FILES.keySet().stream().noneMatch(name -> name.contains("/jackson/off/")),
        "jackson_off.proto sets (recordbuf.graphql) = false");
    assertThrows(
        ClassNotFoundException.class,
        () -> Class.forName("bijnagte.recordbuf.fixture.jackson.off.rec.JacksonOffGraphQlWiring"));
  }

  @TestFactory
  Stream<DynamicTest> everyGeneratedFileBuildsAnExecutableSchemaWithItsWiring() {
    return FILES.values().stream()
        .map(file ->
            DynamicTest.dynamicTest(
                file.resource(),
                () -> {
                  GraphQLSchema schema = GraphQlSchemas.build(file, FILES);

                  ExecutionResult result =
                      GraphQlSchemas.execute(
                          schema, new DataLoaderRegistry(), "{ ping __schema { types { name } } }");
                  assertTrue(
                      result.getErrors().isEmpty(), file.resource() + ": " + result.getErrors());
                  assertNotNull(
                      schema.getType(file.definedTypes().iterator().next()), file.resource());
                }));
  }

  @Test
  void aCrossFileTypeComesFromTheDependencyFile() {
    SchemaFile edges =
        FILES.get("graphql/bijnagte/recordbuf/fixture/graphqledges/rec/graphql_edges.graphqls");

    var closure = GraphQlSchemas.withDependencies(edges, FILES);

    assertEquals(
        List.of(
            "graphql/bijnagte/recordbuf/fixture/graphqledges/rec/graphql_edges.graphqls",
            "graphql/bijnagte/recordbuf/fixture/graphqledges/parts/rec/graphql_edges_parts.graphqls"),
        closure.stream().map(SchemaFile::resource).toList());
  }

  @Test
  void aMissingWiringFailsNamingTheSchemaFile() {
    SchemaFile orphan =
        SchemaFile.of("graphql/no/such/pkg/ghost.graphqls", "type Ghost { name: String! }");

    IllegalStateException failure =
        assertThrows(IllegalStateException.class, () -> GraphQlSchemas.wiringOf(orphan));

    assertTrue(
        failure.getMessage().contains("graphql/no/such/pkg/ghost.graphqls"), failure.getMessage());
    assertTrue(
        failure.getMessage().contains("no.such.pkg.GhostGraphQlWiring"), failure.getMessage());
    assertFalse(failure.getMessage().isEmpty());
  }
}
