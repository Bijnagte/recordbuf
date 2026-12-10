package io.github.bijnagte.petstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The Quarkus sample generates from its own copy of the pet store proto, which adds recordbuf
 * annotation options for SmallRye GraphQL. The black-box scenarios send the same wire and JSON
 * bytes to every sample, so the copy must have the shared proto's shapes: this test compares the
 * two descriptors with every option stripped (the shape is the messages, fields, enums, services
 * and methods, with their names, numbers, types, labels and oneofs), and fails on any difference.
 *
 * <p>The descriptor sets are written by protoc through the build ({@code generateProto} for the
 * sample's copy, {@code generateSharedProtoProto} for {@code samples/proto}); {@code build.gradle}
 * passes their paths as system properties.
 */
class PetStoreProtoShapeTest {

  private static final String PROTO = "petstore/v1/petstore.proto";

  @Test
  void quarkusProtoHasTheShapesOfTheSharedProto() throws IOException {
    FileDescriptorProto shared = shapeOf(read("petstore.shape.shared"));
    FileDescriptorProto quarkus = shapeOf(read("petstore.shape.quarkus"));

    assertFalse(shared.getMessageTypeList().isEmpty(), "the shared descriptor has no messages");
    assertEquals(2, shared.getServiceCount(), "the shared descriptor does not have both services");
    String sharedText = shared.toString();
    String quarkusText = quarkus.toString();
    assertTrue(
        sharedText.equals(quarkusText),
        "samples/proto and the Quarkus copy differ in shape. Keep them identical:\n"
            + firstDifference(sharedText, quarkusText));
  }

  @Test
  void aFieldNumberChangeIsADifference() throws IOException {
    FileDescriptorProto original = read("petstore.shape.shared");
    DescriptorProto pet = message(original, "Pet");
    FileDescriptorProto.Builder changed = original.toBuilder();
    DescriptorProto.Builder renumbered = pet.toBuilder();
    renumbered.getFieldBuilder(1).setNumber(42);
    changed.setMessageType(original.getMessageTypeList().indexOf(pet), renumbered);

    assertNotEquals(shapeOf(original), shapeOf(changed.build()));
  }

  @Test
  void anAddedFieldIsADifference() throws IOException {
    FileDescriptorProto original = read("petstore.shape.shared");
    DescriptorProto pet = message(original, "Pet");
    FileDescriptorProto.Builder changed = original.toBuilder();
    DescriptorProto.Builder extended = pet.toBuilder();
    extended.addField(
        FieldDescriptorProto.newBuilder()
            .setName("extra")
            .setNumber(99)
            .setType(FieldDescriptorProto.Type.TYPE_STRING)
            .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL));
    changed.setMessageType(original.getMessageTypeList().indexOf(pet), extended);

    assertNotEquals(shapeOf(original), shapeOf(changed.build()));
  }

  @Test
  void anOptionChangeIsNotADifference() throws IOException {
    FileDescriptorProto original = read("petstore.shape.shared");
    DescriptorProto pet = message(original, "Pet");
    FileDescriptorProto.Builder changed = original.toBuilder();
    DescriptorProto.Builder annotated = pet.toBuilder();
    annotated.getFieldBuilder(1).getOptionsBuilder().setDeprecated(true);
    annotated.getOptionsBuilder().setDeprecated(true);
    changed.setMessageType(original.getMessageTypeList().indexOf(pet), annotated);

    assertEquals(shapeOf(original), shapeOf(changed.build()));
  }

  private static FileDescriptorProto read(String property) throws IOException {
    String path = System.getProperty(property);
    assertTrue(path != null, "system property " + property + " is not set (see build.gradle)");
    FileDescriptorSet set = FileDescriptorSet.parseFrom(Files.readAllBytes(Path.of(path)));
    for (FileDescriptorProto file : set.getFileList()) {
      if (PROTO.equals(file.getName())) {
        return file;
      }
    }
    throw new AssertionError(path + " does not contain " + PROTO);
  }

  private static DescriptorProto message(FileDescriptorProto file, String name) {
    return file.getMessageTypeList().stream()
        .filter(m -> m.getName().equals(name))
        .findFirst()
        .orElseThrow();
  }

  /** The file with every options message, and the source info, removed at every level. */
  private static FileDescriptorProto shapeOf(FileDescriptorProto file) {
    FileDescriptorProto.Builder shape = file.toBuilder().clearOptions().clearSourceCodeInfo();
    shape.clearMessageType();
    file.getMessageTypeList().forEach(m -> shape.addMessageType(shapeOf(m)));
    shape.clearEnumType();
    file.getEnumTypeList().forEach(e -> shape.addEnumType(shapeOf(e)));
    shape.clearService();
    file.getServiceList().forEach(s -> shape.addService(shapeOf(s)));
    return shape.build();
  }

  private static DescriptorProto shapeOf(DescriptorProto message) {
    DescriptorProto.Builder shape = message.toBuilder().clearOptions();
    shape.clearField();
    message.getFieldList().forEach(f -> shape.addField(f.toBuilder().clearOptions()));
    shape.clearOneofDecl();
    message.getOneofDeclList().forEach(o -> shape.addOneofDecl(o.toBuilder().clearOptions()));
    shape.clearNestedType();
    message.getNestedTypeList().forEach(n -> shape.addNestedType(shapeOf(n)));
    shape.clearEnumType();
    message.getEnumTypeList().forEach(e -> shape.addEnumType(shapeOf(e)));
    return shape.build();
  }

  private static EnumDescriptorProto shapeOf(EnumDescriptorProto enumType) {
    EnumDescriptorProto.Builder shape = enumType.toBuilder().clearOptions();
    shape.clearValue();
    enumType.getValueList().forEach(v -> shape.addValue(v.toBuilder().clearOptions()));
    return shape.build();
  }

  private static ServiceDescriptorProto shapeOf(ServiceDescriptorProto service) {
    ServiceDescriptorProto.Builder shape = service.toBuilder().clearOptions();
    shape.clearMethod();
    service.getMethodList().forEach(m -> shape.addMethod(m.toBuilder().clearOptions()));
    return shape.build();
  }

  /** The first line where the two text-format descriptors differ, with the lines around it. */
  private static String firstDifference(String shared, String quarkus) {
    List<String> a = List.of(shared.split("\n"));
    List<String> b = List.of(quarkus.split("\n"));
    int line = 0;
    while (line < a.size() && line < b.size() && a.get(line).equals(b.get(line))) {
      line++;
    }
    List<String> out = new ArrayList<>();
    int from = Math.max(0, line - 6);
    out.add("shared proto, from line " + (from + 1) + ":");
    out.addAll(a.subList(from, Math.min(a.size(), line + 4)));
    out.add("Quarkus proto, from line " + (from + 1) + ":");
    out.addAll(b.subList(from, Math.min(b.size(), line + 4)));
    return String.join("\n", out);
  }
}
