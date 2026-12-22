package io.github.bijnagte.petstore.openapi;

import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.TreeMap;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;

/**
 * Serves the JSON Schema recordbuf generates as the OpenAPI document's component schemas. springdoc
 * describes the endpoints, but what it infers from a record class is weaker than the model: it
 * leaves out the rules of the {@code kind} oneof, and the required fields and constraints of a
 * message that flattens views ({@code Pet}, {@code Order}).
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

  private static final String GENERATED_SCHEMA =
      "jsonschema/io/github/bijnagte/petstore/model/petstore.schema.json";
  private static final String DEFINITIONS = "#/$defs/";
  private static final String COMPONENTS = "#/components/schemas/";

  /**
   * Replaces each schema springdoc inferred from a record with the generated one of the same name,
   * and adds the schemas those refer to. Messages that no endpoint uses stay out of the document.
   */
// --8<-- [start:schemas]
  @Bean
  OpenApiCustomizer recordbufSchemas() throws IOException {
    JsonNode definitions = definitions();
    return openApi -> replaceSchemas(openApi, definitions); // (1)
  }

  private static JsonNode definitions() throws IOException {
    String json =
        new ClassPathResource(GENERATED_SCHEMA).getContentAsString(StandardCharsets.UTF_8);
    // OpenAPI 3.1 schemas are JSON Schema 2020-12, so only the place references point at differs.
    return Json31.mapper().readTree(json.replace(DEFINITIONS, COMPONENTS)).required("$defs"); // (2)
  }

  private static void replaceSchemas(OpenAPI openApi, JsonNode definitions) {
    Map<String, Schema> schemas = new TreeMap<>(openApi.getComponents().getSchemas());
    Deque<String> pending = new ArrayDeque<>(schemas.keySet());
    while (!pending.isEmpty()) {
      String name = pending.remove();
      JsonNode definition = definitions.get(name);
      if (definition == null) {
        continue; // Not a generated record: springdoc's own schema stands.
      }
      schemas.put(name, Json31.mapper().convertValue(definition, Schema.class)); // (3)
      for (String reference : definition.findValuesAsString("$ref")) {
        String target = reference.substring(COMPONENTS.length());
        if (!schemas.containsKey(target)) {
          pending.add(target); // (4)
        }
      }
    }
    openApi.getComponents().setSchemas(schemas);
  }
// --8<-- [end:schemas]
}
