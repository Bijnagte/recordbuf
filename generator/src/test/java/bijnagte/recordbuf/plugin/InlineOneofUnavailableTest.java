package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.ProtoText;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An inline oneof whose JSON cannot be made: everything generates and works, and only the JSON of
 * the message fails, when it is used.
 */
class InlineOneofUnavailableTest {

  private static final String PET =
      """
      package p;
      option java_multiple_files = true;
      message Pet { string name = 1; oneof kind { %s Dog dog = 2; string sku = 3; } }
      message Data { option (recordbuf.view) = {}; oneof kind { %s Dog dog = 1; } }
      message Row { string id = 1; Data data = 2 [(recordbuf.flatten) = {}]; }
      """
          .replace(
              "%s", "option (recordbuf.json_oneof_style) = RECORDBUF_JSON_ONEOF_STYLE_INLINE;");

  private static final String DOG = "message Dog { string breed = 1; }\n";

  /** Puts a dog on the wire and back, then tries its JSON. */
  private static final String DRIVER =
      """
      package e2e;
      import java.util.LinkedHashMap;
      import java.util.Map;
      import p.*;
      import tools.jackson.databind.json.JsonMapper;
      public class Driver {
        public static Map<String, String> run() throws Exception {
          Map<String, String> out = new LinkedHashMap<>();
          Dog dog = Dog.builder().breed("Lab").build();
          Pet.Builder pet = Pet.builder().name("Rex");
          for (Class<?> c : Pet.Kind.class.getPermittedSubclasses()) {
            if (c == Dog.class) pet.kind((Pet.Kind) (Object) dog);
          }
          byte[] bytes = pet.build().toByteArray();
          out.put("wire", String.valueOf(Pet.fromBytes(bytes).equals(pet.build())));
          JsonMapper m = new JsonMapper();
          out.put("write", failure(() -> m.writeValueAsString(pet.build())));
          out.put("writeUnset", failure(() -> m.writeValueAsString(Pet.builder().build())));
          out.put("read", failure(() -> m.readValue("{\\"name\\":\\"Rex\\"}", Pet.class)));
          out.put("composite", failure(() -> m.writeValueAsString(Row.builder().data(Data.builder().build()).build())));
          out.put("compositeRead", failure(() -> m.readValue("{}", Row.class)));
          return out;
        }
        interface Json { Object run() throws Exception; }
        private static String failure(Json json) {
          try {
            return "no failure: " + json.run();
          } catch (Exception e) {
            return String.valueOf(e.getMessage());
          }
        }
      }
      """;

  @TempDir private Path dir;
  private ProtoText protos;

  @BeforeEach
  void start() {
    protos = new ProtoText(dir);
  }

  private static void assertOnlyJsonFails(Map<String, String> files, String reason)
      throws Exception {
    Map<?, ?> result = ViewSchemas.compileAndRun(files, DRIVER);

    assertEquals("true", result.get("wire"));
    for (String json : new String[] {"write", "writeUnset", "read"}) {
      String message = String.valueOf(result.get(json));
      assertTrue(message.contains("There is no JSON for p.Pet.Kind"), json + ": " + message);
      assertTrue(message.contains(reason), json + ": " + message);
    }
    for (String json : new String[] {"composite", "compositeRead"}) {
      String message = String.valueOf(result.get(json));
      assertTrue(message.contains("There is no JSON for p.Data.Kind"), json + ": " + message);
    }
  }

  @Test
  void underMicronautSerde() throws Exception {
    Map<String, String> files =
        protos.file("pet.proto", PET + DOG).generate("--micronaut-serde", "--avro=false");

    assertOnlyJsonFails(files, "micronaut_serde");
    files
        .values()
        .forEach(source -> {
          assertFalse(source.contains("using ="), source);
          assertFalse(source.contains("InlineOneof.members"), source);
        });
  }

