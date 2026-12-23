package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.util.List;

/**
 * The check for enum values that are newer than the schema, which every generated record has. It
 * covers the record and the messages in it.
 *
 * <p>A record keeps such a value and passes it on, so that a service between a newer sender and a
 * newer receiver loses nothing. The service that owns the schema has no newer one to wait for: it
 * rejects the value, as it rejects any other invalid input.
 *
 * <pre>{@code
 * Order order = Order.fromBytes(bytes).requireRecognizedEnums();
 * }</pre>
 *
 * @param <T> the record type
 */
public interface RecognizesEnums<T> {

  /**
   * Adds the unrecognized values of this record to {@code found}. Generated code implements this;
   * call {@link #unrecognizedEnums()} instead.
   */
  void collectUnrecognized(UnrecognizedEnums.Collector found);

  /** The values the schema has no constant for, empty when everything was understood. */
  default List<UnrecognizedEnum> unrecognizedEnums() {
    UnrecognizedEnums.Collector found = new UnrecognizedEnums.Collector();
    collectUnrecognized(found);
    return found.values();
  }

  /**
   * This record, when it has no unrecognized value.
   *
   * @return this record
   * @throws RecordViolationException with one violation per unrecognized value
   */
  @SuppressWarnings("unchecked") // T is the implementing record.
  default T requireRecognizedEnums() {
    UnrecognizedEnums.require(this);
    return (T) this;
  }
}
