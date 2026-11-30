package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeContext;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.UnknownFieldSet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The per-file {@code recordbuf.avro_logical_types} bool (tag 50018), the {@code
 * avro_logical_types} plugin flag, and their resolution: file, then flag, then off.
 */
class AvroLogicalTypesToggleTest {

  private static ProtoFile file(@Nullable Integer value) {
    FileDescriptorProto.Builder fd = FileDescriptorProto.newBuilder().setName("f.proto");
    if (value != null) {
      fd.setOptions(
          FileOptions.newBuilder()
              .setUnknownFields(
                  UnknownFieldSet.newBuilder()
                      .addField(50018, UnknownFieldSet.Field.newBuilder().addVarint(value).build())
                      .build()));
    }
    return new ModelLoader(new FileTable(""), "pkg").load(fd.build());
  }

  @Test
  void theOptionIsReadAndAbsentIsNull() {
    assertEquals(true, file(1).avroLogicalTypesToggle());
    assertEquals(false, file(0).avroLogicalTypesToggle());
    assertNull(file(null).avroLogicalTypesToggle());
  }

  @Test
  void defaultsToOff() {
    assertFalse(BridgeContext.empty().avroLogicalTypes(file(null)));
    assertFalse(BridgeContext.parse("package_suffix=.rec").avroLogicalTypes(file(null)));
  }

  @Test
  void theFlagTurnsItOnForFilesWithoutTheOption() {
    assertTrue(BridgeContext.parse("avro_logical_types=on").avroLogicalTypes(file(null)));
    assertFalse(BridgeContext.parse("avro_logical_types=off").avroLogicalTypes(file(null)));
  }

  @Test
  void theFileOptionBeatsTheFlag() {
    assertFalse(BridgeContext.parse("avro_logical_types=on").avroLogicalTypes(file(0)));
    assertTrue(BridgeContext.parse("avro_logical_types=off").avroLogicalTypes(file(1)));
  }
}
