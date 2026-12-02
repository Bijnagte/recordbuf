package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.plugin.model.Field;

/**
 * How one shape of field is encoded, sized and decoded, kept together. {@code CodecSourceMapping}
 * assembles these into a message's codec: slots, chunking, the decode loop and the violation, wire
 * type and lazy-collection wrappers around a decode arm. A strategy is stateless and gets the field
 * on every call; {@link FieldCodecs#of} picks it from the field's shape.
 */
sealed interface FieldCodec
    permits ScalarCodec, EnumCodec, MessageCodec, CodecSourceMapping.UnmigratedCodec {

  /** The statement that writes the field in {@code writeBody}. */
  Element writeSlot(Field f);

  /** The statement that adds the field's encoded size to {@code size}. */
  Element sizeSlot(Field f);

  /**
   * The initializer of the field's decode local in a narrow message. It is never asked for a lazy
   * collection (a repeated or map field): the assembly allocates that local itself on the first
   * element.
   */
  Element decodeLocal(Field f);

  /** The decode arm for the field, before the lazy, violation and wire-type wrappers. */
  Case decodeCase(Field f);

  /**
   * The wire type a value of the field is written with (a packed repeated field also accepts 2).
   */
  int wireType(Field f);

  /** Whether decoding the field can raise a violation: a format value or a nested record. */
  boolean catchesViolations(Field f);
}
