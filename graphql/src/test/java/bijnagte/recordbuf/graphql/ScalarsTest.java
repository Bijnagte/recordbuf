package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.json.DynamicWkt;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import graphql.GraphQLContext;
import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.schema.CoercingParseLiteralException;
import graphql.schema.CoercingParseValueException;
import graphql.schema.CoercingSerializeException;
import graphql.schema.GraphQLScalarType;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class ScalarsTest {

  private static Object serialize(GraphQLScalarType scalar, Object value) {
    return scalar.getCoercing().serialize(value, GraphQLContext.getDefault(), Locale.ROOT);
  }

  @Test
  void longSerializesMinValueAsNumber() {
    assertEquals(Long.MIN_VALUE, serialize(Scalars.LONG, Long.MIN_VALUE));
  }

  @Test
  void longWidensSmallerIntegers() {
    assertEquals(7L, serialize(Scalars.LONG, 7));
  }

  @Test
  void longRejectsNonIntegralNumbers() {
    assertThrows(CoercingSerializeException.class, () -> serialize(Scalars.LONG, 1.5d));
  }

  @Test
  void longRejectsStrings() {
    assertThrows(CoercingSerializeException.class, () -> serialize(Scalars.LONG, "12"));
  }

  @Test
  void dateTimeSerializesEpochAsIsoString() {
    assertEquals("1970-01-01T00:00:00Z", serialize(Scalars.DATE_TIME, Instant.EPOCH));
  }

  @Test
  void durationSerializesNegativeSecondsAsIsoString() {
    assertEquals("PT-3.5S", serialize(Scalars.DURATION, Duration.ofMillis(-3500)));
  }

  @Test
  void bytesSerializesAsBase64() {
    byte[] data = {0, 1, 127, (byte) 128, (byte) 255};
    assertEquals("AAF/gP8=", serialize(Scalars.BYTES, Bytes.of(data)));
    assertEquals("AAF/gP8=", serialize(Scalars.BYTES, data));
  }

  @Test
  void jsonSerializesObjectNodeToMap() {
    ObjectNode node = DynamicWkt.MAPPER.createObjectNode();
    node.put("a", 1).putArray("b").add("x").add(true);
    assertEquals(Map.of("a", 1, "b", List.of("x", true)), serialize(Scalars.JSON, node));
  }

  @Test
  void jsonPassesPlainValuesThroughAndRendersEmptyAsObject() {
    Map<String, Object> map = Map.of("k", "v");
    assertSame(map, serialize(Scalars.JSON, map));
    assertEquals("s", serialize(Scalars.JSON, "s"));
    assertEquals(Map.of(), serialize(Scalars.JSON, Empty.INSTANCE));
  }

  @Test
  void jsonRejectsUnsupportedValues() {
    assertThrows(CoercingSerializeException.class, () -> serialize(Scalars.JSON, new Object()));
  }

  @Test
  void parsingAVariableThrowsForEveryScalar() {
    for (GraphQLScalarType scalar : Scalars.all()) {
      assertThrows(
          CoercingParseValueException.class,
          () -> scalar.getCoercing().parseValue("1", GraphQLContext.getDefault(), Locale.ROOT),
          scalar.getName());
    }
  }

  @Test
  void parsingALiteralThrowsForEveryScalar() {
    for (GraphQLScalarType scalar : Scalars.all()) {
      assertThrows(
          CoercingParseLiteralException.class,
          () ->
              scalar
                  .getCoercing()
                  .parseLiteral(
                      new StringValue("1"),
                      CoercedVariables.emptyVariables(),
                      GraphQLContext.getDefault(),
                      Locale.ROOT),
          scalar.getName());
    }
  }

  @Test
  void allListsTheFiveSharedScalarNames() {
    assertEquals(
        List.of("Long", "DateTime", "Duration", "Bytes", "JSON"),
        Scalars.all().stream().map(GraphQLScalarType::getName).toList());
  }
}
