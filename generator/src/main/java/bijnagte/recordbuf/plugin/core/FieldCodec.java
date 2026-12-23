package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.plugin.model.Field;
import java.util.function.Function;

/**
 * How one shape of field is encoded, sized and decoded, kept together. {@code CodecSourceMapping}
 * assembles these into a message's codec: slots, chunking, the decode loop and the violation, wire
 * type and lazy-collection wrappers around a decode arm. A strategy is stateless and gets the field
 * on every call; {@link FieldCodecs#of} picks it from the field's shape.
 *
 * <p>The first group of methods encodes a whole field, with its label: absent or default values
 * elided, a repeated field's framing. The second group is the value-level facet: it encodes one
 * value of the shape, which is what a oneof member holds (always present, never a collection). The
 * oneof writer decides how a member is wrapped; the strategy only knows the value.
 */
sealed interface FieldCodec
    permits ScalarCodec, EnumCodec, GroupCodec, MessageCodec, WktCodec, MapCodec {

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

  /**
   * The statement that writes one value, held by a oneof member, to {@code out}. The member is
   * written whenever it is set: no default elision.
   *
   * @param value the rendered expression of the member's value
   */
  Element writeValue(Field f, RawExpr value);

  /**
   * The statement that adds the encoded size of one value, held by a oneof member, to {@code size}.
   *
   * @param value the rendered expression of the member's value
   */
  Element sizeValue(Field f, RawExpr value);

  /**
   * The decode arm of a oneof member: reads one value and hands its expression to {@code assign},
   * which builds the statement that stores it in the oneof (plain, or in the member's wrapper).
   *
   * @param held an expression that is the value the oneof already holds when it holds this member,
   *     else {@code null}: a message that occurs again merges into it
   * @param assign builds the statement that stores a decoded value expression
   */
  Case decodeValueCase(Field f, RawExpr held, Function<RawExpr, Element> assign);
}
