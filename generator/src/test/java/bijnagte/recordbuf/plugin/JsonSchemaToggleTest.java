package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.bridge.JsonSchemaVersion;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.UninterpretedOption;
import com.google.protobuf.UnknownFieldSet;
import org.junit.jupiter.api.Test;

/**
 * The per-file {@code recordbuf.json_schema} bool (tag 50017), the {@code jsonschema} plugin flag
 * and the {@code jsonschema_version} parameter: enablement resolves {@code file > flag >
 * default(off)}, and the version defaults to the newest supported one.
 */
class JsonSchemaToggleTest {

  private static ProtoFile fileWithVarint(int value) {
    UnknownFieldSet uf =
        UnknownFieldSet.newBuilder()
            .addField(50017, UnknownFieldSet.Field.newBuilder().addVarint(value).build())
            .build();
    return load(
        FileDescriptorProto.newBuilder()
            .setName("f.proto")
            .setOptions(FileOptions.newBuilder().setUnknownFields(uf))
            .build());
  }

  private static ProtoFile fileWithUninterpreted(String literal) {
    UninterpretedOption opt =
        UninterpretedOption.newBuilder()
            .addName(
                UninterpretedOption.NamePart.newBuilder()
                    .setNamePart("recordbuf")
                    .setIsExtension(false))
            .addName(
                UninterpretedOption.NamePart.newBuilder()
                    .setNamePart("json_schema")
                    .setIsExtension(false))
            .setStringValue(ByteString.copyFromUtf8(literal))
            .build();
    return load(
        FileDescriptorProto.newBuilder()
            .setName("f.proto")
            .setOptions(FileOptions.newBuilder().addUninterpretedOption(opt))
            .build());
  }

  private static ProtoFile noOption() {
    return load(FileDescriptorProto.newBuilder().setName("f.proto").build());
  }

  private static ProtoFile load(FileDescriptorProto fd) {
    return new ModelLoader(new FileTable(""), "pkg").load(fd);
  }

  @Test
  void optionReadsFromBothPaths() {
    assertEquals(true, fileWithVarint(1).jsonSchemaToggle());
    assertEquals(false, fileWithVarint(0).jsonSchemaToggle());
    assertEquals(true, fileWithUninterpreted("true").jsonSchemaToggle());
    assertEquals(false, fileWithUninterpreted("false").jsonSchemaToggle());
    assertNull(noOption().jsonSchemaToggle());
  }

  @Test
  void defaultsToOff() {
    assertFalse(BridgeContext.empty().jsonSchemaEnabled(noOption()));
    assertFalse(BridgeContext.parse("package_suffix=.rec").jsonSchemaEnabled(noOption()));
  }

  @Test
  void flagEnablesAndDisables() {
    for (String on : new String[] {"on", "true", "1", "ON"}) {
      assertTrue(BridgeContext.parse("jsonschema=" + on).jsonSchemaEnabled(noOption()), on);
    }
    for (String off : new String[] {"off", "false", "0"}) {
      assertFalse(BridgeContext.parse("jsonschema=" + off).jsonSchemaEnabled(noOption()), off);
    }
    assertTrue(BridgeContext.parse("jsonschema").jsonSchemaEnabled(noOption()));
  }

  @Test
  void fileOptionBeatsFlag() {
    assertTrue(BridgeContext.parse("jsonschema=off").jsonSchemaEnabled(fileWithVarint(1)));
    assertFalse(BridgeContext.parse("jsonschema=on").jsonSchemaEnabled(fileWithVarint(0)));
    assertTrue(BridgeContext.empty().jsonSchemaEnabled(fileWithUninterpreted("true")));
  }

  @Test
  void versionDefaultsToLatest() {
    assertEquals(JsonSchemaVersion.latest(), BridgeContext.empty().jsonSchemaVersion());
    assertEquals(
        JsonSchemaVersion.latest(),
        BridgeContext.parse("jsonschema_version=latest").jsonSchemaVersion());
    assertEquals(
        JsonSchemaVersion.V2020_12,
        BridgeContext.parse("jsonschema_version=2020-12").jsonSchemaVersion());
    assertEquals(
        "https://json-schema.org/draft/2020-12/schema", JsonSchemaVersion.latest().schemaUri());
  }

  @Test
  void unknownVersionListsSupportedValues() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> BridgeContext.parse("jsonschema_version=draft-99").jsonSchemaVersion());
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("draft-99"), message);
    assertTrue(message.contains("2020-12"), message);
    assertTrue(message.contains("latest"), message);
  }
}
