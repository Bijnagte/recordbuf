package bijnagte.recordbuf.graphql;

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.dataloader.DataLoaderRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Test helpers: build a registry from the shared resources plus SDL text, and run a query. */
final class TestGraphQl {

  private static final JsonMapper JSON = new JsonMapper();

  private TestGraphQl() {}

  /** The shared scalars plus {@code sdl}. */
  static TypeDefinitionRegistry registry(String sdl) {
    TypeDefinitionRegistry registry = new SchemaParser().parse(sdl);
    try (Reader scalars =
        new InputStreamReader(RecordbufGraphQl.scalarsSchemaStream(), StandardCharsets.UTF_8)) {
      registry.merge(new SchemaParser().parse(scalars));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return registry;
  }

  /** A schema over {@code sdl} wired with the shared scalars and {@code fileWirings}. */
  static GraphQLSchema schema(String sdl, GraphQlFileWiring... fileWirings) {
    RuntimeWiring wiring =
        RecordbufGraphQl.configure(RuntimeWiring.newRuntimeWiring(), fileWirings).build();
    return new SchemaGenerator().makeExecutableSchema(registry(sdl), wiring);
  }

  static ExecutionResult execute(GraphQLSchema schema, DataLoaderRegistry loaders, String query) {
    return GraphQL.newGraphQL(schema)
        .build()
        .execute(
            ExecutionInput.newExecutionInput().query(query).dataLoaderRegistry(loaders).build());
  }

  /** The data of {@code result} as a JSON tree, for JSON-pointer navigation and typed asserts. */
  static JsonNode data(ExecutionResult result) {
    Object data = result.getData();
    return JSON.valueToTree(data);
  }

  /** {@code text} parsed as a JSON tree, the expected side of an assertion over {@link #data}. */
  static JsonNode json(String text) {
    return JSON.readTree(text);
  }
}
