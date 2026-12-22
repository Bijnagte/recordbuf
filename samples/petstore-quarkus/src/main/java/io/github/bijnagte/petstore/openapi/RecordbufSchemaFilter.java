package io.github.bijnagte.petstore.openapi;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import io.smallrye.openapi.api.SmallRyeOpenAPI;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.eclipse.microprofile.openapi.OASFactory;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.models.OpenAPI;
import org.eclipse.microprofile.openapi.models.media.Schema;
import org.eclipse.microprofile.openapi.models.parameters.Parameter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Puts the JSON Schema recordbuf generates in the OpenAPI document as its component schemas.
 * SmallRye describes the endpoints, but what it infers from a record class is weaker than the
 * model: it leaves out the rules of the {@code kind} oneof, and the required fields and constraints
 * of a message that flattens views ({@code Pet}, {@code Order}). The filter runs while Quarkus
 * builds the app, so the packaged document, native or not, is already complete.
 */
@OpenApiFilter(stages = OpenApiFilter.RunStage.BUILD)
public class RecordbufSchemaFilter implements OASFilter {

  private static final String GENERATED_SCHEMA =
      "jsonschema/io/github/bijnagte/petstore/model/petstore.schema.json";
  private static final String DEFINITIONS = "#/$defs/";
  private static final String COMPONENTS = "#/components/schemas/";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  /**
   * Inlines the type of the path ids. SmallRye refers to a shared {@code UUID} component, which is
   * not part of the model.
   */
  @Override
  public Parameter filterParameter(Parameter parameter) {
    if (parameter.getSchema() != null
        && (COMPONENTS + "UUID").equals(parameter.getSchema().getRef())) {
      parameter.setSchema(
          OASFactory.createSchema().addType(Schema.SchemaType.STRING).format("uuid"));
    }
    return parameter;
  }

  /**
   * Replaces each schema inferred from a record with the generated one of the same name, and adds
   * the schemas those refer to. Messages that no endpoint uses stay out of the document.
   */
  @Override
  public void filterOpenAPI(OpenAPI openApi) {
    String document = generatedDocument();
    JsonNode definitions = MAPPER.readTree(document).at("/components/schemas");
    Map<String, Schema> generated = parse(document).getComponents().getSchemas();

    Map<String, Schema> schemas = new TreeMap<>(openApi.getComponents().getSchemas());
    Deque<String> pending = new ArrayDeque<>(schemas.keySet());
    while (!pending.isEmpty()) {
      String name = pending.remove();
      if (!generated.containsKey(name)) {
        continue; // Not a generated record: SmallRye's own schema stands.
      }
      schemas.put(name, generated.get(name));
      for (String reference : definitions.get(name).findValuesAsString("$ref")) {
        String target = reference.substring(COMPONENTS.length());
        if (!schemas.containsKey(target)) {
          pending.add(target);
        }
      }
    }
    // SmallRye's components for the scalar types: only the schemas replaced above referred to them.
    schemas.keySet().removeAll(Set.of("UUID", "Instant"));
    openApi.getComponents().setSchemas(schemas);
  }

  /** The generated definitions as the component schemas of an otherwise empty OpenAPI document. */
  private static String generatedDocument() {
    ClassLoader loader = Thread.currentThread().getContextClassLoader();
    try (InputStream in = loader.getResourceAsStream(GENERATED_SCHEMA)) {
      if (in == null) {
        throw new IllegalStateException("Missing " + GENERATED_SCHEMA);
      }
      // OpenAPI 3.1 schemas are JSON Schema 2020-12, so only the place references point at differs.
      String json =
          new String(in.readAllBytes(), StandardCharsets.UTF_8).replace(DEFINITIONS, COMPONENTS);
      ObjectNode document = MAPPER.createObjectNode().put("openapi", "3.1.0");
      document.putObject("components").set("schemas", MAPPER.readTree(json).required("$defs"));
      return MAPPER.writeValueAsString(document);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Reads a document into SmallRye's model, with no scan and no other source merged in. */
  private static OpenAPI parse(String document) {
    return SmallRyeOpenAPI.builder()
        .enableModelReader(false)
        .enableStandardStaticFiles(false)
        .enableStandardFilter(false)
        .enableAnnotationScan(false)
        .withCustomStaticFile(
            () -> new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)))
        .build()
        .model();
  }
}
