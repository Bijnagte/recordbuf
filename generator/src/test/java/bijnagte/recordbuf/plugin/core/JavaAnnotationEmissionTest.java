package bijnagte.recordbuf.plugin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.plugin.GoogleJavaFormatter;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto;
import com.google.protobuf.DescriptorProtos.OneofOptions;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import recordbuf.AnnotationArray;
import recordbuf.AnnotationValue;
import recordbuf.EnumConstant;
import recordbuf.JavaAnnotation;
import recordbuf.RecordbufOptions;

/**
 * The rendered source of the {@code *java_annotation} options: where each annotation is placed, how
 * each value kind is written as a Java literal, that every type the annotation names is imported,
 * that it follows the annotations recordbuf emits itself, and how it renders when its simple name
 * clashes with another type of the file.
 */
@SuppressWarnings("BadImport")
class JavaAnnotationEmissionTest {

  private static final String PKG = "annotated";
  private static final String API = "com.example.api.";

  /** A pet with every placement, loaded from descriptors so the options take the real path. */
  private static String renderPet(
      MessageOptions.Builder message,
      OneofOptions.Builder oneof,
      FieldOptions.Builder field,
      FileOptions.Builder file,
      boolean jackson) {
    DescriptorProto pet =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .setOptions(message)
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("kind").setOptions(oneof))
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("name")
                    .setNumber(1)
                    .setLabel(Label.LABEL_OPTIONAL)
                    .setType(Type.TYPE_STRING)
                    .setOptions(field))
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("dog")
                    .setNumber(2)
                    .setLabel(Label.LABEL_OPTIONAL)
                    .setType(Type.TYPE_STRING)
                    .setOneofIndex(0))
            .build();
    return render(pet, file, jackson);
  }

  /**
   * A pet with member types of its own besides the oneof interface {@code Kind} and the record's
   * {@code Builder}: a nested message {@code Tag} and a nested enum {@code Shape}. Its {@code name}
   * field carries the given annotations.
   */
  private static String renderPetWithMemberTypes(JavaAnnotation... fieldAnnotations) {
    DescriptorProto pet =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("kind"))
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("name")
                    .setNumber(1)
                    .setLabel(Label.LABEL_OPTIONAL)
                    .setType(Type.TYPE_STRING)
                    .setOptions(fieldOptions(fieldAnnotations)))
            .addField(
                FieldDescriptorProto.newBuilder()
                    .setName("dog")
                    .setNumber(2)
                    .setLabel(Label.LABEL_OPTIONAL)
                    .setType(Type.TYPE_STRING)
                    .setOneofIndex(0))
            .addNestedType(
                DescriptorProto.newBuilder()
                    .setName("Tag")
                    .addField(
                        FieldDescriptorProto.newBuilder()
                            .setName("text")
                            .setNumber(1)
                            .setLabel(Label.LABEL_OPTIONAL)
                            .setType(Type.TYPE_STRING)))
            .addEnumType(
                EnumDescriptorProto.newBuilder()
                    .setName("Shape")
                    .addValue(
                        EnumValueDescriptorProto.newBuilder()
                            .setName("SHAPE_UNSPECIFIED")
                            .setNumber(0)))
            .build();
    return render(pet, fileOptions(), false);
  }

  private static String render(DescriptorProto pet, FileOptions.Builder file, boolean jackson) {
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("annotated.proto")
            .setPackage(PKG)
            .setOptions(file)
            .addMessageType(pet)
            .build();
    FileTable table = new FileTable();
    table.addAll(List.of(fd));
    ProtoFile loaded = new ModelLoader(table, PKG).load(fd);
    return render(loaded.messages().get(0), jackson);
  }

  private static String render(Message m, boolean jackson) {
    var spec = RecordSourceMapping.toSourceWithCodec(m, "annotated.proto", jackson);
    return SourceRenderer.render(
        J.javaFile(PKG, spec, Set.of()), GoogleJavaFormatter.getInstance());
  }

  private static MessageOptions.Builder messageOptions(JavaAnnotation... values) {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    for (JavaAnnotation v : values) {
      opts.addExtension(RecordbufOptions.javaAnnotation, v);
    }
    return opts;
  }

  private static OneofOptions.Builder oneofOptions(JavaAnnotation... values) {
    OneofOptions.Builder opts = OneofOptions.newBuilder();
    for (JavaAnnotation v : values) {
      opts.addExtension(RecordbufOptions.oneofJavaAnnotation, v);
    }
    return opts;
  }

  private static FieldOptions.Builder fieldOptions(JavaAnnotation... values) {
    FieldOptions.Builder opts = FieldOptions.newBuilder();
    for (JavaAnnotation v : values) {
      opts.addExtension(RecordbufOptions.fieldJavaAnnotation, v);
    }
    return opts;
  }

  private static FileOptions.Builder fileOptions(JavaAnnotation... values) {
    FileOptions.Builder opts = FileOptions.newBuilder();
    for (JavaAnnotation v : values) {
      opts.addExtension(RecordbufOptions.carrierJavaAnnotation, v);
    }
    return opts;
  }

  private static JavaAnnotation ann(String type, AnnotationValue... elements) {
    return JavaAnnotation.newBuilder().setType(type).addAllElement(List.of(elements)).build();
  }

  private static AnnotationValue.Builder named(String name) {
    return AnnotationValue.newBuilder().setName(name);
  }

  private static AnnotationValue str(String text) {
    return AnnotationValue.newBuilder().setString(text).build();
  }

  /** A pet whose record carries the given annotations only. */
  private static String renderRecordAnnotations(JavaAnnotation... annotations) {
    return renderPet(
        messageOptions(annotations), oneofOptions(), fieldOptions(), fileOptions(), false);
  }

  private static String declarationOf(String source, String marker) {
    int at = source.indexOf(marker);
    assertTrue(at >= 0, marker + " is missing from:\n" + source);
    return source.substring(Math.max(0, source.lastIndexOf("*/", at)), at + marker.length());
  }

  @Test
  void recordAnnotationsFollowTheGeneratedOnesInOptionOrderAndAreImported() {
    String src =
        renderPet(
            messageOptions(ann(API + "Tag"), ann(API + "Label", str("pet"))),
            oneofOptions(),
            fieldOptions(),
            fileOptions(),
            true);

    assertTrue(src.contains("import com.example.api.Label;"), src);
    assertTrue(src.contains("import com.example.api.Tag;"), src);
    String header = declarationOf(src, "public record Pet(");
    assertTrue(
        header.indexOf("@JsonInclude") < header.indexOf("@Tag")
            && header.indexOf("@Tag") < header.indexOf("@Label(\"pet\")"),
        header);
  }

  @Test
  void javadocStaysBeforeTheRecordAnnotations() {
    String src =
        renderPet(
            messageOptions(ann(API + "Tag")), oneofOptions(), fieldOptions(), fileOptions(), false);

    String header = declarationOf(src, "public record Pet(");
    assertTrue(header.indexOf("*/") < header.indexOf("@Tag"), header);
  }

  @Test
  void federationKeyRendersItsNestedFieldSetAndImportsBoth() {
    String src =
        renderPet(
            messageOptions(
                ann(
                    API + "Key",
                    named("fields").setAnnotation(ann(API + "FieldSet", str("id"))).build())),
            oneofOptions(),
            fieldOptions(),
            fileOptions(),
            false);

    assertTrue(src.contains("import com.example.api.FieldSet;"), src);
    assertTrue(src.contains("import com.example.api.Key;"), src);
    assertTrue(src.contains("@Key(fields = @FieldSet(\"id\"))"), src);
    assertFalse(src.contains("@com.example"), "no fully-qualified use is left: " + src);
  }

  @Test
  void atSignInAStringValueIsKept() {
    String src =
        renderPet(
            messageOptions(ann(API + "Label", str("me@example.com"))),
            oneofOptions(),
            fieldOptions(),
            fileOptions(),
            false);

    assertTrue(src.contains("@Label(\"me@example.com\")"), src);
  }

  @Test
  void fieldAnnotationsAreOnTheComponentAfterTheGeneratedOnes() {
    String src =
        renderPet(
            messageOptions(),
            oneofOptions(),
            fieldOptions(ann(API + "Label", str("n")), ann(API + "Tag")),
            fileOptions(),
            true);

    String component = src.substring(src.indexOf("@JsonProperty(\"name\")"));
    component = component.substring(0, component.indexOf(","));
    assertTrue(
        component.indexOf("@JsonProperty") < component.indexOf("@Label(\"n\")")
            && component.indexOf("@Label(\"n\")") < component.indexOf("@Tag")
            && component.indexOf("@Tag") < component.indexOf("String name"),
        component);
    // the oneof member and the other components do not get it
    assertEquals(1, count(src, "@Label(\"n\")"), src);
  }

  @Test
  void oneofAnnotationsAreOnTheSealedInterfaceOnly() {
    String src =
        renderPet(
            messageOptions(), oneofOptions(ann(API + "Tag")), fieldOptions(), fileOptions(), false);

    assertEquals(1, count(src, "@Tag"), src);
    String iface = declarationOf(src, "public sealed interface Kind");
    assertTrue(iface.contains("@Tag"), iface);
  }

  @Test
  void carrierAnnotationsAreOnTheOneofHolderJsonExtrasAndUnknownFields() {
    String src =
        renderPet(
            messageOptions(),
            oneofOptions(),
            fieldOptions(),
            fileOptions(ann(API + "Hidden"), ann(API + "Skip", str("x"))),
            true);
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(flat.contains("@Nullable @Hidden @Skip(\"x\") Kind kind"), flat);
    assertTrue(
        flat.contains("@Nullable @Hidden @Skip(\"x\") Map<String, JsonNode> jsonExtras"), flat);
    assertTrue(flat.contains("@JsonIgnore @Hidden @Skip(\"x\") UnknownFields unknownFields"), flat);
    assertFalse(flat.contains("@Hidden String name"), flat);
    assertFalse(flat.contains("@Hidden DogValue"), flat);
  }

  @Test
  void carrierAnnotationsSkipJsonExtrasWithoutTheJacksonSurface() {
    String src =
        renderPet(
            messageOptions(),
            oneofOptions(),
            fieldOptions(),
            fileOptions(ann(API + "Hidden")),
            false);

    assertFalse(src.contains("jsonExtras"), src);
    assertTrue(src.contains("@Nullable @Hidden Kind kind"), src);
    assertTrue(src.contains("@Hidden UnknownFields unknownFields"), src);
  }

  @Test
  void noOptionLeavesTheOutputWithoutAnyExtraAnnotation() {
    String plain = renderPet(messageOptions(), oneofOptions(), fieldOptions(), fileOptions(), true);

    assertFalse(plain.contains("com.example"), plain);
    assertFalse(plain.contains("@Skipped"), plain);
  }

  @Test
  void annotationNamedLikeTheGeneratedRecordIsWrittenFullyQualified() {
    String src =
        renderPet(
            messageOptions(ann("other.Pet")), oneofOptions(), fieldOptions(), fileOptions(), false);

    assertTrue(src.contains("@other.Pet\n"), src);
    assertFalse(src.contains("import other.Pet;"), src);
  }

  @Test
  void annotationNamedLikeATypeTheRecordImportsAndThatTypeAreBothFullyQualified() {
    // The record imports org.jspecify.annotations.Nullable for its oneof holder.
    String src =
        renderPet(
            messageOptions(ann("x.Nullable")),
            oneofOptions(),
            fieldOptions(),
            fileOptions(),
            false);

    assertTrue(src.contains("@x.Nullable\n"), src);
    assertTrue(src.contains("@org.jspecify.annotations.Nullable Kind kind"), src);
    assertFalse(src.contains("import x.Nullable;"), src);
    assertFalse(src.contains("import org.jspecify.annotations.Nullable;"), src);
  }

  @Test
  void nestedAnnotationClashingWithTheAnnotationIsWrittenFullyQualifiedOnBothSites() {
    String src =
        renderPet(
            messageOptions(ann("x.Label", named("inner").setAnnotation(ann("y.Label")).build())),
            oneofOptions(),
            fieldOptions(),
            fileOptions(),
            false);

    assertTrue(src.contains("@x.Label(inner = @y.Label)"), src);
    assertFalse(src.contains("import x.Label;"), src);
    assertFalse(src.contains("import y.Label;"), src);
  }

  // ---- names hidden by the record's own member types or by java.lang ----

  @Test
  void fieldAnnotationNamedLikeANestedMessageIsFullyQualified() {
    String src = renderPetWithMemberTypes(ann(API + "Tag"));
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(flat.contains("@com.example.api.Tag String name"), flat);
    assertFalse(src.contains("import com.example.api.Tag;"), src);
    // the nested record itself keeps its declaration and its short name
    assertTrue(src.contains("public record Tag("), src);
  }

  @Test
  void classLiteralNamedLikeTheOneofInterfaceIsFullyQualified() {
    String src =
        renderPetWithMemberTypes(
            ann(API + "Using", AnnotationValue.newBuilder().setClass_(API + "Kind").build()));
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(flat.contains("@Using(com.example.api.Kind.class) String name"), flat);
    assertTrue(src.contains("import com.example.api.Using;"), src);
    assertFalse(src.contains("import com.example.api.Kind;"), src);
    assertTrue(flat.contains("@Nullable Kind kind"), flat);
  }

  @Test
  void enumNamedLikeANestedEnumIsFullyQualified() {
    String src =
        renderPetWithMemberTypes(
            ann(
                API + "Formatted",
                named("shape")
                    .setEnum(
                        EnumConstant.newBuilder()
                            .setType("com.fasterxml.jackson.annotation.JsonFormat.Shape")
                            .setConstant("STRING"))
                    .build()));
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(
        flat.contains(
            "@Formatted(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING)"),
        flat);
    assertFalse(src.contains("import com.fasterxml.jackson.annotation.JsonFormat.Shape;"), src);
    assertTrue(src.contains("public enum Shape"), src);
  }

  @Test
  void annotationNamedBuilderIsFullyQualified() {
    String src = renderPetWithMemberTypes(ann(API + "Builder"));
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(flat.contains("@com.example.api.Builder String name"), flat);
    assertFalse(src.contains("import com.example.api.Builder;"), src);
    assertTrue(src.contains("public static Builder builder()"), src);
  }

  @Test
  void annotationNamedLikeAJavaLangTypeIsFullyQualified() {
    String src = renderRecordAnnotations(ann(API + "Override"));

    assertTrue(src.contains("@com.example.api.Override\n"), src);
    assertFalse(src.contains("import com.example.api.Override;"), src);
    assertTrue(src.contains("@Override\n"), "the generated overrides stay short: " + src);
  }

  @Test
  void classLiteralNamedLikeAJavaLangTypeIsFullyQualified() {
    String src =
        renderPet(
            messageOptions(),
            oneofOptions(),
            fieldOptions(
                ann(API + "Using", AnnotationValue.newBuilder().setClass_(API + "String").build())),
            fileOptions(),
            false);
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(flat.contains("@Using(com.example.api.String.class) String name"), flat);
    assertFalse(src.contains("import com.example.api.String;"), src);
  }

  // ---- value kinds ----

  @Test
  void oneStringValueOnAOneofRendersPositionally() {
    // AE1
    String src =
        renderPet(
            messageOptions(),
            oneofOptions(ann("org.eclipse.microprofile.graphql.Name", str("PetKind"))),
            fieldOptions(),
            fileOptions(),
            false);

    assertTrue(src.contains("import org.eclipse.microprofile.graphql.Name;"), src);
    String iface = declarationOf(src, "public sealed interface Kind");
    assertTrue(iface.contains("@Name(\"PetKind\")"), iface);
  }

  @Test
  void longFloatAndCharRenderAsTheirOwnLiterals() {
    // AE3
    String src =
        renderRecordAnnotations(
            ann(
                API + "Limits",
                named("max").setLong(9_000_000_000L).build(),
                named("ratio").setFloat(0.5f).build(),
                named("sep").setChar(";").build()));

    assertTrue(src.contains("@Limits(max = 9000000000L, ratio = 0.5f, sep = ';')"), src);
  }

  @Test
  void intBoolAndDoubleRenderAsJavaLiterals() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Limits",
                named("min").setInt(-3).build(),
                named("strict").setBool(true).build(),
                named("lenient").setBool(false).build(),
                named("eps").setDouble(1.0e-5).build(),
                named("low").setLong(Long.MIN_VALUE).build()));

    assertTrue(
        src.contains(
            "@Limits(min = -3, strict = true, lenient = false, eps = 1.0E-5,"
                + " low = -9223372036854775808L)"),
        src);
  }

  @Test
  void numericExtremesRenderAsValidLiterals() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Limits",
                named("minInt").setInt(Integer.MIN_VALUE).build(),
                named("negativeFloat").setFloat(-1.5f).build(),
                named("negativeZeroFloat").setFloat(-0.0f).build(),
                named("negativeZeroDouble").setDouble(-0.0).build(),
                named("tinyFloat").setFloat(Float.MIN_VALUE).build(),
                named("tinyDouble").setDouble(Double.MIN_VALUE).build()));
    String flat = src.replaceAll("\\s+", " ");

    assertTrue(
        flat.contains(
            "@Limits( minInt = -2147483648, negativeFloat = -1.5f, negativeZeroFloat = -0.0f,"
                + " negativeZeroDouble = -0.0, tinyFloat = 1.4E-45f, tinyDouble = 4.9E-324)"),
        flat);
  }

  @Test
  void charsThatNeedEscapingAreEscaped() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Chars",
                named("quote").setChar("'").build(),
                named("slash").setChar("\\").build(),
                named("line").setChar("\n").build()));

    assertTrue(src.contains("@Chars(quote = '\\'', slash = '\\\\', line = '\\n')"), src);
  }

  @Test
  void stringWithQuotesParenthesesAndAtSignIsOneEscapedLiteral() {
    // AE4
    String src =
        renderRecordAnnotations(ann(API + "Label", str("must look like \"ABC-123\" (see @docs)")));

    assertTrue(src.contains("@Label(\"must look like \\\"ABC-123\\\" (see @docs)\")\n"), src);
  }

  @Test
  void valueNextToAnotherElementIsWrittenByName() {
    String src =
        renderRecordAnnotations(ann(API + "Label", str("a"), named("other").setInt(1).build()));

    assertTrue(src.contains("@Label(value = \"a\", other = 1)"), src);
  }

  @Test
  void enumConstantOfANestedEnumTypeImportsTheNestedType() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Formatted",
                named("shape")
                    .setEnum(
                        EnumConstant.newBuilder()
                            .setType(API + "Format.Shape")
                            .setConstant("STRING"))
                    .build()));

    assertTrue(src.contains("import com.example.api.Format.Shape;"), src);
    assertTrue(src.contains("@Formatted(shape = Shape.STRING)"), src);
  }

  @Test
  void arrayOfClassLiteralsIsBracedAndImportsEachClass() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Using",
                named("value")
                    .setArray(
                        AnnotationArray.newBuilder()
                            .addValue(AnnotationValue.newBuilder().setClass_("com.example.a.First"))
                            .addValue(
                                AnnotationValue.newBuilder().setClass_("com.example.b.Second")))
                    .build()));

    assertTrue(src.contains("import com.example.a.First;"), src);
    assertTrue(src.contains("import com.example.b.Second;"), src);
    assertTrue(src.contains("@Using({First.class, Second.class})"), src);
  }

  @Test
  void oneValueArrayKeepsItsBraces() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Tags",
                AnnotationValue.newBuilder()
                    .setArray(AnnotationArray.newBuilder().addValue(str("a")))
                    .build()));

    assertTrue(src.contains("@Tags({\"a\"})"), src);
  }

  @Test
  void emptyArrayRendersEmptyBraces() {
    String src =
        renderRecordAnnotations(
            ann(
                API + "Tags",
                named("names").setArray(AnnotationArray.getDefaultInstance()).build()));

    assertTrue(src.contains("@Tags(names = {})"), src);
  }

  private static int count(String text, String part) {
    int n = 0;
    for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) {
      n++;
    }
    return n;
  }
}
