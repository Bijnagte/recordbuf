package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Formatter;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/** Schemas Java or recordbuf cannot represent fail generation with an error that says why. */
class SchemaShapeTest {

  @Test
  void onlyProto3IsAccepted() {
    // protoc leaves the syntax of a proto2 file empty.
    assertFails(FileDescriptorProto.newBuilder(), "supports only syntax", "uses proto2");
    assertFails(
        FileDescriptorProto.newBuilder().setSyntax("editions").setEdition(Edition.EDITION_2023),
        "supports only syntax",
        "uses edition 2023");
  }

  @Test
  void aProto2FileThatIsOnlyImportedDoesNotMatter() {
    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder()
            .addFileToGenerate("p.proto")
            .addProtoFile(FileDescriptorProto.newBuilder().setName("old.proto").setPackage("old"))
            .addProtoFile(named(proto3().addDependency("old.proto").addMessageType(message("M"))))
            .build();

    assertDoesNotThrow(() -> new CodeGenerator(Formatter.IDENTITY).generate(request));
  }

  @Test
  void theFieldsOfAMessageMustFitAJavaMethod() {
    // 255 slots: the instance, unknownFields, jsonExtras and 252 fields of one slot each.
    generate(proto3().addMessageType(wide(FieldDescriptorProto.Type.TYPE_STRING, 252)));
    assertFails(
        proto3().addMessageType(wide(FieldDescriptorProto.Type.TYPE_STRING, 253)),
        "message Wide has too many fields",
        "needs 256");

    generate(proto3().addMessageType(wide(FieldDescriptorProto.Type.TYPE_INT64, 126)));
    assertFails(
        proto3().addMessageType(wide(FieldDescriptorProto.Type.TYPE_INT64, 127)),
        "message Wide has too many fields",
        "needs 257");
  }

  /** The record has one component for a oneof, but its JSON creator a parameter per member. */
  @Test
  void oneofMembersCountTowardsTheLimit() {
    DescriptorProto.Builder message = wide(FieldDescriptorProto.Type.TYPE_STRING, 260);
    message.addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"));
    message.getFieldBuilderList().forEach(f -> f.setOneofIndex(0));

    assertFails(proto3().addMessageType(message), "message Wide has too many fields");
  }

  @Test
  void theConstantsOfAnEnumMustFitItsInitializer() {
    generate(proto3().addEnumType(big(1_770)));
    assertFails(proto3().addEnumType(big(1_771)), "enum Big has 1771 values");
  }

  @Test
  void namesThatJavaCannotUseAreRejected() {
    assertFails(proto3().addMessageType(message("String")), "message String", "java.lang.String");
    assertFails(proto3().addMessageType(message("Builder")), "message Builder clashes");
    assertFails(
        proto3().addMessageType(message("Outer").addEnumType(big(1).setName("Builder"))),
        "enum Outer.Builder clashes");
  }

  @Test
  void aNestedTypeMayBeNamedLikeOneOfJavaLang() {
    generate(proto3().addMessageType(message("Outer").addNestedType(message("String"))));
  }

  @Test
  void typesThatNeedTheSameSourceFileAreRejected() {
    assertFails(
        proto3().addMessageType(message("Foo")).addMessageType(message("FOO")),
        "message FOO",
        "message Foo",
        "same Java source file");
    assertFails(
        proto3().addMessageType(message("pet")).addEnumType(big(1).setName("Pet")),
        "enum Pet",
        "message pet");
  }

  private static FileDescriptorProto.Builder proto3() {
    return FileDescriptorProto.newBuilder().setSyntax("proto3");
  }

  private static DescriptorProto.Builder message(String name) {
    return DescriptorProto.newBuilder().setName(name);
  }

  private static DescriptorProto.Builder wide(FieldDescriptorProto.Type type, int fields) {
    DescriptorProto.Builder message = message("Wide");
    for (int i = 1; i <= fields; i++) {
      message.addField(
          FieldDescriptorProto.newBuilder()
              .setName("f" + i)
              .setNumber(i)
              .setType(type)
              .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL));
    }
    return message;
  }

  private static EnumDescriptorProto.Builder big(int constants) {
    EnumDescriptorProto.Builder big = EnumDescriptorProto.newBuilder().setName("Big");
    for (int i = 0; i < constants; i++) {
      big.addValue(EnumValueDescriptorProto.newBuilder().setName("BIG_" + i).setNumber(i));
    }
    return big;
  }

  private static FileDescriptorProto.Builder named(FileDescriptorProto.Builder file) {
    return file.setName("p.proto").setPackage("p");
  }

  private static void generate(FileDescriptorProto.Builder file) {
    new CodeGenerator(Formatter.IDENTITY)
        .generate(
            CodeGeneratorRequest.newBuilder()
                .addFileToGenerate("p.proto")
                .addProtoFile(named(file))
                .build());
  }

  private static void assertFails(FileDescriptorProto.Builder file, String... parts) {
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> generate(file));
    String error = Objects.requireNonNull(e.getMessage());
    assertTrue(error.startsWith("p.proto: "), error);
    for (String part : parts) {
      assertTrue(error.contains(part), error);
    }
  }
}
