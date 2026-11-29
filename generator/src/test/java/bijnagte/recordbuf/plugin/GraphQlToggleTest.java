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
 * U1 of the GraphQL bridge plan: the per-file {@code recordbuf.graphql} bool (tag 50014) and the
 * {@code graphql} plugin flag resolve in the order {@code file > flag > default(off)}, unlike Avro,
 * whose default is on.
 */
class GraphQlToggleTest {

  private static ProtoFile fileWithVarint(int value) {
    UnknownFieldSet uf =
        UnknownFieldSet.newBuilder()
            .addField(50014, UnknownFieldSet.Field.newBuilder().addVarint(value).build())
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
                    .setNamePart("graphql")
                    .setIsExtension(false))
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
    assertEquals(true, fileWithVarint(1).graphqlToggle());
    assertEquals(false, fileWithVarint(0).graphqlToggle());
    assertEquals(true, fileWithUninterpreted("true").graphqlToggle());
    assertEquals(false, fileWithUninterpreted("false").graphqlToggle());
    assertNull(noOption().graphqlToggle());
  }

  @Test
  void noOptionAndNoFlagIsOff() {
    assertFalse(BridgeContext.empty().graphqlEnabled(noOption()));
    assertFalse(BridgeContext.parse("avro=on,package_suffix=.rec").graphqlEnabled(noOption()));
  }

  @Test
  void flagTurnsItOnWhenTheFileIsSilent() {
    assertTrue(BridgeContext.parse("graphql=on").graphqlEnabled(noOption()));
    assertTrue(BridgeContext.parse("graphql=true").graphqlEnabled(noOption()));
    assertTrue(BridgeContext.parse("graphql").graphqlEnabled(noOption()));
    assertFalse(BridgeContext.parse("graphql=off").graphqlEnabled(noOption()));
  }

  @Test
  void fileOptionFalseWinsOverTheFlag() {
    assertFalse(BridgeContext.parse("graphql=on").graphqlEnabled(fileWithVarint(0)));
  }

  @Test
  void fileOptionTrueWinsWithoutTheFlag() {
    assertTrue(BridgeContext.empty().graphqlEnabled(fileWithVarint(1)));
    assertTrue(BridgeContext.parse("graphql=off").graphqlEnabled(fileWithVarint(1)));
  }

  @Test
  void avroDefaultIsStillOn() {
    ProtoFile file = noOption();
    assertTrue(BridgeContext.empty().avroEnabled(file));
    assertFalse(BridgeContext.parse("avro=off").avroEnabled(file));
  }
}
