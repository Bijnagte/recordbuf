package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.InputTypes;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.MessageUsage;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.RecordMember;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The view facts {@link GraphQlModel} reads while it builds one file's schema: the GraphQL
 * interface of a view, the interfaces an object type implements, the object type a flattened field
 * reaches, and the flat key leaves and id view a relationship or entity key uses.
 */
final class GraphQlViews {

  private final ProtoFile file;
  private final FileTable table;
  private final InputTypes graphqlInputs;

  /**
   * @param file the file whose schema is built, so a view declared in it keeps its interface
   * @param table the request's type table, to find the file that declares a view
   * @param graphqlInputs the request's input index, which knows the files generated with the
   *     GraphQL bridge off
   */
  GraphQlViews(ProtoFile file, FileTable table, InputTypes graphqlInputs) {
    this.file = file;
    this.table = table;
    this.graphqlInputs = graphqlInputs;
  }

  /**
   * The GraphQL interface of {@code view}, named like its Java view interface, or {@code null} when
   * it has none: it is no view, it is declared {@link MessageUsage#INPUT} (it has no object type to
   * declare the interface's union and entry types), or it has no field (an interface needs one).
   */
  static @Nullable String interfaceName(Message view) {
    TypeRef.Named iface = view.viewInterface();
    if (iface == null || view.usage() == MessageUsage.INPUT || !hasLeaves(view)) {
      return null;
    }
    List<String> path = new ArrayList<>(iface.enclosing());
    path.add(iface.shortName());
    return GraphQlNames.typeName(path);
  }

  /** Whether {@code m} exposes a field: its own, a oneof or one of a view it flattens. */
  private static boolean hasLeaves(Message m) {
    return RecordMember.of(m).stream().anyMatch(member -> !(member instanceof RecordMember.View));
  }

  /**
   * The GraphQL interface of the view the flattened field {@code f} holds, or {@code null} when it
   * has none (see {@link #interfaceName(Message)}) or no schema declares it: the view's file is
   * generated in this run with the GraphQL bridge off, or is imported and sets {@code
   * (recordbuf.graphql) = false}. A composite then declares the view's union and entry types itself
   * and implements no interface for it. A view of an imported file without that option keeps its
   * interface: the view's module must generate its GraphQL schema.
   */
  @Nullable String flattenedInterfaceName(Field f, Message view) {
    String name = interfaceName(view);
    String target = f.flattenTarget();
    String fileName = target == null ? null : table.fileNameOf(target);
    if (name == null || fileName == null || fileName.equals(file.fileName())) {
      return name;
    }
    if (graphqlInputs.off(fileName)) {
      return null;
    }
    FileDescriptorProto declaring = table.byName(fileName);
    if (declaring != null
        && Boolean.FALSE.equals(Feature.GRAPHQL.fileOption(declaring.getOptions()))) {
      return null;
    }
    return name;
  }

  /** The GraphQL object type name of the view a flattened field {@code f} holds. */
  String objectNameOfView(Field f) {
    String target = f.flattenTarget();
    if (target == null) {
      throw new IllegalStateException("GraphQL: flattened field " + f.name() + " is no message");
    }
    return GraphQlNames.typeNameOf(table, target);
  }

  /**
   * The interfaces the object type of {@code m} implements: its own when it is a view, then the
   * interface of each view it requires, transitively, as GraphQL requires an implementing type to
   * list the interfaces its interfaces implement.
   */
  List<String> implementedBy(Message m) {
    Set<String> out = new LinkedHashSet<>();
    String own = interfaceName(m);
    if (own != null) {
      out.add(own);
    }
    addRequiredInterfaces(m, out);
    return List.copyOf(out);
  }

  /** The interface of each view {@code m} requires, transitively, in field order. */
  List<String> requiredInterfaces(Message m) {
    Set<String> out = new LinkedHashSet<>();
    addRequiredInterfaces(m, out);
    return List.copyOf(out);
  }

  /** Adds the interface of each view {@code m} requires, transitively, to {@code out}. */
  private void addRequiredInterfaces(Message m, Set<String> out) {
    RecordMember.of(m, RecordMember.View.class)
        .filter(view -> !view.nullable())
        .map(view -> flattenedInterfaceName(view.field(), view.view()))
        .filter(Objects::nonNull)
        .forEach(out::add);
  }

  /** The id view record {@code f} holds, per element; {@code null} for a scalar id. */
  static @Nullable TypeRef idViewOf(Field f) {
    return f.shape() instanceof FieldShape.Message ? f.elementType() : null;
  }

  /**
   * The flat GraphQL names of the id view {@code view}'s leaves, transitively, in the order its
   * composite's object type lists them. Relations has checked they are all singular scalars.
   */
  static List<String> keyLeaves(Message view) {
    return RecordMember.of(view, RecordMember.Leaf.class)
        .map(leaf -> leaf.field().jsonName())
        .toList();
  }
}
