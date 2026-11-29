package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.fixture.javatype.rec.FormatFields;
import bijnagte.recordbuf.fixture.javatype.rec.FormatFields.FormatFieldsCodec;
import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Account.AccountCodec;
import bijnagte.recordbuf.fixture.validation.rec.Address;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A known field number that arrives with an unexpected wire type is kept as an unknown field and
 * re-emitted on encode, as protobuf-java does, rather than being misread as the declared type.
 */
class WireTypeMismatchTest {

  private static Account validAccount() {
    return Account.builder()
        .born(Instant.parse("2000-01-01T00:00:00Z"))
        .address(Address.builder().street("Main St").build())
        .build();
  }

  @Test
  void varintForAStringFormatField_isKeptAsAnUnknownFieldAndMatchesProtobufJava()
      throws IOException {
    // Field 1 (uid) expects a length-delimited string; the wire sends a varint.
    byte[] wire = concat(tag(1, 0), new byte[] {0x05});

    FormatFields decoded = FormatFieldsCodec.decode(wire);

    assertNull(decoded.uid());
    assertFalse(decoded.unknownFields().isEmpty());
    assertArrayEquals(wire, decoded.toByteArray());

    bijnagte.recordbuf.fixture.javatype.FormatFields reference =
        bijnagte.recordbuf.fixture.javatype.FormatFields.parseFrom(wire);
    assertFalse(reference.getUnknownFields().asMap().isEmpty());
    assertArrayEquals(reference.toByteArray(), decoded.toByteArray());
  }

  @Test
  void fixed64ForAFormatOneofMember_isKeptAsAnUnknownFieldAndMatchesProtobufJava()
      throws IOException {
    // Field 6 (homepage, a oneof member) expects a string; the wire sends a fixed64.
    byte[] wire = concat(tag(6, 1), new byte[8]);

    FormatFields decoded = FormatFieldsCodec.decode(wire);

    assertNull(decoded.contact());
    assertFalse(decoded.unknownFields().isEmpty());
    assertArrayEquals(wire, decoded.toByteArray());
    assertArrayEquals(
        bijnagte.recordbuf.fixture.javatype.FormatFields.parseFrom(wire).toByteArray(),
        decoded.toByteArray());
  }

  @Test
  void fixed32ForAScalarField_leavesTheDefaultAndKeepsTheBytes() throws IOException {
    // Field 4 (age, int32) expects a varint; the wire sends a fixed32.
    byte[] mismatched = concat(tag(4, 5), new byte[] {1, 0, 0, 0});
    byte[] wire = concat(validAccount().toByteArray(), mismatched);

    Account decoded = AccountCodec.decode(wire);

    assertEquals(0, decoded.age());
    assertFalse(decoded.unknownFields().isEmpty());
    assertArrayEquals(wire, decoded.toByteArray());
  }

  @Test
  void varintForAMessageField_isKeptAsAnUnknownFieldAndTheFieldCountsAsAbsent() throws IOException {
    // Field 6 (born, a not-null Timestamp) expects a message; the wire sends a varint. The
    // misread value is not a Timestamp, so born is absent and its not-null violation is reported.
    byte[] wire = concat(tag(6, 0), new byte[] {0x07}, addressBytes());

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> AccountCodec.decode(wire));

    assertEquals(1, e.totalViolations());
    assertEquals(
        "born", e.getConstraintViolations().iterator().next().getPropertyPath().toString());
  }

  @Test
  void aMismatchedRepeatedAndOneofField_stayUnknownAndTheRestDecodes() throws IOException {
    // Field 8 (tags, repeated string) and 11 (phone, oneof member) both sent as varints.
    byte[] mismatched = concat(tag(8, 0), new byte[] {0x01}, tag(11, 0), new byte[] {0x02});
    byte[] wire = concat(validAccount().toByteArray(), mismatched);

    Account decoded = AccountCodec.decode(wire);

    assertEquals(List.of(), decoded.tags());
    assertNull(decoded.contact());
    assertArrayEquals(wire, decoded.toByteArray());
  }

  private static byte[] addressBytes() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeByteArray(7, Address.builder().street("x").build().toByteArray());
    stream.flush();
    return out.toByteArray();
  }

  /** The tag varint of {@code number} with {@code wireType}; every tag used here fits one byte. */
  private static byte[] tag(int number, int wireType) {
    return new byte[] {(byte) ((number << 3) | wireType)};
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }
}
