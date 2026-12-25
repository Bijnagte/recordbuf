package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.util.List;

/**
 * The checks for what a record received and its schema does not know. Every generated record has
 * them, and they cover the record and the messages in it: enum values, a oneof's discriminator and
 * properties from JSON, and protobuf fields.
 *
 * <p>A record keeps all of these and passes them on, so that a service between a newer sender and a
 * newer receiver loses nothing. The service that owns the schema has no newer one to wait for: it
 * rejects them, as it rejects any other invalid input.
 *
 * <pre>{@code
 * Order order = Order.fromBytes(bytes).requireNoUnknowns();
 * }</pre>
 *
 * <p>An extension of a proto2 message is such a field too, because recordbuf has no API for it.
 *
 * @param <T> the record type
 */
public interface UnknownChecks<T> {

  /**
   * Adds what this record does not know to {@code found}. Generated code implements this; call
   * {@link #unknowns()} instead.
   */
  void collectUnknowns(Unknowns.Collector found);

  /**
   * This record with the values {@code rewriter} adds or removes. Generated code implements this
   * for recordbuf's own use.
   */
  T rewriteUnknowns(Unknowns.Rewriter rewriter);

  /** What the schema does not know, empty when everything was understood. */
  default List<Unknown> unknowns() {
    Unknowns.Collector found = new Unknowns.Collector();
    collectUnknowns(found);
    return found.values();
  }

  /**
   * This record, when everything in it was understood.
   *
   * @return this record
   * @throws RecordViolationException with one violation per {@link Unknown}
   */
  @SuppressWarnings("unchecked") // T is the implementing record.
  default T requireNoUnknowns() {
    Unknowns.require(this);
    return (T) this;
  }

  /**
   * This record without the names from JSON that the schema does not have, of enum constants and
   * oneof members, so that it can be written to the protobuf wire or to Avro. Their fields keep the
   * default they read as. Numbers stay.
   */
  @SuppressWarnings("unchecked") // T is the implementing record.
  default T withoutUnrecognizedNames() {
    return unknowns().stream().anyMatch(Unknowns::isUnrecognizedName)
        ? rewriteUnknowns(Unknowns.Rewriter.WITHOUT_NAMES)
        : (T) this;
  }
}
