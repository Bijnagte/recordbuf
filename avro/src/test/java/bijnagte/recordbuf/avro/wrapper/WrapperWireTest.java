package bijnagte.recordbuf.avro.wrapper;

import static bijnagte.recordbuf.avro.wrapper.WireHarness.assertRoundTrips;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.assertSameAsGeneric;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.helperBinary;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.helperJson;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.readBinary;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.readJson;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.schema;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.avro.wrapper.WireHarness.Read;
import bijnagte.recordbuf.avro.wrapper.WireHarness.Write;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.apache.avro.AvroTypeException;
import org.apache.avro.Conversions;
import org.apache.avro.Schema;
import org.apache.avro.data.TimeConversions;
import org.apache.avro.generic.GenericData;
import org.junit.jupiter.api.Test;

/**
 * The wire helpers write what Avro's generic writer writes and read through a resolving decoder.
 */
class WrapperWireTest {

  private static final GenericData PLAIN = GenericData.get();

  private static final GenericData LOGICAL = logicalModel();

  private static final String ENTRY =
      "{\"type\":\"record\",\"name\":\"RecordbufUnknownField\",\"namespace\":\"t\",\"fields\":["
          + "{\"name\":\"number\",\"type\":\"int\"},"
          + "{\"name\":\"wireType\",\"type\":\"string\"},"
          + "{\"name\":\"value\",\"type\":[\"null\",\"long\",\"bytes\"]}]}";
  private static final Schema UNKNOWN = schema("{\"type\":\"array\",\"items\":" + ENTRY + "}");
  private static final Schema ENTRY_SCHEMA = schema(ENTRY);

  private static final String ENVELOPE_BODY =
      "{\"type\":\"record\",\"name\":\"RecordbufDynamicWkt\",\"namespace\":\"t\",\"fields\":["
          + "{\"name\":\"format\",\"type\":\"string\",\"default\":\"json\"},"
          + "{\"name\":\"contentType\",\"type\":\"string\",\"default\":\"\"},"
          + "{\"name\":\"payload\",\"type\":\"string\",\"default\":\"\"}]}";
  private static final Schema ENVELOPE_UNION = schema("[\"null\"," + ENVELOPE_BODY + "]");
  private static final Schema ENVELOPE = schema(ENVELOPE_BODY);

  private static final String DURATION_BODY =
      "{\"type\":\"record\",\"name\":\"Duration\",\"namespace\":\"bijnagte.recordbuf.avro.wkt\","
          + "\"fields\":[{\"name\":\"seconds\",\"type\":\"long\"},"
          + "{\"name\":\"nanos\",\"type\":\"int\"}]}";
  private static final Schema DURATION_UNION = schema("[\"null\"," + DURATION_BODY + "]");
  private static final Schema DURATION = schema(DURATION_BODY);

  private static final String EMPTY_BODY =
      "{\"type\":\"record\",\"name\":\"Empty\",\"namespace\":\"bijnagte.recordbuf.avro.wkt\","
          + "\"fields\":[]}";
  private static final Schema EMPTY_UNION = schema("[\"null\"," + EMPTY_BODY + "]");
  private static final Schema EMPTY = schema(EMPTY_BODY);

  private static GenericData logicalModel() {
    GenericData model = new GenericData();
    model.addLogicalTypeConversion(new TimeConversions.DateConversion());
    model.addLogicalTypeConversion(new TimeConversions.TimeMicrosConversion());
    model.addLogicalTypeConversion(new TimeConversions.TimestampMicrosConversion());
    model.addLogicalTypeConversion(new TimeConversions.LocalTimestampMicrosConversion());
    model.addLogicalTypeConversion(new Conversions.UUIDConversion());
    return model;
  }

  private static Schema nullable(String type) {
    return schema("[\"null\"," + type + "]");
  }

  // ---- null-first union branch ----

