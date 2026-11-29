package bijnagte.recordbuf.graphql;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import graphql.execution.ResultPath;
import graphql.schema.DataFetchingEnvironment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.dataloader.DataLoader;
import org.jspecify.annotations.Nullable;

/**
 * The lookups behind generated edge fields and entity resolution. Each goes through the {@link
 * DataLoader} registered under the referenced record's class name (see {@link DataLoaders}), or
 * under an explicit loader name for an edge that overrides the target's key, so every lookup in one
 * request batches into a single call of the app's batch loader.
 *
 * <p>An id the loader does not return resolves to {@code null} and adds a {@link GraphQLError}
 * naming the record type and the id. The result is a {@link DataFetcherResult}, so graphql-java
 * attaches the error to the field's path.
 */
public final class Edges {

  private Edges() {}

  /**
   * Loads one record by id (a to-one edge).
   *
   * @param env the fetcher's environment
   * @param type the referenced record class, which names the loader
   * @param id the id to load; {@code null} (an absent optional id) resolves to {@code null} without
   *     an error
   * @param <T> the record type
   * @return the record, or {@code null} plus an error when the loader returned nothing for {@code
   *     id}
   * @throws IllegalStateException when no loader is registered for {@code type}
   */
  public static <T> CompletableFuture<DataFetcherResult<@Nullable T>> loadOne(
      DataFetchingEnvironment env, Class<T> type, @Nullable Object id) {
    return loadOne(env, type, id, DataLoaders.name(type), env.getExecutionStepInfo().getPath());
  }

  /**
   * Loads one record by id through the loader registered under {@code loaderName} (a to-one edge
   * whose {@code recordbuf.ref} overrides the target's key; see {@link DataLoaders#name(Class,
   * String)}).
   *
   * @param env the fetcher's environment
   * @param type the referenced record class
   * @param id the id to load; {@code null} resolves to {@code null} without an error
   * @param loaderName the name the loader is registered under
   * @param <T> the record type
   * @return the record, or {@code null} plus an error when the loader returned nothing for {@code
   *     id}
   * @throws IllegalStateException when no loader is registered under {@code loaderName}
   */
  public static <T> CompletableFuture<DataFetcherResult<@Nullable T>> loadOne(
      DataFetchingEnvironment env, Class<T> type, @Nullable Object id, String loaderName) {
    return loadOne(env, type, id, loaderName, env.getExecutionStepInfo().getPath());
  }

  /**
   * Loads many records by id (a to-many edge). The result keeps the order of {@code ids}; an id the
   * loader did not return is a {@code null} element with one error naming it.
   *
   * @param env the fetcher's environment
   * @param type the referenced record class, which names the loader
   * @param ids the ids to load, in the order of the result
   * @param <T> the record type
   * @return the records in id order, with {@code null} for each missing id
   * @throws IllegalStateException when no loader is registered for {@code type}
   */
  public static <T> CompletableFuture<DataFetcherResult<List<@Nullable T>>> loadMany(
      DataFetchingEnvironment env, Class<T> type, List<?> ids) {
    return loadMany(env, type, ids, DataLoaders.name(type));
  }

  /**
   * Loads many records by id through the loader registered under {@code loaderName} (a to-many edge
   * whose {@code recordbuf.ref} overrides the target's key; see {@link DataLoaders#name(Class,
   * String)}). The result is shaped as in {@link #loadMany(DataFetchingEnvironment, Class, List)}.
   *
   * @param env the fetcher's environment
   * @param type the referenced record class
   * @param ids the ids to load, in the order of the result
   * @param loaderName the name the loader is registered under
   * @param <T> the record type
   * @return the records in id order, with {@code null} for each missing id
   * @throws IllegalStateException when no loader is registered under {@code loaderName}
   */
  public static <T> CompletableFuture<DataFetcherResult<List<@Nullable T>>> loadMany(
      DataFetchingEnvironment env, Class<T> type, List<?> ids, String loaderName) {
    DataLoader<Object, @Nullable T> loader = loader(env, type, loaderName);
    ResultPath path = env.getExecutionStepInfo().getPath();
    return loader
        .loadMany(new ArrayList<Object>(ids))
        .thenApply(found -> {
          List<GraphQLError> errors = new ArrayList<>();
          List<@Nullable T> elements = new ArrayList<>(found.size());
          for (int i = 0; i < found.size(); i++) {
            @Nullable T entity = found.get(i);
            if (entity == null) {
              errors.add(missing(env, type, ids.get(i), path.segment(i)));
            }
            elements.add(entity);
          }
          return DataFetcherResult.<List<@Nullable T>>newResult(elements).errors(errors).build();
        });
  }

  /**
   * The to-one lookup with an explicit loader and error path (an entity representation has its own
   * path).
   */
  static <T> CompletableFuture<DataFetcherResult<@Nullable T>> loadOne(
      DataFetchingEnvironment env,
      Class<T> type,
      @Nullable Object id,
      String loaderName,
      ResultPath path) {
    if (id == null) {
      return CompletableFuture.completedFuture(DataFetcherResult.<@Nullable T>newResult().build());
    }
    DataLoader<Object, @Nullable T> loader = loader(env, type, loaderName);
    return loader
        .load(id)
        .thenApply(entity ->
            entity == null
                ? DataFetcherResult.<@Nullable T>newResult()
                    .error(missing(env, type, id, path))
                    .build()
                : DataFetcherResult.<@Nullable T>newResult(entity).build());
  }

  private static <T> DataLoader<Object, @Nullable T> loader(
      DataFetchingEnvironment env, Class<T> type, String loaderName) {
    DataLoader<Object, @Nullable T> loader = env.getDataLoader(loaderName);
    if (loader == null) {
      String keyPrefix = type.getName() + "#";
      String registration =
          loaderName.startsWith(keyPrefix)
              ? type.getSimpleName()
                  + ".class, \""
                  + loaderName.substring(keyPrefix.length())
                  + "\", loader"
              : type.getSimpleName() + ".class, loader";
      throw new IllegalStateException(
          "no DataLoader is registered under \""
              + loaderName
              + "\" for "
              + type.getSimpleName()
              + "; register one with DataLoaders.register(registry, "
              + registration
              + ")");
    }
    return loader;
  }

  private static GraphQLError missing(
      DataFetchingEnvironment env, Class<?> type, @Nullable Object id, ResultPath path) {
    return GraphqlErrorBuilder.newError(env)
        .message("No %s found for id %s", type.getSimpleName(), id)
        .path(path)
        .build();
  }
}
