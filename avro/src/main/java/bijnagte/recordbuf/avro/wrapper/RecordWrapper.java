package bijnagte.recordbuf.avro.wrapper;

import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import org.apache.avro.specific.SpecificRecordBase;
import org.jspecify.annotations.Nullable;

/**
 * The base of a generated Avro record wrapper: a {@link SpecificRecordBase} over one recordbuf
 * record, which Avro's specific datum writer and reader treat as a specific record.
 *
 * <p>The wrapper holds the record, or a builder it is being populated through, never both. A
 * wrapper made around a record holds it. A wrapper Avro instantiates by name starts empty, and the
 * first {@link #put} or {@link #decodeBuilder()} gives it a builder. {@link #record()} builds that
 * builder once and drops it, or, for a wrapper nothing populated, builds the default record. A
 * {@link #put} on a holding wrapper starts a builder seeded from the held record, so the other
 * fields survive, and the next {@link #record()} builds a new record.
 *
 * <p>Custom coders are on ({@link #hasCustomCoders()}), so a datum writer or reader whose {@code
 * SpecificData} enables them ({@code setCustomCoders(true)}) calls the subclass's {@code
 * customEncode} and {@code customDecode} and skips the indexed {@link #get} and {@link #put}. A
 * datum reader only does so when its {@code SpecificData} is a subclass: Avro serves a plain {@code
 * SpecificData} with its fast reader, which never calls {@code customDecode} and reads through
 * {@code get} and {@code put}.
 *
 * <p>A subclass's {@code get} must read the {@linkplain #activeBuilder() in-progress builder} when
 * there is one, and otherwise {@link #record()}, and must never hand out a collection or map the
 * record owns: a reused instance read on the indexed path is asked for {@code get(pos)}, and Avro
 * then clears the collection it received. {@link WrapperValues#copyList} and {@link
 * WrapperValues#copyMap} return fresh copies.
 *
 * <p>Equality and hash code are those of the record, so two wrappers of equal records are equal.
 *
 * @param <R> the recordbuf record type
 * @param <B> the record's builder type
 */
public abstract class RecordWrapper<R, B> extends SpecificRecordBase {

  private @Nullable R record;
  private @Nullable B builder;

  /**
   * A new empty builder, which builds the default record.
   *
   * @return the builder
   */
  protected abstract B createBuilder();

  /**
   * A new builder holding the fields of {@code from}.
   *
   * @param from the record to copy
   * @return the builder
   */
  protected abstract B createBuilder(R from);

  /**
   * Builds the record the builder holds.
   *
   * @param builder the builder
   * @return the record
   */
  protected abstract R build(B builder);

  /**
   * Makes this wrapper hold {@code held}, dropping any builder. A generated {@code of(record)}
   * factory calls it.
   *
   * @param held the record to hold
   */
  protected final void hold(R held) {
    record = held;
    builder = null;
  }

  /**
   * The record this wrapper stands for: the held record, the builder's result (built once), or the
   * default record for a wrapper nothing populated.
   *
   * @return the record, never {@code null}
   */
  public final R record() {
    R held = record;
    if (held == null) {
      B current = builder;
      held = build(current != null ? current : createBuilder());
      record = held;
      builder = null;
    }
    return held;
  }

  /**
   * The record an indexed {@code get} reads, or {@code null} when the wrapper holds no valid record
   * yet. Avro's datum reader asks a wrapper it has just instantiated for its fields (to reuse what
   * is there), and the default record of a message with required fields is a constraint violation:
   * the wrapper then has nothing to hand over, and {@code null} tells the reader to build anew.
   *
   * @return the record, or {@code null} when building it violates the record's constraints
   */
  protected final @Nullable R recordOrNull() {
    try {
      return record();
    } catch (RecordViolationException notValidYet) {
      return null;
    }
  }

  /**
   * The builder an indexed {@code put} fills. A holding wrapper gets one seeded from its record, an
   * empty wrapper a new one, and the record is dropped until it is built again.
   *
   * @return the builder, the same one until {@link #record()} builds it
   */
  protected final B builder() {
    B current = builder;
    if (current == null) {
      R held = record;
      current = held != null ? createBuilder(held) : createBuilder();
      builder = current;
      record = null;
    }
    return current;
  }

  /**
   * The builder a {@code customDecode} fills: a new empty one, whatever the wrapper held before, so
   * a reused instance is fully overwritten.
   *
   * @return the new builder
   */
  protected final B decodeBuilder() {
    B fresh = createBuilder();
    builder = fresh;
    record = null;
    return fresh;
  }

  /**
   * The in-progress builder, or {@code null} when the wrapper holds a built record or nothing.
   *
   * @return the builder an indexed {@code get} reads before the record
   */
  protected final @Nullable B activeBuilder() {
    return builder;
  }

  @Override
  protected boolean hasCustomCoders() {
    return true;
  }

  @Override
  public boolean equals(@Nullable Object that) {
    if (that == this) {
      return true;
    }
    return that instanceof RecordWrapper<?, ?> other
        && other.getClass() == getClass()
        && record().equals(other.record());
  }

  @Override
  public int hashCode() {
    return record().hashCode();
  }
}
