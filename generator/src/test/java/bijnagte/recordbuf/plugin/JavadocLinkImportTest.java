package bijnagte.recordbuf.plugin;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * A type whose only use in a file is a Javadoc link keeps its import through Google Java Format,
 * and the file compiles with every lint as an error and doclint on: the import counts as used.
 */
class JavadocLinkImportTest {

  @Test
  void docOnlyLinkKeepsItsImportAndCompiles() throws IOException {
    TypeRef.Named list = (TypeRef.Named) TypeRef.of("java.util.List");
    ClassSpec linker =
        ClassSpec.named("Linker")
            .public_()
            .final_()
            .javadoc(Javadoc.of("Holds no @T0.", list))
            .build();
    String source =
        SourceRenderer.render(
            new JavaFile("p", Javadoc.empty(), linker, new TypeCollector("p")),
            GoogleJavaFormatter.getInstance());

    assertTrue(source.contains("import java.util.List;"), source);
    assertTrue(source.contains("/** Holds no {@link List}. */"), source);
    assertCompiles(source);
  }

  private static void assertCompiles(String source) throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not JRE) is required to compile the rendered source");
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    JavaFileObject unit =
        new SimpleJavaFileObject(
            URI.create("string:///p/Linker.java"), JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    Path out = Files.createTempDirectory("recordbuf-doc-link");
    boolean compiled =
        compiler
            .getTask(
                null,
                null,
                diagnostics,
                List.of("-Werror", "-Xlint:all", "-Xdoclint:all,-missing", "-d", out.toString()),
                null,
                List.of(unit))
            .call();
    assertTrue(
        compiled,
        source
            + "\n"
            + diagnostics.getDiagnostics().stream()
                .map(Diagnostic::toString)
                .collect(Collectors.joining("\n")));
  }
}
