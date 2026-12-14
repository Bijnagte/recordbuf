package bijnagte.recordbuf.avro.wrapper;

import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.util.Objects;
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
 * <p>A subclass's {@code get} reads {@link #recordOrNull()}, which builds a populating wrapper's
 * record, and must never hand out a collection or map the record owns: a reused instance read on
 * the indexed path is asked for {@code get(pos)}, and Avro then clears the collection it received.
 * {@link WrapperValues#copyList} and {@link WrapperValues#copyMap} return fresh copies.
 *
 * <p>{@link #record()} is safe under concurrent callers: the record is built once and every caller
 * gets that instance. Populating a wrapper ({@code put}, a decode, {@link #hold}) is not meant to
 * run concurrently with anything else, as with any Avro record.
 *
 * <p>Equality and hash code are those of the record, so two wrappers of equal records are equal. A
 * wrapper whose record cannot be built (its default record violates the record's constraints) is
 * equal only to itself and hashes by identity.
 *
 * @param <R> the recordbuf record type
 * @param <B> the record's builder type
 */
public abstract class RecordWrapper<R, B> extends SpecificRecordBase {

  /** The built or held record; written under the lock, read without it once set. */
  private volatile @Nullable R record;

  /** The in-progress builder; guarded by {@code this}. */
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
   * @throws NullPointerException when {@code held} is {@code null}
   */
  protected final synchronized void hold(R held) {
    record = Objects.requireNonNull(held, "record");
    builder = null;
  }

  /**
   * The record this wrapper stands for: the held record, the builder's result (built once, however
   * many threads ask), or the default record for a wrapper nothing populated.
   *
   * @return the record, never {@code null}
   */
  public final R record() {
    R held = record;
    if (held != null) {
      return held;
    }
    synchronized (this) {
      held = record;
      if (held == null) {
        B current = builder;
        held = build(current != null ? current : createBuilder());
        record = held;
        builder = null;
      }
      return held;
    }
  }

  /**
   * The record an indexed {@code get} reads, or {@code null} when the wrapper holds no valid record
   * yet. Avro's datum reader asks a wrapper it has just instantiated, and one it is populating, for
   * its fields (to reuse what is there), and the default record of a message with required fields,
   * or a record with only some of them put, is a constraint violation: the wrapper then has nothing
   * to hand over, and {@code null} tells the reader to build anew.
   *
   * <p>The violation is swallowed only here, because a reader's get-then-put is how an incomplete
   * record comes about. It is not lost: the builder stays, so {@link #record()}, which the custom
   * encoder, {@code equals} and the caller use, throws it as soon as the record is needed complete.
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
  protected final synchronized B builder() {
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
  protected final synchronized B decodeBuilder() {
    B fresh = createBuilder();
    builder = fresh;
    record = null;
    return fresh;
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
    if (!(that instanceof RecordWrapper<?, ?> other) || other.getClass() != getClass()) {
      return false;
    }
    R mine = recordOrNull();
    Object theirs = other.recordOrNull();
    return mine != null && mine.equals(theirs);
  }

  @Override
  public int hashCode() {
    R mine = recordOrNull();
    return mine != null ? mine.hashCode() : System.identityHashCode(this);
  }
}
