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
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The scalars the generated GraphQL schemas use: {@code Long}, {@code DateTime}, {@code Duration},
 * {@code Bytes}, {@code JSON}, and the format-field scalars {@code Date}, {@code LocalTime}, {@code
 * LocalDateTime}, {@code DecimalString} and {@code IntegerString}. Each renders a value the way the
 * recordbuf Jackson surface renders it.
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

  /** The {@code Date} scalar: a {@link LocalDate} as an ISO-8601 string, such as 2020-02-29. */
  public static final GraphQLScalarType DATE =
      scalar(
          "Date",
          "A calendar date, serialized as an ISO-8601 string.",
          new TextCoercing<>("Date", LocalDate.class, DateTimeFormatter.ISO_LOCAL_DATE::format));

  /** The {@code LocalTime} scalar: a {@link LocalTime} as an ISO-8601 string with seconds. */
  public static final GraphQLScalarType LOCAL_TIME =
      scalar(
          "LocalTime",
          "A time of day without an offset, serialized as an ISO-8601 string.",
          new TextCoercing<>(
              "LocalTime", LocalTime.class, DateTimeFormatter.ISO_LOCAL_TIME::format));

  /** The {@code LocalDateTime} scalar: a {@link LocalDateTime} as an ISO-8601 string. */
  public static final GraphQLScalarType LOCAL_DATE_TIME =
      scalar(
          "LocalDateTime",
          "A date and time without an offset, serialized as an ISO-8601 string.",
          new TextCoercing<>(
              "LocalDateTime", LocalDateTime.class, DateTimeFormatter.ISO_LOCAL_DATE_TIME::format));

  /**
   * The {@code DecimalString} scalar: a {@link BigDecimal} as a string, so its scale and size
   * survive a JSON client. Not named {@code BigDecimal}: graphql-java extended-scalars use that
   * name for a JSON number.
   */
  public static final GraphQLScalarType DECIMAL_STRING =
      scalar(
          "DecimalString",
          "An arbitrary-precision decimal, serialized as a string.",
          new TextCoercing<>("DecimalString", BigDecimal.class, BigDecimal::toString));

  /**
   * The {@code IntegerString} scalar: a {@link BigInteger} as a string (see {@link
   * #DECIMAL_STRING}).
   */
  public static final GraphQLScalarType INTEGER_STRING =
      scalar(
          "IntegerString",
          "An arbitrary-precision integer, serialized as a string.",
          new TextCoercing<>("IntegerString", BigInteger.class, BigInteger::toString));

  private static final List<GraphQLScalarType> ALL =
      List.of(
          LONG,
          DATE_TIME,
          DURATION,
          BYTES,
          JSON,
          DATE,
          LOCAL_TIME,
          LOCAL_DATE_TIME,
          DECIMAL_STRING,
          INTEGER_STRING);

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
      if (dataFetcherResult instanceof OffsetDateTime offset) {
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(offset);
      }
      if (dataFetcherResult instanceof String text) {
        // A java_type format field arrives already rendered through its format.
        return text;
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
      if (dataFetcherResult instanceof String text) {
        // A java_type format field arrives already rendered through its format.
        return text;
      }
      throw unsupported(dataFetcherResult);
    }
  }

  /**
   * A scalar whose value is a string: the typed value is rendered with {@code render}, and a string
   * (a {@code java_type} format field arrives already rendered through its format) passes through.
   */
  private static final class TextCoercing<T> extends OutputOnlyCoercing<String> {
    private final Class<T> type;
    private final Function<T, String> render;

    TextCoercing(String name, Class<T> type, Function<T, String> render) {
      super(name);
      this.type = type;
      this.render = render;
    }

    @Override
    public String serialize(
        Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof String text) {
        return text;
      }
      if (type.isInstance(dataFetcherResult)) {
        return render.apply(type.cast(dataFetcherResult));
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
