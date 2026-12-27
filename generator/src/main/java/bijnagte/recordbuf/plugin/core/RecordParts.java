package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The record of a message with the parts that a sealed message distributes over its interface and
 * its variants, so that {@link SealedSourceMapping} need not find them in the finished record.
 *
 * @param draft the record without its JSON surface
 * @param slots its components, in order
 * @param builder its builder, which {@code draft} nests
 * @param json its JSON surface, or {@code null} when it has none
 */
record RecordParts(
    RecordSpec.Builder draft, List<Slot> slots, ClassSpec builder, @Nullable JsonSurface json) {

  /** The record without its JSON surface. */
  RecordSpec bare() {
    return draft.build();
  }

  /** The record of a message that is not sealed. */
  RecordSpec whole() {
    if (json != null) {
      json.getters().forEach(draft::method);
      draft.method(json.creator());
    }
    return draft.build();
  }

  /**
   * A component of the record.
   *
   * @param field the field it is for, or {@code null} for a oneof or a carrier
   */
  record Slot(Component component, @Nullable Field field) {

    String name() {
      return component.name();
    }

    /** The type its accessor returns, which can be narrower than that of the component. */
    TypeRef type() {
      return field == null ? component.type() : field.type();
    }

    boolean isView() {
      return field != null && field.flattened() != null;
    }
  }

  /** How a record is read from JSON, and what writes the properties that are no component. */
  record JsonSurface(List<Method> getters, Method creator) {}
}
