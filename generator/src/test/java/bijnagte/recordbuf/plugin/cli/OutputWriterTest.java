package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OutputWriterTest {

  private static CodeGeneratorResponse.File file(String name, String content) {
    return CodeGeneratorResponse.File.newBuilder().setName(name).setContent(content).build();
  }

  @Test
  void writesFilesCreatingDirectoriesAndOverwritingExisting(@TempDir Path tmp) throws IOException {
    Path out = tmp.resolve("new/out");
    Path existing = CliHarness.write(out.resolve("a/B.java"), "old");
    int n = OutputWriter.write(out, List.of(file("a/B.java", "new"), file("a/C.java", "c")));
    assertEquals(2, n);
    assertEquals("new", Files.readString(existing));
    assertEquals("c", Files.readString(out.resolve("a/C.java")));
  }

  @Test
  void aNameThatEscapesTheOutputDirectoryWritesNothing(@TempDir Path tmp) {
    Path out = tmp.resolve("out");
    var e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                OutputWriter.write(
                    out, List.of(file("ok/A.java", "a"), file("../evil/B.java", "b"))));
    assertTrue(e.getMessage().contains("../evil/B.java"), e.getMessage());
    assertEquals(List.of(), listing(out), "validation happens before any write");
  }

  @Test
  void anAbsoluteNameIsRejected(@TempDir Path tmp) {
    String abs = tmp.resolve("abs.java").toAbsolutePath().toString();
    assertThrows(
        IllegalArgumentException.class,
        () -> OutputWriter.write(tmp.resolve("out"), List.of(file(abs, "x"))));
  }

  private static List<String> listing(Path dir) {
    try {
      return CliHarness.relativeFiles(dir);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
