package bijnagte.recordbuf.fixture.avrosingular;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.avrosingular.rec.Sample;
import bijnagte.recordbuf.runtime.Bytes;
import java.nio.ByteBuffer;
import java.time.Duration;
import org.apache.avro.generic.IndexedRecord;
import org.junit.jupiter.api.Test;

/**
 * The generated {@code SampleAvro} wrapper for the {@code avrosingular} probe, driven directly with
 * Avro data whose singular {@code BytesValue} and {@code Duration} hold values the golden matrix
 * does not reach: a {@code ByteBuffer} whose position is past zero, and a negative duration with a
 * fraction.
 */
class SampleAvroConverterTest {

  @Test
  void record_readsBytesFromThePositionAndKeepsTheNegativeDuration() {
    // The backing array's first byte lies before the position, so only {1, 2, 3} is the value.
    ByteBuffer blob = ByteBuffer.wrap(new byte[] {9, 1, 2, 3}).position(1);
    SampleAvro avro = new SampleAvro();
    avro.put("blob", blob);
    avro.put("span", new bijnagte.recordbuf.avro.wkt.Duration(-2L, 500_000_000));

    Sample record = avro.record();

    assertArrayEquals(new byte[] {1, 2, 3}, record.blob().toByteArray());
    assertEquals(Duration.ofMillis(-1_500), record.span());
  }

  @Test
  void of_writesTheFloorPairAndTheBytesOfTheValue() {
    Sample record =
        Sample.builder()
            .span(Duration.ofMillis(-1_500))
            .blob(Bytes.of(new byte[] {1, 2, 3}))
            .build();

    SampleAvro avro = SampleAvro.of(record);

    // -1.5s as seconds plus a non-negative fraction: -2 seconds and +0.5 seconds.
    IndexedRecord span = (IndexedRecord) avro.get("span");
    assertEquals(-2L, span.get(0));
    assertEquals(500_000_000, span.get(1));
    assertArrayEquals(new byte[] {1, 2, 3}, remaining((ByteBuffer) avro.get("blob")));
  }

  /** The bytes between a buffer's position and its limit, leaving the buffer's position as is. */
  private static byte[] remaining(ByteBuffer buffer) {
    byte[] out = new byte[buffer.remaining()];
    buffer.duplicate().get(out);
    return out;
  }
}
