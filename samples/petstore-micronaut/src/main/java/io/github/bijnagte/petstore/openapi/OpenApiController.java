package io.github.bijnagte.petstore.openapi;

import io.micronaut.core.io.ResourceResolver;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Produces;
import io.swagger.v3.oas.annotations.Hidden;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Serves the OpenAPI document. Micronaut OpenAPI writes one at compile time from the controllers;
 * this class puts the JSON Schema recordbuf generates in it as the component schemas, because the
 * ones the annotation processor infers from the record classes do not describe the records' JSON.
 * (Its own {@code micronaut.openapi.additional.files} merge drops some of the oneof rules.)
 */
@Hidden
@Controller
class OpenApiController {

  private static final String COMPILED_DOCUMENT = "classpath:META-INF/swagger/petstore.json";
  private static final String GENERATED_SCHEMA =
      "classpath:jsonschema/io/github/bijnagte/petstore/model/petstore.schema.json";
  private static final String DEFINITIONS = "#/$defs/";
  private static final String COMPONENTS = "#/components/schemas/";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final String document;

  OpenApiController(ResourceResolver resources) throws IOException {
    JsonNode openApi = MAPPER.readTree(read(resources, COMPILED_DOCUMENT));
    // OpenAPI 3.1 schemas are JSON Schema 2020-12, so only the place references point at differs.
    JsonNode definitions =
        MAPPER
            .readTree(read(resources, GENERATED_SCHEMA).replace(DEFINITIONS, COMPONENTS))
            .required("$defs");
    for (JsonNode path : openApi.required("paths")) {
      for (JsonNode operation : path) {
        for (JsonNode body : operation.path("requestBody").path("content")) {
          useInput(body.path("schema"), definitions);
        }
      }
    }
    ObjectNode components = (ObjectNode) openApi.required("components");
    components.set("schemas", schemas(openApi.required("paths"), components, definitions));
    this.document = MAPPER.writeValueAsString(openApi);
  }

  @Get("/openapi.json")
  @Produces(MediaType.APPLICATION_JSON)
  String openApi() {
    return document;
  }

  /**
   * Points a request body, or the items of a list, at the input definition of its message: {@code
   * PetDataInput} is what a client may send, {@code PetData} what the app writes.
   */
  private static void useInput(JsonNode body, JsonNode definitions) {
    if (body.has("items")) {
      useInput(body.get("items"), definitions);
    }
    if (!body.has("$ref")) {
      return;
    }
    String name = body.get("$ref").asString().substring(COMPONENTS.length());
    if (definitions.has(name + "Input")) {
      ((ObjectNode) body).put("$ref", COMPONENTS + name + "Input");
    } else if (definitions.has(name)) {
      throw new IllegalStateException(
          name + " is a request body: declare (recordbuf.usage) INPUT or BOTH in its .proto");
    }
  }

  /**
   * The schemas the operations refer to, and those they refer to in turn: the generated definition
   * where there is one. Messages that no endpoint uses stay out of the document.
   */
  private static ObjectNode schemas(JsonNode paths, JsonNode components, JsonNode definitions) {
    ObjectNode schemas = MAPPER.createObjectNode();
    Deque<String> pending = new ArrayDeque<>(references(paths));
    while (!pending.isEmpty()) {
      String name = pending.remove();
      if (!schemas.has(name)) {
        // Not a generated message: the inferred schema stands.
        JsonNode schema =
            definitions.has(name)
                ? definitions.get(name)
                : components.required("schemas").required(name);
        schemas.set(name, schema);
        pending.addAll(references(schema));
      }
    }
    return schemas;
  }

  /** The names of the component schemas that {@code part} of the document refers to. */
  private static List<String> references(JsonNode part) {
    return part.findValuesAsString("$ref").stream()
        .map(reference -> reference.substring(COMPONENTS.length()))
        .toList();
  }

  private static String read(ResourceResolver resources, String path) throws IOException {
    try (InputStream in =
        resources
            .getResourceAsStream(path)
            .orElseThrow(() -> new IllegalStateException("Missing " + path))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
