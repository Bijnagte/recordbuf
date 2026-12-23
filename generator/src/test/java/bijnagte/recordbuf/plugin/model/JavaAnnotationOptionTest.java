package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.source.TypeRef;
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
import org.junit.jupiter.api.Test;
import recordbuf.AnnotationArray;
import recordbuf.AnnotationValue;
import recordbuf.RecordbufOptions;

/**
 * The four annotation options are loaded onto the model: {@code java_annotation} on the message,
 * {@code oneof_java_annotation} on the oneof, {@code field_java_annotation} on the field (a map
 * field too) and {@code carrier_java_annotation} on every message of the file, nested ones
 * included. An invalid value fails the load, naming the option, the element it is set on and the
 * path to the invalid part.
 */
@SuppressWarnings("BadImport")
class JavaAnnotationOptionTest {

  private static final String PKG = "annotated";
  private static final String TAG_TYPE = "com.example.Tag";
  private static final recordbuf.JavaAnnotation TAG = annotation(TAG_TYPE);
  private static final recordbuf.JavaAnnotation LABEL =
      recordbuf.JavaAnnotation.newBuilder()
          .setType("com.example.Label")
          .addElement(AnnotationValue.newBuilder().setString("x"))
          .build();
  // Invalid: an array holding an array.
  private static final recordbuf.JavaAnnotation NESTED_ARRAY =
      recordbuf.JavaAnnotation.newBuilder()
          .setType("a.b.C")
          .addElement(
              AnnotationValue.newBuilder()
                  .setName("names")
                  .setArray(
                      AnnotationArray.newBuilder()
                          .addValue(
                              AnnotationValue.newBuilder()
                                  .setArray(AnnotationArray.getDefaultInstance()))))
          .build();

  private static recordbuf.JavaAnnotation annotation(String type) {
    return recordbuf.JavaAnnotation.newBuilder().setType(type).build();
  }

  private static ProtoFile load(FileOptions file, DescriptorProto... messages) {
    FileDescriptorProto.Builder fd =
        FileDescriptorProto.newBuilder()
            .setSyntax("proto3")
            .setName("annotated.proto")
            .setPackage(PKG)
            .setOptions(file);
    for (DescriptorProto m : messages) {
      fd.addMessageType(m);
    }
    FileTable table = new FileTable();
    table.addAll(List.of(fd.build()));
    return new ModelLoader(table, PKG).load(fd.build());
  }

  private static ProtoFile load(DescriptorProto... messages) {
    return load(FileOptions.getDefaultInstance(), messages);
  }

