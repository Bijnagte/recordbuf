package bijnagte.recordbuf.json;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.runtime.SizeCache;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The direct writer against {@link DynamicWkt#encode}, which goes through protobuf-java. */
class DynamicWktWireTest {

  private static final String PREFIX = "type.googleapis.com/google.protobuf.";

  private static final List<String> VALUES =
      List.of(
          "null",
          "true",
          "false",
          "0",
          "-1.5e300",
          "\"\"",
          "\"h\\u00e9llo \\u4e16\\ud83d\\ude00\"",
          "{}",
          "[]",
          "{\"\":null,\"a\":{\"b\":[1,\"two\",{\"c\":false},[[]]]},\"z\":3}",
          "[null,{},[],\"" + "x".repeat(200) + "\"]");

  @Test
  void valuesStructsAndListsMatch() throws IOException {
    for (String json : VALUES) {
      JsonNode node = DynamicWkt.MAPPER.readTree(json);
      assertSameBytes("google.protobuf.Value", node);
      if (node.isObject()) {
        assertSameBytes("google.protobuf.Struct", node);
      }
      if (node.isArray()) {
        assertSameBytes("google.protobuf.ListValue", node);
      }
    }
  }

  @Test
  void anyMatches() throws IOException {
    for (String json :
        List.of(
            any("example.T", null),
            any("example.T", "null"),
            any("example.T", "\"\""),
            any("example.T", "\"AQ==\""),
            any("example.T", "\"AQI=\""),
            any("example.T", "\"AQID\""),
            any("example.T", "\"AQI\""),
            "{\"typeUrl\":\"\"}",
            any(PREFIX + "Struct", "{\"a\":[1]}"),
            any(PREFIX + "Struct", "{}"),
            any(PREFIX + "Struct", "\"AQID\""),
            any(PREFIX + "Value", "null"),
            any(PREFIX + "Value", "{\"a\":true}"),
            any(PREFIX + "ListValue", "[1,2]"),
            any(PREFIX + "ListValue", "\"AQID\""))) {
      assertSameBytes("google.protobuf.Any", DynamicWkt.MAPPER.readTree(json));
    }
  }

  @Test
  void aMalformedPayloadIsStillRejected() {
    for (String payload : List.of("\"!!!!\"", "\"=\"", "\"A\"", "7", "{}")) {
      JsonNode node = DynamicWkt.MAPPER.readTree(any("example.T", payload));
      assertThrows(IllegalArgumentException.class, () -> direct("google.protobuf.Any", node));
    }
  }

  private static String any(String typeUrl, @Nullable String value) {
    String member = value == null ? "" : ",\"value\":" + value;
    return "{\"typeUrl\":\"" + typeUrl + "\"" + member + "}";
  }

  private static void assertSameBytes(String type, JsonNode node) throws IOException {
    assertArrayEquals(DynamicWkt.encode(type, node), direct(type, node), type + " " + node);
  }

  /** The bytes of the direct writer, read back out of the field it writes. */
  private static byte[] direct(String type, JsonNode node) throws IOException {
    var sizes = new SizeCache();
    int size = DynamicWkt.nestedSize(type, node, sizes);
    var bytes = new ByteArrayOutputStream();
    var out = CodedOutputStream.newInstance(bytes);
    DynamicWkt.writeNested(out, 1, type, node, sizes);
    out.flush();
    var in = CodedInputStream.newInstance(bytes.toByteArray());
    in.readTag();
    byte[] body = in.readByteArray();
    assertEquals(size, body.length, "size of " + node);
    return body;
  }
}
