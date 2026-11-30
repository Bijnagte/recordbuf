package bijnagte.recordbuf.graphql;

import bijnagte.recordbuf.json.DynamicWkt;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.format.FormatRegistry;
import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.ArrayValue;
import graphql.language.BooleanValue;
import graphql.language.EnumValue;
import graphql.language.FloatValue;
import graphql.language.IntValue;
import graphql.language.NullValue;
import graphql.language.ObjectField;
import graphql.language.ObjectValue;
import graphql.language.StringValue;
import graphql.language.Value;
import graphql.language.VariableReference;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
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
 * <p>The scalars serialize record values into a response and parse variables and literals back, so
 * an application can use them as argument and input-field types. Text scalars parse through the
 * same strict {@linkplain FormatRegistry formats} as the rest of recordbuf, so malformed input is
 * rejected rather than defaulted. A parsed value is a {@code Long}, an {@link OffsetDateTime} (for
 * {@code DateTime}, keeping the offset sent), a {@link Duration}, {@link Bytes}, a {@link
 * LocalDate}, {@link LocalTime}, {@link LocalDateTime}, {@link BigDecimal} or {@link BigInteger},
 * and for {@code JSON} a map, list or primitive. Their SDL declarations live in the shared {@code
 * recordbuf/graphql/scalars.graphqls} resource (see {@link RecordbufGraphQl}).
 */
public final class Scalars {

  /** The {@code Long} scalar: a 64-bit integer serialized as a JSON number. */
  public static final GraphQLScalarType LONG =
      scalar("Long", "A 64-bit integer, serialized as a JSON number.", new LongCoercing());

  /**
   * The {@code DateTime} scalar: an instant or offset date-time as an RFC 3339 string. It parses to
   * an {@link OffsetDateTime}.
   */
  public static final GraphQLScalarType DATE_TIME =
      scalar("DateTime", "An RFC 3339 date and time.", new DateTimeCoercing());

