package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.javatype.rec.FormatFields.FormatFieldsCodec;
import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Account.AccountCodec;
import bijnagte.recordbuf.fixture.validation.rec.Address;
import bijnagte.recordbuf.runtime.DecodeLimits;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * Truncated or malformed input, and a breached decode size limit, still throw the existing protocol
 * error ({@link InvalidProtocolBufferException}, an {@link IOException}); they are never reported
 * as a {@link RecordViolationException}, even when violations were already collected.
 */
class ProtocolErrorTest {

  private static Account validAccount() {
    return Account.builder()
        .born(Instant.parse("2000-01-01T00:00:00Z"))
        .address(Address.builder().street("Main St").build())
        .name("ada")
        .build();
  }

  private static void assertProtocolError(Throwable e) {
    assertFalse(e instanceof RecordViolationException);
  }

  @Test
  void truncatedMessage_isAProtocolError() throws IOException {
    byte[] valid = validAccount().toByteArray();
    byte[] truncated = Arrays.copyOf(valid, valid.length - 1);

    InvalidProtocolBufferException e =
        assertThrows(InvalidProtocolBufferException.class, () -> AccountCodec.decode(truncated));

    assertProtocolError(e);
  }

  @Test
  void everyTruncationOfAValidMessage_isNeverAViolation() throws IOException {
    byte[] valid = validAccount().toByteArray();

    int protocolErrors = 0;
    for (int length = 1; length < valid.length; length++) {
      byte[] prefix = Arrays.copyOf(valid, length);
      try {
        AccountCodec.decode(prefix);
      } catch (RecordViolationException e) {
        // A prefix that ends on a field boundary is a well-formed message missing a field.
        assertFalse(e.getConstraintViolations().isEmpty());
      } catch (IOException e) {
        assertProtocolError(e);
        protocolErrors++;
      }
    }
    assertTrue(protocolErrors > 0, "some prefix must cut a field short");
  }

  @Test
  void lengthBeyondTheRemainingInput_isAProtocolError() {
    // Field 1 (name) claims 100 bytes but only 3 follow.
    byte[] wire = {0x0a, 100, 'a', 'b', 'c'};

    InvalidProtocolBufferException e =
        assertThrows(InvalidProtocolBufferException.class, () -> AccountCodec.decode(wire));

    assertProtocolError(e);
  }

  @Test
  void lengthBeyondTheRemainingInput_inAFormatFieldIsAProtocolError() {
    // Field 1 (uid, a UUID format field) claims 100 bytes but only 3 follow.
    byte[] wire = {0x0a, 100, 'a', 'b', 'c'};

    InvalidProtocolBufferException e =
        assertThrows(InvalidProtocolBufferException.class, () -> FormatFieldsCodec.decode(wire));

    assertProtocolError(e);
  }

  @Test
  void truncatedNestedMessage_isAProtocolError() throws IOException {
    // Field 7 (address) holds an Address whose own string field is cut short.
    byte[] nested = {0x0a, 50, 'x'};
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeByteArray(7, nested);
    stream.flush();
    byte[] wire = out.toByteArray();

    InvalidProtocolBufferException e =
        assertThrows(InvalidProtocolBufferException.class, () -> AccountCodec.decode(wire));

    assertProtocolError(e);
  }

  @Test
  void protocolErrorAfterCollectedViolations_winsOverTheViolations() throws IOException {
    // A bad UUID (a collected violation) followed by a field cut short: the decode cannot finish
    // reading, so it is a protocol error, not a violation report.
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeString(1, "not-a-uuid");
    stream.flush();
    out.writeBytes(new byte[] {0x12, 100, 'a'});
    byte[] wire = out.toByteArray();

    InvalidProtocolBufferException e =
        assertThrows(InvalidProtocolBufferException.class, () -> FormatFieldsCodec.decode(wire));

    assertProtocolError(e);
  }

  @Test
  void zeroTagFollowedByBytes_isAProtocolError() {
    byte[] wire = {0x00, 0x01};

    assertProtocolError(
        assertThrows(InvalidProtocolBufferException.class, () -> AccountCodec.decode(wire)));
  }

  @Test
  void invalidWireType_isAProtocolError() {
    // Field 1 with wire type 7, which does not exist.
    byte[] wire = {0x0f, 0x01};

    assertProtocolError(
        assertThrows(InvalidProtocolBufferException.class, () -> AccountCodec.decode(wire)));
  }

  @Test
  void breachedSizeLimit_isAProtocolError() throws IOException {
    byte[] valid = validAccount().toByteArray();
    DecodeLimits tooSmall = new DecodeLimits(DecodeLimits.DEFAULT_MAX_DEPTH, 1);

    InvalidProtocolBufferException e =
        assertThrows(
            InvalidProtocolBufferException.class,
            () ->
                ScopedValue.where(DecodeLimits.CURRENT, tooSmall)
                    .call(() -> AccountCodec.decode(valid)));

    assertProtocolError(e);
  }

  @Test
  void validMessageStillDecodesAfterAProtocolError() throws IOException {
    byte[] valid = validAccount().toByteArray();
    assertThrows(
        InvalidProtocolBufferException.class,
        () -> AccountCodec.decode(Arrays.copyOf(valid, valid.length - 1)));

    assertArrayEquals(valid, AccountCodec.decode(valid).toByteArray());
  }
}
