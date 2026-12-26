package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.ProtoText;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which schemas with an inline oneof generate, and how the others fail. */
class InlineOneofsTest {

  private static final String INLINE =
      "option (recordbuf.json_oneof_style) = RECORDBUF_JSON_ONEOF_STYLE_INLINE;";

  /** {@code Pet} with the fields {@code pet} and an inline oneof of {@code Dog} and {@code Cat}. */
  private static String pet(String pet, String dog, String cat) {
    return "package p;\nmessage Pet { string name = 1; "
        + pet
        + " oneof kind { "
        + INLINE
        + " Dog dog = 10; Cat cat = 11; string sku = 12; } }\nmessage Dog { "
        + dog
        + " }\nmessage Cat { "
        + cat
        + " }\n";
  }

  @TempDir private Path dir;
  private ProtoText protos;

  @BeforeEach
  void start() {
    protos = new ProtoText(dir);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ''                     | string size = 1; | int32 size = 1;
          ''                     | string dog = 1;  | string cat = 1;
          ''                     | string cat = 1;  | string breed = 1;
          ''                     | ''               | ''
          """)
  void theseNamesDoNotClash(String pet, String dog, String cat) {
    protos.file("pet.proto", pet(pet, dog, cat)).generate();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ''                          | string name = 1;       | name       | p.Pet.name        | p.Dog.name
          ''                          | string sku = 1;        | sku        | p.Pet.sku         | p.Dog.sku
          ''                          | string kind = 1;       | kind       | p.Pet.kind        | p.Dog.kind
          string price_cents = 2;     | string price_cents = 1; | priceCents | p.Pet.price_cents | p.Dog.price_cents
          ''                          | string x = 1 [(recordbuf.json_name) = "name"]; | name | p.Pet.name | p.Dog.x
          string old = 2 [(recordbuf.json_name) = "new"]; | string old = 1; | old | p.Pet.old | p.Dog.old
          string x = 2 [(recordbuf.json_name) = "dog"]; | string breed = 1; | dog | p.Pet.x | p.Pet.dog
          oneof other { string size = 3; } | string size = 1;  | size       | p.Pet.size        | p.Dog.size
          ''                          | string json_extras = 1; | jsonExtras | unknown properties | p.Dog.json_extras
          """)
  void aNameThatIsThereTwiceFails(String pet, String dog, String name, String one, String other) {
    String error = protos.file("pet.proto", pet(pet, dog, "bool indoor = 1;")).error();

    assertTrue(error.contains("the JSON property \"" + name + "\" twice"), error);
    assertTrue(error.contains(one), error);
    assertTrue(error.contains(other), error);
  }

  @Test
  void everyClashIsReportedAtOnce() {
    String error =
        protos
            .file("pet.proto", pet("", "string name = 1; string sku = 2;", "string kind = 1;"))
            .error();

    assertTrue(error.contains("p.Dog.name"), error);
    assertTrue(error.contains("p.Dog.sku"), error);
    assertTrue(error.contains("p.Cat.kind"), error);
  }

  @Test
  void thePropertiesOfTwoInlineOneofsMustDiffer() {
    String error =
        protos
            .file(
                "pet.proto",
                "message Pet { oneof a { "
                    + INLINE
                    + " A x = 1; } oneof b { "
                    + INLINE
                    + " B y = 2; } }\nmessage A { string size = 1; }\nmessage B { int32 size = 1; }")
            .error();

    assertTrue(error.contains("the JSON property \"size\" twice"), error);
  }

  @Test
  void whatAMemberFlattensAndItsOwnOneofsCount() {
    String error =
        protos
            .file(
                "pet.proto",
                """
                message Pet { string breed = 1; string length = 2; string coat = 3;
                  oneof kind { %1$s Dog dog = 10; } }
                message Data { option (recordbuf.view) = {}; string breed = 1; }
                message Dog { Data data = 1 [(recordbuf.flatten) = {}];
                  oneof coat { %1$s Curl curl = 2; } }
                message Curl { int32 length = 1; }
                """
                    .formatted(INLINE))
            .error();

    assertTrue(error.contains("Data.breed"), error);
    assertTrue(error.contains("Curl.length"), error);
    assertTrue(error.contains("the discriminator of oneof Dog.coat"), error);
  }

