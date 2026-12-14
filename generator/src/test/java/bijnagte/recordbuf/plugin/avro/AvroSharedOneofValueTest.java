package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.avro.WrapperHarness.Run;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * One namespace, one {@code RecordbufOneofValue}: roots of one package whose oneofs need different
 * named branches (a {@code Duration}, an {@code Empty}, the dynamic envelope) still share a single
 * definition of the wrapper, the union of what each of them needs, in every mode.
 */
class AvroSharedOneofValueTest {

  private static final String PACKAGE = "sharedoneof";

  private static final String WITH_DURATION =
      "message WithDuration { oneof pick { google.protobuf.Duration span = 1; int32 n = 2; } }";

  private static final String SCALARS_ONLY =
      "message ScalarsOnly { oneof pick { int32 n = 1; string s = 2; } }";

  private static final String WITH_EMPTY =
      "message WithEmpty { oneof pick { google.protobuf.Empty nothing = 1; int32 n = 2; } }";

  private static final String WITH_ENVELOPE =
      "message WithEnvelope { oneof pick { google.protobuf.Struct meta = 1; int32 n = 2; } }";

  /** The schema text of every {@code RecordbufOneofValue} class the sources declare. */
  private static Map<String, String> oneofValueSchemas(Map<String, String> sources) {
    Map<String, String> out = new TreeMap<>();
    sources.forEach((name, content) -> {
      if (name.endsWith("RecordbufOneofValue.java")) {
        out.put(name, content.replace("\\\"", "\"").replaceAll("\\s+", ""));
      }
    });
    return out;
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void twoRootsOfOneFileShareTheUnionOfTheirBranches(boolean nativeAvro) throws Exception {
    ProtoText.Parsed file =
        ProtoText.parse("roots.proto", PACKAGE, SCALARS_ONLY + "\n" + WITH_DURATION);
    try (Run run =
        WrapperHarness.run(nativeAvro, true, List.of("ScalarsOnly", "WithDuration"), file)) {
      assertSharedDefinition(run);
      assertRoundTrips(run, file, "WithDuration", "span { seconds: 5 nanos: 7 }");
      assertRoundTrips(run, file, "ScalarsOnly", "s: \"x\"");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void twoRootsOfOneFileInTheOtherOrderShareTheSameUnion(boolean nativeAvro) throws Exception {
    ProtoText.Parsed file =
        ProtoText.parse("roots.proto", PACKAGE, WITH_DURATION + "\n" + SCALARS_ONLY);
    try (Run run =
        WrapperHarness.run(nativeAvro, true, List.of("ScalarsOnly", "WithDuration"), file)) {
      assertSharedDefinition(run);
      assertRoundTrips(run, file, "WithDuration", "span { seconds: 5 nanos: 7 }");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void rootsOfTwoFilesOfOnePackageShareTheUnionOfTheirBranches(boolean nativeAvro)
      throws Exception {
    ProtoText.Parsed scalars = ProtoText.parse("scalars.proto", PACKAGE, SCALARS_ONLY);
    ProtoText.Parsed duration = ProtoText.parse("duration.proto", PACKAGE, WITH_DURATION);
    try (Run run =
        WrapperHarness.run(
            nativeAvro, true, List.of("ScalarsOnly", "WithDuration"), scalars, duration)) {
      assertSharedDefinition(run);
      assertRoundTrips(run, duration, "WithDuration", "span { seconds: 5 nanos: 7 }");
      assertRoundTrips(run, scalars, "ScalarsOnly", "n: 3");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void branchesAreUnitedInFirstAppearanceOrderAcrossDocuments(boolean nativeAvro) throws Exception {
    ProtoText.Parsed file =
        ProtoText.parse(
            "roots.proto",
            PACKAGE,
            WITH_EMPTY + "\n" + SCALARS_ONLY + "\n" + WITH_DURATION + "\n" + WITH_ENVELOPE);
    Map<String, String> sources = WrapperHarness.generate(nativeAvro, true, file);

    Map<String, String> unions = oneofValueSchemas(sources);
    assertEquals(1, unions.size(), unions.toString());
    String union = unions.values().iterator().next();
    int empty = union.indexOf("\"name\":\"Empty\"");
    int duration = union.indexOf("\"name\":\"Duration\"");
    int envelope = union.indexOf("\"name\":\"RecordbufDynamicWkt\"");
    assertTrue(0 < empty && empty < duration && duration < envelope, union);
  }

  private static void assertSharedDefinition(Run run) {
    Map<String, String> unions = oneofValueSchemas(run.sources());
    assertEquals(1, unions.size(), "one RecordbufOneofValue class: " + unions.keySet());
    String union = unions.values().iterator().next();
    assertTrue(union.contains("\"name\":\"Duration\""), union);
  }

  private static void assertRoundTrips(Run run, ProtoText.Parsed file, String root, String text) {
    byte[] proto = WrapperHarness.proto(file, root, text);
    byte[] binary = run.bytes(root, "binary", proto);
    assertTrue(run.flag(root, "decodes", binary, proto), root + " binary");
    assertTrue(run.flag(root, "decodesIndexed", binary, proto), root + " binary indexed");
    byte[] json = run.bytes(root, "json", proto);
    assertTrue(run.flag(root, "decodesJson", json, proto), root + " json");
    String schema = (String) run.call(root, "schema");
    assertTrue(schema.contains("RecordbufOneofValue"), schema);
  }
}
