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
import recordbuf.RecordbufOptions;

/**
 * The rendered source of the {@code *java_annotation} options: where each annotation is placed,
 * that its type and the annotation types nested in its arguments are imported, that it follows the
 * annotations recordbuf emits itself, and how it renders when its simple name clashes with another
 * type of the file.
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
    FileDescriptorProto fd =
        FileDescriptorProto.newBuilder()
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

  private static MessageOptions.Builder messageOptions(String... values) {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    for (String v : values) {
      opts.addExtension(RecordbufOptions.javaAnnotation, v);
    }
    return opts;
  }

  private static OneofOptions.Builder oneofOptions(String... values) {
    OneofOptions.Builder opts = OneofOptions.newBuilder();
    for (String v : values) {
      opts.addExtension(RecordbufOptions.oneofJavaAnnotation, v);
    }
    return opts;
  }

  private static FieldOptions.Builder fieldOptions(String... values) {
    FieldOptions.Builder opts = FieldOptions.newBuilder();
    for (String v : values) {
      opts.addExtension(RecordbufOptions.fieldJavaAnnotation, v);
    }
    return opts;
  }

  private static FileOptions.Builder fileOptions(String... values) {
    FileOptions.Builder opts = FileOptions.newBuilder();
    for (String v : values) {
      opts.addExtension(RecordbufOptions.carrierJavaAnnotation, v);
    }
    return opts;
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
            messageOptions(API + "Tag", API + "Label(\"pet\")"),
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
            messageOptions(API + "Tag"), oneofOptions(), fieldOptions(), fileOptions(), false);

    String header = declarationOf(src, "public record Pet(");
    assertTrue(header.indexOf("*/") < header.indexOf("@Tag"), header);
  }

  @Test
  void nestedAnnotationTypeInAnArgumentIsImportedAndKeepsItsAtSign() {
    String src =
        renderPet(
            messageOptions(API + "Key(fields = @" + API + "FieldSet(\"id\"))"),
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
  void atSignInAStringArgumentIsKept() {
    String src =
        renderPet(
            messageOptions(API + "Label(\"me@example.com\")"),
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
            fieldOptions(API + "Label(\"n\")", API + "Tag"),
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
            messageOptions(), oneofOptions(API + "Tag"), fieldOptions(), fileOptions(), false);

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
            fileOptions(API + "Hidden", API + "Skip(\"x\")"),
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
            messageOptions(), oneofOptions(), fieldOptions(), fileOptions(API + "Hidden"), false);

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
            messageOptions("other.Pet"), oneofOptions(), fieldOptions(), fileOptions(), false);

    assertTrue(src.contains("@other.Pet\n"), src);
    assertFalse(src.contains("import other.Pet;"), src);
  }

  @Test
  void annotationNamedLikeATypeTheRecordImportsAndThatTypeAreBothFullyQualified() {
    // The record imports org.jspecify.annotations.Nullable for its oneof holder.
    String src =
        renderPet(
            messageOptions("x.Nullable"), oneofOptions(), fieldOptions(), fileOptions(), false);

    assertTrue(src.contains("@x.Nullable\n"), src);
    assertTrue(src.contains("@org.jspecify.annotations.Nullable Kind kind"), src);
    assertFalse(src.contains("import x.Nullable;"), src);
    assertFalse(src.contains("import org.jspecify.annotations.Nullable;"), src);
  }

  @Test
  void nestedAnnotationClashingWithTheAnnotationIsWrittenFullyQualifiedOnBothSites() {
    String src =
        renderPet(
            messageOptions("x.Label(inner = @y.Label)"),
            oneofOptions(),
            fieldOptions(),
            fileOptions(),
            false);

    assertTrue(src.contains("@x.Label(inner = @y.Label)"), src);
    assertFalse(src.contains("import x.Label;"), src);
    assertFalse(src.contains("import y.Label;"), src);
  }

  private static int count(String text, String part) {
    int n = 0;
    for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) {
      n++;
    }
    return n;
  }
}
