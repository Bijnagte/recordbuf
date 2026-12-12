package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.J;
import bijnagte.recordbuf.codegen.source.Lambda;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.core.GeneratedDocs;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Maps one proto file's GraphQL schema to its generated wiring class, {@code
 * <FileStem>GraphQlWiring}: a final class implementing the runtime's {@code GraphQlFileWiring} that
 * makes the file's {@code .graphqls} executable over its records.
 *
 * <p>Every field of every object type gets an explicit data fetcher, so graphql-java never falls
 * back to reflective property access: the fetcher reads the record accessor and applies what the
 * field needs, such as a format conversion, the map-to-entry adaptation, the oneof's unwrapping or
 * an edge's loader lookup. A oneof union gets a type resolver over the permitted Java types, a
 * wrapper object type reads its {@code value} from the {@code Unwrapable} record, and an enum gets
 * its values provider. The class only references graphql-java and the recordbuf runtime modules.
 *
 * <p>A view interface gets no type resolver here: its implementing types can be in other files. The
 * class lists the file's interfaces and the record class of each object type that implements one,
 * and the runtime's {@code RecordbufGraphQl.configure} merges them across files into one
 * class-based resolver per interface. A composite's fields read its flat accessors, null-guarded
 * where the field is reached through a view that is not {@code not_null}.
 *
 * <p>Fetchers and type resolvers are codegen {@link Lambda}s: an expression lambda where the value
 * is one expression, a block lambda of {@link Element}s ({@code LocalVar}, {@code If}, {@code
 * Return}, {@code Throw}) where it needs statements. Expressions are {@link RawExpr} templates
 * whose types ({@code @T}), identifiers ({@code @N}), string literals ({@code @S}) and
 * sub-expressions ({@code @E}) are kinded arguments. The templates name the lambda parameters
 * {@code env} and {@code type}, which the lambdas declare.
 */
public final class GraphQlWiringSourceMapping {

  private static final TypeRef GRAPHQL_FILE_WIRING =
      TypeRef.of("bijnagte.recordbuf.graphql.GraphQlFileWiring");
  private static final TypeRef SOURCES = TypeRef.of("bijnagte.recordbuf.graphql.Sources");
  private static final TypeRef EDGES = TypeRef.of("bijnagte.recordbuf.graphql.Edges");
  private static final TypeRef DATA_LOADERS = TypeRef.of("bijnagte.recordbuf.graphql.DataLoaders");
  private static final TypeRef ENTITY_HANDLER =
      TypeRef.of("bijnagte.recordbuf.graphql.EntityHandler");
  private static final TypeRef JSON_FIELD_MASK =
      TypeRef.of("bijnagte.recordbuf.json.JsonFieldMask");
  private static final TypeRef.Named RUNTIME_WIRING_BUILDER =
      TypeRef.named("graphql.schema.idl", "RuntimeWiring").sub("Builder");
  private static final TypeRef.Named MAP_ENTRY = TypeRefs.MAP.sub("Entry");
  private static final TypeRef ILLEGAL_STATE = TypeRef.of("java.lang.IllegalStateException");

  private GraphQlWiringSourceMapping() {}

  /**
   * The wiring class source for {@code file}.
   *
   * @param table the request's type table
   * @param formatter the formatter the rendered source passes through
   * @return the formatted Java source
   * @throws IllegalStateException when the file cannot be expressed as a valid GraphQL schema
   */
  public static String generate(ProtoFile file, FileTable table, Formatter formatter) {
    return generate(file, table, Set.of(), formatter);
  }

  /**
   * As {@link #generate(ProtoFile, FileTable, Formatter)}, leaving the Java types in {@code
   * plainTypes} as {@code String}.
   */
  public static String generate(
      ProtoFile file, FileTable table, Set<String> plainTypes, Formatter formatter) {
    return generate(file, table, plainTypes, GraphQlInputs.none(), formatter);
  }

  /**
   * As {@link #generate(ProtoFile, FileTable, Set, Formatter)}, with the request's input index: a
   * message that emits no regular type gets no object wiring.
   */
  public static String generate(
      ProtoFile file,
      FileTable table,
      Set<String> plainTypes,
      GraphQlInputs graphqlInputs,
      Formatter formatter) {
    return render(file, GraphQlModel.of(file, table, plainTypes, graphqlInputs), formatter);
  }

