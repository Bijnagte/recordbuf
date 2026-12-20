package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GeneratorSettingsTest {

  private static GeneratorSettings unset(List<String> options) {
    return new GeneratorSettings(
        null, null, null, null, null, null, null, null, null, null, null, null, null, options);
  }

  @Test
  void unsetSettingsAddNothing() {
    assertEquals(List.of(), unset(List.of()).flags());
  }

  @Test
  void eachTypedSettingBecomesItsFlag() {
    GeneratorSettings settings =
        new GeneratorSettings(
            true, false, true, true, "a+b", true, true, "2020-12", true, true, ".rec", null, null,
            List.of());
    assertEquals(
        List.of(
            "--avro=true",
            "--avro-logical-types=false",
            "--avro-native=true",
            "--graphql=true",
            "--graphql-plain-types=a+b",
            "--grpc=true",
            "--jsonschema=true",
            "--jsonschema-version=2020-12",
            "--micronaut-serde=true",
            "--native-image=true",
            "--package-suffix=.rec"),
        settings.flags());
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
