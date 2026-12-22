package bijnagte.recordbuf.avro.wrapper;

import static bijnagte.recordbuf.avro.wrapper.WireHarness.assertRoundTrips;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.assertSameAsGeneric;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.helperBinary;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.readBinary;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.readJson;
import static bijnagte.recordbuf.avro.wrapper.WireHarness.schema;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.apache.avro.AvroTypeException;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.junit.jupiter.api.Test;

/**
 * The wire helpers write what Avro's generic writer writes and read through a resolving decoder.
 */
class WrapperWireTest {

  private static final GenericData PLAIN = GenericData.get();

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
  private static final Schema ENVELOPE = schema(ENVELOPE_BODY);

  private static final String DURATION_BODY =
      "{\"type\":\"record\",\"name\":\"Duration\",\"namespace\":\"bijnagte.recordbuf.avro.wkt\","
          + "\"fields\":[{\"name\":\"seconds\",\"type\":\"long\"},"
          + "{\"name\":\"nanos\",\"type\":\"int\"}]}";
  private static final Schema DURATION = schema(DURATION_BODY);

  private static final String EMPTY_BODY =
      "{\"type\":\"record\",\"name\":\"Empty\",\"namespace\":\"bijnagte.recordbuf.avro.wkt\","
          + "\"fields\":[]}";
  private static final Schema EMPTY = schema(EMPTY_BODY);

  private static Schema nullable(String type) {
    return schema("[\"null\"," + type + "]");
  }

  // ---- null-first union branch ----

  @Test
  void nullFirstBranchReadsPresence() throws IOException {
    Schema union = nullable("\"string\"");
    byte[] absent =
        helperBinary(out -> {
          out.writeIndex(0);
          out.writeNull();
        });
    assertEquals(false, readBinary(union, union, absent, WrapperWire::readNullFirstBranch));
    byte[] present =
        helperBinary(out -> {
          out.writeIndex(1);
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

  // ---- format fields ----

  @Test
  void formatFieldWritesTheRegistryString() throws IOException {
    UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
    Schema plain = schema("\"string\"");
    assertSameAsGeneric(
        plain, PLAIN, id.toString(), out -> WrapperWire.writeFormat(out, UUID.class, id));
    assertRoundTrips(
        plain,
        id,
        out -> WrapperWire.writeFormat(out, UUID.class, id),
        in -> WrapperWire.readFormat(in, UUID.class));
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
            new UnknownField(1, WireType.VARINT, new byte[] {(byte) 0x96, 0x01}),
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
    written.put("wireType", "VARINT");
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
    Duration minusOneAndAHalf = Duration.ofMillis(-1_500);
    assertSameAsGeneric(
        DURATION,
        PLAIN,
        durationRecord(-2, 500_000_000),
        out -> WrapperWire.writeDuration(out, minusOneAndAHalf));
    assertRoundTrips(
        DURATION,
        minusOneAndAHalf,
        out -> WrapperWire.writeDuration(out, minusOneAndAHalf),
        WrapperWire::readDuration);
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

  // ---- Timestamp and logical-typed format fields ----

  // ---- format fields ----

  // ---- nullable WKT wrapper unions ----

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

  // ---- FieldMask ----

}