  static String render(ProtoFile file, GraphQlModel model, Formatter formatter) {
    String className = GraphQlNames.wiringClassName(file);
    String pkg = file.javaPackage();

    Method.Builder configure =
        J.method("configure")
            .override()
            .public_()
            .param(RUNTIME_WIRING_BUILDER, "wiring")
            .javadoc(
                J.doc(
                    "Registers the data fetchers, type resolvers and enum values of @S0.",
                    file.fileName()));
    List<Method> wireMethods = new ArrayList<>();
    for (GraphQlModel.EnumDecl e : model.enums()) {
      addWire(configure, wireMethods, e.name(), enumWiring(e));
    }
    for (GraphQlModel.ObjectDecl o : model.objects()) {
      addWire(configure, wireMethods, o.name(), objectWiring(o));
    }
    for (GraphQlModel.UnionDecl u : model.unions()) {
      addWire(configure, wireMethods, u.name(), unionWiring(u));
      for (GraphQlModel.UnionCase c : u.cases()) {
        if (c.wrapperType()) {
          addWire(configure, wireMethods, c.typeName(), wrapperWiring(c));
        }
      }
    }
    for (GraphQlModel.EntryDecl e : model.entries()) {
      addWire(configure, wireMethods, e.name(), entryWiring(e));
    }

    ClassSpec.Builder wiring =
        J.classType(TypeRef.named(pkg, className))
            .public_()
            .final_()
            .javadoc(
                GeneratedDocs.type(
                    null,
                    J.doc(
                        "GraphQL wiring for @S0: its data fetchers, type resolvers and enum"
                            + " values.",
                        file.fileName())))
            .implement(GRAPHQL_FILE_WIRING)
            .method(configure.build());
    if (model.hasEntities()) {
      wiring.method(entitiesMethod(model));
    }
    if (!model.interfaces().isEmpty()) {
      wiring.method(interfacesMethod(model));
    }
    if (model.objects().stream().anyMatch(o -> !o.interfaces().isEmpty())) {
      wiring.method(interfaceImplementationsMethod(model));
    }
    wiring.method(wireMethods.toArray(Method[]::new));

    return GeneratedFiles.javaSource(pkg, wiring.build(), formatter);
  }

  /** Adds {@code wire<TypeName>(wiring)} to {@code configure} and its private method. */
  private static void addWire(
      Method.Builder configure, List<Method> wireMethods, String typeName, RawExpr statement) {
    String name = "wire" + typeName;
    configure.body(J.expr("@N0(wiring)", name));
    wireMethods.add(
        J.method(name)
            .private_()
            .static_()
            .param(RUNTIME_WIRING_BUILDER, "wiring")
            .body(J.expr(statement))
            .build());
  }

  // --- expression pieces ---

  /** {@code wiring.type("<name>", type -> <body>)}. */
  private static RawExpr wireType(String name, RawExpr typeBody) {
    return J.raw("wiring.type(@S0, @E1)", name, J.lambda("type", typeBody));
  }

  /** {@code receiver.dataFetcher("<field>", env -> ...)}: the fetcher is the lambda it is given. */
  private static RawExpr withFetcher(RawExpr receiver, String field, Formattable fetcher) {
    return J.raw("@E0.dataFetcher(@S1, @E2)", receiver, field, fetcher);
  }

  /** A fetcher that is the one expression {@code body} of {@code env -> body}. */
  private static Lambda fetcherOf(RawExpr body) {
    return J.lambda("env", body);
  }

  /** A fetcher with the statements {@code body}: {@code env -> { body }}. */
  private static Lambda fetcherOf(Element... body) {
    return J.blockLambda("env", body);
  }

  // --- enums ---

  private static RawExpr enumWiring(GraphQlModel.EnumDecl e) {
    return wireType(
        e.name(),
        J.raw("type.enumValues(@E0)", J.lambda("name", J.raw("@T0.valueOf(name)", e.javaType()))));
  }

  // --- object types ---

  private static RawExpr objectWiring(GraphQlModel.ObjectDecl o) {
    RawExpr source = source(o.javaType());
    RawExpr type = J.raw("type");
    for (GraphQlModel.Slot slot : o.slots()) {
      type = withFetcher(type, slot.name(), fetcher(slot, source));
    }
    return wireType(o.name(), type);
  }

  /** {@code Sources.source(env, <Record>.class)}: the non-null source of a field fetcher. */
  private static RawExpr source(TypeRef record) {
    return J.raw("@T0.source(env, @T1.class)", SOURCES, record);
  }

