package bijnagte.recordbuf.fixture.cli;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The recordbuf Gradle plugin must produce exactly what protoc plus the plugin produces. Its
 * test-set Java and resources trees, merged, are compared byte for byte with the tree {@code
 * generateParityReferenceProto} wrote through the real protoc and launcher with the same options.
 */
class GradlePluginParityTest {

  /** Every regular file under each root, by its root-relative path. */
  private static Map<String, Path> files(List<Path> roots) throws IOException {
    Map<String, Path> files = new TreeMap<>();
    for (Path root : roots) {
      try (Stream<Path> walk = Files.walk(root)) {
        for (Path p : walk.filter(Files::isRegularFile).toList()) {
          String name = root.relativize(p).toString().replace('\\', '/');
          assertNull(files.put(name, p), "written to both output trees: " + name);
        }
      }
    }
    return files;
  }

  @Test
  void pluginOutputIsByteIdenticalToProtocPlusPlugin() throws Exception {
    Path expected = Path.of(System.getProperty("recordbuf.cli.expectedDir"));
    Path java = Path.of(System.getProperty("recordbuf.plugin.javaDir"));
    Path resources = Path.of(System.getProperty("recordbuf.plugin.resourcesDir"));

    Map<String, Path> want = files(List.of(expected));
    Map<String, Path> got = files(List.of(java, resources));
    assertFalse(want.isEmpty(), "expected tree is empty: " + expected);
    assertEquals(List.copyOf(want.keySet()), List.copyOf(got.keySet()), "same set of files");
    for (Map.Entry<String, Path> e : want.entrySet()) {
      assertArrayEquals(
          Files.readAllBytes(e.getValue()), Files.readAllBytes(got.get(e.getKey())), e.getKey());
    }
  }
}
