package bijnagte.recordbuf.fixture.avro;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.Bytes;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.apache.avro.generic.IndexedRecord;
import org.apache.avro.util.ClassSecurityValidator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * U6 (KTD11 partial): the fixtures interop oracle for the v1 Avro bridge.
 *
 * <p>Proves the three properties that lock the bridge (here through the generated wrapper: {@code
 * XAvro.of(record)} and {@code .record()}):
 *
 * <ol>
 *   <li><b>Record↔SpecificRecord round-trip</b> — {@code record → SampleAvro.of → record() ==
 *       original} for every supported scalar family (int, string, bytes), covering the wrapper's
 *       per-field rules: a {@code CharSequence} for string fields, {@code ByteBuffer ↔ Bytes} for
 *       bytes fields, direct passthrough for int fields, and {@code UnknownFields.empty()} on the
 *       record side.
 *   <li><b>Avro binary round-trip</b> — {@code SampleAvro.toByteBuffer → SampleAvro.fromByteBuffer}
 *       returns an equal record, proving the generated wrapper is a working Avro type.
 *   <li><b>Record is Avro-free</b> — a generated record (the recordbuf {@link
 *       bijnagte.recordbuf.fixture.i32.rec.Sample}) has no {@code org.apache.avro} import in its
 *       source, confirming R22 (the record stays free of Avro on its classpath).
 * </ol>
 *
 * <p>These are the "orange" tests of U6: a green round-trip + a green avro-free source check proves
 * the bridge works and the record's boundary is not violated. The committed-bytes parity (KTD11's
 * "committed golden") landed as the {@code jackson-dyn} golden family's Avro binary goldens, run by
 * the golden matrix, with the jackson_avro representative value (a WKT-carrying {@code Dyn}) as its
 * committed datum; the schema canonical form is checked by {@link AvroCanonicalFormTest}.
 */
class AvroInteropTest {

  // Avro 1.11+ ClassSecurityValidator blocks binary (de)serialization of generated
  // specific record classes unless they are explicitly trusted. jvmArgs in build.gradle
  // also sets org.apache.avro.SERIALIZABLE_PACKAGES=bijnagte.recordbuf.fixture for
  // belt-and-suspenders coverage.
  @BeforeAll
  static void setupAvroSecurity() {
    // Trust the specific records AND their nested carriers (RecordbufUnknownField /
    // RecordbufOneofValue)
    // for Avro binary (de)serialization. The ClassSecurityValidator.Builder can only name concrete
    // classes, so the carriers must be listed alongside their owning records; each lives in the
    // same
    // package. Listing by name avoids importing every generated type into this test.
    var b = ClassSecurityValidator.builder();
    for (String pkg : List.of("i32", "string", "bytes", "wellknown")) {
      b.add("bijnagte.recordbuf.fixture." + pkg + ".SampleAvro");
      b.add("bijnagte.recordbuf.fixture." + pkg + ".RecordbufUnknownField");
    }
    ClassSecurityValidator.setGlobal(b.build());
  }

  // ── i32 round-trip ────────────────────────────────────────────────────────

  @Test
  void i32_roundTripsThroughAvro() {
    bijnagte.recordbuf.fixture.i32.rec.Sample original =
        bijnagte.recordbuf.fixture.i32.rec.Sample.builder().a(42).build();

    bijnagte.recordbuf.fixture.i32.SampleAvro s =
        bijnagte.recordbuf.fixture.i32.SampleAvro.of(original);
    assertEquals(42, s.get("a"));

    bijnagte.recordbuf.fixture.i32.rec.Sample back = s.record();
    assertEquals(original, back, "i32 record must survive a round trip through SampleAvro");
  }

  @Test
  void i32_zeroValueRoundTripsThroughAvro() {
    bijnagte.recordbuf.fixture.i32.rec.Sample original =
        bijnagte.recordbuf.fixture.i32.rec.Sample.builder().build(); // a = 0

    bijnagte.recordbuf.fixture.i32.SampleAvro s =
        bijnagte.recordbuf.fixture.i32.SampleAvro.of(original);
    assertEquals(0, s.get("a"));

    assertEquals(original, s.record());
  }

  // ── string round-trip ──────────────────────────────────────────────────────

