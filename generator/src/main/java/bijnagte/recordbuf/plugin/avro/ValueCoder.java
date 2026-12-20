package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;

/**
 * How a wrapper codes one value of a field: the encoder call that writes it, the decoder expression
 * that reads it, the Avro form the indexed {@code get} hands out and the Java value the indexed
 * {@code put} takes back. One implementation exists per kind of value ({@link ValueCoders}); a
 * field coder composes it with the field's structure (singular, repeated, map, oneof) and with the
 * null branch the schema gives it.
 *
 * <p>Every method works on a present value: the surrounding field coder writes and reads the union
 * branch and the container framing.
 */
interface ValueCoder {

  /** The statement that writes {@code value}, a present value, to the encoder {@code out}. */
  Element write(RawExpr value);

  /** The expression that reads one value from the resolving decoder {@code in}. */
  RawExpr read();

  /** The Avro base form of {@code value}: what a datum writer expects from {@code get}. */
  RawExpr toAvro(RawExpr value);

  /**
   * The Java value of {@code datum}, what a datum reader hands {@code put}: its base form or a
   * converted form.
   */
  RawExpr fromAvro(RawExpr datum);

  /**
   * The name of the union branch that carries this value in a oneof's {@code value} union: a
   * primitive's type name, or a record's full name.
   */
  String branch();

  /** Whether {@link #toAvro} is the identity, so a list or map copy needs no conversion. */
  default boolean identityToAvro() {
    return false;
  }

  /** Whether {@link #write} reads its argument; the empty record carries nothing. */
  default boolean usesValue() {
    return true;
  }

  /**
   * Whether a reader may meet a null value for a member that is set: an empty {@code FieldMask},
   * which writers before presence tracking wrote as null. {@link #present} decides what is written.
   */
  default boolean mayBeAbsent() {
    return false;
  }

  /** The test that {@code value} is present on the wire, where the schema has a null branch. */
  default RawExpr present(RawExpr value) {
    return J.raw("@E0 != null", value);
  }

  /** The value a repeated field keeps for an element on the null branch. */
  default RawExpr absentElement() {
    return J.raw("null");
  }
}
