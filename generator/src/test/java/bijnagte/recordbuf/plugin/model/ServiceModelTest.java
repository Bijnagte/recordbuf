package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.DescriptorProtos.SourceCodeInfo;
import java.util.List;
import org.junit.jupiter.api.Test;

/** U3 of the gRPC stubs plan: {@code ModelLoader} reads a file's services into {@link Service}. */
class ServiceModelTest {

  private static final FileDescriptorProto MESSAGES =
      FileDescriptorProto.newBuilder()
          .setSyntax("proto3")
          .setName("shop/messages.proto")
          .setPackage("shop.v1")
          .setOptions(FileOptions.newBuilder().setJavaPackage("com.shop.model"))
          .addMessageType(DescriptorProto.newBuilder().setName("Item"))
          .addMessageType(
              DescriptorProto.newBuilder()
                  .setName("Outer")
                  .addNestedType(DescriptorProto.newBuilder().setName("Inner")))
          .build();

  private static MethodDescriptorProto rpc(
      String name, String in, String out, boolean clientStreaming, boolean serverStreaming) {
    return MethodDescriptorProto.newBuilder()
        .setName(name)
        .setInputType(in)
        .setOutputType(out)
        .setClientStreaming(clientStreaming)
        .setServerStreaming(serverStreaming)
        .build();
  }

  private static final FileDescriptorProto SERVICE =
      FileDescriptorProto.newBuilder()
          .setSyntax("proto3")
          .setName("shop/service.proto")
          .setPackage("shop.v1")
          .addDependency("shop/messages.proto")
          .setOptions(FileOptions.newBuilder().setJavaPackage("com.shop.api"))
          .addService(
              ServiceDescriptorProto.newBuilder()
                  .setName("Shop")
                  .addMethod(rpc("Get", ".shop.v1.Item", ".shop.v1.Item", false, false))
                  .addMethod(rpc("Watch", ".shop.v1.Item", ".shop.v1.Outer.Inner", false, true))
                  .addMethod(rpc("Upload", ".shop.v1.Item", ".google.protobuf.Empty", true, false))
                  .addMethod(rpc("Chat", ".google.protobuf.Timestamp", ".shop.v1.Item", true, true))
                  .addMethod(
                      rpc("Dynamic", ".google.protobuf.Struct", ".shop.v1.Item", false, false)))
          .setSourceCodeInfo(
              SourceCodeInfo.newBuilder()
                  .addLocation(
                      SourceCodeInfo.Location.newBuilder()
                          .addAllPath(List.of(6, 0))
                          .setLeadingComments(" The shop.\n"))
                  .addLocation(
                      SourceCodeInfo.Location.newBuilder()
                          .addAllPath(List.of(6, 0, 2, 1))
                          .setLeadingComments(" Streams changes.\n")))
          .build();

  private static ProtoFile load(String suffix, FileDescriptorProto file) {
    FileTable table = new FileTable(suffix);
    table.addAll(List.of(MESSAGES, file));
    return new ModelLoader(table, table.javaPackage(file)).load(file);
  }

  @Test
  void eachRpcKindIsClassified() {
    Service shop = load("", SERVICE).services().get(0);
    assertEquals("Shop", shop.name());
    assertEquals("shop.v1.Shop", shop.fullName());
    assertEquals(
        List.of(
            Service.Kind.UNARY,
            Service.Kind.SERVER_STREAMING,
            Service.Kind.CLIENT_STREAMING,
            Service.Kind.BIDI_STREAMING,
            Service.Kind.UNARY),
        shop.rpcs().stream().map(Service.Rpc::kind).toList());
  }

  @Test
  void messageTypesResolveToRecordsInTheirOwnFile() {
    Service shop = load("", SERVICE).services().get(0);
    TypeRef item = shop.rpcs().get(0).request().javaType();
    assertEquals(new TypeRef.Named("com.shop.model", List.of(), "Item", List.of()), item);
    TypeRef inner = shop.rpcs().get(1).response().javaType();
    assertEquals(new TypeRef.Named("com.shop.model", List.of("Outer"), "Inner", List.of()), inner);
    assertNull(shop.rpcs().get(0).request().wkt());
  }

  @Test
  void packageSuffixAppliesToTypesButNotToTheServiceName() {
    Service shop = load("rec", SERVICE).services().get(0);
    assertEquals("shop.v1.Shop", shop.fullName());
    assertEquals(
        new TypeRef.Named("com.shop.model.rec", List.of(), "Item", List.of()),
        shop.rpcs().get(0).request().javaType());
  }

  @Test
  void wellKnownTypesResolveToTheirNativeType() {
    Service shop = load("", SERVICE).services().get(0);
    Service.MessageType empty = shop.rpcs().get(2).response();
    assertEquals(WellKnownTypes.resolve("google.protobuf.Empty"), empty.wkt());
    assertEquals(TypeRefs.EMPTY, empty.javaType());
    Service.MessageType ts = shop.rpcs().get(3).request();
    assertEquals("google.protobuf.Timestamp", ts.protoFqn());
    assertFalse(ts.unsupported());
  }

  @Test
  void dynamicWellKnownTypesHaveNoJavaType() {
    Service.MessageType struct = load("", SERVICE).services().get(0).rpcs().get(4).request();
    assertTrue(struct.unsupported());
    assertEquals("google.protobuf.Struct", struct.protoFqn());
  }

  @Test
  void commentsAttachToTheServiceAndRpc() {
    Service shop = load("", SERVICE).services().get(0);
    assertEquals(" The shop.\n", shop.comment());
    assertEquals(" Streams changes.\n", shop.rpcs().get(1).comment());
    assertNull(shop.rpcs().get(0).comment());
  }

  @Test
  void aFileWithoutServicesHasNone() {
    assertTrue(load("", MESSAGES).services().isEmpty());
  }
}
