package bijnagte.recordbuf.graphql;

import bijnagte.recordbuf.json.DynamicWkt;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.Value;
import graphql.schema.Coercing;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import graphql.schema.GraphQLScalarType;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The scalars the generated GraphQL schemas use: {@code Long}, {@code DateTime}, {@code Duration},
 * {@code Bytes} and {@code JSON}. Each renders a value the way the recordbuf Jackson surface
 * renders it.
 *
 * <p>The scalars are output only: they serialize record values into a response. Parsing a variable
 * or a literal is not supported and throws {@link CoercingParseValueException} or {@link
 * CoercingParseLiteralException}. Their SDL declarations live in the shared {@code
 * recordbuf/graphql/scalars.graphqls} resource (see {@link RecordbufGraphQl}).
 */
public final class Scalars {

  /** The {@code Long} scalar: a 64-bit integer serialized as a JSON number. */
  public static final GraphQLScalarType LONG =
      scalar("Long", "A 64-bit integer, serialized as a JSON number.", new LongCoercing());

  /** The {@code DateTime} scalar: an {@link Instant} serialized as an ISO-8601 string. */
  public static final GraphQLScalarType DATE_TIME =
      scalar("DateTime", "An instant, serialized as an ISO-8601 string.", new DateTimeCoercing());

  /** The {@code Duration} scalar: a {@link Duration} serialized as an ISO-8601 string. */
  public static final GraphQLScalarType DURATION =
      scalar("Duration", "A duration, serialized as an ISO-8601 string.", new DurationCoercing());

  /** The {@code Bytes} scalar: binary data serialized as a standard padded base64 string. */
  public static final GraphQLScalarType BYTES =
      scalar("Bytes", "Binary data, serialized as base64.", new BytesCoercing());

  /**
   * The {@code JSON} scalar: maps, lists and primitives pass through, and Jackson nodes are
   * converted to them.
   */
  public static final GraphQLScalarType JSON =
      scalar("JSON", "An arbitrary JSON value.", new JsonCoercing());

  private static final List<GraphQLScalarType> ALL =
      List.of(LONG, DATE_TIME, DURATION, BYTES, JSON);

  private Scalars() {}

  /**
   * Returns every scalar this class defines.
   *
   * @return {@link #LONG}, {@link #DATE_TIME}, {@link #DURATION}, {@link #BYTES} and {@link #JSON}
   */
  public static List<GraphQLScalarType> all() {
    return ALL;
  }

  private static GraphQLScalarType scalar(
      String name, String description, Coercing<?, ?> coercing) {
    return GraphQLScalarType.newScalar()
        .name(name)
        .description(description)
        .coercing(coercing)
        .build();
  }

  private static String describe(@Nullable Object input) {
    return input == null ? "null" : input.getClass().getName();
  }

  /** Output-only base: parsing a variable or a literal is not supported. */
  private abstract static class OutputOnlyCoercing<O> implements Coercing<Object, O> {
    private final String name;

    OutputOnlyCoercing(String name) {
      this.name = name;
    }

    @Override
    public Object parseValue(Object input, GraphQLContext graphQLContext, Locale locale) {
      throw new CoercingParseValueException(
          name + " is an output-only scalar; variables are not supported");
    }

    @Override
    public Object parseLiteral(
        Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale) {
      throw new CoercingParseLiteralException(
          name + " is an output-only scalar; literals are not supported");
    }

    CoercingSerializeException unsupported(@Nullable Object input) {
      return new CoercingSerializeException("Cannot serialize " + describe(input) + " as " + name);
    }
  }

  private static final class LongCoercing extends OutputOnlyCoercing<Long> {
    LongCoercing() {
      super("Long");
    }

    @Override
    public Long serialize(Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof Long value) {
        return value;
      }
      if (dataFetcherResult instanceof Integer
          || dataFetcherResult instanceof Short
          || dataFetcherResult instanceof Byte) {
        return ((Number) dataFetcherResult).longValue();
      }
      if (dataFetcherResult instanceof Number number) {
        try {
          return new BigDecimal(number.toString()).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
          throw unsupported(dataFetcherResult);
        }
      }
      throw unsupported(dataFetcherResult);
    }
  }

  private static final class DateTimeCoercing extends OutputOnlyCoercing<String> {
    DateTimeCoercing() {
      super("DateTime");
    }

    @Override
    public String serialize(
        Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof Instant instant) {
        return instant.toString();
      }
      throw unsupported(dataFetcherResult);
    }
  }

  private static final class DurationCoercing extends OutputOnlyCoercing<String> {
    DurationCoercing() {
      super("Duration");
    }

    @Override
    public String serialize(
        Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof Duration duration) {
        return duration.toString();
      }
      throw unsupported(dataFetcherResult);
    }
  }

  private static final class BytesCoercing extends OutputOnlyCoercing<String> {
    BytesCoercing() {
      super("Bytes");
    }

    @Override
    public String serialize(
        Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof Bytes bytes) {
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
      }
      if (dataFetcherResult instanceof byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
      }
      throw unsupported(dataFetcherResult);
    }
  }

  private static final class JsonCoercing extends OutputOnlyCoercing<@Nullable Object> {
    JsonCoercing() {
      super("JSON");
    }

    @Override
    public @Nullable Object serialize(
        Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof JsonNode node) {
        return DynamicWkt.MAPPER.treeToValue(node, Object.class);
      }
      if (dataFetcherResult instanceof Empty) {
        return Map.of();
      }
      if (dataFetcherResult instanceof Map
          || dataFetcherResult instanceof List
          || dataFetcherResult instanceof String
          || dataFetcherResult instanceof Number
          || dataFetcherResult instanceof Boolean) {
        return dataFetcherResult;
      }
      throw unsupported(dataFetcherResult);
    }
  }
}
