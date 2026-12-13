package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import org.junit.jupiter.api.Test;
import recordbuf.FieldConstraints;
import recordbuf.RecordbufOptions;

/**
 * {@link InteropSourceMapping}: the generated {@code Interop.from} of a message whose not_null
 * message field may be absent on the protobuf-java reference. {@code from} reports the absence up
 * front, with the violation the record's constructor would report, and then reads the field
 * unguarded, so it needs no NullAway suppression. A nullable message field keeps its presence
 * guard.
 */
class InteropSourceMappingTest {

  private static final String FILE = "holder.proto";

  private static FieldDescriptorProto.Builder field(
      String name, int number, FieldDescriptorProto.Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
        .setType(type);
  }

  private static FieldDescriptorProto.Builder partField(String name, int number) {
    return field(name, number, FieldDescriptorProto.Type.TYPE_MESSAGE).setTypeName(".holder.Part");
  }

  private static FieldOptions notNull() {
    return FieldOptions.newBuilder()
        .setExtension(
            RecordbufOptions.constraints, FieldConstraints.newBuilder().setNotNull(true).build())
        .build();
  }

  private static DescriptorProto.Builder interopMessage(String name) {
    return DescriptorProto.newBuilder()
        .setName(name)
        .setOptions(
            MessageOptions.newBuilder().setExtension(RecordbufOptions.protobufJava, "holder.ref"));
  }

  private static String generatedSource(String message) {
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName(FILE)
            .setPackage("holder")
            .setSyntax("proto3")
            .addMessageType(
                interopMessage("Part")
                    .addField(field("label", 1, FieldDescriptorProto.Type.TYPE_STRING)))
            .addMessageType(
                interopMessage("Required")
                    .addField(partField("part", 1).setOptions(notNull()))
                    .addField(field("note", 2, FieldDescriptorProto.Type.TYPE_STRING)))
            .addMessageType(interopMessage("Optional").addField(partField("part", 1)))
            .build();
    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder()
            .setParameter("avro=off")
            .addProtoFile(file)
            .addFileToGenerate(FILE)
            .build();
    CodeGeneratorResponse response = new CodeGenerator().generate(request);
    assertFalse(response.hasError(), response.getError());
    return response.getFileList().stream()
        .filter(f -> f.getName().equals("holder/" + message + ".java"))
        .findFirst()
        .orElseThrow()
        .getContent();
  }

  @Test
  void fromReportsAnAbsentNotNullMessageFieldUpFront() {
    String source = generatedSource("Required").replaceAll("\\s+", " ");

    assertTrue(source.contains("public static Required from(holder.ref.Required x)"), source);
    assertFalse(source.contains("@SuppressWarnings(\"NullAway\") public static Required from("));
    assertTrue(
        source.contains(
            "if (!x.hasPart()) { violations$ = ViolationCollector.notNull(violations$,"
                + " Required.class, \"part\"); } ViolationCollector.throwIfAny(violations$);"),
        source);
    assertTrue(source.contains("var _part = Part.Interop.from(x.getPart());"), source);
  }

  @Test
  void fromStaysUnannotatedForANullableMessageField() {
    String source = generatedSource("Optional").replaceAll("\\s+", " ");

    assertTrue(source.contains("public static Optional from(holder.ref.Optional x)"), source);
    assertFalse(source.contains("@SuppressWarnings(\"NullAway\") public static Optional from("));
    assertTrue(
        source.contains("var _part = x.hasPart() ? Part.Interop.from(x.getPart()) : null;"),
        source);
  }
}
