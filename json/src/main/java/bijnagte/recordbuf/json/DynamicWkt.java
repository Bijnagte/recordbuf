package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.SizeCache;
import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.ListValue;
import com.google.protobuf.NullValue;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import com.google.protobuf.Value.KindCase;
import java.io.IOException;
import java.util.Base64;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Converts between the structural well-known types and their Jackson node shapes (the U3 module of
 * the 2026-11-20 Jackson plan). Generated dynamic-WKT fields are node-typed — {@code Struct} →
 * {@code ObjectNode}, {@code Value} / {@code Any} → {@code JsonNode}, {@code ListValue} → {@code
 * ArrayNode}, {@code NullValue} → {@code NullNode} — and the generated codec round-trips through
 * these helpers: wire bytes become the native message, which becomes a node on the way out of the
 * record, and the node becomes the native message again on the way in.
 *
 * <p>{@link Any} maps to its {@code type_url} / {@code value} JSON shape (the JSON mapping
 * prescribed by the well-known-types documentation): the resulting object node carries {@code
 * typeUrl} and a {@code value} node reconstructed from the embedded payload for the structural
 * types, else the payload's base64 — so {@link #anyFrom(String, JsonNode)} rebuilds it losslessly.
 *
 * <p>{@link #contentType}, {@link #payload} and {@link #node} serve the Jackson×Avro envelope
 * ({@code RecordbufDynamicWkt}) the generated Avro converters map dynamic-WKT fields through.
 */
public final class DynamicWkt {

  /** A lenient mapper for structural conversion — never binds to records. */
  public static final ObjectMapper MAPPER = new ObjectMapper();

  private static final JsonNodeFactory F = JsonNodeFactory.instance;

  private DynamicWkt() {}

  /** The node shape of a {@link Struct} (its fields, in the record's field order). */
  public static ObjectNode struct(Struct struct) {
    ObjectNode node = F.objectNode();
    struct.getFieldsMap().forEach((name, value) -> node.set(name, value(value)));
    return node;
  }

  /** The node shape of a {@link Value}. */
  public static JsonNode value(Value value) {
    KindCase kind = value.getKindCase();
    return switch (kind) {
      case NULL_VALUE -> F.nullNode();
      case NUMBER_VALUE -> F.numberNode(value.getNumberValue());
      case STRING_VALUE -> new StringNode(value.getStringValue());
      case BOOL_VALUE -> value.getBoolValue() ? F.booleanNode(true) : F.booleanNode(false);
      case STRUCT_VALUE -> struct(value.getStructValue());
      case LIST_VALUE -> list(value.getListValue());
      case KIND_NOT_SET -> F.nullNode();
    };
  }

  /** The node shape of a {@link ListValue}. */
  public static ArrayNode list(ListValue list) {
    ArrayNode node = F.arrayNode();
    list.getValuesList().forEach(v -> node.add(value(v)));
    return node;
  }

  /** The node shape of a {@link NullValue} (always the JSON null node). */
  public static NullNode nullValue(NullValue nullValue) {
    return F.nullNode();
  }

  /**
   * The node shape of an {@link Any}: an object with {@code typeUrl} and {@code value} (recordbuf's
   * mapping, not proto3 JSON's {@code @type}-inlined form), where {@code value} is the decoded JSON
   * of a {@code Struct} / {@code Value} / {@code ListValue} payload and the payload's base64 for
   * everything else. {@link #anyFrom(String, JsonNode)} is its inverse, with these edge cases: a
   * structural payload that cannot be parsed is also written as base64 (and read back as such for
   * {@code Struct} / {@code ListValue}), and an empty {@code Value} payload (no kind set) omits the
   * {@code value} member, distinct from an explicit null ({@code 08 00}) which is {@code null}.
   */
  public static ObjectNode any(Any any) {
    ObjectNode node = F.objectNode();
    node.put("typeUrl", any.getTypeUrl());
    try {
      switch (any.getTypeUrl()) {
        case "type.googleapis.com/google.protobuf.Struct" ->
            node.set("value", struct(Struct.parseFrom(any.getValue())));
        case "type.googleapis.com/google.protobuf.Value" -> {
          Value v = Value.parseFrom(any.getValue());
          if (v.getKindCase() != KindCase.KIND_NOT_SET) {
            node.set("value", value(v));
          }
        }
        case "type.googleapis.com/google.protobuf.ListValue" ->
            node.set("value", list(ListValue.parseFrom(any.getValue())));
        default -> node.put("value", base64(any.getValue()));
      }
    } catch (InvalidProtocolBufferException e) {
      node.put("value", base64(any.getValue()));
    }
    return node;
  }

  private static String base64(ByteString bytes) {
    return Base64.getEncoder().encodeToString(bytes.toByteArray());
  }

  /** Rebuilds a {@link Struct} from a JSON object node. */
  public static Struct structFrom(ObjectNode node) {
    Struct.Builder b = Struct.newBuilder();
    node.properties().forEach(entry -> b.putFields(entry.getKey(), valueFrom(entry.getValue())));
    return b.build();
  }

  /** Rebuilds a {@link Value} from any JSON node. */
  public static Value valueFrom(JsonNode node) {
    Value.Builder b = Value.newBuilder();
    if (node == null || node.isNull()) {
      b.setNullValue(NullValue.NULL_VALUE);
    } else if (node.isBoolean()) {
      b.setBoolValue(node.booleanValue());
    } else if (node.isNumber()) {
      // doubleValue(), not decimalValue().doubleValue(): a Value may legally hold NaN or
      // +-Infinity,
      // which have no BigDecimal form (Jackson throws), and every finite value converts
      // identically.
      b.setNumberValue(node.doubleValue());
    } else if (node.stringValueOpt().isPresent()) {
      b.setStringValue(node.asString());
    } else if (node.isObject()) {
      b.setStructValue(structFrom((ObjectNode) node));
    } else if (node.isArray()) {
      b.setListValue(listFrom((ArrayNode) node));
    } else {
      b.setNullValue(NullValue.NULL_VALUE);
    }
    return b.build();
  }

  /** Rebuilds a {@link ListValue} from a JSON array node. */
  public static ListValue listFrom(ArrayNode node) {
    ListValue.Builder b = ListValue.newBuilder();
    node.forEach(v -> b.addValues(valueFrom(v)));
    return b.build();
  }

  /**
   * Rebuilds an {@link Any} from its JSON mapping (the inverse of {@link #any(Any)}): structural
   * typeUrls re-encode their message from the decoded node; any other typeUrl takes the payload
   * back from base64. An absent {@code value} clears the payload; a {@code null} one does too,
   * except for a {@code Value}, where it is the explicit null kind.
   *
   * @throws IllegalArgumentException if the node's shape does not fit the typeUrl (a {@code Struct}
   *     needs an object, a {@code ListValue} an array; a string is also accepted for those two as
   *     the base64 of an unparseable payload) or an opaque payload is not a base64 string
   */
  public static Any anyFrom(String typeUrl, JsonNode valueNode) {
    Any.Builder b = Any.newBuilder().setTypeUrl(typeUrl);
    if (valueNode == null) {
      return b.build();
    }
    switch (typeUrl) {
      case "type.googleapis.com/google.protobuf.Struct" -> {
        if (valueNode.isObject()) {
          b.setValue(structFrom((ObjectNode) valueNode).toByteString());
        } else {
          b.setValue(rawPayload(typeUrl, valueNode));
        }
      }
      case "type.googleapis.com/google.protobuf.Value" ->
          b.setValue(valueFrom(valueNode).toByteString());
      case "type.googleapis.com/google.protobuf.ListValue" -> {
        if (valueNode.isArray()) {
          b.setValue(listFrom((ArrayNode) valueNode).toByteString());
        } else {
          b.setValue(rawPayload(typeUrl, valueNode));
        }
      }
      default -> b.setValue(rawPayload(typeUrl, valueNode));
    }
    return b.build();
  }

  /** An opaque payload: a base64 string (or null for none); anything else is malformed. */
  private static ByteString rawPayload(String typeUrl, JsonNode valueNode) {
    return ByteString.copyFrom(rawBytes(typeUrl, valueNode));
  }

  static byte[] rawBytes(String typeUrl, JsonNode valueNode) {
    if (valueNode.isNull()) {
      return new byte[0];
    }
    if (!valueNode.isString()) {
      throw new IllegalArgumentException(
          "an Any node for "
              + typeUrl
              + " must carry its payload as a base64 string (or the matching structure), got: "
              + valueNode);
    }
    try {
      return DynamicWktWire.decodeBase64(valueNode.asString());
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException(
          "an Any node for " + typeUrl + " has a payload that is not valid base64", e);
    }
  }

  /**
   * Wire-encode a Jackson node as the byte content of the named well-known type (the {@code
   * writeByteArray} payload of a message-field wire arm): {@code Struct}/{@code Value} and {@code
   * ListValue} nodes become their WKT message's serialized bytes, and an {@code Any} node (the
   * {@code {typeUrl, value}} object {@link #any(Any)} produces) becomes its {@code Any} message via
   * {@link #anyFrom(String, JsonNode)} — the exact inverse of {@link #any(Any)}, so the round-trip
   * is lossless.
   *
   * @param wktFqn the WKT's canonical FQN ({@code google.protobuf.Struct} / {@code Value} / {@code
   *     ListValue} / {@code Any})
   * @param node the field's node value (non-null; absent fields are skipped by the caller)
   * @return the WKT's serialized bytes
   * @throws IOException if serialization fails
   * @throws IllegalArgumentException for any other FQN (the generator only emits these four), or an
   *     {@code Any} node without a textual {@code typeUrl}
   */
  public static byte[] encode(String wktFqn, JsonNode node) throws IOException {
    return switch (shortName(wktFqn)) {
      case "Struct" -> structFrom(needObjectNode(node, wktFqn)).toByteArray();
      case "Value" -> valueFrom(node).toByteArray();
      case "ListValue" -> listFrom(needArrayNode(node, wktFqn)).toByteArray();
      case "Any" -> {
        ObjectNode object = needObjectNode(node, wktFqn);
        yield anyFrom(typeUrl(object), object.get("value")).toByteArray();
      }
      default ->
          throw new IllegalArgumentException(
              "DynamicWkt.encode: unsupported well-known type " + wktFqn);
    };
  }

  /**
   * The size of a node's {@link #encode} bytes, computed without building them, recording what
   * {@link #writeNested} needs. Call once per value, in the order the values are written.
   *
   * @param wktFqn the WKT's canonical FQN, as for {@link #encode}
   * @param node the field's node value (non-null)
   * @param sizes the encode's size cache
   * @return the size of the serialized message, without tag and length
   * @throws IllegalArgumentException as {@link #encode} does
   */
  public static int nestedSize(String wktFqn, JsonNode node, SizeCache sizes) {
    int slot = sizes.reserve();
    int size =
        switch (shortName(wktFqn)) {
          case "Struct" -> DynamicWktWire.structSize(needObjectNode(node, wktFqn), sizes);
          case "Value" -> DynamicWktWire.valueSize(node, sizes);
          case "ListValue" -> DynamicWktWire.listSize(needArrayNode(node, wktFqn), sizes);
          case "Any" -> {
            ObjectNode object = needObjectNode(node, wktFqn);
            yield DynamicWktWire.anySize(typeUrl(object), object, sizes);
          }
          default ->
              throw new IllegalArgumentException(
                  "DynamicWkt.nestedSize: unsupported well-known type " + wktFqn);
        };
    sizes.set(slot, size);
    return size;
  }

  /**
   * Writes a node as field {@code fieldNum}: tag, length and the bytes {@link #encode} produces,
   * with the lengths {@link #nestedSize} recorded.
   *
   * @param out the output
   * @param fieldNum the field's number
   * @param wktFqn the WKT's canonical FQN, as for {@link #encode}
   * @param node the field's node value (non-null)
   * @param sizes the encode's size cache
   * @throws IOException if the output fails
   */
  public static void writeNested(
      CodedOutputStream out, int fieldNum, String wktFqn, JsonNode node, SizeCache sizes)
      throws IOException {
    out.writeTag(fieldNum, 2);
    out.writeUInt32NoTag(sizes.next());
    switch (shortName(wktFqn)) {
      case "Struct" -> DynamicWktWire.writeStruct(out, needObjectNode(node, wktFqn), sizes);
      case "Value" -> DynamicWktWire.writeValue(out, node, sizes);
      case "ListValue" -> DynamicWktWire.writeList(out, needArrayNode(node, wktFqn), sizes);
      case "Any" -> {
        ObjectNode object = needObjectNode(node, wktFqn);
        DynamicWktWire.writeAny(out, typeUrl(object), object, sizes);
      }
      default ->
          throw new IllegalArgumentException(
              "DynamicWkt.writeNested: unsupported well-known type " + wktFqn);
    }
  }

  /**
   * Wire-decode the byte content of the named well-known type back into a Jackson node (the mirror
   * of {@link #encode}): a {@code Value} field reads back as a {@code Value} node, a {@code Struct}
   * field as its object node, a {@code ListValue} field as its array node, and an {@code Any} field
   * as its {@code {typeUrl, value}} object ({@link #any(Any)}).
   *
   * @param wktFqn the WKT's canonical FQN ({@code google.protobuf.Struct} / {@code Value} / {@code
   *     ListValue} / {@code Any})
   * @param content the wire bytes (a {@code readByteArray} result)
   * @return the decoded node
   * @throws com.google.protobuf.InvalidProtocolBufferException if the bytes are not a valid WKT
   */
  public static JsonNode decode(String wktFqn, byte[] content)
      throws InvalidProtocolBufferException {
    return switch (shortName(wktFqn)) {
      case "Struct" -> struct(Struct.parseFrom(content));
      case "Value" -> value(Value.parseFrom(content));
      case "ListValue" -> list(ListValue.parseFrom(content));
      case "Any" -> any(Any.parseFrom(content));
      default ->
          throw new IllegalArgumentException(
              "DynamicWkt.decode: unsupported well-known type " + wktFqn);
    };
  }

  /**
   * The Jackson×Avro envelope's {@code contentType} for a dynamic-WKT field value: the well-known
   * type's proto FQN, except for {@code Any}, whose content type is the value's own {@code typeUrl}
   * (the type actually packed inside it).
   *
   * @param wktFqn the field's WKT FQN ({@code google.protobuf.Struct} / {@code Value} / {@code
   *     ListValue} / {@code Any})
   * @param node the field's node value (non-null)
   * @return the envelope content type
   */
  public static String contentType(String wktFqn, JsonNode node) {
    return shortName(wktFqn).equals("Any") ? typeUrl(needObjectNode(node, wktFqn)) : wktFqn;
  }

  /**
   * The Jackson×Avro envelope's {@code payload} for a dynamic-WKT field value: the node's JSON
   * text. Content-lossless — {@link #node(JsonPayload)} parses it back to an equal node.
   *
   * @param node the field's node value (non-null)
   * @return the node as a JSON payload
   */
  public static JsonPayload payload(JsonNode node) {
    return JsonPayload.of(MAPPER.writeValueAsString(node));
  }

  /**
   * Parses an envelope {@code payload} back into its node (the inverse of {@link
   * #payload(JsonNode)}). A malformed payload means a corrupted Avro datum and fails loud with
   * Jackson's unchecked {@code JacksonException}.
   *
   * @param payload the envelope payload
   * @return the parsed node
   */
  public static JsonNode node(JsonPayload payload) {
    return MAPPER.readTree(payload.jsonText());
  }

  /** The required, textual {@code typeUrl} member of an {@code Any} node. */
  private static String typeUrl(ObjectNode node) {
    JsonNode typeUrl = node.get("typeUrl");
    if (typeUrl == null || !typeUrl.isString()) {
      throw new IllegalArgumentException(
          "an Any node must carry a textual 'typeUrl' member, got: " + node);
    }
    return typeUrl.asString();
  }

  private static ObjectNode needObjectNode(JsonNode node, String wktFqn) {
    if (node == null || !node.isObject()) {
      throw new IllegalArgumentException("expected an object node for " + wktFqn + ", got " + node);
    }
    return (ObjectNode) node;
  }

  private static ArrayNode needArrayNode(JsonNode node, String wktFqn) {
    if (node == null || !node.isArray()) {
      throw new IllegalArgumentException("expected an array node for " + wktFqn + ", got " + node);
    }
    return (ArrayNode) node;
  }

  private static String shortName(String fqn) {
    int dot = fqn.lastIndexOf('.');
    return dot < 0 ? fqn : fqn.substring(dot + 1);
  }
}