  @Test
  void nullFirstBranchWritesTheUnionIndexAndTheNull() throws IOException {
    Schema union = nullable("\"string\"");
    assertSameAsGeneric(
        union, PLAIN, null, out -> assertFalse(WrapperWire.writeNullFirstBranch(out, false)));
    assertSameAsGeneric(
        union,
        PLAIN,
        "x",
        out -> {
          assertTrue(WrapperWire.writeNullFirstBranch(out, true));
          out.writeString("x");
        });
  }

  @Test
  void nullFirstBranchReadsPresence() throws IOException {
    Schema union = nullable("\"string\"");
    byte[] absent = helperBinary(out -> WrapperWire.writeNullFirstBranch(out, false));
    assertEquals(false, readBinary(union, union, absent, WrapperWire::readNullFirstBranch));
    byte[] present =
        helperBinary(out -> {
          WrapperWire.writeNullFirstBranch(out, true);
          out.writeString("x");
        });
    Boolean here =
        readBinary(
            union,
            union,
            present,
            in -> {
              boolean branch = WrapperWire.readNullFirstBranch(in);
              assertEquals("x", in.readString());
              return branch;
            });
    assertEquals(true, here);
  }

  @Test
  void nullFirstBranchRejectsAReaderBranchBeyondTheValue() throws IOException {
    Schema union = schema("[\"null\",\"string\",\"int\"]");
    byte[] third =
        helperBinary(out -> {
          out.writeIndex(2);
          out.writeInt(1);
        });
    assertThrows(
        AvroTypeException.class,
        () -> readBinary(union, union, third, WrapperWire::readNullFirstBranch));
  }

  // ---- unknown fields ----

  private static GenericData.Record entry(int number, String wireType, byte[] value) {
    GenericData.Record record = new GenericData.Record(ENTRY_SCHEMA);
    record.put("number", number);
    record.put("wireType", wireType);
    record.put("value", ByteBuffer.wrap(value));
    return record;
  }

  private static UnknownFields everyWireType() {
    return UnknownFields.of(
        List.of(
            new UnknownField(1, WireType.I32, new byte[] {(byte) 0x96, 0x01}),
            new UnknownField(2, WireType.I64, new byte[] {1, 2, 3, 4, 5, 6, 7, 8}),
            new UnknownField(3, WireType.LENGTH_DELIMITED, new byte[] {3, 'a', 'b', 'c'}),
            new UnknownField(4, WireType.START_GROUP, new byte[] {}),
            new UnknownField(5, WireType.END_GROUP, new byte[] {}),
            new UnknownField(6, WireType.FIXED32, new byte[] {9, 8, 7, 6}),
            new UnknownField(3, WireType.LENGTH_DELIMITED, new byte[] {1, 'z'})));
  }

  @Test
  void emptyUnknownFieldsMatchTheGenericEmptyArray() throws IOException {
    assertSameAsGeneric(
        UNKNOWN,
        PLAIN,
        new GenericData.Array<>(0, UNKNOWN),
        out -> WrapperWire.writeUnknownFields(out, UnknownFields.empty()));
    assertRoundTrips(
        UNKNOWN,
        UnknownFields.empty(),
        out -> WrapperWire.writeUnknownFields(out, UnknownFields.empty()),
        WrapperWire::readUnknownFields);
  }

  @Test
  void everyWireTypeMatchesTheGenericArrayAndRoundTrips() throws IOException {
    UnknownFields unknown = everyWireType();
    GenericData.Array<GenericData.Record> datum = new GenericData.Array<>(7, UNKNOWN);
    for (UnknownField field : unknown.fields()) {
      datum.add(entry(field.fieldNumber(), field.wireType().name(), field.value()));
    }
    assertSameAsGeneric(UNKNOWN, PLAIN, datum, out -> WrapperWire.writeUnknownFields(out, unknown));
    assertRoundTrips(
        UNKNOWN,
        unknown,
        out -> WrapperWire.writeUnknownFields(out, unknown),
        WrapperWire::readUnknownFields);
  }

