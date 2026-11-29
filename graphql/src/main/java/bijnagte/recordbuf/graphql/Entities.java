package bijnagte.recordbuf.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import graphql.execution.ResultPath;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLObjectType;
import graphql.schema.TypeResolver;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/**
 * The merged federation entity plumbing: one {@code _entities} fetcher and one {@code _Entity} type
 * resolver over every file's {@link EntityHandler}. It touches no federation class, so it loads
 * without the federation library.
 */
final class Entities {

  private Entities() {}

  /** Merges the files' entity handlers, failing on a type name or record class claimed twice. */
  static Map<String, EntityHandler<?>> merge(GraphQlFileWiring... fileWirings) {
    Map<String, EntityHandler<?>> merged = new LinkedHashMap<>();
    Map<Class<?>, String> typeNameByClass = new HashMap<>();
    for (GraphQlFileWiring fileWiring : fileWirings) {
      for (Map.Entry<String, EntityHandler<?>> entry : fileWiring.entities().entrySet()) {
        String typeName = entry.getKey();
        Class<?> recordClass = entry.getValue().recordClass();
        if (merged.putIfAbsent(typeName, entry.getValue()) != null) {
          throw new IllegalArgumentException("entity type " + typeName + " is wired twice");
        }
        String other = typeNameByClass.putIfAbsent(recordClass, typeName);
        if (other != null) {
          throw new IllegalArgumentException(
              "record class "
                  + recordClass.getName()
                  + " is the entity of both "
                  + other
                  + " and "
                  + typeName);
        }
      }
    }
    return merged;
  }

  /** The {@code _entities} fetcher: resolves each representation through its type's handler. */
  static DataFetcher<CompletableFuture<DataFetcherResult<List<@Nullable Object>>>> fetcher(
      Map<String, EntityHandler<?>> handlers) {
    return env -> {
      List<Map<String, Object>> representations =
          Objects.requireNonNull(env.getArgument("representations"), "representations");
      ResultPath path = env.getExecutionStepInfo().getPath();
      List<CompletableFuture<DataFetcherResult<@Nullable Object>>> parts = new ArrayList<>();
      for (int i = 0; i < representations.size(); i++) {
        parts.add(resolve(env, handlers, representations.get(i), path.segment(i)));
      }
      return CompletableFuture.allOf(parts.toArray(CompletableFuture[]::new))
          .thenApply(done -> {
            List<@Nullable Object> entities = new ArrayList<>(parts.size());
            List<GraphQLError> errors = new ArrayList<>();
            for (CompletableFuture<DataFetcherResult<@Nullable Object>> part : parts) {
              DataFetcherResult<@Nullable Object> result = part.join();
              entities.add(result.getData());
              errors.addAll(result.getErrors());
            }
            return DataFetcherResult.<List<@Nullable Object>>newResult(entities)
                .errors(errors)
                .build();
          });
    };
  }

  /** The {@code _Entity} type resolver: maps a resolved record to its GraphQL type by class. */
  static TypeResolver resolver(Map<String, EntityHandler<?>> handlers) {
    Map<Class<?>, String> typeNameByClass = new HashMap<>();
    handlers.forEach((typeName, handler) -> typeNameByClass.put(handler.recordClass(), typeName));
    return env -> {
      Object entity = Objects.requireNonNull(env.getObject());
      String typeName = typeNameByClass.get(entity.getClass());
      return typeName == null ? null : (GraphQLObjectType) env.getSchema().getType(typeName);
    };
  }

  private static CompletableFuture<DataFetcherResult<@Nullable Object>> resolve(
      DataFetchingEnvironment env,
      Map<String, EntityHandler<?>> handlers,
      Map<String, Object> representation,
      ResultPath path) {
    Object typeName = representation.get("__typename");
    EntityHandler<?> handler = typeName instanceof String name ? handlers.get(name) : null;
    if (handler == null) {
      GraphQLError error =
          GraphqlErrorBuilder.newError(env)
              .message("Unknown entity type %s", typeName)
              .path(path)
              .build();
      return CompletableFuture.completedFuture(
          DataFetcherResult.<@Nullable Object>newResult().error(error).build());
    }
    return handler.resolve(env, representation, path).thenApply(result -> result.map(e -> e));
  }
}
