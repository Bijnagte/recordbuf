package bijnagte.recordbuf.plugin.nativeimage;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * With {@code native_image=on} the generator writes {@code reachability-metadata.json} (and, when
 * Avro is on, {@code native-image.properties}) under {@code
 * META-INF/native-image/recordbuf-generated/<java package path>/<stem>/}; with it off it writes
 * nothing of the kind.
 */
class NativeImageEmitterTest {

  private static final String SHOP_DIR = "META-INF/native-image/recordbuf-generated/shop/shop/";
  private static final FileDescriptorProto SHOP = GraphQlFixtures.shop();
  private static final FileDescriptorProto OTHER = GraphQlFixtures.otherFile();

  private static Map<String, String> generate(String parameter, FileDescriptorProto... files) {
    List<String> toGenerate = Arrays.stream(files).map(FileDescriptorProto::getName).toList();
    CodeGeneratorResponse response =
        new CodeGenerator().generate(GraphQlFixtures.request(parameter, toGenerate, files));
    Map<String, String> out = new TreeMap<>();
    response.getFileList().forEach(f -> out.put(f.getName(), f.getContent()));
    return out;
  }

  /** The {@code type} values of a metadata document, in file order. */
  private static List<String> types(String json) {
    List<String> types = new ArrayList<>();
    for (String line : json.lines().toList()) {
      String trimmed = line.trim();
      if (trimmed.startsWith("\"type\": \"")) {
        types.add(trimmed.substring("\"type\": \"".length(), trimmed.length() - 2));
      }
    }
    return types;
  }

  private static String content(Map<String, String> files, String path) {
    return Objects.requireNonNull(files.get(path), () -> path + " in " + files.keySet());
  }

  @Test
  void offByDefaultEmitsNothing() {
    Map<String, String> files = generate("avro=on", SHOP, OTHER);

    assertTrue(
        files.keySet().stream().noneMatch(name -> name.startsWith("META-INF/")),
        files.keySet().toString());
  }

  @Test
  void enablingItOnlyAddsTheMetadataFiles() {
    Map<String, String> off = generate("avro=on", SHOP, OTHER);
    Map<String, String> on = generate("avro=on,native_image=on", SHOP, OTHER);

    Map<String, String> added = new TreeMap<>(on);
    off.keySet().forEach(added::remove);
    assertEquals(
        List.of(
            "META-INF/native-image/recordbuf-generated/other/other/native-image.properties",
            "META-INF/native-image/recordbuf-generated/other/other/reachability-metadata.json",
            SHOP_DIR + "native-image.properties",
            SHOP_DIR + "reachability-metadata.json"),
        List.copyOf(added.keySet()));
    off.forEach((name, content) -> assertEquals(content, on.get(name), name));
  }

  @Test
  void everyRecordShapeIsRegisteredWithAllItsMembers() {
    Map<String, String> files = generate("avro=off,native_image=on", SHOP, OTHER);

    // Messages, the value records of non-identity oneof cases (Dog, Cat, Bird and the PetStatus
    // enum are identity cases: their own types), and one entry record per map field, sorted.
    assertEquals(
        List.of(
            "shop.Bird",
            "shop.Cat",
            "shop.Customer",
            "shop.Dog",
            "shop.Order",
            "shop.Order$AttributesEntry",
            "shop.Order$CatsEntry",
            "shop.Pet",
            "shop.Pet$Kind$BadgeValue",
            "shop.Pet$Kind$SkuValue",
            "shop.Specimen"),
        types(content(files, SHOP_DIR + "reachability-metadata.json")));
  }

  @Test
  void theMetadataIsTheExactReachabilityJson() {
    FileDescriptorProto file =
        GraphQlFixtures.file("one/one.proto", "one", null, null)
            .addMessageType(message("One", stringField("name", 1)))
            .build();

    Map<String, String> files = generate("avro=off,native_image=on", file);

    assertEquals(
        """
        {
          "reflection": [
            {
              "type": "one.One",
              "allDeclaredConstructors": true,
              "allDeclaredMethods": true,
              "allDeclaredFields": true
            }
          ]
        }
        """,
        content(
            files, "META-INF/native-image/recordbuf-generated/one/one/reachability-metadata.json"));
    assertFalse(
        files.containsKey(
            "META-INF/native-image/recordbuf-generated/one/one/native-image.properties"),
        "no Avro, nothing to initialize at run time");
  }

  @Test
  void nestedMessagesAreRegisteredAtEveryDepthWithDollarBinaryNames() {
    DescriptorProto.Builder inner =
        message("Inner", stringField("name", 1))
            .addNestedType(message("Leaf", stringField("x", 1)));
    FileDescriptorProto file =
        GraphQlFixtures.file("nest/nest.proto", "nest", null, null)
            .addMessageType(message("Outer", stringField("name", 1)).addNestedType(inner))
            .build();

    Map<String, String> files = generate("avro=off,native_image=on", file);

    assertEquals(
        List.of("nest.Outer", "nest.Outer$Inner", "nest.Outer$Inner$Leaf"),
        types(
            content(
                files,
                "META-INF/native-image/recordbuf-generated/nest/nest/reachability-metadata.json")));
  }

