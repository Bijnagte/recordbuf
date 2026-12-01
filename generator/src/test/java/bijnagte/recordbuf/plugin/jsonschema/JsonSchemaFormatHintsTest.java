package bijnagte.recordbuf.plugin.jsonschema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.ByteString;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.UnknownFieldSet;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The JSON Schema keywords a known {@code java_type} gets next to {@code type: string}. */
@SuppressWarnings("BadImport")
class JsonSchemaFormatHintsTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private static ObjectNode hinted(String javaType) {
    ObjectNode schema = MAPPER.createObjectNode();
    schema.put("type", "string");
    JsonSchemaFormatHints.apply(javaType, schema);
    return schema;
  }

  @Test
  void formatKeywordsForTheTypesThatHaveOne() {
    assertEquals("uuid", hinted("java.util.UUID").path("format").asString());
    assertEquals("uri", hinted("java.net.URI").path("format").asString());
    assertEquals("date", hinted("java.time.LocalDate").path("format").asString());
    assertEquals("date-time", hinted("java.time.Instant").path("format").asString());
    assertEquals("date-time", hinted("java.time.OffsetDateTime").path("format").asString());
    assertEquals("duration", hinted("java.time.Duration").path("format").asString());
    assertEquals("duration", hinted("java.time.Period").path("format").asString());
    assertEquals("regex", hinted("java.util.regex.Pattern").path("format").asString());
  }

  @Test
  void numbersGetADigitsPatternThatAcceptsTheirRenderedForm() {
    Pattern integer = Pattern.compile(hinted("java.math.BigInteger").path("pattern").asString());
    assertTrue(integer.matcher("-12345678901234567890").find());
    assertFalse(integer.matcher("1.5").find());
    assertFalse(integer.matcher("+5").find());
    Pattern decimal = Pattern.compile(hinted("java.math.BigDecimal").path("pattern").asString());
    for (String ok : List.of("1.50", "-0.0", "1E+3", "12e-2", "7")) {
      assertTrue(decimal.matcher(ok).find(), ok);
    }
    for (String bad : List.of("1,5", ".5", "5.", "NaN", "")) {
      assertFalse(decimal.matcher(bad).find(), bad);
    }
  }

  @Test
  void weekdaysAndMonthsGetAnEnum() {
    assertEquals(7, hinted("java.time.DayOfWeek").path("enum").size());
    assertEquals("MONDAY", hinted("java.time.DayOfWeek").path("enum").get(0).asString());
    assertEquals(12, hinted("java.time.Month").path("enum").size());
  }

  @Test
  void typesWithNoValidKeywordStayPlain() {
    for (String type :
        List.of(
            "java.time.LocalTime",
            "java.time.LocalDateTime",
            "java.time.ZonedDateTime",
            "java.util.Locale",
            "com.acme.Ulid")) {
      ObjectNode schema = hinted(type);
      assertEquals(List.of("type"), List.copyOf(schema.propertyNames()), type);
    }
  }

  // --- end to end through the generator ---

  private static FieldDescriptorProto.Builder formatField(
      String name, int number, Label label, String javaType) {
    FieldDescriptorProto.Builder base =
        label == Label.LABEL_REPEATED
            ? GraphQlFixtures.repeated(name, number, Type.TYPE_STRING)
            : GraphQlFixtures.scalar(name, number, Type.TYPE_STRING);
    return base.setOptions(
        FieldOptions.newBuilder()
            .setUnknownFields(
                UnknownFieldSet.newBuilder()
                    .addField(
                        50010,
                        UnknownFieldSet.Field.newBuilder()
                            .addLengthDelimited(ByteString.copyFromUtf8(javaType))
                            .build())
                    .build()));
  }

  @Test
  void scalarsAndRepeatedElementsCarryTheHint() {
    DescriptorProto.Builder m =
        DescriptorProto.newBuilder()
            .setName("Event")
            .addField(formatField("day", 1, Label.LABEL_OPTIONAL, "java.time.LocalDate"))
            .addField(formatField("days", 2, Label.LABEL_REPEATED, "java.time.DayOfWeek"))
            .addField(formatField("plain", 3, Label.LABEL_OPTIONAL, "com.acme.Ulid"));
    FileDescriptorProto file = GraphQlFixtures.shopFile(new ArrayList<>(), m);
    FileTable table = GraphQlFixtures.table(file);
    ProtoFile model = GraphQlFixtures.load(file, file);
    JsonNode doc =
        MAPPER.readTree(
            JsonSchemaGenerator.generate(model, table, JsonSchemaVersion.latest(), f -> true));
    JsonNode props = doc.path("$defs").path("Event").path("properties");
    JsonNode day = props.path("day");
    // `optional` also accepts null, so the leaf sits under anyOf.
    assertTrue(day.toString().contains("\"format\":\"date\""), day.toString());
    assertEquals(7, props.path("days").path("items").path("enum").size());
    assertFalse(props.path("plain").toString().contains("format"), props.toString());
  }
}
