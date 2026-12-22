package bijnagte.recordbuf.avro.wrapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.Empty;
import bijnagte.recordbuf.runtime.FieldMask;
import bijnagte.recordbuf.runtime.UnknownFields;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.util.Utf8;
import org.junit.jupiter.api.Test;

/** The put-input converters accept Avro's base forms and the converted logical forms. */
class WrapperValuesTest {

  private static final Schema ARRAY =
      new Schema.Parser().parse("{\"type\":\"array\",\"items\":\"string\"}");

  @Test
  void stringTakesAnyCharSequence() {
    assertEquals("a", WrapperValues.string(new Utf8("a")));
    assertEquals("b", WrapperValues.string("b"));
    assertEquals("c", WrapperValues.string(CharBuffer.wrap("c")));
    String same = "d";
    assertSame(same, WrapperValues.string(same));
  }

  @Test
  void stringRejectsOtherTypes() {
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.string(5));
  }

  @Test
  void bytesTakesAByteBufferAWholeArrayOrBytes() {
    byte[] backing = {9, 1, 2, 3, 9};
    ByteBuffer view = ByteBuffer.wrap(backing, 1, 3);
    assertEquals(Bytes.of(new byte[] {1, 2, 3}), WrapperValues.bytes(view));
    assertEquals(1, view.position());
    assertEquals(Bytes.of(new byte[] {4}), WrapperValues.bytes(new byte[] {4}));
    Bytes bytes = Bytes.of(new byte[] {5});
    assertSame(bytes, WrapperValues.bytes(bytes));
    assertEquals(Bytes.empty(), WrapperValues.bytes(ByteBuffer.allocate(0)));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.bytes("no"));
  }

  @Test
  void byteBufferIsACopyThatAReaderMayOverwrite() {
    Bytes bytes = Bytes.of(new byte[] {1, 2, 3});
    ByteBuffer handed = WrapperValues.byteBuffer(bytes);
    handed.put(0, (byte) 99);
    assertArrayEquals(new byte[] {1, 2, 3}, bytes.toByteArray());
    assertEquals(3, handed.remaining());
    assertEquals(0, WrapperValues.byteBuffer(Bytes.empty()).remaining());
  }

  @Test
  void listTakesAvroArraysAndPlainListsAndConvertsEachElement() {
    GenericData.Array<Utf8> array = new GenericData.Array<>(2, ARRAY);
    array.add(new Utf8("a"));
    array.add(new Utf8("b"));
    List<String> fromArray = WrapperValues.list(array, WrapperValues::string);
    assertEquals(List.of("a", "b"), fromArray);
    fromArray.add("mutable");
    assertEquals(2, array.size());
    assertEquals(List.of("c"), WrapperValues.list(List.of("c"), WrapperValues::string));
    assertThrows(
        IllegalArgumentException.class, () -> WrapperValues.list("no", WrapperValues::string));
  }

  @Test
  void mapConvertsKeysAndValuesKeepingTheOrder() {
    Map<Object, Object> source = new LinkedHashMap<>();
    source.put(new Utf8("b"), 2);
    source.put(new Utf8("a"), 1);
    Map<String, Integer> converted =
        WrapperValues.map(source, WrapperValues::string, value -> (Integer) value);
    assertEquals(List.of("b", "a"), new ArrayList<>(converted.keySet()));
    assertEquals(1, converted.get("a"));
    assertThrows(
        IllegalArgumentException.class,
        () -> WrapperValues.map("no", WrapperValues::string, value -> value));
  }

  @Test
  void instantTakesTheConvertedAndTheBaseForm() {
    Instant instant = Instant.ofEpochSecond(5, 123_000);
    assertSame(instant, WrapperValues.instant(instant));
    assertEquals(instant, WrapperValues.instant(5_000_123L));
    assertEquals(Instant.ofEpochSecond(-1, 999_999_000), WrapperValues.instant(-1L));
    assertEquals(instant, WrapperValues.instant((Object) 5_000_123L));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.instant("no"));
  }

  @Test
  void localDateTakesTheConvertedAndTheBaseForm() {
    LocalDate date = LocalDate.of(2020, 2, 29);
    assertSame(date, WrapperValues.localDate(date));
    assertEquals(date, WrapperValues.localDate((int) date.toEpochDay()));
    assertEquals(date, WrapperValues.localDate((Object) (int) date.toEpochDay()));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.localDate("no"));
  }

  @Test
  void localTimeTakesTheConvertedAndTheBaseForm() {
    LocalTime time = LocalTime.of(1, 2, 3, 4_000);
    assertSame(time, WrapperValues.localTime(time));
    assertEquals(time, WrapperValues.localTime(time.toNanoOfDay() / 1_000));
    assertEquals(time, WrapperValues.localTime((Object) (time.toNanoOfDay() / 1_000)));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.localTime("no"));
  }

  @Test
  void localDateTimeTakesTheConvertedAndTheBaseForm() {
    LocalDateTime dateTime = LocalDateTime.of(1960, 1, 2, 3, 4, 5, 6_000);
    assertSame(dateTime, WrapperValues.localDateTime(dateTime));
    long micros = dateTime.toEpochSecond(ZoneOffset.UTC) * 1_000_000L + 6;
    assertEquals(dateTime, WrapperValues.localDateTime(micros));
    assertEquals(dateTime, WrapperValues.localDateTime((Object) micros));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.localDateTime("no"));
  }

  @Test
  void uuidTakesTheConvertedAndTheBaseForm() {
    UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
    assertSame(id, WrapperValues.uuid(id));
    assertEquals(id, WrapperValues.uuid(new Utf8(id.toString())));
    assertEquals(id, WrapperValues.uuid(id.toString()));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.uuid(5));
  }

  @Test
  void logicalValuesWriteTheirBaseForm() {
    assertEquals(5_000_123L, WrapperValues.timestampMicros(Instant.ofEpochSecond(5, 123_999)));
    assertEquals(-1L, WrapperValues.timestampMicros(Instant.ofEpochSecond(-1, 999_999_999)));
    assertEquals(5_000_123L, WrapperValues.instantMicros(Instant.ofEpochSecond(5, 123_000)));
    assertThrows(
        IllegalArgumentException.class,
        () -> WrapperValues.instantMicros(Instant.ofEpochSecond(5, 123_999)));
    assertEquals(-1, WrapperValues.epochDay(LocalDate.of(1969, 12, 31)));
    assertEquals(1_000L, WrapperValues.timeMicros(LocalTime.of(0, 0, 0, 1_000_000)));
    assertThrows(
        IllegalArgumentException.class, () -> WrapperValues.timeMicros(LocalTime.of(0, 0, 0, 1)));
    assertEquals(
        1_000_000L, WrapperValues.dateTimeMicros(LocalDateTime.of(1970, 1, 1, 0, 0, 1, 0)));
    assertThrows(
        IllegalArgumentException.class,
        () -> WrapperValues.dateTimeMicros(LocalDateTime.of(1970, 1, 1, 0, 0, 1, 1)));
  }

  @Test
  void copyListReturnsAFreshMutableAvroArrayEveryTime() {
    List<String> owned = List.of("a", "b");
    GenericData.Array<Object> first = WrapperValues.copyList(owned, ARRAY);
    first.clear();
    first.add("z");
    assertEquals(List.of("a", "b"), owned);
    GenericData.Array<Object> second = WrapperValues.copyList(owned, ARRAY);
    assertNotSame(first, second);
    assertEquals(List.of("a", "b"), second);
    assertEquals(ARRAY, second.getSchema());
  }

  @Test
  void copyListConvertsEachElementToItsAvroForm() {
    GenericData.Array<Object> converted =
        WrapperValues.copyList(List.of(Bytes.of(new byte[] {1})), ARRAY, WrapperValues::byteBuffer);
    assertEquals(ByteBuffer.wrap(new byte[] {1}), converted.get(0));
    assertTrue(WrapperValues.copyList(List.of(), ARRAY).isEmpty());
  }

  @Test
  void copyMapReturnsAFreshMutableMapEveryTime() {
    Map<String, Integer> owned = Map.of("a", 1);
    Map<String, Object> first = WrapperValues.copyMap(owned);
    first.clear();
    first.put("z", 26);
    assertEquals(Map.of("a", 1), owned);
    Map<String, Object> second = WrapperValues.copyMap(owned);
    assertNotSame(first, second);
    assertTrue(second instanceof HashMap);
    assertEquals(Map.of("a", 1), second);
    assertFalse(second.isEmpty());
  }

  @Test
  void copyMapConvertsKeysAndValuesToTheirAvroForms() {
    Map<UUID, Bytes> owned = new LinkedHashMap<>();
    UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
    owned.put(id, Bytes.of(new byte[] {7}));
    Map<String, Object> converted =
        WrapperValues.copyMap(owned, UUID::toString, WrapperValues::byteBuffer);
    assertEquals(ByteBuffer.wrap(new byte[] {7}), converted.get(id.toString()));
  }

  private enum Color {
    RED,
    GREEN
  }

  @Test
  void fieldMaskReadsCommaJoinedPathsAndNullAsTheEmptyMask() {
    assertEquals(FieldMask.of("a", "b.c"), WrapperValues.fieldMask(new Utf8("a,b.c")));
    assertEquals(FieldMask.empty(), WrapperValues.fieldMask(null));
  }

  @Test
  void firstConstantIsTheFirstDeclaredConstant() {
    assertSame(Color.RED, WrapperValues.firstConstant(Color.values()));
  }

  @Test
  void enumByNameFindsTheConstantAndFallsBackToTheFirst() {
    assertSame(Color.GREEN, WrapperValues.enumByName(Color.values(), "GREEN"));
    assertSame(Color.RED, WrapperValues.enumByName(Color.values(), "PURPLE"));
  }

  private static final Schema PAIR =
      new Schema.Parser()
          .parse(
              "{\"type\":\"record\",\"name\":\"Pair\",\"fields\":["
                  + "{\"name\":\"key\",\"type\":\"int\"},{\"name\":\"value\",\"type\":\"string\"}]}");

  private static GenericData.Record pair(int key, String value) {
    GenericData.Record record = new GenericData.Record(PAIR);
    record.put(0, key);
    record.put(1, new Utf8(value));
    return record;
  }

  @Test
  void durationTakesADurationOrARecordOfSecondsAndNanos() {
    Duration whole = Duration.ofSeconds(5, 7);
    assertSame(whole, WrapperValues.duration(whole));
    Schema schema =
        new Schema.Parser()
            .parse(
                "{\"type\":\"record\",\"name\":\"D\",\"fields\":["
                    + "{\"name\":\"seconds\",\"type\":\"long\"},"
                    + "{\"name\":\"nanos\",\"type\":\"int\"}]}");
    GenericData.Record record = new GenericData.Record(schema);
    record.put(0, -2L);
    record.put(1, 500_000_000);
    assertEquals(Duration.ofMillis(-1_500), WrapperValues.duration(record));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.duration("5s"));
  }

  @Test
  void emptyTakesTheValueOrItsRecord() {
    assertSame(Empty.instance(), WrapperValues.empty(Empty.instance()));
    Schema schema = new Schema.Parser().parse("{\"type\":\"record\",\"name\":\"E\",\"fields\":[]}");
    assertSame(Empty.instance(), WrapperValues.empty(new GenericData.Record(schema)));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.empty("e"));
  }

  @Test
  void envelopeTakesAnEnvelopeOrItsRecord() {
    DynamicEnvelope envelope = DynamicEnvelope.json("google.protobuf.Struct", "{}");
    assertSame(envelope, WrapperValues.envelope(envelope));
    Schema schema =
        new Schema.Parser()
            .parse(
                "{\"type\":\"record\",\"name\":\"Env\",\"fields\":["
                    + "{\"name\":\"format\",\"type\":\"string\"},"
                    + "{\"name\":\"contentType\",\"type\":\"string\"},"
                    + "{\"name\":\"payload\",\"type\":\"string\"}]}");
    GenericData.Record record = new GenericData.Record(schema);
    record.put(0, new Utf8("json"));
    record.put(1, new Utf8("google.protobuf.Struct"));
    record.put(2, new Utf8("{}"));
    assertEquals(envelope, WrapperValues.envelope(record));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.envelope(1));
  }

  @Test
  void pairsBuildAMapInArrayOrderAndTheLaterKeyWins() {
    Map<Integer, String> map =
        WrapperValues.pairs(
            List.of(pair(2, "b"), pair(1, "a"), pair(2, "c")),
            key -> (Integer) key,
            WrapperValues::string);
    assertEquals(List.of(2, 1), List.copyOf(map.keySet()));
    assertEquals("c", map.get(2));
    assertThrows(
        IllegalArgumentException.class,
        () -> WrapperValues.pairs("x", key -> key, WrapperValues::string));
    assertThrows(
        IllegalArgumentException.class,
        () -> WrapperValues.pairs(List.of("x"), key -> key, WrapperValues::string));
  }

  @Test
  void unknownFieldsTakeACollectionOfEntryRecords() {
    Schema entry =
        new Schema.Parser()
            .parse(
                "{\"type\":\"record\",\"name\":\"U\",\"fields\":["
                    + "{\"name\":\"number\",\"type\":\"int\"},"
                    + "{\"name\":\"wireType\",\"type\":\"string\"},"
                    + "{\"name\":\"value\",\"type\":[\"null\",\"long\",\"bytes\"]}]}");
    GenericData.Record record = new GenericData.Record(entry);
    record.put(0, 7);
    record.put(1, new Utf8("VARINT"));
    record.put(2, ByteBuffer.wrap(new byte[] {1}));
    UnknownFields fields = WrapperValues.unknownFields(List.of(record));
    assertEquals(1, fields.fields().size());
    assertEquals(7, fields.fields().get(0).fieldNumber());
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.unknownFields("x"));
    assertThrows(IllegalArgumentException.class, () -> WrapperValues.unknownFields(List.of("x")));
  }
}