  @Test
  void avroTwinsGetConstructorsOnlyAndTheirPackagesInitializeAtRunTime() {
    Map<String, String> files = generate("avro=on,avro_mode=native,native_image=on", SHOP, OTHER);

    String json = content(files, SHOP_DIR + "reachability-metadata.json");
    List<String> types = types(json);
    assertTrue(types.contains("shop.OrderAvro"), types.toString());
    assertTrue(types.contains("shop.RecordbufUnknownField"), types.toString());
    // The Avro twins of the well-known types are generated into the project as well.
    assertTrue(types.contains("bijnagte.recordbuf.avro.wkt.Duration"), types.toString());
    assertFalse(types.contains("shop.OrderAvroConverter"), "a converter is not an Avro twin");
    // The records come first, then the twins, each group sorted.
    int firstTwin = types.indexOf("bijnagte.recordbuf.avro.wkt.Duration");
    assertTrue(types.subList(0, firstTwin).stream().noneMatch(t -> t.endsWith("Avro")));
    assertEquals(
        types.subList(firstTwin, types.size()),
        types.subList(firstTwin, types.size()).stream().sorted().toList());
    assertTrue(
        json.contains(
            "{\n      \"type\": \"shop.OrderAvro\",\n      \"allDeclaredConstructors\": true\n    }"),
        json);
    // Each twin is named; a package would also initialize its subpackages and every other class in
    // it, such as the records the project keeps beside the twins.
    String properties = content(files, SHOP_DIR + "native-image.properties");
    assertEquals(
        "Args = --initialize-at-run-time="
            + String.join(
                ",",
                types.subList(types.indexOf("bijnagte.recordbuf.avro.wkt.Duration"), types.size()))
            + "\n",
        properties);
    assertTrue(properties.contains("shop.OrderAvro,"), properties);
    assertFalse(properties.contains("=shop,") || properties.contains(",shop,"), properties);
    assertFalse(properties.contains("shop.Order,"), properties);
  }

  @Test
  void theOutputIsDeterministic() {
    assertEquals(
        generate("avro=on,native_image=on", SHOP, OTHER),
        generate("avro=on,native_image=on", SHOP, OTHER));
  }

  @Test
  void theDirectoryFollowsTheJavaPackageIncludingThePackageSuffix() {
    Map<String, String> files =
        generate("avro=off,native_image=on,package_suffix=.rec", SHOP, OTHER);

    assertTrue(
        files.containsKey(
            "META-INF/native-image/recordbuf-generated/shop/rec/shop/reachability-metadata.json"),
        files.keySet().toString());
  }

  @Test
  void aFileWithoutRecordsAndWithoutHintsEmitsNothing() {
    FileDescriptorProto file =
        GraphQlFixtures.file("empty/empty.proto", "empty", null, null)
            .addEnumType(GraphQlFixtures.enumType("Color", "COLOR_UNSPECIFIED"))
            .build();

    Map<String, String> files = generate("avro=on,native_image=on", file);

    assertTrue(files.keySet().stream().noneMatch(name -> name.startsWith("META-INF/")));
  }

  @Test
  void aFileWithoutAPackageInitializesItsTwinsByClassName() {
    FileDescriptorProto file =
        GraphQlFixtures.file("bare.proto", "", null, null)
            .addMessageType(message("Bare", stringField("name", 1)))
            .build();

    Map<String, String> files = generate("avro=on,native_image=on", file);

    String dir = "META-INF/native-image/recordbuf-generated/bare/bare/";
    assertEquals(
        List.of("bare.Bare", "BareAvro", "RecordbufUnknownField"),
        types(content(files, dir + "reachability-metadata.json")));
    assertEquals(
        "Args = --initialize-at-run-time=BareAvro,RecordbufUnknownField\n",
        content(files, dir + "native-image.properties"));
  }

  @Test
  void twoFilesWritingTheSameDirectoryFailGeneration() {
    FileDescriptorProto first =
        GraphQlFixtures.file("a/same.proto", "dup", null, null)
            .addMessageType(message("A", stringField("name", 1)))
            .build();
    FileDescriptorProto second =
        GraphQlFixtures.file("b/same.proto", "dup", null, null)
            .addMessageType(message("B", stringField("name", 1)))
            .build();

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class, () -> generate("avro=off,native_image=on", first, second));

    String text = Objects.requireNonNull(e.getMessage());
    assertTrue(
        text.contains("a/same.proto")
            && text.contains("b/same.proto")
            && text.contains("META-INF/native-image/recordbuf-generated/dup/same/"),
        text);
  }
}
