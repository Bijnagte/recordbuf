package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * An enum value a record received that its schema has no constant for: usually one that a newer
 * schema added.
 *
 * @param path where the value is, from the record that was asked: {@code items[2].status}. A
 *     repeated enum field leaves such values out, so its path has no index
 * @param value the value as it was received: its number as an {@code Integer}, or its name in JSON
 *     as a {@code String}
 * @param type the enum the schema has for the field
 */
public record UnrecognizedEnum(RecordPath path, Object value, Class<? extends Enum<?>> type)
    implements Unknown {

  /** How many constants a message lists. */
  private static final int MAX_LISTED = 20;

  @Override
  public String message() {
    return message(value, type);
  }

  /** {@link #message()} for a value that is not in a record, as JSON that could not be read. */
  public static String message(Object value, Class<?> type) {
    Object[] constants = type.getEnumConstants();
    String shown = value instanceof String text ? '"' + text + '"' : String.valueOf(value);
    if (constants == null) {
      return "unknown value " + shown;
    }
    String expected =
        Arrays.stream(constants)
            .limit(MAX_LISTED)
            .map(c -> ((Enum<?>) c).name())
            .collect(Collectors.joining(", "));
    return "unknown value "
        + shown
        + ", expected one of "
        + expected
        + (constants.length > MAX_LISTED ? ", …" : "");
  }

  @Override
  public String toString() {
    return path + " = " + value;
  }
}
