package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The native-image metadata this module ships registers the message bundles graphql-java reads when
 * it reports an error and the schema resources {@link RecordbufGraphQl} loads; every name it lists
 * must exist, and every resource {@link RecordbufGraphQl} loads must be listed.
 */
class NativeImageMetadataTest {

  private static final String METADATA =
      "META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-graphql/"
          + "reachability-metadata.json";

  @Test
  void everyResourceRecordbufGraphQlLoadsIsRegisteredAndResolves() throws Exception {
    List<String> globs = new ArrayList<>();
    for (JsonNode resource : Objects.requireNonNull(metadata().get("resources"))) {
      globs.add(resource.get("glob").asString());
    }

    List<String> loaded = new ArrayList<>();
    for (Field field : RecordbufGraphQl.class.getDeclaredFields()) {
      if (Modifier.isStatic(field.getModifiers())
          && field.getType() == String.class
          && field.getName().endsWith("_RESOURCE")) {
        field.setAccessible(true);
        loaded.add((String) field.get(null));
      }
    }

    assertEquals(
        List.of("recordbuf/graphql/federation.graphqls", "recordbuf/graphql/scalars.graphqls"),
        loaded.stream().sorted().toList());
    assertEquals(loaded.stream().sorted().toList(), globs.stream().sorted().toList());
    for (String resource : loaded) {
      assertNotNull(getClass().getClassLoader().getResource(resource), resource);
    }
    assertNotNull(RecordbufGraphQl.scalarsSchemaUrl());
    assertNotNull(RecordbufGraphQl.federationSchemaUrl());
  }

  @Test
  void everyRegisteredBundleResolves() throws IOException {
    List<String> names = new ArrayList<>();
    for (JsonNode bundle : Objects.requireNonNull(metadata().get("bundles"))) {
      names.add(bundle.get("name").asString());
    }

    assertEquals(
        List.of(
            "i18n.Execution", "i18n.General", "i18n.Parsing", "i18n.Scalars", "i18n.Validation"),
        names);
    for (String name : names) {
      assertNotNull(ResourceBundle.getBundle(name), name);
    }
  }

  private JsonNode metadata() throws IOException {
    try (InputStream in = getClass().getClassLoader().getResourceAsStream(METADATA)) {
      assertNotNull(in, METADATA);
      return new ObjectMapper().readTree(in);
    }
  }
}
