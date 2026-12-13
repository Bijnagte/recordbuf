package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The generator ships the JVM arguments it needs, so a build-tool plugin starts it correctly. */
class JvmArgsResourceTest {

  /** The build's {@code gjfJvmArgs}, handed over as a comma-separated system property. */
  private static List<String> gjfJvmArgs() {
    String joined = System.getProperty("recordbuf.test.gjfJvmArgs");
    if (joined == null) {
      throw new IllegalStateException("recordbuf.test.gjfJvmArgs is not set (run through Gradle)");
    }
    return List.of(joined.split(","));
  }

  @Test
  void theResourceListsTheAddExportsArgumentsOnePerLine() throws IOException {
    try (InputStream in =
        JvmArgsResourceTest.class.getResourceAsStream("/META-INF/recordbuf/jvm.args")) {
      assertNotNull(in, "META-INF/recordbuf/jvm.args is on the classpath");
      List<String> lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
      assertEquals(gjfJvmArgs(), lines);
    }
  }
}
