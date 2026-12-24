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
import java.util.List;
import java.util.Map;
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

  /** Uses the generated definitions, the input ones for the request bodies. */
  @Override
  public void filterOpenAPI(OpenAPI openApi) {
    String document = generatedDocument();
    JsonNode definitions = MAPPER.readTree(document).at("/components/schemas");
    openApi.getPaths().getPathItems().values().stream()
        .flatMap(path -> path.getOperations().values().stream())
        .filter(operation -> operation.getRequestBody() != null)
        .flatMap(
            operation -> operation.getRequestBody().getContent().getMediaTypes().values().stream())
        .forEach(body -> useInput(body.getSchema(), definitions));
    openApi
        .getComponents()
        .setSchemas(schemas(openApi, definitions, parse(document).getComponents().getSchemas()));
  }

  /**
   * Points a request body, or the items of a list, at the input definition of its message: {@code
   * PetDataInput} is what a client may send, {@code PetData} what the app writes.
   */
  private static void useInput(Schema body, JsonNode definitions) {
    if (body.getItems() != null) {
      useInput(body.getItems(), definitions);
    }
    if (body.getRef() == null) {
      return;
    }
    String name = body.getRef().substring(COMPONENTS.length());
    if (definitions.has(name + "Input")) {
      body.setRef(COMPONENTS + name + "Input");
    } else if (definitions.has(name)) {
      throw new IllegalStateException(
          name + " is a request body: declare (recordbuf.usage) INPUT or BOTH in its .proto");
    }
  }

  /**
   * The schemas the operations refer to, and those they refer to in turn: the generated definition
   * where there is one. Messages that no endpoint uses stay out of the document.
   */
  private static Map<String, Schema> schemas(
      OpenAPI openApi, JsonNode definitions, Map<String, Schema> generated) {
    JsonNode current = MAPPER.readTree(toJson(openApi));
    Map<String, Schema> inferred = openApi.getComponents().getSchemas();
    Map<String, Schema> schemas = new TreeMap<>();
    Deque<String> pending = new ArrayDeque<>(references(current.required("paths")));
    while (!pending.isEmpty()) {
      String name = pending.remove();
      if (!schemas.containsKey(name)) {
        // Not a generated message: SmallRye's own schema stands.
        boolean own = definitions.has(name);
        schemas.put(name, own ? generated.get(name) : inferred.get(name));
        pending.addAll(
            references(own ? definitions.get(name) : current.at("/components/schemas/" + name)));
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

  /** Reads a document into SmallRye's model. */
  private static OpenAPI parse(String document) {
    return withoutScan()
        .withCustomStaticFile(
            () -> new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)))
        .build()
        .model();
  }

  private static String toJson(OpenAPI openApi) {
    return withoutScan().withInitialModel(openApi).build().toJSON();
  }

  /** A builder with no scan and no other source merged in. */
  private static SmallRyeOpenAPI.Builder withoutScan() {
    return SmallRyeOpenAPI.builder()
        .enableModelReader(false)
        .enableStandardStaticFiles(false)
        .enableStandardFilter(false)
        .enableAnnotationScan(false);
  }
}
