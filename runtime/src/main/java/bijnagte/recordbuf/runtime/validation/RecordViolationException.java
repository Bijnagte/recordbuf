package bijnagte.recordbuf.runtime.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.util.Collections;
import java.util.Set;

/**
 * The {@link ConstraintViolationException} generated code throws when decode, the builder or the
 * record constructor finds violations.
 *
 * <p>It is a plain {@code ConstraintViolationException} to any handler: catch that type to treat
 * decode failures and {@code Validator} results the same way. It adds only whether the violation
 * list was cut off at {@link ViolationCollector#MAX_VIOLATIONS}.
 */
public final class RecordViolationException extends ConstraintViolationException {

  private static final long serialVersionUID = 1L;

  private final transient Class<?> recordClass;
  private final transient Set<ConstraintViolation<?>> ordered;
  private final int total;

  RecordViolationException(
      Class<?> recordClass, Set<ConstraintViolation<?>> violations, int total) {
    super(message(recordClass, violations, total), violations);
    this.recordClass = recordClass;
    // The superclass copies into a HashSet; keep the field order the violations were found in.
    this.ordered = Collections.unmodifiableSet(violations);
    this.total = total;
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
