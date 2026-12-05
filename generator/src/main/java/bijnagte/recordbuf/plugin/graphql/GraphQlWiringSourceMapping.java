package bijnagte.recordbuf.plugin.graphql;

import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.CommaList;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Lambda;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.StringLiteral;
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
 * <p>Fetchers and type resolvers are codegen {@link Lambda}s: an expression lambda where the value
 * is one expression, a block lambda of {@link Element}s ({@code LocalVar}, {@code If}, {@code
 * Return}, {@code Throw}) where it needs statements. Expressions are {@link RawExpr} templates
 * whose types, identifiers, literals and sub-expressions are {@code @N} arguments. The templates
 * name the lambda parameters {@code env} and {@code type}, which the lambdas declare.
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
        Method.named("configure")
            .override(true)
            .public_()
            .param(RUNTIME_WIRING_BUILDER, "wiring")
            .javadoc(
                Javadoc.builder()
                    .text(
                        "Registers the data fetchers, type resolvers and enum values of ",
                        file.fileName(),
                        ".")
                    .build());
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
        ClassSpec.named(TypeRef.named(pkg, className))
            .public_()
            .final_()
            .javadoc(
                GeneratedDocs.type(
                    null,
                    "GraphQL wiring for "
                        + file.fileName()
                        + ": its data fetchers, type resolvers"
                        + " and enum values."))
            .impl(GRAPHQL_FILE_WIRING)
            .method(configure.build());
    if (model.hasEntities()) {
      wiring.method(entitiesMethod(model));
    }
    wiring.method(wireMethods.toArray(Method[]::new));

    return GeneratedFiles.javaSource(pkg, file.fileName(), wiring.build(), formatter);
  }

  /** Adds {@code wire<TypeName>(wiring)} to {@code configure} and its private method. */
  private static void addWire(
      Method.Builder configure, List<Method> wireMethods, String typeName, RawExpr statement) {
    String name = "wire" + typeName;
    configure.body(Element.expr("@0(wiring)", name));
    wireMethods.add(
        Method.named(name)
            .private_()
            .static_()
            .param(RUNTIME_WIRING_BUILDER, "wiring")
            .body(Element.expr(statement))
            .build());
  }

  // --- expression pieces ---

  private static StringLiteral literal(String text) {
    return new StringLiteral(text);
  }

  /** {@code wiring.type("<name>", type -> <body>)}. */
  private static RawExpr wireType(String name, RawExpr typeBody) {
    return RawExpr.of("wiring.type(@0, @1)", literal(name), Lambda.expr("type", typeBody));
  }

  /** {@code receiver.dataFetcher("<field>", env -> ...)}: the fetcher is the lambda it is given. */
  private static RawExpr withFetcher(RawExpr receiver, String field, Formattable fetcher) {
    return RawExpr.of("@0.dataFetcher(@1, @2)", receiver, literal(field), fetcher);
  }

  /** A fetcher that is the one expression {@code body} of {@code env -> body}. */
  private static Lambda fetcherOf(RawExpr body) {
    return Lambda.expr("env", body);
  }

  /** A fetcher with the statements {@code body}: {@code env -> { body }}. */
  private static Lambda fetcherOf(Element... body) {
    return Lambda.block("env", body);
  }

  // --- enums ---

  private static RawExpr enumWiring(GraphQlModel.EnumDecl e) {
    return wireType(
        e.name(),
        RawExpr.of(
            "type.enumValues(@0)",
            Lambda.expr("name", RawExpr.of("@0.valueOf(name)", e.javaType()))));
  }

  // --- object types ---

  private static RawExpr objectWiring(GraphQlModel.ObjectDecl o) {
    RawExpr source = source(o.javaType());
    RawExpr type = RawExpr.of("type");
    for (GraphQlModel.Slot slot : o.slots()) {
      type = withFetcher(type, slot.name(), fetcher(slot, source));
    }
    return wireType(o.name(), type);
  }

  /** {@code Sources.source(env, <Record>.class)}: the non-null source of a field fetcher. */
  private static RawExpr source(TypeRef record) {
    return RawExpr.of("@0.source(env, @1.class)", SOURCES, record);
  }

  private static Formattable fetcher(GraphQlModel.Slot slot, RawExpr source) {
    return switch (slot) {
      case GraphQlModel.PlainSlot p -> plainFetcher(p, source);
      case GraphQlModel.MapSlot m ->
          fetcherOf(
              RawExpr.of("@0.copyOf(@1.entrySet())", TypeRefs.LIST, accessor(source, m.field())));
      case GraphQlModel.EdgeSlot e -> edgeFetcher(e, source);
      case GraphQlModel.UnionSlot u -> unionFetcher(u, source);
      case GraphQlModel.PlaceholderSlot p -> fetcherOf(RawExpr.of("null"));
    };
  }

  private static RawExpr accessor(RawExpr source, Field f) {
    return RawExpr.of("@0.@1()", source, f.javaName());
  }

  private static Formattable plainFetcher(GraphQlModel.PlainSlot p, RawExpr source) {
    Field f = p.field();
    RawExpr read = accessor(source, f);
    GraphQlModel.Leaf leaf = p.leaf();
    if (f.shape() instanceof FieldShape.Enum && !f.isRepeated() && !f.isNullable()) {
      // An unset proto3 enum is a null component; the schema promises the zero value.
      return fetcherOf(
          LocalVar.builder(f.type(), "value").assigned(read),
          Element.ret("value == null ? @0.forNumber(0) : value", f.type()));
    }
    if (leaf.isIdentity()) {
      return fetcherOf(read);
    }
    if (f.isRepeated()) {
      return fetcherOf(
          RawExpr.of(
              "@0.stream().map(@1).toList()",
              read,
              Lambda.expr("value", convert(leaf, RawExpr.of("value")))));
    }
    return fetcherOf(
        LocalVar.builder(leaf.fieldMask() ? TypeRefs.FIELD_MASK : formatType(leaf), "value")
            .assigned(read),
        Element.ret("value == null ? null : @0", convert(leaf, RawExpr.of("value"))));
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
      return RawExpr.of("@0.jsonPaths(@1)", JSON_FIELD_MASK, value);
    }
    TypeRef formatType = leaf.formatType();
    if (formatType == null) {
      return value;
    }
    return RawExpr.of(
        "@0.format(@1.class).format(@2)", TypeRefs.FORMAT_REGISTRY, formatType, value);
  }

  // --- edges ---

  private static Formattable edgeFetcher(GraphQlModel.EdgeSlot e, RawExpr source) {
    Field id = e.idField();
    RawExpr read = accessor(source, id);
    TypeRef target = e.targetRecord();
    String stubKey = e.stubKeyMethod();
    if (stubKey != null && e.many()) {
      return fetcherOf(
          RawExpr.of(
              "@0.stream().map(@1).toList()",
              read,
              Lambda.expr("id", stubOf(target, stubKey, RawExpr.of("id")))));
    }
    if (stubKey == null && (e.many() || id.isNullable())) {
      // Edges treats a null id as no edge, so the read passes straight through.
      return fetcherOf(lookup(e, read));
    }
    RawExpr resolved =
        stubKey == null ? lookup(e, RawExpr.of("id")) : stubOf(target, stubKey, RawExpr.of("id"));
    if (id.isNullable()) {
      return fetcherOf(
          LocalVar.builder(id.type(), "id").assigned(read),
          Element.ret("id == null ? null : @0", resolved));
    }
    // A singular id without presence cannot tell unset from set: the proto default is unset.
    return fetcherOf(
        LocalVar.builder(id.type(), "id").assigned(read),
        Element.ret("@0 ? null : @1", unsetCheck(id), resolved));
  }

  /**
   * The loader lookup of {@code ids}: {@code Edges.loadOne/loadMany(env, <Target>.class, ids)},
   * with the loader name of the target key when the relationship overrides it.
   */
  private static RawExpr lookup(GraphQlModel.EdgeSlot e, RawExpr ids) {
    String method = e.many() ? "loadMany" : "loadOne";
    String loaderKey = e.loaderKey();
    if (loaderKey == null) {
      return RawExpr.of("@0.@1(env, @2.class, @3)", EDGES, method, e.targetRecord(), ids);
    }
    return RawExpr.of(
        "@0.@1(env, @2.class, @3, @4.name(@2.class, @5))",
        EDGES,
        method,
        e.targetRecord(),
        ids,
        DATA_LOADERS,
        literal(loaderKey));
  }

  /** Whether the local {@code id} holds the proto default of {@code idField}'s scalar. */
  private static RawExpr unsetCheck(Field idField) {
    if (!(idField.shape() instanceof FieldShape.Scalar scalar)) {
      throw new IllegalStateException(
          "GraphQL: the id field " + idField.name() + " is not a scalar");
    }
    return switch (scalar.proto()) {
      case STRING -> RawExpr.of("id.isEmpty()");
      case BOOL -> RawExpr.of("!id");
      case BYTES -> RawExpr.of("id.length == 0");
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
          RawExpr.of("id == 0");
    };
  }

  /** A stub target record carrying only its id: {@code <Target>.builder().<key>(id).build()}. */
  private static RawExpr stubOf(TypeRef target, String keyMethod, RawExpr id) {
    return RawExpr.of("@0.builder().@1(@2).build()", target, keyMethod, id);
  }

  // --- oneofs ---

  private static Formattable unionFetcher(GraphQlModel.UnionSlot u, RawExpr source) {
    GraphQlModel.UnionDecl union = u.union();
    RawExpr read = RawExpr.of("@0.@1()", source, u.oneof().componentName());
    List<GraphQlModel.UnionCase> unwrapped =
        union.cases().stream().filter(GraphQlModel.UnionCase::unwrapsToMessage).toList();
    if (unwrapped.isEmpty() && union.hiddenMembers().isEmpty()) {
      return fetcherOf(read);
    }
    List<Element> body = new ArrayList<>();
    body.add(LocalVar.builder(u.oneof().iface(), "chosen").assigned(read));
    for (GraphQlModel.UnionCase c : unwrapped) {
      body.add(
          new If.Builder(RawExpr.of("chosen instanceof @0 wrapper", c.wrapperRecord()))
              .body(Element.ret("wrapper.value()"))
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
              ? RawExpr.of("chosen instanceof @0", javaType)
              : RawExpr.of("@0 || chosen instanceof @1", hidden, javaType);
    }
    if (hidden != null) {
      body.add(new If.Builder(hidden).body(Element.ret("null")).build());
    }
    body.add(Element.ret("chosen"));
    return Lambda.block(List.of("env"), body);
  }

  private static RawExpr unionWiring(GraphQlModel.UnionDecl u) {
    List<Element> body = new ArrayList<>();
    body.add(LocalVar.builder(TypeRef.OBJECT, "object").assigned(RawExpr.of("env.getObject()")));
    for (GraphQlModel.UnionCase c : u.cases()) {
      TypeRef javaType = !c.wrapperType() || c.identity() ? c.member().type() : c.wrapperRecord();
      body.add(
          new If.Builder(RawExpr.of("object instanceof @0", javaType))
              .body(Element.ret("env.getSchema().getObjectType(@0)", literal(c.typeName())))
              .build());
    }
    body.add(
        Element.throwOf(
            "new @0(@1 + object)", ILLEGAL_STATE, literal("Unexpected " + u.name() + " value: ")));
    return wireType(
        u.name(), RawExpr.of("type.typeResolver(@0)", Lambda.block(List.of("env"), body)));
  }

  private static RawExpr wrapperWiring(GraphQlModel.UnionCase c) {
    // An identity enum case is the constant itself; any other case reads the Unwrapable record.
    RawExpr value =
        c.identity()
            ? source(c.member().type())
            : convert(c.valueLeaf(), RawExpr.of("@0.value()", source(c.wrapperRecord())));
    return wireType(c.typeName(), withFetcher(RawExpr.of("type"), "value", fetcherOf(value)));
  }

  // --- maps ---

  private static RawExpr entryWiring(GraphQlModel.EntryDecl e) {
    RawExpr entry = source(MAP_ENTRY);
    RawExpr key = entryPart(e.keyLeaf(), RawExpr.of("@0.getKey()", entry));
    RawExpr value = entryPart(e.valueLeaf(), RawExpr.of("@0.getValue()", entry));
    return wireType(
        e.name(),
        withFetcher(
            withFetcher(RawExpr.of("type"), "key", fetcherOf(key)), "value", fetcherOf(value)));
  }

  /** The GraphQL value of an entry's key or value, read untyped from the raw {@code Map.Entry}. */
  private static RawExpr entryPart(GraphQlModel.Leaf leaf, RawExpr read) {
    if (leaf.isIdentity()) {
      return read;
    }
    TypeRef castTo = leaf.fieldMask() ? TypeRefs.FIELD_MASK : formatType(leaf);
    return convert(leaf, RawExpr.of("@0.class.cast(@1)", castTo, read));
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
          entity.resolvable()
              ? RawExpr.of(
                  "@0.loaded(@1.class, @2, @3.class)",
                  ENTITY_HANDLER,
                  o.javaType(),
                  literal(entity.keyName()),
                  entity.keyType())
              : RawExpr.of(
                  "@0.stub(@1.class, @2, @3.class, @4)",
                  ENTITY_HANDLER,
                  o.javaType(),
                  literal(entity.keyName()),
                  entity.keyType(),
                  Lambda.expr(
                      "key", stubOf(o.javaType(), entity.keyBuilderMethod(), RawExpr.of("key"))));
      entries.add(RawExpr.of("@0.entry(@1, @2)", TypeRefs.MAP, literal(o.name()), handler));
    }
    TypeRef returnType =
        TypeRefs.MAP.withGenerics(
            TypeRef.STRING,
            TypeRef.named("bijnagte.recordbuf.graphql", "EntityHandler", TypeRef.named("", "?")));
    return Method.named("entities")
        .override(true)
        .public_()
        .returnType(returnType)
        .javadoc(Javadoc.builder().text("Returns the federation entities of this file.").build())
        .body(Element.ret("@0.ofEntries(@1)", TypeRefs.MAP, CommaList.of(entries)))
        .build();
  }
}
