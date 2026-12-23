package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The facts about a message and its fields that both the record writer and the codec writer need:
 * which collections decode lazily, which decodes report violations, which messages are chunked, and
 * the identifiers the generated code shares. They live here so neither writer calls back into the
 * other.
 */
public final class CodecTraits {

  private CodecTraits() {}

  /**
   * The local a generated constructor or JSON creator collects violations in. The {@code $} keeps
   * it clear of every component name, which the loader derives from proto field names.
   */
  static final String VIOLATIONS = "violations$";

  /**
   * The wide-message builder field that carries decode violations between the decode parts. Fields
   * must match the member-name rule, so it takes a prefix no proto-derived name is likely to.
   */
  static final String CARRIER_VIOLATIONS = "recordbufDecodeViolations";

  /** The local, or wide carrier field, that collects repeated occurrences of message fields. */
  static final String MERGES = "merges$";

  /** The carrier field of {@link #MERGES}. */
  static final String CARRIER_MERGES = "recordbufDecodeMerges";

  /** The names a decode method declares itself, which a field's local must not take. */
  private static final Set<String> DECODE_NAMES =
      Set.of("in", "tag", "unknown", "inBytes", "decodeCarrier", "decodeFieldNo");

  /**
   * The decode local of the field or oneof named {@code name}: the name itself, unless the decode
   * method already uses it. A {@code $} cannot occur in a proto name.
   */
  static String local(String name) {
    return DECODE_NAMES.contains(name) ? name + "$" : name;
  }

  /** The singular message fields and message oneof members, whose occurrences merge. */
  static List<Field> mergedFields(Message m) {
    return Stream.concat(
            m.fields().stream().filter(f -> !f.isRepeated()),
            m.oneofs().stream().flatMap(o -> o.members().stream()))
        .filter(f -> f.shape() instanceof FieldShape.Message)
        .toList();
  }

  /** The accessor call {@code v.<name>()} on the record a codec method receives as {@code v}. */
  static RawExpr accessor(String name) {
    return J.raw("v.@N0()", name);
  }

  /**
   * Messages with more field/oneof slots than this get their encode/size bodies chunked, and so do
   * the generated Avro wrappers' coders.
   */
  public static final int CHUNK_SLOTS = 16;

  /** A repeated or map field: its decode local is allocated lazily on the first element. */
  static boolean isLazyCollection(Field f) {
    return f.isMap() || f.label() == FieldLabel.REPEATED;
  }

  /** Whether a singular field carries a {@code not_null} constraint: null is a violation. */
  public static boolean isRequired(Field f) {
    return f.constraints() != null
        && f.constraints().notNull()
        && !isLazyCollection(f)
        && !(f.type() instanceof TypeRef.Primitive);
  }

  /**
   * Whether the field is a format field: a {@code string} scalar (singular or repeated) carrying
   * the {@code java_type} option (map, enum and message fields cannot carry it). The wire stays
   * STRING end to end; only the record component changes shape.
   */
  static boolean isFormatField(Field f) {
    return f.shape() instanceof FieldShape.Scalar scalar && scalar.formatJavaType() != null;
  }

  /**
   * Whether a field's decode can raise a violation: a format value that may not parse, or a nested
   * record (message field or map value) whose own decode may report violations.
   */
  static boolean catches(Field f) {
    return FieldCodecs.of(f).catchesViolations(f);
  }

  /** Whether any decode arm of the message can raise a violation. */
  static boolean collectsDecode(Message m) {
    return m.fields().stream().anyMatch(CodecTraits::catches)
        || m.oneofs().stream().flatMap(o -> o.members().stream()).anyMatch(CodecTraits::catches);
  }

  /** Whether the record's constructor can report violations decode must merge with its own. */
  static boolean hasRequired(Message m) {
    return m.fields().stream().anyMatch(CodecTraits::isRequired);
  }

  /** Whether a wide message's builder carries the decode's violations between its parts. */
  static boolean carrierCollects(Message m) {
    return isWide(m) && (collectsDecode(m) || hasRequired(m));
  }

  /**
   * Wide messages decode through the builder in bounded parts ({@code decodeWideBody}), and encode
   * and size through bounded {@code writeBodyPartN} / {@code sizePartN} methods.
   */
  static boolean isWide(Message m) {
    return slotCount(m) > CHUNK_SLOTS;
  }

  /**
   * The number of encode slots a message writes: one per regular field plus one per oneof member.
   */
  static int slotCount(Message m) {
    int slots = m.fields().size();
    for (Oneof o : m.oneofs()) {
      slots += o.members().size();
    }
    return slots;
  }
}
