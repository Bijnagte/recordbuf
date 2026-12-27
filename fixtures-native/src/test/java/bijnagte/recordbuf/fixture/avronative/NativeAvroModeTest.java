package bijnagte.recordbuf.fixture.avronative;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.avro.wrapper.RecordWrapper;
import bijnagte.recordbuf.fixture.all.MapFormattedAvro;
import bijnagte.recordbuf.fixture.all.ScalarsAvro;
import bijnagte.recordbuf.fixture.all.rec.MapFormatted;
import bijnagte.recordbuf.fixture.all.rec.MapFormattedAvroConverter;
import bijnagte.recordbuf.fixture.all.rec.Scalars;
import bijnagte.recordbuf.fixture.all.rec.ScalarsAvroConverter;
import bijnagte.recordbuf.fixture.graphqledges.DuoAvro;
import bijnagte.recordbuf.fixture.graphqledges.parts.rec.Badge;
import bijnagte.recordbuf.fixture.graphqledges.rec.Duo;
import bijnagte.recordbuf.fixture.graphqledges.rec.DuoAvroConverter;
import bijnagte.recordbuf.runtime.Bytes;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The native mode's own API, which the fixtures no longer call now that they run on the wrappers:
 * the generated converter pair and Avro's SpecificCompiler classes, with no wrapper.
 */
class NativeAvroModeTest {

  @Test
  void aRecordConvertsToTheSpecificRecordAndBackThroughItsConverter() throws IOException {
    Scalars original = Scalars.builder().i32(42).build();

    ScalarsAvro specific = ScalarsAvroConverter.fromRecord(original);

    assertEquals(42, specific.getI32());
    assertEquals(original, ScalarsAvroConverter.toRecord(specific));
    ByteBuffer encoded = specific.toByteBuffer();
    assertEquals(original, ScalarsAvroConverter.toRecord(ScalarsAvro.fromByteBuffer(encoded)));
  }

  @Test
  void nativeModeGeneratesNoWrapper() {
    assertFalse(RecordWrapper.class.isAssignableFrom(ScalarsAvro.class));
    assertThrows(NoSuchMethodException.class, () -> ScalarsAvro.class.getMethod("record"));
  }

  /**
   * A oneof whose two cases hold the same message rides its dedicated tag-and-value record, so each
   * case reads back as itself.
   */
  @Test
  void aOneofWithTheSameMessageInTwoCasesKeepsEachCaseThroughTheConverter() throws IOException {
    Badge badge = Badge.builder().label("b").build();
    for (Duo.Pair pair :
        new Duo.Pair[] {new Duo.Pair.LeftValue(badge), new Duo.Pair.RightValue(badge)}) {
      Duo record = Duo.builder().pair(pair).build();

      ByteBuffer encoded = DuoAvroConverter.fromRecord(record).toByteBuffer();
      Duo back = DuoAvroConverter.toRecord(DuoAvro.fromByteBuffer(encoded));

      assertEquals(record, back);
      assertInstanceOf(pair.getClass(), back.pair());
    }
  }

  /** A buffer that is a window on a larger array, as an application may set it. */
  @Test
  void bytesAreReadFromThePositionOfTheirBuffer() {
    ScalarsAvro specific = ScalarsAvroConverter.fromRecord(Scalars.builder().build());
    ByteBuffer window = ByteBuffer.wrap(new byte[] {9, 9, 1, 2, 9});
    specific.setBlob(window.position(2).limit(4));

    Bytes blob = ScalarsAvroConverter.toRecord(specific).blob();

    assertEquals(Bytes.of(new byte[] {1, 2}), blob);
  }

  /** As duplicate keys on the wire do. */
  @Test
  void theLaterOfTwoKeysThatParseAlikeWins() {
    String uid = "0a1b2c3d-0000-4000-8000-00000000000f";
    Map<CharSequence, CharSequence> entries = new LinkedHashMap<>();
    entries.put(uid, "first");
    entries.put(uid.toUpperCase(Locale.ROOT), "second");
    MapFormattedAvro specific =
        MapFormattedAvroConverter.fromRecord(MapFormatted.builder().build());
    specific.setByUid(entries);

    assertEquals(
        Map.of(UUID.fromString(uid), "second"),
        MapFormattedAvroConverter.toRecord(specific).byUid());
  }

  /** Avro reads into the buffers of the object it is given, which must not be the record's. */
  @Test
  void readingIntoAConvertedObjectLeavesTheRecordAlone() throws IOException {
    Scalars record = Scalars.builder().blob(Bytes.of(new byte[] {1, 2, 3})).build();
    Scalars other = Scalars.builder().blob(Bytes.of(new byte[] {7, 8, 9})).build();
    ScalarsAvro specific = ScalarsAvroConverter.fromRecord(record);
    ByteBuffer encoded = ScalarsAvroConverter.fromRecord(other).toByteBuffer();

    ScalarsAvro reused = ScalarsAvro.getDecoder().decode(encoded, specific);

    assertEquals(other, ScalarsAvroConverter.toRecord(reused));
    assertEquals(Bytes.of(new byte[] {1, 2, 3}), record.blob());
  }
}
