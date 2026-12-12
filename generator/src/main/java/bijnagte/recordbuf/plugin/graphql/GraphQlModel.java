package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.core.FieldCodecs;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.FlattenedView;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.GraphQlUsage;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.Ref;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The GraphQL schema of one proto file, decided once for both of its outputs: the {@code .graphqls}
 * text ({@link GraphQlSchemaGenerator}) and the Java wiring that executes it ({@link
 * GraphQlWiringSourceMapping}). Every GraphQL type, field, union case and edge the two outputs name
 * is read from this model, so they cannot disagree.
 *
 * <p>Building the model validates the file: GraphQL names must be valid and unique within the file,
 * an entity key must be visible, and a oneof whose generated Java shape cannot be told apart by a
 * GraphQL type resolver fails generation.
 *
 * <p>A composite, a message that flattens views, is flat: each flattened field adds the fields,
 * oneofs and edges of its view, transitively, read through the composite's flat accessors. A field
 * reached through a view that is not {@code not_null} is nullable. A view that emits a regular type
 * and has a field also gets a GraphQL interface named like its Java view interface, declared in its
 * own file only. The view's own object type, and every object type that requires the view (through
 * {@code not_null} flattened fields only), implement it. Such a view's own object type declares the
 * unions, wrapper types and map entry types of its fields, and a composite's field reuses them, as
 * an interface field and the object field implementing it must have the same type. A composite
 * declares those types itself only for a view without an interface (an input-only view).
 */
final class GraphQlModel {

  /**
   * The leaf a field element maps to: its named GraphQL type and the conversion its value needs. A
   * field mask's leaf names {@code String} and is {@code fieldMask}: its GraphQL type is the list
   * of paths.
   */
  record Leaf(String type, @Nullable TypeRef formatType, boolean fieldMask) {
    static Leaf plain(String type) {
      return new Leaf(type, null, false);
    }

    /** Whether a value of this leaf is passed to GraphQL as the record holds it. */
    boolean isIdentity() {
      return formatType == null && !fieldMask;
    }
  }

  /** A GraphQL enum type and the record enum it serves. */
  record EnumDecl(String name, Enum model, TypeRef.Named javaType) {}

  /**
   * A federation entity key, as the {@code @key} directive and the entity handler use it.
   *
   * @param keyFields the GraphQL names of the key's fields: the one key field, or the flat leaves
   *     of the id view the key field flattens
   * @param keyType the key's Java type: the boxed scalar, or the id view's record
   * @param keyBuilderMethod the builder method that sets the key on a stub
   * @param viewKey whether the key field is a flattened id view
   */
  record EntityDecl(
      List<String> keyFields,
      boolean resolvable,
      TypeRef keyType,
      String keyBuilderMethod,
      boolean viewKey) {

    /** The {@code @key(fields:)} value: the key's fields joined by spaces. */
    String fields() {
      return String.join(" ", keyFields);
    }
  }

  /** The map entry object type of a map field. */
  record EntryDecl(String name, Field field, Leaf keyLeaf, Leaf valueLeaf, boolean valueNonNull) {}

  /**
   * One case of a oneof union. A case is either a direct union member (a generated message that no
   * other case of the oneof shares) or a wrapper object type with one {@code value} field.
   *
   * @param typeName the GraphQL object type the case resolves to
   * @param wrapperType whether {@code typeName} is a generated wrapper type
   * @param identity whether the Java case is the member's own type (no {@code <Cap>Value} record)
   * @param wrapperRecord the nested {@code <Cap>Value} record, when the case is not an identity
   * @param valueLeaf the leaf of the wrapper's {@code value} field
   */
  record UnionCase(
      Field member,
      String typeName,
      boolean wrapperType,
      boolean identity,
      TypeRef.Named wrapperRecord,
      Leaf valueLeaf) {

    /** Whether the union field's fetcher must unwrap this case: a direct message in a record. */
    boolean unwrapsToMessage() {
      return !wrapperType && !identity;
    }
  }

  /** A oneof's GraphQL union and its visible cases. */
  record UnionDecl(String name, Oneof oneof, List<UnionCase> cases, List<Field> hiddenMembers) {}

  /** A member of an object type: one GraphQL field. */
  sealed interface Slot permits PlainSlot, MapSlot, EdgeSlot, UnionSlot, PlaceholderSlot {
    String name();

    @Nullable String comment();
  }

