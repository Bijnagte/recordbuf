package bijnagte.recordbuf.fixture.avrologicaltypes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.avrologicaltypes.rec.LogicalFields;
import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.avro.Schema;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Structural checks for {@code recordbuf.avro_logical_types} (goldens live in {@link
 * AvroLogicalCases}): the wrapper hands Avro the base types of the logical ones, the schema carries
 * the logical types, and a value the micros types cannot hold is rejected instead of rounded.
 */
class AvroLogicalTypesTest {

  private static final AvroLogicalCases CASES = new AvroLogicalCases();

  @TestFactory
  Stream<DynamicNode> logicalCases_matchTheirGoldensForwardAndReverse() {
    return GoldenMatrix.of(GoldenStore.classpath(), CASES.formats()).tests(CASES.cases());
  }

  @Test
  void theSchemaCarriesTheLogicalTypes() {
    Schema schema = LogicalFieldsAvro.getClassSchema();
    assertEquals("date", logicalOf(schema, "day"));
    assertEquals("time-micros", logicalOf(schema, "time"));
    assertEquals("local-timestamp-micros", logicalOf(schema, "date_time"));
    assertEquals("timestamp-micros", logicalOf(schema, "instant"));
    assertEquals("uuid", logicalOf(schema, "uid"));
    assertNull(logicalOf(schema, "offset"), "an offset has no logical type: it stays a string");
  }

  @Test
  void theWrapperHandsAvroTheBaseTypesAndReadsTheJavaTypesBack() {
    LogicalFields in =
        LogicalFields.builder()
            .day(LocalDate.of(2020, 2, 29))
            .time(LocalTime.of(10, 15))
            .dateTime(LocalDateTime.of(2020, 1, 1, 10, 15))
            .instant(Instant.parse("2020-01-01T10:15:30Z"))
            .uid(UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b"))
            .build();
    LogicalFieldsAvro specific = LogicalFieldsAvro.of(in);
    // The indexed get speaks Avro's base representation of each logical type.
    assertEquals((int) in.day().toEpochDay(), ((Number) specific.get("day")).intValue());
    assertEquals(in.uid().toString(), specific.get("uid").toString());
    assertEquals(in, specific.record());
  }

  @Test
  void aSubMicrosecondValueIsRejectedNotRounded() {
    LocalTime nanos = LocalTime.of(10, 15, 0, 1);
    String time =
        assertThrows(
                IllegalArgumentException.class,
                () ->
                    LogicalFieldsAvro.of(LogicalFields.builder().time(nanos).build())
                        .toByteBuffer())
            .getMessage();
    assertTrue(String.valueOf(time).contains("sub-microsecond"), time);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            LogicalFieldsAvro.of(
                    LogicalFields.builder()
                        .instant(Instant.parse("2020-01-01T00:00:00.000000001Z"))
                        .build())
                .toByteBuffer());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            LogicalFieldsAvro.of(
                    LogicalFields.builder()
                        .dateTime(LocalDateTime.of(2020, 1, 1, 0, 0, 0, 5))
                        .build())
                .toByteBuffer());
  }

  private static String logicalOf(Schema record, String field) {
    Schema union = record.getField(field).schema();
    for (Schema branch : union.getTypes()) {
      if (branch.getLogicalType() != null) {
        return branch.getLogicalType().getName();
      }
    }
    return null;
  }
}
