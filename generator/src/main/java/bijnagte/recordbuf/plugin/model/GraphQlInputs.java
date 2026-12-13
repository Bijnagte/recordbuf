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
 * The request-wide GraphQL input index: which messages emit a GraphQL input type and which emit a
 * regular (output) type. Input reach crosses files, so it is computed once per request, from the
 * models of every generated file, before any file is written.
 *
 * <p>The input roots are, in every generated file whose GraphQL bridge is on, each message (at any
 * nesting depth) declared {@link GraphQlUsage#INPUT} or {@link GraphQlUsage#BOTH}, and each {@link
 * ProtoFile#serviceRequestTypes()} entry. A message emits an input type when a root reaches it
 * (roots included) through message fields, map values and oneof members; well-known types end the
 * walk. A flattened field is inlined: the fields of its view are walked as the composite's own, and
 * the view is not reached through it, because the composite's GraphQL types are flat.
 *
 * <p>It also records which generated files have their GraphQL bridge off, so a composite in another
 * file knows no schema of this run declares the view interfaces of those files.
 *
 * <p>Building the index fails with one {@link IllegalStateException} that lists every conflict:
 *
 * <ul>
 *   <li>a root reaches a message declared {@link GraphQlUsage#OUTPUT}, or a service request type is
 *       declared that way;
 *   <li>a message that emits a regular type, in a generated file with GraphQL on, references a
 *       message declared {@link GraphQlUsage#INPUT}, as a message field, map value or oneof member
 *       or as the target of a {@code ref} field (its regular type would carry an edge to it). A
 *       flattened view is no reference: its fields are checked as the composite's own;
 *   <li>a root reaches a message in a file that is not generated in this request, or whose GraphQL
 *       bridge is off, so no schema of this run would define its input type;
 *   <li>a service request type is no message of the request.
 * </ul>
 */
public final class GraphQlInputs {

  private static final GraphQlInputs NONE = new GraphQlInputs(Set.of(), Set.of(), Set.of());

  /** Proto FQNs of the messages that emit an input type. */
  private final Set<String> inputTypes;

  /** Proto FQNs of the messages declared {@link GraphQlUsage#INPUT}, which emit no regular type. */
  private final Set<String> inputOnly;

  /** Names of the generated files whose GraphQL bridge is off. */
  private final Set<String> graphqlOffFiles;

  private GraphQlInputs(
      Set<String> inputTypes, Set<String> inputOnly, Set<String> graphqlOffFiles) {
    this.inputTypes = inputTypes;
    this.inputOnly = inputOnly;
    this.graphqlOffFiles = graphqlOffFiles;
  }

  /** An index with no input types: every message emits only its regular type, as without inputs. */
  public static GraphQlInputs none() {
    return NONE;
  }

  /**
   * Index the input types of a request.
   *
   * @param table the run-wide type table, used to find the file that declares a message
   * @param generated the loaded models of the files in {@code file_to_generate}, keyed by file name
   * @param graphqlEnabled whether the GraphQL bridge is on for a file
   * @throws IllegalStateException listing every conflict, when there is one
   */
  public static GraphQlInputs of(
      FileTable table, Map<String, ProtoFile> generated, Predicate<ProtoFile> graphqlEnabled) {
    return new Builder(table, generated, graphqlEnabled).build();
  }

  /** Whether the message with proto FQN {@code protoFqn} emits a GraphQL input type. */
  public boolean emitsInput(String protoFqn) {
    return inputTypes.contains(protoFqn);
  }

  /** Whether the message with proto FQN {@code protoFqn} emits a regular GraphQL type. */
  public boolean emitsOutput(String protoFqn) {
    return !inputOnly.contains(protoFqn);
  }

  /**
   * Whether {@code fileName} is generated in this request with its GraphQL bridge off, so no schema
   * of this run declares its types.
   */
  public boolean graphqlOff(String fileName) {
    return graphqlOffFiles.contains(fileName);
  }

  /** A message with its proto FQN and the file that declares it. */
  private record Located(String fqn, String fileName, Message message) {}

  /** A reference from a message to another message, through the named field. */
  private record Edge(Field field, String targetFqn) {}

  /** The single-use state of one {@link #of} call. */
  private static final class Builder {
    private final FileTable table;
    private final Map<String, ProtoFile> generated;
    private final Predicate<ProtoFile> graphqlEnabled;
    private final Map<String, ProtoFile> models = new LinkedHashMap<>();
    private final Map<String, Map<String, Message>> declaredByFile = new LinkedHashMap<>();
    private final Set<String> conflicts = new LinkedHashSet<>();

    Builder(FileTable table, Map<String, ProtoFile> generated, Predicate<ProtoFile> enabled) {
      this.table = table;
      this.generated = generated;
      this.graphqlEnabled = enabled;
      this.models.putAll(generated);
    }

    GraphQlInputs build() {
      Set<String> inputTypes = new LinkedHashSet<>();
      Set<String> inputOnly = new LinkedHashSet<>();
      Set<String> graphqlOffFiles = new LinkedHashSet<>();
      List<Located> roots = new ArrayList<>();
      for (ProtoFile file : generated.values()) {
        for (Located declared : declaredIn(file.fileName())) {
          if (declared.message().graphqlUsage() == GraphQlUsage.INPUT) {
            inputOnly.add(declared.fqn());
          }
        }
        if (!graphqlEnabled.test(file)) {
          graphqlOffFiles.add(file.fileName());
          continue;
        }
        for (Located declared : declaredIn(file.fileName())) {
          GraphQlUsage usage = declared.message().graphqlUsage();
          if (usage == GraphQlUsage.INPUT || usage == GraphQlUsage.BOTH) {
            roots.add(declared);
          }
          if (usage != GraphQlUsage.INPUT) {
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
                    + " is not a message of this request, so it has no GraphQL input type");
          } else if (request.message().graphqlUsage() == GraphQlUsage.OUTPUT) {
            conflicts.add(
                file.fileName()
                    + ": the rpc request type "
                    + requestType
                    + " is a GraphQL input but is declared GraphQlUsage OUTPUT");
          } else {
            roots.add(request);
          }
        }
      }
      for (Located root : roots) {
        walkFrom(root, inputTypes);
      }
      if (!conflicts.isEmpty()) {
        throw new IllegalStateException(
            "GraphQL input types have conflicts:\n  - " + String.join("\n  - ", conflicts));
      }
      return new GraphQlInputs(
          Set.copyOf(inputTypes), Set.copyOf(inputOnly), Set.copyOf(graphqlOffFiles));
    }

    /** A message that emits a regular type must not reference an input-only message. */
    private void checkOutputReferences(ProtoFile file, Located source) {
      List<Edge> references = new ArrayList<>(edgesOf(source.message()));
      for (Field field : inlinedFields(source.message())) {
        Ref ref = field.ref();
        if (ref != null) {
          references.add(new Edge(field, ref.target()));
        }
      }
      for (Edge edge : references) {
        Located target = locate(edge.targetFqn());
        if (target != null && target.message().graphqlUsage() == GraphQlUsage.INPUT) {
          conflicts.add(
              file.fileName()
                  + ": the regular GraphQL type of "
                  + source.fqn()
                  + " references "
                  + target.fqn()
                  + " through field "
                  + edge.field().name()
                  + ", but "
                  + target.fqn()
                  + " is declared GraphQlUsage INPUT and has no regular type");
        }
      }
    }

    /** Adds the closure of {@code root} to {@code inputTypes}, checking each message it reaches. */
    private void walkFrom(Located root, Set<String> inputTypes) {
      Set<String> visited = new HashSet<>();
      Deque<Located> pending = new ArrayDeque<>();
      checkReachable(root, root, null);
      visited.add(root.fqn());
      pending.add(root);
      while (!pending.isEmpty()) {
        Located current = pending.poll();
        inputTypes.add(current.fqn());
        for (Edge edge : edgesOf(current.message())) {
          Located target = locate(edge.targetFqn());
          if (target == null) {
            conflicts.add(
                "input root "
                    + root.fqn()
                    + " reaches "
                    + edge.targetFqn()
                    + " through "
                    + current.fqn()
                    + "."
                    + edge.field().name()
                    + ", which is not a message of this request");
          } else if (checkReachable(root, target, current.fqn() + "." + edge.field().name())
              && visited.add(target.fqn())) {
            pending.add(target);
          }
        }
      }
    }

    /** Whether {@code reached} may be an input type of {@code root}'s closure. */
    private boolean checkReachable(Located root, Located reached, @Nullable String via) {
      String how =
          via == null
              ? "is an input root"
              : "is reached by input root " + root.fqn() + " through " + via;
      if (reached.message().graphqlUsage() == GraphQlUsage.OUTPUT) {
        conflicts.add(
            reached.fqn() + " " + how + " but is declared GraphQlUsage OUTPUT (no input type)");
        return false;
      }
      ProtoFile file = generated.get(reached.fileName());
      if (file == null) {
        conflicts.add(
            reached.fqn()
                + " "
                + how
                + " but its file "
                + reached.fileName()
                + " is not generated in this request, so no schema defines its input type");
        return false;
      }
      if (!graphqlEnabled.test(file)) {
        conflicts.add(
            reached.fqn()
                + " "
                + how
                + " but its file "
                + reached.fileName()
                + " has the GraphQL bridge off, so no schema defines its input type");
        return false;
      }
      return true;
    }

    /** The message-typed references of a message that an input type of it would carry. */
    private List<Edge> edgesOf(Message message) {
      List<Edge> edges = new ArrayList<>();
      for (Field field : inlinedFields(message)) {
        addEdge(field, edges);
      }
      return edges;
    }

    /**
     * The fields of a message as its GraphQL types carry them: its own fields and the members of
     * its oneofs, with each flattened field replaced by the fields of its view, transitively. A
     * view is inlined into the composite's flat types, so it is never a referenced type itself.
     */
    private List<Field> inlinedFields(Message message) {
      List<Field> fields = new ArrayList<>();
      addInlinedFields(message, fields, new HashSet<>());
      return fields;
    }

    private void addInlinedFields(Message message, List<Field> fields, Set<String> inlining) {
      for (Field field : message.fields()) {
        String target = field.flattenTarget();
        Located view = target == null ? null : locate(target);
        // The view index has already rejected a flatten cycle; the guard only ends the walk.
        if (view != null && inlining.add(view.fqn())) {
          addInlinedFields(view.message(), fields, inlining);
          inlining.remove(view.fqn());
        } else if (view == null) {
          fields.add(field);
        }
      }
      for (Oneof oneof : message.oneofs()) {
        fields.addAll(oneof.members());
      }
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

    /** Every message of a file, at any depth, by proto FQN; a foreign file is loaded on demand. */
    private Map<String, Message> index(String fileName) {
      ProtoFile model = models.get(fileName);
      if (model == null) {
        FileDescriptorProto fdp = table.byName(fileName);
        if (fdp == null) {
          throw new IllegalStateException("GraphQL: file not found: " + fileName);
        }
        model = new ModelLoader(table, table.javaPackage(fdp)).load(fdp);
        models.put(fileName, model);
      }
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
