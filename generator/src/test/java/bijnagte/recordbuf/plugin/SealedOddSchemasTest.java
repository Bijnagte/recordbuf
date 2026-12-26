package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.cli.ProtoText;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

/**
 * Sealed messages with names and shapes that could clash with what is generated: each compiles, and
 * every record of each comes back equal from the wire and from JSON.
 */
class SealedOddSchemasTest {

  private static final String S = "option (recordbuf.sealed) = {oneof: \"kind\"};";
  private static final String VIEW = "option (recordbuf.view) = {};";
  private static final String DOG = "message Dog { string breed = 1; }";

  /** Builds a value of every record of every sealed type, with each text and number set. */
  private static final String DRIVER =
      """
      package e2e;
      import java.lang.reflect.*;
      import java.util.*;
      import tools.jackson.core.StreamReadFeature;
      import tools.jackson.core.json.JsonFactory;
      import tools.jackson.databind.json.JsonMapper;
      public class Driver {
        static final JsonMapper M = JsonMapper.builder(
            JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).build();
        public static Map<String, String> run() throws Exception {
          Map<String, String> out = new TreeMap<>();
          for (String name : new String[] {TYPES}) {
            Class<?> message = Class.forName(name);
            for (Class<?> type : message.getPermittedSubclasses()) out.put(type.getSimpleName(), check(message, type));
          }
          return out;
        }
        static String check(Class<?> message, Class<?> type) throws Exception {
          Object builder = type.getMethod("builder").invoke(null);
          for (Method m : builder.getClass().getDeclaredMethods()) {
            if (m.getParameterCount() != 1 || !Modifier.isPublic(m.getModifiers()) || m.isBridge()) continue;
            Class<?> p = m.getParameterTypes()[0];
            if (p == String.class) m.invoke(builder, "x");
            else if (p == int.class) m.invoke(builder, 3);
            else if (p == boolean.class || p == Boolean.class) m.invoke(builder, true);
          }
          Object value = builder.getClass().getMethod("build").invoke(builder);
          if (value.getClass() != type) return "is a " + value.getClass();
          byte[] bytes = (byte[]) type.getMethod("toByteArray").invoke(value);
          Object wire = message.getMethod("fromBytes", byte[].class).invoke(null, (Object) bytes);
          if (!wire.equals(value)) return "wire: " + wire + " not " + value;
          String json = M.writeValueAsString(value);
          M.readTree(json);
          Object read = M.readValue(json, message);
          if (!read.equals(value)) return "json " + json + ": " + read + " not " + value;
          if (!M.readValue(json, type).equals(value)) return "json as its own type";
          Object again = message.getMethod("builder", message).invoke(null, value);
          if (!again.getClass().getMethod("build").invoke(again).equals(value)) return "rebuilt";
          return "ok";
        }
      }
      """;

  @TempDir private Path dir;

  private Stream<DynamicTest> odd(String name, String types, String proto) {
    // Jackson reads the shape for Micronaut Serde too, by its @JsonTypeInfo.
    if (types.endsWith(" --jackson-only")) {
      String jackson = types.replace(" --jackson-only", "");
      return Stream.of(odd(name, jackson, proto, "--micronaut-serde=false"));
    }
    return Stream.of(
        odd(name, types, proto, "--micronaut-serde=false"),
        odd(name + " for Serde", types, proto, "--micronaut-serde"));
  }

  private DynamicTest odd(String name, String types, String proto, String flag) {
    return DynamicTest.dynamicTest(
        name,
        () -> {
          Map<String, String> files =
              new ProtoText(dir.resolve(name.replaceAll("\\W", "_")))
                  .file("odd.proto", "package p; option java_multiple_files = true;\n" + proto)
                  .generate("--avro=false", flag);
          files.put(
              "p/FieldOnly.java",
              "package p; import java.lang.annotation.*; @Target(ElementType.FIELD) public @interface"
                  + " FieldOnly {}");
          String names =
              Stream.of(types.split(" "))
                  .map(type -> "\"p." + type + "\"")
                  .collect(Collectors.joining(", "));

          Map<?, ?> result = ViewSchemas.compileAndRun(files, DRIVER.replace("TYPES", names));

          assertTrue(!result.isEmpty());
          result.forEach((type, outcome) -> assertEquals("ok", outcome, String.valueOf(type)));
        });
  }

