package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.TypeRef;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import javax.lang.model.SourceVersion;
import org.jspecify.annotations.Nullable;

/**
 * The request-wide view index: which messages are views, what each view interface is named, and
 * which view each flattened field holds. A flatten tree crosses files, so the index is computed
 * once per request, from the models of every generated file, before any file is written. {@link
 * #apply} records the results on the model ({@link Message#viewInterface()}, {@link
 * Field#flattened()}), so every writer reads them instead of deriving them again.
 *
 * <p>A message is a view when it declares {@code recordbuf.view}, or when it is flattened somewhere
 * in the run and its own file is generated in the run (an inferred view). A view in an imported
 * file must be declared: its model is loaded from the request's descriptors.
 *
 * <p>The view interface's simple name is the view's explicit {@code name}, else {@code
 * <prefix><Message><suffix>}. The prefix and the suffix are each resolved on their own: the file's
 * {@code recordbuf.view_naming} member when set (even to {@code ""}), else the plugin's {@code
 * view_prefix} / {@code view_suffix}, else {@code ""} / {@code "View"}. An imported view is named
 * by this run's plugin parameters, so a view generated elsewhere with other parameters should name
 * its interface in the schema.
 *
 * <p>Building the index fails with one {@link IllegalStateException} that lists every conflict:
 *
 * <ul>
 *   <li>a flattened field whose message is not a view (undeclared, in a file not generated in the
 *       run);
 *   <li>a view interface name that is empty, not a Java identifier, or already a type: a type of
 *       the request in the same scope, an enclosing record, a oneof interface beside it, a type
 *       nested in the view itself, or another view's interface;
 *   <li>a composite whose flatten tree has a cycle, or that reaches the same view through two
 *       flattened paths (a diamond);
 *   <li>a composite that requires a view nested inside its own record, directly or through the
 *       {@code not_null} flattened fields of the views it requires: its record would implement, or
 *       its view interface extend, an interface nested in the record itself, which Java rejects as
 *       cyclic inheritance. A nullable flattened field of such a view is allowed, since it adds no
 *       interface;
 *   <li>a composite that would expose the same accessor, or the same JSON and GraphQL name, twice.
 *       Its flat names are its own fields and oneofs, every field and oneof of every view in its
 *       tree, each flattened field's own accessor and its builder's {@code <field>Builder}, each
 *       {@code to<View>} method and the carriers {@code unknownFields} and {@code jsonExtras}. A
 *       view's record also claims {@code toKey}.
 * </ul>
 *
 * <p>Every view is an <em>id view</em>: its record gets {@code toKey()}, so an entity key or ref
 * that holds it works whichever run or module generated the view.
 */
public final class Views {

  private static final Views NONE = new Views(Map.of(), Map.of(), Map.of());

  private static final String VIEW = "recordbuf.view";
  private static final String FLATTEN = "recordbuf.flatten";
  private static final String DEFAULT_SUFFIX = "View";

  /** View proto FQN -> its view interface. */
  private final Map<String, TypeRef.Named> interfaces;

  /** View proto FQN -> the model a {@link FlattenedView} holds. */
  private final Map<String, Message> viewModels;

  /** Proto FQN of a message member of a sealed oneof -> its model with the view facts. */
  private final Map<String, Message> memberModels;

  private Views(
      Map<String, TypeRef.Named> interfaces,
      Map<String, Message> viewModels,
      Map<String, Message> memberModels) {
    this.interfaces = interfaces;
    this.viewModels = viewModels;
    this.memberModels = memberModels;
  }

  /**
   * The model of a message member of a sealed oneof, also when an imported file declares it, with
   * its view facts.
   */
  Message member(String protoFqn) {
    return Objects.requireNonNull(memberModels.get(protoFqn), protoFqn);
  }

