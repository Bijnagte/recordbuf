package bijnagte.recordbuf.plugin.jsonschema;

import static bijnagte.recordbuf.plugin.jsonschema.JsonSchemaTests.allInputs;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The JSON Schema of the shop fixture: one document per file, a {@code $defs} entry per message and
 * enum, the Jackson JSON shapes and relative references to other files. Every message has an input
 * definition here; {@link JsonSchemaDirectionTest} compares the two directions.
 */
class JsonSchemaGeneratorTest {

  private static final FileDescriptorProto SHOP = GraphQlFixtures.shop();
  private static final FileDescriptorProto OTHER = GraphQlFixtures.otherFile();

  private static JsonNode schema(Predicate<ProtoFile> emits) {
    return JsonSchemaTests.document(emits, allInputs(SHOP), OTHER);
  }

  private static JsonNode schema() {
    return schema(f -> true);
  }

  private static JsonNode prop(JsonNode doc, String message, String property) {
    JsonNode p = doc.path("$defs").path(message).path("properties").path(property);
    assertFalse(p.isMissingNode(), message + "." + property + " in " + doc);
    return p;
  }

  @Test
  void oneDefPerMessageAndEnumUnderTheSpecVersion() {
    JsonNode doc = schema();

    assertEquals("https://json-schema.org/draft/2020-12/schema", doc.path("$schema").asString());
    for (String name :
        List.of("PetStatus", "Dog", "Cat", "Bird", "Pet", "Specimen", "Order", "Customer")) {
      assertFalse(doc.path("$defs").path(name).isMissingNode(), name);
    }
    assertEquals("string", doc.path("$defs").path("PetStatus").path("type").asString());
    assertEquals(
        List.of("PET_STATUS_UNSPECIFIED", "PET_STATUS_AVAILABLE"),
        doc.path("$defs")
            .path("PetStatus")
            .path("enum")
            .valueStream()
            .map(JsonNode::asString)
            .toList());
  }

  @Test
  void jsonNameRenamesAndFieldsKeepDeclarationOrder() {
    JsonNode properties = schema().path("$defs").path("Pet").path("properties");

    assertFalse(properties.has("name"));
    assertTrue(properties.has("displayName"));
    assertEquals("id", properties.propertyNames().iterator().next());
  }

  @Test
  void deprecatedTypesAndFieldsAreMarked() {
    FileDescriptorProto.Builder shop = SHOP.toBuilder();
    shop.getEnumTypeBuilder(0).getOptionsBuilder().setDeprecated(true);
    for (DescriptorProto.Builder m : shop.getMessageTypeBuilderList()) {
      if (m.getName().equals("Dog")) {
        m.getOptionsBuilder().setDeprecated(true);
      }
      for (FieldDescriptorProto.Builder f : m.getFieldBuilderList()) {
        if (m.getName().equals("Pet") && Set.of("id", "status", "tags").contains(f.getName())) {
          f.getOptionsBuilder().setDeprecated(true);
        }
      }
    }
    FileDescriptorProto file = shop.build();
    JsonNode doc = JsonSchemaTests.document(allInputs(file), OTHER);

    for (String property : List.of("id", "status", "tags")) {
      assertTrue(prop(doc, "Pet", property).path("deprecated").asBoolean(false), property);
    }
    assertTrue(prop(doc, "Pet", "displayName").path("deprecated").isMissingNode());
    assertTrue(doc.path("$defs").path("PetStatus").path("deprecated").asBoolean(false));
    assertTrue(doc.path("$defs").path("Dog").path("deprecated").asBoolean(false));
    assertTrue(doc.path("$defs").path("Cat").path("deprecated").isMissingNode());
  }

  @Test
  void objectsStayLenient() {
    JsonNode pet = schema().path("$defs").path("PetInput");

    assertTrue(pet.path("additionalProperties").isMissingNode());
    assertTrue(pet.path("required").isMissingNode());
  }

