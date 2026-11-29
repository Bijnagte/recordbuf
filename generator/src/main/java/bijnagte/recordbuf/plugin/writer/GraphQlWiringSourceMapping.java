package bijnagte.recordbuf.plugin.writer;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.RawExpr;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldKind;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.TypeRefs;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Maps one proto file's GraphQL schema to its generated wiring class, {@code
 * <FileStem>GraphQlWiring}: a final class implementing the runtime's {@code GraphQlFileWiring} that
 * makes the file's {@code .graphqls} executable over its records.
 *
 * <p>Every field of every object type gets an explicit data fetcher, so graphql-java never falls
 * back to reflective property access (KTD9): the fetcher reads the record accessor and applies what
 * the field needs, such as a format conversion, the map-to-entry adaptation, the oneof's unwrapping
 * or an edge's loader lookup. A oneof union gets a type resolver over the permitted Java types, a
 * wrapper object type reads its {@code value} from the {@code Unwrapable} record, and an enum gets
 * its values provider. The class only references graphql-java and the recordbuf runtime modules.
 */
public final class GraphQlWiringSourceMapping {

  private static final TypeRef GRAPHQL_FILE_WIRING =
      TypeRef.of("bijnagte.recordbuf.graphql.GraphQlFileWiring");
  private static final TypeRef SOURCES = TypeRef.of("bijnagte.recordbuf.graphql.Sources");
  private static final TypeRef EDGES = TypeRef.of("bijnagte.recordbuf.graphql.Edges");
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
    return render(file, GraphQlModel.of(file, table), formatter);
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