  @Test
  void string_roundTripsThroughAvro() {
    bijnagte.recordbuf.fixture.string.rec.Sample original =
        bijnagte.recordbuf.fixture.string.rec.Sample.builder().a("héllo").b("world").c("").build();

    bijnagte.recordbuf.fixture.string.SampleAvro s =
        bijnagte.recordbuf.fixture.string.SampleAvro.of(original);
    assertEquals("héllo", s.get("a").toString());
    assertEquals("world", s.get("b").toString());
    assertEquals("", s.get("c").toString());

    assertEquals(
        original, s.record(), "string record must survive a round trip through SampleAvro");
  }

  // ── bytes round-trip ───────────────────────────────────────────────────────

  @Test
  void bytes_roundTripsThroughAvro() {
    byte[] a = new byte[] {0x01, 0x02, 0x7f};
    byte[] b = new byte[] {(byte) 0x80, (byte) 0x81, -1};

    bijnagte.recordbuf.fixture.bytes.rec.Sample original =
        bijnagte.recordbuf.fixture.bytes.rec.Sample.builder().a(Bytes.of(a)).b(Bytes.of(b)).build();

    bijnagte.recordbuf.fixture.bytes.SampleAvro s =
        bijnagte.recordbuf.fixture.bytes.SampleAvro.of(original);
    // The wrapper hands Avro its bytes as a ByteBuffer; content must be preserved.
    assertArrayEquals(a, remaining((ByteBuffer) s.get("a")), "field a bytes must survive of");
    assertArrayEquals(b, remaining((ByteBuffer) s.get("b")), "field b bytes must survive of");

    assertEquals(original, s.record(), "bytes record must survive a round trip through SampleAvro");
  }

  @Test
  void bytes_emptyFieldsRoundTripThroughAvro() {
    bijnagte.recordbuf.fixture.bytes.rec.Sample original =
        bijnagte.recordbuf.fixture.bytes.rec.Sample.builder().build();

    bijnagte.recordbuf.fixture.bytes.SampleAvro s =
        bijnagte.recordbuf.fixture.bytes.SampleAvro.of(original);
    // An empty value wraps to a ByteBuffer of size 0.
    ByteBuffer a = (ByteBuffer) s.get("a");
    assertTrue(a != null && a.remaining() == 0, "empty byte[] field must round-trip");

    assertEquals(original, s.record());
  }

  // ── WKT duration: the avro pair is the canonical WKT seconds+nanos decomposition ────

  @Test
  void wellKnownDurationRoundTripsThroughAvro() {
    // 1h 500ms: whole seconds AND a fractional part -- the pair the generator's
    // seconds+nanos decomposition must carry both halves of (the pre-fix generator
    // dropped the fractional 500ms when reading back).
    Duration d = Duration.ofMillis(3_600_500);
    bijnagte.recordbuf.fixture.wellknown.rec.Sample original =
        bijnagte.recordbuf.fixture.wellknown.rec.Sample.builder().span(d).build();

    bijnagte.recordbuf.fixture.wellknown.SampleAvro s =
        bijnagte.recordbuf.fixture.wellknown.SampleAvro.of(original);
    IndexedRecord span = (IndexedRecord) s.get("span");
    assertEquals(3600L, span.get(0));
    assertEquals(500_000_000, span.get(1));

    assertEquals(d, s.record().span()); // note: the full record cannot be == compared -- an
    // empty FieldMask normalizes its avro bridge to null (a documented quirk, orthogonal
    // to the duration fix under test here).
  }

  @Test
  void wellKnownSubSecondDurationRoundTripsThroughAvro() {
    // sub-second: the {0, nanos} arm of the canonical pair (whole seconds == 0).
    Duration d = Duration.ofMillis(250);
    bijnagte.recordbuf.fixture.wellknown.rec.Sample original =
        bijnagte.recordbuf.fixture.wellknown.rec.Sample.builder().span(d).build();

    bijnagte.recordbuf.fixture.wellknown.SampleAvro s =
        bijnagte.recordbuf.fixture.wellknown.SampleAvro.of(original);
    IndexedRecord span = (IndexedRecord) s.get("span");
    assertEquals(0L, span.get(0));
    assertEquals(250_000_000, span.get(1));

    assertEquals(d, s.record().span());
  }

