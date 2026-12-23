package bijnagte.recordbuf.fixture.jsonschema;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every generated {@code jsonschema/<java package path>/<stem>.schema.json} on the test classpath,
 * loaded into one validator, plus the lookup from a generated record class to its schema.
 *
 * <p>A record class maps to the schema file in its package directory whose {@code $defs} holds the
 * class's nested name ({@code Outer$Inner} is {@code Outer.Inner}). The Java package plus the type
 * name is unique in a request, so the file stem is not needed.
 */
final class JsonSchemaRegistry {

  /** The metaschema of the version the bridge emits by default. */
  static final String METASCHEMA = "https://json-schema.org/draft/2020-12/schema";

  private static final String ROOT = "jsonschema";
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private static final JsonSchemaRegistry INSTANCE = new JsonSchemaRegistry();

  /**
   * Classpath-relative schema path (for example {@code jsonschema/a/b/x.schema.json}) to its tree.
   */
  private final Map<String, JsonNode> documents = new LinkedHashMap<>();

  private final SchemaRegistry validator =
      SchemaRegistry.withDefaultDialect(
          SpecificationVersion.DRAFT_2020_12,
          builder ->
              builder.schemaRegistryConfig(
                  SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

  private JsonSchemaRegistry() {
    try {
      Enumeration<URL> roots = JsonSchemaRegistry.class.getClassLoader().getResources(ROOT);
      for (URL root : Collections.list(roots)) {
        Path dir = Paths.get(toUri(root));
        try (Stream<Path> files = Files.walk(dir)) {
          for (Path file : files.filter(p -> p.toString().endsWith(".schema.json")).toList()) {
            String relative = ROOT + "/" + dir.relativize(file).toString().replace('\\', '/');
            try (InputStream in = Files.newInputStream(file)) {
              documents.put(relative, MAPPER.readTree(in));
            }
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static JsonSchemaRegistry instance() {
    return INSTANCE;
  }

  private static URI toUri(URL url) {
    try {
      return url.toURI();
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The classpath-relative paths of every schema file, in a stable order. */
  List<String> paths() {
    return List.copyOf(documents.keySet());
  }

  /** The parsed schema document at {@code path}. */
  JsonNode document(String path) {
    JsonNode node = documents.get(path);
    if (node == null) {
      throw new IllegalArgumentException("no schema " + path);
    }
    return node;
  }

  /** The whole-document schema at {@code path}, with its relative references resolvable. */
  Schema file(String path) {
    return validator.getSchema(SchemaLocation.of("classpath:" + path));
  }

  /** The metaschema, the schema every generated schema must satisfy. */
  Schema metaschema() {
    return validator.getSchema(SchemaLocation.of(METASCHEMA));
  }

  /**
   * The schema of the message or enum a generated record class stands for.
   *
   * @throws IllegalStateException when no schema, or more than one, names the class
   */
  Schema forRecord(Class<?> recordType) {
    String pkg = recordType.getPackageName();
    String dir = ROOT + "/" + pkg.replace('.', '/') + "/";
    String name = recordType.getName().substring(pkg.length() + 1).replace('$', '.');
    // A definition has the proto name, which may start with a lower-case letter.
    String protoName = Character.toLowerCase(name.charAt(0)) + name.substring(1);
    List<String> found = new ArrayList<>();
    for (Map.Entry<String, JsonNode> entry : documents.entrySet()) {
      String path = entry.getKey();
      boolean sameDirectory = path.startsWith(dir) && path.indexOf('/', dir.length()) < 0;
      for (String definition : List.of(name, protoName)) {
        if (sameDirectory && entry.getValue().path("$defs").has(definition)) {
          found.add("classpath:" + path + "#/$defs/" + definition);
        }
      }
    }
    if (found.size() != 1) {
      throw new IllegalStateException(
          "expected exactly one schema holding " + name + " under " + dir + " but found " + found);
    }
    return validator.getSchema(SchemaLocation.of(found.get(0)));
  }

  /** The validation messages for {@code json}, one per error, each prefixed by its location. */
  static List<String> errors(Schema schema, String json) {
    List<Error> errors = schema.validate(MAPPER.readTree(json));
    return errors.stream().map(e -> e.getInstanceLocation() + ": " + e.getMessage()).toList();
  }
}
