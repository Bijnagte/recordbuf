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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.dataloader.DataLoaderRegistry;
import org.jspecify.annotations.Nullable;

/** Test helpers: build a registry from the shared resources plus SDL text, and run a query. */
final class TestGraphQl {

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

  /** Walks {@code root} by map keys and list indexes. */
  static @Nullable Object at(@Nullable Object root, Object... path) {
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
}
