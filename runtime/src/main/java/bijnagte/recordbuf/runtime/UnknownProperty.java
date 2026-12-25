package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;

/**
 * A JSON property the schema does not have, which the record keeps in its {@code jsonExtras}.
 *
 * @param path where the property is; its last part is the JSON name
 * @param value the JSON name
 */
public record UnknownProperty(RecordPath path, String value) implements Unknown {

  @Override
  public String message() {
    return "unknown property";
  }

  @Override
  public String toString() {
    return path.toString();
  }
}