  /** Serde chooses the record of the pet, whose creator then cannot choose that of the dog. */
  @Test
  void aSealedMemberUnderMicronautSerde() throws Exception {
    Map<String, String> files =
        protos
            .file(
                "pet.proto",
                """
                package p;
                option java_multiple_files = true;
                message Pet { option (recordbuf.sealed) = {oneof: "kind"}; string name = 1;
                  oneof kind { Dog dog = 2; Cat cat = 3; } }
                message Dog { option (recordbuf.sealed) = {oneof: "breed"}; int32 age = 1;
                  oneof breed { Lab lab = 2; string mixed = 3; } }
                message Lab { string toy = 1; }
                message Cat { string color = 1; }
                """)
            .generate("--micronaut-serde", "--avro=false");

    Map<?, ?> result =
        ViewSchemas.compileAndRun(
            files,
            """
            package e2e;
            import java.util.Map;
            import java.util.TreeMap;
            import p.*;
            import tools.jackson.databind.json.JsonMapper;
            public class Driver {
              public static Map<String, String> run() throws Exception {
                JsonMapper m = new JsonMapper();
                Map<String, String> out = new TreeMap<>();
                Pet dog = DogPet.builder().dog(LabDog.builder().toy("ball").build()).build();
                out.put("wire", String.valueOf(Pet.fromBytes(dog.toByteArray()).equals(dog)));
                out.put("cat", m.writeValueAsString(m.readValue("{\\"kind\\":\\"cat\\",\\"color\\":\\"red\\"}", Pet.class)));
                out.put("alone", m.writeValueAsString(m.readValue("{\\"breed\\":\\"lab\\",\\"toy\\":\\"x\\"}", Dog.class)));
                try { out.put("write", m.writeValueAsString(dog)); } catch (Exception e) { out.put("write", "failed: " + e.getMessage()); }
                try { out.put("read", "" + m.readValue("{\\"kind\\":\\"dog\\",\\"breed\\":\\"lab\\"}", Pet.class)); } catch (Exception e) { out.put("read", "failed: " + e.getMessage()); }
                return out;
              }
            }
            """);

    assertEquals("true", result.get("wire"));
    assertEquals("{\"kind\":\"cat\",\"name\":\"\",\"color\":\"red\"}", result.get("cat"));
    assertEquals("{\"breed\":\"lab\",\"age\":0,\"toy\":\"x\"}", result.get("alone"));
    for (String json : new String[] {"write", "read"}) {
      String message = String.valueOf(result.get(json));
      assertTrue(message.contains("There is no JSON for p.Dog.Breed"), json + ": " + message);
      assertTrue(message.contains("micronaut_serde"), json + ": " + message);
    }
    files.values().forEach(source -> assertFalse(source.contains("using ="), source));
  }

  @Test
  void whenTheFileOfAMemberHasJacksonOff() throws Exception {
    Map<String, String> files =
        protos
            .file(
                "dog.proto",
                "package p; option java_multiple_files = true;"
                    + " option (recordbuf.jackson) = false;\n"
                    + DOG)
            .file("pet.proto", "import \"dog.proto\";\n" + PET)
            .generate("--avro=false");

    assertOnlyJsonFails(files, "Jackson is off for dog.proto, which declares its member \"dog\"");
  }

  @Test
  void aJsonSchemaStillNeedsTheDefinitionOfTheMember() {
    String error =
        protos
            .file("dog.proto", "package p; option (recordbuf.jackson) = false;\n" + DOG)
            .file(
                "pet.proto", "import \"dog.proto\"; option (recordbuf.json_schema) = true;\n" + PET)
            .error();

    assertTrue(error.contains("dog.proto"), error);
  }

  @Test
  void theSchemaUnderMicronautSerdeHasTheInlineShape() {
    Map<String, String> files =
        protos.file("pet.proto", PET + DOG).generate("--micronaut-serde", "--jsonschema");

    String schema = files.getOrDefault("jsonschema/p/pet.schema.json", "");
    assertTrue(
        schema.replaceAll("\\s", "").contains("{\"$ref\":\"#/$defs/Dog\"},{\"type\""), schema);
  }

  @Test
  void aOneofWithoutMessagesIsFineUnderMicronautSerde() {
    String text = "message Pet { oneof kind { %s string a = 1; } }";
    Map<String, String> with =
        protos
            .file(
                "pet.proto",
                text.formatted(
                    "option (recordbuf.json_oneof_style) = RECORDBUF_JSON_ONEOF_STYLE_INLINE;"))
            .generate("--micronaut-serde");

    assertEquals(protos.file("pet.proto", text.formatted("")).generate("--micronaut-serde"), with);
  }
}
