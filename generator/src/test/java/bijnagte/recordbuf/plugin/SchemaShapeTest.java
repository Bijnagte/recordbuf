package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.Formatter;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.Edition;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FeatureSet;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** Schemas Java or recordbuf cannot represent fail generation with an error that says why. */
class SchemaShapeTest {

  @Test
  void proto3AndTheTestedEditionsAreAccepted() {
    // protoc leaves the syntax of a proto2 file empty.
    assertFails(FileDescriptorProto.newBuilder(), "editions 2023, 2024 and 2026", "uses proto2");
    for (Edition edition :
        List.of(Edition.EDITION_2023, Edition.EDITION_2024, Edition.EDITION_2026)) {
      generate(edition(edition).addMessageType(message("M")));
    }
    assertFails(edition(Edition.EDITION_UNSTABLE), "uses edition UNSTABLE");
  }

  @Test
  void anEditionThatProtobufJavaDoesNotKnowIsNamedByItsNumber() throws Exception {
    FileDescriptorProto known = named(edition(Edition.EDITION_2026)).build();
    // Edition 2099, as a newer protoc would send it.
    FileDescriptorProto future =
        FileDescriptorProto.parseFrom(
            known.toBuilder()
                .clearEdition()
                .setUnknownFields(
                    UnknownFieldSet.newBuilder()
                        .addField(
                            FileDescriptorProto.EDITION_FIELD_NUMBER,
                            UnknownFieldSet.Field.newBuilder().addVarint(10_999).build())
                        .build())
                .build()
                .toByteString());

    assertFails(future.toBuilder(), "uses edition number 10999");
  }

  @Test
  void theResponseDeclaresTheEditions() {
    CodeGeneratorResponse response =
        new CodeGenerator(Formatter.IDENTITY)
            .generate(
                CodeGeneratorRequest.newBuilder()
                    .addFileToGenerate("p.proto")
                    .addProtoFile(named(edition(Edition.EDITION_2024)))
                    .build());

    assertTrue(
        (response.getSupportedFeatures()
                & CodeGeneratorResponse.Feature.FEATURE_SUPPORTS_EDITIONS_VALUE)
            != 0);
    assertEquals(Edition.EDITION_PROTO2_VALUE, response.getMinimumEdition());
    assertEquals(Edition.EDITION_2026_VALUE, response.getMaximumEdition());
  }

  @Test
  void aSettingThatIsNotSupportedYetFailsWithTheFieldsName() {
    assertFieldFails(
        field -> features(field).setFieldPresence(FeatureSet.FieldPresence.LEGACY_REQUIRED),
        "is required");
    assertFieldFails(field -> field.setDefaultValue("3"), "declares a default value");
    assertFieldFails(
        field -> {
          field.setType(FieldDescriptorProto.Type.TYPE_MESSAGE).setTypeName(".p.M");
          features(field).setMessageEncoding(FeatureSet.MessageEncoding.DELIMITED);
        },
        "uses the group encoding");
    assertFieldFails(
        field -> field.setType(FieldDescriptorProto.Type.TYPE_ENUM).setTypeName(".p.Closed"),
        "has a closed enum");
  }

  private static FeatureSet.Builder features(FieldDescriptorProto.Builder field) {
    return field.getOptionsBuilder().getFeaturesBuilder();
  }

  private static void assertFieldFails(
      Consumer<FieldDescriptorProto.Builder> setting, String error) {
    FieldDescriptorProto.Builder field =
        FieldDescriptorProto.newBuilder()
            .setName("f")
            .setNumber(1)
            .setType(FieldDescriptorProto.Type.TYPE_INT32)
            .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL);
    setting.accept(field);
    EnumDescriptorProto.Builder closed = big(1).setName("Closed");
    closed.getOptionsBuilder().getFeaturesBuilder().setEnumType(FeatureSet.EnumType.CLOSED);
    assertFails(
        edition(Edition.EDITION_2023)
            .addMessageType(message("M").addField(field))
            .addEnumType(closed),
        "field p.M.f " + error,
        "does not support yet");
  }

  private static FileDescriptorProto.Builder edition(Edition edition) {
    return FileDescriptorProto.newBuilder().setSyntax("editions").setEdition(edition);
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
