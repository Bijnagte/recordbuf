package bijnagte.recordbuf.json;

import bijnagte.recordbuf.runtime.SizeCache;
import com.google.protobuf.CodedOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes a structural well-known type straight from its Jackson node, without building the
 * protobuf-java message first. The bytes are those {@link DynamicWkt#encode} produces. As in a
 * generated codec, a size pass records each nested length in a {@link SizeCache} and the write pass
 * reads them back in the same order.
 *
 * <p>Every field number here is below 16, so every tag is one byte.
 */
final class DynamicWktWire {

  private static final String STRUCT = "type.googleapis.com/google.protobuf.Struct";
  private static final String VALUE = "type.googleapis.com/google.protobuf.Value";
  private static final String LIST_VALUE = "type.googleapis.com/google.protobuf.ListValue";

  private DynamicWktWire() {}

  /** A length-delimited field: its tag, its length and that many bytes. */
  private static int delimited(int length) {
    return 1 + CodedOutputStream.computeUInt32SizeNoTag(length) + length;
  }

  static int structSize(ObjectNode node, SizeCache sizes) {
    int size = 0;
    for (Map.Entry<String, JsonNode> entry : node.properties()) {
      int entrySlot = sizes.reserve();
      int valueSlot = sizes.reserve();
      int valueSize = valueSize(entry.getValue(), sizes);
      sizes.set(valueSlot, valueSize);
      int entrySize = CodedOutputStream.computeStringSize(1, entry.getKey()) + delimited(valueSize);
      sizes.set(entrySlot, entrySize);
      size += delimited(entrySize);
    }
    return size;
  }

  static void writeStruct(CodedOutputStream out, ObjectNode node, SizeCache sizes)
      throws IOException {
    for (Map.Entry<String, JsonNode> entry : node.properties()) {
      out.writeTag(1, 2);
      out.writeUInt32NoTag(sizes.next());
      int valueSize = sizes.next();
      out.writeString(1, entry.getKey());
      out.writeTag(2, 2);
      out.writeUInt32NoTag(valueSize);
      writeValue(out, entry.getValue(), sizes);
    }
  }

  static int listSize(ArrayNode node, SizeCache sizes) {
    int size = 0;
    for (JsonNode value : node) {
      int slot = sizes.reserve();
      int valueSize = valueSize(value, sizes);
      sizes.set(slot, valueSize);
      size += delimited(valueSize);
    }
    return size;
  }

  static void writeList(CodedOutputStream out, ArrayNode node, SizeCache sizes) throws IOException {
    for (JsonNode value : node) {
      out.writeTag(1, 2);
      out.writeUInt32NoTag(sizes.next());
      writeValue(out, value, sizes);
    }
  }

  /** The body size of a {@code Value}: the same choice of kind as {@link DynamicWkt#valueFrom}. */
  static int valueSize(JsonNode node, SizeCache sizes) {
    if (node.isNull()) {
      return 2;
    }
    if (node.isBoolean()) {
      return 2;
    }
    if (node.isNumber()) {
      return 9;
    }
    if (node.stringValueOpt().isPresent()) {
      return CodedOutputStream.computeStringSize(3, node.asString());
    }
    if (node instanceof ObjectNode object) {
      int slot = sizes.reserve();
      int size = structSize(object, sizes);
      sizes.set(slot, size);
      return delimited(size);
    }
    if (node instanceof ArrayNode array) {
      int slot = sizes.reserve();
      int size = listSize(array, sizes);
      sizes.set(slot, size);
      return delimited(size);
    }
    return 2;
  }

  static void writeValue(CodedOutputStream out, JsonNode node, SizeCache sizes) throws IOException {
    if (node.isBoolean()) {
      out.writeBool(4, node.booleanValue());
    } else if (node.isNumber()) {
      out.writeDouble(2, node.doubleValue());
    } else if (node.stringValueOpt().isPresent()) {
      out.writeString(3, node.asString());
    } else if (node instanceof ObjectNode object) {
      out.writeTag(5, 2);
      out.writeUInt32NoTag(sizes.next());
      writeStruct(out, object, sizes);
    } else if (node instanceof ArrayNode array) {
      out.writeTag(6, 2);
      out.writeUInt32NoTag(sizes.next());
      writeList(out, array, sizes);
    } else {
      out.writeEnum(1, 0);
    }
  }

  static int anySize(String typeUrl, ObjectNode node, SizeCache sizes) {
    int slot = sizes.reserve();
    int payload = payloadSize(typeUrl, node.get("value"), sizes);
    sizes.set(slot, payload);
    int size = typeUrl.isEmpty() ? 0 : CodedOutputStream.computeStringSize(1, typeUrl);
    return payload == 0 ? size : size + delimited(payload);
  }

  static void writeAny(CodedOutputStream out, String typeUrl, ObjectNode node, SizeCache sizes)
      throws IOException {
    int payload = sizes.next();
    if (!typeUrl.isEmpty()) {
      out.writeString(1, typeUrl);
    }
    JsonNode value = node.get("value");
    // An opaque payload is decoded even when empty, so that a malformed one is still reported.
    if (value == null) {
      return;
    }
    if (payload > 0) {
      out.writeTag(2, 2);
      out.writeUInt32NoTag(payload);
    }
    if (typeUrl.equals(STRUCT) && value instanceof ObjectNode object) {
      writeStruct(out, object, sizes);
    } else if (typeUrl.equals(VALUE)) {
      writeValue(out, value, sizes);
    } else if (typeUrl.equals(LIST_VALUE) && value instanceof ArrayNode array) {
      writeList(out, array, sizes);
    } else {
      out.writeRawBytes(DynamicWkt.rawBytes(typeUrl, value));
    }
  }

  private static int payloadSize(String typeUrl, JsonNode value, SizeCache sizes) {
    if (value == null) {
      return 0;
    }
    if (typeUrl.equals(STRUCT) && value instanceof ObjectNode object) {
      return structSize(object, sizes);
    }
    if (typeUrl.equals(VALUE)) {
      return valueSize(value, sizes);
    }
    if (typeUrl.equals(LIST_VALUE) && value instanceof ArrayNode array) {
      return listSize(array, sizes);
    }
    if (!value.isString()) {
      // A null node is an empty payload; anything else is rejected here.
      return DynamicWkt.rawBytes(typeUrl, value).length;
    }
    // The decoded length of the base64 text, so that it is decoded only once, when written.
    String text = value.asString();
    int length = text.length();
    while (length > 0 && text.charAt(length - 1) == '=') {
      length--;
    }
    int size = (int) (length * 3L / 4);
    // Text that decodes to nothing is never written, so check it here.
    return size == 0 ? DynamicWkt.rawBytes(typeUrl, value).length : size;
  }

  /** Decodes base64 text; shared with {@link DynamicWkt#anyFrom}. */
  static byte[] decodeBase64(String text) {
    return Base64.getDecoder().decode(text);
  }
}
