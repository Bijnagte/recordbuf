package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;

/**
 * The resolved {@code recordbuf.entity} option of a message: it is an Apollo Federation v2 entity
 * keyed by one field.
 *
 * @param field the proto name of the key field: a singular scalar or format field of the message,
 *     or a flattened id view field, whose leaves are then the key
 * @param resolvable {@code false} when the message is a stub for an entity owned by another
 *     subgraph; such a message holds only its key field
 */
@RecordBuilder
public record EntityKey(String field, boolean resolvable) {
  /**
   * Returns a new {@code EntityKeyBuilder} for {@code EntityKey}; set each component on it, then
   * call {@code build()}.
   */
  public static EntityKeyBuilder builder() {
    return EntityKeyBuilder.builder();
  }
}