  @Test
  void aCompositeCountsTheOneofsOfItsViews() {
    String error =
        protos
            .file(
                "pet.proto",
                """
                message Pet { string breed = 1; Data data = 2 [(recordbuf.flatten) = {}]; }
                message Data { option (recordbuf.view) = {}; oneof kind { %s Dog dog = 1; } }
                message Dog { string breed = 1; }
                """
                    .formatted(INLINE))
            .error();

    assertTrue(error.contains("message Pet would have the JSON property \"breed\" twice"), error);
    assertFalse(error.contains("message Data would"), error);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "message A { oneof k { %1$s A a = 1; } }",
        "message A { oneof k { %1$s B b = 1; } }\nmessage B { oneof j { %1$s A a = 1; } }"
      })
  void anInlineMemberCannotContainItself(String text) {
    String error = protos.file("a.proto", text.formatted(INLINE)).error();

    assertTrue(error.contains("is inline but contains itself: A -> "), error);
  }

  @Test
  void withoutJsonNothingClashes() {
    String clash = pet("", "string name = 1;", "bool indoor = 1;");

    protos.file("pet.proto", clash).generate("--jackson=false");
    protos.file("pet.proto", clash).generate("--micronaut-serde");
    protos
        .file(
            "pet.proto",
            clash.replace("package p;", "package p; option (recordbuf.jackson) = false;"))
        .generate();
  }

  @Test
  void aMemberFromAFileWithJacksonOffDoesNotStopGeneration() {
    protos
        .file(
            "dog.proto",
            "package p; option (recordbuf.jackson) = false; message Dog { string name = 1; }")
        .file(
            "pet.proto",
            "package p; import \"dog.proto\"; message Pet { string name = 1; oneof kind { "
                + INLINE
                + " Dog dog = 2; } }")
        .generate();
  }

  @Test
  void aGrpcClientCanGenerateWithoutJson() {
    Map<String, String> files =
        protos
            .file(
                "pet.proto",
                pet("string x = 2 [(recordbuf.json_name) = \"y\"];", "string breed = 1;", "")
                    + "service Pets { rpc Get(Pet) returns (Pet); }")
            .generate("--jackson=false");

    assertTrue(files.keySet().stream().anyMatch(f -> f.endsWith("PetsGrpc.java")), files::toString);
    files.forEach((path, content) -> {
      for (String json : List.of("tools.jackson", "com.fasterxml", "bijnagte.recordbuf.json")) {
        assertFalse(content.contains(json), path + " has " + json);
      }
    });
  }

  @Test
  void aOneofWithoutMessagesIsAsWithoutTheOption() {
    String text = "message Pet { oneof kind { %s string a = 1; int32 b = 2; } }";
    Map<String, String> with = protos.file("pet.proto", text.formatted(INLINE)).generate();
    Map<String, String> without = protos.file("pet.proto", text.formatted("")).generate();

    assertEquals(without, with);
  }

  /** Their classes cannot both be on a file system that ignores case, so no fixture has them. */
  @Test
  void oneofsThatDifferInCaseHaveTheirOwnConstants() {
    String pet =
        String.join(
            "",
            protos
                .file(
                    "pet.proto",
                    "message Pet { oneof homeType { %1$s A x = 1; } oneof hometype { %1$s B y = 2; } } message A { string a = 1; } message B { string b = 1; }"
                        .formatted(INLINE))
                .generate("--avro=false")
                .values());

    assertTrue(pet.contains("Members HOME_TYPE_MEMBERS ="), pet);
    assertTrue(pet.contains("Members HOMETYPE_MEMBERS ="), pet);
  }

  @Test
  void theOptionHasNoEffectOnAViewFromAFileWithJacksonOff() {
    Map<String, String> files =
        protos
            .file(
                "data.proto",
                "package p; option java_multiple_files = true; option (recordbuf.jackson) = false;"
                    + " message Data { option (recordbuf.view) = {}; oneof kind { "
                    + INLINE
                    + " Dog dog = 1; } } message Dog { string breed = 1; }")
            .file(
                "pet.proto",
                "package p; option java_multiple_files = true; import \"data.proto\";"
                    + " message Pet { Data data = 1 [(recordbuf.flatten) = {}]; }")
            .generate("--avro=false");

    String pet = files.getOrDefault("p/Pet.java", "");
    assertTrue(pet.contains("JsonOneof.select("), pet);
    assertFalse(pet.contains("InlineOneof"), pet);
  }
}
