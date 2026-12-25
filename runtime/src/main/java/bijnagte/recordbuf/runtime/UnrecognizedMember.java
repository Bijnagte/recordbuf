package bijnagte.recordbuf.runtime;

import bijnagte.recordbuf.runtime.validation.RecordPath;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The discriminator of a oneof in JSON that names no member the schema has. Only a mapper that
 * keeps unknown values reads one. The oneof is not set, and the member's JSON is kept here.
 *
 * @param path where the oneof is
 * @param value the name as it was received
 * @param members the names the schema has
 * @param json the member's JSON, a Jackson {@code JsonNode}, or null when there was none
 */
public record UnrecognizedMember(
    RecordPath path, String value, List<String> members, @Nullable Object json) implements Unknown {

  @Override
  public String message() {
    return "unknown member \"" + value + "\", expected one of " + String.join(", ", members);
  }

  @Override
  public String toString() {
    return path + " = " + value;
  }
}
