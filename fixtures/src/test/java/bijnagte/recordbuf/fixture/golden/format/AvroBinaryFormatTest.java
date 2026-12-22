package bijnagte.recordbuf.fixture.golden.format;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import bijnagte.recordbuf.fixture.avro.AvroTrust;
import bijnagte.recordbuf.fixture.golden.GoldenAssertions;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import bijnagte.recordbuf.fixture.all.WktCases;
import bijnagte.recordbuf.fixture.all.rec.Dynamics;
import bijnagte.recordbuf.fixture.all.DynamicsAvro;
import bijnagte.recordbuf.fixture.all.rec.Hue;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.avro.util.ClassSecurityValidator;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.opentest4j.TestAbortedException;

/**
 * Tests of {@link AvroBinaryFormat} through the golden matrix: the {@code Dynamics} representative
 * record passes forward and reverse against its {@code all-wkt} hex golden, trust for Avro's class
 * validator comes from the adapter, and a record without a generated converter is not applicable.
 */
class AvroBinaryFormatTest {

  private final AvroBinaryFormat format = new AvroBinaryFormat();

  /** The {@code all-wkt/dynamics-struct-any} case of {@link WktCases}. */
  private static Dynamics representative() {
    return WktCases.dynamics(WktCases.structAny());
  }

  /** The bytes of the {@code all-wkt/dynamics-struct-any} Avro binary golden. */
  private static byte[] dynamicsGolden() {
    return GoldenStore.classpath().loadBinary("all-wkt", "dynamics-struct-any", "avro.hex");
  }

  /** The {@code Dynamics} representative, forward and reverse against the committed hex golden. */
  @TestFactory
  Stream<DynamicNode> dynRepresentative_passesForwardAndReverse() {
    GoldenCase dyn =
        GoldenCase.builder("all-wkt", "dynamics-struct-any", representative())
            .lossless(format)
            .build(List.of(format));
    return GoldenMatrix.of(GoldenStore.classpath(), List.of(format)).tests(List.of(dyn));
  }

  /** The hex text is in the KTD4 form, so re-encoding its own bytes reproduces it. */
  @Test
  void dynRepresentativeGolden_isCanonicalHex() {
    String hexText =
        GoldenStore.classpath().loadText("all-wkt", "dynamics-struct-any", format.extension());

    assertEquals(GoldenAssertions.encodeHex(dynamicsGolden()), hexText);
  }

  /** The adapter's bytes are the golden's bytes, and its reverse gives the record back. */
  @Test
  void dynRepresentative_matchesTheGoldenBytesAndRoundTrips() throws Exception {
    Dynamics dyn = representative();

    assertArrayEquals(dynamicsGolden(), format.serialize(dyn));
    assertEquals(dyn, format.deserialize(dynamicsGolden(), Dynamics.class));
  }

  /**
   * Trust lives in the adapter: with a global validator that trusts nothing the generated classes
   * need, both directions still work, and the validator that was installed stays in place.
   */
  @Test
  void trust_isEnsuredByTheAdapterAndLeavesTheInstalledValidatorInPlace() throws Exception {
    assumeTrue(AvroTrust.hasValidator());
    var previous = ClassSecurityValidator.getGlobal();
    try {
      var installed = ClassSecurityValidator.builder().add(String.class).build();
      ClassSecurityValidator.setGlobal(installed);
      assertThrows(SecurityException.class, () -> ClassSecurityValidator.validate(DynamicsAvro.class));

      byte[] bytes = format.serialize(representative());
      Object roundTripped = format.deserialize(bytes, Dynamics.class);

      assertEquals(representative(), roundTripped);
      ClassSecurityValidator.validate(DynamicsAvro.class);
      assertTrue(
          ClassSecurityValidator.getGlobal().isTrusted(String.class),
          "the validator the test installed still trusts what it trusted");
    } finally {
      ClassSecurityValidator.setGlobal(previous);
    }
  }

  /** An enum has no Avro converter, so the format is skipped. */
  @Test
  void recordWithoutConverter_reportsNotApplicable() {
    Hue noConverter = Hue.HUE_RED;

    String reason = format.notApplicableReason(noConverter).orElseThrow();

    assertTrue(reason.contains("HueAvroConverter"), reason);
    assertTrue(reason.contains(Hue.class.getName()), reason);

    GoldenCase goldenCase =
        GoldenCase.builder("all-wkt", "no-converter", noConverter)
            .notApplicable(format, "no Avro converter")
            .build(List.of(format));
    List<DynamicTest> tests =
        GoldenMatrix.of(GoldenStore.classpath(), List.<GoldenFormat>of(format))
            .tests(List.of(goldenCase))
            .map(DynamicTest.class::cast)
            .toList();

    assertEquals(1, tests.size());
    assertThrows(TestAbortedException.class, tests.get(0).getExecutable());
  }

  @Test
  void recordWithoutConverter_declaredApplicable_failsConstruction() {
    GoldenCase.Builder builder =
        GoldenCase.builder("all-wkt", "no-converter", Hue.HUE_RED);
    builder.lossless(format);

    IllegalStateException error =
        assertThrows(IllegalStateException.class, () -> builder.build(List.of(format)));

    assertTrue(error.getMessage().contains("not applicable"), error.getMessage());
  }

  @Test
  void recordWithConverter_isApplicable() {
    assertEquals(Optional.empty(), format.notApplicableReason(representative()));
  }
}
