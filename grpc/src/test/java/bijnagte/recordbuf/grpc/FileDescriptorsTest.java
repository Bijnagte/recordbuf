package bijnagte.recordbuf.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import com.google.protobuf.Descriptors.FileDescriptor;
import io.grpc.MethodDescriptor;
import io.grpc.MethodDescriptor.MethodType;
import io.grpc.ServiceDescriptor;
import io.grpc.protobuf.ProtoMethodDescriptorSupplier;
import io.grpc.protobuf.ProtoServiceDescriptorSupplier;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** U2 of the gRPC stubs plan: embedded descriptors build once and back reflection. */
class FileDescriptorsTest {

  private static FileDescriptorProto messages(String name) {
    return FileDescriptorProto.newBuilder()
        .setName(name)
        .setPackage("reg.v1")
        .setSyntax("proto3")
        .addDependency("google/protobuf/timestamp.proto")
        .addMessageType(
            DescriptorProto.newBuilder()
                .setName("Item")
                .addField(
                    FieldDescriptorProto.newBuilder()
                        .setName("at")
                        .setNumber(1)
                        .setType(FieldDescriptorProto.Type.TYPE_MESSAGE)
                        .setTypeName(".google.protobuf.Timestamp")))
        .build();
  }

  private static FileDescriptorProto service(String name, String messagesFile) {
    return FileDescriptorProto.newBuilder()
        .setName(name)
        .setPackage("reg.v1")
        .setSyntax("proto3")
        .addDependency(messagesFile)
        .addService(
            ServiceDescriptorProto.newBuilder()
                .setName("Store")
                .addMethod(
                    MethodDescriptorProto.newBuilder()
                        .setName("Get")
                        .setInputType(".reg.v1.Item")
                        .setOutputType(".reg.v1.Item")))
        .build();
  }

  /** Serializes the files as a set and splits it into small chunks, as the generator does. */
  private static String[] chunks(FileDescriptorProto... files) {
    FileDescriptorSet set = FileDescriptorSet.newBuilder().addAllFile(List.of(files)).build();
    String data = new String(set.toByteArray(), StandardCharsets.ISO_8859_1);
    List<String> parts = new ArrayList<>();
    for (int i = 0; i < data.length(); i += 16) {
      parts.add(data.substring(i, Math.min(data.length(), i + 16)));
    }
    return parts.toArray(String[]::new);
  }

  @Test
  void aServiceFileBuildsWithItsImports() {
    FileDescriptor file =
        FileDescriptors.source(
                "reg/a/service.proto",
                chunks(
                    messages("reg/a/messages.proto"),
                    service("reg/a/service.proto", "reg/a/messages.proto")))
            .get();
    assertEquals("Store", file.findServiceByName("Store").getName());
    assertEquals(
        "google.protobuf.Timestamp",
        file.getDependencies()
            .get(0)
            .findMessageTypeByName("Item")
            .getFields()
            .get(0)
            .getMessageType()
            .getFullName());
  }

  /**
   * protobuf-java 4 ships java_features.proto; version 3 does not, and there nothing imports it.
   */
  @Test
  void aFileThatImportsJavaFeaturesBuildsOnProtobufJava4() {
    assumeTrue(hasJavaFeatures());
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName("reg/f/features.proto")
            .setSyntax("proto3")
            .addDependency("google/protobuf/java_features.proto")
            .build();

    FileDescriptor built = FileDescriptors.source("reg/f/features.proto", chunks(file)).get();

    assertEquals("google/protobuf/java_features.proto", built.getDependencies().get(0).getName());
  }

  private static boolean hasJavaFeatures() {
    try {
      Class.forName("com.google.protobuf.JavaFeaturesProto");
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }

  @Test
  void aSharedImportIsBuiltOnce() {
    FileDescriptorProto shared = messages("reg/b/messages.proto");
    FileDescriptor one =
        FileDescriptors.source(
                "reg/b/one.proto",
                chunks(shared, service("reg/b/one.proto", "reg/b/messages.proto")))
            .get();
    FileDescriptor two =
        FileDescriptors.source(
                "reg/b/two.proto",
                chunks(shared, service("reg/b/two.proto", "reg/b/messages.proto")))
            .get();
    assertSame(one.getDependencies().get(0), two.getDependencies().get(0));
  }

  @Test
  void aMissingImportNamesIt() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () ->
                FileDescriptors.source(
                        "reg/c/service.proto",
                        chunks(service("reg/c/service.proto", "reg/c/messages.proto")))
                    .get());
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("reg/c/messages.proto"), message);
  }

  @Test
  void schemaDescriptorsResolveTheServiceAndMethod() {
    FileDescriptors.Source source =
        FileDescriptors.source(
            "reg/d/service.proto",
            chunks(
                messages("reg/d/messages.proto"),
                service("reg/d/service.proto", "reg/d/messages.proto")));
    MethodDescriptor<byte[], byte[]> method =
        RecordbufGrpc.method(MethodType.UNARY, "reg.v1.Store", "Get", new Raw(), new Raw(), source);
    ServiceDescriptor service = RecordbufGrpc.service("reg.v1.Store", source, method);

    assertEquals("reg.v1.Store/Get", method.getFullMethodName());
    ProtoMethodDescriptorSupplier methodSchema =
        (ProtoMethodDescriptorSupplier) method.getSchemaDescriptor();
    assertEquals("reg.v1.Store.Get", methodSchema.getMethodDescriptor().getFullName());
    ProtoServiceDescriptorSupplier serviceSchema =
        (ProtoServiceDescriptorSupplier) service.getSchemaDescriptor();
    assertEquals("reg.v1.Store", serviceSchema.getServiceDescriptor().getFullName());
    assertEquals("reg/d/service.proto", serviceSchema.getFileDescriptor().getName());
  }

  /** A pass-through marshaller; the schema test does not move messages. */
  private static final class Raw implements MethodDescriptor.Marshaller<byte[]> {
    @Override
    public InputStream stream(byte[] value) {
      return new ByteArrayInputStream(value);
    }

    @Override
    public byte[] parse(InputStream stream) {
      try {
        return stream.readAllBytes();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }
}
