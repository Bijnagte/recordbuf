package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.EnumValueDescriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * What the syntax of a file and its feature settings mean for one field. protobuf-java resolves
 * them, so nothing after the loader needs to know which syntax a file uses.
 *
 * @param presence whether the field itself tells "not set" from its default. Always false for a
 *     repeated or map field, and for a oneof member, whose presence is the oneof's
 * @param unpacked whether a repeated field that could be packed is written with one tag per
 *     element. The decoder reads both forms whatever this says
 * @param required whether a message without the field is invalid
 * @param closedEnum whether a number the enum lacks is no value of the field at all: it does not
 *     replace the value the field has. For a map this is about its values
 * @param delimited whether a message field is in the group encoding: between a start and an end
 *     tag, without a length
 * @param groupName the name of the field's type when protobuf-java names the accessors after it
 *     instead of the field, else null: for a group declared like a proto2 one, whose field has the
 *     name of its type in lower case
 * @param uncheckedUtf8 whether protobuf-java accepts a string of the field that is not valid UTF-8.
 *     A record never does
 * @param declaredDefault the default the schema declares, or null when it declares none: an {@code
 *     Integer}, {@code Long}, {@code Float}, {@code Double}, {@code Boolean}, {@code String},
 *     {@code ByteString} or {@link EnumConstant}
 */
public record FieldFacts(
    boolean presence,
    boolean unpacked,
    boolean required,
    boolean closedEnum,
    boolean delimited,
    @Nullable String groupName,
    boolean uncheckedUtf8,
    @Nullable Object declaredDefault) {

  /** The enum constant a declared default names, by its Java name. */
  public record EnumConstant(int number, String name) {}

  /** The facts of a proto3 field without {@code optional} or {@code [packed = false]}. */
  static final FieldFacts PLAIN = new FieldFacts(false, false);

  /** The facts a proto3 field can have. */
  public FieldFacts(boolean presence, boolean unpacked) {
    this(presence, unpacked, false, false, false, null, false, null);
  }

  static FieldFacts of(FieldDescriptor field) {
    FieldDescriptor value =
        field.isMapField() ? field.getMessageType().findFieldByNumber(2) : field;
    return new FieldFacts(
        field.hasPresence() && field.getRealContainingOneof() == null,
        field.isPackable() && !field.isPacked(),
        field.isRequired(),
        value.getJavaType() == FieldDescriptor.JavaType.ENUM
            && value.legacyEnumFieldTreatedAsClosed(),
        field.getType() == FieldDescriptor.Type.GROUP,
        groupName(field),
        field.getType() == FieldDescriptor.Type.STRING && !field.needsUtf8Check(),
        field.hasDefaultValue() ? declaredDefault(field.getDefaultValue()) : null);
  }

  private static @Nullable String groupName(FieldDescriptor field) {
    if (field.getType() != FieldDescriptor.Type.GROUP) {
      return null;
    }
    Descriptor type = field.getMessageType();
    boolean declaredWithTheField =
        type.getContainingType() == field.getContainingType()
            && type.getName().toLowerCase(Locale.ROOT).equals(field.getName());
    return declaredWithTheField ? type.getName() : null;
  }

  private static Object declaredDefault(Object value) {
    return switch (value) {
      case EnumValueDescriptor constant ->
          new EnumConstant(constant.getNumber(), JavaNames.snakeUpper(constant.getName()));
      case Integer _, Long _, Float _, Double _, Boolean _, String _, ByteString _ -> value;
      default -> throw new IllegalStateException("not a default value: " + value.getClass());
    };
  }

  /**
   * Whether a field is a member of a oneof the schema declares. protoc puts a proto3 {@code
   * optional} field in a oneof of its own, which does not count.
   */
  static boolean isOneofMember(FieldDescriptorProto field) {
    return field.hasOneofIndex() && !field.getProto3Optional();
  }
}
