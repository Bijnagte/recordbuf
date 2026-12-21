package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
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
    return DescriptorProto.newBuilder().setName(name);
  }

  private static FileDescriptorProto holderFile() {
    return FileDescriptorProto.newBuilder()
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
  }

  private static FileDescriptorProto wktStub(String name, String pkg, String... messages) {
    FileDescriptorProto.Builder builder =
        FileDescriptorProto.newBuilder().setName(name).setPackage(pkg).setSyntax("proto3");
    for (String message : messages) {
      builder.addMessageType(DescriptorProto.newBuilder().setName(message));
    }
    return builder.build();
  }

  private static FileDescriptorProto holderWithWkt() {
    return holderFile().toBuilder()
        .addDependency("google/protobuf/timestamp.proto")
        .addDependency("google/protobuf/wrappers.proto")
        .addMessageType(
            interopMessage("WktRequired")
                .addField(
                    field("at", 1, FieldDescriptorProto.Type.TYPE_MESSAGE)
                        .setTypeName(".google.protobuf.Timestamp")
                        .setOptions(notNull())))
        .addMessageType(
            interopMessage("OneofWkt")
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("v"))
                .addField(
                    field("count", 1, FieldDescriptorProto.Type.TYPE_MESSAGE)
                        .setTypeName(".google.protobuf.Int32Value")
                        .setOneofIndex(0))
                .addField(
                    field("at", 2, FieldDescriptorProto.Type.TYPE_MESSAGE)
                        .setTypeName(".google.protobuf.Timestamp")
                        .setOneofIndex(0)))
        .build();
  }

  private static CodeGeneratorResponse generate(FileDescriptorProto file, String parameter) {
    return generate(List.of(file), parameter);
  }

  private static CodeGeneratorResponse generate(List<FileDescriptorProto> files, String parameter) {
    CodeGeneratorRequest.Builder requestBuilder =
        CodeGeneratorRequest.newBuilder().setParameter(parameter).addFileToGenerate(FILE);
    files.forEach(requestBuilder::addProtoFile);
    CodeGeneratorResponse response = new CodeGenerator().generate(requestBuilder.build());
    assertFalse(response.hasError(), response.getError());
    return response;
  }

  private static String generatedSourceWithWkt(String message, String parameter) {
    return generate(
            List.of(
                wktStub("google/protobuf/timestamp.proto", "google.protobuf", "Timestamp"),
                wktStub("google/protobuf/wrappers.proto", "google.protobuf", "Int32Value"),
                holderWithWkt()),
            parameter)
        .getFileList()
        .stream()
        .filter(f -> f.getName().endsWith("/" + message + ".java"))
        .findFirst()
        .orElseThrow()
        .getContent();
  }

  private static String generatedSource(String message, String parameter) {
    return generatedSource(holderFile(), message, parameter);
  }

  private static String generatedSource(
      FileDescriptorProto file, String message, String parameter) {
    return generate(file, parameter).getFileList().stream()
        .filter(f -> f.getName().endsWith("/" + message + ".java"))
        .findFirst()
        .orElseThrow()
        .getContent();
  }

  private static List<String> fileNames(String parameter) {
    return generate(holderFile(), parameter).getFileList().stream().map(f -> f.getName()).toList();
  }

  @Test
  void fromReportsAnAbsentNotNullMessageFieldUpFront() {
    String source = generatedSource("Required", "avro=off,proto_mode=both").replaceAll("\\s+", " ");

    assertTrue(source.contains("public static Required from(HolderOuterClass.Required x)"), source);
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
    String source = generatedSource("Optional", "avro=off,proto_mode=both").replaceAll("\\s+", " ");

    assertTrue(source.contains("public static Optional from(HolderOuterClass.Optional x)"), source);
    assertFalse(source.contains("@SuppressWarnings(\"NullAway\") public static Optional from("));
    assertTrue(
        source.contains("var _part = x.hasPart() ? Part.Interop.from(x.getPart()) : null;"),
        source);
  }

  @Test
  void nativeInteropNestsTheReferenceUnderTheDerivedOuterClass() {
    String source = generatedSource(outerClassFile(null), "Part", "avro=off,proto_mode=native");
    assertTrue(source.contains("HolderOuterClass.Part"), source);
  }

  @Test
  void nativeInteropUsesJavaOuterClassnameWhenSet() {
    String source =
        generatedSource(outerClassFile("CustomHost"), "Part", "avro=off,proto_mode=native");
    assertTrue(source.contains("CustomHost.Part"), source);
  }

  @Test
  void nativeInteropUsesTopLevelReferenceWhenJavaMultipleFiles() {
    String source =
        generatedSource(
            outerClassFile(null).toBuilder()
                .setOptions(FileOptions.newBuilder().setJavaMultipleFiles(true).build())
                .build(),
            "Part",
            "avro=off,proto_mode=native");
    assertTrue(source.contains("from(holder.Part x)"), source);
    assertFalse(source.contains("OuterClass"), source);
  }

  @Test
  void emptyPackageSuffixFailsInNativeWhenJavaMultipleFiles() {
    FileDescriptorProto file =
        outerClassFile(null).toBuilder()
            .setOptions(FileOptions.newBuilder().setJavaMultipleFiles(true).build())
            .build();
    IllegalStateException error =
        assertThrows(
            IllegalStateException.class,
            () ->
                new CodeGenerator()
                    .generate(
                        CodeGeneratorRequest.newBuilder()
                            .setParameter("avro=off,proto_mode=native,package_suffix=")
                            .addFileToGenerate(FILE)
                            .addProtoFile(file)
                            .build()));
    assertTrue(
        Objects.requireNonNull(error.getMessage()).contains("package_suffix"), error.getMessage());
  }

  @Test
  void emptyPackageSuffixGeneratesInNativeUnderTheOuterClass() {
    String source =
        generatedSource(outerClassFile(null), "Part", "avro=off,proto_mode=native,package_suffix=");
    assertTrue(source.contains("package holder;"), source);
    assertTrue(source.contains("HolderOuterClass.Part"), source);
  }

  private static FileDescriptorProto outerClassFile(@Nullable String outerClassname) {
    FileDescriptorProto.Builder file =
        FileDescriptorProto.newBuilder()
            .setName(FILE)
            .setPackage("holder")
            .setSyntax("proto3")
            .addMessageType(
                interopMessage("Part")
                    .addField(field("label", 1, FieldDescriptorProto.Type.TYPE_STRING)));
    if (outerClassname != null) {
      file.setOptions(FileOptions.newBuilder().setJavaOuterClassname(outerClassname).build());
    }
    return file.build();
  }

  @Test
  void bareFormatFieldFailsInNativeAndBothButNotDirect() {
    FileDescriptorProto file = formatFieldFile(false);
    IllegalStateException error =
        assertThrows(
            IllegalStateException.class,
            () ->
                new CodeGenerator()
                    .generate(
                        CodeGeneratorRequest.newBuilder()
                            .setParameter("avro=off,proto_mode=native")
                            .addFileToGenerate(FILE)
                            .addProtoFile(file)
                            .build()));
    assertTrue(
        Objects.requireNonNull(error.getMessage()).contains("must be declared `optional`"),
        error.getMessage());
    assertThrows(
        IllegalStateException.class,
        () ->
            new CodeGenerator()
                .generate(
                    CodeGeneratorRequest.newBuilder()
                        .setParameter("avro=off,proto_mode=both")
                        .addFileToGenerate(FILE)
                        .addProtoFile(file)
                        .build()));
    // Direct generates no Interop, so a bare format field is fine there.
    assertFalse(
        new CodeGenerator()
            .generate(
                CodeGeneratorRequest.newBuilder()
                    .setParameter("avro=off")
                    .addFileToGenerate(FILE)
                    .addProtoFile(file)
                    .build())
            .hasError());
  }

  @Test
  void optionalFormatFieldGeneratesInNative() {
    String source = generatedSource(formatFieldFile(true), "Part", "avro=off,proto_mode=native");
    assertTrue(source.contains("class Interop"), source);
  }

  private static FileDescriptorProto formatFieldFile(boolean optional) {
    FieldDescriptorProto.Builder field =
        field("id", 1, FieldDescriptorProto.Type.TYPE_STRING)
            .setOptions(
                FieldOptions.newBuilder()
                    .setUnknownFields(
                        UnknownFieldSet.newBuilder()
                            .addField(
                                50010,
                                UnknownFieldSet.Field.newBuilder()
                                    .addLengthDelimited(ByteString.copyFromUtf8("java.util.UUID"))
                                    .build())
                            .build())
                    .build());
    DescriptorProto.Builder message = DescriptorProto.newBuilder().setName("Part").addField(field);
    if (optional) {
      message.addOneofDecl(OneofDescriptorProto.newBuilder().setName("_id"));
      message.setField(0, message.getField(0).toBuilder().setOneofIndex(0).build());
    }
    return FileDescriptorProto.newBuilder()
        .setName(FILE)
        .setPackage("holder")
        .setSyntax("proto3")
        .addMessageType(message)
        .build();
  }

  void directEmitsCodecWithoutAdapterInTheNaturalPackage() {
    String source = generatedSource("Part", "avro=off");

    assertTrue(source.contains("package holder;"), source);
    assertTrue(source.contains("class PartCodec"), source);
    assertTrue(source.contains("public static Part fromBytes"), source);
    assertFalse(source.contains("class Interop"), source);
    assertTrue(fileNames("avro=off").contains("holder/Part.java"));
  }

  @Test
  void nativeEmitsAdapterWithoutCodecUnderTheDefaultRecSuffix() {
    String source = generatedSource("Part", "avro=off,proto_mode=native");

    assertTrue(source.contains("package holder.rec;"), source);
    assertTrue(source.contains("class Interop"), source);
    assertFalse(source.contains("class PartCodec"), source);
    assertFalse(source.contains("fromBytes"), source);
    assertFalse(source.contains("ProtobufMessage"), source);
    assertTrue(source.contains("public static Builder builder()"), source);
    assertTrue(fileNames("avro=off,proto_mode=native").contains("holder/rec/Part.java"));
  }

  @Test
  void requiredWktReportsAbsenceBeforeRequireNonNull() {
    String source =
        generatedSourceWithWkt("WktRequired", "avro=off,proto_mode=both").replaceAll("\\s+", " ");

    int preCheck = source.indexOf("if (!x.hasAt())");
    int conversion = source.indexOf("Objects.requireNonNull(ProtobufJavaWkt.toInstant(x.getAt()))");
    assertTrue(preCheck >= 0 && source.contains("ViolationCollector.notNull"), source);
    assertTrue(conversion > preCheck, source);
    assertFalse(source.contains("x.hasAt() ? ProtobufJavaWkt.toInstant(x.getAt()) : null"), source);
  }

  @Test
  void oneofWktMembersRequireNonNull() {
    String source = generatedSourceWithWkt("OneofWkt", "avro=off,proto_mode=both");

    assertTrue(
        source.contains("Objects.requireNonNull(ProtobufJavaWkt.toInt32(x.getCount()))"), source);
    assertTrue(
        source.contains("Objects.requireNonNull(ProtobufJavaWkt.toInstant(x.getAt()))"), source);
  }

  @Test
  void interopSuppressesDeprecationForDeprecatedReferenceAccessors() {
    String source = generatedSource("Part", "avro=off,proto_mode=both");

    assertTrue(source.contains("@SuppressWarnings(\"deprecation\")"), source);
  }

  @Test
  void bothEmitsCodecAndAdapterUnderTheDefaultRecSuffix() {
    String source = generatedSource("Part", "avro=off,proto_mode=both");

    assertTrue(source.contains("package holder.rec;"), source);
    assertTrue(source.contains("class PartCodec"), source);
    assertTrue(source.contains("class Interop"), source);
  }

  @Test
  void explicitPackageSuffixWinsInEveryMode() {
    List<String> nativeNames = fileNames("avro=off,proto_mode=native,package_suffix=.x");
    List<String> bothNames = fileNames("avro=off,proto_mode=both,package_suffix=.x");

    assertEquals(nativeNames, bothNames);
    assertTrue(nativeNames.contains("holder/x/Part.java"), nativeNames.toString());
    assertTrue(
        generatedSource(holderFile(), "Part", "avro=off,proto_mode=native,package_suffix=.x")
            .contains("package holder.x;"));
  }

  @Test
  void protobufJavaOptionFailsNamingProtoMode() {
    DescriptorProto legacy =
        DescriptorProto.newBuilder()
            .setName("Legacy")
            .setOptions(
                MessageOptions.newBuilder()
                    .setUnknownFields(
                        UnknownFieldSet.newBuilder()
                            .addField(
                                50002,
                                UnknownFieldSet.Field.newBuilder()
                                    .addLengthDelimited(ByteString.copyFromUtf8("holder.ref"))
                                    .build())
                            .build())
                    .build())
            .addField(field("label", 1, FieldDescriptorProto.Type.TYPE_STRING))
            .build();
    FileDescriptorProto file =
        FileDescriptorProto.newBuilder()
            .setName(FILE)
            .setPackage("holder")
            .setSyntax("proto3")
            .addMessageType(legacy)
            .build();

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> generate(file, "avro=off"));
    String msg = e.getMessage();
    assertNotNull(msg);
    assertTrue(msg.contains(FILE), msg);
    assertTrue(msg.contains("Legacy"), msg);
    assertTrue(msg.contains("proto_mode"), msg);
  }
}
