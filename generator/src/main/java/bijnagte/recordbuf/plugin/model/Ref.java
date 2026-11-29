package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;

/**
 * The resolved {@code recordbuf.ref} option of a field: the field holds the id (or, when repeated,
 * the ids) of another message.
 *
 * @param target the fully-qualified proto name of the referenced message (no leading dot)
 * @param edge the name of the edge field the relationship adds next to the id field
 * @param key the proto name of the referenced message's key field the ids match: the option's
 *     explicit key, else the target's {@code recordbuf.entity} key, else its {@code id} field
 */
@RecordBuilder
public record Ref(String target, String edge, String key) {
  /**
   * Returns a new {@code RefBuilder} for {@code Ref}; set each component on it, then call {@code
   * build()}.
   */
  public static RefBuilder builder() {
    return RefBuilder.builder();
  }
}
