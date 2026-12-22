package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import bijnagte.recordbuf.fixture.all.rec.Combined;
import bijnagte.recordbuf.fixture.all.rec.Enums;
import bijnagte.recordbuf.fixture.all.rec.Nesting;
import bijnagte.recordbuf.fixture.all.rec.Nesting.NestingCodec;
import bijnagte.recordbuf.fixture.all.rec.Part;
import bijnagte.recordbuf.fixture.golden.format.ReferenceMessages;
import com.google.protobuf.DynamicMessage;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The checks that hold only for the records' own codec (direct proto mode), over the all-cases
 * messages: unknown fields kept in wire order, enum numbers no constant has, and a builder-built
 * value through the generated codec. They replace {@code UnknownFieldWireOrderTest}, {@code
 * UndeclaredEnumNumbersCodecTest} and the codec check of {@code MessageBuilderTest}.
 */
class AllCasesDirectTest {

  private static final String ENUMS = "bijnagte.recordbuf.fixture.all.Enums";

  /**
   * Two unknown fields appended in wire order capture in that order and re-emit in the same order,
   * which protobuf-java does not do (it serializes unknown fields in ascending field number).
   */
  @Test
  void multipleUnknownFieldsPreserveWireOrder() throws Exception {
    byte[] withUnknown = CombinedCases.multipleWireOrderBytes();

    Combined parsed = CombinedCases.decode(withUnknown);

    var fields = parsed.unknownFields().fields();
    assertEquals(2, fields.size());
    assertEquals(
        CombinedCases.UNKNOWN_VARINT_FIELD,
        fields.get(0).fieldNumber(),
        "first-seen captures first");
    assertEquals(
        CombinedCases.UNKNOWN_LENGTH_FIELD,
        fields.get(1).fieldNumber(),
        "second-seen captures second");
    assertArrayEquals(
        withUnknown, parsed.toByteArray(), "ordered unknown fields re-emit in wire order");
  }

  /**
   * A message whose singular, repeated, unpacked and oneof enums each hold an undeclared number.
   */
  private static DynamicMessage reference() {
    return ReferenceMessages.builder(ENUMS)
        .set("kind", 99)
        .add("packed_kinds", Enums.Kind.ALPHA.getNumber())
        .add("packed_kinds", 77)
        .add("unpacked_kinds", 88)
        .set("picked", 55)
        .build();
  }

  /**
   * An enum number no constant has stays out of the record's enum fields and rides the
   * unknown-field carrier, and the decoder does not invent the first constant.
   */
  @Test
  void undeclaredEnumNumbers_rideTheCarrier() throws Exception {
    Enums record = Enums.fromBytes(reference().toByteArray());

    assertEquals(Enums.Kind.KIND_ZERO, record.kind());
    assertEquals(List.of(Enums.Kind.ALPHA), record.packedKinds());
    assertEquals(List.of(), record.unpackedKinds());
    assertNull(record.choice());
    assertEquals(
        List.of(2L, 3L, 5L, 9L),
        record.unknownFields().fields().stream()
            .map(field -> (long) field.fieldNumber())
            .sorted()
            .toList());
  }

  /** The numbers survive a re-encode: the reference reads the same message. */
  @Test
  void undeclaredEnumNumbers_surviveTheRoundTrip() throws Exception {
    Enums record = Enums.fromBytes(reference().toByteArray());

    assertEquals(reference(), ReferenceMessages.parse(ENUMS, record.toByteArray()));
  }

  /** A plain enum set to its zero constant, or not set, is that constant again after a decode. */
  @Test
  void aZeroEnumRoundTrips() throws Exception {
    Enums set = Enums.builder().kind(Enums.Kind.KIND_ZERO).build();

    assertEquals(Enums.builder().build(), set);
    assertEquals(set, Enums.fromBytes(set.toByteArray()));
    assertEquals(Enums.Kind.KIND_ZERO, Enums.fromBytes(new byte[0]).kind());
  }

  @Test
  void aBuilderBuiltValueRoundTripsThroughTheCodec() throws Exception {
    Nesting v =
        Nesting.builder()
            .single(Part.builder().id(7).name("seven").build())
            .items(List.of(Part.builder().id(1).name("one").build()))
            .build();

    assertEquals(v, NestingCodec.decode(NestingCodec.encode(v)));
  }
}