  /**
   * Index the views of a request.
   *
   * @param table the run-wide type table, used to find and load the file that declares a message
   * @param generated the loaded models of the files in {@code file_to_generate}, keyed by file name
   * @param pluginRule the {@code view_prefix} / {@code view_suffix} plugin parameters
   * @throws IllegalStateException listing every conflict, when there is one
   */
  public static Views of(FileTable table, Map<String, ProtoFile> generated, ViewNaming pluginRule) {
    return new Indexer(table, generated, pluginRule).build();
  }

  /**
   * Records the view facts on a loaded file: each view's interface, and the view of each flattened
   * field, at every nesting depth. A run without views returns {@code file} itself.
   *
   * @param file a generated file, as passed to {@link #of}
   */
  public ProtoFile apply(ProtoFile file) {
    if (interfaces.isEmpty()) {
      return file;
    }
    return ProtoFileBuilder.builder(file)
        .messages(
            file.messages().stream()
                .map(m -> apply(qualify(file.protoPackage(), m.name()), m))
                .toList())
        .build();
  }

  private Message apply(String fqn, Message m) {
    return MessageBuilder.builder(m)
        .viewInterface(interfaces.get(fqn))
        .fields(withFlattened(m.fields(), viewModels::get))
        .nestedMessages(
            m.nestedMessages().stream().map(n -> apply(fqn + "." + n.name(), n)).toList())
        .build();
  }

  /** {@code fields} with each flattened field's view recorded. */
  private static List<Field> withFlattened(
      List<Field> fields, Function<String, @Nullable Message> viewModel) {
    return fields.stream()
        .map(f -> {
          String target = f.flattenTarget();
          if (target == null) {
            return f;
          }
          Message view = viewModel.apply(target);
          if (view == null) {
            throw new IllegalStateException(
                FLATTEN + " is set on field \"" + f.name() + "\" but " + target + " is no view");
          }
          return FieldBuilder.builder(f).flattened(new FlattenedView(view, isRequired(f))).build();
        })
        .toList();
  }

  /**
   * Whether a flattened field is {@code not_null}, declared or implied by a {@code flatten} without
   * {@code nullable}: its view is always present.
   */
  private static boolean isRequired(Field f) {
    return f.constraints() != null && f.constraints().notNull();
  }

  private static String qualify(String scope, String name) {
    return scope.isEmpty() ? name : scope + "." + name;
  }

  /** A message with its proto FQN, its file and the message that declares it, if nested. */
  private record Located(String fqn, ProtoFile file, Message message, @Nullable Message parent) {}

  /** The single-use state of one {@link #of} call. */
  private static final class Indexer {
    private final FileTable table;
    private final Map<String, ProtoFile> generated;
    private final ViewNaming pluginRule;
    private final Map<String, ProtoFile> models = new LinkedHashMap<>();
    private final Map<String, Map<String, Located>> declaredByFile = new LinkedHashMap<>();
    private final Set<String> conflicts = new LinkedHashSet<>();

    /** Every view of the run, by proto FQN, in discovery order. */
    private final Map<String, Located> views = new LinkedHashMap<>();

    Indexer(FileTable table, Map<String, ProtoFile> generated, ViewNaming pluginRule) {
      this.table = table;
      this.generated = generated;
      this.pluginRule = pluginRule;
      this.models.putAll(generated);
    }

    Views build() {
      List<Located> generatedMessages = new ArrayList<>();
      for (String fileName : generated.keySet()) {
        generatedMessages.addAll(declaredIn(fileName).values());
      }
      for (Located located : generatedMessages) {
        if (located.message().view() != null) {
          views.put(located.fqn(), located);
        }
      }
      Map<String, Located> members = sealedMembers(generatedMessages);
      members.forEach((fqn, member) -> {
        if (member.message().view() != null) {
          views.putIfAbsent(fqn, member);
        }
      });
      List<Located> roots = new ArrayList<>(generatedMessages);
      roots.addAll(members.values());
      discoverFlattened(roots);
      if (views.isEmpty() && conflicts.isEmpty() && members.isEmpty()) {
        return NONE;
      }
      for (Located located : generatedMessages) {
        if (views.containsKey(located.fqn())
            || located.message().fields().stream().anyMatch(Field::flatten)) {
          checkComposite(located);
        }
      }
      Map<String, TypeRef.Named> interfaces = resolveInterfaces();
      if (!conflicts.isEmpty()) {
        throw new IllegalStateException(
            "view composition has conflicts:\n  - " + String.join("\n  - ", conflicts));
      }
      Map<String, Message> viewModels = new HashMap<>();
      for (String fqn : views.keySet()) {
        viewModel(fqn, interfaces, viewModels);
      }
      Map<String, Message> memberModels = new HashMap<>();
      members.forEach(
          (fqn, member) -> memberModels.put(fqn, withViews(member, interfaces, viewModels)));
      return new Views(Map.copyOf(interfaces), Map.copyOf(viewModels), Map.copyOf(memberModels));
    }