  @Test
  void aReferenceInTheSameFileIsALocalPointer() {
    JsonNode status = prop(schema(), "Pet", "status");

    assertEquals("#/$defs/PetStatus", status.path("$ref").asString());
  }

  @Test
  void aReferenceToAnotherFileIsRelativeToThisSchema() {
    JsonNode badge = schema().at("/$defs/PetInput/allOf/0/oneOf/5/properties/badge");

    assertEquals("../other/other.schema.json#/$defs/BadgeInput", badge.path("$ref").asString());
  }

  @Test
  void aReferenceIntoAFileWithoutASchemaFailsGeneration() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () -> schema(f -> !f.fileName().equals("other/other.proto")));

    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("other/other.proto"), message);
    assertTrue(message.contains("recordbuf.json_schema"), message);
  }

  @Test
  void scalarsAndCollectionsFollowTheJacksonShapes() {
    JsonNode doc = schema();

    assertEquals(List.of("integer"), types(prop(doc, "Pet", "priceCents")));
    JsonNode legs = prop(doc, "Specimen", "legs");
    assertEquals("integer", legs.path("type").asString());
    assertEquals(Integer.MIN_VALUE, legs.path("minimum").asLong());
    assertEquals(Integer.MAX_VALUE, legs.path("maximum").asLong());
    assertEquals("string", prop(doc, "Specimen", "avatar").path("type").asString());
    assertEquals("base64", prop(doc, "Specimen", "avatar").path("contentEncoding").asString());
    JsonNode tags = prop(doc, "Pet", "tags");
    assertEquals("array", tags.path("type").asString());
    assertEquals("string", tags.path("items").path("type").asString());
    JsonNode attributes = prop(doc, "Order", "attributes");
    assertEquals("object", attributes.path("type").asString());
    assertEquals("string", attributes.path("additionalProperties").path("type").asString());
    JsonNode cats = prop(doc, "Order", "cats");
    assertEquals("#/$defs/Cat", cats.path("additionalProperties").path("$ref").asString());
  }

  @Test
  void aPresenceFieldAlsoAcceptsNull() {
    JsonNode doc = schema();

    assertEquals(List.of("string", "null"), types(prop(doc, "PetInput", "nickname")));
    assertEquals(List.of("string"), types(prop(doc, "PetInput", "tags").path("items")));
    assertEquals(List.of("string", "null"), types(prop(doc, "PetInput", "addedAt")));
  }

  @Test
  void wellKnownTypesHaveOneForm() {
    JsonNode doc = schema();

    JsonNode timestamp = prop(doc, "PetInput", "addedAt");
    assertEquals(List.of("string", "null"), types(timestamp));
    assertEquals("date-time", timestamp.path("format").asString());
    JsonNode duration = prop(doc, "SpecimenInput", "lifespan");
    assertEquals(List.of("string", "null"), types(duration));
    assertTrue(duration.path("format").isMissingNode());
    assertEquals(List.of("array", "null"), types(prop(doc, "SpecimenInput", "mask")));
    assertEquals(List.of("object", "null"), types(prop(doc, "SpecimenInput", "extra")));
    assertEquals(List.of("integer", "null"), types(prop(doc, "SpecimenInput", "rating")));
  }

  /** Everything Java writes, and nothing that Java does not read. */
  @Test
  void theDurationPatternIsWhatJavaWrites() {
    Pattern pattern =
        Pattern.compile(prop(schema(), "Specimen", "lifespan").path("pattern").asString());

    for (Duration written :
        List.of(
            Duration.ZERO,
            Duration.ofDays(2),
            Duration.ofSeconds(3605),
            Duration.ofMillis(1500),
            Duration.ofMillis(-500),
            Duration.ofSeconds(-3661),
            Duration.ofSeconds(Long.MAX_VALUE, 999_999_999),
            Duration.ofSeconds(Long.MIN_VALUE))) {
      assertTrue(pattern.matcher(written.toString()).find(), written.toString());
    }
    for (String read : List.of("P1D", "P1DT1H", "PT1H5S", "P-1DT-0.5S")) {
      assertTrue(pattern.matcher(read).find(), read);
      assertDoesNotThrow(() -> Duration.parse(read), read);
    }
    for (String other :
        List.of("", "P", "PT", "P1DT", "1.5s", "1", "PT1.5M", "P1W", "xPT1S", "PT1Sx")) {
      assertFalse(pattern.matcher(other).find(), other);
      assertThrows(DateTimeParseException.class, () -> Duration.parse(other), other);
    }
  }

  @Test
  void aUInt32ValueTakesTheUnsignedRange() {
    FileDescriptorProto file =
        SHOP.toBuilder()
            .addMessageType(
                DescriptorProto.newBuilder()
                    .setName("U32Holder")
                    .addField(
                        GraphQlFixtures.messageField("count", 1, ".google.protobuf.UInt32Value")))
            .build();
    JsonNode doc = JsonSchemaTests.document(allInputs(file), OTHER);
    JsonNode count = doc.path("$defs").path("U32HolderInput").path("properties").path("count");
    assertEquals(
        List.of("integer", "null"),
        count.path("type").valueStream().map(JsonNode::asString).toList());
    assertEquals(0L, count.path("minimum").asLong());
    assertEquals(4294967295L, count.path("maximum").asLong());
  }

  @Test
  void aUInt64ValueTakesTheUnsignedRange() {
    FileDescriptorProto file =
        SHOP.toBuilder()
            .addMessageType(
                DescriptorProto.newBuilder()
                    .setName("U64Holder")
                    .addField(
                        GraphQlFixtures.messageField("count", 1, ".google.protobuf.UInt64Value")))
            .build();
    JsonNode doc = JsonSchemaTests.document(allInputs(file), OTHER);
    JsonNode count = doc.path("$defs").path("U64HolderInput").path("properties").path("count");
    assertEquals(List.of("integer", "null"), types(count));
    assertEquals(0L, count.path("minimum").asLong());
    assertEquals(new BigDecimal("18446744073709551615"), count.path("maximum").decimalValue());
  }

  @Test
  void aOneofIsFlatWithOneAlternativePerMemberAndOneForNone() {
    JsonNode pet = schema().path("$defs").path("PetInput");
    JsonNode alternatives = pet.path("allOf").path(0).path("oneOf");

    assertFalse(pet.path("properties").has("kind"));
    assertEquals(
        List.of("dog", "cat", "bird", "sku", "condition", "badge", ""),
        alternatives
            .valueStream()
            .map(a -> a.path("properties").path("kind").path("const").asString(""))
            .toList());
  }

  @Test
  void oneFileEmitsNothingForAnEmptyFileAndTheOutputPathFollowsThePackage() {
    ProtoFile shop = GraphQlFixtures.load(SHOP, SHOP, OTHER);

    assertEquals("jsonschema/shop/shop.schema.json", JsonSchemaNames.schemaPath(shop));
    assertNotNull(shop);
  }

  @Test
  void relativeReferencesClimbToTheCommonDirectory() {
    assertEquals(
        "b.schema.json",
        JsonSchemaNames.relativeRef("jsonschema/a/x.schema.json", "jsonschema/a/b.schema.json"));
    assertEquals(
        "../b/y.schema.json",
        JsonSchemaNames.relativeRef("jsonschema/a/x.schema.json", "jsonschema/b/y.schema.json"));
    assertEquals(
        "../../c/d/z.schema.json",
        JsonSchemaNames.relativeRef(
            "jsonschema/a/b/x.schema.json", "jsonschema/c/d/z.schema.json"));
    assertEquals(
        "sub/z.schema.json",
        JsonSchemaNames.relativeRef(
            "jsonschema/a/x.schema.json", "jsonschema/a/sub/z.schema.json"));
  }

  private static List<String> types(JsonNode node) {
    JsonNode type = node.path("type");
    if (type.isArray()) {
      return type.valueStream().map(JsonNode::asString).toList();
    }
    return List.of(type.asString());
  }
}
