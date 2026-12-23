package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.model.Protos;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumOptions;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

/**
 * U3: the generator emits an {@code implements} clause on the generated record / enum when the
 * matching custom option is declared, and emits the header unchanged (no {@code implements}) when
 * it is not — the marker path that keeps every existing type byte-for-byte identical.
 */
@SuppressWarnings({"BadImport", "StringSplitter"})
class ImplementsClauseEmissionTest {

  private static String generatedSource(FileDescriptorProto fd, String fileToGenerate) {
    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder()
            .addAllProtoFile(Protos.complete(List.of(fd)))
            .addFileToGenerate(fileToGenerate)
            .build();
    CodeGeneratorResponse resp = new CodeGenerator().generate(request);
    StringBuilder all = new StringBuilder();
    for (CodeGeneratorResponse.File f : resp.getFileList()) {
      all.append(f.getContent()).append('\n');
    }
    return all.toString();
  }

  private static DescriptorProto message(String name, MessageOptions.Builder opts) {
    FieldDescriptorProto id =
        FieldDescriptorProto.newBuilder()
            .setName("id")
            .setNumber(1)
            .setLabel(Label.LABEL_OPTIONAL)
            .setType(Type.TYPE_INT32)
            .build();
    return DescriptorProto.newBuilder().setName(name).addField(id).setOptions(opts.build()).build();
  }

  private static FileDescriptorProto messageFile(String file, String javaPkg, DescriptorProto msg) {
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName(file)
        .setPackage(javaPkg)
        .addMessageType(msg)
        .build();
  }

  private static FileDescriptorProto enumFile(String file, String javaPkg, EnumDescriptorProto e) {
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName(file)
        .setPackage(javaPkg)
        .addEnumType(e)
        .build();
  }

  @Test
  void recordEmitsImplementsWhenInterfacesDeclared() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaInterface, "java.lang.Comparable");
    opts.addExtension(RecordbufOptions.javaInterface, "com.example.Marker");

    FileDescriptorProto fd =
        messageFile("impl.proto", "bijnagte.recordbuf.fixture.iface", message("Sample", opts));
    String src = generatedSource(fd, "impl.proto");

    // U3 updated for feat-fqn-to-imports: cross-package interfaces resolve to their short
    // name with one import each, instead of being spelled out fully-qualified inline. A
    // java.lang type (Comparable) is used short with no import; a cross-package type
    // (com.example.Marker) is short + imported.
    assertTrue(src.contains("implements Comparable, Marker"), src);
    assertTrue(src.contains("import com.example.Marker;"), src);
    assertFalse(
        src.contains("java.lang.Comparable"), "java.lang types are used short, no import: " + src);
  }

  @Test
  void recordWithoutOptionStillImplementsProtobufMessage() {
    FileDescriptorProto fd =
        messageFile(
            "plain.proto",
            "bijnagte.recordbuf.fixture.iface",
            message("Plain", MessageOptions.newBuilder()));
    String src = generatedSource(fd, "plain.proto");

    // Layer A is always-on: every record implements the runtime ProtobufMessage
    // marker even with no option interfaces declared. Option-derived interfaces
    // remain absent, so the clause holds only the marker.
    assertTrue(
        src.contains("implements ProtobufMessage"),
        "Layer A marker is always on for records: " + src);
    assertFalse(
        src.contains("import bijnagte.recordbuf.fixture.iface"),
        "no option interfaces declared, so none imported: " + src);
  }

  @Test
  void enumEmitsImplementsWhenInterfacesDeclared() {
    EnumOptions.Builder opts = EnumOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaEnumInterface, "com.example.Named");

    FileDescriptorProto fd =
        enumFile(
            "color.proto",
            "bijnagte.recordbuf.fixture.iface",
            EnumDescriptorProto.newBuilder().setName("Color").setOptions(opts.build()).build());
    String src = generatedSource(fd, "color.proto");

    // U3 updated for feat-fqn-to-imports: the cross-package interface resolves to its short
    // name with one import, not a fully-qualified inline reference.
    assertTrue(src.contains("public enum Color implements ProtobufEnum, Named"), src);
    assertTrue(src.contains("import com.example.Named;"), src);
  }

  @Test
  void enumWithoutOptionImplementsOnlyProtobufEnum() {
    FileDescriptorProto fd =
        enumFile(
            "color.proto",
            "bijnagte.recordbuf.fixture.iface",
            EnumDescriptorProto.newBuilder().setName("Plain").build());
    String src = generatedSource(fd, "color.proto");

    assertTrue(src.contains("public enum Plain implements ProtobufEnum {"), src);
  }
}
