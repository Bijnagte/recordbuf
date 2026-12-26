package bijnagte.recordbuf.plugin.jsonschema;

import static bijnagte.recordbuf.plugin.graphql.GraphQlFixtures.OTHER_FILE;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.UnknownFieldSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The JSON Schema bridge emits {@code jsonschema/<package path>/<stem>.schema.json} for an enabled
 * file, writes nothing for a disabled one, adds no other output, and refuses a file that turned the
 * Jackson surface off.
 */
class JsonSchemaBridgeTest {

  private static final int FILE_JSON_SCHEMA_TAG = 50017;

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

  /** {@code file} with {@code recordbuf.json_schema} and {@code recordbuf.jackson} set. */
  private static FileDescriptorProto with(
      FileDescriptorProto file, @Nullable Boolean jsonSchema, @Nullable Boolean jackson) {
    UnknownFieldSet.Builder unknown =
        UnknownFieldSet.newBuilder(
            GraphQlFixtures.file(file.getName(), file.getPackage(), null, jackson)
                .getOptions()
                .getUnknownFields());
    if (jsonSchema != null) {
      unknown.addField(
          FILE_JSON_SCHEMA_TAG,
          UnknownFieldSet.Field.newBuilder().addVarint(jsonSchema ? 1 : 0).build());
    }
    return file.toBuilder()
        .setOptions(FileOptions.newBuilder().setUnknownFields(unknown.build()))
        .build();
  }

  @Test
  void offByDefaultEmitsNoSchema() {
    Map<String, String> files = generate("avro=off", SHOP, OTHER);

    assertTrue(
        files.keySet().stream().noneMatch(n -> n.endsWith(".schema.json")),
        files.keySet().toString());
  }

  @Test
  void enablingItOnlyAddsTheSchemaFiles() {
    Map<String, String> off = generate("avro=off", SHOP, OTHER);
    Map<String, String> on = generate("avro=off,jsonschema=on", SHOP, OTHER);

    Map<String, String> added = new TreeMap<>(on);
    off.keySet().forEach(added::remove);
    assertEquals(
        List.of("jsonschema/other/other.schema.json", "jsonschema/shop/shop.schema.json"),
        List.copyOf(added.keySet()));
    off.forEach((name, content) -> assertEquals(content, on.get(name), name));
  }

  @Test
  void theSchemaIsUnaffectedByTheOtherBridges() {
    Map<String, String> plain = generate("avro=off,jsonschema=on", SHOP, OTHER);
    Map<String, String> all = generate("avro=on,graphql=on,jsonschema=on", SHOP, OTHER);

    assertEquals(
        plain.get("jsonschema/shop/shop.schema.json"), all.get("jsonschema/shop/shop.schema.json"));
    assertTrue(all.containsKey("graphql/shop/shop.graphqls"));
  }

  @Test
  void theSchemaPathFollowsTheJavaPackageIncludingThePackageSuffix() {
    Map<String, String> files = generate("avro=off,jsonschema=on,package_suffix=.rec", SHOP, OTHER);

    assertTrue(
        files.containsKey("jsonschema/shop/rec/shop.schema.json"), files.keySet().toString());
  }

  @Test
  void theVersionParameterSelectsTheSchemaDialect() {
    Map<String, String> files =
        generate("avro=off,jsonschema=on,jsonschema_version=2020-12", SHOP, OTHER);

    assertTrue(
        Objects.requireNonNull(files.get("jsonschema/shop/shop.schema.json"))
            .contains("\"$schema\" : \"https://json-schema.org/draft/2020-12/schema\""));
  }

