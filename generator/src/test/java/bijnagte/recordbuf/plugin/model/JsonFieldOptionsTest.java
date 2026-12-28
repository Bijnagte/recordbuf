package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.ProtoText;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Where {@code recordbuf.json_alias} and {@code recordbuf.json_omit_default} are refused. */
class JsonFieldOptionsTest {

  @TempDir private Path dir;
  private ProtoText protos;

  @BeforeEach
  void start() {
    protos = new ProtoText(dir);
  }

  private static String message(String fields) {
    return "package p;\nmessage M { "
        + fields
        + " }\nmessage Dog { string breed = 1 [(recordbuf.json_alias) = \"race\"]; }\n"
        + "message V { option (recordbuf.view) = {}; string low = 1; }\n";
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          string a = 1; string b = 2 [(recordbuf.json_alias) = "a"];
          string a = 1 [(recordbuf.json_alias) = "a"];
          string a = 1 [(recordbuf.json_alias) = ""];
          string a = 1 [(recordbuf.json_alias) = "x", (recordbuf.json_alias) = "x"];
          string a = 1 [(recordbuf.json_alias) = "x"]; string b = 2 [(recordbuf.json_alias) = "x"];
          string a = 1 [(recordbuf.json_name) = "c"]; string b = 2 [(recordbuf.json_alias) = "a"];
          string a = 1 [(recordbuf.json_alias) = "jsonExtras"];
          string a = 1 [(recordbuf.json_alias) = "low"]; V v = 2 [(recordbuf.flatten) = {}];
          V v = 1 [(recordbuf.flatten) = {}, (recordbuf.json_alias) = "x"];
          string a = 1 [(recordbuf.json_alias) = "kind"]; oneof kind { string s = 2; }
          oneof kind { string s = 1; string t = 2 [(recordbuf.json_alias) = "s"]; }
          """)
  void anAliasThatIsNoNewNameFails(String fields) {
    String error = protos.file("m.proto", message(fields)).error();

    assertTrue(error.contains("recordbuf.json_alias"), error);
  }

  private static String inline(String members) {
    return "oneof kind { option (recordbuf.json_oneof_style) = RECORDBUF_JSON_ONEOF_STYLE_INLINE; "
        + members
        + " }";
  }

  @Test
  void theAliasesOfInlineMembersMustDiffer() {
    String error =
        protos
            .file(
                "m.proto",
                message(inline("Dog dog = 1; V cat = 2 [(recordbuf.json_alias) = \"dog\"];")))
            .error();

    assertTrue(error.contains("recordbuf.json_alias"), error);
  }

  /** The alias of an inline member is only a value, but those of its fields are properties. */
  @Test
  void theAliasOfAnInlineMembersFieldIsAProperty() {
    String dog = inline("Dog dog = 1 [(recordbuf.json_alias) = \"%s\"];");
    String error =
        protos
            .file("m.proto", message("string a = 2; string race = 3; " + dog.formatted("a")))
            .error();

    assertTrue(error.contains("the JSON property \"race\" twice"), error);
    assertFalse(error.contains("the JSON property \"a\" twice"), error);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          Dog a = 1 [OMIT];                                   | a message has no default
          optional int32 a = 1 [OMIT];                        | left out when it is not set
          string a = 1 [(recordbuf.java_type) = "java.util.UUID", OMIT]; | left out when it is not set
          string a = 1 [(recordbuf.constraints) = {not_null: true}, OMIT]; | not_null
          V a = 1 [(recordbuf.flatten) = {}, OMIT];           | a message has no default
          oneof kind { string a = 1 [OMIT]; }                 | oneof member
          """)
  void aFieldWhoseDefaultCannotBeLeftOutFails(String field, String reason) {
    String fields = field.replace("OMIT", "(recordbuf.json_omit_default) = true");
    String error = protos.file("m.proto", message(fields)).error();

    assertTrue(error.contains("recordbuf.json_omit_default"), error);
    assertTrue(error.contains(reason), error);
  }

  @Test
  void theOptionsHaveNoEffectWithJacksonOff() {
    protos
        .file(
            "m.proto",
            "package p;\noption (recordbuf.jackson) = false;\nmessage M { "
                + "optional int32 a = 1 [(recordbuf.json_omit_default) = true]; "
                + "string b = 2 [(recordbuf.json_alias) = \"a\"]; }")
        .generate();
  }
}