  private static Formattable fetcher(GraphQlModel.Slot slot, RawExpr source) {
    return switch (slot) {
      case GraphQlModel.PlainSlot p -> plainFetcher(p, source);
      case GraphQlModel.MapSlot m -> mapFetcher(m, source);
      case GraphQlModel.EdgeSlot e -> edgeFetcher(e, source);
      case GraphQlModel.UnionSlot u -> unionFetcher(u, source);
      case GraphQlModel.PlaceholderSlot p -> fetcherOf(J.raw("null"));
    };
  }

  private static RawExpr accessor(RawExpr source, Field f) {
    return J.raw("@E0.@N1()", source, f.javaName());
  }

  private static Formattable mapFetcher(GraphQlModel.MapSlot m, RawExpr source) {
    RawExpr read = accessor(source, m.field());
    if (!m.throughNullableView()) {
      return fetcherOf(J.raw("@T0.copyOf(@E1.entrySet())", TypeRefs.LIST, read));
    }
    return fetcherOf(
        J.local(m.field().type(), "value", read),
        J.ret("value == null ? null : @T0.copyOf(value.entrySet())", TypeRefs.LIST));
  }

  private static Formattable plainFetcher(GraphQlModel.PlainSlot p, RawExpr source) {
    Field f = p.field();
    RawExpr read = accessor(source, f);
    GraphQlModel.Leaf leaf = p.leaf();
    boolean throughNullableView = p.throughNullableView();
    if (f.shape() instanceof FieldShape.Enum && !f.isRepeated() && !f.isNullable()) {
      // An unset proto3 enum is a null component; the schema promises the zero value.
      if (throughNullableView) {
        return enumThroughNullableView(p, source);
      }
      return fetcherOf(
          J.local(f.type(), "value", read),
          J.ret("value == null ? @T0.forNumber(0) : value", f.type()));
    }
    if (leaf.isIdentity()) {
      return fetcherOf(read);
    }
    if (f.isRepeated()) {
      Lambda each = J.lambda("value", convert(leaf, J.raw("value")));
      if (!throughNullableView) {
        return fetcherOf(J.raw("@E0.stream().map(@E1).toList()", read, each));
      }
      return fetcherOf(
          J.local(f.type(), "values", read),
          J.ret("values == null ? null : values.stream().map(@E0).toList()", each));
    }
    return fetcherOf(
        J.local(leaf.fieldMask() ? TypeRefs.FIELD_MASK : formatType(leaf), "value", read),
        J.ret("value == null ? null : @E0", convert(leaf, J.raw("value"))));
  }

  /**
   * The fetcher of a proto3 enum reached through a nullable view: null when a nullable view on the
   * way is absent, else the enum with an unset value as its zero value, as on the view's own type.
   * It walks the view components, one local per nullable view, as the flat accessor cannot tell an
   * absent view from an unset enum.
   */
  private static Formattable enumThroughNullableView(GraphQlModel.PlainSlot p, RawExpr source) {
    List<Element> body = new ArrayList<>();
    RawExpr read = source;
    int nullableViews = 0;
    for (Field view : p.viewPath()) {
      read = accessor(read, view);
      if (GraphQlModel.isNullableView(view)) {
        nullableViews++;
        String local = nullableViews == 1 ? "view" : "view" + nullableViews;
        body.add(J.local(view.type(), local, read));
        body.add(J.ifThen("@N0 == null", local).body(J.ret("null")).build());
        read = J.raw("@N0", local);
      }
    }
    Field f = p.field();
    body.add(J.local(f.type(), "value", accessor(read, f)));
    body.add(J.ret("value == null ? @T0.forNumber(0) : value", f.type()));
    return fetcherOf(body.toArray(Element[]::new));
  }

  private static TypeRef formatType(GraphQlModel.Leaf leaf) {
    TypeRef type = leaf.formatType();
    if (type == null) {
      throw new IllegalStateException("GraphQL: leaf " + leaf.type() + " has no format type");
    }
    return type;
  }

  /** The GraphQL value of the record element {@code value}: formatted to a string, or as paths. */
  private static RawExpr convert(GraphQlModel.Leaf leaf, RawExpr value) {
    if (leaf.fieldMask()) {
      return J.raw("@T0.jsonPaths(@E1)", JSON_FIELD_MASK, value);
    }
    TypeRef formatType = leaf.formatType();
    if (formatType == null) {
      return value;
    }
    return J.raw("@T0.format(@T1.class).format(@E2)", TypeRefs.FORMAT_REGISTRY, formatType, value);
  }

