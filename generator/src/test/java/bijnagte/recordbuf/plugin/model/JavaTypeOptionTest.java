package bijnagte.recordbuf.plugin.model;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import com.google.protobuf.UnknownFieldSet;
import org.junit.jupiter.api.Test;

/**
 * U1 of the java_type format-field plan: the generator reads the per-field {@code
 * recordbuf.java_type} option (tag 50010) off a singular or repeated {@code string} field, puts the
 * FQCN verbatim on the model ({@link FieldShape.Scalar#formatJavaType()}), and makes the field
 * presentable ({@link Field#isNullable()}). Non-string, map and empty-value settings fail loud
 * (R3); oneof members take the option too, and a singular string field on a message with the
 * protobuf-java reference must be declared `optional` (repeated fields are exempt).
 */
@SuppressWarnings("BadImport")
class JavaTypeOptionTest {

  /**
   * The tag of the {@code recordbuf.java_type} field-option extension (string, length-delimited).
   */
  private static final int JAVA_TYPE_TAG = 50010;

  /**
   * The tag of the {@code recordbuf.protobuf_java} message-option extension (string,
   * length-delimited).
   */
  private static final int MESSAGE_PROTOBUF_JAVA_TAG = 50002;

  // --- descriptor construction ---------------------------------------------------------

  private static FieldDescriptorProto stringField(String name, int number) {
    return FieldDescriptorProto.newBuilder()
        .setName(name)
        .setNumber(number)
        .setLabel(Label.LABEL_OPTIONAL)
        .setType(Type.TYPE_STRING)
        .build();
  }

  private static FieldOptions javaTypeOption(String fqcn) {
    UnknownFieldSet unknown =
        UnknownFieldSet.newBuilder()
            .addField(
                JAVA_TYPE_TAG,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(ByteString.copyFromUtf8(fqcn))
                    .build())
            .build();
    return FieldOptions.newBuilder().setUnknownFields(unknown).build();
  }

  private static FieldDescriptorProto fieldWithJavaType(String name, int number, String fqcn) {
    return stringField(name, number).toBuilder().setOptions(javaTypeOption(fqcn)).build();
  }

  /** The format Java type of a string field; null for a plain string. */
  private static FileDescriptorProto fileWith(String name, DescriptorProto message) {
    return FileDescriptorProto.newBuilder()
        .setSyntax("proto3")
        .setName(name)
        .setPackage("pkg")
        .addMessageType(message)
        .build();
  }

  private static ProtoFile load(FileDescriptorProto file) {
    return new ModelLoader(new FileTable(""), "pkg").load(file);
  }

  private static void assertJavaTypeError(IllegalStateException e) {
    String m = e.getMessage();
    assertNotNull(m, "exception message should be set");
    assertTrue(m.contains("recordbuf.java_type"), m);
  }

  // --- model assertions --------------------------------------------------------------

  @Test
  void javaTypeOnInt32FailsLoud() {
    FieldDescriptorProto field =
        FieldDescriptorProto.newBuilder()
            .setName("n")
            .setNumber(1)
            .setLabel(Label.LABEL_OPTIONAL)
            .setType(Type.TYPE_INT32)
            .setOptions(javaTypeOption("java.math.BigInteger"))
            .build();
    DescriptorProto doc = DescriptorProto.newBuilder().setName("Doc").addField(field).build();

    assertJavaTypeError(
        assertThrows(IllegalStateException.class, () -> load(fileWith("doc.proto", doc))));
  }

  @Test
  void javaTypeOnMapFieldFailsLoud() {
    // A map is a synthetic repeated message field over a nested map-entry message (the descriptor
    // protoc emits); the option set on the repeated field must be rejected, not expanded.
    DescriptorProto entry =
        DescriptorProto.newBuilder()
            .setName("Entry")
            .setOptions(MessageOptions.newBuilder().setMapEntry(true).build())
            .addField(stringField("key", 1))
            .addField(stringField("value", 2))
            .build();
    FieldDescriptorProto pairs =
        FieldDescriptorProto.newBuilder()
            .setName("pairs")
            .setNumber(1)
            .setLabel(Label.LABEL_REPEATED)
            .setType(Type.TYPE_MESSAGE)
            .setTypeName("Entry")
            .setOptions(javaTypeOption("java.util.UUID"))
            .build();
    DescriptorProto doc =
        DescriptorProto.newBuilder().setName("Doc").addField(pairs).addNestedType(entry).build();

    assertJavaTypeError(
        assertThrows(IllegalStateException.class, () -> load(fileWith("doc.proto", doc))));
  }

  @Test
  void emptyJavaTypeValueFailsLoud() {
    DescriptorProto doc =
        DescriptorProto.newBuilder()
            .setName("Doc")
            .addField(fieldWithJavaType("id", 1, ""))
            .build();

    assertJavaTypeError(
        assertThrows(IllegalStateException.class, () -> load(fileWith("doc.proto", doc))));
  }

  private static DescriptorProto messageWithProtobufJava(
      String name, FieldDescriptorProto... fields) {
    DescriptorProto.Builder b =
        DescriptorProto.newBuilder()
            .setName(name)
            .setOptions(
                MessageOptions.newBuilder()
                    .setUnknownFields(
                        UnknownFieldSet.newBuilder()
                            .addField(
                                MESSAGE_PROTOBUF_JAVA_TAG,
                                UnknownFieldSet.Field.newBuilder()
                                    .addLengthDelimited(ByteString.copyFromUtf8("pkg.ref"))
                                    .build())
                            .build())
                    .build());
    for (FieldDescriptorProto field : fields) {
      b.addField(field);
    }
    return b.build();
  }

  @Test
  void protobufJavaOptionFailsNamingProtoMode() {
    // The per-message option is removed: seeing it fails generation naming proto_mode, the
    // run-wide replacement (the Interop adapter is decided by proto_mode, not by the message).
    DescriptorProto doc =
        messageWithProtobufJava("Doc", fieldWithJavaType("id", 1, "java.util.UUID"));
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> load(fileWith("doc.proto", doc)));
    String msg = e.getMessage();
    assertNotNull(msg);
    assertTrue(msg.contains("proto_mode"), msg);
    assertTrue(msg.contains("doc.proto"), msg);
    assertTrue(msg.contains("Doc"), msg);
  }

  @Test
  void protobufJavaOptionOnAnOptionalFormatFieldAlsoFails() {
    FieldDescriptorProto field =
        fieldWithJavaType("id", 1, "java.util.UUID").toBuilder().setProto3Optional(true).build();
    DescriptorProto doc = messageWithProtobufJava("Doc", field);
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> load(fileWith("doc.proto", doc)));
    String msg = e.getMessage();
    assertNotNull(msg);
    assertTrue(msg.contains("proto_mode"), msg);
  }
}
