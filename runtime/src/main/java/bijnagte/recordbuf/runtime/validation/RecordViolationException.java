package bijnagte.recordbuf.runtime.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.Collections;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The {@link ConstraintViolationException} generated code throws when decode, the builder or the
 * record constructor finds violations.
 *
 * <p>It is a plain {@code ConstraintViolationException} to any handler: catch that type to treat
 * decode failures and {@code Validator} results the same way. It adds only whether the violation
 * list was cut off at {@link ViolationCollector#MAX_VIOLATIONS}, and it carries no stack trace.
 */
public final class RecordViolationException extends ConstraintViolationException {

  private static final long serialVersionUID = 1L;

  private final transient Class<?> recordClass;
  private final transient Set<ConstraintViolation<?>> ordered;
  private final int total;
  private transient @Nullable String message;

  RecordViolationException(
      Class<?> recordClass, Set<ConstraintViolation<?>> violations, int total) {
    // The message is built on demand: decode creates one of these per bad value and nests it, so
    // most are never printed.
    super(null, violations);
    this.recordClass = recordClass;
    // The superclass copies into a HashSet; keep the field order the violations were found in.
    this.ordered = Collections.unmodifiableSet(violations);
    this.total = total;
  }

  /**
   * Records no stack trace. A field violation describes the input, not a fault in the program, and
   * decode raises one per bad value of a hostile message: without the trace each costs a few
   * objects instead of a captured stack.
   */
  @Override
  public synchronized Throwable fillInStackTrace() {
    return this;
  }

  @Override
  public String getMessage() {
    String m = message;
    if (m == null) {
      m = message(recordClass, ordered, total);
      message = m;
    }
    return m;
  }

  /** The violations, in the order they were found. */
  @Override
  public Set<ConstraintViolation<?>> getConstraintViolations() {
    return ordered;
  }

  /** The record type the violations were raised for. */
  public Class<?> recordClass() {
    return recordClass;
  }

  /** How many violations were found, including any beyond the reported maximum. */
  public int totalViolations() {
    return total;
  }

  /** Whether more violations were found than this exception reports. */
  public boolean truncated() {
    return total > ordered.size();
  }

  private static String message(
      Class<?> recordClass, Set<? extends ConstraintViolation<?>> violations, int total) {
    StringBuilder sb = new StringBuilder();
    sb.append(total)
        .append(total == 1 ? " constraint violation on " : " constraint violations on ")
        .append(recordClass.getSimpleName());
    if (total > violations.size()) {
      sb.append(" (first ").append(violations.size()).append(" reported)");
    }
    String sep = ": ";
    for (ConstraintViolation<?> v : violations) {
      sb.append(sep).append(v);
      sep = "; ";
    }
    return sb.toString();
  }
}
