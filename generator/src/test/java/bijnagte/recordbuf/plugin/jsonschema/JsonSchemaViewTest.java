package bijnagte.recordbuf.plugin.jsonschema;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.SHOP;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.field;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.flat;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.message;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.shop;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.view;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import bijnagte.recordbuf.plugin.core.ViewSchemas;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FieldOptions;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import recordbuf.FieldConstraints;
import recordbuf.RecordbufOptions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * U6 of the message view composition plan: a composite's JSON Schema describes its flat Jackson
 * JSON (R17, KTD7). A required view is composed by reference ({@code allOf} with a {@code $ref} to
 * the view's own definition); a nullable view's properties are inlined, its oneofs with their
 * discriminator and rules, and none of them is required. The view components are no properties.
 */
@SuppressWarnings("BadImport")
class JsonSchemaViewTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String SHOP_SCHEMA = "jsonschema/shop/shop.schema.json";

  /** The flat Jackson JSON of the AE3 {@code Pet}, as {@code CompositeJsonTest} pins it. */
  private static final String AE3_PET =
      "{\"id\":\"p1\",\"name\":\"Rex\",\"legs\":4,\"kind\":\"sku\",\"sku\":\"S-1\","
          + "\"addedAt\":7,\"version\":2}";

  private static FieldDescriptorProto.Builder notNull(FieldDescriptorProto.Builder f) {
    return f.setOptions(
        FieldOptions.newBuilder()
            .setExtension(
                RecordbufOptions.constraints,
                FieldConstraints.newBuilder().setNotNull(true).build()));
  }

  /** The shop file plus {@code Draft}, which flattens the oneof view {@code PetData} nullable. */
  private static FileDescriptorProto shopWithDraft() {
    return shop().toBuilder()
        .addMessageType(message("Draft", flat("data", 1, "PetData", false)))
        .build();
  }

  /** Generates the JSON Schemas of {@code generating}: output path -> schema text. */
  private static Map<String, String> schemas(
      List<FileDescriptorProto> files, String... generating) {
    List<FileDescriptorProto> withInputs = files.stream().map(JsonSchemaTests::allInputs).toList();
    Map<String, String> out =
        ViewSchemas.generate("avro=off,grpc=off,jsonschema=on", withInputs, generating);
    out.keySet().removeIf(path -> !path.endsWith(".schema.json"));
    return out;
  }

  private static JsonNode def(Map<String, String> schemas, String path, String name) {
    String text = schemas.get(path);
    assertNotNull(text, path + " in " + schemas.keySet());
    JsonNode def = MAPPER.readTree(text).path("$defs").path(name);
    assertFalse(def.isMissingNode(), name + " in " + path);
    return def;
  }

  private static JsonNode shopDef(FileDescriptorProto shop, String name) {
    return def(schemas(List.of(shop), SHOP), SHOP_SCHEMA, name);
  }

  private static List<String> names(JsonNode node) {
    return node.propertyNames().stream().toList();
  }

  private static List<String> refs(JsonNode allOf) {
    return allOf
        .valueStream()
        .filter(n -> n.has("$ref"))
        .map(n -> n.path("$ref").asString())
        .toList();
  }

  // --- composition ---

  @Test
  void aRequiredViewIsComposedByReferenceAndANullableOneIsInlined() {
    JsonNode pet = shopDef(shop(), "Pet");

    assertEquals("object", pet.path("type").asString());
    assertEquals(List.of("#/$defs/PetId", "#/$defs/PetData"), refs(pet.path("allOf")));
    assertEquals(List.of("addedAt", "version"), names(pet.path("properties")));
    assertTrue(pet.path("required").isMissingNode(), pet.toString());
    assertTrue(pet.path("additionalProperties").isMissingNode(), pet.toString());

    JsonNode input = shopDef(shop(), "PetInput");
    assertEquals(List.of("#/$defs/PetIdInput", "#/$defs/PetDataInput"), refs(input.path("allOf")));
    assertEquals(List.of("addedAt", "version"), names(input.path("properties")));
  }

  @Test
  void aNullableViewsNotNullLeafIsNotRequiredOnTheComposite() {
    FileDescriptorProto shop =
        shop().toBuilder()
            .setMessageType(
                2,
                view(
                    "PetMetadata",
                    notNull(field("added_at", 1, Type.TYPE_INT64)),
                    field("version", 2, Type.TYPE_INT64)))
            .build();

    assertEquals("addedAt", shopDef(shop, "PetMetadata").path("required").path(0).asString());
    JsonNode pet = shopDef(shop, "Pet");
    assertTrue(pet.path("required").isMissingNode(), pet.toString());
    assertEquals("integer", pet.path("properties").path("addedAt").path("type").asString());
  }

  @Test
  void aNullableViewsOneofIsInlinedWithItsDiscriminatorAndRules() {
    JsonNode draft = shopDef(shopWithDraft(), "DraftInput");
    JsonNode data = shopDef(shopWithDraft(), "PetDataInput");

    assertEquals(
        List.of("name", "legs", "kind", "sku", "tagNumber"), names(draft.path("properties")));
    assertEquals(data.path("properties"), draft.path("properties"));
    assertEquals(data.path("allOf"), draft.path("allOf"));
    assertTrue(draft.path("required").isMissingNode(), draft.toString());
  }

  @Test
  void aViewThatFlattensAViewComposesTransitively() {
    Map<String, String> schemas = schemas(List.of(shop()), SHOP);
    JsonNode line = def(schemas, SHOP_SCHEMA, "OrderLine");
    JsonNode lineId = def(schemas, SHOP_SCHEMA, "OrderLineId");
    JsonNode summary = def(schemas, SHOP_SCHEMA, "PetSummary");

    assertEquals(List.of("#/$defs/OrderLineId"), refs(line.path("allOf")));
    assertEquals(List.of("quantity"), names(line.path("properties")));
    assertEquals(List.of("#/$defs/OrderId"), refs(lineId.path("allOf")));
    assertEquals(List.of("line"), names(lineId.path("properties")));
    assertEquals(List.of("addedAt", "version", "title"), names(summary.path("properties")));
    assertEquals(
        List.of("#/$defs/PetSummary"), refs(def(schemas, SHOP_SCHEMA, "Listing").path("allOf")));
    assertEquals(
        List.of("#/$defs/Outer.Inner"),
        refs(def(schemas, SHOP_SCHEMA, "Outer.Sibling").path("allOf")));
    assertEquals(List.of("label"), names(def(schemas, SHOP_SCHEMA, "Outer").path("properties")));
  }

  @Test
  void aViewsOwnDefinitionKeepsItsForm() {
    JsonNode data = shopDef(shop(), "PetDataInput");

    assertEquals(
        List.of("name", "legs", "kind", "sku", "tagNumber"), names(data.path("properties")));
    assertEquals(3, data.path("allOf").size());
    assertTrue(refs(data.path("allOf")).isEmpty());
  }

  // --- across files ---

  private static final String IDS = "ids/ids.proto";
  private static final String USES = "uses/uses.proto";

  private static FileDescriptorProto ids(boolean jsonSchema) {
    FileDescriptorProto.Builder ids =
        FileDescriptorProto.newBuilder()
            .setName(IDS)
            .setPackage("ids")
            .setSyntax("proto3")
            .addMessageType(view("PetKey", notNull(field("key", 1, Type.TYPE_STRING))));
    if (!jsonSchema) {
      ids.setOptions(FileOptions.newBuilder().setExtension(RecordbufOptions.jsonSchema, false));
    }
    return ids.build();
  }

  private static FileDescriptorProto uses() {
    DescriptorProto.Builder thing =
        message("Thing", flat("pet_key", 1, "PetKey", true), field("note", 2, Type.TYPE_STRING));
    thing.getFieldBuilder(0).setTypeName(".ids.PetKey");
    return FileDescriptorProto.newBuilder()
        .setName(USES)
        .setPackage("uses")
        .setSyntax("proto3")
        .addDependency(IDS)
        .addMessageType(thing)
        .build();
  }

  @Test
  void aRequiredViewInAnotherFileIsAReferenceRelativeToThisSchema() {
    Map<String, String> schemas = schemas(List.of(ids(true), uses()), IDS, USES);
    JsonNode thing = def(schemas, "jsonschema/uses/uses.schema.json", "Thing");

    assertEquals(List.of("../ids/ids.schema.json#/$defs/PetKey"), refs(thing.path("allOf")));
    Schema schema = schemaOf(schemas, "jsonschema/uses/uses.schema.json", "Thing");
    assertValid(schema, "{\"key\":\"k\",\"note\":\"n\"}");
    assertInvalid(schema, "{\"note\":\"n\"}");

    JsonNode input = def(schemas, "jsonschema/uses/uses.schema.json", "ThingInput");
    assertEquals(List.of("../ids/ids.schema.json#/$defs/PetKeyInput"), refs(input.path("allOf")));
  }

  @Test
  void aRequiredViewInAFileWithoutASchemaFailsGeneration() {
    CodeGeneratorRequest request =
        CodeGeneratorRequest.newBuilder()
            .setParameter("avro=off,jsonschema=on")
            .addProtoFile(ids(false))
            .addProtoFile(uses())
            .addFileToGenerate(IDS)
            .addFileToGenerate(USES)
            .build();

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> new CodeGenerator().generate(request));

    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("references ids.PetKey from " + IDS), message);
    assertTrue(message.contains("recordbuf.json_schema"), message);
  }

  // --- validation against the flat Jackson JSON ---

  /** The base the generated schemas are served from, so their relative references resolve. */
  private static final String BASE = "https://recordbuf.test/";

  /** The definition {@code name} of the schema at {@code path}, with every schema of the run. */
  private static Schema schemaOf(Map<String, String> schemas, String path, String name) {
    Map<String, String> served = new LinkedHashMap<>();
    schemas.forEach((p, text) -> served.put(BASE + p, text));
    SchemaRegistry validator =
        SchemaRegistry.withDefaultDialect(
            SpecificationVersion.DRAFT_2020_12, builder -> builder.schemas(served));
    return validator.getSchema(SchemaLocation.of(BASE + path + "#/$defs/" + name));
  }

  private static Schema petSchema(FileDescriptorProto shop) {
    return schemaOf(schemas(List.of(shop), SHOP), SHOP_SCHEMA, "PetInput");
  }

  private static void assertValid(Schema schema, String json) {
    var errors = schema.validate(MAPPER.readTree(json));
    assertTrue(errors.isEmpty(), json + " does not validate: " + errors);
  }

  private static void assertInvalid(Schema schema, String json) {
    assertFalse(schema.validate(MAPPER.readTree(json)).isEmpty(), json + " validates");
  }

  @Test
  void theFlatJacksonPetValidates() {
    Schema pet = petSchema(shop());

    assertValid(pet, AE3_PET);
    // No metadata: the nullable view's leaves are absent.
    assertValid(
        pet, "{\"id\":\"p1\",\"name\":\"Rex\",\"legs\":4,\"kind\":\"sku\",\"sku\":\"S-1\"}");
    // The required PetData view's oneof rules hold through the reference.
    assertInvalid(pet, "{\"id\":\"p1\",\"kind\":\"sku\"}");
    assertInvalid(pet, "{\"id\":\"p1\",\"sku\":\"S-1\",\"tagNumber\":3}");
    assertInvalid(pet, "{\"id\":\"p1\",\"addedAt\":\"seven\"}");
  }

  @Test
  void aPetMissingANotNullIdFailsValidation() {
    FileDescriptorProto shop =
        shop().toBuilder()
            .setMessageType(0, view("PetId", notNull(field("id", 1, Type.TYPE_STRING))))
            .build();
    Schema pet = petSchema(shop);

    assertValid(pet, AE3_PET);
    assertInvalid(pet, "{\"name\":\"Rex\",\"legs\":4,\"kind\":\"sku\",\"sku\":\"S-1\"}");
  }

  @Test
  void theFlatJacksonOrderLineAndDraftValidate() {
    Map<String, String> schemas = schemas(List.of(shopWithDraft()), SHOP);
    Schema line = schemaOf(schemas, SHOP_SCHEMA, "OrderLineInput");
    Schema draft = schemaOf(schemas, SHOP_SCHEMA, "DraftInput");

    assertValid(line, "{\"order\":\"o1\",\"line\":2,\"quantity\":5}");
    assertInvalid(line, "{\"order\":7,\"line\":2,\"quantity\":5}");
    assertValid(draft, "{}");
    assertValid(draft, "{\"name\":\"Rex\",\"legs\":4,\"kind\":\"sku\",\"sku\":\"S-1\"}");
    assertInvalid(draft, "{\"kind\":\"sku\"}");
  }
}
