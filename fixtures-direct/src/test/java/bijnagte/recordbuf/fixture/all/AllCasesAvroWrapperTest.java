package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.all.rec.Dynamics;
import bijnagte.recordbuf.fixture.all.rec.Enums;
import bijnagte.recordbuf.fixture.all.rec.Formatted;
import bijnagte.recordbuf.fixture.all.rec.Happening;
import bijnagte.recordbuf.fixture.all.rec.Hue;
import bijnagte.recordbuf.fixture.all.rec.JdkTemporals;
import bijnagte.recordbuf.fixture.all.rec.Wkts;
import bijnagte.recordbuf.runtime.Bytes;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericRecord;
import org.apache.avro.generic.IndexedRecord;
import org.apache.avro.util.ClassSecurityValidator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The checks of the generated Avro wrappers (direct Avro mode only: native mode has converters, not
 * wrappers), over the all-cases messages. They replace {@code AvroEnumConverterTest}, the
 * structural checks of {@code AvroLogicalTypesTest}, {@code SampleAvroConverterTest} and {@code
 * JacksonOneofAvroWrapperTest}.
 */
class AllCasesAvroWrapperTest {

  /** An enum travels as its constant's name; a name no constant has reads as the first constant. */
  @Test
  void undeclaredAvroEnumNamesConvertToTheFirstConstant() {
    EnumsAvro s = new EnumsAvro();
    s.put("hue", "NOT_DECLARED");
    s.put("kind", "NOT_DECLARED");
    s.put("packed_kinds", List.of("ALPHA", "NOT_DECLARED"));
    s.put("packed_hues", List.of("NOT_DECLARED"));

    Enums r = s.record();

    assertEquals(Hue.HUE_UNSPECIFIED, r.hue());
    assertEquals(Enums.Kind.KIND_ZERO, r.kind());
    assertEquals(List.of(Enums.Kind.ALPHA, Enums.Kind.KIND_ZERO), r.packedKinds());
    assertEquals(List.of(Hue.HUE_UNSPECIFIED), r.packedHues());
  }

  @Test
  void anUnsetEnumWritesTheFirstConstantName() {
    EnumsAvro s = EnumsAvro.of(Enums.builder().build());

    assertEquals("KIND_ZERO", s.get("kind").toString());
    assertEquals("HUE_UNSPECIFIED", s.get("hue").toString());
  }

  @Test
  void theSchemaCarriesTheLogicalTypes() {
    Schema temporals = JdkTemporalsAvro.getClassSchema();
    assertEquals("date", logicalOf(temporals, "date"));
    assertEquals("time-micros", logicalOf(temporals, "time"));
    assertEquals("local-timestamp-micros", logicalOf(temporals, "date_time"));
    assertEquals("timestamp-micros", logicalOf(temporals, "instant"));
    assertNull(
        logicalOf(temporals, "offset_date_time"),
        "an offset has no logical type: it stays a string");
    assertEquals("uuid", logicalOf(FormattedAvro.getClassSchema(), "uid"));
  }

  @Test
  void theWrapperHandsAvroTheBaseTypesAndReadsTheJavaTypesBack() {
    JdkTemporals in =
        JdkTemporals.builder()
            .date(LocalDate.of(2020, 2, 29))
            .time(LocalTime.of(10, 15))
            .dateTime(LocalDateTime.of(2020, 1, 1, 10, 15))
            .instant(Instant.parse("2020-01-01T10:15:30Z"))
            .build();
    JdkTemporalsAvro specific = JdkTemporalsAvro.of(in);

    // The indexed get speaks Avro's base representation of each logical type.
    assertEquals((int) in.date().toEpochDay(), ((Number) specific.get("date")).intValue());
    assertEquals(in, specific.record());

    UUID id = UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b");
    FormattedAvro formatted = FormattedAvro.of(Formatted.builder().uid(id).build());
    assertEquals(id.toString(), formatted.get("uid").toString());
  }

