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
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The {@code doc_comments.proto} comments hold a comment end, a backslash-u path, a valid unicode
 * escape of a comment end, an indented {@code @} line and an inline tag opener, on a message, an
 * enum and its value, and a service and its rpc. The generated sources embed them escaped, so every
 * file compiles (they did not before the escaping) and doclint finds no error or warning.
 */
class DocCommentsDoclintTest {

  /** The generated package directory, under the main source set's recordbuf output. */
  private static Path generatedPackageDir() {
    String generatedMainJavaDir = System.getProperty("recordbuf.fixtures.generatedMainJavaDir");
    if (generatedMainJavaDir != null) {
      return Path.of(generatedMainJavaDir)
          .toAbsolutePath()
          .resolve("bijnagte/recordbuf/fixture/doccomments/rec")
          .normalize();
    }
    Path protoDir =
        Path.of(System.getProperty(GapLedger.PROTO_DIR_PROPERTY, GapLedger.DEFAULT_PROTO_DIR));
    return protoDir
        .toAbsolutePath()
        .resolve("../../../build/generated/sources/recordbuf/main/java")
        .resolve("bijnagte/recordbuf/fixture/doccomments/rec")
        .normalize();
  }

  private static Path generatedSource(String fileName) {
    return generatedPackageDir().resolve(fileName);
  }

  private static void assertEscaped(String source) {
    assertTrue(source.contains("see a *&#47; b"), source);
    assertTrue(source.contains("C:&#92;users"), source);
    assertTrue(source.contains("&#92;u002A/"), source);
    assertTrue(source.contains("&#64;deprecated is text too"), source);
    assertTrue(source.contains("&#123;@link Missing}"), source);
  }

  @Test
  void generatedRecordEmbedsTheCommentEscaped() throws IOException {
    assertEscaped(Files.readString(generatedSource("Documented.java"), StandardCharsets.UTF_8));
  }

  @Test
  void generatedEnumEmbedsTheCommentsEscaped() throws IOException {
    assertEscaped(Files.readString(generatedSource("Shade.java"), StandardCharsets.UTF_8));
  }

  @Test
  void generatedGrpcStubsEmbedTheCommentsEscaped() throws IOException {
    assertEscaped(
        Files.readString(generatedSource("DocumentedServiceGrpc.java"), StandardCharsets.UTF_8));
  }

  @Test
  void everyGeneratedFileOfThePackagePassesDoclint(@TempDir Path out) throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not JRE) is required to run doclint");
    List<Path> sources;
    try (Stream<Path> tree = Files.list(generatedPackageDir())) {
      sources = tree.filter(path -> path.toString().endsWith(".java")).sorted().toList();
    }
    assertTrue(sources.size() >= 4, "the package's generated files: " + sources);
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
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
                  files.getJavaFileObjectsFromPaths(sources))
              .call();

      // javac notes (deprecation, unchecked) are not findings; an error or warning is.
      String report =
          diagnostics.getDiagnostics().stream()
              .filter(
                  d -> d.getKind() != Diagnostic.Kind.NOTE && d.getKind() != Diagnostic.Kind.OTHER)
              .map(Diagnostic::toString)
              .collect(Collectors.joining("\n"));
      assertTrue(compiled, report);
      assertEquals("", report, "doclint and javac report no error or warning on the package");
    }
  }

  @Test
  void documentedRecordRoundTrips() throws IOException {
    Documented documented = Documented.builder().name("doc").build();

    assertEquals(documented, Documented.DocumentedCodec.decode(documented.toByteArray()));
  }
}
