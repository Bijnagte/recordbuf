package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;
import java.util.List;

/**
 * The discriminator of a oneof in JSON that names no member the schema has. Only a mapper that
 * keeps unknown values reads one. The oneof is not set, and the JSON of the member itself is with
 * the record's other unknown properties.
 *
 * @param path where the oneof is
 * @param value the name as it was received
 * @param members the names the schema has
 */
public record UnrecognizedMember(RecordPath path, String value, List<String> members)
    implements Unknown {

  @Override
  public String message() {
    return "unknown member \"" + value + "\", expected one of " + String.join(", ", members);
  }

  @Override
  public String toString() {
    return path + " = " + value;
  }
}
