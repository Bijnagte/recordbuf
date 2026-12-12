package bijnagte.recordbuf.graphql;

import bijnagte.recordbuf.runtime.format.FormatRegistry;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import graphql.execution.ResultPath;
import graphql.schema.DataFetchingEnvironment;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Answers the router's entity lookups for one federation entity type. The generated wiring maps
 * each entity's GraphQL type name to a handler (see {@link GraphQlFileWiring#entities()}), and
 * {@link RecordbufGraphQl#federated} merges them into the one {@code _entities} fetcher.
 *
 * <p>A handler reads the key of a representation, then either looks the record up through the same
 * {@link DataLoaders batch loader} edges to that type use ({@link #loaded}, {@link #loadedByView}),
 * or builds a key-only stub without a loader ({@link #stub}, {@link #stubByView}). A scalar key is
 * one value (a string or a number) turned into the key's Java type. An id view key is the view's
 * leaves, converted with Jackson into the view record and normalized with its {@code toKey()}, so
 * it equals the key the loader maps.
 *
 * @param <T> the entity's record type
 */
public final class EntityHandler<T> {

  /** Reads the key of a representation that holds every key field. */
  @FunctionalInterface
  private interface KeyReader {
    Object read(Map<String, Object> representation);
  }

  private final Class<T> recordClass;
  private final List<String> keyFields;
  private final KeyReader keyReader;
  private final @Nullable Function<Object, T> stubFactory;

  private EntityHandler(
      Class<T> recordClass,
      List<String> keyFields,
      KeyReader keyReader,
      @Nullable Function<Object, T> stubFactory) {
    this.recordClass = recordClass;
    this.keyFields = List.copyOf(keyFields);
    this.keyReader = keyReader;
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
    return new EntityHandler<>(
        recordClass, List.of(keyField), scalarReader(keyField, keyType), null);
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
        recordClass,
        List.of(keyField),
        scalarReader(keyField, keyType),
        key -> stubFactory.apply(keyType.cast(key)));
  }

  /**
   * Creates a handler for an entity keyed by an id view, resolved through the batch loader
   * registered for {@code recordClass}. The loader's keys are id view records with empty carriers.
   *
   * @param recordClass the entity's record class, which names the loader
   * @param keyFields the GraphQL names of the id view's leaves, as they appear in a representation
   *     and in the entity's {@code @key(fields:)}
   * @param viewType the id view's record class; the representation's key fields are converted into
   *     it with Jackson, as its flat JSON
   * @param toKey the view's {@code toKey()}, which drops its unknown fields and JSON extras
   * @param <T> the record type
   * @param <K> the id view type
   * @return the handler
   * @throws IllegalArgumentException when {@code keyFields} is empty
   */
  public static <T, K> EntityHandler<T> loadedByView(
      Class<T> recordClass, List<String> keyFields, Class<K> viewType, UnaryOperator<K> toKey) {
    return new EntityHandler<>(
        recordClass, keyFields, viewReader(keyFields, viewType, toKey), null);
  }

  /**
   * Creates a handler for a stub keyed by an id view: an entity owned by another subgraph, built
   * from the id view the representation converts to, without touching a loader.
   *
   * @param recordClass the stub's record class
   * @param keyFields the GraphQL names of the id view's leaves, as for {@link #loadedByView}
   * @param viewType the id view's record class, as for {@link #loadedByView}
   * @param toKey the view's {@code toKey()}
   * @param stubFactory builds the stub from the id view
   * @param <T> the record type
   * @param <K> the id view type
   * @return the handler
   * @throws IllegalArgumentException when {@code keyFields} is empty
   */
  public static <T, K> EntityHandler<T> stubByView(
      Class<T> recordClass,
      List<String> keyFields,
      Class<K> viewType,
      UnaryOperator<K> toKey,
      Function<K, T> stubFactory) {
    return new EntityHandler<>(
        recordClass,
        keyFields,
        viewReader(keyFields, viewType, toKey),
        key -> stubFactory.apply(viewType.cast(key)));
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
   * Returns the GraphQL name of the key field. For a handler keyed by an id view it is the names of
   * the view's leaves joined by spaces, as in the entity's {@code @key(fields:)}: a key selection,
   * not a representation member. A reader of a representation must use {@link #keyFields()}.
   *
   * @return the key field's name
   */
  public String keyField() {
    return String.join(" ", keyFields);
  }

  /**
   * Returns the GraphQL names of the key's fields: the one key field, or the leaves of the id view.
   *
   * @return the key's fields, in {@code @key(fields:)} order
   */
  public List<String> keyFields() {
    return keyFields;
  }

  /**
   * Reads the key of a representation into the key's Java type: the one key field parsed, or the id
   * view's leaves converted into the view and normalized.
   *
   * @param representation the representation, holding every one of {@link #keyFields()}
   * @return the key
   * @throws RuntimeException when a key field is missing or not a valid key value
   */
  Object readKey(Map<String, Object> representation) {
    return keyReader.read(representation);
  }

  /** Resolves one representation: a record, or null plus an error at {@code path}. */
  CompletableFuture<DataFetcherResult<@Nullable T>> resolve(
      DataFetchingEnvironment env, Map<String, Object> representation, ResultPath path) {
    for (String keyField : keyFields) {
      if (representation.get(keyField) == null) {
        return failed(
            env,
            path,
            "Representation of " + recordClass.getSimpleName() + " has no key field " + keyField);
      }
    }
    Object key;
    try {
      key = readKey(representation);
    } catch (RuntimeException e) {
      return failed(
          env,
          path,
          "Invalid " + keyField() + " for " + recordClass.getSimpleName() + ": " + e.getMessage());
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

  /** Reads the one scalar key field of a representation into {@code keyType}. */
  private static KeyReader scalarReader(String keyField, Class<?> keyType) {
    Function<Object, Object> parser = keyParser(keyType);
    return representation ->
        parser.apply(Objects.requireNonNull(representation.get(keyField), keyField));
  }

  /**
   * Reads the leaves of an id view from a representation: converts them into {@code viewType} and
   * normalizes the result with {@code toKey}. Only the key fields are converted, so the other
   * members of the representation ({@code __typename}, fields a {@code @requires} adds) are not the
   * view's.
   */
  private static <K> KeyReader viewReader(
      List<String> keyFields, Class<K> viewType, UnaryOperator<K> toKey) {
    if (keyFields.isEmpty()) {
      throw new IllegalArgumentException("an id view key needs at least one key field");
    }
    List<String> fields = List.copyOf(keyFields);
    return representation -> {
      Map<String, Object> leaves = new LinkedHashMap<>();
      for (String field : fields) {
        leaves.put(field, Objects.requireNonNull(representation.get(field), field));
      }
      return toKey.apply(Inputs.convert(leaves, viewType));
    };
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