  @Test
  void unknownFieldsReadAWriterWithTheEntryFieldsInAnotherOrder() throws IOException {
    Schema writer =
        schema(
            "{\"type\":\"array\",\"items\":{\"type\":\"record\",\"name\":\"RecordbufUnknownField\","
                + "\"namespace\":\"t\",\"fields\":["
                + "{\"name\":\"value\",\"type\":[\"null\",\"long\",\"bytes\"]},"
                + "{\"name\":\"wireType\",\"type\":\"string\"},"
                + "{\"name\":\"number\",\"type\":\"int\"}]}}");
    GenericData.Record written = new GenericData.Record(writer.getElementType());
    written.put("value", ByteBuffer.wrap(new byte[] {7, 7}));
    written.put("wireType", "FIXED32");
    written.put("number", 12);
    GenericData.Array<GenericData.Record> datum = new GenericData.Array<>(1, writer);
    datum.add(written);
    byte[] bytes = WireHarness.genericBinary(writer, PLAIN, datum);
    assertEquals(
        UnknownFields.of(List.of(new UnknownField(12, WireType.FIXED32, new byte[] {7, 7}))),
        readBinary(writer, UNKNOWN, bytes, WrapperWire::readUnknownFields));
  }

  @Test
  void unknownFieldsRejectAValueThatIsNotTheBytesBranch() throws IOException {
    GenericData.Record written = new GenericData.Record(ENTRY_SCHEMA);
    written.put("number", 1);
    written.put("wireType", "I32");
    written.put("value", 5L);
    GenericData.Array<GenericData.Record> datum = new GenericData.Array<>(1, UNKNOWN);
    datum.add(written);
    byte[] bytes = WireHarness.genericBinary(UNKNOWN, PLAIN, datum);
    assertThrows(
        IllegalArgumentException.class,
        () -> readBinary(UNKNOWN, UNKNOWN, bytes, WrapperWire::readUnknownFields));
  }

  // ---- dynamic WKT envelope ----

  private static GenericData.Record envelopeRecord(String format, String type, String payload) {
    GenericData.Record record = new GenericData.Record(ENVELOPE);
    record.put("format", format);
    record.put("contentType", type);
    record.put("payload", payload);
    return record;
  }

  @Test
  void envelopeMatchesTheGenericUnionAndRoundTrips() throws IOException {
    DynamicEnvelope envelope = DynamicEnvelope.json("google.protobuf.Struct", "{\"a\":1}");
    assertSameAsGeneric(
        ENVELOPE_UNION,
        PLAIN,
        envelopeRecord("json", "google.protobuf.Struct", "{\"a\":1}"),
        out -> WrapperWire.writeNullableEnvelope(out, envelope));
    assertRoundTrips(
        ENVELOPE_UNION,
        envelope,
        out -> WrapperWire.writeNullableEnvelope(out, envelope),
        WrapperWire::readNullableEnvelope);
    assertEquals("json", envelope.format());
  }

  @Test
  void absentEnvelopeIsTheNullBranch() throws IOException {
    assertSameAsGeneric(
        ENVELOPE_UNION, PLAIN, null, out -> WrapperWire.writeNullableEnvelope(out, null));
    byte[] bytes = helperBinary(out -> WrapperWire.writeNullableEnvelope(out, null));
    assertNull(
        readBinary(ENVELOPE_UNION, ENVELOPE_UNION, bytes, WrapperWire::readNullableEnvelope));
  }

  @Test
  void envelopeRecordBodyMatchesTheGenericRecord() throws IOException {
    DynamicEnvelope envelope = new DynamicEnvelope("json", "type.googleapis.com/x.Y", "[1,2]");
    assertSameAsGeneric(
        ENVELOPE,
        PLAIN,
        envelopeRecord("json", "type.googleapis.com/x.Y", "[1,2]"),
        out -> WrapperWire.writeEnvelope(out, envelope));
    assertRoundTrips(
        ENVELOPE,
        envelope,
        out -> WrapperWire.writeEnvelope(out, envelope),
        WrapperWire::readEnvelope);
  }

