package bijnagte.recordbuf.plugin.jsonschema;

import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldKind;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ModelLoader;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON Schema of one proto file: a single document with a {@code $defs} entry per message and
 * enum, describing the JSON the file's records read and write through the Jackson surface.
 *
 * <p>The schema is lenient by design. Objects never set {@code additionalProperties: false}
 * (records retain unknown properties), a property is {@code required} only when a {@code
 * recordbuf.constraints} option demands a value, and where Jackson reads more than one form of a
 * value the schema allows each form. A field that tracks presence also allows {@code null}, which
 * Jackson reads as absent.
 *
 * <p>The tree is built with Jackson and printed with its default pretty printer. Member order is
 * deterministic: {@code $schema}, {@code $comment}, then {@code $defs}, in which the enums come
 * first and then the messages in declaration order with each nested message after its parent.
 */
public final class JsonSchemaGenerator {

  private static final ObjectWriter WRITER =
      JsonMapper.builder().build().writerWithDefaultPrettyPrinter();

  private static final long INT32_MIN = Integer.MIN_VALUE;
  private static final long INT32_MAX = Integer.MAX_VALUE;

  private final ProtoFile file;
  private final FileTable table;
  private final JsonSchemaVersion version;
  private final Predicate<ProtoFile> emitsSchema;
  private final String ownPath;
  private final JsonMapper mapper = JsonMapper.builder().build();
  private final Map<String, ProtoFile> foreignModels = new HashMap<>();

  private JsonSchemaGenerator(
      ProtoFile file,
      FileTable table,
      JsonSchemaVersion version,
      Predicate<ProtoFile> emitsSchema) {
    this.file = file;
    this.table = table;
    this.version = version;
    this.emitsSchema = emitsSchema;
    this.ownPath = JsonSchemaNames.schemaPath(file);
  }

  /**
   * The schema text of {@code file}.
   *
   * @param table the request's type table, to resolve types of other files
   * @param version the spec version to write
   * @param emitsSchema whether another file of the request gets a schema of its own, which a
   *     reference into it needs
   * @return the schema, ending in a newline
   * @throws IllegalStateException when the file references a type whose file gets no schema
   */
  public static String generate(
      ProtoFile file,
      FileTable table,
      JsonSchemaVersion version,
      Predicate<ProtoFile> emitsSchema) {
    return new JsonSchemaGenerator(file, table, version, emitsSchema).render();
  }

  private String render() {
    ObjectNode root = mapper.createObjectNode();
    root.put("$schema", version.schemaUri());
    root.put("$comment", GeneratedFiles.MARKER + " Proto: " + file.fileName());
    ObjectNode defs = root.putObject(defsKeyword());
    for (Enum e : file.enums()) {
      addEnum(defs, e, List.of(e.name()));
    }
    for (Message m : file.messages()) {
      addNestedEnums(defs, m, List.of(m.name()));
    }
    for (Message m : file.messages()) {
      addMessage(defs, m, List.of(m.name()));
    }
    return WRITER.writeValueAsString(root) + "\n";
  }

  /** The keyword that holds named definitions in the selected spec version. */
  private String defsKeyword() {
    return switch (version) {
      case V2020_12 -> "$defs";
    };
  }

  // --- types ---

  private void addNestedEnums(ObjectNode defs, Message m, List<String> path) {
    for (Enum e : m.nestedEnums()) {
      addEnum(defs, e, append(path, e.name()));
    }
    for (Message nested : m.nestedMessages()) {
      addNestedEnums(defs, nested, append(path, nested.name()));
    }
  }

  private void addEnum(ObjectNode defs, Enum e, List<String> path) {
    ObjectNode schema = defs.putObject(JsonSchemaNames.defName(path));
    schema.put("type", "string");
    ArrayNode names = schema.putArray("enum");
    for (Enum.EnumConstant c : e.constants()) {
      names.add(c.name());
      for (String alias : c.aliases()) names.add(alias);
    }
  }

