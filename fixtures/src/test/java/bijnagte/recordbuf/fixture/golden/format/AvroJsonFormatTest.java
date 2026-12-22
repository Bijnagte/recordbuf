package bijnagte.recordbuf.fixture.golden.format;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import bijnagte.recordbuf.fixture.avro.AvroTrust;
import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import bijnagte.recordbuf.fixture.all.DynamicsAvro;
import bijnagte.recordbuf.fixture.all.WktCases;
import bijnagte.recordbuf.fixture.all.rec.Dynamics;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of {@link AvroJsonFormat} through the golden matrix: both {@code Dynamics} payload
 * variants pass forward and reverse against their {@code all-wkt} goldens, trust for Avro's class
 * validator comes from the adapter, and a record without a generated converter is not applicable.
 */
class AvroJsonFormatTest {

  private final AvroJsonFormat format = new AvroJsonFormat();

  /** Both {@code Dynamics} payload variants, forward and reverse against the committed goldens. */
  @TestFactory
  Stream<DynamicNode> dynPayloadVariants_passForwardAndReverse() {
    GoldenCase structAnyCase =
        GoldenCase.builder("all-wkt", "dynamics-struct-any", WktCases.dynamics(WktCases.structAny()))
            .lossless(format)
            .build(List.of(format));
    GoldenCase opaqueAnyCase =
        GoldenCase.builder("all-wkt", "dynamics-opaque-any", WktCases.dynamics(WktCases.opaqueAny()))
            .lossless(format)
            .build(List.of(format));
    return GoldenMatrix.of(GoldenStore.classpath(), List.of(format))
        .tests(List.of(structAnyCase, opaqueAnyCase));
  }

  /**
   * Avro's {@code JsonDecoder} accepts the pretty-printed golden as it is, and the adapter's own
   * compact output decodes to the same record.
   */
  @Test
  void dyn_decodesPrettyAndCompactText() throws Exception {
    for (Dynamics dyn : List.of(WktCases.dynamics(WktCases.structAny()), WktCases.dynamics(WktCases.opaqueAny()))) {
      String compact = format.serialize(dyn);
      JsonMapper nodes = new JsonMapper();
      String pretty =
          nodes.writerWithDefaultPrettyPrinter().writeValueAsString(nodes.readTree(compact));

      assertTrue(pretty.contains("\n"), "the text is multi-line");
      assertEquals(dyn, format.deserialize(compact, Dynamics.class));
      assertEquals(dyn, format.deserialize(pretty, Dynamics.class));
    }
  }

  /** The adapter writes the compact canonical encoding: no whitespace outside string values. */
  @Test
  void serialize_isCompactAndInSchemaOrder() throws Exception {
    String json = format.serialize(WktCases.dynamics(WktCases.structAny()));

    assertTrue(json.startsWith("{\"name\":\"d\",\"doc\":{"), json);
    assertTrue(!json.contains("\n"), json);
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

      String json = format.serialize(WktCases.dynamics(WktCases.structAny()));
      Object roundTripped = format.deserialize(json, Dynamics.class);

      assertEquals(WktCases.dynamics(WktCases.structAny()), roundTripped);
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
    assertEquals(Optional.empty(), format.notApplicableReason(WktCases.dynamics(WktCases.structAny())));
  }
}
