package bijnagte.recordbuf.runtime.validation;

import bijnagte.recordbuf.runtime.format.Format;
import jakarta.validation.ConstraintViolation;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Gathers the violations of one decode or construction, then throws them together.
 *
 * <p>Generated code holds a {@code @Nullable ViolationCollector} that starts null and passes it
 * through the static {@code add} methods, which create the collector on the first violation. Valid
 * input therefore allocates nothing. The collector keeps at most {@link #MAX_VIOLATIONS} violations
 * and only counts the rest, so a hostile message with many bad fields cannot grow it without bound.
 *
 * <pre>{@code
 * ViolationCollector v = null;
 * if (name == null) v = ViolationCollector.notNull(v, Pet.class, "name");
 * ViolationCollector.throwIfAny(v);
 * }</pre>
 */
public final class ViolationCollector {

  /** The most violations one exception reports; further violations are only counted. */
  public static final int MAX_VIOLATIONS = 100;

  private final Class<?> recordClass;
  private final Set<ConstraintViolation<?>> violations = new LinkedHashSet<>();
  private int total;
  // Per repeated property, how many elements failed and so never reached the list.
  private @Nullable Map<String, Integer> failedElements;

  private ViolationCollector(Class<?> recordClass) {
    this.recordClass = recordClass;
  }

  /**
   * Records a violation, creating the collector when {@code collector} is null.
   *
   * @param collector the collector so far, or null before the first violation
   * @param recordClass the record class the violation belongs to
   * @param path the path to the offending field
   * @param message the interpolated message
   * @param messageTemplate the message template naming the constraint
   * @param invalidValue the offending value, or null when it is missing or null
   * @return the collector, never null
   */
  public static <T> ViolationCollector add(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      RecordPath path,
      String message,
      String messageTemplate,
      @Nullable Object invalidValue) {
    ViolationCollector c = collector != null ? collector : new ViolationCollector(recordClass);
    if (c.violations.size() >= MAX_VIOLATIONS) {
      c.total++;
      return c;
    }
    c.accept(new RecordViolation<>(recordClass, path, message, messageTemplate, invalidValue));
    return c;
  }

  /**
   * Counts {@code count} violations that are not reported, for a caller that stopped making them at
   * {@link #MAX_VIOLATIONS}.
   *
   * @return the collector, null only when {@code collector} was null and {@code count} is 0
   */
  public static @Nullable ViolationCollector unreported(
      @Nullable ViolationCollector collector, Class<?> recordClass, int count) {
    if (count == 0) {
      return collector;
    }
    ViolationCollector c = collector != null ? collector : new ViolationCollector(recordClass);
    c.total += count;
    return c;
  }

  /** Records that {@code property} is null or missing; see {@link #add}. */
  public static <T> ViolationCollector notNull(
      @Nullable ViolationCollector collector, Class<T> recordClass, String property) {
    return add(
        collector,
        recordClass,
        RecordPath.property(property),
        RecordViolation.NOT_NULL_MESSAGE,
        RecordViolation.NOT_NULL_TEMPLATE,
        null);
  }

  /**
   * Records that {@code property} is null when {@code value} is null; otherwise returns {@code
   * collector} unchanged. The one-statement form generated constructors and creators use for each
   * non-nullable component.
   *
   * @return the collector, null only when {@code collector} was null and {@code value} is not
   */
  public static <T> @Nullable ViolationCollector checkNotNull(
      @Nullable ViolationCollector collector,
      @Nullable Object value,
      Class<T> recordClass,
      String property) {
    return value != null ? collector : notNull(collector, recordClass, property);
  }

  /**
   * Records that {@code property} holds a value that could not be parsed into its type; see {@link
   * #add}.
   *
   * @param cause the parse failure, whose message becomes the violation's detail
   */
  public static <T> ViolationCollector invalidValue(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      String property,
      @Nullable Object invalidValue,
      Throwable cause) {
    String detail = cause.getMessage();
    return add(
        collector,
        recordClass,
        RecordPath.property(property),
        detail == null || detail.isEmpty() ? "invalid value" : "invalid value: " + detail,
        RecordViolation.INVALID_VALUE_TEMPLATE,
        invalidValue);
  }

  /**
   * Records the violations of a nested message under {@code property}, re-rooting them at this
   * record; see {@link #add}.
   */
  public static <T> ViolationCollector nested(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      String property,
      RecordViolationException nested) {
    return nestedAt(collector, recordClass, nested, PathPrefix.property(property));
  }

  /** Records the violations of element {@code index} of the list {@code property}. */
  public static <T> ViolationCollector nestedIndex(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      String property,
      int index,
      RecordViolationException nested) {
    return nestedAt(collector, recordClass, nested, PathPrefix.index(property, index));
  }

  /**
   * Records the violations of an element of the repeated {@code property} that failed to decode, at
   * its wire position: {@code decoded} elements reached the list before it, plus every earlier
   * element of the property that also failed.
   */
  public static <T> ViolationCollector nestedElement(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      String property,
      int decoded,
      RecordViolationException nested) {
    ViolationCollector c = collector != null ? collector : new ViolationCollector(recordClass);
    Map<String, Integer> failed = c.failedElements;
    if (failed == null) {
      failed = new HashMap<>();
      c.failedElements = failed;
    }
    int earlier = failed.getOrDefault(property, 0);
    failed.put(property, earlier + 1);
    return nestedAt(c, recordClass, nested, PathPrefix.index(property, decoded + earlier));
  }

  /**
   * Records the violations of {@code nested} re-rooted at {@code recordClass}, each path rewritten
   * by {@code prefix}: for a surface (JSON) that knows where in the document the nested record sat.
   */
  public static <T> ViolationCollector relocated(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      RecordViolationException nested,
      UnaryOperator<RecordPath> prefix) {
    return nestedAt(collector, recordClass, nested, prefix::apply);
  }

  /** Records the violations of the entry {@code key} of the map {@code property}. */
  public static <T> ViolationCollector nestedKey(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      String property,
      Object key,
      RecordViolationException nested) {
    return nestedAt(collector, recordClass, nested, PathPrefix.key(property, key));
  }

  /**
   * The violations of a map entry's value under the entry's {@code key}, for an entry decoder,
   * which does not know the map property: {@link #nested} puts that in front, so {@code at} becomes
   * {@code [k].at} here and {@code byId[k].at} in the message that holds the map.
   */
  public static RecordViolationException entryViolation(
      Class<?> entryClass, Object key, RecordViolationException value) {
    return nestedKey(null, entryClass, "", key, value).toException();
  }

  private static <T> ViolationCollector nestedAt(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      RecordViolationException nested,
      PathPrefix prefix) {
    ViolationCollector c = collector != null ? collector : new ViolationCollector(recordClass);
    int reported = 0;
    for (ConstraintViolation<?> v : nested.getConstraintViolations()) {
      if (c.violations.size() >= MAX_VIOLATIONS) {
        // Full: the rest are only counted, so build nothing for them.
        break;
      }
      RecordPath inner =
          v.getPropertyPath() instanceof RecordPath rp
              ? rp
              : RecordPath.property(v.getPropertyPath().toString());
      c.accept(
          new RecordViolation<>(
              recordClass,
              prefix.apply(inner),
              v.getMessage(),
              v.getMessageTemplate(),
              v.getInvalidValue()));
      reported++;
    }
    // Violations the nested exception only counted still count here.
    c.total += nested.totalViolations() - reported;
    return c;
  }

  /**
   * Records the violations of {@code violations} as they are, re-rooted at {@code recordClass}: for
   * a violation raised for this record by a helper or by its constructor during decode. A not-null
   * violation on a property the collector already reports under is not re-reported: the property's
   * null is the same failure its nested violations report.
   */
  public static <T> ViolationCollector merge(
      @Nullable ViolationCollector collector,
      Class<T> recordClass,
      RecordViolationException violations) {
    return nestedAt(collector, recordClass, violations, inner -> inner);
  }

  /**
   * Parses {@code raw} with {@code format}, reporting a failure as one violation on the empty path:
   * the decode arm that called it nests the violation under its field, as it does a nested
   * message's.
   *
   * @throws RecordViolationException when the format cannot parse {@code raw}
   */
  public static <V> V parse(Format<V> format, String raw) {
    try {
      return format.parse(raw);
    } catch (RuntimeException e) {
      String detail = e.getMessage();
      throw add(
              null,
              format.type(),
              RecordPath.root(),
              detail == null || detail.isEmpty() ? "invalid value" : "invalid value: " + detail,
              RecordViolation.INVALID_VALUE_TEMPLATE,
              raw)
          .toException();
    }
  }

  /**
   * The decoded record, unless violations were collected: then they are thrown together.
   *
   * @param collector the decode's violations, or null when there were none
   * @param value the constructed record, null only when its constructor reported violations
   * @throws RecordViolationException when {@code collector} is non-null
   */
  public static <V> V result(@Nullable ViolationCollector collector, @Nullable V value) {
    throwIfAny(collector);
    if (value == null) {
      throw new IllegalStateException("no record and no violations");
    }
    return value;
  }

  /**
   * Throws the collected violations, if any.
   *
   * @param collector the collector, or null when no violation was recorded
   * @throws RecordViolationException when {@code collector} is non-null
   */
  public static void throwIfAny(@Nullable ViolationCollector collector) {
    if (collector != null) {
      throw collector.toException();
    }
  }

  /** The exception carrying the collected violations. */
  public RecordViolationException toException() {
    return new RecordViolationException(recordClass, new LinkedHashSet<>(violations), total);
  }

  private void accept(ConstraintViolation<?> violation) {
    if (redundantNull(violation)) {
      return;
    }
    total++;
    if (violations.size() < MAX_VIOLATIONS) {
      violations.add(violation);
    }
  }

  /**
   * Whether {@code violation} is a not-null violation on a property this collector already reports
   * under ({@code property.…}). During decode that means the property's own value failed to decode,
   * so the property sits null and its failure is fully reported by the nested violations; the
   * constructor's null for the same property is the same failure and is neither recorded nor
   * counted.
   */
  private boolean redundantNull(ConstraintViolation<?> violation) {
    if (!RecordViolation.NOT_NULL_TEMPLATE.equals(violation.getMessageTemplate())) {
      return false;
    }
    String property = violation.getPropertyPath().toString();
    for (ConstraintViolation<?> recorded : violations) {
      if (recorded.getPropertyPath().toString().startsWith(property + ".")) {
        return true;
      }
    }
    return false;
  }

  /** Where a nested message's violations attach in the parent's path. */
  private interface PathPrefix {
    RecordPath apply(RecordPath inner);

    static PathPrefix property(String name) {
      return inner -> inner.under(name);
    }

    static PathPrefix index(String name, int index) {
      return inner -> inner.underIndex(name, index);
    }

    static PathPrefix key(String name, Object key) {
      return inner -> inner.underKey(name, key);
    }
  }
}
