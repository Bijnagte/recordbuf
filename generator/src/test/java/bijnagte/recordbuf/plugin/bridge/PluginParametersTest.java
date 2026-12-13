package bijnagte.recordbuf.plugin.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.model.Feature;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PluginParametersTest {

  private static final String AVRO = Feature.AVRO.parameterKey();
  private static final String GRAPHQL = Feature.GRAPHQL.parameterKey();
  private static final String JSON_SCHEMA = Feature.JSON_SCHEMA.parameterKey();

  @Test
  void blankAndNullParseToNoParameters() {
    for (String parameter : List.of("", "   ", ",", " , ")) {
      PluginParameters params = PluginParameters.parse(parameter);
      assertNull(params.raw(AVRO), parameter);
      assertEquals("", params.packageSuffix(), parameter);
      assertTrue(params.unknownKeys().isEmpty(), parameter);
    }
    assertNull(PluginParameters.parse(null).raw(AVRO));
    assertNull(PluginParameters.empty().raw(AVRO));
  }

  @Test
  void bareKeyHasAnEmptyValue() {
    PluginParameters params = PluginParameters.parse("graphql");
    assertEquals("", params.raw(GRAPHQL));
  }

  @Test
  void keysAndValuesAreTrimmedAndEmptyKeysDropped() {
    PluginParameters params = PluginParameters.parse(" ,=x, package_suffix = .rec ,avro=off, ");
    assertEquals(".rec", params.raw(PluginParameters.PACKAGE_SUFFIX));
    assertEquals("off", params.raw(AVRO));
    assertTrue(params.unknownKeys().isEmpty());
  }

  @Test
  void lastOccurrenceOfAKeyWins() {
    assertEquals("off", PluginParameters.parse("avro=on,avro=off").raw(AVRO));
  }

  @Test
  void packageSuffixStripsSurroundingDots() {
    assertEquals("rec", PluginParameters.parse("package_suffix=.rec").packageSuffix());
    assertEquals("rec", PluginParameters.parse("package_suffix=rec").packageSuffix());
    assertEquals("rec", PluginParameters.parse("package_suffix=..rec.").packageSuffix());
    assertEquals("a.b", PluginParameters.parse("package_suffix=.a.b.").packageSuffix());
    assertEquals("", PluginParameters.parse("package_suffix=").packageSuffix());
    assertEquals("", PluginParameters.parse("avro=on").packageSuffix());
  }

  @Test
  void flagIsOffForOffFalseAndZeroIgnoringCase() {
    for (String off : List.of("off", "false", "0", "OFF", "False")) {
      assertFalse(PluginParameters.parse("avro=" + off).flag(AVRO, true), off);
    }
  }

  @Test
  void flagIsOnForOnTrueOneAndBare() {
    for (String on : List.of("on", "true", "1", "ON", "")) {
      String parameter = on.isEmpty() ? "avro" : "avro=" + on;
      assertTrue(PluginParameters.parse(parameter).flag(AVRO, false), parameter);
    }
  }

  @Test
  void flagRejectsAnyOtherValueNamingTheKeyAndValue() {
    for (String bad : List.of("yes", "no", "2", "enabled")) {
      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> PluginParameters.parse("avro=" + bad).flag(AVRO, true),
              bad);
      String message = Objects.requireNonNull(e.getMessage());
      assertTrue(message.contains("\"avro\"") && message.contains("\"" + bad + "\""), message);
    }
  }

  @Test
  void flagFallsBackToTheDefaultWhenAbsent() {
    PluginParameters params = PluginParameters.parse("graphql=on");
    assertTrue(params.flag(AVRO, true));
    assertFalse(params.flag(JSON_SCHEMA, false));
  }

  @Test
  void unknownKeysAreReportedInOrderAndKnownKeysAreNot() {
    PluginParameters params =
        PluginParameters.parse("jsonshema=on,avro=off,zzz=1,jsonshema=off,package_suffix=rec");
    assertEquals(List.of("jsonshema", "zzz"), List.copyOf(params.unknownKeys()));
  }

  @Test
  void everyKnownKeyIsAccepted() {
    PluginParameters params =
        PluginParameters.parse(
            "avro=on,avro_logical_types=on,avro_native=on,graphql=on,graphql_plain_types=UUID,grpc=on,"
                + "jsonschema=on,jsonschema_version=latest,micronaut_serde=on,native_image=on,package_suffix=rec,"
                + "view_prefix=I,view_suffix=Shape");
    assertEquals(Set.of(), params.unknownKeys());
    assertEquals(
        Set.of(
            "avro",
            "avro_logical_types",
            "avro_native",
            "graphql",
            "graphql_plain_types",
            "grpc",
            "jsonschema",
            "jsonschema_version",
            "micronaut_serde",
            "native_image",
            "package_suffix",
            "view_prefix",
            "view_suffix"),
        PluginParameters.KNOWN_KEYS);
  }

  @Test
  void viewPrefixAndSuffixAreRawValuesAndAnEmptyValueIsKept() {
    PluginParameters params = PluginParameters.parse("view_prefix=I,view_suffix=");
    assertEquals("I", params.viewPrefix());
    assertEquals("", params.viewSuffix());
    assertTrue(params.unknownKeys().isEmpty());
  }

  @Test
  void viewPrefixAndSuffixAreNullWhenAbsent() {
    PluginParameters params = PluginParameters.parse("avro=on");
    assertNull(params.viewPrefix());
    assertNull(params.viewSuffix());
  }

  @Test
  void generateRejectsAnUnknownParameterNamingItAndTheKnownOnes() {
    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder().setParameter("jsonshema=on").build();
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> new CodeGenerator().generate(request));
    String message = Objects.requireNonNull(e.getMessage());
    assertTrue(message.startsWith("unknown plugin parameter \"jsonshema\""), message);
    assertTrue(message.contains("known parameters are [avro"), message);
    assertTrue(message.contains("jsonschema"), message);
    assertTrue(message.contains("view_prefix, view_suffix"), message);
  }
}