  private void addMessage(ObjectNode defs, Message m, List<String> path) {
    ObjectNode schema = defs.putObject(JsonSchemaNames.defName(path));
    schema.put("type", "object");
    if (m.comment() != null) schema.put("description", m.comment().strip());
    ObjectNode properties = mapper.createObjectNode();
    List<String> required = new ArrayList<>();
    for (Field f : m.fields()) {
      if (f.jsonIgnored()) continue;
      properties.set(f.jsonName(), fieldSchema(f, f.isNullable()));
      if (JsonSchemaConstraints.requiresValue(f.constraints())) required.add(f.jsonName());
    }
    ArrayNode allOf = mapper.createArrayNode();
    for (Oneof oneof : m.oneofs()) {
      addOneof(oneof, properties, allOf);
    }
    if (properties.size() > 0) schema.set("properties", properties);
    if (!required.isEmpty()) {
      ArrayNode names = schema.putArray("required");
      required.forEach(names::add);
    }
    if (allOf.size() > 0) schema.set("allOf", allOf);
    for (Message nested : m.nestedMessages()) {
      addMessage(defs, nested, append(path, nested.name()));
    }
  }

  // --- oneofs ---

  /**
   * A oneof is flat: each visible member is a property under its JSON name, next to a discriminator
   * property naming the set member. At most one member may be present, and a discriminator that
   * names a member needs that member.
   */
  private void addOneof(Oneof oneof, ObjectNode properties, ArrayNode allOf) {
    List<Field> visible = oneof.members().stream().filter(f -> !f.jsonIgnored()).toList();
    if (visible.isEmpty()) return;
    String discriminator = oneof.jsonOneof() != null ? oneof.jsonOneof() : oneof.componentName();
    ObjectNode disc = properties.putObject(discriminator);
    disc.put("type", "string");
    ArrayNode names = disc.putArray("enum");
    for (Field member : visible) {
      names.add(member.jsonName());
      // A oneof member tracks presence: an explicit null reads as unset.
      properties.set(member.jsonName(), fieldSchema(member, true));
    }
    for (int i = 0; i < visible.size(); i++) {
      for (int j = i + 1; j < visible.size(); j++) {
        ObjectNode both = mapper.createObjectNode();
        ArrayNode pair = both.putArray("allOf");
        pair.add(present(visible.get(i).jsonName()));
        pair.add(present(visible.get(j).jsonName()));
        allOf.addObject().set("not", both);
      }
    }
    for (Field member : visible) {
      ObjectNode rule = allOf.addObject();
      ObjectNode when = rule.putObject("if");
      when.putObject("properties").putObject(discriminator).put("const", member.jsonName());
      when.putArray("required").add(discriminator);
      rule.set("then", present(member.jsonName()));
    }
  }

  /** A schema that holds when the property is present and not null. */
  private ObjectNode present(String name) {
    ObjectNode schema = mapper.createObjectNode();
    schema.putArray("required").add(name);
    schema.putObject("properties").putObject(name).putObject("not").put("type", "null");
    return schema;
  }

  // --- fields ---

  private ObjectNode fieldSchema(Field f, boolean presence) {
    Constraints c = f.constraints();
    ObjectNode schema;
    if (f.isMap()) {
      schema = mapper.createObjectNode();
      schema.put("type", "object");
      schema.set(
          "additionalProperties",
          elementSchema(f.mapValueKind(), f.mapValue(), f.mapValueJavaType(), null));
      JsonSchemaConstraints.applyToMap(c, schema);
      return schema;
    }
    if (f.isRepeated()) {
      schema = mapper.createObjectNode();
      schema.put("type", "array");
      schema.set("items", elementSchema(f.kind(), f.typeUrl(), f.javaType(), null));
      JsonSchemaConstraints.applyToList(c, schema);
      return schema;
    }
    ObjectNode leaf = elementSchema(f.kind(), f.typeUrl(), f.javaType(), c);
    if (presence && !JsonSchemaConstraints.requiresValue(c)) {
      return nullable(leaf);
    }
    return leaf;
  }

  /**
   * The schema of one value. {@code constraints} are applied only when the element is a plain
   * scalar, the one place a recordbuf constraint can hold.
   */
  private ObjectNode elementSchema(
      @Nullable FieldKind kind,
      @Nullable String typeUrl,
      @Nullable String javaType,
      @Nullable Constraints constraints) {
    if (kind == null || typeUrl == null) {
      throw new IllegalStateException("JSON Schema: a field has no element type");
    }
    return switch (kind) {
      case SCALAR -> scalar(typeUrl, javaType, constraints);
      case ENUM -> enumRef(typeUrl);
      case MESSAGE -> messageSchema(typeUrl);
      case MAP -> throw new IllegalStateException("JSON Schema: a map is not an element type");
    };
  }

