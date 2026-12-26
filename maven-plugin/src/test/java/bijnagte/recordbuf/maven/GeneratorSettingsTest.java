package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GeneratorSettingsTest {

  private static GeneratorSettings unset(List<String> options) {
    return new GeneratorSettings(
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        options);
  }

  @Test
  void unsetSettingsAddNothing() {
    assertEquals(List.of(), unset(List.of()).flags());
  }

  @Test
  void eachTypedSettingBecomesItsFlag() {
    GeneratorSettings settings =
        new GeneratorSettings(
            true, false, "native", true, "a+b", true, false, true, "2020-12", true, true, ".rec",
            "both", null, null, List.of());
    assertEquals(
        List.of(
            "--avro=true",
            "--avro-logical-types=false",
            "--avro-mode=native",
            "--graphql=true",
            "--graphql-plain-types=a+b",
            "--grpc=true",
            "--jackson=false",
            "--jsonschema=true",
            "--jsonschema-version=2020-12",
            "--micronaut-serde=true",
            "--native-image=true",
            "--package-suffix=.rec",
            "--proto-mode=both"),
        settings.flags());
  }

  @Test
  void modeValuesAreCaseInsensitiveAndNormalizedToLowerCase() {
    GeneratorSettings settings =
        new GeneratorSettings(
            null, null, "NATIVE", null, null, null, null, null, null, null, null, null, "BOTH",
            null, null, List.of());
    assertEquals(List.of("--avro-mode=native", "--proto-mode=both"), settings.flags());
  }

  @Test
  void anInvalidProtoModeNamesTheAllowedValues() {
    GeneratorSettings settings =
        new GeneratorSettings(
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "sideways",
            null,
            null,
            List.of());
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, settings::flags);
    assertTrue(String.valueOf(e.getMessage()).contains("protoMode"), e.getMessage());
    assertTrue(String.valueOf(e.getMessage()).contains("direct, native or both"), e.getMessage());
  }

  @Test
  void anInvalidAvroModeNamesTheAllowedValues() {
    GeneratorSettings settings =
        new GeneratorSettings(
            null, null, "both", null, null, null, null, null, null, null, null, null, null, null,
            null, List.of());
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, settings::flags);
    assertTrue(String.valueOf(e.getMessage()).contains("avroMode"), e.getMessage());
    assertTrue(String.valueOf(e.getMessage()).contains("direct or native"), e.getMessage());
  }

  @Test
  void needsProtobufJavaFollowsTheProtoMode() {
    assertEquals(false, GeneratorSettings.needsProtobufJava(null));
    assertEquals(false, GeneratorSettings.needsProtobufJava("direct"));
    assertEquals(true, GeneratorSettings.needsProtobufJava("native"));
    assertEquals(true, GeneratorSettings.needsProtobufJava("both"));
    assertEquals(true, GeneratorSettings.needsProtobufJava("BOTH"));
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class, () -> GeneratorSettings.needsProtobufJava("sideways"));
    assertTrue(String.valueOf(e.getMessage()).contains("protoMode"), e.getMessage());
  }

  @Test
  void viewNamingThenRawOptionsFollowTheTypedFlagsSoALaterKeyWins() {
    GeneratorSettings settings =
        new GeneratorSettings(
            true,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "I",
            "View",
            List.of("view_suffix=Shape", "x=y"));
    assertEquals(
        List.of(
            "--avro=true",
            "--opt",
            "view_prefix=I",
            "--opt",
            "view_suffix=View",
            "--opt",
            "view_suffix=Shape",
            "--opt",
            "x=y"),
        settings.flags());
  }

  @Test
  void aRawOptionWithoutAKeyOrEqualsIsRejected() {
    for (String bad : List.of("novalue", "=value", "")) {
      IllegalArgumentException e =
          assertThrows(IllegalArgumentException.class, () -> unset(List.of(bad)).flags());
      assertTrue(String.valueOf(e.getMessage()).contains("key=value"), e.getMessage());
    }
  }
}
