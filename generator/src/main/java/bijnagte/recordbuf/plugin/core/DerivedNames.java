package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.RecordMember;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The names of the accessors a record has beside a field's own, such as {@code statusOrDefault}.
 */
final class DerivedNames {

  private DerivedNames() {}

  /** The names of the record's components and accessors, those of oneof members included. */
  static Set<String> members(Message m) {
    Set<String> names = new HashSet<>();
    for (RecordMember member : RecordMember.of(m)) {
      switch (member) {
        case RecordMember.Leaf(_, Field f, _) -> names.add(f.javaName());
        case RecordMember.View(_, Field f, _, _) -> names.add(f.javaName());
        case RecordMember.Choice(_, Oneof o, _) -> {
          names.add(o.componentName());
          o.members().forEach(f -> names.add(f.javaName()));
        }
      }
    }
    SealedSourceMapping.addVariantNames(m, names);
    return names;
  }

  /**
   * The names of the record's JSON properties, those of every oneof member included, but not of the
   * fields of inline members. A name that two of them have is there twice.
   */
  static List<String> properties(Message m) {
    List<String> names = new ArrayList<>();
    for (RecordMember member : RecordMember.of(m)) {
      switch (member) {
        case RecordMember.Leaf(_, Field f, _) -> names.add(f.jsonName());
        case RecordMember.Choice(_, Oneof o, _) -> {
          names.add(o.jsonProperty());
          o.members().forEach(f -> names.add(f.jsonName()));
        }
        case RecordMember.View _ -> {}
      }
    }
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
