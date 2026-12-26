package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import java.util.HashSet;
import java.util.Set;

/**
 * The names of the accessors a record has beside a field's own, such as {@code statusOrDefault}.
 */
final class DerivedNames {

  private DerivedNames() {}

  /** The names of the record's components and accessors. */
  static Set<String> members(Message m) {
    Set<String> names = new HashSet<>();
    for (Field f : m.fields()) {
      names.add(f.javaName());
      FlattenedView view = f.flattened();
      if (view != null) {
        names.addAll(members(view.view()));
      }
    }
    for (Oneof o : m.oneofs()) {
      names.add(o.componentName());
      o.members().forEach(member -> names.add(member.javaName()));
    }
    SealedSourceMapping.addVariantNames(m, names);
    return names;
  }

  /**
   * The field's name with {@code suffix}, and an underscore when a member of the record has that
   * name.
   */
  static String of(Field f, String suffix, Set<String> taken) {
    return of(f.name(), suffix, taken);
  }

  /** As {@link #of(Field, String, Set)}, for the proto name of a field or oneof. */
  static String of(String protoName, String suffix, Set<String> taken) {
    String name = JavaNames.component(protoName) + suffix;
    return taken.contains(name) ? name + "_" : name;
  }
}