  @Test
  void envelopeFillsDefaultsForFieldsTheWriterLacks() throws IOException {
    Schema writer =
        schema(
            "{\"type\":\"record\",\"name\":\"RecordbufDynamicWkt\",\"namespace\":\"t\","
                + "\"fields\":[{\"name\":\"payload\",\"type\":\"string\"}]}");
    GenericData.Record written = new GenericData.Record(writer);
    written.put("payload", "{}");
    byte[] binary = WireHarness.genericBinary(writer, PLAIN, written);
    byte[] json = WireHarness.genericJson(writer, PLAIN, written);
    DynamicEnvelope expected = new DynamicEnvelope("json", "", "{}");
    assertEquals(expected, readBinary(writer, ENVELOPE, binary, WrapperWire::readEnvelope));
    assertEquals(expected, readJson(writer, ENVELOPE, json, WrapperWire::readEnvelope));
  }

  // ---- Duration ----

  private static GenericData.Record durationRecord(long seconds, int nanos) {
    GenericData.Record record = new GenericData.Record(DURATION);
    record.put("seconds", seconds);
    record.put("nanos", nanos);
    return record;
  }

  @Test
  void negativeSubSecondDurationWritesTheFloorPairAndReadsBack() throws IOException {
    Duration minusOneAndAHalf = Duration.ofMillis(-1500);
    assertSameAsGeneric(
        DURATION_UNION,
        PLAIN,
        durationRecord(-2, 500_000_000),
        out -> WrapperWire.writeNullableDuration(out, minusOneAndAHalf));
    assertRoundTrips(
        DURATION_UNION,
        minusOneAndAHalf,
        out -> WrapperWire.writeNullableDuration(out, minusOneAndAHalf),
        WrapperWire::readNullableDuration);
  }

  @Test
  void durationRecordBodyMatchesAndRoundTrips() throws IOException {
    Duration duration = Duration.ofSeconds(3_600, 7);
    assertSameAsGeneric(
        DURATION, PLAIN, durationRecord(3_600, 7), out -> WrapperWire.writeDuration(out, duration));
    assertRoundTrips(
        DURATION,
        duration,
        out -> WrapperWire.writeDuration(out, duration),
        WrapperWire::readDuration);
  }

  @Test
  void durationBeyondTwoHundredNinetyTwoYearsDoesNotOverflow() throws IOException {
    Duration huge = Duration.ofSeconds(Long.MAX_VALUE / 2, 999_999_999);
    assertRoundTrips(
        DURATION, huge, out -> WrapperWire.writeDuration(out, huge), WrapperWire::readDuration);
  }

  @Test
  void absentDurationIsTheNullBranch() throws IOException {
    assertSameAsGeneric(
        DURATION_UNION, PLAIN, null, out -> WrapperWire.writeNullableDuration(out, null));
    byte[] bytes = helperBinary(out -> WrapperWire.writeNullableDuration(out, null));
    assertNull(
        readBinary(DURATION_UNION, DURATION_UNION, bytes, WrapperWire::readNullableDuration));
  }

  @Test
  void durationReadsAWriterWithTheFieldsSwappedAndNanosBeyondOneSecond() throws IOException {
    Schema swapped =
        schema(
            "{\"type\":\"record\",\"name\":\"Duration\",\"namespace\":\"bijnagte.recordbuf.avro.wkt\","
                + "\"fields\":[{\"name\":\"nanos\",\"type\":\"int\"},"
                + "{\"name\":\"seconds\",\"type\":\"long\"}]}");
    GenericData.Record written = new GenericData.Record(swapped);
    written.put("seconds", 1L);
    written.put("nanos", 1_500_000_000);
    byte[] bytes = WireHarness.genericBinary(swapped, PLAIN, written);
    assertEquals(
        Duration.ofSeconds(1, 500_000_000),
        readBinary(swapped, DURATION, bytes, WrapperWire::readDuration));
  }

  // ---- Empty ----

  @Test
  void emptyRecordMatchesTheGenericRecord() throws IOException {
    GenericData.Record record = new GenericData.Record(EMPTY);
    assertSameAsGeneric(EMPTY, PLAIN, record, WrapperWire::writeEmpty);
    assertRoundTrips(EMPTY, Empty.instance(), WrapperWire::writeEmpty, WrapperWire::readEmpty);
  }

