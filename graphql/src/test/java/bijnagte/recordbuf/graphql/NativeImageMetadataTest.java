package bijnagte.recordbuf.graphql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The native-image metadata this module ships registers the message bundles graphql-java reads when
 * it reports an error; every name it lists must be a bundle that exists.
 */
class NativeImageMetadataTest {

  private static final String METADATA =
      "META-INF/native-image/io.github.bijnagte.recordbuf/recordbuf-graphql/"
          + "reachability-metadata.json";

  @Test
  void everyRegisteredBundleResolves() throws IOException {
    List<String> names = new ArrayList<>();
    try (InputStream in = getClass().getClassLoader().getResourceAsStream(METADATA)) {
      assertNotNull(in, METADATA);
      JsonNode root = new ObjectMapper().readTree(in);
      for (JsonNode bundle : Objects.requireNonNull(root.get("bundles"))) {
        names.add(bundle.get("name").asString());
      }
    }

    assertEquals(
        List.of(
            "i18n.Execution", "i18n.General", "i18n.Parsing", "i18n.Scalars", "i18n.Validation"),
        names);
    for (String name : names) {
      assertNotNull(ResourceBundle.getBundle(name), name);
    }
  }
}
