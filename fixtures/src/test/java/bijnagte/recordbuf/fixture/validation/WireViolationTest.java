package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.javatype.rec.FormatFields;
import bijnagte.recordbuf.fixture.javatype.rec.FormatFields.FormatFieldsCodec;
import bijnagte.recordbuf.fixture.javatype.rec.MapFormatFields;
import bijnagte.recordbuf.fixture.javatype.rec.MapFormatFields.MapFormatFieldsCodec;
import bijnagte.recordbuf.fixture.javatype.rec.RepeatedFormatFields;
import bijnagte.recordbuf.fixture.javatype.rec.RepeatedFormatFields.RepeatedFormatFieldsCodec;
import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Account.AccountCodec;
import bijnagte.recordbuf.fixture.validation.rec.Address;
import bijnagte.recordbuf.fixture.validation.rec.Ledger;
import bijnagte.recordbuf.fixture.validation.rec.Ledger.LedgerCodec;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import com.google.protobuf.CodedOutputStream;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Wire decode reports value-level failures and absent not-null fields as collected violations of
 * one {@link RecordViolationException}: each names its field, all are reported together, in
 * component order, and no more than {@link ViolationCollector#MAX_VIOLATIONS} are listed.
 *
 * <p>No fixture has a nested message whose own decode can fail, so the nested paths ({@code
 * address.street}, {@code others[2].street}) are exercised in {@code NestedViolationTest} only, and
 * a value violation together with an absent not-null field has no fixture message to combine them
 * in.
 */
class WireViolationTest {

  private static final String NOT_NULL = "must not be null";

  private static Account validAccount() {
    return Account.builder()
        .born(Instant.parse("2000-01-01T00:00:00Z"))
        .address(Address.builder().street("Main St").build())
        .build();
  }

  private static List<String> paths(RecordViolationException e) {
    List<String> out = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      out.add(v.getPropertyPath().toString());
    }
    return out;
  }

  // AE1: a not-null field whose absence is observable is reported when it is absent on the wire.
  @Test
  void absentNotNullFields_areReportedTogetherInComponentOrder() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> AccountCodec.decode(new byte[0]));

    assertEquals(List.of("born", "address"), paths(e));
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      assertEquals(NOT_NULL, v.getMessage());
      assertSame(Account.class, v.getRootBeanClass());
    }
    assertEquals(2, e.totalViolations());
    assertEquals(false, e.truncated());
  }

  @Test
  void absentNotNullFields_areReportedWhenOtherFieldsArePresent() throws IOException {
    byte[] onlyName = stringFieldBytes(1, "ada");

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> AccountCodec.decode(onlyName));

    assertEquals(List.of("born", "address"), paths(e));
  }

  @Test
  void oneAbsentNotNullField_isReportedAlone() throws IOException {
    // The address field (7) alone: an Account cannot be built without born, so write the bytes.
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeByteArray(7, Address.builder().street("x").build().toByteArray());
    stream.flush();
    byte[] withoutBorn = out.toByteArray();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> AccountCodec.decode(withoutBorn));

    assertEquals(List.of("born"), paths(e));
  }

  @Test
  void presentNotNullFields_decodeWithoutViolation() throws IOException {
    Account valid = validAccount();

    Account decoded = AccountCodec.decode(valid.toByteArray());

    assertEquals(valid, decoded);
    assertEquals(Account.fromBytes(valid.toByteArray()), decoded);
  }

  // AE2: an absent plain proto3 string or repeated field has no observable absence, so no
  // violation, whatever its constraints say.
  @Test
  void absentPlainStringAndRepeatedFields_reportNoViolation() throws IOException {
    Account decoded = AccountCodec.decode(validAccount().toByteArray());

    assertEquals("", decoded.name());
    assertTrue(decoded.tags().isEmpty());
    assertTrue(decoded.others().isEmpty());
    assertTrue(decoded.byKind().isEmpty());
  }

  @Test
  void severalUnparseableFormatFields_areAllReportedInWireOrder() throws IOException {
    // Field 6 is homepage (URI), 2 is ref (URI), 1 is uid (UUID). Value violations are collected
    // as the decoder meets them, so they come out in wire order, not field-number order.
    byte[] wire =
        concat(
            stringFieldBytes(6, "ht!tp://nope"),
            stringFieldBytes(1, "not-a-uuid"),
            stringFieldBytes(2, "bad uri"),
            stringFieldBytes(5, "fine"));

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> FormatFieldsCodec.decode(wire));

    assertEquals(List.of("homepage", "uid", "ref"), paths(e));
    List<Object> invalid = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      invalid.add(v.getInvalidValue());
      assertTrue(v.getMessage().startsWith("invalid value"), v.getMessage());
      assertSame(FormatFields.class, v.getRootBeanClass());
    }
    assertEquals(List.of("ht!tp://nope", "not-a-uuid", "bad uri"), invalid);
    assertEquals(3, e.totalViolations());
  }

  @Test
  void validFormatFields_decodeAlongsideAnInvalidOneOnlyAsAViolation() throws IOException {
    byte[] wire =
        concat(
            stringFieldBytes(1, "9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b"),
            stringFieldBytes(2, "bad uri"));

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> FormatFieldsCodec.decode(wire));

    assertEquals(List.of("ref"), paths(e));
  }

  @Test
  void repeatedBadElements_areReportedByTheirWirePosition() throws IOException {
    // Wire elements: bad, good, bad. The second bad element is the third on the wire, index 2, even
    // though neither bad element reached the decoded list.
    byte[] wire =
        concat(
            stringFieldBytes(1, "ht!tp://one"),
            stringFieldBytes(1, "https://example.com/good"),
            stringFieldBytes(1, "ht!tp://three"));

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> RepeatedFormatFieldsCodec.decode(wire));

    assertEquals(List.of("links[0]", "links[2]"), paths(e));
    List<Object> invalid = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      invalid.add(v.getInvalidValue());
    }
    assertEquals(List.of("ht!tp://one", "ht!tp://three"), invalid);
  }

  @Test
  void badElementsInTwoRepeatedFields_areReportedUnderTheirOwnProperty() throws IOException {
    // Violations are collected in wire order, here the tokens element before the links one.
    byte[] wire = concat(stringFieldBytes(2, "not a ulid"), stringFieldBytes(1, "ht!tp://x"));

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> RepeatedFormatFieldsCodec.decode(wire));

    assertEquals(List.of("tokens[0]", "links[0]"), paths(e));
  }

  @Test
  void validRepeatedFormatFields_decode() throws IOException {
    byte[] wire = stringFieldBytes(1, "https://example.com/a");

    RepeatedFormatFields decoded = RepeatedFormatFieldsCodec.decode(wire);

    assertEquals(1, decoded.links().size());
  }

  @Test
  void nestedViolations_areReportedUnderTheFieldElementEntryAndMember() throws IOException {
    byte[] good = stampBytes(true, null);
    byte[] missingAt = stampBytes(false, null);
    byte[] badRef = stampBytes(true, "not-a-uuid");
    byte[] wire =
        concat(
            messageBytes(1, stampBytes(false, "nope")),
            messageBytes(2, good),
            messageBytes(2, missingAt),
            messageBytes(2, badRef),
            messageBytes(3, mapEntry("k", missingAt)),
            messageBytes(4, missingAt),
            stringFieldBytes(6, "also-not-a-uuid"));

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> LedgerCodec.decode(wire));

    assertEquals(
        List.of(
            "owner.ref",
            "owner.at",
            "history[1].at",
            "history[2].ref",
            "byId[k].at",
            "chosen.at",
            "ref",
            "at"),
        paths(e));
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      assertSame(Ledger.class, v.getRootBeanClass());
    }
  }

  @Test
  void aMapValueViolationNamesTheKeyEvenWhenTheValueComesFirst() throws IOException {
    byte[] missingAt = stampBytes(false, null);
    byte[] valueFirst = concat(messageBytes(2, missingAt), stringFieldBytes(1, "late"));
    byte[] noKey = messageBytes(2, missingAt);

    RecordViolationException e =
        assertThrows(
            RecordViolationException.class,
            () ->
                LedgerCodec.decode(concat(messageBytes(3, valueFirst), messageBytes(3, noKey))));

    assertEquals(List.of("byId[late].at", "byId[].at", "at"), paths(e));
  }

  @Test
  void aValidNestedLedgerDecodes() throws IOException {
    byte[] good = stampBytes(true, "9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b");
    byte[] wire =
        concat(
            messageBytes(1, good),
            messageBytes(2, good),
            messageBytes(3, mapEntry("k", good)),
            messageBytes(4, good),
            messageBytes(7, timestampBytes(5)));

    Ledger ledger = LedgerCodec.decode(wire);

    assertEquals(Instant.ofEpochSecond(5), ledger.at());
    assertEquals(1, ledger.history().size());
    assertNotNull(ledger.byId().get("k"));
  }

  /** A Stamp's wire bytes: with or without its required {@code at}, and an optional raw ref. */
  private static byte[] stampBytes(boolean withAt, @Nullable String ref) throws IOException {
    byte[] at = withAt ? messageBytes(1, timestampBytes(1)) : new byte[0];
    byte[] r = ref == null ? new byte[0] : stringFieldBytes(2, ref);
    return concat(at, r);
  }

  /** A google.protobuf.Timestamp's wire bytes with only {@code seconds} set. */
  private static byte[] timestampBytes(long seconds) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeInt64(1, seconds);
    stream.flush();
    return out.toByteArray();
  }

  /** A map entry's wire bytes: string key (1), message value (2). */
  private static byte[] mapEntry(String key, byte[] value) throws IOException {
    return concat(stringFieldBytes(1, key), messageBytes(2, value));
  }

  /** One length-delimited field holding {@code payload}. */
  private static byte[] messageBytes(int number, byte[] payload) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeByteArray(number, payload);
    stream.flush();
    return out.toByteArray();
  }

  @Test
  void badMapKey_isReportedOnTheMapAndABadValueUnderItsKey() throws IOException {
    // by_uid (field 1): a UUID key; links (field 2): a URI value.
    byte[] wire = concat(mapEntryBytes(1, "not-a-uuid", "v"), mapEntryBytes(2, "k", "ht!tp://bad"));

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> MapFormatFieldsCodec.decode(wire));

    // A bad key is the map's violation; a bad value is its entry's.
    assertEquals(List.of("byUid", "links[k]"), paths(e));
    assertSame(MapFormatFields.class, e.recordClass());
  }

  // AE6: a hostile message with many bad elements cannot grow the exception without bound.
  @Test
  void manyBadElements_stopAtTheMaximumAndFlagTruncation() throws IOException {
    int bad = 1000;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int i = 0; i < bad; i++) {
      out.writeBytes(stringFieldBytes(1, "ht!tp://bad" + i));
    }
    byte[] wire = out.toByteArray();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> RepeatedFormatFieldsCodec.decode(wire));

    assertEquals(ViolationCollector.MAX_VIOLATIONS, e.getConstraintViolations().size());
    assertEquals(bad, e.totalViolations());
    assertTrue(e.truncated());
    assertNotNull(e.getMessage());
    assertTrue(e.getMessage().startsWith("1000 constraint violations on RepeatedFormatFields"));
    assertTrue(e.getMessage().contains("(first 100 reported)"), e.getMessage());
  }

  @Test
  void exactlyTheMaximum_isNotTruncated() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int i = 0; i < ViolationCollector.MAX_VIOLATIONS; i++) {
      out.writeBytes(stringFieldBytes(1, "ht!tp://bad" + i));
    }
    byte[] wire = out.toByteArray();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> RepeatedFormatFieldsCodec.decode(wire));

    assertEquals(ViolationCollector.MAX_VIOLATIONS, e.totalViolations());
    assertEquals(false, e.truncated());
  }

  @Test
  void violationException_isAJakartaConstraintViolationException() {
    ConstraintViolationException e =
        assertThrows(ConstraintViolationException.class, () -> AccountCodec.decode(new byte[0]));

    assertEquals(2, e.getConstraintViolations().size());
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }

  /** A whole string field: tag, length and the UTF-8 bytes. */
  private static byte[] stringFieldBytes(int number, String text) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeString(number, text);
    stream.flush();
    return out.toByteArray();
  }

  /** One map entry (string key, string value) of the map field {@code number}. */
  private static byte[] mapEntryBytes(int number, String key, String value) throws IOException {
    ByteArrayOutputStream inner = new ByteArrayOutputStream();
    CodedOutputStream entry = CodedOutputStream.newInstance(inner);
    entry.writeString(1, key);
    entry.writeString(2, value);
    entry.flush();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeByteArray(number, inner.toByteArray());
    stream.flush();
    return out.toByteArray();
  }
}