  /**
   * A scalar, enum or message field.
   *
   * @param viewPath the flattened fields from the object type's record to the view that declares
   *     the field, outermost first; empty for the record's own field
   */
  record PlainSlot(Field field, String name, Leaf leaf, List<Field> viewPath) implements Slot {
    @Override
    public @Nullable String comment() {
      return field.comment();
    }

    /**
     * Whether the field is reached through a flattened view that is not {@code not_null}: its flat
     * accessor returns null when that view is absent.
     */
    boolean throughNullableView() {
      return viewPath.stream().anyMatch(GraphQlModel::isNullableView);
    }
  }

  /** Whether the flattened field {@code f} holds a view that is not {@code not_null}. */
  static boolean isNullableView(Field f) {
    FlattenedView flattened = f.flattened();
    return flattened != null && !flattened.required();
  }

  /**
   * A map field, a list of entry objects.
   *
   * @param throughNullableView as {@link PlainSlot#throughNullableView()}
   */
  record MapSlot(Field field, String name, EntryDecl entry, boolean throughNullableView)
      implements Slot {
    @Override
    public @Nullable String comment() {
      return field.comment();
    }
  }

  /**
   * A relationship's edge field.
   *
   * @param idField the id field the relationship is declared on
   * @param targetRecord the referenced message's record
   * @param stubKeyMethod the builder method that sets the id on a stub target, or {@code null} when
   *     the target is resolved through its batch loader
   * @param loaderKey the proto name of the target key the relationship names when that is not the
   *     target's default key (its entity key, else {@code id}): the edge then reads the loader
   *     named for that key; {@code null} when the edge reads the target's default loader
   * @param throughNullableView whether the id field is reached through a flattened view that is not
   *     {@code not_null}, so the id read may be null
   * @param idView the record of the id view the id field holds (each element, when repeated), or
   *     {@code null} for a scalar id: the edge normalizes each id with its {@code toKey()}
   */
  record EdgeSlot(
      Field idField,
      String name,
      String targetType,
      TypeRef.Named targetRecord,
      boolean many,
      @Nullable String stubKeyMethod,
      @Nullable String loaderKey,
      boolean throughNullableView,
      @Nullable TypeRef idView)
      implements Slot {
    @Override
    public @Nullable String comment() {
      return null;
    }
  }

  /** A oneof's union field. */
  record UnionSlot(Oneof oneof, String name, UnionDecl union) implements Slot {
    @Override
    public @Nullable String comment() {
      return null;
    }
  }

  /** The {@code _: Boolean} field of a message without visible fields. */
  record PlaceholderSlot() implements Slot {
    @Override
    public String name() {
      return "_";
    }

    @Override
    public @Nullable String comment() {
      return null;
    }
  }

  /**
   * A message's GraphQL object type.
   *
   * @param interfaces the view interfaces the type implements, in field order: the message's own
   *     when it is a view, then each one it requires, transitively; empty for most messages
   */
  record ObjectDecl(
      Message message,
      String name,
      TypeRef.Named javaType,
      List<Slot> slots,
      @Nullable EntityDecl entity,
      List<String> interfaces) {}

  /**
   * A view's GraphQL interface: the view's fields and oneof unions, without edges, typed as on the
   * view's own object type.
   *
   * @param interfaces the interfaces of the views it requires, transitively
   */
  record InterfaceDecl(Message view, String name, List<String> interfaces, List<Slot> slots) {}

  /**
   * A member of an input type: one GraphQL input field. Every input field is nullable unless it
   * carries {@code not_null}.
   */
  sealed interface InputSlot
      permits InputPlainSlot, InputMapSlot, InputOneofSlot, InputPlaceholderSlot {
    String name();

    @Nullable String comment();
  }

  /**
   * A scalar, enum or message field of an input type; a message's leaf is its input type.
   *
   * @param throughNullableView whether the field is reached through a flattened view that is not
   *     {@code not_null}: it may be omitted even when it is {@code not_null} in its view
   */
  record InputPlainSlot(Field field, String name, Leaf leaf, boolean throughNullableView)
      implements InputSlot {
    @Override
    public @Nullable String comment() {
      return field.comment();
    }
  }

  /** A map field of an input type, a list of entry input objects. */
  record InputMapSlot(Field field, String name, EntryDecl entry) implements InputSlot {
    @Override
    public @Nullable String comment() {
      return field.comment();
    }
  }

  /** A oneof's field of an input type, of the oneof's {@code @oneOf} input object. */
  record InputOneofSlot(String name, InputOneofDecl oneof) implements InputSlot {
    @Override
    public @Nullable String comment() {
      return null;
    }
  }