  @Test
  void nullableEmptyMatchesTheGenericUnion() throws IOException {
    assertSameAsGeneric(
        EMPTY_UNION,
        PLAIN,
        new GenericData.Record(schema(EMPTY_BODY)),
        out -> WrapperWire.writeNullableEmpty(out, Empty.instance()));
    assertSameAsGeneric(EMPTY_UNION, PLAIN, null, out -> WrapperWire.writeNullableEmpty(out, null));
    assertRoundTrips(
        EMPTY_UNION,
        Empty.instance(),
        out -> WrapperWire.writeNullableEmpty(out, Empty.instance()),
        WrapperWire::readNullableEmpty);
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableEmpty(out, null));
    assertNull(readBinary(EMPTY_UNION, EMPTY_UNION, absent, WrapperWire::readNullableEmpty));
  }

  // ---- Timestamp and logical-typed format fields ----

  private static final Schema TIMESTAMP =
      nullable("{\"type\":\"long\",\"logicalType\":\"timestamp-micros\"}");

  @Test
  void timestampMatchesAvrosConversionAndRoundTripsAtMicrosecondPrecision() throws IOException {
    Instant instant = Instant.ofEpochSecond(1_700_000_000, 123_456_000);
    assertSameAsGeneric(
        TIMESTAMP, LOGICAL, instant, out -> WrapperWire.writeNullableTimestamp(out, instant));
    assertRoundTrips(
        TIMESTAMP,
        instant,
        out -> WrapperWire.writeNullableTimestamp(out, instant),
        WrapperWire::readNullableInstant);
    Instant beforeEpoch = Instant.ofEpochSecond(-3, 500_000_000);
    assertSameAsGeneric(
        TIMESTAMP,
        LOGICAL,
        beforeEpoch,
        out -> WrapperWire.writeNullableTimestamp(out, beforeEpoch));
    assertRoundTrips(
        TIMESTAMP,
        beforeEpoch,
        out -> WrapperWire.writeNullableTimestamp(out, beforeEpoch),
        WrapperWire::readNullableInstant);
  }

  @Test
  void timestampDropsTheNanosecondRemainderAsTheWktBridgeDoes() throws IOException {
    Instant precise = Instant.ofEpochSecond(5, 1_234_567);
    byte[] bytes = helperBinary(out -> WrapperWire.writeNullableTimestamp(out, precise));
    assertEquals(
        Instant.ofEpochSecond(5, 1_234_000),
        readBinary(TIMESTAMP, TIMESTAMP, bytes, WrapperWire::readNullableInstant));
    Instant negative = Instant.ofEpochSecond(-1, 999_999_999);
    byte[] floored = helperBinary(out -> WrapperWire.writeNullableTimestamp(out, negative));
    assertEquals(
        Instant.ofEpochSecond(-1, 999_999_000),
        readBinary(TIMESTAMP, TIMESTAMP, floored, WrapperWire::readNullableInstant));
  }

  @Test
  void instantFieldRejectsTheNanosecondRemainder() throws IOException {
    Instant exact = Instant.ofEpochSecond(5, 1_000);
    assertSameAsGeneric(
        TIMESTAMP, LOGICAL, exact, out -> WrapperWire.writeNullableInstant(out, exact));
    assertRoundTrips(
        TIMESTAMP,
        exact,
        out -> WrapperWire.writeNullableInstant(out, exact),
        WrapperWire::readNullableInstant);
    Instant precise = Instant.ofEpochSecond(5, 1_234_567);
    assertThrows(
        IllegalArgumentException.class,
        () -> helperBinary(out -> WrapperWire.writeNullableInstant(out, precise)));
  }

  @Test
  void absentTimestampIsTheNullBranch() throws IOException {
    assertSameAsGeneric(
        TIMESTAMP, LOGICAL, null, out -> WrapperWire.writeNullableTimestamp(out, null));
    assertSameAsGeneric(
        TIMESTAMP, LOGICAL, null, out -> WrapperWire.writeNullableInstant(out, null));
    byte[] bytes = helperBinary(out -> WrapperWire.writeNullableInstant(out, null));
    assertNull(readBinary(TIMESTAMP, TIMESTAMP, bytes, WrapperWire::readNullableInstant));
  }

  @Test
  void localDateMatchesAvrosConversion() throws IOException {
    Schema schema = nullable("{\"type\":\"int\",\"logicalType\":\"date\"}");
    LocalDate date = LocalDate.of(1969, 7, 20);
    assertSameAsGeneric(schema, LOGICAL, date, out -> WrapperWire.writeNullableDate(out, date));
    assertRoundTrips(
        schema,
        date,
        out -> WrapperWire.writeNullableDate(out, date),
        WrapperWire::readNullableDate);
    assertSameAsGeneric(schema, LOGICAL, null, out -> WrapperWire.writeNullableDate(out, null));
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableDate(out, null));
    assertNull(readBinary(schema, schema, absent, WrapperWire::readNullableDate));
  }

  @Test
  void localTimeMatchesAvrosConversionAndRejectsTheNanosecondRemainder() throws IOException {
    Schema schema = nullable("{\"type\":\"long\",\"logicalType\":\"time-micros\"}");
    LocalTime time = LocalTime.of(23, 59, 58, 123_456_000);
    assertSameAsGeneric(schema, LOGICAL, time, out -> WrapperWire.writeNullableTime(out, time));
    assertRoundTrips(
        schema,
        time,
        out -> WrapperWire.writeNullableTime(out, time),
        WrapperWire::readNullableTime);
    assertSameAsGeneric(schema, LOGICAL, null, out -> WrapperWire.writeNullableTime(out, null));
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableTime(out, null));
    assertNull(readBinary(schema, schema, absent, WrapperWire::readNullableTime));
    LocalTime precise = LocalTime.of(1, 2, 3, 4);
    assertThrows(
        IllegalArgumentException.class,
        () -> helperBinary(out -> WrapperWire.writeNullableTime(out, precise)));
  }

  @Test
  void localDateTimeMatchesAvrosConversionAndRejectsTheNanosecondRemainder() throws IOException {
    Schema schema = nullable("{\"type\":\"long\",\"logicalType\":\"local-timestamp-micros\"}");
    LocalDateTime dateTime = LocalDateTime.of(1969, 12, 31, 23, 59, 59, 999_999_000);
    assertSameAsGeneric(
        schema, LOGICAL, dateTime, out -> WrapperWire.writeNullableDateTime(out, dateTime));
    assertRoundTrips(
        schema,
        dateTime,
        out -> WrapperWire.writeNullableDateTime(out, dateTime),
        WrapperWire::readNullableDateTime);
    assertSameAsGeneric(schema, LOGICAL, null, out -> WrapperWire.writeNullableDateTime(out, null));
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableDateTime(out, null));
    assertNull(readBinary(schema, schema, absent, WrapperWire::readNullableDateTime));
    LocalDateTime precise = LocalDateTime.of(2020, 1, 1, 0, 0, 0, 1);
    assertThrows(
        IllegalArgumentException.class,
        () -> helperBinary(out -> WrapperWire.writeNullableDateTime(out, precise)));
  }

  @Test
  void uuidMatchesAvrosConversion() throws IOException {
    Schema schema = nullable("{\"type\":\"string\",\"logicalType\":\"uuid\"}");
    UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
    assertSameAsGeneric(schema, LOGICAL, id, out -> WrapperWire.writeNullableUuid(out, id));
    assertRoundTrips(
        schema, id, out -> WrapperWire.writeNullableUuid(out, id), WrapperWire::readNullableUuid);
    assertSameAsGeneric(schema, LOGICAL, null, out -> WrapperWire.writeNullableUuid(out, null));
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableUuid(out, null));
    assertNull(readBinary(schema, schema, absent, WrapperWire::readNullableUuid));
  }

  // ---- format fields ----

  @Test
  void formatFieldWritesTheRegistryStringInAPlainOrNullableString() throws IOException {
    UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
    Schema plain = schema("\"string\"");
    assertSameAsGeneric(
        plain, PLAIN, id.toString(), out -> WrapperWire.writeFormat(out, UUID.class, id));
    assertRoundTrips(
        plain,
        id,
        out -> WrapperWire.writeFormat(out, UUID.class, id),
        in -> WrapperWire.readFormat(in, UUID.class));
    Schema union = nullable("\"string\"");
    assertSameAsGeneric(
        union, PLAIN, id.toString(), out -> WrapperWire.writeNullableFormat(out, UUID.class, id));
    assertSameAsGeneric(
        union, PLAIN, null, out -> WrapperWire.writeNullableFormat(out, UUID.class, null));
    assertRoundTrips(
        union,
        id,
        out -> WrapperWire.writeNullableFormat(out, UUID.class, id),
        in -> WrapperWire.readNullableFormat(in, UUID.class));
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableFormat(out, UUID.class, null));
    assertNull(
        readBinary(union, union, absent, in -> WrapperWire.readNullableFormat(in, UUID.class)));
  }

  // ---- nullable WKT wrapper unions ----

  private static <T> void assertNullableUnion(
      String type, T value, Write written, Read<T> read, Write absent) throws IOException {
    Schema union = nullable(type);
    assertSameAsGeneric(union, PLAIN, value, written);
    assertSameAsGeneric(union, PLAIN, null, absent);
    assertRoundTrips(union, value, written, read);
    assertNull(readBinary(union, union, helperBinary(absent), read));
  }

  @Test
  void nullableIntMatchesTheGenericUnion() throws IOException {
    assertNullableUnion(
        "\"int\"",
        -7,
        out -> WrapperWire.writeNullableInt(out, -7),
        WrapperWire::readNullableInt,
        out -> WrapperWire.writeNullableInt(out, null));
  }

  @Test
  void nullableLongMatchesTheGenericUnion() throws IOException {
    assertNullableUnion(
        "\"long\"",
        Long.MIN_VALUE,
        out -> WrapperWire.writeNullableLong(out, Long.MIN_VALUE),
        WrapperWire::readNullableLong,
        out -> WrapperWire.writeNullableLong(out, null));
  }

  @Test
  void nullableFloatMatchesTheGenericUnion() throws IOException {
    assertNullableUnion(
        "\"float\"",
        1.5f,
        out -> WrapperWire.writeNullableFloat(out, 1.5f),
        WrapperWire::readNullableFloat,
        out -> WrapperWire.writeNullableFloat(out, null));
  }

  @Test
  void nullableDoubleMatchesTheGenericUnion() throws IOException {
    assertNullableUnion(
        "\"double\"",
        -2.25,
        out -> WrapperWire.writeNullableDouble(out, -2.25),
        WrapperWire::readNullableDouble,
        out -> WrapperWire.writeNullableDouble(out, null));
  }

  @Test
  void nullableBooleanMatchesTheGenericUnion() throws IOException {
    assertNullableUnion(
        "\"boolean\"",
        true,
        out -> WrapperWire.writeNullableBoolean(out, true),
        WrapperWire::readNullableBoolean,
        out -> WrapperWire.writeNullableBoolean(out, null));
  }

  @Test
  void nullableStringMatchesTheGenericUnion() throws IOException {
    assertNullableUnion(
        "\"string\"",
        "héllo",
        out -> WrapperWire.writeNullableString(out, "héllo"),
        WrapperWire::readNullableString,
        out -> WrapperWire.writeNullableString(out, null));
  }

  @Test
  void nullableBytesMatchesTheGenericUnion() throws IOException {
    Bytes bytes = Bytes.of(new byte[] {0, 1, (byte) 0xFF});
    Schema union = nullable("\"bytes\"");
    assertSameAsGeneric(
        union,
        PLAIN,
        ByteBuffer.wrap(bytes.toByteArray()),
        out -> WrapperWire.writeNullableBytes(out, bytes));
    assertSameAsGeneric(union, PLAIN, null, out -> WrapperWire.writeNullableBytes(out, null));
    assertRoundTrips(
        union,
        bytes,
        out -> WrapperWire.writeNullableBytes(out, bytes),
        WrapperWire::readNullableBytes);
    assertNull(
        readBinary(
            union,
            union,
            helperBinary(out -> WrapperWire.writeNullableBytes(out, null)),
            WrapperWire::readNullableBytes));
  }

  @Test
  void plainBytesMatchTheGenericBytes() throws IOException {
    Bytes bytes = Bytes.of(new byte[] {4, 5, 6});
    Schema schema = schema("\"bytes\"");
    assertSameAsGeneric(
        schema,
        PLAIN,
        ByteBuffer.wrap(bytes.toByteArray()),
        out -> WrapperWire.writeBytes(out, bytes));
    assertRoundTrips(
        schema, bytes, out -> WrapperWire.writeBytes(out, bytes), WrapperWire::readBytes);
    assertSameAsGeneric(
        schema,
        PLAIN,
        ByteBuffer.wrap(new byte[0]),
        out -> WrapperWire.writeBytes(out, Bytes.empty()));
    assertRoundTrips(
        schema,
        Bytes.empty(),
        out -> WrapperWire.writeBytes(out, Bytes.empty()),
        WrapperWire::readBytes);
  }

  @Test
  void nullableIntReadsAPromotedWriter() throws IOException {
    Schema writer = nullable("\"int\"");
    Schema reader = nullable("\"long\"");
    byte[] bytes = helperBinary(out -> WrapperWire.writeNullableInt(out, 7));
    assertEquals(7L, readBinary(writer, reader, bytes, WrapperWire::readNullableLong));
  }

  // ---- FieldMask ----

  @Test
  void fieldMaskIsAJoinedStringAndAnEmptyMaskIsTheNullBranch() throws IOException {
    Schema union = nullable("\"string\"");
    FieldMask mask = FieldMask.of("a.b", "c");
    assertSameAsGeneric(
        union, PLAIN, "a.b,c", out -> WrapperWire.writeNullableFieldMask(out, mask));
    assertSameAsGeneric(
        union, PLAIN, null, out -> WrapperWire.writeNullableFieldMask(out, FieldMask.empty()));
    assertSameAsGeneric(union, PLAIN, null, out -> WrapperWire.writeNullableFieldMask(out, null));
    assertRoundTrips(
        union,
        mask,
        out -> WrapperWire.writeNullableFieldMask(out, mask),
        WrapperWire::readNullableFieldMask);
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableFieldMask(out, null));
    assertNull(readBinary(union, union, absent, WrapperWire::readNullableFieldMask));
  }

  @Test
  void fieldMaskOrEmptyReadsTheNullBranchAsTheEmptyMask() throws IOException {
    Schema union = nullable("\"string\"");
    byte[] absent = helperBinary(out -> WrapperWire.writeNullableFieldMask(out, null));
    assertEquals(
        FieldMask.empty(), readBinary(union, union, absent, WrapperWire::readFieldMaskOrEmpty));
    FieldMask mask = FieldMask.of("a");
    byte[] present = helperBinary(out -> WrapperWire.writeNullableFieldMask(out, mask));
    assertEquals(mask, readBinary(union, union, present, WrapperWire::readFieldMaskOrEmpty));
  }

  @Test
  void fieldMaskReadsABlankStringAsTheEmptyMask() throws IOException {
    Schema union = nullable("\"string\"");
    byte[] blank = helperBinary(out -> WrapperWire.writeNullableString(out, ""));
    assertEquals(
        FieldMask.empty(), readBinary(union, union, blank, WrapperWire::readNullableFieldMask));
  }

  @Test
  void jsonEncodingNamesTheUnionBranch() throws IOException {
    Duration duration = Duration.ofSeconds(1);
    assertEquals(
        "{\"bijnagte.recordbuf.avro.wkt.Duration\":{\"seconds\":1,\"nanos\":0}}",
        new String(
            helperJson(DURATION_UNION, out -> WrapperWire.writeNullableDuration(out, duration)),
            StandardCharsets.UTF_8));
  }
}
