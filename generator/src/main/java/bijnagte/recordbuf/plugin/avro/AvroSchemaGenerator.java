package bijnagte.recordbuf.plugin.avro;

import bijnagte.recordbuf.plugin.core.CodecTraits;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.Oneof;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.types.ProtoScalar;
import bijnagte.recordbuf.plugin.types.WellKnownType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The Avro schema ({@code .avsc}) emitter. The schema is built as a Jackson tree and
 * pretty-printed, not assembled from JSON strings. The WKT mapping lives once, as Jackson {@link
 * JsonNode} trees in {@link #WKT_SCHEMA}, and every field and record type is composed from those
 * nodes.
 *
 * <p><b>Document shape.</b> The {@code .avsc} document is the <em>root</em> record plus the whole
 * reachable type graph: a {@code protocol} key naming the declaring {@code .proto} file, the
 * document's {@code namespace} (the root file's proto package), a {@code types} array holding every
 * non-root reachable record (plus the map pair-entry records and the shared unknown-field entry
 * record), and the root record itself as the document's {@code message}. The whole file compiles
 * into one Avro package: {@code specificRecordFqn} of the root (and every reachable record, via its
 * registry namespace).
 *
 * <p><b>Field mapping.</b> A non-repeated message field references its reachable record by Avro
 * name, under a {@code null}-first union when it closes a cycle ({@link
 * AvroRegistry#isCycleClosing}); a repeated field wraps its element; a map is a JSON object for a
 * string key, or an array of named key/value pair records otherwise; a oneof is a {@code
 * null}-first union of its members. Every bridged record ends with the recordbuf unknown-field
 * carrier as a trailing {@code unknownFields} array field. It has the same shape as the proto
 * unknown-field carrier, so unrecognized fields survive the {@code .avsc} round trip.
 *
 * <p><b>Defaults.</b> Every field but a {@code not_null} one has its proto default as the Avro
 * default, so a message can gain fields and still read older data.
 *
 * <p><b>WKTs.</b> A WKT reference maps to its fixed Avro fragment, not to the generated message
 * type:
 *
 * <table border="1">
 *   <caption>proto well-known type → Avro</caption>
 *   <tr><th>proto</th><th>Avro</th></tr>
 *   <tr><td>google.protobuf.Timestamp</td><td>long</td></tr>
 *   <tr><td>google.protobuf.Duration</td><td>{type:record,name:Duration, fields: [seconds:long,
 *       nanos:int]}</td></tr>
 *   <tr><td>google.protobuf.StringValue</td><td>[null, string]</td></tr>
 *   <tr><td>google.protobuf.BoolValue</td><td>[null, boolean]</td></tr>
 *   <tr><td>google.protobuf.BytesValue</td><td>[null, bytes]</td></tr>
 *   <tr><td>google.protobuf.Int64Value</td><td>[null, long]</td></tr>
 *   <tr><td>google.protobuf.DoubleValue</td><td>[null, double]</td></tr>
 *   <tr><td>google.protobuf.FieldMask</td><td>[null, string]</td></tr>
 *   <tr><td>google.protobuf.NullValue</td><td>[null, the NullValue closed enum]</td></tr>
 *   <tr><td>a dynamic WKT ({@code Struct}/{@code Value}/{@code ListValue}/{@code Any}) on a
 *   jackson-enabled file</td><td>[null, {type:record,name:RecordbufDynamicWkt,
 *   fields:[format,contentType,payload]}] — the JSON envelope</td></tr>
 *   <tr><td>google.protobuf.Empty</td><td>{type:record,name:Empty, fields:[]}</td></tr>
 * </table>
 *
 * <p>WKTs are inlined wherever referenced (their nodes appear in the document). A well-known type
 * with no static schema (a <em>dynamic</em> WKT such as {@code Struct} or {@code Any}) is
 * <em>not</em> in the table: on a jackson-enabled file it maps to the shared JSON envelope record
 * ({@link #dynamicWktRecord}); on a jackson-disabled file it is a message reference that resolves
 * nowhere, so the registry fails loud — rejecting the bridge rather than emit a schema that
 * silently drops data.
 *
 * <p><b>Enum mapping.</b> An enum maps to {@code string}, the named constant's <em>name</em> — the
 * open-ended choice for undefined values: an unknown wire number survives as a (possibly
 * unrecognized) string instead of coercing to a constant.
 *
 * <p><b>Unknown reference fail-loud.</b> A message reference that is neither a WKT nor a reachable
 * record fails loud ({@link AvroUnsupportedException}): the bridge never emits a dangling schema
 * reference.
 *
 * <p><b>uint64 bit-exactness.</b> A {@code uint64} scalar maps to Avro {@code long} (8-byte two's
 * complement): values &ge; 2^63 round-trip as their negative two's-complement reading, then back to
 * the original value on decode — bit-exact, with the negative display documented as the accepted
 * tradeoff (the Avro schema has no unsigned 64-bit type).
 *
 * <p>The emitted tree is the {@code .avsc} contract: the same tree (or a parse of it) drives the
 * converter and the specific-record list, so the schema is the single source of truth for the
 * bridge.
 */
public final class AvroSchemaGenerator {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** The {@code .avsc} pretty printer: canonical, human-readable JSON. */
  private static final ObjectWriter PRETTY = MAPPER.writerWithDefaultPrettyPrinter();

  // The WKT mapping: the single source of how each well-known type maps to Avro, one Jackson tree
  // per type. A fragment is that tree serialized.
  private static final Map<WellKnownType, JsonNode> WKT_SCHEMA = wktSchema();

  /**
   * Whether the Avro bridge maps a WKT to a static fragment. A dynamic WKT has none, so it fails
   * loud at registry/field level.
   */
  static boolean isAvroMapped(WellKnownType wkt) {
    return WKT_SCHEMA.containsKey(wkt);
  }

  private AvroSchemaGenerator() {}

  /**
   * The proto package → Avro namespace mapping: the proto package is the Avro namespace, verbatim
   * (a proto package is an already-dotted Avro namespace; the "javaPackage + .avro" rule applies
   * only to the specific-record Java package — see {@link #specificRecordFqn}).
   */
  public static String avroNamespace(@Nullable String protoPackage) {
    if (protoPackage == null || protoPackage.isBlank()) {
      return "";
    }
    return protoPackage;
  }

  /**
   * The specific-record Java package: the (javaPackage-suffixed) proto package's parent — i.e. the
   * Java package of the record — with {@code .avro} appended.
   */
  public static String specificRecordFqn(String recordFqn) {
    if (recordFqn == null || recordFqn.isBlank()) {
      return "avro";
    }
    int dot = recordFqn.lastIndexOf('.');
    String pkg = dot < 0 ? "" : recordFqn.substring(0, dot);
    String name = dot < 0 ? recordFqn : recordFqn.substring(dot + 1);
    return (pkg.isEmpty() ? "" : pkg + ".") + "avro." + name;
  }

  /**
   * The specific record's Java class name: the proto message name with the first letter of each
   * {@code _}-separated segment uppercased, plus an {@code Avro} suffix.
   */
  public static String specificRecordName(String messageName) {
    if (messageName == null || messageName.isEmpty()) {
      return "Avro";
    }
    String[] parts = messageName.split("_", -1); // explicit: the loop skips empty segments
    StringBuilder b = new StringBuilder();
    for (String part : parts) {
      if (!part.isEmpty()) {
        b.append(Character.toUpperCase(part.charAt(0)));
        if (part.length() > 1) {
          b.append(part.substring(1));
        }
      }
    }
    String base = b.length() == 0 ? "X" : b.toString();
    return base + "Avro";
  }

  /**
   * Generate the whole {@code .avsc} document for a bridged file's root message: the root record
   * (the document's {@code message}) plus the reachable type graph as {@code types}.
   *
   * <p><b>Null/empty files.</b> An unparseable, or type-less, file has no bridgeable root: an empty
   * document is <em>skipped</em> (the bridge emits nothing, no diagnostic).
   *
   * <p><b>Unsupported types fail loud.</b> A field whose type cannot be mapped ({@link #typeNode})
   * aborts the whole generation with {@link AvroUnsupportedException} — the bridge emits a
   * diagnostic and no file, never a half-generated {@code .avsc} with a silent gap.
   *
   * @param file the declaring file
   * @param root the bridged root message (a top-level message of {@code file})
   * @param table the request's type-resolution table, or null for single-file input
   * @return the pretty-printed {@code .avsc} document, or {@code ""} when there is no bridgeable
   *     root
   * @throws AvroUnsupportedException when a field type has no static Avro mapping
   */
  public static String schema(ProtoFile file, Message root, @Nullable FileTable table) {
    if (file == null || root == null || file.messages().isEmpty()) {
      return "";
    }
    AvroRegistry registry = AvroRegistry.build(file, root, table);
    return pretty(document(file, root, registry));
  }

  /** Convenience for single-file input (no type-resolution table). */
  public static String schema(ProtoFile file, Message root) {
    return schema(file, root, null);
  }

  // ---- the .avsc document ----

  /**
   * The {@code .avsc} document tree: a {@code protocol} key naming the declaring {@code .proto},
   * the document's namespace, the non-root reachable records (and pair/entry records) as {@code
   * types}, and the root record as the document's {@code message}.
   */
  public static ObjectNode document(ProtoFile file, Message root, AvroRegistry registry) {
    ObjectNode doc = MAPPER.createObjectNode();
    doc.put("protocol", file.fileName());
    if (!registry.documentNamespace().isEmpty()) {
      doc.put("namespace", registry.documentNamespace());
    }

    String rootFqn = registry.fqnOf(root);
    ArrayNode types = MAPPER.createArrayNode();
    // The full names the document defines, so a shared record that would reuse one fails loud.
    Set<String> addedNames = new LinkedHashSet<>();
    for (String fqn : registry.protoFqns()) {
      if (fqn.equals(rootFqn)) {
        continue;
      }
      Message m = registry.messageOf(fqn);
      if (m != null) {
        types.add(recordNode(m, registry));
        String name = registry.nameOf(m);
        if (name != null) {
          addedNames.add(fullName(registry.requireNamespaceOf(m), name));
        }
      }
    }
    // Map pair-entry records (non-string keys): named after the owning field, defined once each.
    for (String fqn : registry.protoFqns()) {
      Message m = registry.messageOf(fqn);
      if (m == null) {
        continue;
      }
      for (Field f : m.fields()) {
        if (f.shape() instanceof FieldShape.Map map && map.key().proto() != ProtoScalar.STRING) {
          String name = mapEntryRecordName(f);
          String namespace = registry.requireNamespaceOf(m);
          if (!addedNames.add(fullName(namespace, name))) {
            throw new AvroUnsupportedException(
                name,
                "two map pair-entry records share a name in the same Avro namespace; the Avro "
                    + "bridge cannot disambiguate");
          }
          JsonNode pair = pairNode(f, map, name, registry);
          // A named record with no namespace of its own compiles into the DEFAULT package; it
          // lives in its owner's namespace, where the owner's short-name reference resolves.
          if (pair.path("namespace").asString("").isEmpty()) {
            ((ObjectNode) pair).put("namespace", namespace);
          }
          types.add(pair);
        }
      }
    }
    // The WKT named types referenced by the reachable graph (Duration/Empty/NullValue), as
    // document types so their specific classes resolve for the consumer.
    for (ObjectNode wkt : wktNamedTypes(registry)) {
      String wktName = wkt.path("name").asString();
      if (!addedNames.add(fullName(wkt.path("namespace").asString(""), wktName))) {
        throw new AvroUnsupportedException(
            wktName,
            "a reachable name occupies a WKT named type's name; the Avro bridge cannot "
                + "disambiguate");
      }
      types.add(wkt);
    }
    // The shared records are defined once in each namespace whose records use them (a record
    // refers to its own namespace's copy); a name collision with a reachable record fails loud.
    for (String namespace : registry.namespaces()) {
      if (registry.hasOneofValueIn(namespace)) {
        if (!addedNames.add(fullName(namespace, AvroRegistry.ONEOF_VALUE_ENTRY))) {
          throw new AvroUnsupportedException(
              AvroRegistry.ONEOF_VALUE_ENTRY,
              "a reachable name occupies the shared oneof-value wrapper's name; the Avro bridge "
                  + "cannot disambiguate");
        }
        ObjectNode oneofRec = oneofValueRecord(registry, namespace);
        oneofRec.put("namespace", namespace);
        types.add(oneofRec);
      }
      for (AvroRegistry.DedicatedValue dedicated : registry.dedicatedValuesIn(namespace)) {
        if (!addedNames.add(fullName(namespace, dedicated.name()))) {
          throw new AvroUnsupportedException(
              dedicated.name(),
              "a reachable name occupies a oneof wrapper's name; the Avro bridge cannot "
                  + "disambiguate");
        }
        ObjectNode dedicatedRec = dedicatedValueRecord(dedicated, registry);
        dedicatedRec.put("namespace", namespace);
        types.add(dedicatedRec);
      }
      if (registry.hasEnvelopeIn(namespace)) {
        String dynamicName = registry.dynamicWktEntryName(namespace);
        if (!addedNames.add(fullName(namespace, dynamicName))) {
          throw new AvroUnsupportedException(
              dynamicName,
              "a reachable name occupies the dynamic-well-known-type envelope record's name;"
                  + " the Avro bridge cannot disambiguate");
        }
        ObjectNode envRec = dynamicWktRecord(registry, namespace);
        envRec.put("namespace", namespace);
        types.add(envRec);
      }
      String entryName = registry.entryRecordName(namespace);
      if (!addedNames.add(fullName(namespace, entryName))) {
        throw new AvroUnsupportedException(
            entryName,
            "a reachable name occupies the unknown-field entry record's name; the Avro bridge "
                + "cannot disambiguate");
      }
      ObjectNode entry = unknownFieldsEntryRecord(registry, namespace);
      if (entry.path("namespace").asString("").isEmpty()) {
        entry.put("namespace", namespace);
      }
      types.add(entry);
    }
    List<ObjectNode> defs = new ArrayList<>();
    for (JsonNode t : types) {
      defs.add((ObjectNode) t);
    }
    ArrayNode ordered = doc.putArray("types");
    for (ObjectNode d : dependencyOrder(defs)) {
      ordered.add(d);
    }

    doc.set("message", recordNode(root, registry));
    return doc;
  }

  /** A named type's full name: the namespace, a dot and the name (the name alone when none). */
  private static String fullName(String namespace, String name) {
    return namespace.isEmpty() ? name : namespace + "." + name;
  }

  /**
   * Whether a oneof member rides the shared {@code {tag, value}} wrapper rather than its own
   * specific record: every member except a user message -- scalars, enums, well-known types (their
   * Avro value in the union), and dynamic well-known types on a jackson file (the JSON envelope). A
   * user message rides it too when another member of the same oneof holds the same message: the two
   * cases would be indistinguishable as union branches, and the tag tells them apart.
   */
  static boolean ridesValueWrapper(Field member, Oneof oneof, AvroRegistry registry) {
    return ridesValueWrapper(member, oneof, registry.jacksonOn());
  }

  /** The {@link #ridesValueWrapper(Field, Oneof, AvroRegistry)} rule with an explicit flag. */
  static boolean ridesValueWrapper(Field member, Oneof oneof, boolean jacksonOn) {
    return switch (member.shape()) {
      case FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Map _ -> true;
      case FieldShape.Message _ -> holdsSameMessageAsAnotherMember(member, oneof);
      case FieldShape.Wkt(WellKnownType wkt) ->
          typeUrlIfWkt(member) != null || (jacksonOn && wkt.nodeType() != null);
    };
  }

  /** Whether two members of {@code oneof} hold the same user message. */
  static boolean hasSharedMessageCase(Oneof oneof) {
    return oneof.members().stream()
        .anyMatch(member ->
            member.shape() instanceof FieldShape.Message
                && holdsSameMessageAsAnotherMember(member, oneof));
  }

  /** Whether another member of {@code oneof} holds the same user message as {@code member}. */
  private static boolean holdsSameMessageAsAnotherMember(Field member, Oneof oneof) {
    String fqn = normalizeRef(referencedFqn(member));
    return oneof.members().stream()
        .anyMatch(other ->
            other.number() != member.number()
                && other.shape() instanceof FieldShape.Message
                && normalizeRef(referencedFqn(other)).equals(fqn));
  }

  /**
   * The shared oneof-value wrapper record: {@code tag} is the active member's proto field number
   * (the same discriminant the record-side oneof carries) and {@code value} its Avro value. The
   * value union holds the primitive branches every document carries, plus the named-record branches
   * {@code namespace}'s copy needs: the WKT {@code Duration} and {@code Empty} records and the
   * dynamic-WKT JSON envelope. The registry lists them for the whole request, so every document
   * that defines the copy defines it the same way. A oneof with a dedicated wrapper does not
   * contribute.
   */
  static ObjectNode oneofValueRecord(AvroRegistry registry, String namespace) {
    Set<String> named = new LinkedHashSet<>();
    for (OneofValueUnions.Branch branch : registry.oneofValueBranchesIn(namespace)) {
      named.add(
          switch (branch) {
            case DURATION -> WKT_NAMED_NAMESPACE + ".Duration";
            case EMPTY -> WKT_NAMED_NAMESPACE + ".Empty";
            case ENVELOPE -> registry.dynamicWktEntryName(namespace);
          });
    }
    return valueRecord(AvroRegistry.ONEOF_VALUE_ENTRY, named);
  }

  /**
   * The branch of the shared oneof-value union a wrapper-riding oneof member needs, or {@code null}
   * when it needs none beyond the primitive ones.
   */
  static OneofValueUnions.@Nullable Branch valueBranch(Field member, boolean jacksonOn) {
    if (jacksonOn
        && member.shape() instanceof FieldShape.Wkt(WellKnownType wkt)
        && wkt.nodeType() != null) {
      return OneofValueUnions.Branch.ENVELOPE;
    }
    WellKnownType wkt = typeUrlIfWkt(member);
    if (wkt == WellKnownType.DURATION) {
      return OneofValueUnions.Branch.DURATION;
    }
    return wkt == WellKnownType.EMPTY ? OneofValueUnions.Branch.EMPTY : null;
  }

  /**
   * The dedicated wrapper record of a oneof with two cases of one message: the shared wrapper's
   * shape (an {@code int} {@code tag} and a {@code value} union), with a value union that holds the
   * primitive branches plus the named-record branches of this oneof's own wrapper-riding members,
   * the shared message among them. Its definition depends on the oneof alone, so every document
   * that reaches the oneof defines it the same way.
   */
  static ObjectNode dedicatedValueRecord(
      AvroRegistry.DedicatedValue dedicated, AvroRegistry registry) {
    String namespace = dedicated.namespace();
    Oneof oneof = dedicated.oneof();
    Set<String> named = new LinkedHashSet<>();
    for (Field member : oneof.members()) {
      if (registry.isEnvelopeField(member)) {
        named.add(registry.dynamicWktEntryName(namespace));
      } else if (typeUrlIfWkt(member) == WellKnownType.DURATION) {
        named.add(WKT_NAMED_NAMESPACE + ".Duration");
      } else if (typeUrlIfWkt(member) == WellKnownType.EMPTY) {
        named.add(WKT_NAMED_NAMESPACE + ".Empty");
      } else if (member.shape() instanceof FieldShape.Message
          && ridesValueWrapper(member, oneof, registry)) {
        String ref = registry.referenceFrom(normalizeRef(referencedFqn(member)), namespace);
        if (ref == null) {
          throw new AvroUnsupportedException(
              referencedFqn(member), "oneof message member not in the reachable graph");
        }
        named.add(ref);
      }
    }
    return valueRecord(dedicated.name(), named);
  }

  private static ObjectNode valueRecord(String name, Set<String> named) {
    ObjectNode rec = MAPPER.createObjectNode();
    rec.put("type", "record");
    rec.put("name", name);
    ArrayNode fields = MAPPER.createArrayNode();
    fields.add(fieldNodeRaw("tag", text("int")));
    ObjectNode value = MAPPER.createObjectNode();
    value.put("name", "value");
    ArrayNode union = MAPPER.createArrayNode();
    union.add(text("null"));
    union.add(text("string"));
    union.add(text("int"));
    union.add(text("long"));
    union.add(text("double"));
    union.add(text("float"));
    union.add(text("boolean"));
    union.add(text("bytes"));
    named.forEach(n -> union.add(text(n)));
    value.set("type", union);
    fields.add(value);
    rec.set("fields", fields);
    return rec;
  }

  /**
   * The field type of a dynamic-WKT envelope field (a singular field, or one element of a
   * repeated): the shared envelope record under a {@code null}-first union — every WKT field is a
   * presence value, so an absent one is the union's null branch.
   */
  static JsonNode envelopeTypeNode(AvroRegistry registry, Field f) {
    ArrayNode union = MAPPER.createArrayNode();
    union.add(text("null"));
    union.add(text(registry.dynamicWktEntryName(f)));
    return union;
  }

  /**
   * The shared dynamic-well-known-type envelope record: the node's {@code contentType} (the
   * well-known type's FQN) and its JSON text as {@code payload}, fixed to the json format.
   */
  static ObjectNode dynamicWktRecord(AvroRegistry registry, String namespace) {
    ObjectNode rec = MAPPER.createObjectNode();
    rec.put("type", "record");
    rec.put("name", registry.dynamicWktEntryName(namespace));
    ArrayNode fields = MAPPER.createArrayNode();
    ObjectNode format = fieldNodeRaw("format", text("string"));
    format.put("default", "json");
    fields.add(format);
    ObjectNode contentType = fieldNodeRaw("contentType", text("string"));
    contentType.put("default", "");
    fields.add(contentType);
    ObjectNode payload = fieldNodeRaw("payload", text("string"));
    payload.put("default", "");
    fields.add(payload);
    rec.set("fields", fields);
    return rec;
  }

  // ---- records ----

  /**
   * One reachable record node. The record always carries an explicit {@code namespace}: the bridge
   * parses the document node-by-node, so every record must be self-resolving (a namespace-less
   * record would resolve its name references against the wrong namespace); redundancy with the
   * document-level namespace is harmless.
   */
  static ObjectNode recordNode(Message m, AvroRegistry registry) {
    String name = registry.nameOf(m);
    if (name == null) {
      throw new AvroUnsupportedException(
          m.name(), "message is not part of the bridged graph; the Avro bridge fails loud");
    }
    ObjectNode rec = MAPPER.createObjectNode();
    rec.put("type", "record");
    rec.put("name", name);
    rec.put("namespace", registry.namespaceOfMessage(m));
    rec.set("fields", recordFields(m, registry));
    return rec;
  }

  /**
   * A record's fields, in order: normal fields, then oneofs, then the trailing {@code
   * unknownFields}.
   */
  static ArrayNode recordFields(Message m, AvroRegistry registry) {
    ArrayNode out = MAPPER.createArrayNode();
    for (Field f : m.fields()) {
      out.add(fieldNode(f, registry));
    }
    for (Oneof oneof : m.oneofs()) {
      out.add(oneofNode(m, oneof, registry));
    }
    out.add(unknownFieldsField(registry, registry.requireNamespaceOf(m)));
    return out;
  }

  static ObjectNode fieldNode(Field f, AvroRegistry registry) {
    ObjectNode field = MAPPER.createObjectNode();
    field.put("name", f.name());
    JsonNode type = typeNode(f, registry);
    field.set("type", type);
    JsonNode value = defaultValue(f, type, registry);
    if (value != null) {
      field.set("default", value);
    }
    return field;
  }

  /**
   * A field's Avro default: the value the field has in proto when a message leaves it out. With it
   * a reader accepts data from before the field existed. A {@code not_null} field that can be
   * absent has none: adding one breaks older data in proto too, and Avro's compatibility check then
   * says so.
   */
  private static @Nullable JsonNode defaultValue(Field f, JsonNode type, AvroRegistry registry) {
    if (type.isArray()) {
      return CodecTraits.isRequired(f) ? null : MAPPER.nullNode();
    }
    if (type.isObject()) {
      return switch (type.path("type").asString("")) {
        case "array" -> MAPPER.createArrayNode();
        case "map" -> MAPPER.createObjectNode();
        default -> null;
      };
    }
    if (f.shape() instanceof FieldShape.Enum(String protoFqn)) {
      String zero = registry.enumZeroName(normalizeRef(protoFqn));
      return zero == null ? null : text(zero);
    }
    JsonNodeFactory nodes = JsonNodeFactory.instance;
    return switch (type.asString("")) {
      case "string", "bytes" -> text("");
      case "int", "long" -> nodes.numberNode(0);
      case "float", "double" -> nodes.numberNode(0.0);
      case "boolean" -> nodes.booleanNode(false);
      default -> null;
    };
  }

  /**
   * A oneof field: a {@code null}-first union of its members. Members that ride the shared
   * oneof-value wrapper are the one wrapper branch; every other member is its own record's branch.
   * A union that would hold two indistinguishable branches fails loud.
   *
   * @param owner the message that declares the oneof
   * @throws AvroUnsupportedException when two members would be the same branch
   */
  static ObjectNode oneofNode(Message owner, Oneof oneof, AvroRegistry registry) {
    ObjectNode field = MAPPER.createObjectNode();
    field.put("name", oneof.name());
    ArrayNode union = MAPPER.createArrayNode();
    Set<String> branches = new LinkedHashSet<>();
    union.add(text("null"));
    branches.add("null");
    // Scalar, enum and well-known-type members ride the shared oneof-value wrapper {tag, value}: a
    // union of raw branches would collide silently (a string scalar and an enum-to-string) and
    // could not carry the case identity. User message members ride their own specific records,
    // unless two of them hold the same message.
    boolean wrapperAdded = false;
    for (Field member : oneof.members()) {
      if (ridesValueWrapper(member, oneof, registry)) {
        if (!wrapperAdded) {
          union.add(text(registry.oneofValueName(oneof)));
          wrapperAdded = true;
        }
        continue;
      }
      String protoFqn = referencedFqn(member);
      String refName = registry.referenceTo(protoFqn, member);
      if (refName == null) {
        throw new AvroUnsupportedException(
            protoFqn, "oneof message member not in the reachable graph");
      }
      if (!branches.add(refName)) {
        throw new AvroUnsupportedException(
            oneof.name(),
            "oneof "
                + oneof.name()
                + " of message "
                + owner.name()
                + " has two members that are the same Avro union branch ("
                + refName
                + "), so a decoded value could not say which member it is");
      }
      union.add(text(refName));
    }
    field.set("type", union);
    field.putNull("default");
    return field;
  }

  /**
   * The trailing unknown-field carrier field of every bridged record. It has the same shape as the
   * proto unknown-field carrier, so unrecognized fields survive the {@code .avsc} round trip.
   */
  static ObjectNode unknownFieldsField(AvroRegistry registry, String namespace) {
    ObjectNode field = MAPPER.createObjectNode();
    field.put("name", "unknownFields");
    ObjectNode array = MAPPER.createObjectNode();
    array.put("type", "array");
    array.set("items", text(registry.entryRecordName(namespace)));
    // Default to an empty array so Avro's generated builder does not throw
    // AvroMissingFieldException
    // when the field is left unset (a record with no unknown fields is the common case).
    field.putArray("default");
    field.set("type", array);
    return field;
  }

  /**
   * The shared unknown-field entry record, with the same shape as the recordbuf carrier's ({@code
   * number, wireType, value}) tuple. {@code wireType} is the runtime {@code WireType} enum's
   * <em>name</em> (a string, kept open for a new wire type), and {@code value} is a {@code
   * null}/long/bytes union, the single carrier for every field kind (ints as long,
   * floats/bool/strings/bytes, and the message/enum/group encodings).
   */
  static ObjectNode unknownFieldsEntryRecord(AvroRegistry registry, String namespace) {
    ObjectNode rec = MAPPER.createObjectNode();
    rec.put("type", "record");
    rec.put("name", registry.entryRecordName(namespace));
    if (!namespace.isEmpty()) {
      // The bridge parses the document node-by-node; a namespace-less entry record would register
      // in the wrong namespace and the records' short-name references would dangle.
      rec.put("namespace", namespace);
    }
    ArrayNode fields = MAPPER.createArrayNode();
    fields.add(fieldNodeRaw("number", text("int")));
    fields.add(fieldNodeRaw("wireType", text("string")));
    ObjectNode value = MAPPER.createObjectNode();
    value.put("name", "value");
    ArrayNode union = MAPPER.createArrayNode();
    union.add(text("null"));
    union.add(text("long"));
    union.add(text("bytes"));
    value.set("type", union);
    fields.add(value);
    rec.set("fields", fields);
    return rec;
  }

  static ObjectNode fieldNodeRaw(String name, JsonNode type) {
    ObjectNode field = MAPPER.createObjectNode();
    field.put("name", name);
    field.set("type", type);
    return field;
  }

  // ---- field type mapping ----

  /**
   * The Avro type node for a single field (the whole file compiles into one Avro package, so a
   * non-repeated message field references its reachable record by Avro name). An Avro-mapped WKT is
   * inlined as its fixed fragment.
   *
   * @throws AvroUnsupportedException when the field type has no static Avro mapping
   */
  public static JsonNode typeNode(Field f, AvroRegistry registry) {
    if (f.isRepeated()) {
      return arrayType(elementNode(f, registry));
    }
    // A node-typed dynamic WKT on a jackson-enabled file maps to the shared envelope record under a
    // null-first union (every WKT field is a presence value).
    if (registry != null && registry.isEnvelopeField(f)) {
      return envelopeTypeNode(registry, f);
    }
    WellKnownType wktType = typeUrlIfWkt(f);
    JsonNode wkt = wktType == null ? null : WKT_SCHEMA.get(wktType);
    if (wkt != null) {
      return wkt;
    }
    AvroLogicalTypes.Mapping logical = registry == null ? null : registry.logicalOf(f);
    if (logical != null) {
      return nullFirst(tree(logical.schema()));
    }
    return switch (f.shape()) {
      case FieldShape.Scalar scalar -> presenceTracked(f, text(scalarAvro(scalar.proto())));
      case FieldShape.Enum _ -> presenceTracked(f, text("string"));
      case FieldShape.Message _, FieldShape.Wkt _ -> nullFirst(namedMessageNode(f, registry));
      case FieldShape.Map map -> mapTypeNode(f, map, registry);
    };
  }

  /**
   * A singular message reference: a {@code null}-first union of its record, so an absent message is
   * the null branch rather than an empty record.
   */
  static JsonNode nullFirst(JsonNode type) {
    ArrayNode union = MAPPER.createArrayNode();
    union.add(text("null"));
    union.add(type);
    return union;
  }

  /**
   * A scalar or enum field's type: a {@code null}-first union when the field tracks presence (the
   * proto3 {@code optional} keyword), so an absent value is the null branch rather than the type's
   * default.
   */
  private static JsonNode presenceTracked(Field f, JsonNode type) {
    return f.isNullable() ? nullFirst(type) : type;
  }

  /**
   * The field's {@code .avsc} fragment, as a compact JSON string — the mapping layer the converter
   * and the specific-record list consume.
   *
   * @throws AvroUnsupportedException when the field type has no static Avro mapping
   */
  public static String avroType(Field f, AvroRegistry registry) {
    return compact(typeNode(f, registry));
  }

  /** A repeated field: an {@code array} of its element type. */
  static ObjectNode arrayType(JsonNode items) {
    ObjectNode array = MAPPER.createObjectNode();
    array.put("type", "array");
    array.set("items", items);
    return array;
  }

  /**
   * The type of one element of a repeated field (singular: WKT fragment, scalar, string, or a
   * reachable record name).
   */
  static JsonNode elementNode(Field f, AvroRegistry registry) {
    if (registry != null && registry.isEnvelopeField(f)) {
      return envelopeTypeNode(registry, f);
    }
    WellKnownType wktType = typeUrlIfWkt(f);
    JsonNode wkt = wktType == null ? null : WKT_SCHEMA.get(wktType);
    if (wkt != null) {
      return wkt;
    }
    return switch (f.shape()) {
      case FieldShape.Scalar scalar -> text(scalarAvro(scalar.proto()));
      case FieldShape.Enum _ -> text("string");
      case FieldShape.Message _, FieldShape.Wkt _ -> namedMessageNode(f, registry);
      case FieldShape.Map _ ->
          throw new AvroUnsupportedException(
              f.name(), "a map field cannot be an element of a repeated field in Avro");
    };
  }

  /**
   * A non-repeated message field: a reference to its reachable record by Avro name.
   *
   * @throws AvroUnsupportedException when the reference cannot be resolved to a bridged record
   */
  static JsonNode namedMessageNode(Field f, AvroRegistry registry) {
    if (registry == null) {
      throw new AvroUnsupportedException(
          f.name(),
          "a message-typed field requires the bridged registry to resolve its record reference");
    }
    String ref = normalizeRef(referencedFqn(f));
    if (f.shape() instanceof FieldShape.Wkt(WellKnownType wktType)) {
      JsonNode wkt = WKT_SCHEMA.get(wktType);
      if (wkt != null) {
        return wkt;
      }
    }
    String name = registry.referenceTo(ref, f);
    if (name == null) {
      throw new AvroUnsupportedException(
          ref,
          "message reference is not part of the bridged graph; the Avro bridge fails loud rather"
              + " than dangle");
    }
    return text(name);
  }

  /**
   * A map field: a JSON object for a string key; for a non-string scalar key, an array of a named
   * key/value <em>pair record</em> (the Avro idiom for non-string-keyed maps). The value is a
   * message when the map's value is one (its reachable record), a WKT fragment, a string for an
   * enum, or a scalar.
   *
   * @throws AvroUnsupportedException when the map's value type cannot be mapped
   */
  static JsonNode mapTypeNode(Field f, FieldShape.Map shape, AvroRegistry registry) {
    if (shape.key().proto() == ProtoScalar.STRING) {
      ObjectNode map = MAPPER.createObjectNode();
      map.put("type", "map");
      map.set("values", mapValueNode(shape.value(), f, registry));
      return map;
    }
    ObjectNode array = MAPPER.createObjectNode();
    array.put("type", "array");
    array.set("items", text(mapEntryRecordName(f)));
    return array;
  }

  /**
   * The pair-entry record name for a non-string-keyed map: the owning field's name, capitalized,
   * plus {@code Entry} and the {@code Avro} suffix (see {@link AvroRegistry#mapEntryRecordName}).
   */
  static String mapEntryRecordName(Field f) {
    return AvroRegistry.mapEntryRecordName(f);
  }

  /**
   * One key/value pair record node for a non-string-keyed map.
   *
   * @throws AvroUnsupportedException when the key or value type cannot be mapped
   */
  static ObjectNode pairNode(
      Field f, FieldShape.Map shape, String entryName, AvroRegistry registry) {
    ObjectNode rec = MAPPER.createObjectNode();
    rec.put("type", "record");
    rec.put("name", entryName);
    ArrayNode fields = MAPPER.createArrayNode();
    fields.add(fieldNodeRaw("key", text(scalarAvro(shape.key().proto()))));
    fields.add(fieldNodeRaw("value", mapValueNode(shape.value(), f, registry)));
    rec.set("fields", fields);
    return rec;
  }

  /**
   * The value side of a map. WKTs are inlined, scalars mapped, enums to string, and messages
   * resolved to their reachable record name.
   *
   * @throws AvroUnsupportedException when the value cannot be mapped
   */
  static JsonNode mapValueNode(FieldShape.ElementShape value, Field owner, AvroRegistry registry) {
    String ref;
    switch (value) {
      case FieldShape.Scalar scalar -> {
        return text(scalarAvro(scalar.proto()));
      }
      case FieldShape.Wkt(WellKnownType wktType) -> {
        JsonNode wkt = WKT_SCHEMA.get(wktType);
        if (wkt != null) {
          return wkt;
        }
        ref = wktType.fqn();
      }
      case FieldShape.Enum(String protoFqn) -> {
        ref = normalizeRef(protoFqn);
        if (registry != null && registry.isEnum(ref)) {
          return text("string");
        }
      }
      case FieldShape.Message(String protoFqn) -> ref = normalizeRef(protoFqn);
    }
    if (registry != null) {
      String name = registry.referenceTo(ref, owner);
      if (name != null) {
        return text(name);
      }
    }
    throw new AvroUnsupportedException(
        ref,
        "a map value type with no Avro mapping; the Avro bridge fails loud rather than drop the"
            + " map");
  }

  /**
   * The proto FQN a message or well-known-type field references.
   *
   * @throws IllegalStateException for a scalar, enum or map field, which references no message
   */
  static String referencedFqn(Field f) {
    return switch (f.shape()) {
      case FieldShape.Message(String protoFqn) -> protoFqn;
      case FieldShape.Wkt(WellKnownType wkt) -> wkt.fqn();
      case FieldShape.Scalar _, FieldShape.Enum _, FieldShape.Map _ ->
          throw new IllegalStateException("field " + f.name() + " references no message");
    };
  }

  /**
   * Map a scalar proto type to its Avro scalar. {@code uint64} maps to {@code long} — bit-exact
   * (two's complement): values &ge; 2^63 round-trip as their negative reading, then back to the
   * original on decode (the documented, accepted behavior; Avro has no unsigned 64-bit type).
   */
  public static String scalarAvro(ProtoScalar protoScalar) {
    return switch (protoScalar) {
      case INT32, UINT32, SINT32, FIXED32, SFIXED32 -> "int";
      case INT64, UINT64, SINT64, FIXED64, SFIXED64 -> "long";
      case FLOAT -> "float";
      case DOUBLE -> "double";
      case BOOL -> "boolean";
      case STRING -> "string";
      case BYTES -> "bytes";
    };
  }

  /**
   * If the field references an avro-mapped WKT, that WKT (the key into {@link #WKT_SCHEMA});
   * otherwise null. A dynamic WKT (e.g. {@code Struct}) is <em>not</em> mapped and fails loud at
   * registry/field level.
   */
  public static @Nullable WellKnownType typeUrlIfWkt(Field f) {
    return f.shape() instanceof FieldShape.Wkt(WellKnownType wkt) && isAvroMapped(wkt) ? wkt : null;
  }

  /**
   * Strip a leading {@code .} and surrounding whitespace from a type reference (a proto {@code
   * .a.b} vs {@code a.b}).
   */
  static String normalizeRef(@Nullable String ref) {
    if (ref == null) {
      return "";
    }
    String s = ref.trim();
    return s.startsWith(".") ? s.substring(1) : s;
  }

  // ---- type-definition ordering ----

  /**
   * Order the document's type definitions so that every referenced record precedes its referrer,
   * where the reference graph allows it. First-seen (breadth-first) order breaks ties, keeping the
   * output stable. A reference cycle (a recursive proto message, or a mutual pair) cannot be
   * ordered: its leftovers are emitted in first-seen order. Every such order parses, because the
   * bridge resolves names once the whole document is read ({@link
   * bijnagte.recordbuf.plugin.avro.AvroBridge#parseDocument}).
   */
  static List<ObjectNode> dependencyOrder(List<ObjectNode> defs) {
    Set<String> allNames = new LinkedHashSet<>();
    for (ObjectNode d : defs) {
      allNames.add(definedName(d));
    }
    Map<String, Set<String>> refs = new LinkedHashMap<>();
    for (ObjectNode d : defs) {
      Set<String> r = new LinkedHashSet<>();
      if (d.has("fields")) {
        String namespace = d.path("namespace").asString("");
        for (JsonNode f : d.get("fields")) {
          collectRefs(f.get("type"), namespace, allNames, r);
        }
      }
      refs.put(definedName(d), r);
    }
    List<ObjectNode> out = new ArrayList<>();
    Set<String> emitted = new LinkedHashSet<>();
    boolean progress = true;
    while (out.size() < defs.size() && progress) {
      progress = false;
      for (ObjectNode d : defs) {
        String name = definedName(d);
        if (emitted.contains(name)) {
          continue;
        }
        boolean ready =
            refs.getOrDefault(name, Set.of()).stream()
                .allMatch(n -> !allNames.contains(n) || emitted.contains(n));
        if (ready) {
          out.add(d);
          emitted.add(name);
          progress = true;
        }
      }
    }
    for (ObjectNode d : defs) {
      if (!emitted.contains(definedName(d))) {
        out.add(d); // a cycle: leave as-is
      }
    }
    return out;
  }

  /** The full name of a named type definition. */
  private static String definedName(ObjectNode definition) {
    return fullName(definition.path("namespace").asString(""), definition.get("name").asString());
  }

  /**
   * Collect the named-record references a type expression points at (through unions and arrays), as
   * full names. A short name resolves against the enclosing record's {@code namespace}, as Avro's
   * own parser does; a reference that is already qualified is left out, so only the same-namespace
   * references order the document.
   */
  private static void collectRefs(
      @Nullable JsonNode type, String namespace, Set<String> allNames, Set<String> out) {
    if (type == null) {
      return;
    }
    if (type.isArray()) {
      for (JsonNode t : type) {
        collectRefs(t, namespace, allNames, out);
      }
      return;
    }
    if (type.isObject()) {
      if ("record".equals(type.path("type").asString(null))) {
        for (JsonNode f : type.get("fields")) {
          collectRefs(f.get("type"), namespace, allNames, out);
        }
      }
      // An array is {"type":"array","items":T} — the element type may be a named record
      // (the unknown-fields trailer); a map's value may be too. Without this the dependency
      // order would emit a record before the record its items reference.
      JsonNode items = type.get("items");
      if (items != null) {
        collectRefs(items, namespace, allNames, out);
      }
      JsonNode values = type.get("values");
      if (values != null) {
        collectRefs(values, namespace, allNames, out);
      }
      return;
    }
    if (type.stringValueOpt().isPresent()) {
      String ref = type.asString();
      String full = fullName(namespace, ref);
      if (!ref.contains(".") && allNames.contains(full)) {
        out.add(full);
      }
    }
  }

  // ---- serialization + WKT fragments ----

  /** Render a node tree as the {@code .avsc} document: pretty JSON. */
  public static String pretty(JsonNode node) {
    try {
      return PRETTY.writeValueAsString(node);
    } catch (JacksonException impossible) {
      throw new IllegalStateException("pretty-printing a schema tree must not throw", impossible);
    }
  }

  /** Render a node tree as a single-line fragment (field-type fragments the converter uses). */
  static String compact(JsonNode node) {
    try {
      return MAPPER.writeValueAsString(node);
    } catch (JacksonException impossible) {
      throw new IllegalStateException("serializing a schema tree must not throw", impossible);
    }
  }

  private static JsonNode text(String value) {
    return MAPPER.getNodeFactory().stringNode(value);
  }

  private static JsonNode tree(String json) {
    try {
      return MAPPER.readTree(json);
    } catch (JacksonException impossible) {
      throw new IllegalStateException("the WKT fragment literals must always parse", impossible);
    }
  }

  /**
   * The namespace of the WKT named types ({@code Duration}/{@code Empty}/the {@code NullValue}
   * enum) — the runtime WKT package's Avro twin; the named types are emitted as document types (see
   * {@link #wktNamedTypes}) so their specific classes resolve at the consumer.
   */
  public static final String WKT_NAMED_NAMESPACE = "bijnagte.recordbuf.avro.wkt";

  /**
   * The single WKT → Avro fragment table, synced with the canonical {@code WktAvroBridge} fragment
   * table in the avro runtime: every WKT field fragment is {@code null}-first (the record component
   * for a WKT field is a {@code @Nullable} presence value), and the named types ({@code
   * Duration}/{@code Empty}/{@code NullValue}) carry {@link #WKT_NAMED_NAMESPACE}. The wrapper
   * fragments are the WKT's raw value, matching the record component the runtime WKT resolution
   * unwraps to.
   */
  private static Map<WellKnownType, JsonNode> wktSchema() {
    var m = new EnumMap<WellKnownType, JsonNode>(WellKnownType.class);
    m.put(
        WellKnownType.TIMESTAMP,
        tree("[\"null\",{\"type\":\"long\",\"logicalType\":\"timestamp-micros\"}]"));
    m.put(
        WellKnownType.DURATION,
        tree(
            "[\"null\",{\"type\":\"record\",\"name\":\"Duration\","
                + "\"namespace\":\""
                + WKT_NAMED_NAMESPACE
                + "\","
                + "\"fields\":[{\"name\":\"seconds\",\"type\":\"long\"},{\"name\":\"nanos\",\"type\":\"int\"}]}]"));
    m.put(WellKnownType.FIELD_MASK, tree("[\"null\",\"string\"]"));
    m.put(
        WellKnownType.NULL_VALUE,
        tree(
            "[\"null\",{\"type\":\"enum\",\"name\":\"NullValue\",\"namespace\":\""
                + WKT_NAMED_NAMESPACE
                + "\",\"symbols\":[\"NULL_VALUE\",\"TRUE\",\"FALSE\"]}]"));
    m.put(
        WellKnownType.EMPTY,
        tree(
            "[\"null\",{\"type\":\"record\",\"name\":\"Empty\",\"namespace\":\""
                + WKT_NAMED_NAMESPACE
                + "\",\"fields\":[]}]"));
    m.put(WellKnownType.INT32_VALUE, tree("[\"null\",\"int\"]"));
    m.put(WellKnownType.INT64_VALUE, tree("[\"null\",\"long\"]"));
    m.put(WellKnownType.UINT32_VALUE, tree("[\"null\",\"int\"]"));
    m.put(WellKnownType.UINT64_VALUE, tree("[\"null\",\"long\"]"));
    m.put(WellKnownType.FLOAT_VALUE, tree("[\"null\",\"float\"]"));
    m.put(WellKnownType.DOUBLE_VALUE, tree("[\"null\",\"double\"]"));
    m.put(WellKnownType.BOOL_VALUE, tree("[\"null\",\"boolean\"]"));
    m.put(WellKnownType.STRING_VALUE, tree("[\"null\",\"string\"]"));
    m.put(WellKnownType.BYTES_VALUE, tree("[\"null\",\"bytes\"]"));
    return Collections.unmodifiableMap(m);
  }

  /**
   * The WKT named types referenced by the reachable graph ({@code Duration}/{@code Empty}/the
   * {@code NullValue} enum, de-duplicated), emitted as document types so their specific classes
   * resolve for the consumer.
   */
  private static List<ObjectNode> wktNamedTypes(AvroRegistry registry) {
    Set<String> seen = new LinkedHashSet<>();
    List<ObjectNode> out = new ArrayList<>();
    for (String fqn : registry.protoFqns()) {
      Message m = registry.messageOf(fqn);
      if (m == null) {
        continue;
      }
      for (Field f : m.fields()) {
        if (registry.isEnvelopeField(f)) {
          continue; // an envelope field references no WKT named type
        }
        collectWktNamedField(f, out, seen);
      }
      for (Oneof oneof : m.oneofs()) {
        for (Field member : oneof.members()) {
          collectWktNamedField(member, out, seen);
        }
      }
    }
    // A copy of the shared oneof-value wrapper may list a record that only another document of
    // the request reaches; this document defines it too, for the union to resolve.
    for (String namespace : registry.namespaces()) {
      if (!registry.hasOneofValueIn(namespace)) {
        continue;
      }
      for (OneofValueUnions.Branch branch : registry.oneofValueBranchesIn(namespace)) {
        switch (branch) {
          case DURATION -> collectWktNamed(WellKnownType.DURATION, out, seen);
          case EMPTY -> collectWktNamed(WellKnownType.EMPTY, out, seen);
          case ENVELOPE -> {}
        }
      }
    }
    return out;
  }

  /**
   * Add the named WKT types ({@code Duration}/{@code Empty}/{@code NullValue}) a field references.
   */
  private static void collectWktNamedField(Field f, List<ObjectNode> out, Set<String> seen) {
    WellKnownType wkt = typeUrlIfWkt(f);
    if (wkt != null) {
      collectWktNamed(wkt, out, seen);
    }
  }

  /** Add the named types ({@code Duration}/{@code Empty}/{@code NullValue}) {@code wkt} maps to. */
  private static void collectWktNamed(WellKnownType wkt, List<ObjectNode> out, Set<String> seen) {
    JsonNode node = WKT_SCHEMA.get(wkt);
    if (node == null) {
      return;
    }
    // A fragment is either a top-level union array or an object wrapping one in its "type".
    JsonNode typeNode = node.isObject() ? node.path("type") : node;
    if (!typeNode.isArray()) {
      return;
    }
    for (JsonNode branch : typeNode) {
      if (branch.isObject()
          && ("record".equals(branch.path("type").asString())
              || "enum".equals(branch.path("type").asString()))
          && branch.has("name")) {
        if (seen.add(
            branch.path("name").asString() + "@" + branch.path("namespace").asString(""))) {
          out.add((ObjectNode) branch);
        }
      }
    }
  }
}