    Javadoc header =
        Javadoc.builder()
            .text("Generated by recordbuf -- DO NOT EDIT.\nProto: ", file.fileName())
            .build();
    JavaFile javaFile = new JavaFile(pkg, header, wiring.build(), new TypeCollector(pkg));
    return SourceRenderer.render(javaFile, formatter);
  }

  /** Adds {@code wire<TypeName>(wiring)} to {@code configure} and its private method. */
  private static void addWire(
      Method.Builder configure, List<Method> wireMethods, String typeName, RawExpr statement) {
    String name = "wire" + typeName;
    configure.body(Element.expr(name + "(wiring)"));
    wireMethods.add(
        Method.named(name)
            .private_()
            .static_()
            .param(RUNTIME_WIRING_BUILDER, "wiring")
            .body(Element.expr(statement))
            .build());
  }

  // --- expression templates ---

  /** A template under construction: {@code ref} registers a type and yields its placeholder. */
  private static final class Tpl {
    private final List<Object> args = new ArrayList<>();

    String ref(TypeRef type) {
      int index = args.indexOf(type);
      if (index < 0) {
        args.add(type);
        index = args.size() - 1;
      }
      return "@" + index;
    }

    RawExpr build(String template) {
      return RawExpr.of(template, args);
    }
  }

  private static String quoted(String name) {
    return "\"" + name + "\"";
  }

  // --- enums ---

  private static RawExpr enumWiring(GraphQlModel.EnumDecl e) {
    Tpl t = new Tpl();
    return t.build(
        "wiring.type("
            + quoted(e.name())
            + ", type -> type.enumValues(name -> "
            + t.ref(e.javaType())
            + ".valueOf(name)))");
  }

  // --- object types ---

  private static RawExpr objectWiring(GraphQlModel.ObjectDecl o) {
    Tpl t = new Tpl();
    String source = source(t, o.javaType());
    StringBuilder sb = new StringBuilder("wiring.type(" + quoted(o.name()) + ", type -> type");
    for (GraphQlModel.Slot slot : o.slots()) {
      sb.append("\n.dataFetcher(")
          .append(quoted(slot.name()))
          .append(", ")
          .append(fetcher(t, slot, source))
          .append(')');
    }
    sb.append(')');
    return t.build(sb.toString());
  }

  /** {@code Sources.source(env, <Record>.class)}: the non-null source of a field fetcher. */
  private static String source(Tpl t, TypeRef record) {
    return t.ref(SOURCES) + ".source(env, " + t.ref(record) + ".class)";
  }

  private static String fetcher(Tpl t, GraphQlModel.Slot slot, String source) {
    return switch (slot) {
      case GraphQlModel.PlainSlot p -> plainFetcher(t, p, source);
      case GraphQlModel.MapSlot m ->
          "env -> "
              + t.ref(TypeRefs.LIST)
              + ".copyOf("
              + accessor(source, m.field())
              + ".entrySet())";
      case GraphQlModel.EdgeSlot e -> edgeFetcher(t, e, source);
      case GraphQlModel.UnionSlot u -> unionFetcher(t, u, source);
      case GraphQlModel.PlaceholderSlot p -> "env -> null";
    };
  }

  private static String accessor(String source, Field f) {
    return source + "." + f.javaName() + "()";
  }

  private static String plainFetcher(Tpl t, GraphQlModel.PlainSlot p, String source) {
    Field f = p.field();
    String read = accessor(source, f);
    GraphQlModel.Leaf leaf = p.leaf();
    if (f.kind() == FieldKind.ENUM && !f.isRepeated() && !f.isNullable()) {
      // An unset proto3 enum is a null component; the schema promises the zero value.
      String type = t.ref(f.type());
      return "env -> { "
          + type
          + " value = "
          + read
          + "; return value == null ? "
          + type
          + ".forNumber(0) : value; }";
    }
    if (leaf.isIdentity()) {
      return "env -> " + read;
    }
    if (f.isRepeated()) {
      return "env -> "
          + read
          + ".stream().map(value -> "
          + convert(t, leaf, "value")
          + ").toList()";
    }
    String type = t.ref(leaf.fieldMask() ? TypeRefs.FIELD_MASK : formatType(leaf));
    return "env -> { "
        + type
        + " value = "
        + read
        + "; return value == null ? null : "
        + convert(t, leaf, "value")
        + "; }";
  }

  private static TypeRef formatType(GraphQlModel.Leaf leaf) {
    TypeRef type = leaf.formatType();
    if (type == null) {
      throw new IllegalStateException("GraphQL: leaf " + leaf.type() + " has no format type");
    }
    return type;
  }

  /** The GraphQL value of the record element {@code value}: formatted to a string, or as paths. */
  private static String convert(Tpl t, GraphQlModel.Leaf leaf, String value) {
    if (leaf.fieldMask()) {
      return t.ref(JSON_FIELD_MASK) + ".jsonPaths(" + value + ")";
    }
    TypeRef formatType = leaf.formatType();
    if (formatType == null) {
      return value;
    }
    return t.ref(TypeRefs.FORMAT_REGISTRY)
        + ".format("
        + t.ref(formatType)
        + ".class).format("
        + value
        + ")";
  }

  // --- edges ---

  private static String edgeFetcher(Tpl t, GraphQlModel.EdgeSlot e, String source) {
    Field id = e.idField();
    String read = accessor(source, id);
    String target = t.ref(e.targetRecord());
    String stubKey = e.stubKeyMethod();
    if (stubKey == null) {
      return e.many()
          ? "env -> " + t.ref(EDGES) + ".loadMany(env, " + target + ".class, " + read + ")"
          : "env -> " + t.ref(EDGES) + ".loadOne(env, " + target + ".class, " + read + ")";
    }
    String build = target + ".builder()." + stubKey + "(%s).build()";
    if (e.many()) {
      return "env -> " + read + ".stream().map(id -> " + build.formatted("id") + ").toList()";
    }
    if (id.isNullable()) {
      return "env -> { "
          + t.ref(id.type())
          + " id = "
          + read
          + "; return id == null ? null : "
          + build.formatted("id")
          + "; }";
    }
    return "env -> " + build.formatted(read);
  }

  // --- oneofs ---

  private static String unionFetcher(Tpl t, GraphQlModel.UnionSlot u, String source) {
    GraphQlModel.UnionDecl union = u.union();
    String read = source + "." + u.oneof().componentName() + "()";
    List<GraphQlModel.UnionCase> unwrapped =
        union.cases().stream().filter(GraphQlModel.UnionCase::unwrapsToMessage).toList();
    if (unwrapped.isEmpty() && union.hiddenMembers().isEmpty()) {
      return "env -> " + read;
    }
    StringBuilder sb = new StringBuilder("env -> { ");
    sb.append(t.ref(u.oneof().iface())).append(" chosen = ").append(read).append("; ");
    for (GraphQlModel.UnionCase c : unwrapped) {
      sb.append("if (chosen instanceof ")
          .append(t.ref(c.wrapperRecord()))
          .append(" wrapper) { return wrapper.value(); } ");
    }
    if (!union.hiddenMembers().isEmpty()) {
      String hidden =
          union.hiddenMembers().stream()
              .map(m ->
                  "chosen instanceof "
                      + t.ref(
                          u.oneof().isIdentity(m)
                              ? m.type()
                              : u.oneof().iface().sub(Oneof.valueRecordName(m))))
              .collect(Collectors.joining(" || "));
      sb.append("if (").append(hidden).append(") { return null; } ");
    }
    sb.append("return chosen; }");
    return sb.toString();
  }

  private static RawExpr unionWiring(GraphQlModel.UnionDecl u) {
    Tpl t = new Tpl();
    StringBuilder sb =
        new StringBuilder(
            "wiring.type(" + quoted(u.name()) + ", type -> type.typeResolver(env -> { ");
    sb.append(t.ref(TypeRef.OBJECT)).append(" object = env.getObject(); ");
    for (GraphQlModel.UnionCase c : u.cases()) {
      TypeRef javaType = !c.wrapperType() || c.identity() ? c.member().type() : c.wrapperRecord();
      sb.append("if (object instanceof ")
          .append(t.ref(javaType))
          .append(") { return env.getSchema().getObjectType(")
          .append(quoted(c.typeName()))
          .append("); } ");
    }
    sb.append("throw new ")
        .append(t.ref(ILLEGAL_STATE))
        .append("(")
        .append(quoted("Unexpected " + u.name() + " value: "))
        .append(" + object); }))");
    return t.build(sb.toString());
  }

  private static RawExpr wrapperWiring(GraphQlModel.UnionCase c) {
    Tpl t = new Tpl();
    // An identity enum case is the constant itself; any other case reads the Unwrapable record.
    String value =
        c.identity()
            ? source(t, c.member().type())
            : convert(t, c.valueLeaf(), source(t, c.wrapperRecord()) + ".value()");
    return t.build(
        "wiring.type("
            + quoted(c.typeName())
            + ", type -> type.dataFetcher(\"value\", env -> "
            + value
            + "))");
  }

  // --- maps ---

  private static RawExpr entryWiring(GraphQlModel.EntryDecl e) {
    Tpl t = new Tpl();
    String entry = t.ref(SOURCES) + ".source(env, " + t.ref(MAP_ENTRY) + ".class)";
    String key = entryPart(t, e.keyLeaf(), entry + ".getKey()");
    String value = entryPart(t, e.valueLeaf(), entry + ".getValue()");
    return t.build(
        "wiring.type("
            + quoted(e.name())
            + ", type -> type\n.dataFetcher(\"key\", env -> "
            + key
            + ")\n.dataFetcher(\"value\", env -> "
            + value
            + "))");
  }

  /** The GraphQL value of an entry's key or value, read untyped from the raw {@code Map.Entry}. */
  private static String entryPart(Tpl t, GraphQlModel.Leaf leaf, String read) {
    if (leaf.isIdentity()) {
      return read;
    }
    TypeRef castTo = leaf.fieldMask() ? TypeRefs.FIELD_MASK : formatType(leaf);
    return convert(t, leaf, t.ref(castTo) + ".class.cast(" + read + ")");
  }

  // --- entities ---

  private static Method entitiesMethod(GraphQlModel model) {
    Tpl t = new Tpl();
    List<String> entries = new ArrayList<>();
    for (GraphQlModel.ObjectDecl o : model.objects()) {
      GraphQlModel.EntityDecl entity = o.entity();
      if (entity == null) continue;
      String record = t.ref(o.javaType());
      String keyType = t.ref(entity.keyType());
      String handler =
          entity.resolvable()
              ? t.ref(ENTITY_HANDLER)
                  + ".loaded("
                  + record
                  + ".class, "
                  + quoted(entity.keyName())
                  + ", "
                  + keyType
                  + ".class)"
              : t.ref(ENTITY_HANDLER)
                  + ".stub("
                  + record
                  + ".class, "
                  + quoted(entity.keyName())
                  + ", "
                  + keyType
                  + ".class, key -> "
                  + record
                  + ".builder()."
                  + entity.keyBuilderMethod()
                  + "(key).build())";
      entries.add(t.ref(TypeRefs.MAP) + ".entry(" + quoted(o.name()) + ", " + handler + ")");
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
        .body(
            Element.ret(
                t.build(t.ref(TypeRefs.MAP) + ".ofEntries(" + String.join(",\n", entries) + ")")))
        .build();
  }
}