  /** The {@code Duration} scalar: a {@link Duration} as an ISO-8601 string. */
  public static final GraphQLScalarType DURATION =
      scalar(
          "Duration",
          "A duration, serialized as an ISO-8601 string.",
          new TextCoercing<>("Duration", Duration.class, Duration::toString, false));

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
          new TextCoercing<>(
              "Date", LocalDate.class, DateTimeFormatter.ISO_LOCAL_DATE::format, false));

  /** The {@code LocalTime} scalar: a {@link LocalTime} as an ISO-8601 string with seconds. */
  public static final GraphQLScalarType LOCAL_TIME =
      scalar(
          "LocalTime",
          "A time of day without an offset, serialized as an ISO-8601 string.",
          new TextCoercing<>(
              "LocalTime", LocalTime.class, DateTimeFormatter.ISO_LOCAL_TIME::format, false));

  /** The {@code LocalDateTime} scalar: a {@link LocalDateTime} as an ISO-8601 string. */
  public static final GraphQLScalarType LOCAL_DATE_TIME =
      scalar(
          "LocalDateTime",
          "A date and time without an offset, serialized as an ISO-8601 string.",
          new TextCoercing<>(
              "LocalDateTime",
              LocalDateTime.class,
              DateTimeFormatter.ISO_LOCAL_DATE_TIME::format,
              false));

  /**
   * The {@code DecimalString} scalar: a {@link BigDecimal} as a string, so its scale and size
   * survive a JSON client. Not named {@code BigDecimal}: graphql-java extended-scalars use that
   * name for a JSON number. It parses a string or a number.
   */
  public static final GraphQLScalarType DECIMAL_STRING =
      scalar(
          "DecimalString",
          "An arbitrary-precision decimal, serialized as a string.",
          new TextCoercing<>("DecimalString", BigDecimal.class, BigDecimal::toString, true));

  /**
   * The {@code IntegerString} scalar: a {@link BigInteger} as a string (see {@link
   * #DECIMAL_STRING}). It parses a string or an integer.
   */
  public static final GraphQLScalarType INTEGER_STRING =
      scalar(
          "IntegerString",
          "An arbitrary-precision integer, serialized as a string.",
          new TextCoercing<>("IntegerString", BigInteger.class, BigInteger::toString, true));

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
   * @return {@link #LONG}, {@link #DATE_TIME}, {@link #DURATION}, {@link #BYTES}, {@link #JSON},
   *     {@link #DATE}, {@link #LOCAL_TIME}, {@link #LOCAL_DATE_TIME}, {@link #DECIMAL_STRING} and
   *     {@link #INTEGER_STRING}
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

  /** Shared error construction for the coercings. */
  private abstract static class Base<O> implements Coercing<Object, O> {
    final String name;

    Base(String name) {
      this.name = name;
    }

    CoercingSerializeException unsupported(@Nullable Object input) {
      return new CoercingSerializeException("Cannot serialize " + describe(input) + " as " + name);
    }

    CoercingParseValueException badValue(@Nullable Object input, @Nullable Throwable cause) {
      return new CoercingParseValueException(
          "Cannot parse " + describe(input) + " as " + name + causeText(cause), cause);
    }

    CoercingParseLiteralException badLiteral(Value<?> input, @Nullable Throwable cause) {
      return new CoercingParseLiteralException(
          "Cannot parse a " + input.getClass().getSimpleName() + " as " + name + causeText(cause),
          cause);
    }

    private static String causeText(@Nullable Throwable cause) {
      return cause == null || cause.getMessage() == null ? "" : ": " + cause.getMessage();
    }
  }

  private static final class LongCoercing extends Base<Long> {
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

    @Override
    public Object parseValue(Object input, GraphQLContext graphQLContext, Locale locale) {
      if (input instanceof Long value) {
        return value;
      }
      if (input instanceof Number || input instanceof String) {
        try {
          return new BigDecimal(input.toString()).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
          throw badValue(input, e);
        }
      }
      throw badValue(input, null);
    }

    @Override
    public Object parseLiteral(
        Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale) {
      if (input instanceof IntValue value) {
        try {
          return value.getValue().longValueExact();
        } catch (ArithmeticException e) {
          throw badLiteral(input, e);
        }
      }
      throw badLiteral(input, null);
    }
  }

  /**
   * A scalar whose value is a string: a typed value is rendered with {@code render}, and a string
   * (a {@code java_type} format field arrives already rendered through its format) passes through.
   * Parsing goes through the type's registered {@linkplain FormatRegistry format}, so it is as
   * strict as every other recordbuf surface; {@code numeric} also accepts a number.
   */
  private static class TextCoercing<T> extends Base<String> {
    private final Class<T> type;
    private final Function<T, String> render;
    private final boolean numeric;

    TextCoercing(String name, Class<T> type, Function<T, String> render, boolean numeric) {
      super(name);
      this.type = type;
      this.render = render;
      this.numeric = numeric;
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

    T parse(String text) {
      return FormatRegistry.format(type).parse(text);
    }

    @Override
    public Object parseValue(Object input, GraphQLContext graphQLContext, Locale locale) {
      String text;
      if (type.isInstance(input)) {
        return input;
      } else if (input instanceof String s) {
        text = s;
      } else if (numeric && input instanceof Number n) {
        text = n.toString();
      } else {
        throw badValue(input, null);
      }
      try {
        return parse(text);
      } catch (RuntimeException e) {
        throw badValue(input, e);
      }
    }

    @Override
    public Object parseLiteral(
        Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale) {
      String text;
      if (input instanceof StringValue s && s.getValue() != null) {
        text = s.getValue();
      } else if (numeric && input instanceof IntValue i) {
        text = i.getValue().toString();
      } else if (numeric && input instanceof FloatValue f) {
        text = f.getValue().toString();
      } else {
        throw badLiteral(input, null);
      }
      try {
        return parse(text);
      } catch (RuntimeException e) {
        throw badLiteral(input, e);
      }
    }
  }

  /**
   * {@code DateTime}: serializes an {@link Instant}, an {@link OffsetDateTime} or an already
   * rendered string, and parses an RFC 3339 string to an {@link OffsetDateTime}.
   */
  private static final class DateTimeCoercing extends TextCoercing<OffsetDateTime> {
    DateTimeCoercing() {
      super(
          "DateTime", OffsetDateTime.class, DateTimeFormatter.ISO_OFFSET_DATE_TIME::format, false);
    }

    @Override
    public String serialize(
        Object dataFetcherResult, GraphQLContext graphQLContext, Locale locale) {
      if (dataFetcherResult instanceof Instant instant) {
        return instant.toString();
      }
      return super.serialize(dataFetcherResult, graphQLContext, locale);
    }
  }

  private static final class BytesCoercing extends Base<String> {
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

    private Bytes decode(String text, Object input, boolean literal) {
      try {
        return Bytes.of(Base64.getDecoder().decode(text));
      } catch (IllegalArgumentException e) {
        throw literal ? badLiteral((Value<?>) input, e) : badValue(input, e);
      }
    }

    @Override
    public Object parseValue(Object input, GraphQLContext graphQLContext, Locale locale) {
      if (input instanceof Bytes bytes) {
        return bytes;
      }
      if (input instanceof String text) {
        return decode(text, input, false);
      }
      throw badValue(input, null);
    }

    @Override
    public Object parseLiteral(
        Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale) {
      if (input instanceof StringValue text && text.getValue() != null) {
        return decode(text.getValue(), input, true);
      }
      throw badLiteral(input, null);
    }
  }

  private static final class JsonCoercing extends Base<@Nullable Object> {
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

    @Override
    public Object parseValue(Object input, GraphQLContext graphQLContext, Locale locale) {
      // A variable arrives already as maps, lists and primitives: the JSON value itself.
      if (input instanceof Map
          || input instanceof List
          || input instanceof String
          || input instanceof Number
          || input instanceof Boolean) {
        return input;
      }
      throw badValue(input, null);
    }

    @Override
    public @Nullable Object parseLiteral(
        Value<?> input, CoercedVariables variables, GraphQLContext graphQLContext, Locale locale) {
      return literal(input, variables);
    }

    private @Nullable Object literal(Value<?> input, CoercedVariables variables) {
      if (input instanceof StringValue v) {
        return v.getValue();
      }
      if (input instanceof IntValue v) {
        BigInteger n = v.getValue();
        return n.bitLength() < Long.SIZE ? (Object) n.longValue() : n;
      }
      if (input instanceof FloatValue v) {
        return v.getValue();
      }
      if (input instanceof BooleanValue v) {
        return v.isValue();
      }
      if (input instanceof NullValue) {
        return null;
      }
      if (input instanceof EnumValue v) {
        return v.getName();
      }
      if (input instanceof VariableReference v) {
        return variables.get(v.getName());
      }
      if (input instanceof ArrayValue v) {
        List<@Nullable Object> list = new ArrayList<>();
        for (Value<?> element : v.getValues()) {
          list.add(literal(element, variables));
        }
        return list;
      }
      if (input instanceof ObjectValue v) {
        Map<String, @Nullable Object> map = new LinkedHashMap<>();
        for (ObjectField field : v.getObjectFields()) {
          map.put(field.getName(), literal(field.getValue(), variables));
        }
        return map;
      }
      throw badLiteral(input, null);
    }
  }
}