    /** The message members of the oneofs that seal a generated message, by proto FQN. */
    private Map<String, Located> sealedMembers(List<Located> generatedMessages) {
      Map<String, Located> out = new LinkedHashMap<>();
      for (Located located : generatedMessages) {
        SealedDeclaration sealed = located.message().sealed();
        if (sealed != null) {
          addSealedMembers(located, sealed.oneof(), out, new HashSet<>());
        }
      }
      return out;
    }

    private void addSealedMembers(
        Located owner, String name, Map<String, Located> out, Set<String> seen) {
      if (!seen.add(owner.fqn())) {
        return;
      }
      for (Oneof oneof : owner.message().oneofs()) {
        for (Field member : oneof.members()) {
          if (oneof.name().equals(name)
              && member.shape() instanceof FieldShape.Message(String fqn)) {
            out.putIfAbsent(fqn, Objects.requireNonNull(locate(fqn), fqn));
          }
        }
      }
      for (Field f : owner.message().fields()) {
        String target = f.flattenTarget();
        Located view = target == null ? null : locate(target);
        if (view != null) {
          addSealedMembers(view, name, out, seen);
        }
      }
    }

    // --- which messages are views (R2, R3) ---

    /**
     * Adds every flatten target reachable from the generated messages to {@link #views}, through
     * imported views too, and records a conflict for each target that is not a view.
     */
    private void discoverFlattened(List<Located> generatedMessages) {
      Deque<Located> pending = new ArrayDeque<>(generatedMessages);
      Set<String> scanned = new HashSet<>();
      while (!pending.isEmpty()) {
        Located owner = pending.poll();
        if (!scanned.add(owner.fqn())) {
          continue;
        }
        for (Field f : owner.message().fields()) {
          String target = f.flattenTarget();
          if (target == null) {
            continue;
          }
          String where =
              FLATTEN + " is set on field \"" + f.name() + "\" of message " + owner.fqn();
          Located view = locate(target);
          if (view == null) {
            conflicts.add(where + " but " + target + " is not a message of this request");
          } else if (view.message().view() == null
              && !generated.containsKey(view.file().fileName())) {
            conflicts.add(
                where
                    + " but its type "
                    + target
                    + " is not a view: its file "
                    + view.file().fileName()
                    + " is not generated in this run, so declare the message a view with option"
                    + " ("
                    + VIEW
                    + ") = {}");
          } else {
            views.putIfAbsent(target, view);
            pending.add(view);
          }
        }
      }
    }

    // --- flatten trees and flat names (R6, R31, R32, R35) ---

    private void checkComposite(Located composite) {
      FlatNames names = new FlatNames(composite.fqn(), composite.file().jackson());
      for (String carrier : ViewNames.CARRIERS) {
        names.accessor(carrier, "the carrier " + carrier);
      }
      // Every view gets toKey(): whether a view is used as a key must not change its record.
      Located self = views.get(composite.fqn());
      if (self != null) {
        names.accessor(
            ViewNames.TO_KEY, "the " + ViewNames.TO_KEY + "() of id view " + composite.fqn());
        addToView(names, self);
      }
      walk(composite, List.of(composite.fqn()), null, names, new HashMap<>());
      checkRequiredViewsOutside(composite, composite, null, new HashSet<>());
    }

