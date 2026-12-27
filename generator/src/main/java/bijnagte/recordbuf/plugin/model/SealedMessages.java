package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Sealing.Variant;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Descriptors.OneofDescriptor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.SourceVersion;
import org.jspecify.annotations.Nullable;

/**
 * The messages with {@code recordbuf.sealed}: it finds the oneof that seals each, names the records
 * of its members and records the result as {@link Message#sealing()}. It fails with one error that
 * lists every conflict.
 */
public final class SealedMessages {

  private static final String OPTION = "(recordbuf.sealed)";

  private final FileTable table;
  private final Views views;
  private final Set<String> conflicts = new LinkedHashSet<>();

  /** The records of the run, by qualified name in lower case, with the message each is for. */
  private final Map<String, String> records = new HashMap<>();

  private SealedMessages(FileTable table, Views views) {
    this.table = table;
    this.views = views;
  }

  /**
   * The models of the generated files with {@link Message#sealing()} set, and with the JSON style
   * of each flattened oneof as the message that flattens it has it.
   *
   * @param models the models after {@link Views#apply}, by file name
   * @throws IllegalStateException listing every conflict, when there is one
   */
  public static Map<String, ProtoFile> apply(
      FileTable table, Views views, Map<String, ProtoFile> models) {
    SealedMessages sealed = new SealedMessages(table, views);
    models.values().forEach(sealed::claimViewInterfaces);
    Map<String, ProtoFile> out = new LinkedHashMap<>();
    models.forEach((name, file) -> out.put(name, sealed.apply(file)));
    if (!sealed.conflicts.isEmpty()) {
      throw new IllegalStateException(
          "sealed messages ("
              + OPTION
              + ") have conflicts:\n  - "
              + String.join("\n  - ", sealed.conflicts));
    }
    return out;
  }

  /**
   * The oneof that {@code m}'s own option names, which can be that of a view {@code m} requires, or
   * {@code null} when there is no option or no such oneof.
   */
  static @Nullable OneofDescriptor sealingOneof(Descriptor m) {
    SealedDeclaration declared = ProtoOptions.sealed(m.toProto().getOptions());
    return declared == null ? null : find(m, declared.oneof(), new HashSet<>());
  }

