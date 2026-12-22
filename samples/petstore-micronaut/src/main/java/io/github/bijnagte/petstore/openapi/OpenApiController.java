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
    replaceSchemas((ObjectNode) openApi.required("components").required("schemas"), definitions);
    this.document = MAPPER.writeValueAsString(openApi);
  }

  @Get("/openapi.json")
  @Produces(MediaType.APPLICATION_JSON)
  String openApi() {
    return document;
  }

  /**
   * Replaces each schema inferred from a record with the generated one of the same name, and adds
   * the schemas those refer to. Messages that no endpoint uses stay out of the document.
   */
  private static void replaceSchemas(ObjectNode schemas, JsonNode definitions) {
    Deque<String> pending = new ArrayDeque<>(schemas.propertyNames());
    while (!pending.isEmpty()) {
      String name = pending.remove();
      JsonNode definition = definitions.get(name);
      if (definition == null) {
        continue; // Not a generated record: the inferred schema stands.
      }
      schemas.set(name, definition);
      for (String reference : definition.findValuesAsString("$ref")) {
        String target = reference.substring(COMPONENTS.length());
        if (!schemas.has(target)) {
          pending.add(target);
        }
      }
    }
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
