package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Method;
import java.util.List;

/**
 * How a wrapper codes one slot of its record schema: a regular field, a oneof or the trailing
 * unknown fields. Each method returns the statements of one generated member's arm; the arms share
 * the names {@code r} (the record), {@code b} (its builder), {@code out}, {@code in}, {@code
 * result} (what {@code get} returns) and {@code value} (what {@code put} takes).
 */
interface SlotCoder {

  /** The statements that write the slot from the record {@code r} to the encoder {@code out}. */
  List<Element> encode();

  /** The statements that read the slot from the decoder {@code in} into the builder {@code b}. */
  List<Element> decode();

  /** The statements that assign the Avro base form of the slot of {@code r} to {@code result}. */
  List<Element> get();

  /** The statements that set the slot of the builder {@code b} from the datum {@code value}. */
  List<Element> put();

  /** The private static members the slot's arms call, which the wrapper class declares. */
  default List<Method> helpers() {
    return List.of();
  }
}
