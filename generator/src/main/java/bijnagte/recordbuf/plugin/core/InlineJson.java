package bijnagte.recordbuf.plugin.core;

import bijnagte.recordbuf.codegen.source.CommaList;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.InlineMembers;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * The JSON of a oneof with inline members ({@code recordbuf.json_oneof_style}), as far as it is not
 * that of another oneof: what the record knows about the members, and the case that the JSON cannot
 * be made.
 *
 * <p>A record describes each of these oneofs, its own and those of the views it flattens, in a
 * constant. The constants are in its builder, because a record's own static field would have to be
 * a new kind of member for the code model, and the builder needs them too.
 */
final class InlineJson {

  private InlineJson() {}

  /** Whether the JSON of {@code oneof} has the fields of a member beside the discriminator. */
  static boolean isInline(Oneof oneof, boolean micronautSerde) {
    return oneof.inline() != null && unavailable(oneof, micronautSerde) == null;
  }

  /** The inline oneofs in the JSON object of {@code m}: its own and those of its views. */
  static List<Oneof> oneofs(Message m, boolean jackson, boolean micronautSerde) {
    return jackson
        ? allOneofs(m).stream().filter(o -> isInline(o, micronautSerde)).toList()
        : List.of();
  }

  private static List<Oneof> allOneofs(Message m) {
    List<Oneof> out = new ArrayList<>();
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null) {
        out.addAll(allOneofs(flattened.view()));
      }
    }
    out.addAll(m.oneofs());
    return out;
  }

  /** The constant that describes the members of {@code oneof} in the record {@code host}. */
  static RawExpr members(TypeRef.Named host, Oneof oneof) {
    return J.raw("@T0.@N1", host.sub("Builder"), constant(oneof));
  }

  private static String constant(Oneof oneof) {
    return oneof.name().toUpperCase(Locale.ROOT) + "_MEMBERS";
  }

  /** The constants of {@link #members}, for the builder of {@code m}. */
  static List<Component> constants(Message m, boolean jackson, boolean micronautSerde) {
    List<Oneof> inline = oneofs(m, jackson, micronautSerde);
    if (inline.isEmpty()) {
      return List.of();
    }
    Set<String> names = new HashSet<>();
    CompositeJsonSourceMapping.addNames(m, new HashSet<>(), names);
    for (Oneof oneof : inline) {
      oneof.members().stream().filter(oneof::isInline).map(Field::jsonName).forEach(names::remove);
    }
    CommaList own = J.commaList(literals(new TreeSet<>(names)));
    return inline.stream().map(oneof -> constant(oneof, own)).toList();
  }

  private static Component constant(Oneof oneof, CommaList ownNames) {
    RawExpr members =
        J.raw(
            "@T0.members(@S1, @S2, @E3)",
            TypeRefs.INLINE_ONEOF,
            oneof.name(),
            oneof.jsonProperty(),
            ownNames);
    InlineMembers inline = oneof.inline();
    for (Field member : oneof.members()) {
      if (inline == null || !oneof.isInline(member)) {
        members = J.raw("@E0.own(@S1)", members, member.jsonName());
        continue;
      }
      List<Formattable> args = new ArrayList<>();
      args.add(J.stringLiteral(member.jsonName()));
      args.addAll(literals(inline.properties().getOrDefault(member.name(), List.of())));
      members = J.raw("@E0.inline(@E1)", members, J.commaList(args));
    }
    return J.field(TypeRefs.INLINE_ONEOF_MEMBERS, constant(oneof))
        .private_()
        .static_()
        .final_()
        .initializer(members)
        .build();
  }

  private static List<Formattable> literals(Iterable<String> names) {
    List<Formattable> out = new ArrayList<>();
    names.forEach(name -> out.add(J.stringLiteral(name)));
    return out;
  }

  /**
   * What a builder does when {@code oneof} is set: the unknown properties lose those that are of
   * its members.
   */
  static Element forget(Oneof oneof) {
    return J.expr("@N0.removeFrom(this.jsonExtras)", constant(oneof));
  }

  /**
   * The statements that fail because the JSON of a oneof of {@code m} cannot be made, empty when
   * all can.
   */
  static List<Element> requireAvailable(Message m, boolean micronautSerde) {
    return allOneofs(m).stream()
        .map(oneof -> requireAvailable(oneof, micronautSerde))
        .flatMap(List::stream)
        .toList();
  }

  /** As {@link #requireAvailable(Message, boolean)}, for one oneof. */
  static List<Element> requireAvailable(Oneof oneof, boolean micronautSerde) {
    String reason = unavailable(oneof, micronautSerde);
    return reason == null
        ? List.of()
        : List.of(
            J.expr(
                "@T0.unavailable(@S1, @S2)", TypeRefs.INLINE_ONEOF, oneof.iface().fqn(), reason));
  }

  private static @Nullable String unavailable(Oneof oneof, boolean micronautSerde) {
    InlineMembers inline = oneof.inline();
    if (inline == null) {
      return null;
    }
    return micronautSerde
        ? "the records are generated for Micronaut Serialization (micronaut_serde), which cannot read"
            + " it"
        : inline.unavailable();
  }
}
