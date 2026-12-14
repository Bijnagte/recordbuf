package bijnagte.recordbuf.fixture.avronative;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.avro.wrapper.RecordWrapper;
import bijnagte.recordbuf.fixture.graphqledges.DuoAvro;
import bijnagte.recordbuf.fixture.graphqledges.parts.rec.Badge;
import bijnagte.recordbuf.fixture.graphqledges.rec.Duo;
import bijnagte.recordbuf.fixture.graphqledges.rec.DuoAvroConverter;
import bijnagte.recordbuf.fixture.i32.SampleAvro;
import bijnagte.recordbuf.fixture.i32.rec.Sample;
import bijnagte.recordbuf.fixture.i32.rec.SampleAvroConverter;
import java.io.IOException;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

/**
 * The native mode's own API, which the fixtures no longer call now that they run on the wrappers:
 * the generated converter pair and Avro's SpecificCompiler classes, with no wrapper.
 */
class NativeAvroModeTest {

  @Test
  void aRecordConvertsToTheSpecificRecordAndBackThroughItsConverter() throws IOException {
    Sample original = Sample.builder().a(42).build();

    SampleAvro specific = SampleAvroConverter.fromRecord(original);

    assertEquals(42, specific.getA());
    assertEquals(original, SampleAvroConverter.toRecord(specific));
    ByteBuffer encoded = specific.toByteBuffer();
    assertEquals(original, SampleAvroConverter.toRecord(SampleAvro.fromByteBuffer(encoded)));
  }

  @Test
  void nativeModeGeneratesNoWrapper() {
    assertFalse(RecordWrapper.class.isAssignableFrom(SampleAvro.class));
    assertThrows(NoSuchMethodException.class, () -> SampleAvro.class.getMethod("record"));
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
}