  // --- edges ---

  private static Formattable edgeFetcher(GraphQlModel.EdgeSlot e, RawExpr source) {
    Field id = e.idField();
    RawExpr read = accessor(source, id);
    TypeRef target = e.targetRecord();
    String stubKey = e.stubKeyMethod();
    boolean throughNullableView = e.throughNullableView();
    TypeRef idView = e.idView();
    if (e.many()) {
      RawExpr ids = throughNullableView ? J.raw("ids") : read;
      RawExpr resolved =
          stubKey == null
              ? lookup(e, idView == null ? ids : toKeys(ids, idView))
              : J.raw(
                  "@E0.stream().map(@E1).toList()",
                  ids,
                  J.lambda("id", stubOf(target, stubKey, J.raw("id"))));
      if (!throughNullableView) {
        return fetcherOf(resolved);
      }
      // A null list (an absent view) is no edge.
      return fetcherOf(
          J.local(id.type(), "ids", read), J.ret("ids == null ? null : @E0", resolved));
    }
    if (idView != null) {
      // An id view is unset when null, and a set one is normalized before the lookup (KTD9).
      RawExpr resolved =
          stubKey == null ? lookup(e, J.raw("id.toKey()")) : stubOf(target, stubKey, J.raw("id"));
      return fetcherOf(J.local(id.type(), "id", read), J.ret("id == null ? null : @E0", resolved));
    }
    if (stubKey == null && id.isNullable()) {
      // Edges treats a null id as no edge, so the read passes straight through.
      return fetcherOf(lookup(e, read));
    }
    RawExpr resolved =
        stubKey == null ? lookup(e, J.raw("id")) : stubOf(target, stubKey, J.raw("id"));
    if (id.isNullable()) {
      return fetcherOf(J.local(id.type(), "id", read), J.ret("id == null ? null : @E0", resolved));
    }
    if (throughNullableView) {
      // An absent view is no edge, and a present one holds the id without presence.
      return fetcherOf(
          J.local(TypeRefs.boxed(id.type()), "id", read),
          J.ret("id == null || @E0 ? null : @E1", unsetCheck(id), resolved));
    }
    // A singular id without presence cannot tell unset from set: the proto default is unset.
    return fetcherOf(
        J.local(id.type(), "id", read), J.ret("@E0 ? null : @E1", unsetCheck(id), resolved));
  }

  /**
   * The loader lookup of {@code ids}: {@code Edges.loadOne/loadMany(env, <Target>.class, ids)},
   * with the loader name of the target key when the relationship overrides it.
   */
  private static RawExpr lookup(GraphQlModel.EdgeSlot e, RawExpr ids) {
    String method = e.many() ? "loadMany" : "loadOne";
    String loaderKey = e.loaderKey();
    if (loaderKey == null) {
      return J.raw("@T0.@N1(env, @T2.class, @E3)", EDGES, method, e.targetRecord(), ids);
    }
    return J.raw(
        "@T0.@N1(env, @T2.class, @E3, @T4.name(@T2.class, @S5))",
        EDGES,
        method,
        e.targetRecord(),
        ids,
        DATA_LOADERS,
        loaderKey);
  }

  /** {@code ids} with each id view normalized: {@code ids.stream().map(<View>::toKey).toList()}. */
  private static RawExpr toKeys(RawExpr ids, TypeRef idView) {
    return J.raw("@E0.stream().map(@T1::toKey).toList()", ids, idView);
  }

  /** Whether the local {@code id} holds the proto default of {@code idField}'s scalar. */
  private static RawExpr unsetCheck(Field idField) {
    if (!(idField.shape() instanceof FieldShape.Scalar scalar)) {
      throw new IllegalStateException(
          "GraphQL: the id field " + idField.name() + " is not a scalar");
    }
    return switch (scalar.proto()) {
      case STRING -> J.raw("id.isEmpty()");
      case BOOL -> J.raw("!id");
      case BYTES -> J.raw("id.length == 0");
      case INT32,
          UINT32,
          SINT32,
          FIXED32,
          SFIXED32,
          INT64,
          UINT64,
          SINT64,
          FIXED64,
          SFIXED64,
          FLOAT,
          DOUBLE ->
          J.raw("id == 0");
    };
  }

