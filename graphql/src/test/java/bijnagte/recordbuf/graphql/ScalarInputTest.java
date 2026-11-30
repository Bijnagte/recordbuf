package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.Bytes;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.GraphQLContext;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The shared scalars as argument types: variables and literals parse through the strict formats, a
 * malformed value is a GraphQL error rather than a default, and what was parsed serializes back.
 */
class ScalarInputTest {

  private static final String SDL =
      """
      type Query {
        date(v: Date): Date
        time(v: LocalTime): LocalTime
        local(v: LocalDateTime): LocalDateTime
        at(v: DateTime): DateTime
        span(v: Duration): Duration
        dec(v: DecimalString): DecimalString
        big(v: IntegerString): IntegerString
        long(v: Long): Long
        bytes(v: Bytes): Bytes
        json(v: JSON): JSON
        kind(v: JSON): String
      }
      """;

  private static GraphQL graphql() throws IOException {
    String scalars =
        new String(RecordbufGraphQl.scalarsSchemaStream().readAllBytes(), StandardCharsets.UTF_8);
    RuntimeWiring.Builder wiring = RuntimeWiring.newRuntimeWiring();
    wiring.type(
        "Query",
        t -> {
          for (String field :
              List.of(
                  "date", "time", "local", "at", "span", "dec", "big", "long", "bytes", "json")) {
            t.dataFetcher(field, env -> env.getArgument("v"));
          }
          // The Java type the JSON argument parsed to, so a test can pin it.
          return t.dataFetcher(
              "kind",
              env ->
                  Objects.requireNonNull(env.<Object>getArgument("v")).getClass().getSimpleName());
        });
    RecordbufGraphQl.configure(wiring);
    GraphQLSchema schema =
        new SchemaGenerator()
            .makeExecutableSchema(new SchemaParser().parse(scalars + SDL), wiring.build());
    return GraphQL.newGraphQL(schema).build();
  }

  private static ExecutionResult run(String query, Map<String, Object> variables)
      throws IOException {
    return graphql()
        .execute(ExecutionInput.newExecutionInput().query(query).variables(variables).build());
  }

  private static @Nullable Object data(ExecutionResult result, String field) {
    assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
    Map<String, Object> data = Objects.requireNonNull(result.getData());
    return data.get(field);
  }

  @Test
  void literalsAndVariablesRoundTripForEveryTextScalar() throws IOException {
    assertEquals("2020-02-29", data(run("{ date(v: \"2020-02-29\") }", Map.of()), "date"));
    assertEquals(
        "10:15:00",
        data(run("query($v: LocalTime) { time(v: $v) }", Map.of("v", "10:15")), "time"));
    assertEquals(
        "2020-01-01T10:15:30",
        data(run("{ local(v: \"2020-01-01T10:15:30\") }", Map.of()), "local"));
    assertEquals(
        "2020-01-01T10:15:30Z", data(run("{ at(v: \"2020-01-01T10:15:30Z\") }", Map.of()), "at"));
    assertEquals("PT1H30M", data(run("{ span(v: \"PT1H30M\") }", Map.of()), "span"));
    assertEquals("12.50", data(run("{ dec(v: \"12.50\") }", Map.of()), "dec"));
    assertEquals("-7", data(run("{ big(v: \"-7\") }", Map.of()), "big"));
  }

  @Test
  void aNumberIsAcceptedForTheStringNumbers() throws IOException {
    assertEquals("12.5", data(run("{ dec(v: 12.5) }", Map.of()), "dec"));
    assertEquals("42", data(run("{ big(v: 42) }", Map.of()), "big"));
  }

