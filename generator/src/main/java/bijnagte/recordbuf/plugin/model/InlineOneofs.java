package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.Descriptors.OneofDescriptor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The oneofs with inline members: which JSON properties each member brings to its parent, and which
 * of them clash.
 *
 * <p>The names are worked out from the linked descriptors, so a model has them from the moment it
 * is loaded, for an imported file as for a generated one.
 */
public final class InlineOneofs {

  private static final String OPTION = "(recordbuf.json_oneof_style)";

  /** The name that a record's unknown properties are held under. */
  private static final String EXTRAS = "jsonExtras";

  private InlineOneofs() {}

  /** A JSON property and the field or oneof it comes from. */
  private record Property(String name, String owner) {}

  /**
   * The inline members of {@code oneof}, or {@code null} when it has none.
   *
   * @param object the message whose JSON object has the oneof: the one that declares it, or one
   *     that flattens that
   */
  static @Nullable InlineMembers members(
      OneofDescriptor oneof, Descriptor object, FileTable table) {
    OneofDescriptor sealed = SealedMessages.sealingOneof(object);
    Map<String, List<String>> properties = new LinkedHashMap<>();
    String unavailable = null;
    for (FieldDescriptor member : oneof.getFields()) {
      if (!isInline(member, sealed, table)) {
        continue;
      }
      List<Property> found = new ArrayList<>();
      collect(member.getMessageType(), null, table, new ArrayDeque<>(), found, new HashSet<>());
      properties.put(member.getName(), found.stream().map(Property::name).distinct().toList());
      if (!table.jackson(fileOptions(member.getMessageType()))) {
        unavailable =
            "Jackson is off for "
                + member.getMessageType().getFile().getName()
                + ", which declares its member \""
                + member.getName()
                + "\"";
      }
    }
    boolean seals = oneof.equals(sealed) && table.jackson(oneof.getFile().toProto().getOptions());
    return properties.isEmpty() && !seals
        ? null
        : new InlineMembers(properties, seals, unavailable);
  }

  /**
   * Checks that the JSON of the files' messages has no name twice.
   *
   * @param files the generated files that get JSON
   * @param sealedOnly whether only sealed messages have JSON with inline members, as for Micronaut
   *     Serialization
   * @throws IllegalStateException listing every conflict, when there is one
   */
  public static void check(Collection<ProtoFile> files, FileTable table, boolean sealedOnly) {
    Set<String> conflicts = new LinkedHashSet<>();
    for (ProtoFile file : files) {
      for (Descriptor m : linked(file, table).getMessageTypes()) {
        check(m, table, sealedOnly, conflicts);
      }
    }
    if (!conflicts.isEmpty()) {
      throw new IllegalStateException(
          "inline oneofs ("
              + OPTION
              + ") have conflicts:\n  - "
              + String.join("\n  - ", conflicts));
    }
  }

  private static FileDescriptor linked(ProtoFile file, FileTable table) {
    return table.link(Objects.requireNonNull(table.byName(file.fileName()), file.fileName()));
  }

  private static void check(
      Descriptor m, FileTable table, boolean sealedOnly, Set<String> conflicts) {
    m.getNestedTypes().forEach(nested -> check(nested, table, sealedOnly, conflicts));
    Parent parent = new Parent(m);
    parent.add(m, table, new HashSet<>());
    if (!parent.inline.isEmpty() && (parent.sealed != null || !sealedOnly)) {
      parent.check(table, conflicts);
    }
  }

  /** What one message has in its JSON object, with that of the views it flattens. */
  private static final class Parent {

    private final Descriptor object;
    private final String message;
    private final @Nullable OneofDescriptor sealed;

    /** The properties that are not of an inline member, with their owners. */
    private final Map<String, String> own = new LinkedHashMap<>();

    /** The names of the inline members, with their owners. */
    private final Map<String, String> members = new LinkedHashMap<>();

    private final List<OneofDescriptor> inline = new ArrayList<>();
    private final Set<String> memberClashes = new LinkedHashSet<>();

    Parent(Descriptor object) {
      this.object = object;
      this.message = object.getFullName();
      this.sealed = SealedMessages.sealingOneof(object);
    }

    private void add(Descriptor m, FileTable table, Set<String> views) {
      for (FieldDescriptor f : m.getFields()) {
        if (f.getRealContainingOneof() != null) {
          continue;
        }
        if (ProtoOptions.flatten(f.toProto().getOptions())) {
          if (views.add(f.getMessageType().getFullName())) {
            add(f.getMessageType(), table, views);
          }
          continue;
        }
        names(f, table).forEach(name -> own.putIfAbsent(name, owner(f)));
      }
      for (OneofDescriptor oneof : m.getRealOneofs()) {
        own.putIfAbsent(discriminator(oneof, table), "the discriminator of oneof " + name(oneof));
        boolean hasInline = false;
        for (FieldDescriptor member : oneof.getFields()) {
          if (!isInline(member, sealed, table)) {
            names(member, table).forEach(name -> own.putIfAbsent(name, owner(member)));
            continue;
          }
          hasInline = true;
          String earlier = members.putIfAbsent(jsonName(member, table), owner(member));
          if (earlier != null) {
            memberClashes.add(clash(jsonName(member, table), earlier, owner(member)));
          }
        }
        InlineMembers found = hasInline ? members(oneof, object, table) : null;
        if (found != null && found.unavailable() == null) {
          inline.add(oneof);
        }
      }
    }