  /** A stub target record carrying only its id: {@code <Target>.builder().<key>(id).build()}. */
  private static RawExpr stubOf(TypeRef target, String keyMethod, RawExpr id) {
    return J.raw("@T0.builder().@N1(@E2).build()", target, keyMethod, id);
  }

  // --- oneofs ---

  private static Formattable unionFetcher(GraphQlModel.UnionSlot u, RawExpr source) {
    GraphQlModel.UnionDecl union = u.union();
    RawExpr read = J.raw("@E0.@N1()", source, u.oneof().componentName());
    List<GraphQlModel.UnionCase> unwrapped =
        union.cases().stream().filter(GraphQlModel.UnionCase::unwrapsToMessage).toList();
    if (unwrapped.isEmpty() && union.hiddenMembers().isEmpty()) {
      return fetcherOf(read);
    }
    List<Element> body = new ArrayList<>();
    body.add(J.local(u.oneof().iface(), "chosen", read));
    for (GraphQlModel.UnionCase c : unwrapped) {
      body.add(
          J.ifThen("chosen instanceof @T0 wrapper", c.wrapperRecord())
              .body(J.ret("wrapper.value()"))
              .build());
    }
    RawExpr hidden = null;
    for (Field member : union.hiddenMembers()) {
      TypeRef javaType =
          u.oneof().isIdentity(member)
              ? member.type()
              : u.oneof().iface().sub(Oneof.valueRecordName(member));
      hidden =
          hidden == null
              ? J.raw("chosen instanceof @T0", javaType)
              : J.raw("@E0 || chosen instanceof @T1", hidden, javaType);
    }
    if (hidden != null) {
      body.add(J.ifThen(hidden).body(J.ret("null")).build());
    }
    body.add(J.ret("chosen"));
    return J.blockLambda(List.of("env"), body);
  }

  private static RawExpr unionWiring(GraphQlModel.UnionDecl u) {
    List<Element> body = new ArrayList<>();
    body.add(J.local(TypeRef.OBJECT, "object", "env.getObject()"));
    for (GraphQlModel.UnionCase c : u.cases()) {
      TypeRef javaType = !c.wrapperType() || c.identity() ? c.member().type() : c.wrapperRecord();
      body.add(
          J.ifThen("object instanceof @T0", javaType)
              .body(J.ret("env.getSchema().getObjectType(@S0)", c.typeName()))
              .build());
    }
    body.add(
        J.throwing("new @T0(@S1 + object)", ILLEGAL_STATE, "Unexpected " + u.name() + " value: "));
    return wireType(u.name(), J.raw("type.typeResolver(@E0)", J.blockLambda(List.of("env"), body)));
  }

  private static RawExpr wrapperWiring(GraphQlModel.UnionCase c) {
    // An identity enum case is the constant itself; any other case reads the Unwrapable record.
    RawExpr value =
        c.identity()
            ? source(c.member().type())
            : convert(c.valueLeaf(), J.raw("@E0.value()", source(c.wrapperRecord())));
    return wireType(c.typeName(), withFetcher(J.raw("type"), "value", fetcherOf(value)));
  }

  // --- maps ---

  private static RawExpr entryWiring(GraphQlModel.EntryDecl e) {
    RawExpr entry = source(MAP_ENTRY);
    RawExpr key = entryPart(e.keyLeaf(), J.raw("@E0.getKey()", entry));
    RawExpr value = entryPart(e.valueLeaf(), J.raw("@E0.getValue()", entry));
    return wireType(
        e.name(),
        withFetcher(withFetcher(J.raw("type"), "key", fetcherOf(key)), "value", fetcherOf(value)));
  }

  /** The GraphQL value of an entry's key or value, read untyped from the raw {@code Map.Entry}. */
  private static RawExpr entryPart(GraphQlModel.Leaf leaf, RawExpr read) {
    if (leaf.isIdentity()) {
      return read;
    }
    TypeRef castTo = leaf.fieldMask() ? TypeRefs.FIELD_MASK : formatType(leaf);
    return convert(leaf, J.raw("@T0.class.cast(@E1)", castTo, read));
  }

  // --- view interfaces ---

