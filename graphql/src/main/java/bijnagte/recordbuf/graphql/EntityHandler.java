package bijnagte.recordbuf.graphql;

import bijnagte.recordbuf.runtime.format.FormatRegistry;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import graphql.execution.ResultPath;
import graphql.schema.DataFetchingEnvironment;
import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Answers the router's entity lookups for one federation entity type. The generated wiring maps
 * each entity's GraphQL type name to a handler (see {@link GraphQlFileWiring#entities()}), and
 * {@link RecordbufGraphQl#federated} merges them into the one {@code _entities} fetcher.
 *
 * <p>A handler turns the key value of a representation (a string or a number) into the key's Java
 * type, then either looks the record up through the same {@link DataLoaders batch loader} edges to
 * that type use ({@link #loaded}), or builds a key-only stub without a loader ({@link #stub}).
 *
 * @param <T> the entity's record type
 */
public final class EntityHandler<T> {

  private final Class<T> recordClass;
  private final String keyField;
  private final Function<Object, Object> keyParser;
  private final @Nullable Function<Object, T> stubFactory;

  private EntityHandler(
      Class<T> recordClass,
      String keyField,
      Function<Object, Object> keyParser,
      @Nullable Function<Object, T> stubFactory) {
    this.recordClass = recordClass;
    this.keyField = keyField;
    this.keyParser = keyParser;
    this.stubFactory = stubFactory;
  }

  /**
   * Creates a handler that resolves its entity through the batch loader registered for {@code
   * recordClass}.
   *
   * @param recordClass the entity's record class, which names the loader
   * @param keyField the GraphQL name of the key field, as it appears in a representation
   * @param keyType the key's Java type: {@code String}, a boxed number or {@code Boolean}, or a
   *     type with a registered {@link bijnagte.recordbuf.runtime.format.Format}
   * @param <T> the record type
   * @param <K> the key type
   * @return the handler
   */
  public static <T, K> EntityHandler<T> loaded(
      Class<T> recordClass, String keyField, Class<K> keyType) {
    return new EntityHandler<>(recordClass, keyField, keyParser(keyType), null);
  }

  /**
   * Creates a handler for a stub: an entity owned by another subgraph, built from its key alone
   * without touching a loader.
   *
   * @param recordClass the stub's record class
   * @param keyField the GraphQL name of the key field, as it appears in a representation
   * @param keyType the key's Java type, as for {@link #loaded}
   * @param stubFactory builds the stub from the parsed key
   * @param <T> the record type
   * @param <K> the key type
   * @return the handler
   */
  public static <T, K> EntityHandler<T> stub(
      Class<T> recordClass, String keyField, Class<K> keyType, Function<K, T> stubFactory) {
    return new EntityHandler<>(
        recordClass, keyField, keyParser(keyType), key -> stubFactory.apply(keyType.cast(key)));
  }

  /**
   * Returns the entity's record class.
   *
   * @return the record class
   */
  public Class<T> recordClass() {
    return recordClass;
  }

  /**
   * Returns the GraphQL name of the key field.
   *
   * @return the key field's name
   */
  public String keyField() {
    return keyField;
  }

  /**
   * Parses the key value of a representation into the key's Java type.
   *
   * @param value the representation's key value: a string or a number
   * @return the parsed key
   * @throws IllegalArgumentException when the value is not a valid key
   */
  Object parseKey(Object value) {
    return keyParser.apply(value);
  }

  /** Resolves one representation: a record, or null plus an error at {@code path}. */
  CompletableFuture<DataFetcherResult<@Nullable T>> resolve(
      DataFetchingEnvironment env, Map<String, Object> representation, ResultPath path) {
    Object raw = representation.get(keyField);
    if (raw == null) {
      return failed(
          env,
          path,
          "Representation of " + recordClass.getSimpleName() + " has no key field " + keyField);
    }
    Object key;
    try {
      key = parseKey(raw);
    } catch (RuntimeException e) {
      return failed(
          env,
          path,
          "Invalid " + keyField + " for " + recordClass.getSimpleName() + ": " + e.getMessage());
    }
    if (stubFactory != null) {
      return CompletableFuture.completedFuture(
          DataFetcherResult.<@Nullable T>newResult(stubFactory.apply(key)).build());
    }
    return Edges.loadOne(env, recordClass, key, DataLoaders.name(recordClass), path);
  }

  private CompletableFuture<DataFetcherResult<@Nullable T>> failed(
      DataFetchingEnvironment env, ResultPath path, String message) {
    GraphQLError error =
        GraphqlErrorBuilder.newError(env).message("%s", message).path(path).build();
    return CompletableFuture.completedFuture(
        DataFetcherResult.<@Nullable T>newResult().error(error).build());
  }

  /**
   * Picks the parser for a key type once, when the handler is built. The format registry is still
   * consulted per call, so a user format registered after the wiring is built is found.
   */
  private static Function<Object, Object> keyParser(Class<?> type) {
    return switch (type.getName()) {
      case "java.lang.String" -> Object::toString;
      case "java.lang.Integer" -> value -> decimal(value).intValueExact();
      case "java.lang.Long" -> value -> decimal(value).longValueExact();
      case "java.lang.Short" -> value -> decimal(value).shortValueExact();
      case "java.lang.Byte" -> value -> decimal(value).byteValueExact();
      case "java.lang.Double" ->
          value -> value instanceof Number n ? n.doubleValue() : Double.valueOf(value.toString());
      case "java.lang.Float" ->
          value -> value instanceof Number n ? n.floatValue() : Float.valueOf(value.toString());
      case "java.lang.Boolean" -> EntityHandler::bool;
      default -> value -> FormatRegistry.format(type).parse(value.toString());
    };
  }

  private static BigDecimal decimal(Object value) {
    if (value instanceof Number || value instanceof String) {
      return new BigDecimal(value.toString().trim());
    }
    throw new IllegalArgumentException("not a number: " + value);
  }

  private static Boolean bool(Object value) {
    if (value instanceof Boolean b) {
      return b;
    }
    if ("true".equals(value)) {
      return Boolean.TRUE;
    }
    if ("false".equals(value)) {
      return Boolean.FALSE;
    }
    throw new IllegalArgumentException("not a boolean: " + value);
  }
}