  /** The {@code _: Boolean} field of an input type without fields. */
  record InputPlaceholderSlot() implements InputSlot {
    @Override
    public String name() {
      return "_";
    }

    @Override
    public @Nullable String comment() {
      return null;
    }
  }

  /** One member of a oneof's input object. */
  record InputOneofMember(Field field, String name, Leaf leaf) {}

  /** A oneof's {@code @oneOf} input object. */
  record InputOneofDecl(String name, List<InputOneofMember> members) {}

  /** A message's GraphQL input type. */
  record InputDecl(Message message, String name, List<InputSlot> slots) {}

  /** The key a relationship matches when it names none and its target is not an entity. */
  private static final String DEFAULT_REF_KEY = "id";

  /** The suffix of an input type's name: {@code <OutputName>Input}. */
  private static final String INPUT_SUFFIX = "Input";

  private final ProtoFile file;
  private final FileTable table;
  private final GraphQlNames.TypeNames typeNames = new GraphQlNames.TypeNames();
  private final Map<String, ProtoFile> foreignModels = new HashMap<>();
  private final List<EnumDecl> enums = new ArrayList<>();
  private final List<InterfaceDecl> interfaces = new ArrayList<>();
  private final List<ObjectDecl> objects = new ArrayList<>();
  private final List<UnionDecl> unions = new ArrayList<>();
  private final List<EntryDecl> entries = new ArrayList<>();
  private final List<InputDecl> inputs = new ArrayList<>();
  private final List<InputOneofDecl> inputOneofs = new ArrayList<>();
  private final List<EntryDecl> inputEntries = new ArrayList<>();

  private final Set<String> plainTypes;
  private final GraphQlInputs graphqlInputs;

  private GraphQlModel(
      ProtoFile file, FileTable table, Set<String> plainTypes, GraphQlInputs graphqlInputs) {
    this.file = file;
    this.table = table;
    this.plainTypes = plainTypes;
    this.graphqlInputs = graphqlInputs;
  }

  /**
   * Decides the GraphQL schema of {@code file}.
   *
   * @param table the request's type table, to name and resolve types of other files
   * @throws IllegalStateException when the file cannot be expressed as a valid GraphQL schema
   */
  static GraphQlModel of(ProtoFile file, FileTable table) {
    return of(file, table, Set.of());
  }

  /**
   * As {@link #of(ProtoFile, FileTable)}, with the Java types in {@code plainTypes} left as {@code
   * String} instead of getting a scalar (the {@code graphql_plain_types} plugin parameter).
   */
  static GraphQlModel of(ProtoFile file, FileTable table, Set<String> plainTypes) {
    return of(file, table, plainTypes, GraphQlInputs.none());
  }

  /**
   * As {@link #of(ProtoFile, FileTable, Set)}, with the request's input index: a message that emits
   * an input type gets one, and a message that emits no regular type gets no object type.
   */
  static GraphQlModel of(
      ProtoFile file, FileTable table, Set<String> plainTypes, GraphQlInputs graphqlInputs) {
    GraphQlModel model = new GraphQlModel(file, table, plainTypes, graphqlInputs);
    model.build();
    return model;
  }

  /** The file's enum types: top-level first, then the nested ones in message order. */
  List<EnumDecl> enums() {
    return enums;
  }

  /** The file's view interfaces, in object order. */
  List<InterfaceDecl> interfaces() {
    return interfaces;
  }

  /** The file's object types, each message before its nested messages. */
  List<ObjectDecl> objects() {
    return objects;
  }

  /** The file's unions in object order. */
  List<UnionDecl> unions() {
    return unions;
  }

  /** The file's map entry types in object order. */
  List<EntryDecl> entries() {
    return entries;
  }

  /** The file's input types, each message before its nested messages. */
  List<InputDecl> inputs() {
    return inputs;
  }

  /** The file's oneof input objects in input order. */
  List<InputOneofDecl> inputOneofs() {
    return inputOneofs;
  }

  /** The file's map entry input types in input order. */
  List<EntryDecl> inputEntries() {
    return inputEntries;
  }

  /** Whether the file has anything to put in a schema. */
  boolean isEmpty() {
    return enums.isEmpty() && objects.isEmpty() && inputs.isEmpty();
  }

  /** Whether any object type of the file is a federation entity. */
  boolean hasEntities() {
    return objects.stream().anyMatch(o -> o.entity() != null);
  }

  // --- building ---

