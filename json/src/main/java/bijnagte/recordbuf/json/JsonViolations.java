package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.ProtobufEnum;
import bijnagte.recordbuf.runtime.UnrecognizedEnum;
import bijnagte.recordbuf.runtime.validation.RecordPath;
import bijnagte.recordbuf.runtime.validation.RecordViolation;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import bijnagte.recordbuf.runtime.validation.ViolationCollector;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Turns a failed Jackson read of a generated record into the same {@code
 * jakarta.validation.ConstraintViolationException} that wire decode and the record constructor
 * throw, so one handler can answer every bad request.
 *
 * <p>Two failures translate. A record's constructor or JSON creator rejecting a value (a missing
 * {@code not_null} field, an explicit null on one) arrives as a {@code ValueInstantiationException}
 * whose cause carries the violations: they are re-reported under the JSON path to that record. A
 * value Jackson could not bind (a string where a number belongs, an unparseable UUID or timestamp)
 * becomes one violation on its JSON path. Jackson stops at the first failure, so a JSON read
 * reports one failure, where wire decode collects them all.
 *
 * <p>Paths use JSON property names, the names the producer sent: {@code history[1].at}, {@code
 * byId[k].at}. A malformed document (a syntax error, truncated input) does not translate: it is not
 * a field-level failure.
 *
 * <pre>{@code
 * try {
 *   return mapper.readValue(body, Pet.class);
 * } catch (JacksonException e) {
 *   throw JsonViolations.translate(e);
 * }
 * }</pre>
 */
public final class JsonViolations {

  private JsonViolations() {}

  /**
   * The violations a failed read stands for, or {@code e} itself when it is not a field-level
   * failure.
   */
  public static RuntimeException translate(JacksonException e) {
    RecordViolationException violations = from(e);
    return violations != null ? violations : e;
  }

  /**
   * The violations a failed read stands for, or null when it is not a field-level failure (a syntax
   * error, or a failure with no path into the document).
   */
  public static @Nullable RecordViolationException from(JacksonException e) {
    List<JacksonException.Reference> refs = e.getPath();
    RecordViolationException nested = violationCause(e);
    if (nested != null) {
      Class<?> root = refs.isEmpty() ? nested.recordClass() : rootClass(refs);
      return ViolationCollector.relocated(null, root, nested, prefix(refs)).toException();
    }
    if (refs.isEmpty() || !(e instanceof DatabindException)) {
      return null;
    }
    if (e instanceof InvalidFormatException f && isUnrecognizedEnum(f)) {
      return ViolationCollector.add(
              null,
              rootClass(refs),
              prefix(refs).apply(RecordPath.root()),
              UnrecognizedEnum.message(f.getValue(), f.getTargetType()),
              RecordViolation.UNRECOGNIZED_ENUM_TEMPLATE,
              f.getValue())
          .toException();
    }
    boolean mismatch = e instanceof MismatchedInputException;
    Throwable cause = e.getCause();
    String detail =
        mismatch || cause == null || cause.getMessage() == null
            ? e.getOriginalMessage()
            : cause.getMessage();
    Object value = e instanceof InvalidFormatException f ? f.getValue() : null;
    return ViolationCollector.add(
            null,
            rootClass(refs),
            prefix(refs).apply(RecordPath.root()),
            mismatch ? "type mismatch: " + detail : "invalid value: " + detail,
            mismatch
                ? RecordViolation.TYPE_MISMATCH_TEMPLATE
                : RecordViolation.INVALID_VALUE_TEMPLATE,
            value)
        .toException();
  }

  /** Whether the value is a name or number that no constant of the enum has. */
  private static boolean isUnrecognizedEnum(InvalidFormatException e) {
    Class<?> type = e.getTargetType();
    if (type == null || !type.isEnum()) {
      return false;
    }
    Object value = e.getValue();
    for (Object constant : type.getEnumConstants()) {
      if (((Enum<?>) constant).name().equals(value)
          || (constant instanceof ProtobufEnum known
              && value instanceof Integer number
              && known.getNumber() == number)) {
        return false; // Known, but a setting of the mapper rejects it.
      }
    }
    return value instanceof String || value instanceof Integer;
  }

  private static @Nullable RecordViolationException violationCause(Throwable e) {
    for (Throwable c = e; c != null; c = c.getCause()) {
      if (c instanceof RecordViolationException v) {
        return v;
      }
    }
    return null;
  }

  /** The class of the outermost object the path starts from: the record that was being read. */
  private static Class<?> rootClass(List<JacksonException.Reference> refs) {
    Object from = refs.get(0).from();
    if (from instanceof Class<?> c) {
      return c;
    }
    return from == null ? Object.class : from.getClass();
  }

  /**
   * Rewrites a path relative to the failing value into one from the document root, applying the
   * references innermost first: a property, a list element (whose index belongs to the property
   * before it) or a map entry (whose key does).
   */
  private static UnaryOperator<RecordPath> prefix(List<JacksonException.Reference> refs) {
    return inner -> {
      RecordPath path = inner;
      for (int i = refs.size() - 1; i >= 0; i--) {
        JacksonException.Reference ref = refs.get(i);
        String name = ref.getPropertyName();
        boolean element = ref.getIndex() >= 0 || ref.from() instanceof Map;
        if (element && i > 0) {
          String owner = refs.get(i - 1).getPropertyName();
          String property = owner == null ? "" : owner;
          path =
              ref.getIndex() >= 0
                  ? path.underIndex(property, ref.getIndex())
                  : path.underKey(property, name == null ? "" : name);
          i--;
        } else if (name != null) {
          path = path.under(name);
        }
      }
      return path;
    };
  }
}