  @Test
  void wellKnownHugeDurationRoundTripsThroughAvro() throws IOException {
    // Beyond ~292 years Duration.toNanos() overflows: the wrapper must take the nano fraction
    // from toNanosPart() instead. Both wrapper paths: the indexed get, and the encoded bytes.
    for (Duration d :
        List.of(
            Duration.ofSeconds(Long.MAX_VALUE, 999_999_999),
            Duration.ofSeconds(Long.MIN_VALUE),
            Duration.ofDays(365 * 1000L))) {
      bijnagte.recordbuf.fixture.wellknown.rec.Sample original =
          bijnagte.recordbuf.fixture.wellknown.rec.Sample.builder().span(d).build();

      bijnagte.recordbuf.fixture.wellknown.SampleAvro s =
          bijnagte.recordbuf.fixture.wellknown.SampleAvro.of(original);

      IndexedRecord span = (IndexedRecord) s.get("span");
      assertEquals(d.toSeconds(), span.get(0), d.toString());
      assertEquals(d.toNanosPart(), span.get(1), d.toString());
      assertEquals(
          d,
          bijnagte.recordbuf.fixture.wellknown.SampleAvro.fromByteBuffer(s.toByteBuffer())
              .record()
              .span(),
          d.toString());
    }
  }

  // ── Avro binary round-trip (proves the wrapper is a working Avro type) ───

  @Test
  void wrapperOutputEncodesToAvroBinary() throws IOException {
    bijnagte.recordbuf.fixture.i32.rec.Sample original =
        bijnagte.recordbuf.fixture.i32.rec.Sample.builder().a(7).build();

    ByteBuffer encoded = bijnagte.recordbuf.fixture.i32.SampleAvro.of(original).toByteBuffer();

    assertEquals(
        original, bijnagte.recordbuf.fixture.i32.SampleAvro.fromByteBuffer(encoded).record());
  }

  @Test
  void i32_binaryAvroRoundTrip() throws IOException {
    bijnagte.recordbuf.fixture.i32.SampleAvro original =
        bijnagte.recordbuf.fixture.i32.SampleAvro.of(
            bijnagte.recordbuf.fixture.i32.rec.Sample.builder().a(12345).build());

    // toByteBuffer()/fromByteBuffer() use BinaryMessageEncoder/Decoder;
    // @BeforeAll trusts the generated class.
    ByteBuffer encoded = original.toByteBuffer();
    bijnagte.recordbuf.fixture.i32.SampleAvro decoded =
        bijnagte.recordbuf.fixture.i32.SampleAvro.fromByteBuffer(encoded);
    assertEquals(original, decoded, "i32 SampleAvro must round-trip through Avro binary encoding");
    assertEquals(12345, decoded.get("a"));
  }

  /** The bytes between a buffer's position and its limit, leaving the buffer's position as is. */
  private static byte[] remaining(ByteBuffer buffer) {
    byte[] out = new byte[buffer.remaining()];
    buffer.duplicate().get(out);
    return out;
  }

  // ── Record is Avro-free (R22) ─────────────────────────────────────────────

  @Test
  void i32_recordSourceHasNoAvroImport() throws IOException {
    // The generated record source lives in the build's generated main-source dir;
    // find it relative to the test module's working directory.
    Path sourceFile =
        Path.of(
            "build",
            "generated",
            "sources",
            "recordbuf",
            "main",
            "java",
            "bijnagte",
            "recordbuf",
            "fixture",
            "i32",
            "rec",
            "Sample.java");
    // The module's Gradle working dir is fixtures/; try both the module-relative path
    // (the common Gradle test working dir) and the repo-root path as a fallback.
    if (!Files.exists(sourceFile)) {
      sourceFile =
          Path.of(
              "fixtures",
              "build",
              "generated",
              "sources",
              "recordbuf",
              "main",
              "java",
              "bijnagte",
              "recordbuf",
              "fixture",
              "i32",
              "rec",
              "Sample.java");
    }
    String source = Files.readString(sourceFile);
    assertTrue(
        !source.contains("org.apache.avro"),
        "A recordbuf-generated record must not import org.apache.avro (R22); found it in "
            + sourceFile);
    // The record SHOULD import the runtime (it IS a protobuf codec user).
    assertTrue(source.contains("bijnagte.recordbuf.runtime"), "Record should still import runtime");
  }
}
