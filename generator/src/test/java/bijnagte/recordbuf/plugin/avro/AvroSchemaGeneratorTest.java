package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.Field;
import bijnagte.recordbuf.plugin.model.FieldLabel;
import bijnagte.recordbuf.plugin.model.FieldShape;
import bijnagte.recordbuf.plugin.model.FieldTestShapes;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.Message;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Only the dynamic-WKT failure cases kept from this file: a Jackson-off dynamic WKT fails loudly at
 * Avro schema generation. The ordinary {@code .avsc} mapping is proved end to end by the all-* Avro
 * goldens and the Avro schema tests.
 */
class AvroSchemaGeneratorTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static Field field(String name, int number, String typeUrl) {
    return Field.builder()
        .name(name)
        .javaName(javaName(name))
        .number(number)
        .label(FieldLabel.OPTIONAL)
        .shape(shapeFor(typeUrl))
        .type(TypeRef.of(typeUrl))
        .jsonName("jsonName")
        .build();
  }

  private static Message message(String name, String pkg, Field... fields) {
    return Message.builder()
        .name(name)
        .type(TypeRef.named(pkg, name))
        .fields(List.of(fields))
        .build();
  }

  private static ProtoFile file(String fileName, String pkg, Message... messages) {
    return ProtoFile.builder()
        .fileName(fileName)
        .protoPackage(pkg)
        .javaPackage("")
        .messages(List.of(messages))
        .featureOptions(Map.of(Feature.AVRO, false))
        .build();
  }

  private static JsonNode tree(ProtoFile pf, Message root, @Nullable FileTable table)
      throws Exception {
    return MAPPER.readTree(AvroSchemaGenerator.schema(pf, root, table));
  }

  private static FieldShape.ElementShape shapeFor(String type) {
    if (type.endsWith(".Color") || type.endsWith(".Status")) {
      return FieldTestShapes.enumOf(type);
    }
    if (type.startsWith("google.protobuf.")
        || type.startsWith("p.")
        || type.startsWith("a.")
        || type.startsWith("b.")
        || type.startsWith("q.")) {
      return FieldTestShapes.message(type);
    }
    return FieldTestShapes.scalar(type);
  }

  private static String javaName(String protoName) {
    return protoName;
  }

  @Test
  void dynamicWktFailsLoudAtBuild() throws Exception {
    Message root = message("Sample", "p", field("payload", 1, "google.protobuf.Any"));

    assertThrows(
        AvroUnsupportedException.class,
        () -> AvroSchemaGenerator.schema(file("a.proto", "p", root), root, null));
  }

  @Test
  void jacksonOffDynamicWktStillFailsLoud() {
    Message root = message("Sample", "p", field("value", 1, "google.protobuf.Value"));

    assertThrows(
        AvroUnsupportedException.class, () -> tree(file("a.proto", "p", root), root, null));
  }
}
