package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldKind;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.JavaNames;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.model.Ref;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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

  /** A federation entity key, as the {@code @key} directive and the entity handler use it. */
  record EntityDecl(String keyName, boolean resolvable, TypeRef keyType, String keyBuilderMethod) {}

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

  /** A scalar, enum or message field. */
  record PlainSlot(Field field, String name, Leaf leaf) implements Slot {
    @Override
    public @Nullable String comment() {
      return field.comment();
    }
  }

  /** A map field, a list of entry objects. */
  record MapSlot(Field field, String name, EntryDecl entry) implements Slot {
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
   */
  record EdgeSlot(
      Field idField,
      String name,
      String targetType,
      TypeRef.Named targetRecord,
      boolean many,
      @Nullable String stubKeyMethod,
      @Nullable String loaderKey)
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

  /** A message's GraphQL object type. */
  record ObjectDecl(
      Message message,
      String name,
      TypeRef.Named javaType,
      List<Slot> slots,
      @Nullable EntityDecl entity) {}

  /**
   * A member of an input type: one GraphQL input field. Every input field is nullable unless it
   * carries {@code not_null}.
   */
  sealed interface InputSlot
      permits InputPlainSlot, InputMapSlot, InputOneofSlot, InputPlaceholderSlot {
    String name();

    @Nullable String comment();
  }

  /** A scalar, enum or message field of an input type; a message's leaf is its input type. */
  record InputPlainSlot(Field field, String name, Leaf leaf) implements InputSlot {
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
    for (Field f : m.fields()) {
      if (f.jsonIgnored()) {
        addEdge(f, slots);
        continue;
      }
      if (f.isMap()) {
        EntryDecl entry = entryOf(name, f, "Entry", false);
        typeNames.claim(entry.name(), "the map entry of field " + where + "." + f.name());
        entries.add(entry);
        slots.add(new MapSlot(f, f.jsonName(), entry));
      } else {
        Leaf leaf = leafOf(f.kind(), f.typeUrl(), f.javaType());
        slots.add(new PlainSlot(f, f.jsonName(), leaf));
      }
      addEdge(f, slots);
    }
    for (Oneof oneof : m.oneofs()) {
      UnionDecl union = unionOf(name, oneof, where);
      if (union == null) continue;
      slots.add(new UnionSlot(oneof, oneofFieldName(oneof), union));
    }
    if (slots.isEmpty()) {
      slots.add(new PlaceholderSlot());
    }
    requireSlotNames(where, slots);

    objects.add(new ObjectDecl(m, name, m.type(), List.copyOf(slots), entityOf(m, where)));
    // The unions and entries of this message were claimed above; record them in object order
    // after the object itself so the schema lists a message before what it introduces.
    for (Slot s : slots) {
      if (s instanceof UnionSlot u) unions.add(u.union());
    }
  }

  private static String oneofFieldName(Oneof oneof) {
    return oneof.jsonOneof() != null ? oneof.jsonOneof() : oneof.componentName();
  }

  // --- inputs ---

  /** Adds the input type {@code <name>Input} of {@code m}; {@code name} is its output name. */
  private void addInput(Message m, String name, String where) {
    String inputName = name + INPUT_SUFFIX;
    typeNames.claim(inputName, "the input of " + where);

    List<InputSlot> slots = new ArrayList<>();
    for (Field f : m.fields()) {
      if (f.jsonIgnored()) continue;
      if (f.isMap()) {
        EntryDecl entry = entryOf(name, f, "EntryInput", true);
        typeNames.claim(entry.name(), "the map entry input of field " + where + "." + f.name());
        inputEntries.add(entry);
        slots.add(new InputMapSlot(f, f.jsonName(), entry));
      } else {
        slots.add(
            new InputPlainSlot(f, f.jsonName(), inputLeafOf(f.kind(), f.typeUrl(), f.javaType())));
      }
    }
    List<InputOneofDecl> oneofInputs = new ArrayList<>();
    for (Oneof oneof : m.oneofs()) {
      InputOneofDecl decl = inputOneofOf(name, oneof, where);
      if (decl == null) continue;
      oneofInputs.add(decl);
      slots.add(new InputOneofSlot(oneofFieldName(oneof), decl));
    }
    if (slots.isEmpty()) {
      slots.add(new InputPlaceholderSlot());
    }
    requireInputSlotNames(where, slots);

    inputs.add(new InputDecl(m, inputName, List.copyOf(slots)));
    inputOneofs.addAll(oneofInputs);
  }

  private @Nullable InputOneofDecl inputOneofOf(String ownerName, Oneof oneof, String where) {
    List<InputOneofMember> members = new ArrayList<>();
    for (Field member : oneof.members()) {
      if (member.jsonIgnored()) continue;
      members.add(
          new InputOneofMember(
              member,
              member.jsonName(),
              inputLeafOf(member.kind(), member.typeUrl(), member.javaType())));
    }
    if (members.isEmpty()) return null;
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

  private void requireInputSlotNames(String where, List<InputSlot> slots) {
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
  private Leaf inputLeafOf(FieldKind kind, String typeUrl, @Nullable String javaType) {
    if (kind == FieldKind.MESSAGE && WellKnownTypes.resolve(typeUrl) == null) {
      return Leaf.plain(GraphQlNames.typeNameOf(table, typeUrl) + INPUT_SUFFIX);
    }
    return leafOf(kind, typeUrl, javaType);
  }

  private static List<String> append(List<String> path, String name) {
    List<String> out = new ArrayList<>(path);
    out.add(name);
    return out;
  }

  private void requireSlotNames(String where, List<Slot> slots) {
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

  /** The leaf of one element: a scalar, an enum or a message (a well-known type included). */
  Leaf leafOf(FieldKind kind, String typeUrl, @Nullable String javaType) {
    return switch (kind) {
      case SCALAR ->
          javaType != null
              ? new Leaf(formatScalar(javaType), TypeRef.of(javaType), false)
              : Leaf.plain(GraphQlNames.scalarOf(typeUrl));
      case ENUM -> Leaf.plain(GraphQlNames.typeNameOf(table, typeUrl));
      case MESSAGE -> messageLeaf(typeUrl);
      case MAP ->
          throw new IllegalStateException("GraphQL: no GraphQL type for a " + kind + " element");
    };
  }

  private String formatScalar(String javaType) {
    String scalar = plainTypes.contains(javaType) ? null : GraphQlNames.scalarOfJavaType(javaType);
    return scalar != null ? scalar : "String";
  }

  private Leaf messageLeaf(String typeUrl) {
    WellKnownType wkt = WellKnownTypes.resolve(typeUrl);
    if (wkt == null) {
      return Leaf.plain(GraphQlNames.typeNameOf(table, typeUrl));
    }
    return switch (wkt.kind()) {
      case DYNAMIC_UNSUPPORTED -> Leaf.plain("JSON");
      case BYTES_WRAPPER -> Leaf.plain("Bytes");
      case WRAPPER -> Leaf.plain(wrapperScalar(wkt));
      case STRUCTURED ->
          switch (wkt.fqn()) {
            case "google.protobuf.Timestamp" -> Leaf.plain("DateTime");
            case "google.protobuf.Duration" -> Leaf.plain("Duration");
            case "google.protobuf.FieldMask" -> new Leaf("String", null, true);
            default -> Leaf.plain("JSON");
          };
    };
  }

  private static String wrapperScalar(WellKnownType wkt) {
    TypeRef javaType = wkt.javaType();
    if (javaType == null) {
      throw new IllegalStateException("GraphQL: wrapper " + wkt.fqn() + " has no Java type");
    }
    return switch (javaType.fqn()) {
      case "java.lang.Boolean" -> "Boolean";
      case "java.lang.Integer" -> "Int";
      case "java.lang.Long" -> "Long";
      case "java.lang.Float", "java.lang.Double" -> "Float";
      case "java.lang.String" -> "String";
      default ->
          throw new IllegalStateException(
              "GraphQL: wrapper " + wkt.fqn() + " has no GraphQL type for " + javaType.fqn());
    };
  }

  /**
   * The entry type of a map field: {@code <Owner><Field><suffix>}. On input its message values are
   * input types.
   */
  private EntryDecl entryOf(String ownerName, Field f, String suffix, boolean input) {
    String entryName = ownerName + GraphQlNames.pascal(f.name()) + suffix;
    FieldKind valueKind = f.mapValueKind();
    String mapKey = f.mapKey();
    String mapValue = f.mapValue();
    if (valueKind == null || mapKey == null || mapValue == null) {
      throw new IllegalStateException("GraphQL: map field " + f.name() + " has no entry types");
    }
    Leaf key = leafOf(FieldKind.SCALAR, mapKey, f.mapKeyJavaType());
    Leaf value =
        input
            ? inputLeafOf(valueKind, mapValue, f.mapValueJavaType())
            : leafOf(valueKind, mapValue, f.mapValueJavaType());
    return new EntryDecl(entryName, f, key, value, valueKind != FieldKind.MESSAGE);
  }

  // --- edges and entities ---

  private void addEdge(Field f, List<Slot> slots) {
    Ref ref = f.ref();
    if (ref == null) return;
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
            f, ref.edge(), targetType, target.type(), f.isRepeated(), stubKeyMethod, loaderKey));
  }

  private @Nullable EntityDecl entityOf(Message m, String where) {
    if (m.entity() == null) return null;
    Field key = fieldByProtoName(m, m.entity().field());
    if (key.jsonIgnored()) {
      throw new IllegalStateException(
          "GraphQL: the entity key \""
              + key.name()
              + "\" of "
              + where
              + " is json_ignored, so it is not in the schema");
    }
    return new EntityDecl(
        key.jsonName(), m.entity().resolvable(), TypeRefs.boxed(key.type()), key.javaName());
  }

  private static Field fieldByProtoName(Message m, String protoName) {
    for (Field f : m.fields()) {
      if (f.name().equals(protoName)) return f;
    }
    throw new IllegalStateException(
        "GraphQL: message " + m.name() + " has no field \"" + protoName + "\"");
  }

  // --- oneofs ---

  private @Nullable UnionDecl unionOf(String ownerName, Oneof oneof, String where) {
    String unionName = ownerName + oneof.ifaceName();
    List<Field> visible = new ArrayList<>();
    List<Field> hidden = new ArrayList<>();
    for (Field member : oneof.members()) {
      (member.jsonIgnored() ? hidden : visible).add(member);
    }
    if (visible.isEmpty()) return null;
    typeNames.claim(unionName, "the union of oneof " + where + "." + oneof.name());

    Map<String, Integer> casesPerType = new HashMap<>();
    for (Field member : visible) {
      casesPerType.merge(member.typeUrl(), 1, Integer::sum);
    }
    List<UnionCase> cases = new ArrayList<>();
    for (Field member : visible) {
      boolean identity = oneof.isIdentity(member);
      boolean shared = casesPerType.getOrDefault(member.typeUrl(), 0) > 1;
      boolean direct =
          member.kind() == FieldKind.MESSAGE
              && WellKnownTypes.resolve(member.typeUrl()) == null
              && !shared;
      if (identity && shared) {
        throw new IllegalStateException(
            "GraphQL: oneof "
                + where
                + "."
                + oneof.name()
                + " has several cases of type "
                + member.typeUrl()
                + ", and the case "
                + member.name()
                + " is an identity subtype, so a GraphQL type resolver could not tell the cases apart");
      }
      String typeName =
          direct
              ? GraphQlNames.typeNameOf(table, member.typeUrl())
              : unionName + GraphQlNames.pascal(member.name());
      if (!direct) {
        typeNames.claim(
            typeName,
            "the wrapper of case " + member.name() + " of oneof " + where + "." + oneof.name());
      }
      TypeRef.Named wrapperRecord = oneof.iface().sub(Oneof.valueRecordName(member));
      Leaf valueLeaf = leafOf(member.kind(), member.typeUrl(), member.javaType());
      cases.add(new UnionCase(member, typeName, !direct, identity, wrapperRecord, valueLeaf));
    }
    return new UnionDecl(unionName, oneof, List.copyOf(cases), List.copyOf(hidden));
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
      if (fqn.equals(protoFqn)) return m;
      if (protoFqn.startsWith(fqn + ".")) {
        Message nested = find(m.nestedMessages(), fqn, protoFqn);
        if (nested != null) return nested;
      }
    }
    return null;
  }
}
