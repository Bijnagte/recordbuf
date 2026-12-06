package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * Builds a <em>pure-Java</em> program through the AST and render it to source, then compile that
 * rendered source with the in-process {@code javac}. The program is a top-level record {@code
 * Sample} that owns a nested {@code enum SampleType}, a {@code private int number} field, its own
 * constructor, and a {@code getNumber} method -- plus two static methods on the record. Every
 * method/constructor/static-block body is a {@link List}&lt;{@link Element}&gt; of statement nodes;
 * the surrounding structure is the AST. So the test is the proof that the typed AST renders
 * compilable Java.
 */
class JavaSourceTest {

  private static final TypeRef SAMPLE = TypeRef.named("", "Sample");
  private static final TypeRef SAMPLE_TYPE = TypeRef.named("", "SampleType");

  /** The nested enum, fully specified as an AST. */
  private static EnumSpec sampleType() {
    return J.enumType(SAMPLE_TYPE)
        .public_()
        .enumConstant(
            J.enumConstant("A").ctorArgs(J.raw("@L0", 0)).build(),
            J.enumConstant("B").ctorArgs(J.raw("@L0", 1)).build())
        .field(J.field(TypeRef.Primitive.INT, "number").private_().build())
        .constructor(
            J.constructor()
                .param(TypeRef.Primitive.INT, "number")
                .body(J.expr("this.number = number"))
                .build())
        .method(
            J.method("getNumber")
                .public_()
                .returns(TypeRef.Primitive.INT)
                .body(J.ret("number"))
                .build())
        .build();
  }

  /** The top-level record, with its nested type + two static methods as body members. */
  private static RecordSpec sample() {
    return J.record(SAMPLE)
        .public_()
        .component(
            J.component(TypeRef.Primitive.INT, "value").build(),
            J.component(TypeRef.BYTES, "items").build(),
            J.component(SAMPLE_TYPE, "type").build())
        .nested(sampleType())
        .method(
            J.method("toByteArray")
                .public_()
                .static_()
                .returns(TypeRef.BYTES)
                .param(SAMPLE, "s")
                .body(J.ret("new byte[0]"))
                .build(),
            J.method("fromBytes")
                .public_()
                .static_()
                .returns(SAMPLE)
                .param(TypeRef.BYTES, "b")
                .body(J.ret("new Sample(0, new byte[0], SampleType.A)"))
                .build())
        .build();
  }

  @Test
  void renders_a_top_level_record_with_a_nested_enum_and_line_bodies() throws Exception {
    String src =
        SourceRenderer.render(J.javaFile("bijnagte.recordbuf.fixture", sample(), Set.of()));

    assertTrue(src.contains("public record Sample("), "record header: " + src);
    assertTrue(src.contains("byte[] items"), "a byte[] component: " + src);
    assertTrue(src.contains("public enum SampleType {"), "nested enum: " + src);
    assertTrue(src.contains("A(0)"), "enum constant with ctor arg: " + src);
    assertTrue(src.contains("private int number;"), "enum field: " + src);
    assertTrue(src.contains("this.number = number;"), "ctor body emitted as lines: " + src);
    assertTrue(src.contains("return number;"), "method body emitted as lines: " + src);
    assertFalse(src.contains("import"), "self-contained, no imports: " + src);

    assertCompiles(src);
  }

  @Test
  void enumConstantCtorArgsRenderAndImportTheirTypes() {
    EnumSpec spec =
        J.enumType(TypeRef.named("", "Color"))
            .public_()
            .enumConstant(
                J.enumConstant("RED")
                    .ctorArgs(J.raw("@T0.of()", TypeRef.of("java.util.List")), J.raw("@S0", "r"))
                    .build())
            .build();

    String src = SourceRenderer.render(J.javaFile("p", spec, Set.of()));

    assertTrue(src.contains("import java.util.List;"), src);
    assertTrue(src.contains("RED(List.of(), \"r\")"), src);
  }

  /**
   * Compile the rendered source to a temp dir (never the current working directory); fail loudly on
   * a missing compiler (a JRE) or any diagnostic. The class output is redirected with {@code -d} so
   * no {@code .class} files land where the test runs.
   */
  private static void assertCompiles(String source) throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not JRE) is required to run this structural test");
    var diags = new DiagnosticCollector<JavaFileObject>();
    JavaFileObject unit =
        new SimpleJavaFileObject(
            URI.create("string:///b/bijnagte/recordbuf/fixture/Sample.java"),
            JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    Path out = Files.createTempDirectory("recordbuf-javac");
    boolean ok =
        compiler
            .getTask(null, null, diags, List.of("-d", out.toString()), null, List.of(unit))
            .call();
    assertTrue(
        ok,
        "rendered source must compile:\n"
            + source
            + "\n-- diagnostics --\n"
            + diags.getDiagnostics());
  }
}