    private void check(FileTable table, Set<String> conflicts) {
      conflicts.addAll(memberClashes);
      members.forEach((name, owner) -> {
        String other = own.get(name);
        if (other != null) {
          conflicts.add(clash(name, other, owner));
        }
      });
      Map<String, String> earlierOneofs = new LinkedHashMap<>();
      for (OneofDescriptor oneof : inline) {
        Map<String, String> found = new LinkedHashMap<>();
        for (FieldDescriptor member : oneof.getFields()) {
          if (!isInline(member, sealed, table)) {
            continue;
          }
          List<Property> properties = new ArrayList<>();
          Set<String> cycles = new LinkedHashSet<>();
          Deque<String> path = new ArrayDeque<>(List.of(message));
          collect(member.getMessageType(), null, table, path, properties, cycles);
          for (String cycle : cycles) {
            conflicts.add(
                "message "
                    + message
                    + ": "
                    + owner(member)
                    + " is inline but contains itself: "
                    + cycle);
          }
          properties.forEach(p -> found.putIfAbsent(p.name(), p.owner()));
        }
        found.forEach((name, owner) -> {
          String other = own.getOrDefault(name, earlierOneofs.get(name));
          if (other != null) {
            conflicts.add(clash(name, other, owner));
          } else if (name.equals(EXTRAS)) {
            conflicts.add(clash(name, "the unknown properties of the record", owner));
          }
        });
        found.forEach(earlierOneofs::putIfAbsent);
      }
    }

    private String clash(String name, String one, String other) {
      return "message "
          + message
          + " would have the JSON property \""
          + name
          + "\" twice, for "
          + one
          + " and for "
          + other
          + "; rename one with recordbuf.json_name (recordbuf.json_oneof for a discriminator)";
    }
  }

  /**
   * Adds every property that the JSON object of {@code m} can have, those of its flattened views
   * and inline members included. A message that is already on {@code path} is not entered again,
   * and its cycle goes to {@code cycles}.
   *
   * @param object the message that flattens {@code m}, or {@code null} when {@code m} is the object
   */
  private static void collect(
      Descriptor m,
      @Nullable Descriptor object,
      FileTable table,
      Deque<String> path,
      List<Property> out,
      Set<String> cycles) {
    if (path.contains(m.getFullName())) {
      cycles.add(String.join(" -> ", path) + " -> " + m.getFullName());
      return;
    }
    path.addLast(m.getFullName());
    Descriptor whole = object == null ? m : object;
    OneofDescriptor sealed = SealedMessages.sealingOneof(whole);
    for (FieldDescriptor f : m.getFields()) {
      if (f.getRealContainingOneof() != null) {
        continue;
      }
      if (ProtoOptions.flatten(f.toProto().getOptions())) {
        collect(f.getMessageType(), whole, table, path, out, cycles);
      } else {
        names(f, table).forEach(name -> out.add(new Property(name, owner(f))));
      }
    }
    for (OneofDescriptor oneof : m.getRealOneofs()) {
      out.add(
          new Property(discriminator(oneof, table), "the discriminator of oneof " + name(oneof)));
      for (FieldDescriptor member : oneof.getFields()) {
        if (isInline(member, sealed, table)) {
          collect(member.getMessageType(), null, table, path, out, cycles);
        } else {
          names(member, table).forEach(name -> out.add(new Property(name, owner(member))));
        }
      }
    }
    path.removeLast();
  }

  /**
   * Whether the JSON has the fields of {@code member} beside the discriminator: its oneof asks for
   * it or seals the message of the object, in a file with Jackson on, and it is a message that has
   * fields of its own in JSON.
   */
  private static boolean isInline(
      FieldDescriptor member, @Nullable OneofDescriptor sealed, FileTable table) {
    OneofDescriptor oneof = member.getContainingOneof();
    return (oneof.equals(sealed) || ProtoOptions.inlineInJson(oneof.toProto().getOptions()))
        && table.jackson(member.getFile().toProto().getOptions())
        && member.getJavaType() == FieldDescriptor.JavaType.MESSAGE
        && WellKnownTypes.resolve(member.getMessageType().getFullName()) == null;
  }

  private static FileOptions fileOptions(Descriptor m) {
    return m.getFile().toProto().getOptions();
  }

  /** The JSON name of a field, and the other names it is read by. */
  private static List<String> names(FieldDescriptor f, FileTable table) {
    Set<String> names = new LinkedHashSet<>();
    names.add(jsonName(f, table));
    names.add(JavaNames.camel(f.getName()));
    if (table.jackson(f.getFile().toProto().getOptions())) {
      names.addAll(ProtoOptions.jsonAliases(f.toProto().getOptions()));
    }
    return List.copyOf(names);
  }

  private static String jsonName(FieldDescriptor f, FileTable table) {
    String option =
        table.jackson(f.getFile().toProto().getOptions())
            ? ProtoOptions.jsonName(f.toProto().getOptions())
            : "";
    return option.isEmpty() ? JavaNames.camel(f.getName()) : option;
  }

  private static String discriminator(OneofDescriptor oneof, FileTable table) {
    String option =
        table.jackson(oneof.getFile().toProto().getOptions())
            ? ProtoOptions.jsonOneof(oneof.toProto().getOptions())
            : null;
    return option != null ? option : JavaNames.camel(oneof.getName());
  }

  private static String owner(FieldDescriptor f) {
    return (f.getRealContainingOneof() == null ? "field " : "oneof member ") + f.getFullName();
  }

  private static String name(OneofDescriptor oneof) {
    return oneof.getContainingType().getFullName() + "." + oneof.getName();
  }
}