  private void build() {
    for (Enum e : file.enums()) {
      addEnum(e, List.of(e.name()), TypeRef.named(file.javaPackage(), JavaNames.cap(e.name())));
    }
    for (Message m : file.messages()) {
      addNestedEnums(m, List.of(m.name()));
    }
    for (Message m : file.messages()) {
      addMessage(m, List.of(m.name()));
    }
  }

  private void addNestedEnums(Message m, List<String> path) {
    for (Enum e : m.nestedEnums()) {
      List<String> enumPath = append(path, e.name());
      addEnum(e, enumPath, m.type().sub(JavaNames.cap(e.name())));
    }
    for (Message nested : m.nestedMessages()) {
      addNestedEnums(nested, append(path, nested.name()));
    }
  }

  private void addEnum(Enum e, List<String> path, TypeRef.Named javaType) {
    String name = GraphQlNames.typeName(path);
    typeNames.claim(name, "enum " + String.join(".", path));
    for (Enum.EnumConstant c : e.constants()) {
      GraphQlNames.requireEnumValue(c.name(), "enum value of " + String.join(".", path));
    }
    enums.add(new EnumDecl(name, e, javaType));
  }

  private void addMessage(Message m, List<String> path) {
    String where = "message " + String.join(".", path);
    String name = GraphQlNames.typeName(path);
    String protoFqn = protoFqn(path);
    if (graphqlInputs.emitsOutput(protoFqn)) {
      addObject(m, name, where);
      addInterface(m, name, where);
    }
    if (graphqlInputs.emitsInput(protoFqn)) {
      addInput(m, name, where);
    }
    for (Message nested : m.nestedMessages()) {
      addMessage(nested, append(path, nested.name()));
    }
  }

  private String protoFqn(List<String> path) {
    String relative = String.join(".", path);
    return file.protoPackage().isEmpty() ? relative : file.protoPackage() + "." + relative;
  }

  private void addObject(Message m, String name, String where) {
    typeNames.claim(name, where);

    List<Slot> slots = new ArrayList<>();
    List<UnionDecl> declaredUnions = new ArrayList<>();
    addSlots(m, where, new DerivedTypes(name, true), List.of(), true, slots, declaredUnions);
    if (slots.isEmpty()) {
      slots.add(new PlaceholderSlot());
    }
    requireSlotNames(where, slots);

    objects.add(
        new ObjectDecl(m, name, m.type(), List.copyOf(slots), entityOf(m), implementedBy(m)));
    // The unions and entries of this message were claimed above; record them in object order
    // after the object itself so the schema lists a message before what it introduces.
    unions.addAll(declaredUnions);
  }

  /**
   * The GraphQL type that owns the derived types (unions, union wrappers, map entry types) of the
   * fields being expanded, and whether this model declares them. A view with an interface declares
   * them on its own object type in its own file, and every type that flattens it reuses them.
   */
  private record DerivedTypes(String owner, boolean declared) {}