  private static Method interfacesMethod(GraphQlModel model) {
    List<RawExpr> names = new ArrayList<>();
    for (GraphQlModel.InterfaceDecl i : model.interfaces()) {
      names.add(J.raw("@S0", i.name()));
    }
    return J.method("interfaces")
        .override()
        .public_()
        .returns(TypeRefs.SET.withGenerics(TypeRef.STRING))
        .javadoc(J.doc("Returns the view interfaces this file declares."))
        .body(J.ret("@T0.of(@E1)", TypeRefs.SET, J.commaList(names)))
        .build();
  }

  private static Method interfaceImplementationsMethod(GraphQlModel model) {
    List<RawExpr> entries = new ArrayList<>();
    for (GraphQlModel.ObjectDecl o : model.objects()) {
      if (!o.interfaces().isEmpty()) {
        entries.add(J.raw("@T0.entry(@T1.class, @S2)", TypeRefs.MAP, o.javaType(), o.name()));
      }
    }
    TypeRef classType = TypeRef.named("java.lang", "Class", TypeRef.named("", "?"));
    return J.method("interfaceImplementations")
        .override()
        .public_()
        .returns(TypeRefs.MAP.withGenerics(classType, TypeRef.STRING))
        .javadoc(J.doc("Returns the object types of this file that implement a view interface."))
        .body(J.ret("@T0.ofEntries(@E1)", TypeRefs.MAP, J.commaList(entries)))
        .build();
  }

  // --- entities ---

  private static Method entitiesMethod(GraphQlModel model) {
    List<RawExpr> entries = new ArrayList<>();
    for (GraphQlModel.ObjectDecl o : model.objects()) {
      GraphQlModel.EntityDecl entity = o.entity();
      if (entity == null) {
        continue;
      }
      RawExpr handler =
          entity.viewKey() ? viewEntityHandler(o, entity) : scalarEntityHandler(o, entity);
      entries.add(J.raw("@T0.entry(@S1, @E2)", TypeRefs.MAP, o.name(), handler));
    }
    TypeRef returnType =
        TypeRefs.MAP.withGenerics(
            TypeRef.STRING,
            TypeRef.named("bijnagte.recordbuf.graphql", "EntityHandler", TypeRef.named("", "?")));
    return J.method("entities")
        .override()
        .public_()
        .returns(returnType)
        .javadoc(J.doc("Returns the federation entities of this file."))
        .body(J.ret("@T0.ofEntries(@E1)", TypeRefs.MAP, J.commaList(entries)))
        .build();
  }

  /**
   * The handler of an entity keyed by a scalar field: {@code EntityHandler.loaded} (or {@code stub}
   * for a stub) over its key field.
   */
  private static RawExpr scalarEntityHandler(
      GraphQlModel.ObjectDecl o, GraphQlModel.EntityDecl entity) {
    if (entity.resolvable()) {
      return J.raw(
          "@T0.loaded(@T1.class, @S2, @T3.class)",
          ENTITY_HANDLER,
          o.javaType(),
          entity.fields(),
          entity.keyType());
    }
    return J.raw(
        "@T0.stub(@T1.class, @S2, @T3.class, @E4)",
        ENTITY_HANDLER,
        o.javaType(),
        entity.fields(),
        entity.keyType(),
        J.lambda("key", stubOf(o.javaType(), entity.keyBuilderMethod(), J.raw("key"))));
  }

  /**
   * The handler of an entity keyed by an id view: {@code EntityHandler.loadedByView} (or {@code
   * stubByView} for a stub) over the view's flat leaves, converting a representation into the view
   * and normalizing it with {@code toKey()}.
   */
  private static RawExpr viewEntityHandler(
      GraphQlModel.ObjectDecl o, GraphQlModel.EntityDecl entity) {
    List<RawExpr> leaves = new ArrayList<>();
    for (String leaf : entity.keyFields()) {
      leaves.add(J.raw("@S0", leaf));
    }
    RawExpr keyFields = J.raw("@T0.of(@E1)", TypeRefs.LIST, J.commaList(leaves));
    if (entity.resolvable()) {
      return J.raw(
          "@T0.loadedByView(@T1.class, @E2, @T3.class, @T3::toKey)",
          ENTITY_HANDLER,
          o.javaType(),
          keyFields,
          entity.keyType());
    }
    return J.raw(
        "@T0.stubByView(@T1.class, @E2, @T3.class, @T3::toKey, @E4)",
        ENTITY_HANDLER,
        o.javaType(),
        keyFields,
        entity.keyType(),
        J.lambda("key", stubOf(o.javaType(), entity.keyBuilderMethod(), J.raw("key"))));
  }
}
