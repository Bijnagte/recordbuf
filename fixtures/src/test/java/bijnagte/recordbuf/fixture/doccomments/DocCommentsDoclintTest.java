package bijnagte.recordbuf.fixture.doccomments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.doccomments.rec.Documented;
import bijnagte.recordbuf.fixture.golden.GapLedger;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * The {@code doc_comments.proto} message comment holds a comment end, a backslash-u path, an
 * indented {@code @} line and an inline tag opener. The generated record embeds it escaped, so the
 * file compiles (it did not before the escaping) and doclint finds nothing to report.
 */
class DocCommentsDoclintTest {

  /** The generated record's source, under the main source set's recordbuf output. */
  private static Path generatedSource() {
    Path protoDir =
        Path.of(System.getProperty(GapLedger.PROTO_DIR_PROPERTY, GapLedger.DEFAULT_PROTO_DIR));
    return protoDir
        .toAbsolutePath()
        .resolve("../../../build/generated/sources/proto/main/recordbuf")
        .resolve("bijnagte/recordbuf/fixture/doccomments/rec/Documented.java")
        .normalize();
  }

  @Test
  void generatedRecordEmbedsTheCommentEscaped() throws IOException {
    String source = Files.readString(generatedSource(), StandardCharsets.UTF_8);

    assertTrue(source.contains("see a *&#47; b"), source);
    assertTrue(source.contains("C:&#92;users"), source);
    assertTrue(source.contains("&#64;deprecated is text too"), source);
    assertTrue(source.contains("&#123;@link Missing}"), source);
  }

  @Test
  void generatedRecordPassesDoclint() throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not JRE) is required to run doclint");
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    Path out = Files.createTempDirectory("recordbuf-doclint");
    try (StandardJavaFileManager files =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
      List<String> options =
          List.of(
              "-Xdoclint:all,-missing",
              "-Xlint:dep-ann",
              "-proc:none",
              "-classpath",
              System.getProperty("java.class.path"),
              "-d",
              out.toString());
      boolean compiled =
          compiler
              .getTask(
                  null,
                  files,
                  diagnostics,
                  options,
                  null,
                  files.getJavaFileObjects(generatedSource()))
              .call();

      String report =
          diagnostics.getDiagnostics().stream()
              .map(Diagnostic::toString)
              .collect(Collectors.joining("\n"));
      assertTrue(compiled, report);
      assertEquals("", report, "doclint and javac report nothing on the generated record");
    }
  }

  @Test
  void documentedRecordRoundTrips() throws IOException {
    Documented documented = Documented.builder().name("doc").build();

    assertEquals(documented, Documented.DocumentedCodec.decode(documented.toByteArray()));
  }
}