  private ObjectNode scalar(String protoScalar, @Nullable String format, @Nullable Constraints c) {
    ObjectNode schema = mapper.createObjectNode();
    if (format != null) {
      // A java_type format field travels as the string the type is parsed from.
      schema.put("type", "string");
      JsonSchemaConstraints.applyToString(c, schema);
      JsonSchemaFormatHints.apply(format, schema);
      return schema;
    }
    switch (protoScalar) {
      case "string" -> {
        schema.put("type", "string");
        JsonSchemaConstraints.applyToString(c, schema);
      }
      case "bool" -> schema.put("type", "boolean");
      case "bytes" -> {
        schema.put("type", "string");
        schema.put("contentEncoding", "base64");
      }
      case "float", "double" -> {
        // Jackson writes NaN and the infinities as quoted names, and reads them back.
        ArrayNode any = schema.putArray("anyOf");
        ObjectNode number = any.addObject();
        number.put("type", "number");
        JsonSchemaConstraints.applyToNumber(c, number, null, null);
        ObjectNode special = any.addObject();
        special.put("type", "string");
        special.putArray("enum").add("NaN").add("Infinity").add("-Infinity");
      }
      case "int32", "sint32", "sfixed32", "uint32", "fixed32" -> {
        // The unsigned 32-bit types render as their signed bit pattern.
        schema.put("type", "integer");
        JsonSchemaConstraints.applyToNumber(c, schema, INT32_MIN, INT32_MAX);
      }
      case "int64", "sint64", "sfixed64", "uint64", "fixed64" -> {
        schema.put("type", "integer");
        JsonSchemaConstraints.applyToNumber(c, schema, null, null);
      }
      default ->
          throw new IllegalStateException(
              "JSON Schema: no schema for proto scalar \"" + protoScalar + "\"");
    }
    return schema;
  }

  private ObjectNode enumRef(String typeUrl) {
    if (WellKnownTypes.resolve(typeUrl) != null) {
      // google.protobuf.NullValue is the one enum among the well-known types: it is JSON null.
      ObjectNode schema = mapper.createObjectNode();
      schema.put("type", "null");
      return schema;
    }
    return ref(typeUrl);
  }

  private ObjectNode messageSchema(String typeUrl) {
    WellKnownType wkt = WellKnownTypes.resolve(typeUrl);
    if (wkt == null) return ref(typeUrl);
    ObjectNode schema = mapper.createObjectNode();
    switch (wkt.kind()) {
      case DYNAMIC_UNSUPPORTED -> {
        switch (wkt.fqn()) {
          case "google.protobuf.Struct" -> schema.put("type", "object");
          case "google.protobuf.ListValue" -> schema.put("type", "array");
          default -> {
            // Value and Any hold any JSON: the empty schema.
          }
        }
      }
      case BYTES_WRAPPER -> {
        schema.put("type", "string");
        schema.put("contentEncoding", "base64");
      }
      case WRAPPER -> wrapper(wkt, schema);
      case STRUCTURED -> structured(wkt.fqn(), schema);
    }
    return schema;
  }

  private void wrapper(WellKnownType wkt, ObjectNode schema) {
    String javaType = wkt.javaType() == null ? "" : wkt.javaType().fqn();
    switch (javaType) {
      case "java.lang.Boolean" -> schema.put("type", "boolean");
      case "java.lang.String" -> schema.put("type", "string");
      case "java.lang.Integer" -> {
        schema.put("type", "integer");
        schema.put("minimum", INT32_MIN);
        schema.put("maximum", INT32_MAX);
      }
      case "java.lang.Long" -> {
        // Int64Value and UInt64Value read a JSON number or a quoted number.
        ArrayNode any = schema.putArray("anyOf");
        any.addObject().put("type", "integer");
        ObjectNode quoted = any.addObject();
        quoted.put("type", "string");
        quoted.put("pattern", "^-?[0-9]+$");
      }
      case "java.lang.Float", "java.lang.Double" -> {
        ArrayNode any = schema.putArray("anyOf");
        any.addObject().put("type", "number");
        ObjectNode special = any.addObject();
        special.put("type", "string");
        special.putArray("enum").add("NaN").add("Infinity").add("-Infinity");
      }
      default ->
          throw new IllegalStateException(
              "JSON Schema: wrapper " + wkt.fqn() + " has no schema for " + javaType);
    }
  }