  @TestFactory
  Stream<DynamicTest> each() {
    return Stream.of(
            odd(
                "one-letter names",
                "Pet",
                "message Pet { "
                    + S
                    + " string v = 1; string x = 2; oneof kind { Dog dog = 3; } } "
                    + DOG),
            odd(
                "a oneof named v",
                "Pet",
                "message Pet { option (recordbuf.sealed) = {oneof: \"v\"}; oneof v { Dog dog = 1; Cat x"
                    + " = 2; } } message Cat { string w = 1; } "
                    + DOG),
            odd(
                "a view field named v",
                "Data Pet",
                "message Data { "
                    + VIEW
                    + S
                    + " string name = 1; oneof kind { Dog dog = 2; } } message Pet { "
                    + S
                    + " Data v = 1 [(recordbuf.flatten) = {}]; } "
                    + DOG),
            odd(
                "deprecated",
                "Pet",
                "message Pet { option deprecated = true; "
                    + S
                    + " string name = 1 [deprecated = true]; oneof kind { Dog dog = 2 [deprecated ="
                    + " true]; string sku = 3 [deprecated = true]; } } message Dog { string breed = 1"
                    + " [deprecated = true]; }"),
            odd(
                "names of methods",
                "Pet",
                "message Pet { "
                    + S
                    + " string build = 1; string builder = 2; string copy = 3; string new_variant = 4;"
                    + " string from = 5; string to_builder = 6; string kind_type = 7; string value = 8;"
                    + " oneof kind { Dog class = 9; string from_json = 10; string from_bytes = 11; } }"
                    + " message Dog { string kind_fields = 1; string class_builder = 2; string unknowns"
                    + " = 3; string require = 4; string record = 5; string built = 6; }"),
            odd(
                "getters",
                "Data Pet Got",
                "message Data { "
                    + VIEW
                    + S
                    + " string name = 4; oneof kind { bool is_free = 1; Dog get_dog = 2; string get_x = 3; } }"
                    + " message Pet { "
                    + S
                    + " string id = 1; Data data = 2 [(recordbuf.flatten) = {}]; }"
                    + " message Got { option (recordbuf.sealed) = {oneof: \"get_kind\"}; string"
                    + " get_name = 1; oneof get_kind { Cat cat = 2; } }"
                    + " message Cat { bool is_good = 1; string get_free = 2; } "
                    + DOG),
            odd(
                "recursion",
                "Pet",
                "message Pet { "
                    + S
                    + " string name = 1; repeated Pet friends = 2; map<string, Pet> by_name = 3;"
                    + " oneof kind { Dog dog = 4; Pack pack = 5; } }"
                    + " message Pack { repeated Pet members = 1; Pet lead = 2; } "
                    + DOG),
            odd(
                "a wide message",
                "Pet",
                "message Pet { "
                    + S
                    + IntStream.range(1, 160)
                        .mapToObj(i -> " string f" + i + " = " + i + ";")
                        .collect(Collectors.joining())
                    + " Dog extra = 300; oneof kind { Dog dog = 200; Cat cat = 201; } } message Cat {"
                    + " string c = 1; } "
                    + DOG),
            odd(
                "two messages with the same members",
                "Pet Toy",
                "message Pet { "
                    + S
                    + " oneof kind { Dog dog = 1; } } message Toy { "
                    + S
                    + " oneof kind { Dog dog = 1; } } "
                    + DOG),
            odd(
                "annotations for fields only",
                "Pet",
                "option (recordbuf.carrier_java_annotation) = {type:"
                    + " \"p.FieldOnly\"}; message Pet { "
                    + S
                    + " string name = 1 [(recordbuf.field_java_annotation) = {type:"
                    + " \"p.FieldOnly\"}]; oneof kind { Dog dog = 2; } } message"
                    + " Dog { string breed = 1 [(recordbuf.field_java_annotation) = {type:"
                    + " \"p.FieldOnly\"}]; }"),
            odd(
                "a member that flattens a sealed view",
                "Data Pet",
                "message Data { "
                    + VIEW
                    + S
                    + " string name = 1; oneof kind { Cat cat = 2; string sku = 3; } } message Dog {"
                    + " Data data = 1 [(recordbuf.flatten) = {}]; } message Pet { option"
                    + " (recordbuf.sealed) = {oneof: \"what\"}; oneof what { Dog dog = 1; } } message"
                    + " Cat { string c = 1; }"),
            odd(
                "a sealed member at three levels",
                "Pet Dog Lab --jackson-only",
                "message Pet { "
                    + S
                    + " string name = 1; oneof kind { Dog dog = 2; Cat cat = 3; } } message Dog {"
                    + " option (recordbuf.sealed) = {oneof: \"breed\"}; int32 age = 1; oneof breed {"
                    + " Lab lab = 2; string mixed = 3; } } message Lab { option (recordbuf.sealed) ="
                    + " {oneof: \"color\"}; string toy = 1; oneof color { Cat gold = 2; string v ="
                    + " 3; } } message Cat { string c = 1; }"),
            odd(
                "a sealed member that is a view",
                "Dog Pet Row --jackson-only",
                "message Dog { "
                    + VIEW
                    + " option (recordbuf.sealed) = {oneof: \"breed\"}; int32 age = 1; oneof breed {"
                    + " string lab = 2; Cat fox = 3; } } message Pet { "
                    + S
                    + " string name = 1; oneof kind { Dog dog = 2; Cat cat = 3; } } message Row {"
                    + " option (recordbuf.sealed) = {oneof: \"breed\"}; string id = 1; Dog dog = 2"
                    + " [(recordbuf.flatten) = {}]; } message Cat { string c = 1; }"),
            odd(
                "two views and a nullable one",
                "Data Pet",
                "message Data { "
                    + VIEW
                    + S
                    + " string name = 1; oneof kind { Dog dog = 2; } } message Size { "
                    + VIEW
                    + " int32 width = 1; oneof unit { string cm = 2; } } message Tag { "
                    + VIEW
                    + " string label = 1; } message Pet { "
                    + S
                    + " Size size = 1 [(recordbuf.flatten) = {}]; Data data = 2 [(recordbuf.flatten) ="
                    + " {}]; Tag tag = 3 [(recordbuf.flatten) = {nullable: true}]; } "
                    + DOG))
        .flatMap(tests -> tests);
  }
}