    /**
     * Records a conflict for each view that {@code composite} reaches from {@code current} through
     * {@code not_null} flattened fields only, and whose record, and so whose interface, is nested
     * inside the composite's record. {@code via} is the path of fields from the composite to {@code
     * current}, or {@code null} at the composite itself; {@code seen} ends a cycle, which {@link
     * #walk} reports.
     */
    private void checkRequiredViewsOutside(
        Located composite, Located current, @Nullable String via, Set<String> seen) {
      TypeRef.Named record = composite.message().type();
      for (Field f : current.message().fields()) {
        String target = f.flattenTarget();
        Located view = target == null || !isRequired(f) ? null : views.get(target);
        if (view == null || !seen.add(view.fqn())) {
          continue;
        }
        String where = current.fqn() + "." + f.name();
        String path = via == null ? where : via + " > " + where;
        if (isNestedIn(view.message().type(), record)) {
          conflicts.add(
              "message "
                  + composite.fqn()
                  + " requires view "
                  + view.fqn()
                  + " (through "
                  + path
                  + "), which is nested inside it, so its record cannot implement the view"
                  + " interface; move the view out of "
                  + composite.fqn()
                  + " or mark the field (recordbuf.flatten) = {nullable: true}");
        }
        checkRequiredViewsOutside(composite, view, path, seen);
      }
    }

    /** Whether {@code inner} is declared inside {@code outer}, at any depth. */
    private static boolean isNestedIn(TypeRef.Named inner, TypeRef.Named outer) {
      List<String> outerChain = new ArrayList<>(outer.enclosing());
      outerChain.add(outer.shortName());
      List<String> innerEnclosing = inner.enclosing();
      return inner.pkg().equals(outer.pkg())
          && innerEnclosing.size() >= outerChain.size()
          && innerEnclosing.subList(0, outerChain.size()).equals(outerChain);
    }

    /**
     * Adds the flat names of {@code current}, a message in {@code names}'s composite reached
     * through {@code via} (the flattened fields from the composite, or {@code null} for the
     * composite itself), and walks its flattened fields. {@code stack} holds the views from the
     * composite to {@code current}; {@code reached} maps each view reached so far to the path that
     * reached it.
     */
    private void walk(
        Located current,
        List<String> stack,
        @Nullable String via,
        FlatNames names,
        Map<String, String> reached) {
      String through = via == null ? "" : " (flattened through " + via + ")";
      Message m = current.message();
      for (Field f : m.fields()) {
        String where = current.fqn() + "." + f.name();
        String target = f.flattenTarget();
        if (target == null) {
          names.both(f.javaName(), f.jsonName(), "field " + where + through);
          continue;
        }
        names.accessor(f.javaName(), "view field " + where + through);
        // The composite builder keeps the view's lazy sub-builder under this name (KTD5).
        names.accessor(
            ViewNames.subBuilder(f), "the builder's sub-builder of view field " + where + through);
        Located view = views.get(target);
        if (view == null) {
          continue;
        }
        String path = via == null ? where : via + " > " + where;
        if (stack.contains(target)) {
          List<String> cycle = new ArrayList<>(stack);
          cycle.add(target);
          conflicts.add(
              "message "
                  + names.composite()
                  + " flattens a view cycle: "
                  + String.join(" -> ", cycle));
          continue;
        }
        String earlier = reached.putIfAbsent(target, path);
        if (earlier != null) {
          conflicts.add(
              "message "
                  + names.composite()
                  + " reaches view "
                  + target
                  + " through two flattened paths, "
                  + earlier
                  + " and "
                  + path
                  + "; a composite may flatten a view only once");
          continue;
        }
        addToView(names, view);
        List<String> deeper = new ArrayList<>(stack);
        deeper.add(target);
        walk(view, deeper, path, names, reached);
      }
      for (Oneof oneof : m.oneofs()) {
        String owner = "oneof " + current.fqn() + "." + oneof.name() + through;
        names.accessor(oneof.componentName(), owner);
        names.property(oneof.jsonProperty(), owner);
        for (Field member : oneof.members()) {
          names.both(
              member.javaName(),
              member.jsonName(),
              "oneof member " + current.fqn() + "." + member.name() + through);
        }
      }
    }