  private static FieldDescriptorProto.Builder field(String name, int number, Type type) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_OPTIONAL)
        .setType(type);
  }

  private static String failureOf(Runnable load) {
    return String.valueOf(assertThrows(IllegalStateException.class, load::run).getMessage());
  }

  private static List<TypeRef> types(List<JavaAnnotation> annotations) {
    return annotations.stream().map(JavaAnnotation::type).toList();
  }

  @Test
  void messageAnnotationsKeepDeclarationOrder() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaAnnotation, TAG);
    opts.addExtension(RecordbufOptions.javaAnnotation, LABEL);
    DescriptorProto m = DescriptorProto.newBuilder().setName("Pet").setOptions(opts).build();

    Message pet = load(m).messages().get(0);

    assertEquals(
        List.of(TypeRef.of(TAG_TYPE), TypeRef.of("com.example.Label")),
        types(pet.javaAnnotations()));
    assertEquals(
        List.of(new JavaAnnotation.Element("value", new JavaAnnotation.StringValue("x"))),
        pet.javaAnnotations().get(1).elements());
  }

  @Test
  void noOptionLeavesEveryListEmpty() {
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addField(field("name", 1, Type.TYPE_STRING))
            .build();

    Message pet = load(m).messages().get(0);

    assertEquals(List.of(), pet.javaAnnotations());
    assertEquals(List.of(), pet.carrierAnnotations());
    assertEquals(List.of(), pet.fields().get(0).javaAnnotations());
  }

  @Test
  void fieldAnnotationsLandOnTheField() {
    FieldOptions.Builder opts = FieldOptions.newBuilder();
    opts.addExtension(RecordbufOptions.fieldJavaAnnotation, TAG);
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addField(field("name", 1, Type.TYPE_STRING).setOptions(opts))
            .addField(field("age", 2, Type.TYPE_INT32))
            .build();

    Message pet = load(m).messages().get(0);

    assertEquals(List.of(TypeRef.of(TAG_TYPE)), types(pet.fields().get(0).javaAnnotations()));
    assertEquals(List.of(), pet.fields().get(1).javaAnnotations());
  }

  @Test
  void mapFieldKeepsItsAnnotations() {
    FieldOptions.Builder opts = FieldOptions.newBuilder();
    opts.addExtension(RecordbufOptions.fieldJavaAnnotation, TAG);
    DescriptorProto entry =
        DescriptorProto.newBuilder()
            .setName("LabelsEntry")
            .addField(field("key", 1, Type.TYPE_STRING))
            .addField(field("value", 2, Type.TYPE_STRING))
            .setOptions(MessageOptions.newBuilder().setMapEntry(true))
            .build();
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addNestedType(entry)
            .addField(
                field("labels", 1, Type.TYPE_MESSAGE)
                    .setLabel(Label.LABEL_REPEATED)
                    .setTypeName(".annotated.Pet.LabelsEntry")
                    .setOptions(opts))
            .build();

    Field labels = load(m).messages().get(0).fields().get(0);

    assertTrue(labels.isMap());
    assertEquals(List.of(TypeRef.of(TAG_TYPE)), types(labels.javaAnnotations()));
  }

  @Test
  void oneofAnnotationsLandOnTheOneof() {
    OneofOptions.Builder opts = OneofOptions.newBuilder();
    opts.addExtension(RecordbufOptions.oneofJavaAnnotation, TAG);
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("kind").setOptions(opts))
            .addField(field("dog", 1, Type.TYPE_STRING).setOneofIndex(0))
            .build();

    Oneof kind = load(m).messages().get(0).oneofs().get(0);

    assertEquals(List.of(TypeRef.of(TAG_TYPE)), types(kind.javaAnnotations()));
  }

  @Test
  void carrierAnnotationsReachEveryMessageIncludingNestedOnes() {
    FileOptions.Builder file = FileOptions.newBuilder();
    file.addExtension(RecordbufOptions.carrierJavaAnnotation, TAG);
    file.addExtension(RecordbufOptions.carrierJavaAnnotation, LABEL);
    DescriptorProto outer =
        DescriptorProto.newBuilder()
            .setName("Outer")
            .addNestedType(DescriptorProto.newBuilder().setName("Inner"))
            .build();
    DescriptorProto other = DescriptorProto.newBuilder().setName("Other").build();

    List<Message> messages = load(file.build(), outer, other).messages();

    List<TypeRef> expected = List.of(TypeRef.of(TAG_TYPE), TypeRef.of("com.example.Label"));
    assertEquals(expected, types(messages.get(0).carrierAnnotations()));
    assertEquals(expected, types(messages.get(0).nestedMessages().get(0).carrierAnnotations()));
    assertEquals(expected, types(messages.get(1).carrierAnnotations()));
  }

  @Test
  void invalidMessageValueNamesOptionElementAndPath() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaAnnotation, annotation("Tag"));
    DescriptorProto m = DescriptorProto.newBuilder().setName("Pet").setOptions(opts).build();

    String message = failureOf(() -> load(m));

    assertTrue(message.contains("recordbuf.java_annotation"), message);
    assertTrue(message.contains("message \"Pet\""), message);
    assertTrue(message.contains("type"), message);
    assertTrue(message.contains("\"Tag\""), message);
  }

  @Test
  void invalidSecondValueIsNamedByItsPositionAndType() {
    MessageOptions.Builder opts = MessageOptions.newBuilder();
    opts.addExtension(RecordbufOptions.javaAnnotation, TAG);
    opts.addExtension(RecordbufOptions.javaAnnotation, NESTED_ARRAY);
    DescriptorProto m = DescriptorProto.newBuilder().setName("Pet").setOptions(opts).build();

    String message = failureOf(() -> load(m));

    assertTrue(
        message.startsWith(
            "recordbuf.java_annotation on message \"Pet\" is invalid at value 2 (a.b.C) > element"
                + " \"names\" > item 1: "),
        message);
  }

  @Test
  void invalidOneofValueNamesOptionElementAndPath() {
    OneofOptions.Builder opts = OneofOptions.newBuilder();
    opts.addExtension(RecordbufOptions.oneofJavaAnnotation, NESTED_ARRAY);
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("kind").setOptions(opts))
            .addField(field("dog", 1, Type.TYPE_STRING).setOneofIndex(0))
            .build();

    String message = failureOf(() -> load(m));

    assertTrue(message.contains("recordbuf.oneof_java_annotation"), message);
    assertTrue(message.contains("oneof \"Pet.kind\""), message);
    assertTrue(message.contains("value 1 (a.b.C) > element \"names\" > item 1"), message);
  }

  @Test
  void invalidFieldValueNamesOptionElementAndPath() {
    FieldOptions.Builder opts = FieldOptions.newBuilder();
    opts.addExtension(RecordbufOptions.fieldJavaAnnotation, NESTED_ARRAY);
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addField(field("name", 1, Type.TYPE_STRING).setOptions(opts))
            .build();

    String message = failureOf(() -> load(m));

    assertTrue(message.contains("recordbuf.field_java_annotation"), message);
    assertTrue(message.contains("field \"Pet.name\""), message);
    assertTrue(message.contains("value 1 (a.b.C) > element \"names\" > item 1"), message);
  }

  @Test
  void invalidCarrierValueNamesOptionElementAndPath() {
    FileOptions.Builder file = FileOptions.newBuilder();
    file.addExtension(RecordbufOptions.carrierJavaAnnotation, NESTED_ARRAY);

    String message =
        failureOf(() -> load(file.build(), DescriptorProto.newBuilder().setName("Pet").build()));

    assertTrue(message.contains("recordbuf.carrier_java_annotation"), message);
    assertTrue(message.contains("file \"annotated.proto\""), message);
    assertTrue(message.contains("value 1 (a.b.C) > element \"names\" > item 1"), message);
  }

  @Test
  void fieldAnnotationOnAnOneofMemberIsRejected() {
    FieldOptions.Builder opts = FieldOptions.newBuilder();
    opts.addExtension(RecordbufOptions.fieldJavaAnnotation, TAG);
    DescriptorProto m =
        DescriptorProto.newBuilder()
            .setName("Pet")
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("kind"))
            .addField(field("dog", 1, Type.TYPE_STRING).setOneofIndex(0).setOptions(opts))
            .build();

    String message = failureOf(() -> load(m));

    assertTrue(message.contains("recordbuf.field_java_annotation"), message);
    assertTrue(message.contains("oneof member \"Pet.dog\""), message);
    assertTrue(message.contains("recordbuf.oneof_java_annotation"), message);
  }
}
