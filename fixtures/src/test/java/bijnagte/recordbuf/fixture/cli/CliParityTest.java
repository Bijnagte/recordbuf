package bijnagte.recordbuf.fixture.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The standalone CLI must produce exactly what protoc plus the plugin produces. The real fat jar is
 * run as a subprocess (so its bundled protoc and include extraction are exercised too) over the
 * fixtures' test protos with the options the build passes protoc, and its output tree is compared
 * byte for byte with the tree {@code generateParityReferenceProto} wrote through the real protoc
 * and launcher.
 */
class CliParityTest {

  private static List<String> files(Path root) throws IOException {
    try (Stream<Path> walk = Files.walk(root)) {
      return walk.filter(Files::isRegularFile)
          .map(p -> root.relativize(p).toString().replace('\\', '/'))
          .sorted()
          .toList();
    }
  }

  @Test
  void cliOutputIsByteIdenticalToProtocPlusPlugin(@TempDir Path tmp) throws Exception {
    Path jar = Path.of(System.getProperty("recordbuf.cli.jar"));
    Path protos = Path.of(System.getProperty("recordbuf.cli.protoDir"));
    Path expected = Path.of(System.getProperty("recordbuf.cli.expectedDir"));
    Path out = tmp.resolve("out");

    Process p =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Drecordbuf.cache.dir=" + tmp.resolve("cache"),
                "-jar",
                jar.toString(),
                "generate",
                protos.toString(),
                "--out",
                out.toString(),
                "--graphql",
                "--jsonschema",
                "--native-image",
                "--avro-native=false")
            .redirectErrorStream(true)
            .start();
    String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertEquals(true, p.waitFor(5, TimeUnit.MINUTES), "CLI timed out: " + output);
    assertEquals(0, p.exitValue(), output);

    List<String> want = files(expected);
    assertFalse(want.isEmpty(), "expected tree is empty: " + expected);
    assertEquals(want, files(out), "same set of files");
    for (String name : want) {
      assertEquals(
          Files.readString(expected.resolve(name)), Files.readString(out.resolve(name)), name);
    }
  }
}
