package bijnagte.recordbuf.fixture.all;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.all.rec.Combined;
import bijnagte.recordbuf.runtime.UnknownField;
import bijnagte.recordbuf.runtime.UnknownFields;
import bijnagte.recordbuf.runtime.WireType;
import org.junit.jupiter.api.Test;

/**
 * The unknown-field carrier over {@link Combined}, which the {@code combined} family's {@code
 * UnknownFieldRoundTripTest} asserted over {@code Compat}: a field the schema does not declare is
 * captured, inspectable by its raw value, and re-emitted byte for byte. It runs in both modules (a
 * native record carries the fields through its protobuf-java parse). The wire-order check, which
 * holds only for the direct codec, is in {@code AllCasesDirectTest}.
 */
class AllCasesUnknownFieldsTest {

  /**
   * A varint unknown field is captured as a {@link WireType#VARINT} occurrence, inspectable by its raw
   * value, and re-emitted so the record's re-encode is byte-identical to the original
   * (unknown-bearing) bytes.
   */
  @Test
  void varintUnknownFieldIsCapturedAndReemitted() throws Exception {
    byte[] withUnknown = CombinedCases.withUnknownVarint(CombinedCases.knownBytes());

    Combined parsed = CombinedCases.decode(withUnknown);

    UnknownFields unknownFields = parsed.unknownFields();
    assertEquals(
        1, unknownFields.fields().size(), "the unknown varint field must be captured, not dropped");
    UnknownField captured = unknownFields.fields().get(0);
    assertEquals(
        CombinedCases.UNKNOWN_VARINT_FIELD,
        captured.fieldNumber(),
        "field number captured verbatim");
    assertEquals(
        WireType.VARINT,
        captured.wireType(),
        "a varint occurrence is captured as VARINT (its on-wire shape)");
    assertEquals(
        CombinedCases.UNKNOWN_VARINT_VALUE,
        captured.asLong(),
        "captured varint is readable by its value");
    assertArrayEquals(
        withUnknown,
        parsed.toByteArray(),
        "re-emitting the captured unknown field must be byte-for-byte identical");
  }

  /**
   * A length-delimited unknown field is captured and its raw bytes surfaced as a string via the
   * wire-honest {@link UnknownField#asString()}, and re-emitted byte-identically.
   */
  @Test
  void lengthDelimitedUnknownFieldIsCapturedInspectedAndReemitted() throws Exception {
    byte[] withUnknown =
        CombinedCases.withUnknownLengthDelimited(
            CombinedCases.knownFxBytes(), CombinedCases.UNKNOWN_LENGTH_VALUE);

    Combined parsed = CombinedCases.decode(withUnknown);

    UnknownField captured = parsed.unknownFields().fields().get(0);
    assertEquals(CombinedCases.UNKNOWN_LENGTH_FIELD, captured.fieldNumber());
    assertEquals(WireType.LENGTH_DELIMITED, captured.wireType());
    assertEquals(
        CombinedCases.UNKNOWN_LENGTH_VALUE,
        captured.asString(),
        "a length-delimited value's raw bytes are surfaced as UTF-8 text, wire-honestly");
    assertArrayEquals(
        withUnknown,
        parsed.toByteArray(),
        "the captured length-delimited unknown field re-emits byte-for-byte");
  }

  /**
   * A record that decodes no unknown fields carries the shared empty carrier and re-encodes to the
   * identical known bytes -- the common path the feature costs nothing on.
   */
  @Test
  void decodeWithoutUnknownFieldsCarriesEmptyCarrier() throws Exception {
    byte[] known = CombinedCases.knownBytes();

    Combined parsed = CombinedCases.decode(known);

    assertTrue(parsed.unknownFields().isEmpty(), "no unknown fields on the wire => empty carrier");
    assertArrayEquals(
        known, parsed.toByteArray(), "no unknown fields => re-encode is byte-identical");
  }
}
