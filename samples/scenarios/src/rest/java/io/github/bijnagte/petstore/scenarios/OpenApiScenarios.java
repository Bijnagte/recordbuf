package io.github.bijnagte.petstore.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.Error;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import io.github.bijnagte.petstore.model.Pet;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The served OpenAPI document against the model: its component schemas are the ones recordbuf
 * generated, its operations use them, and they accept what the app really sends and reject what it
 * rejects. The generated {@code petstore.schema.json} must be on the test classpath, so the sample
 * turns {@code jsonSchema} on.
 */
public abstract class OpenApiScenarios {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final String COMPONENTS = "#/components/schemas/";

  private static final SchemaRegistry VALIDATOR =
      SchemaRegistry.withDefaultDialect(
          SpecificationVersion.DRAFT_2020_12,
          builder ->
              builder.schemaRegistryConfig(
                  SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

  private HttpCalls http;
  private JsonNode openApi;

  /**
   * The app under test.
   *
   * @return the target
   */
  protected abstract PetStoreTarget target();

  /**
   * Where the app serves the document.
   *
   * @return the path of the document as JSON
   */
  protected abstract String openApiPath();

  /**
   * Where the app serves Swagger UI.
   *
   * @return the path of the UI's page
   */
  protected abstract String swaggerUiPath();

  @BeforeEach
  void readDocument() {
    http = new HttpCalls(target());
    HttpCalls.Reply reply = http.get(openApiPath());
    assertEquals(200, reply.status(), reply.body());
    openApi = MAPPER.readTree(reply.body());
  }

  private JsonNode schemas() {
    return openApi.at("/components/schemas");
  }

  @Test
  void everyComponentIsTheGeneratedSchema() throws IOException {
    String json;
    try (InputStream in =
        OpenApiScenarios.class.getResourceAsStream(
            "/jsonschema/io/github/bijnagte/petstore/model/petstore.schema.json")) {
      json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    JsonNode generated = MAPPER.readTree(json.replace("#/$defs/", COMPONENTS)).get("$defs");

    assertTrue(openApi.get("openapi").asString().startsWith("3.1"), openApi.toString());
    assertFalse(schemas().isEmpty());
    schemas()
        .properties()
        .forEach(schema ->
            assertEquals(
                sortRequired(generated.get(schema.getKey())),
                sortRequired(schema.getValue()),
                schema.getKey()));
  }

  /** {@code schema} with its {@code required} lists sorted: swagger-core sorts them. */
  private static JsonNode sortRequired(JsonNode schema) {
    JsonNode copy = schema.deepCopy();
    for (JsonNode parent : copy.findParents("required")) {
      if (parent.get("required") instanceof ArrayNode required) {
        List<String> names = required.valueStream().map(JsonNode::asString).sorted().toList();
        required.removeAll();
        names.forEach(required::add);
      }
    }
    return copy;
  }

  /** No dangling reference, and nothing the REST API does not use (such as the gRPC requests). */
  @Test
  void componentsAreExactlyTheReferencedSchemas() {
    Set<String> referenced = new TreeSet<>();
    for (String reference : openApi.findValuesAsString("$ref")) {
      assertTrue(reference.startsWith(COMPONENTS), reference);
      referenced.add(reference.substring(COMPONENTS.length()));
    }
    assertEquals(referenced, new TreeSet<>(schemas().propertyNames()));
  }

  @Test
  void operationsUseTheModel() {
    assertOperation("/pets", "get", "200", null, "Pet[]");
    assertOperation("/pets", "post", "201", "PetDataInput", "Pet");
    assertOperation("/pets/{id}", "get", "200", null, "Pet");
    assertOperation("/pets/{id}", "put", "200", "PetDataInput", "Pet");
    assertOperation("/pets/{id}", "delete", "204", null, null);
    assertOperation("/orders", "post", "201", "PlaceOrderRequestInput", "Order");
    assertOperation("/orders/{id}", "get", "200", null, "Order");
    assertOperation("/orders/{id}/status", "post", "200", "OrderStatusChangeInput", "Order");
    assertOperation("/events", "get", "200", null, "OrderEvent[]");
  }

  private void assertOperation(
      String path, String method, String status, String request, String response) {
    String name = method + " " + path;
    JsonNode operation = openApi.get("paths").path(path).path(method);
    assertEquals(request, modelName(operation.path("requestBody")), name);
    assertTrue(operation.path("responses").has(status), name + " " + operation);
    assertEquals(response, modelName(operation.path("responses").path(status)), name);
    if (path.contains("{id}")) {
      assertEquals("uuid", operation.at("/parameters/0/schema/format").asString(), name);
    }
  }

  /** The record a request or response body is, {@code Name[]} for a list, null for no body. */
  private static String modelName(JsonNode body) {
    JsonNode schema = body.path("content").path("application/json").path("schema");
    if (schema.isMissingNode()) {
      return null;
    }
    boolean list = schema.has("items");
    String reference = (list ? schema.get("items") : schema).get("$ref").asString();
    return reference.substring(COMPONENTS.length()) + (list ? "[]" : "");
  }

  @Test
  void responsesMatchTheirSchemas() {
    String body = "{\"name\":\"Polly\",\"kind\":\"bird\",\"bird\":{\"species\":\"Parrot\"}}";
    assertValid("PetDataInput", body);
    HttpCalls.Reply created = http.post("/pets", body);
    assertEquals(201, created.status(), created.body());
    assertValid("Pet", created.body());
    String id = created.as(Pet.class).id().toString();
    HttpCalls.Reply updated = http.put("/pets/" + id, body);
    assertEquals(200, updated.status(), updated.body());
    assertValid("Pet", updated.body());

    String order = "{\"petIds\":[{\"id\":\"" + id + "\"}],\"attributes\":{\"gift\":\"yes\"}}";
    assertValid("PlaceOrderRequestInput", order);
    HttpCalls.Reply placed = http.post("/orders", order);
    assertEquals(201, placed.status(), placed.body());
    assertValid("Order", placed.body());

    JsonNode pets = http.get("/pets").json();
    assertFalse(pets.isEmpty());
    pets.forEach(pet -> assertValid("Pet", pet.toString()));
    JsonNode events = http.get("/events").json();
    assertFalse(events.isEmpty());
    events.forEach(event -> assertValid("OrderEvent", event.toString()));
  }

  @Test
  void schemaRejectsWhatTheAppRejects() {
    for (String petData :
        List.of(
            "{}",
            "{\"name\":\" \"}",
            "{\"name\":\"x\",\"priceCents\":-1}",
            "{\"name\":\"x\",\"kind\":\"fish\"}",
            "{\"name\":\"x\",\"dog\":{},\"cat\":{}}")) {
      assertFalse(errors("PetDataInput", petData).isEmpty(), petData);
      HttpCalls.Reply reply = http.post("/pets", petData);
      assertEquals(400, reply.status(), petData + " " + reply.body());
    }
  }

  /** A client may leave out what has a default, and the app writes it all the same. */
  @Test
  void aRequestMayBeShorterThanAResponse() {
    String minimal = "{\"name\":\"Minimal\"}";
    assertValid("PetDataInput", minimal);
    assertFalse(errors("PetData", minimal).isEmpty());

    HttpCalls.Reply created = http.post("/pets", minimal);

    assertEquals(201, created.status(), created.body());
    assertValid("Pet", created.body());
    assertTrue(created.json().has("priceCents"), created.body());
  }

  /** The id and timestamp the server assigns are required, though they sit in flattened views. */
  @Test
  void petRequiresItsIdAndTimestamp() {
    assertFalse(errors("Pet", "{\"name\":\"x\",\"addedAt\":\"2026-01-01T00:00:00Z\"}").isEmpty());
    assertFalse(
        errors("Pet", "{\"name\":\"x\",\"id\":\"2d7eec83-fbc0-4d95-a5f6-fcdea0c49bca\"}")
            .isEmpty());
  }

  /** The document types path ids as UUIDs; the framework picks 400 or 404 for anything else. */
  @Test
  void malformedPathIdIsAClientError() {
    for (String path : List.of("/pets/not-a-uuid", "/orders/not-a-uuid")) {
      int status = http.get(path).status();
      assertTrue(status == 400 || status == 404, path + " " + status);
    }
  }

  @Test
  void swaggerUiIsServed() {
    assertEquals(200, http.get(swaggerUiPath()).status());
  }

  private void assertValid(String component, String json) {
    assertEquals(List.of(), errors(component, json), component + " " + json);
  }

  /** Validates against a component in place, so its references resolve within the document. */
  private List<Error> errors(String component, String json) {
    ObjectNode root = MAPPER.createObjectNode();
    root.put("$ref", COMPONENTS + component);
    root.set("components", openApi.get("components"));
    return VALIDATOR.getSchema(root).validate(MAPPER.readTree(json));
  }
}