  /**
   * Adds the slots of {@code m}: its fields, each followed by its edge when {@code edges}, then its
   * oneof unions. A flattened field adds the slots of its view instead, transitively. {@code
   * viewPath} holds the flattened fields that lead to {@code m}, outermost first. The unions this
   * model declares are added to {@code declaredUnions}.
   */
  private void addSlots(
      Message m,
      String where,
      DerivedTypes derived,
      List<Field> viewPath,
      boolean edges,
      List<Slot> slots,
      List<UnionDecl> declaredUnions) {
    boolean throughNullableView = viewPath.stream().anyMatch(GraphQlModel::isNullableView);
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null) {
        String viewName = flattenedInterfaceName(f, flattened);
        DerivedTypes viewDerived =
            viewName == null ? derived : new DerivedTypes(objectNameOfView(f), false);
        addSlots(
            flattened.view(),
            where,
            viewDerived,
            append(viewPath, f),
            edges,
            slots,
            declaredUnions);
        continue;
      }
      FieldShape shape = f.shape();
      if (shape instanceof FieldShape.Map map) {
        EntryDecl entry = entryOf(derived.owner(), f, map, "Entry", false);
        if (derived.declared()) {
          typeNames.claim(entry.name(), "the map entry of field " + where + "." + f.name());
          entries.add(entry);
        }
        slots.add(new MapSlot(f, f.jsonName(), entry, throughNullableView));
      } else {
        slots.add(new PlainSlot(f, f.jsonName(), leafOf(shape), viewPath));
      }
      if (edges) {
        addEdge(f, throughNullableView, slots);
      }
    }
    for (Oneof oneof : m.oneofs()) {
      UnionDecl union = unionOf(derived.owner(), oneof, where, derived.declared());
      if (union == null) {
        continue;
      }
      if (derived.declared()) {
        declaredUnions.add(union);
      }
      slots.add(new UnionSlot(oneof, oneof.jsonProperty(), union));
    }
  }

  // --- view interfaces ---

  /** Adds the interface of {@code m} when it is a view that has one; {@code name} is its type. */
  private void addInterface(Message m, String name, String where) {
    String interfaceName = interfaceName(m);
    if (interfaceName == null) {
      return;
    }
    typeNames.claim(interfaceName, "the view interface of " + where);
    List<Slot> slots = new ArrayList<>();
    addSlots(m, where, new DerivedTypes(name, false), List.of(), false, slots, new ArrayList<>());
    Set<String> required = new LinkedHashSet<>();
    addRequiredInterfaces(m, required);
    interfaces.add(new InterfaceDecl(m, interfaceName, List.copyOf(required), List.copyOf(slots)));
  }

  /**
   * The GraphQL interface of {@code view}, named like its Java view interface, or {@code null} when
   * it has none: it is no view, it is declared {@link GraphQlUsage#INPUT} (it has no object type to
   * declare the interface's union and entry types), or it has no field (an interface needs one).
   */
  private static @Nullable String interfaceName(Message view) {
    TypeRef.Named iface = view.viewInterface();
    if (iface == null || view.graphqlUsage() == GraphQlUsage.INPUT || !hasLeaves(view)) {
      return null;
    }
    return GraphQlNames.typeName(append(iface.enclosing(), iface.shortName()));
  }

  /** Whether {@code m} exposes a field: its own, a oneof or one of a view it flattens. */
  private static boolean hasLeaves(Message m) {
    if (!m.oneofs().isEmpty()) {
      return true;
    }
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null || hasLeaves(flattened.view())) {
        return true;
      }
    }
    return false;
  }

  /**
   * The GraphQL interface of the view the flattened field {@code f} holds, or {@code null} when it
   * has none (see {@link #interfaceName(Message)}) or no schema declares it: the view's file is
   * generated in this run with the GraphQL bridge off, or is imported and sets {@code
   * (recordbuf.graphql) = false}. A composite then declares the view's union and entry types itself
   * and implements no interface for it. A view of an imported file without that option keeps its
   * interface: the view's module must generate its GraphQL schema.
   */
  private @Nullable String flattenedInterfaceName(Field f, FlattenedView flattened) {
    String name = interfaceName(flattened.view());
    String target = f.flattenTarget();
    String fileName = target == null ? null : table.fileNameOf(target);
    if (name == null || fileName == null || fileName.equals(file.fileName())) {
      return name;
    }
    if (graphqlInputs.graphqlOff(fileName)) {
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
  private String objectNameOfView(Field f) {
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
  private List<String> implementedBy(Message m) {
    Set<String> out = new LinkedHashSet<>();
    String own = interfaceName(m);
    if (own != null) {
      out.add(own);
    }
    addRequiredInterfaces(m, out);
    return List.copyOf(out);
  }

  /** Adds the interface of each view {@code m} requires, transitively, to {@code out}. */
  private void addRequiredInterfaces(Message m, Set<String> out) {
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null || !flattened.required()) {
        continue;
      }
      String name = flattenedInterfaceName(f, flattened);
      if (name != null) {
        out.add(name);
      }
      addRequiredInterfaces(flattened.view(), out);
    }
  }

  // --- inputs ---

  /** Adds the input type {@code <name>Input} of {@code m}; {@code name} is its output name. */
  private void addInput(Message m, String name, String where) {
    String inputName = name + INPUT_SUFFIX;
    typeNames.claim(inputName, "the input of " + where);

    List<InputSlot> slots = new ArrayList<>();
    List<InputOneofDecl> oneofInputs = new ArrayList<>();
    addInputSlots(m, name, where, false, slots, oneofInputs);
    if (slots.isEmpty()) {
      slots.add(new InputPlaceholderSlot());
    }
    requireInputSlotNames(where, slots);

    inputs.add(new InputDecl(m, inputName, List.copyOf(slots)));
    inputOneofs.addAll(oneofInputs);
  }

  /**
   * Adds the input slots of {@code m}: its fields, then its oneof inputs, named after {@code
   * ownerName}. A flattened field adds the input slots of its view instead, transitively: an input
   * type has no interface, so a composite's input declares every type it introduces itself.
   */
  private void addInputSlots(
      Message m,
      String ownerName,
      String where,
      boolean throughNullableView,
      List<InputSlot> slots,
      List<InputOneofDecl> oneofInputs) {
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened != null) {
        addInputSlots(
            flattened.view(),
            ownerName,
            where,
            throughNullableView || !flattened.required(),
            slots,
            oneofInputs);
        continue;
      }
      FieldShape shape = f.shape();
      if (shape instanceof FieldShape.Map map) {
        EntryDecl entry = entryOf(ownerName, f, map, "EntryInput", true);
        typeNames.claim(entry.name(), "the map entry input of field " + where + "." + f.name());
        inputEntries.add(entry);
        slots.add(new InputMapSlot(f, f.jsonName(), entry));
      } else {
        slots.add(new InputPlainSlot(f, f.jsonName(), inputLeafOf(shape), throughNullableView));
      }
    }
    for (Oneof oneof : m.oneofs()) {
      InputOneofDecl decl = inputOneofOf(ownerName, oneof, where);
      if (decl == null) {
        continue;
      }
      oneofInputs.add(decl);
      slots.add(new InputOneofSlot(oneof.jsonProperty(), decl));
    }
  }

  private @Nullable InputOneofDecl inputOneofOf(String ownerName, Oneof oneof, String where) {
    List<InputOneofMember> members = new ArrayList<>();
    for (Field member : oneof.members()) {
      members.add(new InputOneofMember(member, member.jsonName(), inputLeafOf(member.shape())));
    }
    if (members.isEmpty()) {
      return null;
    }
    String inputName = ownerName + oneof.ifaceName() + INPUT_SUFFIX;
    typeNames.claim(inputName, "the input of oneof " + where + "." + oneof.name());
    Set<String> seen = new HashSet<>();
    for (InputOneofMember member : members) {
      GraphQlNames.requireName(member.name(), "field name in the input of oneof " + where);
      if (!seen.add(member.name())) {
        throw new IllegalStateException(
            "GraphQL: the input of oneof "
                + where
                + "."
                + oneof.name()
                + " has two fields named \""
                + member.name()
                + "\"");
      }
    }
    return new InputOneofDecl(inputName, List.copyOf(members));
  }

  private static void requireInputSlotNames(String where, List<InputSlot> slots) {
    Set<String> seen = new HashSet<>();
    for (InputSlot s : slots) {
      GraphQlNames.requireName(s.name(), "field name in the input of " + where);
      if (!seen.add(s.name())) {
        throw new IllegalStateException(
            "GraphQL: the input of " + where + " has two fields named \"" + s.name() + "\"");
      }
    }
  }

  /**
   * The leaf of one input element: as {@link #leafOf}, except that a generated message is its input
   * type. A well-known type keeps its scalar.
   */
  private Leaf inputLeafOf(FieldShape shape) {
    if (shape instanceof FieldShape.Message(String protoFqn)) {
      return Leaf.plain(GraphQlNames.typeNameOf(table, protoFqn) + INPUT_SUFFIX);
    }
    return leafOf(shape);
  }

  private static <T> List<T> append(List<T> path, T element) {
    List<T> out = new ArrayList<>(path);
    out.add(element);
    return out;
  }

  private static void requireSlotNames(String where, List<Slot> slots) {
    Set<String> seen = new HashSet<>();
    for (Slot s : slots) {
      GraphQlNames.requireName(s.name(), "field name in " + where);
      if (!seen.add(s.name())) {
        throw new IllegalStateException(
            "GraphQL: " + where + " has two fields named \"" + s.name() + "\"");
      }
    }
  }

  // --- fields ---

  /** The leaf of one element: a scalar, an enum, a message or a well-known type. */
  Leaf leafOf(FieldShape shape) {
    return switch (shape) {
      case FieldShape.Scalar scalar -> {
        String javaType = scalar.formatJavaType();
        yield javaType != null
            ? new Leaf(formatScalar(javaType), TypeRef.of(javaType), false)
            : Leaf.plain(GraphQlNames.scalarOf(scalar.proto()));
      }
      case FieldShape.Enum(String protoFqn) -> Leaf.plain(GraphQlNames.typeNameOf(table, protoFqn));
      case FieldShape.Message(String protoFqn) ->
          Leaf.plain(GraphQlNames.typeNameOf(table, protoFqn));
      case FieldShape.Wkt(WellKnownType wkt) -> wktLeaf(wkt);
      case FieldShape.Map _ ->
          throw new IllegalStateException("GraphQL: no GraphQL type for a MAP element");
    };
  }

  private String formatScalar(String javaType) {
    String scalar = plainTypes.contains(javaType) ? null : GraphQlNames.scalarOfJavaType(javaType);
    return scalar != null ? scalar : "String";
  }

  private static Leaf wktLeaf(WellKnownType wkt) {
    return switch (wkt) {
      case TIMESTAMP -> Leaf.plain("DateTime");
      case DURATION -> Leaf.plain("Duration");
      case FIELD_MASK -> new Leaf("String", null, true);
      case EMPTY, STRUCT, VALUE, LIST_VALUE, ANY, NULL_VALUE -> Leaf.plain("JSON");
      case BYTES_VALUE -> Leaf.plain("Bytes");
      case BOOL_VALUE -> Leaf.plain("Boolean");
      case INT32_VALUE, UINT32_VALUE -> Leaf.plain("Int");
      case INT64_VALUE, UINT64_VALUE -> Leaf.plain("Long");
      case FLOAT_VALUE, DOUBLE_VALUE -> Leaf.plain("Float");
      case STRING_VALUE -> Leaf.plain("String");
    };
  }

  /**
   * The entry type of a map field: {@code <Owner><Field><suffix>}. On input its message values are
   * input types.
   */
  private EntryDecl entryOf(
      String ownerName, Field f, FieldShape.Map map, String suffix, boolean input) {
    String entryName = ownerName + GraphQlNames.pascal(f.name()) + suffix;
    Leaf key = leafOf(map.key());
    Leaf value = input ? inputLeafOf(map.value()) : leafOf(map.value());
    // A message or well-known-type value is nullable; a scalar or enum value is not.
    boolean valueNonNull =
        switch (map.value()) {
          case FieldShape.Message _, FieldShape.Wkt _ -> false;
          case FieldShape.Scalar _, FieldShape.Enum _ -> true;
        };
    return new EntryDecl(entryName, f, key, value, valueNonNull);
  }

  // --- edges and entities ---

  private void addEdge(Field f, boolean throughNullableView, List<Slot> slots) {
    Ref ref = f.ref();
    if (ref == null) {
      return;
    }
    Message target = messageByProtoFqn(ref.target());
    String targetType = GraphQlNames.typeNameOf(table, ref.target());
    String stubKeyMethod = null;
    if (target.entity() != null && !target.entity().resolvable()) {
      stubKeyMethod = fieldByProtoName(target, ref.key()).javaName();
    }
    String defaultKey = target.entity() != null ? target.entity().field() : DEFAULT_REF_KEY;
    String loaderKey = ref.key().equals(defaultKey) ? null : ref.key();
    slots.add(
        new EdgeSlot(
            f,
            ref.edge(),
            targetType,
            target.type(),
            f.isRepeated(),
            stubKeyMethod,
            loaderKey,
            throughNullableView,
            idViewOf(f)));
  }

  /** The id view record {@code f} holds, per element; {@code null} for a scalar id. */
  private static @Nullable TypeRef idViewOf(Field f) {
    return f.shape() instanceof FieldShape.Message ? FieldCodecs.elementType(f) : null;
  }

  private static @Nullable EntityDecl entityOf(Message m) {
    if (m.entity() == null) {
      return null;
    }
    Field key = fieldByProtoName(m, m.entity().field());
    FlattenedView flattened = key.flattened();
    if (flattened != null) {
      List<String> leaves = new ArrayList<>();
      addKeyLeaves(flattened.view(), leaves);
      return new EntityDecl(
          List.copyOf(leaves),
          m.entity().resolvable(),
          flattened.view().type(),
          key.javaName(),
          true);
    }
    return new EntityDecl(
        List.of(key.jsonName()),
        m.entity().resolvable(),
        TypeRefs.boxed(key.type()),
        key.javaName(),
        false);
  }

  /**
   * Adds the flat GraphQL names of the id view {@code view}'s leaves, transitively, in the order
   * its composite's object type lists them. Relations has checked they are all singular scalars.
   */
  private static void addKeyLeaves(Message view, List<String> out) {
    for (Field f : view.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        out.add(f.jsonName());
      } else {
        addKeyLeaves(flattened.view(), out);
      }
    }
  }

  private static Field fieldByProtoName(Message m, String protoName) {
    for (Field f : m.fields()) {
      if (f.name().equals(protoName)) {
        return f;
      }
    }
    throw new IllegalStateException(
        "GraphQL: message " + m.name() + " has no field \"" + protoName + "\"");
  }

  // --- oneofs ---

  /**
   * The union of {@code oneof}, owned by the type {@code ownerName}. When {@code declared} is false
   * the union and its wrapper types are another type's: they are described, not claimed.
   */
  private @Nullable UnionDecl unionOf(
      String ownerName, Oneof oneof, String where, boolean declared) {
    String unionName = ownerName + oneof.ifaceName();
    List<Field> members = oneof.members();
    if (declared) {
      typeNames.claim(unionName, "the union of oneof " + where + "." + oneof.name());
    }

    Map<String, Integer> casesPerType = new HashMap<>();
    for (Field member : members) {
      casesPerType.merge(typeKey(member), 1, Integer::sum);
    }
    List<UnionCase> cases = new ArrayList<>();
    for (Field member : members) {
      boolean identity = oneof.isIdentity(member);
      boolean shared = casesPerType.getOrDefault(typeKey(member), 0) > 1;
      String directFqn =
          member.shape() instanceof FieldShape.Message(String protoFqn) && !shared
              ? protoFqn
              : null;
      boolean direct = directFqn != null;
      if (identity && shared) {
        throw new IllegalStateException(
            "GraphQL: oneof "
                + where
                + "."
                + oneof.name()
                + " has several cases of type "
                + typeKey(member)
                + ", and the case "
                + member.name()
                + " is an identity subtype, so a GraphQL type resolver could not tell the cases apart");
      }
      String typeName =
          directFqn != null
              ? GraphQlNames.typeNameOf(table, directFqn)
              : unionName + GraphQlNames.pascal(member.name());
      if (!direct && declared) {
        typeNames.claim(
            typeName,
            "the wrapper of case " + member.name() + " of oneof " + where + "." + oneof.name());
      }
      TypeRef.Named wrapperRecord = oneof.iface().sub(Oneof.valueRecordName(member));
      Leaf valueLeaf = leafOf(member.shape());
      cases.add(new UnionCase(member, typeName, !direct, identity, wrapperRecord, valueLeaf));
    }
    return new UnionDecl(unionName, oneof, List.copyOf(cases), List.of());
  }

  /**
   * The type a oneof member holds, as a string: the proto scalar name or the message, enum or
   * well-known-type FQN. Two members with the same key are cases of one type, whatever their
   * format.
   */
  private static String typeKey(Field member) {
    return switch (member.shape()) {
      case FieldShape.Scalar scalar -> scalar.proto().protoName();
      case FieldShape.Enum(String protoFqn) -> protoFqn;
      case FieldShape.Message(String protoFqn) -> protoFqn;
      case FieldShape.Wkt(WellKnownType wkt) -> wkt.fqn();
      case FieldShape.Map _ ->
          throw new IllegalStateException("GraphQL: a map cannot be a oneof member");
    };
  }

  // --- lookup of messages in other files ---

  /** The message with proto FQN {@code protoFqn}, which may be declared in another file. */
  private Message messageByProtoFqn(String protoFqn) {
    String fileName = table.fileNameOf(protoFqn);
    if (fileName == null) {
      throw new IllegalStateException(
          "GraphQL: message \"" + protoFqn + "\" is not declared in any file of this request");
    }
    ProtoFile declaring =
        fileName.equals(file.fileName())
            ? file
            : foreignModels.computeIfAbsent(fileName, this::loadForeign);
    Message found = find(declaring.messages(), declaring.protoPackage(), protoFqn);
    if (found == null) {
      throw new IllegalStateException(
          "GraphQL: message \"" + protoFqn + "\" is not declared in " + fileName);
    }
    return found;
  }

  private ProtoFile loadForeign(String fileName) {
    FileDescriptorProto fdp = table.byName(fileName);
    if (fdp == null) {
      throw new IllegalStateException("GraphQL: file not found: " + fileName);
    }
    return new ModelLoader(table, table.javaPackage(fdp)).load(fdp);
  }

  private static @Nullable Message find(List<Message> messages, String scope, String protoFqn) {
    for (Message m : messages) {
      String fqn = scope.isEmpty() ? m.name() : scope + "." + m.name();
      if (fqn.equals(protoFqn)) {
        return m;
      }
      if (protoFqn.startsWith(fqn + ".")) {
        Message nested = find(m.nestedMessages(), fqn, protoFqn);
        if (nested != null) {
          return nested;
        }
      }
    }
    return null;
  }
}