    /** Adds the {@code to<View>()} method of {@code view}. */
    private static void addToView(FlatNames names, Located view) {
      String method = ViewNames.toView(view.message());
      names.accessor(method, "the " + method + "() of view " + view.fqn());
    }

    /** The flat names of one composite, recording a conflict for each name claimed twice. */
    private final class FlatNames {
      private final String composite;
      private final boolean jackson;
      private final Map<String, String> accessors = new HashMap<>();
      private final Map<String, String> properties = new HashMap<>();
      private final Set<String> reportedPairs = new HashSet<>();

      FlatNames(String composite, boolean jackson) {
        this.composite = composite;
        this.jackson = jackson;
      }

      String composite() {
        return composite;
      }

      void both(String accessor, String property, String owner) {
        accessor(accessor, owner);
        property(property, owner);
      }

      void accessor(String name, String owner) {
        claim(accessors, "accessor", name, owner);
      }

      /**
       * A Jackson JSON property, which is also the GraphQL field name. A composite with Jackson off
       * has neither, so no two of them clash.
       */
      void property(String name, String owner) {
        if (jackson) {
          claim(properties, "JSON and GraphQL name", name, owner);
        }
      }

      private void claim(Map<String, String> claimed, String kind, String name, String owner) {
        String earlier = claimed.putIfAbsent(name, owner);
        // A leaf that clashes as an accessor usually clashes as a property too: report it once.
        if (earlier != null && reportedPairs.add(earlier + "\n" + owner)) {
          conflicts.add(
              "message "
                  + composite
                  + " exposes "
                  + kind
                  + " \""
                  + name
                  + "\" twice: "
                  + earlier
                  + " and "
                  + owner);
        }
      }
    }

    // --- view interface names (R7, R8, R9) ---

    private Map<String, TypeRef.Named> resolveInterfaces() {
      Map<String, TypeRef.Named> interfaces = new LinkedHashMap<>();
      Map<String, String> viewByInterface = new HashMap<>();
      for (Located view : views.values()) {
        TypeRef.Named iface = resolveInterface(view);
        if (iface == null) {
          continue;
        }
        String other = viewByInterface.putIfAbsent(iface.fqn(), view.fqn());
        if (other != null) {
          conflicts.add(
              "the view interface "
                  + iface.fqn()
                  + " of message "
                  + view.fqn()
                  + " is also the view interface of message "
                  + other);
          continue;
        }
        interfaces.put(view.fqn(), iface);
      }
      return interfaces;
    }

    private TypeRef.@Nullable Named resolveInterface(Located view) {
      Message m = view.message();
      ViewDeclaration declaration = m.view();
      String explicit = declaration == null ? null : declaration.name();
      String name;
      if (explicit != null) {
        if (explicit.isEmpty()) {
          conflicts.add(
              VIEW
                  + " on message "
                  + view.fqn()
                  + " has an empty name; omit it or name the interface");
          return null;
        }
        name = explicit;
      } else {
        ViewNaming fileRule = view.file().viewNaming();
        String prefix =
            Objects.requireNonNullElse(
                fileRule == null ? null : fileRule.prefix(),
                Objects.requireNonNullElse(pluginRule.prefix(), ""));
        String suffix =
            Objects.requireNonNullElse(
                fileRule == null ? null : fileRule.suffix(),
                Objects.requireNonNullElse(pluginRule.suffix(), DEFAULT_SUFFIX));
        name = prefix + m.type().shortName() + suffix;
      }
      String where = "the view interface name \"" + name + "\" of message " + view.fqn();
      if (!SourceVersion.isIdentifier(name) || SourceVersion.isKeyword(name)) {
        conflicts.add(where + " is not a valid Java identifier");
        return null;
      }
      TypeRef.Named recordType = m.type();
      TypeRef.Named iface =
          new TypeRef.Named(recordType.pkg(), recordType.enclosing(), name, List.of());
      String clash = clashOf(view, iface);
      if (clash != null) {
        conflicts.add(where + " " + clash + "; name the interface with " + VIEW + " name");
        return null;
      }
      return iface;
    }

