package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.ProtoText;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Which messages can be sealed, and what they are named. */
class SealedMessagesTest {

  private static final String HEAD = "package p;\noption java_multiple_files = true;\n";

  @TempDir private Path dir;
  private ProtoText protos;

  @BeforeEach
  void start() {
    protos = new ProtoText(dir);
  }

  /** {@code Pet}, sealed with the option value {@code sealed}, and the messages after it. */
  private static String pet(String sealed, String fields, String rest) {
    return HEAD
        + "message Pet { option (recordbuf.sealed) = {"
        + sealed
        + "}; string name = 1; "
        + fields
        + " oneof kind { Dog dog = 10; string sku = 11; } }\n"
        + rest;
  }

  private static final String DOG = "message Dog { string breed = 1; }";

  @Test
  void namesAreThoseOfTheMemberAndTheMessage() {
    Map<String, String> files =
        protos
            .file(
                "pay.proto",
                HEAD
                    + "message Payment { option (recordbuf.sealed) = {oneof: \"method\"};"
                    + " oneof method { Card credit_card = 1; string iban = 2; } }"
                    + " message Card { string number = 1; }")
            .generate("--avro=false");

    for (String name : List.of("Payment", "CreditCardPayment", "IbanPayment", "OtherPayment")) {
      assertTrue(files.containsKey("p/" + name + ".java"), files.keySet()::toString);
    }
    assertTrue(
        files.getOrDefault("p/Payment.java", "").contains("public sealed interface Payment"));
  }

  @Test
  void theOptionCanNameThem() {
    Map<String, String> files =
        protos
            .file(
                "pet.proto",
                pet(
                    "oneof: \"kind\" other_name: \"UnknownPet\" variant: {member: \"dog\" name:"
                        + " \"Hound\"}",
                    "",
                    DOG))
            .generate("--avro=false");

    assertTrue(files.containsKey("p/Hound.java"), files.keySet()::toString);
    assertTrue(files.containsKey("p/UnknownPet.java"), files.keySet()::toString);
    assertTrue(files.containsKey("p/SkuPet.java"), files.keySet()::toString);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          oneof: "sort"   | ``                         | message Dog {}  | message p.Pet has no oneof "sort"
          ``              | ``                         | message Dog {}  | message p.Pet has no oneof ""
          oneof: "kind" variant: {member: "cat" name: "X"} | `` | message Dog {} | names the record of "cat", which is no member
          oneof: "kind" other_name: "no name" | ``     | message Dog {}  | needs a record p.no name, which is no valid Java name
          oneof: "kind"   | ``                         | message Dog {} message DogPet {} | needs a record p.DogPet, but another type has that name
          oneof: "kind"   | ``                         | message Dog {} message DOGPet {} | needs a record p.DogPet, but another type has that name
          oneof: "kind"   | message DogPet {}          | message Dog {}  | needs a record p.DogPet, but a type nested in the message has that name
          oneof: "kind" other_name: "Builder" | ``     | message Dog {}  | needs a record p.Builder, but a type nested in the message
          oneof: "kind" other_name: "DogPet" | ``      | message Dog {}  | needs a record p.DogPet, but message p.Pet has that name
          oneof: "kind"   | ``                         | message Dog { string name = 1; }  | name() twice in the record DogPet, for field Pet.name and for field Dog.name
          oneof: "kind"   | ``                         | message Dog { string kind = 1; }  | kind() twice in the record DogPet
          oneof: "kind"   | ``                         | message Dog { string json_extras = 1; }  | the JSON property "jsonExtras" twice
          oneof: "kind"   | ``                         | message Dog { string dog = 1; string dog_value = 2; }  | dogValue() twice in the record DogPet
          oneof: "kind"   | string to_dog = 2;         | message Dog { option (recordbuf.view) = {}; string breed = 1; }  | toDog() twice in the record DogPet, for field Pet.to_dog and for the view Dog
          """)
  void theseFail(String sealed, String fields, String rest, String message) {
    String error = protos.file("pet.proto", pet(sealed, fields, rest)).error();

    assertTrue(error.contains(message), error);
  }

  @Test
  void aNameThatIsThereTwiceFailsWithoutJsonToo() {
    String error =
        protos
            .file("pet.proto", pet("oneof: \"kind\"", "", "message Dog { string name = 1; }"))
            .error("--jackson=false");

    assertTrue(error.contains("name() twice in the record DogPet"), error);
  }

  @Test
  void jsonNamesThatClashFailForSerdeToo() {
    String proto =
        pet(
            "oneof: \"kind\"",
            "",
            "message Dog { string title = 1 [(recordbuf.json_name) = \"name\"]; }");

    assertTrue(
        protos.file("pet.proto", proto).error("--micronaut-serde").contains("\"name\" twice"));
    protos.file("pet.proto", proto).generate("--jackson=false");
  }

  /** Only a view that is always there gives the record its {@code to<View>()} method. */
  @Test
  void aViewBelowANullableOneTakesNoName() {
    String proto =
        pet(
            "oneof: \"kind\"",
            "string to_coat = 2;",
            "message Dog { Look look = 1 [(recordbuf.flatten) = %s]; }"
                + " message Look { option (recordbuf.view) = {};"
                + " Coat coat = 1 [(recordbuf.flatten) = {}]; }"
                + " message Coat { option (recordbuf.view) = {}; string color = 1; }");

    protos.file("pet.proto", proto.replace("%s", "{nullable: true}")).generate();
    String error = protos.file("pet.proto", proto.replace("%s", "{}")).error();
    assertTrue(error.contains("toCoat() twice in the record DogPet"), error);
  }

  @Test
  void everyConflictIsReportedAtOnce() {
    String error =
        protos
            .file(
                "pet.proto",
                pet(
                    "oneof: \"kind\"",
                    "",
                    "message Dog { string name = 1; } message SkuPet {} message OtherPet {}"))
            .error();

    assertTrue(error.contains("p.SkuPet"), error);
    assertTrue(error.contains("p.OtherPet"), error);
    assertTrue(error.contains("Dog.name"), error);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ''                                          | {}               | is sealed by oneof "kind" of its view Data, which is not
          option (recordbuf.sealed) = {oneof: "coat"}; | {}               | is sealed by oneof "kind" of its view Data, which is not
          option (recordbuf.sealed) = {oneof: "kind"}; | {nullable: true} | message p.Row has no oneof "kind"
          """)
  void aCompositeNeedsASealedViewThatItRequires(String view, String flatten, String message) {
    String error =
        protos
            .file(
                "row.proto",
                HEAD
                    + "message Row { option (recordbuf.sealed) = {oneof: \"kind\"}; string id = 1;"
                    + " Data data = 2 [(recordbuf.flatten) = "
                    + flatten
                    + "]; }\nmessage Data { option (recordbuf.view) = {}; "
                    + view
                    + " oneof kind { Dog dog = 1; } oneof coat { string c = 2; } }\n"
                    + DOG)
            .error();

    assertTrue(error.contains(message), error);
  }