  private void structured(String fqn, ObjectNode schema) {
    switch (fqn) {
      case "google.protobuf.Timestamp" -> {
        ArrayNode any = schema.putArray("anyOf");
        ObjectNode text = any.addObject();
        text.put("type", "string");
        text.put("format", "date-time");
        any.addObject().put("type", "number");
      }
      case "google.protobuf.Duration" -> {
        // The ISO-8601 text, the canonical {seconds, nanos} object and a plain number are all read.
        ArrayNode any = schema.putArray("anyOf");
        any.addObject().put("type", "string");
        any.addObject().put("type", "number");
        ObjectNode object = any.addObject();
        object.put("type", "object");
        ObjectNode props = object.putObject("properties");
        ObjectNode seconds = props.putObject("seconds");
        ArrayNode secondsAny = seconds.putArray("anyOf");
        secondsAny.addObject().put("type", "integer");
        secondsAny.addObject().put("type", "string");
        props.putObject("nanos").put("type", "integer");
      }
      case "google.protobuf.FieldMask" -> {
        // An array of paths; a lone path as a string is read as a one-member array.
        ArrayNode any = schema.putArray("anyOf");
        ObjectNode array = any.addObject();
        array.put("type", "array");
        array.putObject("items").put("type", "string");
        any.addObject().put("type", "string");
      }
      case "google.protobuf.Empty" -> schema.put("type", "object");
      default ->
          throw new IllegalStateException("JSON Schema: no schema for well-known type " + fqn);
    }
  }

  // --- references ---

  /**
   * A reference to the message or enum with proto FQN {@code protoFqn}, possibly in another file.
   */
  private ObjectNode ref(String protoFqn) {
    FileDescriptorProto declaring = JsonSchemaNames.declaringFile(table, protoFqn);
    String name = JsonSchemaNames.defNameOf(table, protoFqn);
    String pointer = "#/" + defsKeyword() + "/" + name;
    ObjectNode schema = mapper.createObjectNode();
    if (declaring.getName().equals(file.fileName())) {
      schema.put("$ref", pointer);
      return schema;
    }
    ProtoFile foreign =
        foreignModels.computeIfAbsent(
            declaring.getName(),
            n -> new ModelLoader(table, table.javaPackage(declaring)).load(declaring));
    if (!emitsSchema.test(foreign)) {
      throw new IllegalStateException(
          "JSON Schema: "
              + file.fileName()
              + " references "
              + protoFqn
              + " from "
              + declaring.getName()
              + ", which gets no JSON Schema (turn recordbuf.json_schema on for it, and keep"
              + " recordbuf.jackson on)");
    }
    schema.put(
        "$ref",
        JsonSchemaNames.relativeRef(ownPath, JsonSchemaNames.schemaPathOf(table, declaring))
            + pointer);
    return schema;
  }

  // --- helpers ---

  /** The schema that also accepts {@code null}. */
  private ObjectNode nullable(ObjectNode leaf) {
    JsonNode type = leaf.get("type");
    if (type != null && type.isString() && leaf.get("$ref") == null) {
      ArrayNode both = mapper.createArrayNode();
      both.add(type.asString());
      both.add("null");
      leaf.set("type", both);
      return leaf;
    }
    if (leaf.isEmpty()) return leaf;
    JsonNode alternatives = leaf.get("anyOf");
    if (alternatives != null && alternatives.isArray() && leaf.size() == 1) {
      ((ArrayNode) alternatives).addObject().put("type", "null");
      return leaf;
    }
    ObjectNode wrapped = mapper.createObjectNode();
    ArrayNode any = wrapped.putArray("anyOf");
    any.add(leaf);
    any.addObject().put("type", "null");
    return wrapped;
  }

  private static List<String> append(List<String> path, String name) {
    List<String> out = new ArrayList<>(path);
    out.add(name);
    return out;
  }
}
