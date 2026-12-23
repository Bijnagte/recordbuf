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
   * Whether a field is a member of a oneof the schema declares. protoc puts a proto3 {@code
   * optional} field in a oneof of its own, which does not count.
   */
  static boolean isOneofMember(FieldDescriptorProto field) {
    return field.hasOneofIndex() && !field.getProto3Optional();
  }
}