  @Test
  void aSubMicrosecondValueIsRejectedNotRounded() {
    LocalTime nanos = LocalTime.of(10, 15, 0, 1);
    String time =
        assertThrows(
                IllegalArgumentException.class,
                () ->
                    JdkTemporalsAvro.of(JdkTemporals.builder().time(nanos).build()).toByteBuffer())
            .getMessage();
    assertTrue(String.valueOf(time).contains("sub-microsecond"), time);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            JdkTemporalsAvro.of(
                    JdkTemporals.builder()
                        .instant(Instant.parse("2020-01-01T00:00:00.000000001Z"))
                        .build())
                .toByteBuffer());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            JdkTemporalsAvro.of(
                    JdkTemporals.builder()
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

  /**
   * The wrapper reads bytes from the buffer's position and keeps a negative duration with a
   * fraction, values the golden matrix does not reach.
   */
  @Test
  void record_readsBytesFromThePositionAndKeepsTheNegativeDuration() {
    // The backing array's first byte lies before the position, so only {1, 2, 3} is the value.
    ByteBuffer blob = ByteBuffer.wrap(new byte[] {9, 1, 2, 3}).position(1);
    WktsAvro avro = new WktsAvro();
    avro.put("blob", blob);
    avro.put("span", new bijnagte.recordbuf.avro.wkt.Duration(-2L, 500_000_000));

    Wkts record = avro.record();

    assertArrayEquals(new byte[] {1, 2, 3}, record.blob().toByteArray());
    assertEquals(Duration.ofMillis(-1_500), record.span());
  }

  @Test
  void of_writesTheFloorPairAndTheBytesOfTheValue() {
    Wkts record =
        Wkts.builder().span(Duration.ofMillis(-1_500)).blob(Bytes.of(new byte[] {1, 2, 3})).build();

    WktsAvro avro = WktsAvro.of(record);

    // -1.5s as seconds plus a non-negative fraction: -2 seconds and +0.5 seconds.
    IndexedRecord span = (IndexedRecord) avro.get("span");
    assertEquals(-2L, span.get(0));
    assertEquals(500_000_000, span.get(1));
    ByteBuffer written = ((ByteBuffer) avro.get("blob")).duplicate();
    byte[] out = new byte[written.remaining()];
    written.get(out);
    assertArrayEquals(new byte[] {1, 2, 3}, out);
  }

  /** Paired oneof members round-trip through the wrapper's Avro binary. */
  @Test
  void pairedOneofMembersRoundTripThroughAvroBinary() throws Exception {
    ClassSecurityValidator.Builder trusted = ClassSecurityValidator.builder();
    for (String name : List.of("HappeningAvro", "RecordbufOneofValue", "RecordbufUnknownField")) {
      trusted.add("bijnagte.recordbuf.fixture.all." + name);
    }
    ClassSecurityValidator.setGlobal(trusted.build());
    for (Happening.When when :
        List.of(
            new Happening.When.AtValue(Instant.ofEpochSecond(1_763_614_896L, 789_000)),
            new Happening.When.BlobValue(Bytes.of(new byte[] {1, 2, 3})),
            new Happening.When.LabelValue("l"))) {
      Happening event = Happening.builder().id(7).when(when).build();

      ByteBuffer binary = HappeningAvro.of(event).toByteBuffer();

      assertEquals(event, HappeningAvro.fromByteBuffer(binary).record());
    }
  }

  private static GenericRecord envelope(DynamicsAvro avro, String field) {
    return (GenericRecord) avro.get(field);
  }

  /** The envelope of a dynamic field carries its format and content type, the Any its typeUrl. */
  @Test
  void envelopeCarriesFormatAndContentType() {
    DynamicsAvro avro = DynamicsAvro.of(WktCases.dynamics(WktCases.structAny()));

    assertEquals("json", envelope(avro, "value").get("format").toString());
    assertEquals("google.protobuf.Value", envelope(avro, "value").get("contentType").toString());
    assertEquals("google.protobuf.Struct", envelope(avro, "doc").get("contentType").toString());
    assertEquals(
        "google.protobuf.ListValue", envelope(avro, "items").get("contentType").toString());
    assertEquals(
        "type.googleapis.com/google.protobuf.Struct",
        envelope(avro, "payload").get("contentType").toString(),
        "Any: its typeUrl");
    assertEquals(
        new JsonMapper().readTree("{\"a\":{\"b\":true}}"),
        new JsonMapper().readTree(envelope(avro, "doc").get("payload").toString()),
        "payload: the node's JSON");
  }

  /** The envelope survives Avro binary with every node intact. */
  @Test
  void envelopeSurvivesAvroBinaryWithNodesIntact() throws Exception {
    ClassSecurityValidator.Builder trusted = ClassSecurityValidator.builder();
    for (String name : List.of("DynamicsAvro", "RecordbufDynamicWkt", "RecordbufUnknownField")) {
      trusted.add("bijnagte.recordbuf.fixture.all." + name);
    }
    ClassSecurityValidator.setGlobal(trusted.build());
    for (JsonNode payload : List.of(WktCases.structAny(), WktCases.opaqueAny())) {
      Dynamics dynamics = WktCases.dynamics(payload);

      ByteBuffer binary = DynamicsAvro.of(dynamics).toByteBuffer();

      assertEquals(dynamics, DynamicsAvro.fromByteBuffer(binary).record());
    }
  }
}
