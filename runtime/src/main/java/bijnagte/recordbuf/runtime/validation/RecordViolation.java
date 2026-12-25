package bijnagte.recordbuf.runtime.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ValidationException;
import jakarta.validation.metadata.ConstraintDescriptor;
import org.jspecify.annotations.Nullable;

/**
 * One field-level violation raised by generated code: a decode failure, a missing or null value, or
 * an unparseable one.
 *
 * <p>It reports what a {@code Validator}'s violation reports, as far as decode can know it: the
 * property path, the interpolated message, the message template naming the constraint, the record
 * class, and the offending value when there is one. There is no record instance yet when decode or
 * construction fails, so {@link #getRootBean()} and {@link #getLeafBean()} are null, and no
 * constraint metadata, so {@link #getConstraintDescriptor()} is null.
 *
 * @param <T> the record type the violation was raised for
 */
public final class RecordViolation<T> implements ConstraintViolation<T> {

  /** The template of {@code jakarta.validation.constraints.NotNull}. */
  public static final String NOT_NULL_TEMPLATE = "{jakarta.validation.constraints.NotNull.message}";

  /** The interpolated default message of {@code NotNull}. */
  public static final String NOT_NULL_MESSAGE = "must not be null";

  /** The template recordbuf uses for a value it could not parse into the field's type. */
  public static final String INVALID_VALUE_TEMPLATE =
      "{bijnagte.recordbuf.validation.InvalidValue.message}";

  /** The template recordbuf uses for a JSON value of the wrong type for its field. */
  public static final String TYPE_MISMATCH_TEMPLATE =
      "{bijnagte.recordbuf.validation.TypeMismatch.message}";

  /** The template recordbuf uses for an enum value the schema has no constant for. */
  public static final String UNRECOGNIZED_ENUM_TEMPLATE =
      "{bijnagte.recordbuf.validation.UnrecognizedEnum.message}";

  /** The template recordbuf uses for a field, property or oneof member the schema does not have. */
  public static final String UNKNOWN_TEMPLATE = "{bijnagte.recordbuf.validation.Unknown.message}";

  private final Class<T> rootBeanClass;
  private final RecordPath propertyPath;
  private final String message;
  private final String messageTemplate;
  private final @Nullable Object invalidValue;

  /**
   * Creates a violation.
   *
   * @param rootBeanClass the record class
   * @param propertyPath the path to the offending field
   * @param message the interpolated message
   * @param messageTemplate the message template naming the constraint
   * @param invalidValue the offending value, or null when the value is missing or null
   */
  public RecordViolation(
      Class<T> rootBeanClass,
      RecordPath propertyPath,
      String message,
      String messageTemplate,
      @Nullable Object invalidValue) {
    this.rootBeanClass = rootBeanClass;
    this.propertyPath = propertyPath;
    this.message = message;
    this.messageTemplate = messageTemplate;
    this.invalidValue = invalidValue;
  }

  @Override
  public String getMessage() {
    return message;
  }

  @Override
  public String getMessageTemplate() {
    return messageTemplate;
  }

  @Override
  public @Nullable T getRootBean() {
    return null;
  }

  @Override
  public Class<T> getRootBeanClass() {
    return rootBeanClass;
  }

  @Override
  public @Nullable Object getLeafBean() {
    return null;
  }

  @Override
  public Object @Nullable [] getExecutableParameters() {
    return null;
  }

  @Override
  public @Nullable Object getExecutableReturnValue() {
    return null;
  }

  @Override
  public RecordPath getPropertyPath() {
    return propertyPath;
  }

  @Override
  public @Nullable Object getInvalidValue() {
    return invalidValue;
  }

  @Override
  public @Nullable ConstraintDescriptor<?> getConstraintDescriptor() {
    return null;
  }

  @Override
  public <U> U unwrap(Class<U> type) {
    if (type.isInstance(this)) {
      return type.cast(this);
    }
    throw new ValidationException("a RecordViolation cannot be unwrapped to " + type.getName());
  }

  @Override
  public String toString() {
    String path = propertyPath.toString();
    return (path.isEmpty() ? "" : path + ": ") + message;
  }
}
