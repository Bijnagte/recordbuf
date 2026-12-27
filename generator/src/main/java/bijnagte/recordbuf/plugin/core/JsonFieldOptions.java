package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.RecordMember;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Checks the options {@code recordbuf.json_alias} and {@code recordbuf.json_omit_default} of a
 * message with Jackson on.
 */
final class JsonFieldOptions {

  private static final String ALIAS = "recordbuf.json_alias";
  private static final String OMIT = "recordbuf.json_omit_default";

  private JsonFieldOptions() {}

  /**
   * @throws IllegalArgumentException for an option on a field that cannot have it, and for an alias
   *     that another property of the JSON object is read by
   */
  static void check(Message m, String sourceName) {
    String where = sourceName + ": message " + m.name() + ": ";
    for (Field f : m.fields()) {
      if (f.flatten() && !f.jsonAliases().isEmpty()) {
        throw new IllegalArgumentException(
            where
                + ALIAS
                + " is on the flattened field \""
                + f.name()
                + "\", which has no property");
      }
      requireOmittable(f, where);
    }
    for (Oneof oneof : m.oneofs()) {
      for (Field member : oneof.members()) {
        if (member.jsonOmitDefault()) {
          throw new IllegalArgumentException(
              where
                  + OMIT
                  + " is on the oneof member \""
                  + member.name()
                  + "\", whose default says that it is set");
        }
      }
      checkDiscriminator(oneof, where);
    }
    checkProperties(m, where);
  }

  private static void requireOmittable(Field f, String where) {
    if (!f.jsonOmitDefault()) {
      return;
    }
    String reason =
        f.flatten() || (f.isMessage() && !f.isRepeated())
            ? "a message has no default value, and is left out when it is not set"
            : f.constraints() != null && f.constraints().notNull()
                ? "the field is not_null, so JSON without it cannot be read"
                : f.isNullable()
                    ? "the field is left out when it is not set, and its default says that it is"
                    : null;
    if (reason != null) {
      throw new IllegalArgumentException(
          where + OMIT + " is on field \"" + f.name() + "\", but " + reason);
    }
  }

  /** The names of the members and their aliases, which are the values of the discriminator. */
  private static void checkDiscriminator(Oneof oneof, String where) {
    Set<String> values = new HashSet<>();
    oneof.members().forEach(member -> values.add(member.jsonName()));
    for (Field member : oneof.members()) {
      for (String alias : member.jsonAliases()) {
        if (!values.add(alias)) {
          throw clash(where, member, alias);
        }
      }
    }
  }

  private static void checkProperties(Message m, String where) {
    // What each name is read as: the JSON name of a property.
    Map<String, String> properties = new HashMap<>();
    DerivedNames.properties(m).forEach(name -> properties.put(name, name));
    InlineJson.properties(m).forEach(name -> properties.putIfAbsent(name, ""));
    properties.put("jsonExtras", "");
    for (RecordMember member : RecordMember.of(m)) {
      switch (member) {
        case RecordMember.Leaf(_, Field f, _) -> addDefaultName(f, properties);
        case RecordMember.Choice(_, Oneof o, _) ->
            o.members().stream()
                .filter(f -> !o.isInline(f))
                .forEach(f -> addDefaultName(f, properties));
        case RecordMember.View _ -> {}
      }
    }
    for (RecordMember member : RecordMember.of(m)) {
      switch (member) {
        case RecordMember.Leaf(_, Field f, _) -> addAliases(f, properties, where);
        case RecordMember.Choice(_, Oneof o, _) ->
            o.members().stream()
                .filter(f -> !o.isInline(f))
                .forEach(f -> addAliases(f, properties, where));
        case RecordMember.View _ -> {}
      }
    }
  }

  /** A field with another {@code json_name} is still read by its default name. */
  private static void addDefaultName(Field f, Map<String, String> properties) {
    properties.putIfAbsent(JavaNames.camel(f.name()), f.jsonName());
  }

  private static void addAliases(Field f, Map<String, String> properties, String where) {
    Set<String> own = new HashSet<>();
    for (String alias : f.jsonAliases()) {
      boolean isDefaultName =
          alias.equals(JavaNames.camel(f.name())) && !alias.equals(f.jsonName());
      String other = properties.putIfAbsent(alias, f.jsonName());
      if (alias.isEmpty()
          || !own.add(alias)
          || (other != null && !(isDefaultName && other.equals(f.jsonName())))) {
        throw clash(where, f, alias);
      }
    }
  }

  private static IllegalArgumentException clash(String where, Field f, String alias) {
    return new IllegalArgumentException(
        where
            + ALIAS
            + " of field \""
            + f.name()
            + "\" is \""
            + alias
            + "\", "
            + (alias.isEmpty()
                ? "which is no name"
                : "but the JSON object already has something of that name"));
  }
}