    /** Why {@code iface} cannot be declared beside {@code view}'s record, or {@code null}. */
    private @Nullable String clashOf(Located view, TypeRef.Named iface) {
      String name = iface.shortName();
      if (table.javaPackageOf(iface.fqn()) != null) {
        return "is already a type of this request, " + iface.fqn();
      }
      if (iface.enclosing().contains(name)) {
        return "is the name of an enclosing record";
      }
      Message parent = view.parent();
      if (parent != null) {
        for (Oneof oneof : parent.oneofs()) {
          if (oneof.ifaceName().equals(name)) {
            return "is already the oneof interface " + oneof.iface().fqn();
          }
        }
      }
      Message m = view.message();
      for (Oneof oneof : m.oneofs()) {
        if (oneof.ifaceName().equals(name)) {
          return "is the name of the view's own oneof interface " + oneof.iface().fqn();
        }
      }
      for (Message nested : m.nestedMessages()) {
        if (nested.type().shortName().equals(name)) {
          return "is the name of the view's own nested type " + nested.type().fqn();
        }
      }
      for (Enum nested : m.nestedEnums()) {
        if (JavaNames.cap(nested.name()).equals(name)) {
          return "is the name of the view's own nested type " + m.type().sub(name).fqn();
        }
      }
      return null;
    }

    // --- view models ---

    /**
     * The model a {@link FlattenedView} holds for the view {@code fqn}: the view's message with its
     * interface and its flattened fields recorded. The flatten graph has no cycle by now, so the
     * recursion ends.
     */
    private Message viewModel(
        String fqn, Map<String, TypeRef.Named> interfaces, Map<String, Message> done) {
      Message existing = done.get(fqn);
      if (existing != null) {
        return existing;
      }
      Located view = views.get(fqn);
      if (view == null) {
        throw new IllegalStateException("message " + fqn + " is no view");
      }
      Message model = withViews(view, interfaces, done);
      done.put(fqn, model);
      return model;
    }

    private Message withViews(
        Located located, Map<String, TypeRef.Named> interfaces, Map<String, Message> done) {
      return MessageBuilder.builder(located.message())
          .viewInterface(interfaces.get(located.fqn()))
          .fields(
              withFlattened(
                  located.message().fields(), target -> viewModel(target, interfaces, done)))
          .build();
    }

    // --- locating messages ---

    private @Nullable Located locate(String protoFqn) {
      String fileName = table.fileNameOf(protoFqn);
      return fileName == null ? null : declaredIn(fileName).get(protoFqn);
    }

    private Map<String, Located> declaredIn(String fileName) {
      return declaredByFile.computeIfAbsent(fileName, this::index);
    }

    /** Every message of a file, at any depth, by proto FQN; a foreign file is loaded on demand. */
    private Map<String, Located> index(String fileName) {
      ProtoFile model = models.get(fileName);
      if (model == null) {
        FileDescriptorProto fdp = table.byName(fileName);
        if (fdp == null) {
          throw new IllegalStateException("file not found: " + fileName);
        }
        model = new ModelLoader(table, table.javaPackage(fdp)).load(fdp);
        models.put(fileName, model);
      }
      Map<String, Located> out = new LinkedHashMap<>();
      for (Message m : model.messages()) {
        addMessage(model, qualify(model.protoPackage(), m.name()), m, null, out);
      }
      return out;
    }

    private static void addMessage(
        ProtoFile file, String fqn, Message m, @Nullable Message parent, Map<String, Located> out) {
      out.put(fqn, new Located(fqn, file, m, parent));
      for (Message nested : m.nestedMessages()) {
        addMessage(file, fqn + "." + nested.name(), nested, m, out);
      }
    }
  }
}