  @Test
  void parsedValuesHaveTheirJavaTypes() {
    var ctx = GraphQLContext.getDefault();
    var locale = Locale.ROOT;
    assertEquals(
        LocalDate.of(2020, 2, 29),
        Scalars.DATE.getCoercing().parseValue("2020-02-29", ctx, locale));
    assertEquals(
        LocalTime.of(10, 15), Scalars.LOCAL_TIME.getCoercing().parseValue("10:15", ctx, locale));
    assertEquals(
        LocalDateTime.of(2020, 1, 1, 10, 15),
        Scalars.LOCAL_DATE_TIME.getCoercing().parseValue("2020-01-01T10:15:00", ctx, locale));
    assertEquals(
        OffsetDateTime.of(2020, 1, 1, 10, 15, 0, 0, ZoneOffset.ofHours(-8)),
        Scalars.DATE_TIME.getCoercing().parseValue("2020-01-01T10:15:00-08:00", ctx, locale));
    assertEquals(
        Duration.ofMinutes(90), Scalars.DURATION.getCoercing().parseValue("PT1H30M", ctx, locale));
    assertEquals(
        new BigDecimal("1.50"),
        Scalars.DECIMAL_STRING.getCoercing().parseValue("1.50", ctx, locale));
    assertEquals(
        BigInteger.TEN, Scalars.INTEGER_STRING.getCoercing().parseValue("10", ctx, locale));
  }

  @Test
  void malformedInputIsAnErrorNotADefault() throws IOException {
    for (String query :
        List.of(
            "{ date(v: \"2020-02-30\") }",
            "{ time(v: \"25:00\") }",
            "{ local(v: \"\") }",
            "{ at(v: \"2020-01-01T10:15:30\") }",
            "{ span(v: \"1h\") }",
            "{ dec(v: \"1,5\") }",
            "{ dec(v: \"+1\") }",
            "{ big(v: \"1.0\") }",
            "{ date(v: 5) }",
            "{ long(v: \"x\") }",
            "{ bytes(v: \"***\") }")) {
      assertFalse(run(query, Map.of()).getErrors().isEmpty(), query);
    }
    assertFalse(run("query($v: Date) { date(v: $v) }", Map.of("v", "nope")).getErrors().isEmpty());
    assertFalse(run("query($v: Date) { date(v: $v) }", Map.of("v", 5)).getErrors().isEmpty());
  }

  @Test
  void longAcceptsAnIntegerAndAnIntegralString() throws IOException {
    assertEquals(9007199254740993L, data(run("{ long(v: 9007199254740993) }", Map.of()), "long"));
    assertEquals(123L, data(run("query($v: Long) { long(v: $v) }", Map.of("v", "123")), "long"));
    assertFalse(run("{ long(v: 1.5) }", Map.of()).getErrors().isEmpty());
  }

  @Test
  void bytesDecodeBase64() throws IOException {
    String encoded = Base64.getEncoder().encodeToString(new byte[] {0, 1, 127, -1});
    assertEquals(encoded, data(run("{ bytes(v: \"" + encoded + "\") }", Map.of()), "bytes"));
    assertEquals(
        Bytes.of(new byte[] {1, 2}),
        Scalars.BYTES
            .getCoercing()
            .parseValue(
                Base64.getEncoder().encodeToString(new byte[] {1, 2}),
                GraphQLContext.getDefault(),
                Locale.ROOT));
  }

  @Test
  void jsonParsesLiteralsAndVariables() throws IOException {
    Object literal =
        data(
            run("{ json(v: {a: [1, 2.5, \"x\", true, null], b: {c: ENUM_NAME}}) }", Map.of()),
            "json");
    assertEquals(
        Map.of(
            "a",
            Arrays.asList(1L, new BigDecimal("2.5"), "x", true, null),
            "b",
            Map.of("c", "ENUM_NAME")),
        literal);
    assertEquals(
        Map.of("k", List.of(1, 2)),
        data(
            run("query($v: JSON) { json(v: $v) }", Map.of("v", Map.of("k", List.of(1, 2)))),
            "json"));
    assertEquals("LinkedHashMap", data(run("{ kind(v: {a: 1}) }", Map.of()), "kind"));
    assertEquals("ArrayList", data(run("{ kind(v: [1]) }", Map.of()), "kind"));
  }
}