  private static @Nullable OneofDescriptor find(Descriptor m, String oneof, Set<String> seen) {
    if (!seen.add(m.getFullName())) {
      return null;
    }
    for (OneofDescriptor own : m.getRealOneofs()) {
      if (own.getName().equals(oneof)) {
        return own;
      }
    }
    for (FieldDescriptor f : m.getFields()) {
      if (isRequiredView(f)) {
        OneofDescriptor found = find(f.getMessageType(), oneof, seen);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  private static boolean isRequiredView(FieldDescriptor f) {
    return f.getJavaType() == FieldDescriptor.JavaType.MESSAGE
        && ProtoOptions.flatten(f.toProto().getOptions())
        && !ProtoOptions.flattenNullable(f.toProto().getOptions());
  }

  private void claimViewInterfaces(ProtoFile file) {
    file.messages().forEach(this::claimViewInterfaces);
  }

  private void claimViewInterfaces(Message m) {
    if (m.viewInterface() != null) {
      records.put(
          m.viewInterface().fqn().toLowerCase(Locale.ROOT), "the view interface of " + m.name());
    }
    m.nestedMessages().forEach(this::claimViewInterfaces);
  }

  private ProtoFile apply(ProtoFile file) {
    List<Descriptor> linked =
        table.link(Objects.requireNonNull(table.byName(file.fileName()))).getMessageTypes();
    return ProtoFileBuilder.builder(file).messages(apply(file.messages(), linked, null)).build();
  }

  private List<Message> apply(
      List<Message> messages, List<Descriptor> linked, @Nullable Message parent) {
    Map<String, Descriptor> byName = new HashMap<>();
    linked.forEach(d -> byName.put(d.getName(), d));
    return messages.stream()
        .map(m -> apply(m, Objects.requireNonNull(byName.get(m.name()), m.name()), parent))
        .toList();
  }

  private Message apply(Message m, Descriptor linked, @Nullable Message parent) {
    Message styled =
        MessageBuilder.builder(m)
            .fields(m.fields().stream().map(f -> styled(f, linked)).toList())
            .nestedMessages(apply(m.nestedMessages(), linked.getNestedTypes(), m))
            .build();
    return m.sealed() == null
        ? styled
        : MessageBuilder.builder(styled)
            .sealing(sealing(styled, m.sealed(), linked, parent))
            .build();
  }

  /**
   * {@code f} with the JSON style of each oneof of the view it flattens as {@code object} has it: a
   * oneof that seals its view is inline in the JSON of the view, but in that of another message
   * only when that is sealed by it too, or the oneof says so.
   */
  private Field styled(Field f, Descriptor object) {
    FlattenedView flattened = f.flattened();
    if (flattened == null || !hasSealed(flattened.view())) {
      return f;
    }
    Descriptor view = Objects.requireNonNull(descriptor(Objects.requireNonNull(f.flattenTarget())));
    Message message =
        MessageBuilder.builder(flattened.view())
            .fields(flattened.view().fields().stream().map(leaf -> styled(leaf, object)).toList())
            .oneofs(
                flattened.view().oneofs().stream()
                    .map(oneof ->
                        OneofBuilder.builder(oneof)
                            .inline(InlineOneofs.members(named(view, oneof), object, table))
                            .build())
                    .toList())
            .build();
    return FieldBuilder.builder(f)
        .flattened(new FlattenedView(message, flattened.required()))
        .build();
  }

  private static boolean hasSealed(Message view) {
    return view.sealed() != null
        || view.fields().stream()
            .map(Field::flattened)
            .anyMatch(inner -> inner != null && hasSealed(inner.view()));
  }

  private @Nullable Descriptor descriptor(String protoFqn) {
    String file = table.fileNameOf(protoFqn);
    if (file == null) {
      return null;
    }
    List<Descriptor> scope = new ArrayList<>();
    scope.addAll(table.link(Objects.requireNonNull(table.byName(file))).getMessageTypes());
    for (int i = 0; i < scope.size(); i++) {
      if (scope.get(i).getFullName().equals(protoFqn)) {
        return scope.get(i);
      }
      scope.addAll(scope.get(i).getNestedTypes());
    }
    return null;
  }

  private static OneofDescriptor named(Descriptor m, Oneof oneof) {
    return m.getRealOneofs().stream()
        .filter(o -> o.getName().equals(oneof.name()))
        .findFirst()
        .orElseThrow();
  }

  // --- one sealed message ---

  /** A oneof found in a message or in the views it requires. */
  private record Found(Oneof oneof, @Nullable Field via) {}

  private @Nullable Sealing sealing(
      Message m, SealedDeclaration declared, Descriptor linked, @Nullable Message parent) {
    String where = "message " + linked.getFullName();
    Found found = find(m, declared.oneof());
    if (found == null) {
      conflicts.add(
          where
              + " has no oneof \""
              + declared.oneof()
              + "\", and requires no view that has it; name one with "
              + OPTION
              + " = {oneof: \"...\"}");
      return null;
    }
    Field via = found.via();
    FlattenedView view = via == null ? null : via.flattened();
    SealedDeclaration viewSealed = view == null ? null : view.view().sealed();
    if (view != null && (viewSealed == null || !viewSealed.oneof().equals(declared.oneof()))) {
      conflicts.add(
          where
              + " is sealed by oneof \""
              + declared.oneof()
              + "\" of its view "
              + view.view().name()
              + ", which is not; add "
              + OPTION
              + " = {oneof: \""
              + declared.oneof()
              + "\"} to the view");
      return null;
    }
    for (String member : declared.names().keySet()) {
      if (found.oneof().members().stream().noneMatch(f -> f.name().equals(member))) {
        conflicts.add(
            where + " names the record of \"" + member + "\", which is no member of the oneof");
      }
    }
    List<Variant> variants = new ArrayList<>();
    for (Field member : found.oneof().members()) {
      Message message =
          member.shape() instanceof FieldShape.Message(String fqn) ? member(fqn) : null;
      variants.add(
          new Variant(
              variant(m.type(), declared, member),
              member,
              message,
              accessor(member, message),
              view == null
                  ? null
                  : variant(view.view().type(), Objects.requireNonNull(viewSealed), member)));
    }
    variants.add(
        new Variant(
            variant(m.type(), declared, null),
            null,
            null,
            "",
            view == null
                ? null
                : variant(view.view().type(), Objects.requireNonNull(viewSealed), null)));
    Set<String> nested = nestedNames(m);
    variants.forEach(v -> claimRecord(v.type(), where, parent, nested));
    variants.forEach(v -> checkAccessors(m, found.oneof(), v, where));
    return new Sealing(found.oneof(), via, variants);
  }

  /** The model of a member's message, with its oneofs as in the JSON of that message. */
  private Message member(String fqn) {
    Message m = views.member(fqn);
    Descriptor linked = Objects.requireNonNull(descriptor(fqn), fqn);
    return MessageBuilder.builder(m)
        .fields(m.fields().stream().map(f -> styled(f, linked)).toList())
        .build();
  }

  private static @Nullable Found find(Message m, String name) {
    for (Oneof oneof : m.oneofs()) {
      if (oneof.name().equals(name)) {
        return new Found(oneof, null);
      }
    }
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      Found inner =
          flattened == null || !flattened.required() ? null : find(flattened.view(), name);
      if (inner != null) {
        return new Found(inner.oneof(), f);
      }
    }
    return null;
  }

  /**
   * The type of the record that the sealed message {@code m} has for {@code member}, or for no
   * known member when that is null.
   */
  public static TypeRef.Named variantType(Message m, @Nullable Field member) {
    return variant(m.type(), Objects.requireNonNull(m.sealed(), m.name()), member);
  }

  /** The type of the record of {@code member}, or of no known member when that is null. */
  private static TypeRef.Named variant(
      TypeRef.Named message, SealedDeclaration declared, @Nullable Field member) {
    String name =
        member == null ? declared.otherName() : declared.names().getOrDefault(member.name(), null);
    if (name == null) {
      String kind = member == null ? "Other" : JavaNames.cap(JavaNames.camel(member.name()));
      name = kind + message.shortName();
    }
    return new TypeRef.Named(message.pkg(), message.enclosing(), name, List.of());
  }

  /**
   * The name of the accessor of the member's value. A field of the member's message that has the
   * member's own name keeps it, because in JSON that name is the field's.
   */
  private static String accessor(Field member, @Nullable Message message) {
    return message != null && leaves(message).containsKey(member.javaName())
        ? member.javaName() + "Value"
        : member.javaName();
  }

  /** The simple names of the types that the interface of {@code m} nests. */
  private static Set<String> nestedNames(Message m) {
    Set<String> names =
        new HashSet<>(List.of("Builder", "Interop", m.type().shortName() + "Codec"));
    m.nestedMessages().forEach(n -> names.add(n.type().shortName()));
    m.nestedEnums().forEach(e -> names.add(JavaNames.cap(e.name())));
    m.oneofs().forEach(o -> names.add(o.ifaceName()));
    m.fields().stream()
        .filter(Field::isMap)
        .forEach(f -> names.add(JavaNames.cap(JavaNames.camel(f.name())) + "Entry"));
    return names;
  }

  private void claimRecord(
      TypeRef.Named type, String where, @Nullable Message parent, Set<String> nested) {
    String name = type.shortName();
    String record = where + " needs a record " + type.fqn();
    if (!SourceVersion.isIdentifier(name) || SourceVersion.isKeyword(name)) {
      conflicts.add(record + ", which is no valid Java name; set another with " + OPTION);
      return;
    }
    // Also when only the case differs: the two files are one on Windows and macOS.
    String other = records.putIfAbsent(type.fqn().toLowerCase(Locale.ROOT), where);
    boolean isOneof =
        parent != null && parent.oneofs().stream().anyMatch(o -> o.ifaceName().equals(name));
    if (other == null && nested.contains(name)) {
      // The record inherits the nested types, so in it the name would mean that one.
      other = "a type nested in the message";
    }
    if (other == null
        && (isOneof || type.enclosing().contains(name) || table.hasJavaType(type.fqn()))) {
      other = "another type";
    }
    if (other != null) {
      conflicts.add(
          record
              + ", but "
              + other
              + " has that name; set another with "
              + OPTION
              + " = {variant: {member: \"...\", name: \"...\"}} or other_name");
    }
  }

  // --- the accessors of one record ---

  private void checkAccessors(Message m, Oneof sealing, Variant variant, String where) {
    Field member = variant.member();
    if (member == null) {
      return;
    }
    Map<String, String> claimed = new LinkedHashMap<>();
    ViewNames.CARRIERS.forEach(carrier -> claimed.put(carrier, "the carrier " + carrier));
    addAccessors(m, sealing, claimed);
    Map<String, String> own = new LinkedHashMap<>();
    own.put(variant.accessor(), "oneof member " + member.name());
    if (variant.message() != null) {
      own.put(variant.accessor() + "Builder", "the builder of oneof member " + member.name());
      leaves(variant.message())
          .forEach((name, owner) -> {
            String other = own.putIfAbsent(name, owner);
            if (other != null) {
              conflicts.add(clash(where, variant, name, other, owner));
            }
          });
    }
    own.forEach((name, owner) -> {
      String other = claimed.get(name);
      if (other != null) {
        conflicts.add(clash(where, variant, name, other, owner));
      }
    });
  }

  private static String clash(
      String where, Variant variant, String name, String one, String other) {
    return where
        + " needs "
        + name
        + "() twice in the record "
        + variant.type().shortName()
        + ", for "
        + one
        + " and for "
        + other
        + "; rename one";
  }

  /** The accessors that every record of a sealed message has, with what each is for. */
  private static void addAccessors(Message m, Oneof sealing, Map<String, String> out) {
    addViewMethods(m, out);
    for (RecordMember member : RecordMember.of(m)) {
      String owner = member.owner().name() + ".";
      switch (member) {
        case RecordMember.Leaf(_, Field f, _) -> out.put(f.javaName(), "field " + owner + f.name());
        case RecordMember.View(_, Field f, Message view, _) -> {
          out.put(f.javaName(), "field " + owner + f.name());
          out.put(ViewNames.subBuilder(f), "the builder of view field " + owner + f.name());
          addViewMethods(view, out);
        }
        case RecordMember.Choice(_, Oneof oneof, _) -> {
          out.put(oneof.componentName(), "oneof " + owner + oneof.name());
          if (!oneof.iface().equals(sealing.iface())) {
            oneof.members().forEach(f -> out.put(f.javaName(), "oneof member " + owner + f.name()));
          }
        }
      }
    }
  }

  private static void addViewMethods(Message m, Map<String, String> out) {
    if (m.viewInterface() != null) {
      out.put(ViewNames.toView(m), "the view " + m.name());
      out.put(ViewNames.TO_KEY, "the key of view " + m.name());
    }
  }

  /** The accessors that the record of a member takes from the member's message. */
  public static Map<String, String> leaves(Message member) {
    Map<String, String> out = new LinkedHashMap<>();
    for (RecordMember below : RecordMember.of(member)) {
      String owner = below.owner().name() + ".";
      switch (below) {
        case RecordMember.Leaf(_, Field f, _) -> out.put(f.javaName(), "field " + owner + f.name());
        case RecordMember.View(_, _, Message view, boolean nullable) -> {
          if (!nullable) {
            out.put(ViewNames.toView(view), "the view " + view.name());
          }
        }
        case RecordMember.Choice(_, Oneof oneof, _) ->
            out.put(oneof.componentName(), "oneof " + owner + oneof.name());
      }
    }
    if (member.viewInterface() != null) {
      out.put(ViewNames.toView(member), "the view " + member.name());
    }
    return out;
  }
}
