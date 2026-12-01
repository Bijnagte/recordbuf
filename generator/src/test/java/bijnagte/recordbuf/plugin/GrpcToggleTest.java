package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.bridge.BridgeContext;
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
 * U1 of the gRPC stubs plan: the per-file {@code recordbuf.grpc} bool (tag 50020) and the {@code
 * grpc} plugin flag resolve in the order {@code file > flag > default(on)}.
 */
class GrpcToggleTest {

  private static ProtoFile fileWithVarint(int value) {
    UnknownFieldSet uf =
        UnknownFieldSet.newBuilder()
            .addField(50020, UnknownFieldSet.Field.newBuilder().addVarint(value).build())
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
                UninterpretedOption.NamePart.newBuilder().setNamePart("grpc").setIsExtension(false))
            .setStringValue(ByteString.copyFromUtf8(literal))
            .build();
    return load(
        FileDescriptorProto.newBuilder()
            .setName("f.proto")
            .setOptions(FileOptions.newBuilder().addUninterpretedOption(opt))
            .build());
  }

  private static ProtoFile load(FileDescriptorProto fd) {
    return new ModelLoader(new FileTable(""), "pkg").load(fd);
  }

  private static ProtoFile noOption() {
    return load(FileDescriptorProto.newBuilder().setName("f.proto").build());
  }

  @Test
  void optionIsReadFromBothPaths() {
    assertEquals(true, fileWithVarint(1).grpcToggle());
    assertEquals(false, fileWithVarint(0).grpcToggle());
    assertEquals(true, fileWithUninterpreted("true").grpcToggle());
    assertEquals(false, fileWithUninterpreted("false").grpcToggle());
    assertNull(noOption().grpcToggle());
  }

  @Test
  void noOptionAndNoFlagIsOn() {
    assertTrue(BridgeContext.empty().grpcEnabled(noOption()));
    assertTrue(BridgeContext.parse("avro=on,package_suffix=.rec").grpcEnabled(noOption()));
  }

  @Test
  void flagTurnsItOffWhenTheFileIsSilent() {
    assertFalse(BridgeContext.parse("grpc=off").grpcEnabled(noOption()));
    assertFalse(BridgeContext.parse("grpc=false").grpcEnabled(noOption()));
    assertTrue(BridgeContext.parse("grpc=on").grpcEnabled(noOption()));
  }

  @Test
  void fileOptionWinsOverTheFlag() {
    assertTrue(BridgeContext.parse("grpc=off").grpcEnabled(fileWithVarint(1)));
    assertFalse(BridgeContext.parse("grpc=on").grpcEnabled(fileWithVarint(0)));
    assertFalse(BridgeContext.empty().grpcEnabled(fileWithVarint(0)));
  }
}
