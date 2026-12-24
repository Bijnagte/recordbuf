package bijnagte.recordbuf.plugin.jsonschema;

import bijnagte.recordbuf.plugin.core.DeclaredDefaults;
import bijnagte.recordbuf.plugin.core.GeneratedFiles;
import bijnagte.recordbuf.plugin.model.Constraints;
import bijnagte.recordbuf.plugin.model.Enum;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.InputTypes;
import bijnagte.recordbuf.plugin.model.JacksonTemporalFormat;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import bijnagte.recordbuf.plugin.types.WellKnownTypes;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON Schema of one proto file: a single document whose {@code $defs} describe the JSON of the
 * file's records in both directions, through the Jackson surface.
 *
 * <p>An <em>output</em> definition, {@code Pet}, says what a record writes. A property is {@code
 * required} when every record writes it, a value has the one form that is written, a oneof is one
 * alternative per member, and nothing is said about limits, which a record does not enforce.
 *
 * <p>An <em>input</em> definition, {@code PetInput}, says what a record reads. A property is {@code
 * required} only when a {@code recordbuf.constraints} option demands a value, every form that reads
 * is allowed, a field that tracks presence also allows {@code null}, and the constraints apply.
 * {@link InputTypes} decides which messages have which.
 *
 * <p>Objects never set {@code additionalProperties: false}, because records retain unknown
 * properties. An enum has one definition for both directions.
 *
 * <p>A composite's definition describes its flat Jackson JSON, in which a flattened view is no
 * property. A required view joins {@code allOf} as a reference to the view's definition of the same
 * direction, or is inlined when it has none. A nullable view's properties are inlined, and none is
 * required.
 *
 * <p>The tree is built with Jackson and printed with its default pretty printer. Member order is
 * deterministic: {@code $schema}, {@code $comment}, then {@code $defs}, in which the enums come
 * first, then the messages in declaration order, each output before its input and before its nested
 * messages, then the inputs of messages that are generated elsewhere.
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
  private final InputTypes inputTypes;
  private final boolean input;
  private final String ownPath;
  private final JsonMapper mapper = JsonMapper.builder().build();
  private final Map<String, ProtoFile> foreignModels = new HashMap<>();

  private JsonSchemaGenerator(
      ProtoFile file,
      FileTable table,
      JsonSchemaVersion version,
      Predicate<ProtoFile> emitsSchema,
      InputTypes inputTypes,
      boolean input) {
    this.file = file;
    this.table = table;
    this.version = version;
    this.emitsSchema = emitsSchema;
    this.inputTypes = inputTypes;
    this.input = input;
    this.ownPath = JsonSchemaNames.schemaPath(file);
  }

  /**
   * The schema text of {@code file}.
   *
   * @param table the request's type table, to resolve types of other files
   * @param version the spec version to write
   * @param emitsSchema whether another file of the request gets a schema of its own, which a
   *     reference into it needs
   * @param inputTypes which messages have an input definition, an output definition or both
   * @return the schema, ending in a newline
   * @throws IllegalStateException when the file references a type whose file gets no schema, or two
   *     definitions would have one name
   */
  public static String generate(
      ProtoFile file,
      FileTable table,
      JsonSchemaVersion version,
      Predicate<ProtoFile> emitsSchema,
      InputTypes inputTypes) {
    return new Document(
            file,
            new JsonSchemaGenerator(file, table, version, emitsSchema, inputTypes, false),
            new JsonSchemaGenerator(file, table, version, emitsSchema, inputTypes, true))
        .render();
  }

  /** The document: which definitions it holds, and under which names. */
  private static final class Document {
    private final ProtoFile file;
    private final JsonSchemaGenerator outputs;
    private final JsonSchemaGenerator inputs;
    private final InputTypes inputTypes;

    /** What each name in {@code $defs} stands for, to report a clash. */
    private final Map<String, String> claimed = new HashMap<>();

    private Document(ProtoFile file, JsonSchemaGenerator outputs, JsonSchemaGenerator inputs) {
      this.file = file;
      this.outputs = outputs;
      this.inputs = inputs;
      this.inputTypes = outputs.inputTypes;
    }

    private String render() {
      ObjectNode root = outputs.mapper.createObjectNode();
      root.put("$schema", outputs.version.schemaUri());
      root.put("$comment", GeneratedFiles.MARKER + " Proto: " + file.fileName());
      ObjectNode defs = root.putObject(outputs.defsKeyword());
      for (Enum e : file.enums()) {
        addEnum(defs, e, List.of(e.name()));
      }
      for (Message m : file.messages()) {
        addNestedEnums(defs, m, List.of(m.name()));
      }
      for (Message m : file.messages()) {
        addMessage(defs, m, List.of(m.name()));
      }
      for (String protoFqn : inputTypes.localInputs(file.fileName())) {
        String name = JsonSchemaNames.inputNameOf(inputs.table, protoFqn);
        claim(name, "the input of " + protoFqn + ", which another run generates");
        defs.set(name, inputs.definition(inputs.message(protoFqn)));
      }
      return WRITER.writeValueAsString(root) + "\n";
    }

    private void addMessage(ObjectNode defs, Message m, List<String> path) {
      String name = JsonSchemaNames.defName(path);
      String protoFqn = file.protoPackage().isEmpty() ? name : file.protoPackage() + "." + name;
      if (inputTypes.emitsOutput(protoFqn)) {
        claim(name, "the message " + protoFqn);
        defs.set(name, outputs.definition(m));
      }
      if (inputTypes.emitsInput(protoFqn)) {
        claim(JsonSchemaNames.inputName(name), "the input of " + protoFqn);
        defs.set(JsonSchemaNames.inputName(name), inputs.definition(m));
      }
      for (Message nested : m.nestedMessages()) {
        addMessage(defs, nested, append(path, nested.name()));
      }
    }

    private void addNestedEnums(ObjectNode defs, Message m, List<String> path) {
      for (Enum e : m.nestedEnums()) {
        addEnum(defs, e, append(path, e.name()));
      }
      for (Message nested : m.nestedMessages()) {
        addNestedEnums(defs, nested, append(path, nested.name()));
      }
    }

    private void addEnum(ObjectNode defs, Enum e, List<String> path) {
      String name = JsonSchemaNames.defName(path);
      claim(name, "the enum " + name);
      ObjectNode schema = defs.putObject(name);
      schema.put("type", "string");
      ArrayNode names = schema.putArray("enum");
      for (Enum.EnumConstant c : e.constants()) {
        names.add(c.name());
        for (String alias : c.aliases()) {
          names.add(alias);
        }
      }
      markDeprecated(schema, e.deprecated());
    }

    private void claim(String name, String owner) {
      String earlier = claimed.putIfAbsent(name, owner);
      if (earlier != null) {
        throw new IllegalStateException(
            "JSON Schema: "
                + file.fileName()
                + " would define "
                + name
                + " twice, for "
                + earlier
                + " and for "
                + owner
                + "; rename one, or change what (recordbuf.usage) says about it");
      }
    }
  }

  /** The keyword that holds named definitions in the selected spec version. */
  private String defsKeyword() {
    return switch (version) {
      case V2020_12 -> "$defs";
    };
  }

  // --- messages ---

  /** The schema of {@code m} in this generator's direction. */
  private ObjectNode definition(Message m) {
    ObjectNode schema = mapper.createObjectNode();
    schema.put("type", "object");
    if (m.comment() != null) {
      schema.put("description", m.comment().strip());
    }
    markDeprecated(schema, m.deprecated());
    Members members =
        new Members(mapper.createObjectNode(), new ArrayList<>(), mapper.createArrayNode());
    addMembers(m, false, members);
    if (!members.properties().isEmpty()) {
      schema.set("properties", members.properties());
    }
    if (!members.required().isEmpty()) {
      ArrayNode names = schema.putArray("required");
      members.required().forEach(names::add);
    }
    if (!members.allOf().isEmpty()) {
      schema.set("allOf", members.allOf());
    }
    return schema;
  }

  /** What a definition is collected into. */
  private record Members(ObjectNode properties, List<String> required, ArrayNode allOf) {}

  /**
   * Adds the members of {@code m}: its own, and those of the views it flattens. With {@code
   * absentable}, {@code m} is a view that can be absent, which writes none of its properties, so
   * none is required.
   *
   * <p>A required view composes the composite by reference: the composite's flat JSON holds every
   * property of the view, under the view's own rules, so a TypeScript type generated from the
   * schema is built from the view's type.
   */
  private void addMembers(Message m, boolean absentable, Members into) {
    for (Field f : m.fields()) {
      String view = f.flattenTarget();
      if (view == null) {
        into.properties().set(f.jsonName(), propertySchema(f, f.isNullable()));
        if (!absentable && isRequired(f)) {
          into.required().add(f.jsonName());
        }
        continue;
      }
      boolean viewAbsentable = absentable || !isNotNull(f);
      if (!viewAbsentable && hasDefinition(view)) {
        into.allOf().add(ref(view));
      } else {
        addMembers(message(view), viewAbsentable, into);
      }
    }
    for (Oneof oneof : m.oneofs()) {
      if (input) {
        addInputOneof(oneof, into);
      } else {
        addOutputOneof(oneof, into);
      }
    }
  }

  /**
   * Whether the property is always there. A record writes a component that is never null, and one
   * whose field is {@code not_null}: {@code not_blank} and {@code not_empty} do not keep a nullable
   * component from being null.
   */
  private boolean isRequired(Field f) {
    return input
        ? JsonSchemaConstraints.requiresValue(f.constraints())
        : !f.isNullable() || isNotNull(f);
  }

  private static boolean isNotNull(Field f) {
    Constraints c = f.constraints();
    return c != null && c.notNull();
  }

  private boolean hasDefinition(String protoFqn) {
    return input ? inputTypes.emitsInput(protoFqn) : inputTypes.emitsOutput(protoFqn);
  }

  // --- oneofs ---

  /**
   * A oneof is flat: each member is a property under its JSON name, next to a discriminator
   * property naming the set member. An input may leave the discriminator out. At most one member
   * may be present, and a discriminator that names a member needs that member.
   */
  private void addInputOneof(Oneof oneof, Members into) {
    List<Field> members = oneof.members();
    String discriminator = oneof.jsonProperty();
    ObjectNode disc = into.properties().putObject(discriminator);
    disc.put("type", "string");
    ArrayNode names = disc.putArray("enum");
    for (Field member : members) {
      names.add(member.jsonName());
      // A oneof member tracks presence: an explicit null reads as unset.
      into.properties().set(member.jsonName(), propertySchema(member, true));
    }
    for (int i = 0; i < members.size(); i++) {
      for (int j = i + 1; j < members.size(); j++) {
        ObjectNode both = mapper.createObjectNode();
        ArrayNode pair = both.putArray("allOf");
        pair.add(present(members.get(i)));
        pair.add(present(members.get(j)));
        into.allOf().addObject().set("not", both);
      }
    }
    for (Field member : members) {
      ObjectNode rule = into.allOf().addObject();
      ObjectNode when = rule.putObject("if");
      when.putObject("properties").putObject(discriminator).put("const", member.jsonName());
      when.putArray("required").add(discriminator);
      rule.set("then", present(member));
    }
  }

  /**
   * A schema that holds when the member is set: its property is there and not null. Of a member
   * that holds any JSON, null is a value like any other.
   */
  private ObjectNode present(Field member) {
    ObjectNode schema = mapper.createObjectNode();
    schema.putArray("required").add(member.jsonName());
    boolean holdsNull =
        member.shape() instanceof FieldShape.Wkt(WellKnownType wkt)
            && (wkt == WellKnownType.VALUE || wkt == WellKnownType.ANY);
    if (!holdsNull) {
      schema
          .putObject("properties")
          .putObject(member.jsonName())
          .putObject("not")
          .put("type", "null");
    }
    return schema;
  }

  /**
   * A record writes the discriminator and the member it names, or neither, so the oneof is one
   * alternative per member and one with nothing. A code generator can turn that into a union that
   * the discriminator tells apart.
   */
  private void addOutputOneof(Oneof oneof, Members into) {
    String discriminator = oneof.jsonProperty();
    ArrayNode alternatives = into.allOf().addObject().putArray("oneOf");
    ObjectNode unset = mapper.createObjectNode();
    unset.put(discriminator, false);
    for (Field member : oneof.members()) {
      ObjectNode alternative = alternatives.addObject();
      alternative.put("type", "object");
      ObjectNode properties = alternative.putObject("properties");
      properties.putObject(discriminator).put("const", member.jsonName());
      properties.set(member.jsonName(), propertySchema(member, true));
      alternative.putArray("required").add(discriminator).add(member.jsonName());
      unset.put(member.jsonName(), false);
    }
    ObjectNode none = alternatives.addObject();
    none.put("type", "object");
    none.set("properties", unset);
  }

  // --- fields ---

  private ObjectNode propertySchema(Field f, boolean presence) {
    ObjectNode schema = fieldSchema(f, presence);
    markDeprecated(schema, f.deprecated());
    return schema;
  }

  private static void markDeprecated(ObjectNode schema, boolean deprecated) {
    if (deprecated) {
      schema.put("deprecated", true);
    }
  }

  private ObjectNode fieldSchema(Field f, boolean presence) {
    // A record does not enforce limits, so its output can break them.
    Constraints c = input ? f.constraints() : null;
    ObjectNode schema;
    FieldShape shape = f.shape();
    if (shape instanceof FieldShape.Map map) {
      schema = mapper.createObjectNode();
      schema.put("type", "object");
      schema.set(
          "additionalProperties",
          elementSchema(map.value(), c == null ? null : c.values(), Temporal.MAP_VALUE));
      // A property name is always a string, so only a string key's constraints carry over.
      if (c != null && c.keys() != null && map.key().proto() == ProtoScalar.STRING) {
        ObjectNode names = mapper.createObjectNode();
        JsonSchemaConstraints.applyToString(c.keys(), names);
        if (!names.isEmpty()) {
          schema.set("propertyNames", names);
        }
      }
      JsonSchemaConstraints.applyToMap(c, schema);
      return schema;
    }
    Temporal temporal =
        f.jacksonFormat() == JacksonTemporalFormat.CANONICAL ? Temporal.CANONICAL : Temporal.ISO;
    if (f.isRepeated()) {
      schema = mapper.createObjectNode();
      schema.put("type", "array");
      schema.set("items", elementSchema(shape, c == null ? null : c.items(), temporal));
      JsonSchemaConstraints.applyToList(c, schema);
      return schema;
    }
    ObjectNode leaf = elementSchema(shape, c, temporal);
    if (input && presence && !JsonSchemaConstraints.requiresValue(c)) {
      leaf = nullable(leaf);
    }
    // On an output it would describe a property that is absent.
    Object value = input ? DeclaredDefaults.json(f) : null;
    if (value != null) {
      leaf.set("default", mapper.valueToTree(value));
    }
    return leaf;
  }

  /**
   * The schema of one value. {@code constraints} are applied only when the element is a plain
   * scalar, the one place a recordbuf constraint can hold.
   */
  private ObjectNode elementSchema(
      FieldShape shape, @Nullable Constraints constraints, Temporal temporal) {
    return switch (shape) {
      case FieldShape.Scalar scalar -> scalar(scalar, constraints);
      case FieldShape.Enum(String protoFqn) -> enumRef(protoFqn);
      case FieldShape.Message(String protoFqn) -> ref(protoFqn);
      case FieldShape.Wkt(WellKnownType wkt) -> wktSchema(wkt, temporal);
      case FieldShape.Map _ ->
          throw new IllegalStateException("JSON Schema: a map is not an element type");
    };
  }

  private ObjectNode scalar(FieldShape.Scalar scalar, @Nullable Constraints c) {
    ObjectNode schema = mapper.createObjectNode();
    String format = scalar.formatJavaType();
    if (format != null) {
      // A java_type format field travels as the string the type is parsed from.
      schema.put("type", "string");
      JsonSchemaConstraints.applyToString(c, schema);
      JsonSchemaFormatHints.apply(format, schema);
      return schema;
    }
    switch (scalar.proto()) {
      case STRING -> {
        schema.put("type", "string");
        JsonSchemaConstraints.applyToString(c, schema);
      }
      case BOOL -> schema.put("type", "boolean");
      case BYTES -> {
        schema.put("type", "string");
        schema.put("contentEncoding", "base64");
      }
      case FLOAT, DOUBLE -> {
        // Jackson writes NaN and the infinities as quoted names, and reads them back.
        ArrayNode any = schema.putArray("anyOf");
        ObjectNode number = any.addObject();
        number.put("type", "number");
        JsonSchemaConstraints.applyToNumber(c, number, null, null);
        ObjectNode special = any.addObject();
        special.put("type", "string");
        special.putArray("enum").add("NaN").add("Infinity").add("-Infinity");
      }
      case INT32, SINT32, SFIXED32, UINT32, FIXED32 -> {
        // The unsigned 32-bit types render as their signed bit pattern.
        schema.put("type", "integer");
        JsonSchemaConstraints.applyToNumber(c, schema, INT32_MIN, INT32_MAX);
      }
      case INT64, SINT64, SFIXED64, UINT64, FIXED64 -> {
        schema.put("type", "integer");
        JsonSchemaConstraints.applyToNumber(c, schema, null, null);
      }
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
    return refTo(typeUrl, JsonSchemaNames.defNameOf(table, typeUrl));
  }

  /** How a {@code Timestamp} or {@code Duration} is written where it stands. */
  private enum Temporal {
    /** ISO-8601 text. */
    ISO,
    /** The {@code {seconds, nanos}} object: {@code jackson_format = "canonical"}. */
    CANONICAL,
    /** ISO-8601 text, read by Jackson itself: the record puts no deserializer on a map value. */
    MAP_VALUE
  }

  private ObjectNode wktSchema(WellKnownType wkt, Temporal temporal) {
    ObjectNode schema = mapper.createObjectNode();
    switch (wkt) {
      case TIMESTAMP -> {
        ObjectNode text = mapper.createObjectNode();
        text.put("type", "string");
        text.put("format", "date-time");
        return temporalSchema(text, temporal);
      }
      case DURATION -> {
        // No format: duration, which has neither the fractions nor the signs of an ISO duration.
        ObjectNode text = mapper.createObjectNode();
        text.put("type", "string");
        return temporalSchema(text, temporal);
      }
      case FIELD_MASK -> {
        schema.put("type", "array");
        schema.putObject("items").put("type", "string");
      }
      case EMPTY -> schema.put("type", "object");
      case BOOL_VALUE -> schema.put("type", "boolean");
      case STRING_VALUE -> schema.put("type", "string");
      case INT32_VALUE -> {
        schema.put("type", "integer");
        schema.put("minimum", INT32_MIN);
        schema.put("maximum", INT32_MAX);
      }
      case UINT32_VALUE -> {
        // Unsigned: the JSON surface renders the stored bits re-interpreted as 0..4294967295
        // through the :recordbuf-json JsonUInt32 pair, so the schema pins the proto3 JSON range.
        schema.put("type", "integer");
        schema.put("minimum", 0L);
        schema.put("maximum", 0xFFFFFFFFL);
      }
      case INT64_VALUE -> {
        if (!input) {
          schema.put("type", "integer");
          return schema;
        }
        // Int64Value reads a JSON number or a quoted number.
        ArrayNode any = schema.putArray("anyOf");
        any.addObject().put("type", "integer");
        ObjectNode quoted = any.addObject();
        quoted.put("type", "string");
        quoted.put("pattern", "^-?[0-9]+$");
      }
      case UINT64_VALUE -> {
        // Unsigned: the JSON surface renders the stored bits re-interpreted as
        // 0..18446744073709551615 through the :recordbuf-json JsonUInt64 pair, so the
        // schema pins the proto3 JSON range. The maximum exceeds Long.MAX_VALUE, so it is
        // a BigDecimal (which serializes as the exact integer literal).
        ObjectNode number = mapper.createObjectNode();
        number.put("type", "integer");
        number.put("minimum", 0L);
        number.put("maximum", new BigDecimal("18446744073709551615"));
        if (!input) {
          return number;
        }
        ArrayNode any = schema.putArray("anyOf");
        any.add(number);
        ObjectNode quoted = any.addObject();
        quoted.put("type", "string");
        quoted.put("pattern", "^[0-9]+$");
      }
      case FLOAT_VALUE, DOUBLE_VALUE -> {
        ArrayNode any = schema.putArray("anyOf");
        any.addObject().put("type", "number");
        ObjectNode special = any.addObject();
        special.put("type", "string");
        special.putArray("enum").add("NaN").add("Infinity").add("-Infinity");
      }
      case BYTES_VALUE -> {
        schema.put("type", "string");
        schema.put("contentEncoding", "base64");
      }
      case STRUCT -> schema.put("type", "object");
      case LIST_VALUE -> schema.put("type", "array");
      case ANY -> {
        if (!input) {
          schema.put("type", "object");
          ObjectNode properties = schema.putObject("properties");
          properties.putObject("typeUrl").put("type", "string");
          properties.putObject("value");
          schema.putArray("required").add("typeUrl");
        }
      }
      case VALUE, NULL_VALUE -> {
        // Value holds any JSON: the empty schema.
      }
    }
    return schema;
  }

  /** The form a temporal is written in, or every form it is read from. */
  private ObjectNode temporalSchema(ObjectNode text, Temporal temporal) {
    if (!input) {
      return temporal == Temporal.CANONICAL ? secondsNanos() : text;
    }
    ObjectNode schema = mapper.createObjectNode();
    ArrayNode any = schema.putArray("anyOf");
    any.add(text);
    if (temporal == Temporal.MAP_VALUE) {
      any.addObject().put("type", "number");
    } else {
      any.addObject().put("type", "integer");
      any.add(secondsNanos());
    }
    return schema;
  }

  private ObjectNode secondsNanos() {
    ObjectNode schema = mapper.createObjectNode();
    schema.put("type", "object");
    ObjectNode properties = schema.putObject("properties");
    ObjectNode seconds = properties.putObject("seconds");
    ObjectNode nanos = properties.putObject("nanos");
    nanos.put("type", "integer");
    if (input) {
      ArrayNode any = seconds.putArray("anyOf");
      any.addObject().put("type", "integer");
      any.addObject().put("type", "string");
    } else {
      seconds.put("type", "string");
      schema.putArray("required").add("seconds").add("nanos");
    }
    return schema;
  }

  // --- references ---

  /** A reference to the definition, in this direction, of the message {@code protoFqn}. */
  private ObjectNode ref(String protoFqn) {
    if (!input) {
      return refTo(protoFqn, JsonSchemaNames.defNameOf(table, protoFqn));
    }
    String name = JsonSchemaNames.inputNameOf(table, protoFqn);
    if (inputTypes.emitsInput(protoFqn)) {
      return refTo(protoFqn, name);
    }
    if (!inputTypes.localInputs(file.fileName()).contains(protoFqn)) {
      throw new IllegalStateException("JSON Schema: no input definition for " + protoFqn);
    }
    ObjectNode schema = mapper.createObjectNode();
    schema.put("$ref", pointer(name));
    return schema;
  }

  private String pointer(String name) {
    return "#/" + defsKeyword() + "/" + name;
  }

  /** The model of the file that declares {@code protoFqn}. */
  private ProtoFile declaringModel(String protoFqn) {
    FileDescriptorProto declaring = JsonSchemaNames.declaringFile(table, protoFqn);
    return declaring.getName().equals(file.fileName())
        ? file
        : foreignModels.computeIfAbsent(declaring.getName(), n -> table.model(declaring));
  }

  /** The model of the message {@code protoFqn}, which may be declared in another file. */
  private Message message(String protoFqn) {
    String path = JsonSchemaNames.defNameOf(table, protoFqn);
    List<Message> scope = declaringModel(protoFqn).messages();
    Message found = null;
    for (String name : path.split("\\.", -1)) {
      found =
          scope.stream()
              .filter(m -> m.name().equals(name))
              .findFirst()
              .orElseThrow(
                  () -> new IllegalStateException("JSON Schema: " + protoFqn + " is no message"));
      scope = found.nestedMessages();
    }
    return Objects.requireNonNull(found, protoFqn);
  }

  /**
   * A reference to the definition {@code name}, in the document of the file of {@code protoFqn}.
   */
  private ObjectNode refTo(String protoFqn, String name) {
    FileDescriptorProto declaring = JsonSchemaNames.declaringFile(table, protoFqn);
    ObjectNode schema = mapper.createObjectNode();
    if (declaring.getName().equals(file.fileName())) {
      schema.put("$ref", pointer(name));
      return schema;
    }
    ProtoFile foreign = declaringModel(protoFqn);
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
            + pointer(name));
    return schema;
  }

  // --- helpers ---

  /** The schema that also accepts {@code null}. */
  private ObjectNode nullable(ObjectNode leaf) {
    JsonNode type = leaf.get("type");
    // An enum keyword holds whatever the type is, so null needs an alternative of its own.
    if (type != null && type.isString() && !leaf.has("$ref") && !leaf.has("enum")) {
      ArrayNode both = mapper.createArrayNode();
      both.add(type.asString());
      both.add("null");
      leaf.set("type", both);
      return leaf;
    }
    if (leaf.isEmpty()) {
      return leaf;
    }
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
