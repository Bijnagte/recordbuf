package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.Descriptors.FieldDescriptor;

/**
 * What the syntax of a file and its feature settings mean for one field. protobuf-java resolves
 * them, so nothing after the loader needs to know which syntax a file uses.
 *
 * @param presence whether the field itself tells "not set" from its default. Always false for a
 *     repeated or map field, and for a oneof member, whose presence is the oneof's
 * @param unpacked whether a repeated field that could be packed is written with one tag per
 *     element. The decoder reads both forms whatever this says
 */
public record FieldFacts(boolean presence, boolean unpacked) {

  /** The facts of a proto3 field without {@code optional} or {@code [packed = false]}. */
  static final FieldFacts PLAIN = new FieldFacts(false, false);

  static FieldFacts of(FieldDescriptor field) {
    return new FieldFacts(
        field.hasPresence() && field.getRealContainingOneof() == null,
        field.isPackable() && !field.isPacked());
  }

  /**
   * Fails for a field with a setting that recordbuf does not model yet. Its records would lose or
   * change data without a word.
   */
  static void requireSupported(FieldDescriptor field) {
    FieldDescriptor value =
        field.isMapField() ? field.getMessageType().findFieldByNumber(2) : field;
    String setting = null;
    if (field.isRequired()) {
      setting = "is required (field_presence = LEGACY_REQUIRED)";
    } else if (field.hasDefaultValue()) {
      setting = "declares a default value";
    } else if (field.getType() == FieldDescriptor.Type.GROUP) {
      setting = "uses the group encoding (message_encoding = DELIMITED)";
    } else if (value.getJavaType() == FieldDescriptor.JavaType.ENUM
        && value.legacyEnumFieldTreatedAsClosed()) {
      setting = "has a closed enum (enum_type = CLOSED)";
    }
    if (setting != null) {
      throw new IllegalArgumentException(
          field.getFile().getName()
              + ": field "
              + field.getFullName()
              + " "
              + setting
              + ", which recordbuf does not support yet");
    }
  }

  /**
   * Whether a field is a member of a oneof the schema declares. protoc puts a proto3 {@code
   * optional} field in a oneof of its own, which does not count.
   */
  static boolean isOneofMember(FieldDescriptorProto field) {
    return field.hasOneofIndex() && !field.getProto3Optional();
  }
}