  @Test
  void anUnsupportedVersionFailsGenerationListingTheSupportedOnes() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> generate("avro=off,jsonschema=on,jsonschema_version=draft-99", SHOP, OTHER));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("draft-99") && message.contains("2020-12"), message);
  }

  @Test
  void flagOnWithTheFileOptionOffEmitsNothingForThatFile() {
    Map<String, String> files =
        generate("avro=off,jsonschema=on", batch("a/batch.proto"), with(OTHER, false, null));

    assertFalse(files.containsKey("jsonschema/other/other.schema.json"), files.keySet().toString());
    assertTrue(files.containsKey("jsonschema/shop/batch.schema.json"));
  }

  @Test
  void theFileOptionOnEnablesWithoutTheFlag() {
    Map<String, String> files = generate("avro=off", SHOP, with(OTHER, true, null));

    assertTrue(files.containsKey("jsonschema/other/other.schema.json"), files.keySet().toString());
    assertFalse(files.containsKey("jsonschema/shop/shop.schema.json"));
  }

  @Test
  void aFileWithTheJacksonSurfaceOffFailsGenerationNamingBothOptions() {
    FileDescriptorProto noJackson = with(OTHER, true, false);

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> generate("avro=off", noJackson));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("recordbuf.json_schema"), message);
    assertTrue(message.contains("recordbuf.jackson"), message);
    assertTrue(message.contains(OTHER_FILE), message);
  }

  @Test
  void aJacksonOffFileIsFineWhenTheSchemaIsOffForIt() {
    Map<String, String> files = generate("avro=off,jsonschema=on", with(OTHER, false, false));

    assertTrue(files.keySet().stream().noneMatch(n -> n.endsWith(".schema.json")));
  }

  @Test
  void theFileOptionHasNoEffectWhenTheRunTurnsJacksonOff() {
    Map<String, String> files = generate("avro=off,jackson=off", with(OTHER, true, null));

    assertEquals(generate("avro=off,jackson=off", OTHER), files);
    assertTrue(files.containsKey("other/Badge.java"), files.keySet().toString());
  }

  @Test
  void askingForTheSchemaAndNoJacksonInTheRunFailsNamingBothSettings() {
    for (FileDescriptorProto file : List.of(OTHER, with(OTHER, true, null))) {
      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> generate("avro=off,jsonschema=on,jackson=off", file));

      String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
      assertTrue(message.contains("jsonschema=on"), message);
      assertTrue(message.contains("jackson=off"), message);
      assertTrue(message.contains(OTHER_FILE), message);
    }
  }

  @Test
  void aFileThatTurnsJacksonOffItselfStillFailsInARunWithoutJackson() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> generate("avro=off,jackson=off", with(OTHER, true, false)));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("recordbuf.json_schema"), message);
    assertTrue(message.contains("recordbuf.jackson = false"), message);
  }

  @Test
  void twoFilesMappingToTheSameSchemaPathFailGeneration() {
    FileDescriptorProto first = batch("a/batch.proto");
    FileDescriptorProto second = batch("b/batch.proto");

    IllegalStateException e =
        assertThrows(
            IllegalStateException.class, () -> generate("avro=off,jsonschema=on", first, second));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains("a/batch.proto") && message.contains("b/batch.proto"), message);
    assertTrue(message.contains("jsonschema/shop/batch.schema.json"), message);
  }

  @Test
  void twoFilesWithTheSameStemInDifferentJavaPackagesAreFine() {
    FileDescriptorProto first = batch("a/batch.proto");
    FileDescriptorProto second =
        FileDescriptorProto.newBuilder(batch("b/batch.proto"))
            .setOptions(FileOptions.newBuilder().setJavaPackage("elsewhere").build())
            .build();

    Map<String, String> files = generate("avro=off,jsonschema=on", first, second);

    assertTrue(files.containsKey("jsonschema/shop/batch.schema.json"), files.keySet().toString());
    assertTrue(files.containsKey("jsonschema/elsewhere/batch.schema.json"));
  }

  @Test
  void aReferenceIntoAFileWithoutASchemaFailsGeneration() {
    // Pet has a oneof case of other.Badge; only shop gets a schema, so the reference would dangle.
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> generate("avro=off", with(SHOP, true, null), with(OTHER, false, null)));

    String message = Objects.requireNonNull(e.getMessage(), "exception message should be set");
    assertTrue(message.contains(OTHER_FILE) && message.contains("recordbuf.json_schema"), message);
  }

  @Test
  void versionDefaultsToLatest() {
    assertEquals(JsonSchemaVersion.latest(), JsonSchemaBridge.schemaVersion(BridgeContext.empty()));
    assertEquals(
        JsonSchemaVersion.latest(),
        JsonSchemaBridge.schemaVersion(BridgeContext.parse("jsonschema_version=latest")));
    assertEquals(
        JsonSchemaVersion.V2020_12,
        JsonSchemaBridge.schemaVersion(BridgeContext.parse("jsonschema_version=2020-12")));
    assertEquals(
        "https://json-schema.org/draft/2020-12/schema", JsonSchemaVersion.latest().schemaUri());
  }

  @Test
  void unknownVersionListsSupportedValues() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () ->
                JsonSchemaBridge.schemaVersion(BridgeContext.parse("jsonschema_version=draft-99")));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("draft-99"), message);
    assertTrue(message.contains("2020-12"), message);
    assertTrue(message.contains("latest"), message);
  }

  /** A file in package {@code shop} with a single message named after its path. */
  private static FileDescriptorProto batch(String fileName) {
    String message = fileName.startsWith("a/") ? "AlphaBatch" : "BetaBatch";
    return GraphQlFixtures.file(fileName, "shop", null, null)
        .addMessageType(message(message, stringField("id", 1)))
        .build();
  }
}
