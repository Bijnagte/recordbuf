package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * The request-wide input index of one format: which messages get an input type and which get a
 * regular (output) type. Input reach crosses files, so it is computed once per format, from the
 * models of every generated file, before any file is written.
 *
 * <p>The input roots are, in every generated file whose format is on, each message (at any nesting
 * depth) declared {@link MessageUsage#INPUT} or {@link MessageUsage#BOTH}, and each {@link
 * ProtoFile#serviceRequestTypes()} entry. A message gets an input type when a root reaches it
 * (roots included) through message fields, map values and oneof members; well-known types end the
 * walk. The fields of an inlined view are walked as the composite's own. The formats differ in the
 * rest; see {@link Format}.
 *
 * <p>Building the index fails with one {@link IllegalStateException} that lists every conflict:
 *
 * <ul>
 *   <li>a root reaches a message declared {@link MessageUsage#OUTPUT}, or a service request type is
 *       declared that way;
 *   <li>a message that gets a regular type, in a generated file with the format on, references a
 *       message declared {@link MessageUsage#INPUT}, as a message field, map value or oneof member,
 *       or for GraphQL as the target of a {@code ref} field (its regular type would carry an edge
 *       to it). A flattened view is no such reference;
 *   <li>a root reaches a message in a file whose format is off, or for GraphQL in a file that is
 *       not generated in this request, so nothing would define its input type;
 *   <li>a service request type is no message of the request.
 * </ul>
 */
public final class InputTypes {

  private static final InputTypes NONE = new InputTypes(Set.of(), Set.of(), Set.of(), Map.of());

  /** What the formats do differently. */
  public enum Format {
    /**
     * Copies the fields of a flattened view into the composite's flat types, so a view is not
     * reached through it. Every input type must be written by this run.
     */
    GRAPHQL("GraphQL"),
    /**
     * Composes a required view by reference, so an input composite reaches it, unless the view has
     * no definition in that direction: then its fields are inlined, as those of a nullable view
     * always are. A message generated elsewhere is referred to when it declares that it is an
     * input, since its own run then defines it. Otherwise the document that refers to it defines it
     * ({@link InputTypes#localInputs}). An rpc request type that this run writes no schema for is
     * skipped, because no document refers to it.
     */
    JSON_SCHEMA("JSON Schema");

    private final String label;

    Format(String label) {
      this.label = label;
    }
  }

  /** Proto FQNs of the messages that emit an input type. */
  private final Set<String> inputTypes;

  /** Proto FQNs of the messages declared {@link MessageUsage#INPUT}, which emit no regular type. */
  private final Set<String> inputOnly;

  /** Names of the generated files whose format is off. */
  private final Set<String> offFiles;

  /** By file name, the messages generated elsewhere whose input its document defines itself. */
  private final Map<String, Set<String>> localInputs;

  private InputTypes(
      Set<String> inputTypes,
      Set<String> inputOnly,
      Set<String> offFiles,
      Map<String, Set<String>> localInputs) {
    this.inputTypes = inputTypes;
    this.inputOnly = inputOnly;
    this.offFiles = offFiles;
    this.localInputs = localInputs;
  }

  /** An index with no input types: every message emits only its regular type, as without inputs. */
  public static InputTypes none() {
    return NONE;
  }

  /**
   * Index the input types of a request.
   *
   * @param table the run-wide type table, used to find the file that declares a message
   * @param generated the loaded models of the files in {@code file_to_generate}, keyed by file name
   * @param format the format the index is for
   * @param enabled whether the format is on for a file
   * @throws IllegalStateException listing every conflict, when there is one
   */
  public static InputTypes of(
      FileTable table,
      Map<String, ProtoFile> generated,
      Format format,
      Predicate<ProtoFile> enabled) {
    return new Builder(table, generated, format, enabled).build();
  }

  /** Whether the message with proto FQN {@code protoFqn} has an input type under its own name. */
  public boolean emitsInput(String protoFqn) {
    return inputTypes.contains(protoFqn);
  }

  /** Whether the message with proto FQN {@code protoFqn} has a regular (output) type. */
  public boolean emitsOutput(String protoFqn) {
    return !inputOnly.contains(protoFqn);
  }

  /**
   * Whether {@code fileName} is generated in this request with the format off, so no schema of this
   * run declares its types.
   */
  public boolean off(String fileName) {
    return offFiles.contains(fileName);
  }

  /**
   * The proto FQNs of the messages, generated elsewhere, whose input definition the document of
   * {@code fileName} has to hold itself, in the order they are reached. Always empty for GraphQL.
   */
  public Set<String> localInputs(String fileName) {
    return localInputs.getOrDefault(fileName, Set.of());
  }

  /** A message with its proto FQN and the file that declares it. */
  private record Located(String fqn, String fileName, Message message) {}

  /** A reference from a message to another message, through the named field. */
  private record Edge(Field field, String targetFqn) {}

  /** The single-use state of one {@link #of} call. */
  private static final class Builder {
    private final FileTable table;
    private final Map<String, ProtoFile> generated;
    private final Format format;
    private final Predicate<ProtoFile> enabled;
    private final Map<String, ProtoFile> models = new LinkedHashMap<>();
    private final Map<String, Map<String, Message>> declaredByFile = new LinkedHashMap<>();
    private final Set<String> conflicts = new LinkedHashSet<>();

    private final Set<String> inputTypes = new LinkedHashSet<>();
    private final Set<String> inputOnly = new LinkedHashSet<>();
    private final Map<String, Set<String>> localInputs = new LinkedHashMap<>();

    Builder(
        FileTable table,
        Map<String, ProtoFile> generated,
        Format format,
        Predicate<ProtoFile> enabled) {
      this.table = table;
      this.generated = generated;
      this.format = format;
      this.enabled = enabled;
      this.models.putAll(generated);
    }

    InputTypes build() {
      Set<String> offFiles = new LinkedHashSet<>();
      List<Located> roots = new ArrayList<>();
      for (ProtoFile file : generated.values()) {
        for (Located declared : declaredIn(file.fileName())) {
          if (declared.message().usage() == MessageUsage.INPUT) {
            inputOnly.add(declared.fqn());
          }
        }
        if (!enabled.test(file)) {
          offFiles.add(file.fileName());
          continue;
        }
        for (Located declared : declaredIn(file.fileName())) {
          MessageUsage usage = declared.message().usage();
          if (usage == MessageUsage.INPUT || usage == MessageUsage.BOTH) {
            roots.add(declared);
          }
          if (usage != MessageUsage.INPUT) {
            checkOutputReferences(file, declared);
          }
        }
        for (String requestType : file.serviceRequestTypes()) {
          Located request = locate(requestType);
          if (request == null) {
            conflicts.add(
                file.fileName()
                    + ": the rpc request type "
                    + requestType
                    + " is not a message of this request, so it has no "
                    + format.label
                    + " input type");
          } else if (format == Format.JSON_SCHEMA && !writtenHere(request)) {
            // No document refers to a request type, so nothing misses its definition.
          } else if (request.message().usage() == MessageUsage.OUTPUT) {
            conflicts.add(
                file.fileName()
                    + ": the rpc request type "
                    + requestType
                    + " is a "
                    + format.label
                    + " input but is declared with usage OUTPUT");
          } else {
            roots.add(request);
          }
        }
      }
      for (Located root : roots) {
        walkFrom(root);
      }
      if (!conflicts.isEmpty()) {
        throw new IllegalStateException(
            format.label + " input types have conflicts:\n  - " + String.join("\n  - ", conflicts));
      }
      return new InputTypes(
          Set.copyOf(inputTypes), Set.copyOf(inputOnly), Set.copyOf(offFiles), localInputs);
    }

    private boolean writtenHere(Located message) {
      ProtoFile file = generated.get(message.fileName());
      return file != null && enabled.test(file);
    }

    /** A message that emits a regular type must not reference an input-only message. */
    private void checkOutputReferences(ProtoFile file, Located source) {
      Reach reach = reachOf(source.message(), false);
      List<Edge> references = new ArrayList<>(reach.edges());
      if (format == Format.GRAPHQL) {
        for (Field field : reach.fields()) {
          Ref ref = field.ref();
          if (ref != null) {
            references.add(new Edge(field, ref.target()));
          }
        }
      }
      for (Edge edge : references) {
        Located target = locate(edge.targetFqn());
        if (target != null && target.message().usage() == MessageUsage.INPUT) {
          conflicts.add(
              file.fileName()
                  + ": the regular "
                  + format.label
                  + " type of "
                  + source.fqn()
                  + " references "
                  + target.fqn()
                  + " through field "
                  + edge.field().name()
                  + ", but "
                  + target.fqn()
                  + " is declared with usage INPUT and has no regular type");
        }
      }
    }

    /** A message to walk, and the file whose document defines its input. */
    private record Visit(Located message, String document) {}

    /** Adds the closure of {@code root} to the index, checking each message it reaches. */
    private void walkFrom(Located root) {
      Set<String> visited = new HashSet<>();
      Deque<Visit> pending = new ArrayDeque<>();
      if (checkReachable(root, root, null)) {
        pending.add(new Visit(root, root.fileName()));
      }
      visited.add(root.fileName() + ":" + root.fqn());
      while (!pending.isEmpty()) {
        Visit current = pending.poll();
        String fqn = current.message().fqn();
        if (generated.containsKey(current.message().fileName())) {
          inputTypes.add(fqn);
        }
        for (Edge edge : reachOf(current.message().message(), true).edges()) {
          Located target = locate(edge.targetFqn());
          if (target == null) {
            conflicts.add(
                "input root "
                    + root.fqn()
                    + " reaches "
                    + edge.targetFqn()
                    + " through "
                    + fqn
                    + "."
                    + edge.field().name()
                    + ", which is not a message of this request");
          } else if (checkReachable(root, target, fqn + "." + edge.field().name())) {
            String document = documentOf(target, current.document());
            if (document != null && visited.add(document + ":" + target.fqn())) {
              pending.add(new Visit(target, document));
            }
          }
        }
      }
    }

    /**
     * The file whose document defines the input of {@code target}, which the document of {@code
     * referrer} refers to; {@code null} when the run that generates {@code target} defines it.
     */
    private @Nullable String documentOf(Located target, String referrer) {
      if (generated.containsKey(target.fileName())) {
        return target.fileName();
      }
      if (declaresInput(target.message())) {
        inputTypes.add(target.fqn());
        return null;
      }
      localInputs.computeIfAbsent(referrer, f -> new LinkedHashSet<>()).add(target.fqn());
      return referrer;
    }

    private static boolean declaresInput(Message message) {
      return message.usage() == MessageUsage.INPUT || message.usage() == MessageUsage.BOTH;
    }

    /** Whether {@code reached} may be an input type of {@code root}'s closure. */
    private boolean checkReachable(Located root, Located reached, @Nullable String via) {
      String how =
          via == null
              ? "is an input root"
              : "is reached by input root " + root.fqn() + " through " + via;
      if (reached.message().usage() == MessageUsage.OUTPUT) {
        conflicts.add(
            reached.fqn() + " " + how + " but is declared with usage OUTPUT (no input type)");
        return false;
      }
      ProtoFile file = generated.get(reached.fileName());
      if (file == null && format == Format.GRAPHQL) {
        conflicts.add(
            reached.fqn()
                + " "
                + how
                + " but its file "
                + reached.fileName()
                + " is not generated in this request, so no schema defines its input type");
        return false;
      }
      if (!enabled.test(file == null ? model(reached.fileName()) : file)) {
        conflicts.add(
            reached.fqn()
                + " "
                + how
                + " but its file "
                + reached.fileName()
                + " has the "
                + format.label
                + " bridge off, so no schema defines its input type");
        return false;
      }
      return true;
    }

    /**
     * What a type of a message carries in one direction: its fields, with the fields of each
     * inlined view in place of the flattened field, and the messages it refers to.
     */
    private record Reach(List<Field> fields, List<Edge> edges) {}

    private Reach reachOf(Message message, boolean input) {
      Reach reach = new Reach(new ArrayList<>(), new ArrayList<>());
      addReach(message, input, false, reach, new HashSet<>());
      return reach;
    }

    private void addReach(
        Message message, boolean input, boolean absentable, Reach reach, Set<String> inlining) {
      for (Field field : message.fields()) {
        String target = field.flattenTarget();
        Located view = target == null ? null : locate(target);
        if (view == null) {
          reach.fields().add(field);
          addEdge(field, reach.edges());
        } else if (!absentable && composedByReference(field, view, input)) {
          reach.edges().add(new Edge(field, view.fqn()));
        } else if (inlining.add(view.fqn())) {
          // The view index has already rejected a flatten cycle; the guard only ends the walk.
          addReach(view.message(), input, absentable || !isRequired(field), reach, inlining);
          inlining.remove(view.fqn());
        }
      }
      for (Oneof oneof : message.oneofs()) {
        for (Field member : oneof.members()) {
          reach.fields().add(member);
          addEdge(member, reach.edges());
        }
      }
    }

    private static boolean isRequired(Field field) {
      Constraints constraints = field.constraints();
      return constraints != null && constraints.notNull();
    }

    /** Whether {@code view}, which {@code field} flattens, is referred to and not inlined. */
    private boolean composedByReference(Field field, Located view, boolean input) {
      if (format != Format.JSON_SCHEMA || !isRequired(field)) {
        return false;
      }
      MessageUsage usage = view.message().usage();
      if (!input) {
        if (usage == MessageUsage.INPUT) {
          inputOnly.add(view.fqn());
        }
        return usage != MessageUsage.INPUT;
      }
      return usage != MessageUsage.OUTPUT
          && (generated.containsKey(view.fileName()) || declaresInput(view.message()));
    }

    private static void addEdge(Field field, List<Edge> edges) {
      String target =
          switch (field.shape()) {
            case FieldShape.Message message -> message.protoFqn();
            case FieldShape.Map(var _, FieldShape.Message value) -> value.protoFqn();
            // A well-known type is a leaf scalar or a JSON value, never a nested input type.
            case FieldShape.Wkt _, FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Map _ -> null;
          };
      if (target == null) {
        return;
      }
      edges.add(new Edge(field, target));
    }

    private @Nullable Located locate(String protoFqn) {
      String fileName = table.fileNameOf(protoFqn);
      if (fileName == null) {
        return null;
      }
      Message message = declaredByFile.computeIfAbsent(fileName, this::index).get(protoFqn);
      return message == null ? null : new Located(protoFqn, fileName, message);
    }

    private List<Located> declaredIn(String fileName) {
      return declaredByFile.computeIfAbsent(fileName, this::index).entrySet().stream()
          .map(e -> new Located(e.getKey(), fileName, e.getValue()))
          .toList();
    }

    /** The model of a file; one that is not generated here is loaded on demand. */
    private ProtoFile model(String fileName) {
      ProtoFile model = models.get(fileName);
      if (model == null) {
        FileDescriptorProto fdp = table.byName(fileName);
        if (fdp == null) {
          throw new IllegalStateException(format.label + ": file not found: " + fileName);
        }
        model = new ModelLoader(table, table.javaPackage(fdp)).load(fdp);
        models.put(fileName, model);
      }
      return model;
    }

    /** Every message of a file, at any depth, by proto FQN. */
    private Map<String, Message> index(String fileName) {
      ProtoFile model = model(fileName);
      Map<String, Message> out = new LinkedHashMap<>();
      for (Message m : model.messages()) {
        addMessage(model.protoPackage(), m, out);
      }
      return out;
    }

    private static void addMessage(String scope, Message m, Map<String, Message> out) {
      String fqn = scope.isEmpty() ? m.name() : scope + "." + m.name();
      out.put(fqn, m);
      for (Message nested : m.nestedMessages()) {
        addMessage(fqn, nested, out);
      }
    }
  }
}
