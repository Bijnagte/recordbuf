package bijnagte.recordbuf.plugin.model;

import static bijnagte.recordbuf.plugin.model.RelationDescriptors.field;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.fieldNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.file;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.load;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.message;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.messageNamed;
import static bijnagte.recordbuf.plugin.model.RelationDescriptors.stringField;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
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
import com.google.protobuf.UnknownFieldSet;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * U1 of the message view composition plan: {@code recordbuf.view} (tag 50025) is read into {@link
 * Message#view()}, {@code recordbuf.flatten} (tag 50026) into {@link Field#flatten()}, and {@code
 * recordbuf.view_naming} (tag 50027) into {@link ProtoFile#viewNaming()}. Flatten applies only to a
 * singular message field.
 */
@SuppressWarnings("BadImport")
class ViewOptionTest {

  private static final int VIEW_TAG = 50025;
  private static final int FLATTEN_TAG = 50026;
  private static final int VIEW_NAMING_TAG = 50027;

  private static UnknownFieldSet.Field lengthDelimited(ByteString bytes) {
    return UnknownFieldSet.Field.newBuilder().addLengthDelimited(bytes).build();
  }

  private static UnknownFieldSet.Field string(String value) {
    return lengthDelimited(ByteString.copyFromUtf8(value));
  }

  /** The {@code (recordbuf.view)} option; a {@code null} name leaves the name unset. */
  private static DescriptorProto.Builder withView(
      DescriptorProto.Builder m, @Nullable String name) {
    UnknownFieldSet.Builder view = UnknownFieldSet.newBuilder();
    if (name != null) {
      view.addField(1, string(name));
    }
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(VIEW_TAG, lengthDelimited(view.build().toByteString()))
            .build();
    return m.setOptions(MessageOptions.newBuilder().setUnknownFields(option));
  }

  private static FieldDescriptorProto.Builder flattened(FieldDescriptorProto.Builder f) {
    UnknownFieldSet option =
        UnknownFieldSet.newBuilder()
            .addField(
                FLATTEN_TAG,
                UnknownFieldSet.Field.newBuilder()
                    .addLengthDelimited(UnknownFieldSet.getDefaultInstance().toByteString())
                    .build())
            .build();
    return f.setOptions(FieldOptions.newBuilder().setUnknownFields(option));
  }

  private static FieldDescriptorProto.Builder messageField(
      String name, int number, Label label, String typeName) {
    return field(name, number, Type.TYPE_MESSAGE, label).setTypeName(typeName);
  }

  /** {@code PetId { string id = 1; }}, the view every composite here flattens. */
  private static DescriptorProto.Builder petId() {
    return message("PetId", stringField("id", 1));
  }

  private static String failureOf(FileDescriptorProto file) {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> load(file));
    return Objects.requireNonNull(e.getMessage(), "exception message should be set");
  }

  private static void assertFlattenMisuse(String message, String fieldName) {
    assertTrue(
        message.startsWith("recordbuf.flatten is set on field \"" + fieldName + "\" but"), message);
  }

  @Test
  void emptyViewOptionDeclaresAViewWithNoName() {
    Message loaded = messageNamed(load(file("shop.proto", null, withView(petId(), null))), "PetId");

    assertEquals(new ViewDeclaration(null), loaded.view());
  }

  @Test
  void viewOptionKeepsItsName() {
    Message loaded =
        messageNamed(load(file("shop.proto", null, withView(petId(), "Identified"))), "PetId");

    assertEquals(new ViewDeclaration("Identified"), loaded.view());
  }

  @Test
  void flattenOnASingularMessageFieldLoads() {
    DescriptorProto.Builder pet =
        message(
            "Pet",
            flattened(messageField("pet_id", 1, Label.LABEL_OPTIONAL, ".shop.PetId")),
            stringField("name", 2));

    Message loaded = messageNamed(load(file("shop.proto", null, petId(), pet)), "Pet");

    assertTrue(fieldNamed(loaded, "pet_id").flatten());
    assertFalse(fieldNamed(loaded, "name").flatten());
  }

  @Test
  void flattenOnAStringFieldFails() {
    DescriptorProto.Builder pet = message("Pet", flattened(stringField("name", 1)));

    String m = failureOf(file("shop.proto", null, pet));

    assertFlattenMisuse(m, "name");
    assertTrue(m.contains("singular message field") && m.contains("string"), m);
  }

  @Test
  void flattenOnAnEnumFieldFails() {
    DescriptorProto.Builder pet =
        message(
            "Pet",
            flattened(
                field("kind", 1, Type.TYPE_ENUM, Label.LABEL_OPTIONAL).setTypeName(".shop.Kind")));
    FileDescriptorProto shop =
        file("shop.proto", null, pet).toBuilder()
            .addEnumType(
                EnumDescriptorProto.newBuilder()
                    .setName("Kind")
                    .addValue(
                        EnumValueDescriptorProto.newBuilder().setName("KIND_UNSET").setNumber(0)))
            .build();

    String m = failureOf(shop);

    assertFlattenMisuse(m, "kind");
    assertTrue(m.contains("(the field is enum)"), m);
  }

  @Test
  void flattenOnAWellKnownTypeFieldFails() {
    DescriptorProto.Builder pet =
        message(
            "Pet",
            flattened(
                messageField("born_at", 1, Label.LABEL_OPTIONAL, ".google.protobuf.Timestamp")));

    String m = failureOf(file("shop.proto", null, pet));

    assertFlattenMisuse(m, "born_at");
    assertTrue(m.contains("(the field is google.protobuf.Timestamp)"), m);
  }

  @Test
  void flattenOnARepeatedMessageFieldFails() {
    DescriptorProto.Builder pet =
        message("Pet", flattened(messageField("pet_ids", 1, Label.LABEL_REPEATED, ".shop.PetId")));

    String m = failureOf(file("shop.proto", null, petId(), pet));

    assertFlattenMisuse(m, "pet_ids");
    assertTrue(m.contains("repeated"), m);
  }

  @Test
  void flattenOnAMapFieldFails() {
    DescriptorProto.Builder entry =
        message(
                "ByNameEntry",
                stringField("key", 1),
                messageField("value", 2, Label.LABEL_OPTIONAL, ".shop.PetId"))
            .setOptions(MessageOptions.newBuilder().setMapEntry(true));
    DescriptorProto.Builder pet =
        message(
                "Pet",
                flattened(
                    messageField("by_name", 1, Label.LABEL_REPEATED, ".shop.Pet.ByNameEntry")))
            .addNestedType(entry);

    String m = failureOf(file("shop.proto", null, petId(), pet));

    assertFlattenMisuse(m, "by_name");
    assertTrue(m.contains("map"), m);
  }

  @Test
  void flattenOnAOneofMemberFails() {
    DescriptorProto.Builder pet =
        message(
                "Pet",
                flattened(
                    messageField("pet_id", 1, Label.LABEL_OPTIONAL, ".shop.PetId")
                        .setOneofIndex(0)))
            .addOneofDecl(OneofDescriptorProto.newBuilder().setName("which"));

    String m = failureOf(file("shop.proto", null, petId(), pet));

    assertFlattenMisuse(m, "pet_id");
    assertTrue(m.contains("oneof member"), m);
  }

  @Test
  void viewNamingIsReadOntoTheFile() {
    UnknownFieldSet naming = UnknownFieldSet.newBuilder().addField(2, string("Shape")).build();
    FileDescriptorProto withNaming =
        file("shop.proto", null, petId()).toBuilder()
            .setOptions(
                FileOptions.newBuilder()
                    .setUnknownFields(
                        UnknownFieldSet.newBuilder()
                            .addField(VIEW_NAMING_TAG, lengthDelimited(naming.toByteString()))
                            .build()))
            .build();

    assertEquals(new ViewNaming(null, "Shape"), load(withNaming).viewNaming());
  }

  @Test
  void schemaWithoutTheOptionsLoadsTheDefaults() {
    DescriptorProto.Builder pet =
        message(
            "Pet",
            messageField("pet_id", 1, Label.LABEL_OPTIONAL, ".shop.PetId"),
            stringField("name", 2));

    ProtoFile loaded = load(file("shop.proto", null, petId(), pet));

    assertNull(loaded.viewNaming());
    assertNull(messageNamed(loaded, "PetId").view());
    assertNull(messageNamed(loaded, "Pet").view());
    assertFalse(fieldNamed(messageNamed(loaded, "Pet"), "pet_id").flatten());
    assertFalse(fieldNamed(messageNamed(loaded, "Pet"), "name").flatten());
  }
}
