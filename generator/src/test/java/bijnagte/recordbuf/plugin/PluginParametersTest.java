package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PluginParametersTest {

  @Test
  void blankAndNullParseToNoParameters() {
    for (String parameter : List.of("", "   ", ",", " , ")) {
      PluginParameters params = PluginParameters.parse(parameter);
      assertNull(params.raw(PluginParameters.AVRO), parameter);
      assertEquals("", params.packageSuffix(), parameter);
      assertTrue(params.unknownKeys().isEmpty(), parameter);
    }
    assertNull(PluginParameters.parse(null).raw(PluginParameters.AVRO));
    assertNull(PluginParameters.empty().raw(PluginParameters.AVRO));
  }

  @Test
  void bareKeyHasAnEmptyValue() {
    PluginParameters params = PluginParameters.parse("graphql");
    assertEquals("", params.raw(PluginParameters.GRAPHQL));
  }

  @Test
  void keysAndValuesAreTrimmedAndEmptyKeysDropped() {
    PluginParameters params = PluginParameters.parse(" ,=x, package_suffix = .rec ,avro=off, ");
    assertEquals(".rec", params.raw(PluginParameters.PACKAGE_SUFFIX));
    assertEquals("off", params.raw(PluginParameters.AVRO));
    assertTrue(params.unknownKeys().isEmpty());
  }

  @Test
  void lastOccurrenceOfAKeyWins() {
    assertEquals("off", PluginParameters.parse("avro=on,avro=off").raw(PluginParameters.AVRO));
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
      assertFalse(PluginParameters.parse("avro=" + off).flag(PluginParameters.AVRO, true), off);
    }
  }

  @Test
  void flagIsOnForOnTrueOneBareAndUnrecognised() {
    for (String on : List.of("on", "true", "1", "ON", "yes", "")) {
      String parameter = on.isEmpty() ? "avro" : "avro=" + on;
      assertTrue(PluginParameters.parse(parameter).flag(PluginParameters.AVRO, false), parameter);
    }
  }

  @Test
  void flagFallsBackToTheDefaultWhenAbsent() {
    PluginParameters params = PluginParameters.parse("graphql=on");
    assertTrue(params.flag(PluginParameters.AVRO, true));
    assertFalse(params.flag(PluginParameters.JSON_SCHEMA, false));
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
            "avro=on,avro_logical_types=on,graphql=on,graphql_plain_types=UUID,grpc=on,"
                + "jsonschema=on,jsonschema_version=latest,package_suffix=rec");
    assertEquals(Set.of(), params.unknownKeys());
    assertEquals(
        Set.of(
            "avro",
            "avro_logical_types",
            "graphql",
            "graphql_plain_types",
            "grpc",
            "jsonschema",
            "jsonschema_version",
            "package_suffix"),
        PluginParameters.KNOWN_KEYS);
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
  }
}
