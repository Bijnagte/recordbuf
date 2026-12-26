package bijnagte.recordbuf.plugin.model;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The {@code recordbuf.sealed} option of a message, as declared.
 *
 * @param oneof the proto name of the oneof that seals the message, empty when the option has none
 * @param otherName the name of the record for no known member, or {@code null} for the default
 * @param names the names of the records of members, by the member's proto name
 */
public record SealedDeclaration(
    String oneof, @Nullable String otherName, Map<String, String> names) {

  public SealedDeclaration {
    names = Map.copyOf(names);
  }
}
