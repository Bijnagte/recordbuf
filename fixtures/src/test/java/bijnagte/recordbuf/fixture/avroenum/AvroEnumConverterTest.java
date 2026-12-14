package bijnagte.recordbuf.fixture.avroenum;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.avroenum.rec.Color;
import bijnagte.recordbuf.fixture.avroenum.rec.Sample;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The Avro enum handling of {@link Sample}'s wrapper: an enum travels as its constant's name, and a
 * name no constant has reads as the first constant (the record's {@code forNumber} fallback)
 * instead of failing.
 */
class AvroEnumConverterTest {

  @Test
  void undeclaredAvroEnumNamesConvertToTheFirstConstant() {
    SampleAvro s = new SampleAvro();
    s.put("kind", "NOT_DECLARED");
    s.put("color", "NOT_DECLARED");
    s.put("kinds", List.of("ALPHA", "NOT_DECLARED"));
    s.put("colors", List.of("NOT_DECLARED"));
    s.put("unknownFields", List.of());

    Sample r = s.record();

    assertEquals(Sample.Kind.KIND_ZERO, r.kind());
    assertEquals(Color.COLOR_UNSPECIFIED, r.color());
    assertEquals(List.of(Sample.Kind.ALPHA, Sample.Kind.KIND_ZERO), r.kinds());
    assertEquals(List.of(Color.COLOR_UNSPECIFIED), r.colors());
  }

  @Test
  void anUnsetEnumWritesTheFirstConstantName() {
    Sample r = Sample.builder().build();

    SampleAvro s = SampleAvro.of(r);

    assertEquals("KIND_ZERO", s.get("kind").toString());
    assertEquals("COLOR_UNSPECIFIED", s.get("color").toString());
  }
}
