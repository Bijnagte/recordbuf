package io.github.bijnagte.petstore.openapi;

import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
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
 * message that flattens views ({@code Pet}, {@code Order}). It also has one schema per class, where
 * a request and a response differ: {@code PetDataInput} is what a client may send, {@code PetData}
 * what the app writes.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

  private static final String GENERATED_SCHEMA =
      "jsonschema/io/github/bijnagte/petstore/model/petstore.schema.json";
  private static final String DEFINITIONS = "#/$defs/";
  private static final String COMPONENTS = "#/components/schemas/";

  // --8<-- [start:schemas]
  @Bean
  OpenApiCustomizer recordbufSchemas() throws IOException {
    JsonNode definitions = definitions();
    return openApi -> {
      openApi.getPaths().values().stream()
          .flatMap(path -> path.readOperations().stream())
          .filter(operation -> operation.getRequestBody() != null)
          .flatMap(operation -> operation.getRequestBody().getContent().values().stream())
          .forEach(body -> useInput(body.getSchema(), definitions)); // (1)
      openApi.getComponents().setSchemas(schemas(openApi, definitions));
    };
  }

  private static JsonNode definitions() throws IOException {
    String json =
        new ClassPathResource(GENERATED_SCHEMA).getContentAsString(StandardCharsets.UTF_8);
    // OpenAPI 3.1 schemas are JSON Schema 2020-12, so only the place references point at differs.
    return Json31.mapper().readTree(json.replace(DEFINITIONS, COMPONENTS)).required("$defs"); // (2)
  }

  /**
   * Points a request body, or the items of a list, at the input definition of its message.
   * Operations can share one schema object, which is then an input already.
   */
  private static void useInput(Schema<?> body, JsonNode definitions) {
    if (body.getItems() != null) {
      useInput(body.getItems(), definitions);
    }
    if (body.get$ref() == null) {
      return;
    }
    String name = body.get$ref().substring(COMPONENTS.length());
    if (definitions.has(name + "Input")) {
      body.set$ref(COMPONENTS + name + "Input");
    } else if (definitions.has(name) && !name.endsWith("Input")) {
      throw new IllegalStateException(
          name + " is a request body: declare (recordbuf.usage) INPUT or BOTH in its .proto");
    }
  }

  /**
   * The schemas the operations refer to, and those they refer to in turn: the generated definition
   * where there is one. Messages that no endpoint uses stay out of the document.
   */
  private static Map<String, Schema> schemas(OpenAPI openApi, JsonNode definitions) {
    Map<String, Schema> inferred = openApi.getComponents().getSchemas();
    Map<String, Schema> schemas = new TreeMap<>();
    Deque<String> pending = new ArrayDeque<>(references(openApi.getPaths()));
    while (!pending.isEmpty()) {
      String name = pending.remove();
      if (!schemas.containsKey(name)) {
        // Not a generated message: springdoc's own schema stands.
        Object schema = definitions.has(name) ? definitions.get(name) : inferred.get(name); // (3)
        schemas.put(name, Json31.mapper().convertValue(schema, Schema.class));
        pending.addAll(references(schema));
      }
    }
    return schemas;
  }

  /** The names of the component schemas that {@code part} of the document refers to. */
  private static List<String> references(Object part) {
    return Json31.mapper().<JsonNode>valueToTree(part).findValuesAsString("$ref").stream()
        .map(reference -> reference.substring(COMPONENTS.length()))
        .toList();
  }
  // --8<-- [end:schemas]
}