  @Test
  void withoutJacksonNothingRefersToIt() {
    Map<String, String> files =
        protos
            .file(
                "pet.proto",
                pet("oneof: \"kind\"", "", DOG)
                    + " service Pets { rpc Get(Pet) returns (stream Pet); }")
            .generate("--jackson=false");

    assertTrue(files.containsKey("p/PetsGrpc.java"), files.keySet()::toString);
    files.forEach((path, content) -> {
      for (String json : List.of("tools.jackson", "com.fasterxml", "recordbuf.json")) {
        assertFalse(content.contains(json), path + " has " + json);
      }
    });
  }

  /** The sealed message and its members come from files that other runs generate. */
  @Test
  void importedTypesAreKnownToBeSealed() throws Exception {
    Map<String, String> files =
        protos
            .file(
                "body.proto",
                HEAD
                    + "message Body { option (recordbuf.view) = {}; int32 height = 1; }"
                    + " message Horse { Body body = 1 [(recordbuf.flatten) = {}]; }")
            .file(
                "data.proto",
                "import \"body.proto\";\n"
                    + HEAD
                    + "message Data { option (recordbuf.view) = {}; option (recordbuf.sealed) ="
                    + " {oneof: \"kind\"}; string name = 1; oneof kind { Horse horse = 2; } }")
            .file(
                "row.proto",
                "import \"data.proto\";\n"
                    + HEAD
                    + "message Row { string id = 1; Data data = 2 [(recordbuf.flatten) = {}]; }")
            .generate("--avro=false");

    Map<?, ?> result =
        ViewSchemas.compileAndRun(
            files,
            """
            package e2e;
            import java.util.Map;
            import p.*;
            public class Driver {
              public static Map<String, String> run() throws Exception {
                Row row = Row.builder().id("1").kind(HorseData.builder().height(3).build().horse()).build();
                HorseData data = (HorseData) Row.fromBytes(row.toByteArray()).data();
                return Map.of("height", String.valueOf(data.height()));
              }
            }
            """);

    assertEquals("3", result.get("height"));
  }

  @Test
  void theShapeForMicronautSerde() {
    Map<String, String> files =
        protos
            .file("pet.proto", pet("oneof: \"kind\"", "", DOG))
            .generate("--avro=false", "--micronaut-serde");

    String pet = files.getOrDefault("p/Pet.java", "").replaceAll("\\s+", " ");
    assertTrue(pet.contains("include = As.EXISTING_PROPERTY"), pet);
    assertTrue(pet.contains("defaultImpl = OtherPet.class"), pet);
    assertTrue(pet.contains("@Type(value = DogPet.class, name = \"dog\")"), pet);
    assertFalse(pet.contains("fromJson"), pet);
    String dog = files.getOrDefault("p/DogPet.java", "").replaceAll("\\s+", " ");
    assertTrue(dog.contains("@JsonProperty(\"breed\") @Nullable String breed"), dog);
    assertTrue(dog.contains("InlineOneof.requireKind(Pet.Builder.KIND_MEMBERS, \"dog\""), dog);
    assertFalse(dog.contains("using ="), dog);
  }

  @Test
  void aSealedOneofOfScalars() throws Exception {
    Map<String, String> files =
        protos
            .file(
                "id.proto",
                HEAD
                    + "message Id { option (recordbuf.sealed) = {oneof: \"by\"};"
                    + " oneof by { string name = 1; int64 number = 2; bool any = 3; double part = 4;"
                    + " float share = 5; bytes raw = 6; uint32 count = 7; } }")
            .generate("--avro=false");

    Map<?, ?> result =
        ViewSchemas.compileAndRun(
            files,
            """
            package e2e;
            import java.util.Map;
            import p.*;
            import tools.jackson.databind.json.JsonMapper;
            public class Driver {
              public static Map<String, String> run() throws Exception {
                JsonMapper m = new JsonMapper();
                Id id = m.readValue("{\\"by\\":\\"number\\",\\"number\\":5}", Id.class);
                return Map.of(
                    "number", String.valueOf(((NumberId) id).number()),
                    "json", m.writeValueAsString(id),
                    "empty", String.valueOf(NumberId.builder().build().number() + CountId.builder().build().count()));
              }
            }
            """);

    assertEquals("5", result.get("number"));
    assertEquals("{\"by\":\"number\",\"number\":5}", result.get("json"));
    assertEquals("0", result.get("empty"));
  }
}
