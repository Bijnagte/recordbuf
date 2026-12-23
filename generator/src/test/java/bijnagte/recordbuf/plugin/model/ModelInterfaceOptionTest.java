package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import java.util.List;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

/**
 * U2: the {@code (recordbuf.java_interface)} / {@code (recordbuf.java_enum_interface)} custom
 * options are parsed out of a {@link FileDescriptorProto} and surfaced as the ordered,
 * de-duplicated {@link Message#interfaces()}/ {@link Enum#interfaces()} lists.
 */
class ModelInterfaceOptionTest {

  private static final String JAVA_PACKAGE = "bijnagte.recordbuf.fixture.iface";

  private static ProtoFile loadMessageFile(DescriptorProto message) {
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("iface_test.proto")
            .setPackage("iface_test")
            .addMessageType(message)
            .build();
    return new ModelLoader(new FileTable(), JAVA_PACKAGE).load(fd);
  }

  private static ProtoFile loadEnumFile(EnumDescriptorProto enumerate) {
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("iface_test.proto")
            .setPackage("iface_test")
            .addEnumType(enumerate)
            .build();
    return new ModelLoader(new FileTable(), JAVA_PACKAGE).load(fd);
  }

  private static DescriptorProto message(String name, MessageOptions.Builder opts) {
    return DescriptorProto.newBuilder().setName(name).setOptions(opts.build()).build();
  }

  private static EnumDescriptorProto enumerate(String name, EnumOptions.Builder opts) {
    return EnumDescriptorProto.newBuilder().setName(name).setOptions(opts.build()).build();
  }

  // --- behavior ----

  @Test
  void messageParsesInterfaceOption() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaInterface, "com.example.Marker");

    Message m = loadMessageFile(message("Sample", opts)).messages().get(0);
    assertEquals(List.of(TypeRef.of("com.example.Marker")), m.interfaces());
  }

  @Test
  void messagePreservesDeclarationOrder() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaInterface, "com.example.A");
    opts.addExtension(RecordbufOptions.javaInterface, "com.example.B");

    Message m = loadMessageFile(message("Sample", opts)).messages().get(0);
    assertEquals(List.of(TypeRef.of("com.example.A"), TypeRef.of("com.example.B")), m.interfaces());
  }

  @Test
  void messageDeduplicatesInterfaceByName() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaInterface, "com.example.Dup");
    opts.addExtension(RecordbufOptions.javaInterface, "com.example.Dup");

    Message m = loadMessageFile(message("Sample", opts)).messages().get(0);
    assertEquals(List.of(TypeRef.of("com.example.Dup")), m.interfaces());
  }

  @Test
  void messageWithNoOptionHasEmptyInterfaceList() {
    Message m = loadMessageFile(message("Plain", MessageOptions.newBuilder())).messages().get(0);
    assertTrueListEmpty(m);
  }

  @Test
  void enumParsesInterfaceOption() {
    EnumOptions.Builder opts = EnumOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaEnumInterface, "com.example.Named");

    Enum e = loadEnumFile(enumerate("Color", opts)).enums().get(0);
    assertEquals(List.of(TypeRef.of("com.example.Named")), e.interfaces());
  }

  @Test
  void enumDeduplicatesInterfaceByName() {
    EnumOptions.Builder opts = EnumOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaEnumInterface, "com.example.Dup");
    opts.addExtension(RecordbufOptions.javaEnumInterface, "com.example.Dup");

    Enum e = loadEnumFile(enumerate("Color", opts)).enums().get(0);
    assertEquals(List.of(TypeRef.of("com.example.Dup")), e.interfaces());
  }

  private static void assertTrueListEmpty(Message m) {
    assertTrue(m.interfaces().isEmpty(), "expected empty interface list, got " + m.interfaces());
  }
}
