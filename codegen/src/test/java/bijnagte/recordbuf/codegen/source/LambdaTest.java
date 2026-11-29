package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * The {@link Lambda} node: an expression lambda renders {@code params -> expr}, a block lambda
 * renders its {@link Element} body between braces, and both resolve and import the types they
 * reference like any other expression argument.
 */
class LambdaTest {

  private static final String PKG = "bijnagte.recordbuf.codegen.source";
  private static final ResolutionContext CTX = new ResolutionContext(PKG, Set.of());
  private static final TypeRef LIST = TypeRef.of("java.util.List");
  private static final TypeRef ARRAY_LIST = TypeRef.of("java.util.ArrayList");

  private static String render(RecordSpec r) {
    return SourceRenderer.render(new JavaFile(PKG, new Javadoc(""), r, new TypeCollector(PKG)));
  }

  // --- expression body ---

  @Test
  void oneParameterIsBare() {
    Lambda lambda = Lambda.expr("env", RawExpr.of("env.getSource()"));

    assertEquals("env -> env.getSource()", lambda.render(CTX));
  }

  @Test
  void severalParametersAreParenthesized() {
    Lambda lambda = Lambda.expr(List.of("a", "b"), RawExpr.of("a + b"));

    assertEquals("(a, b) -> a + b", lambda.render(CTX));
  }

  @Test
  void noParametersAreAnEmptyPair() {
    Lambda lambda = Lambda.expr(List.of(), RawExpr.of("42"));

    assertEquals("() -> 42", lambda.render(CTX));
  }

  @Test
  void expressionBodyResolvesTypeArguments() {
    Lambda lambda = Lambda.expr("x", RawExpr.of("@0.of(x)", LIST));

    assertEquals("x -> List.of(x)", lambda.render(CTX));
    assertEquals(Set.of(LIST), lambda.referencedTypes());
  }

  // --- block body ---

  @Test
  void blockBodyRendersEachElementBetweenBraces() {
    Lambda lambda =
        Lambda.block(
            "env",
            LocalVar.builder(LIST, "values").assigned("@0.of()", LIST),
            Element.ret("values"));

    assertEquals("env -> {\nList values = List.of();\nreturn values;\n}", lambda.render(CTX));
  }

  @Test
  void blockBodyRendersControlFlow() {
    Lambda lambda =
        Lambda.block(
            "x", If.condition("x == null").body(Element.ret("0")).build(), Element.ret("x.size()"));

    assertEquals("x -> {\nif (x == null) {\nreturn 0;\n}\nreturn x.size();\n}", lambda.render(CTX));
  }

  @Test
  void blockBodyResolvesTypesLikeTheEnclosingFile() {
    ResolutionContext collided = new ResolutionContext(PKG, Set.of("List"));
    Lambda lambda = Lambda.block("x", LocalVar.builder(LIST, "values").assigned("x"));

    assertEquals("x -> {\njava.util.List values = x;\n}", lambda.render(collided));
  }

  @Test
  void blockBodyReportsTheTypesItReferences() {
    Lambda lambda =
        Lambda.block(
            "x",
            LocalVar.builder(LIST, "values").assigned("new @0<>()", ARRAY_LIST),
            Element.throwOf("new @0()", TypeRef.of("java.lang.IllegalStateException")));

    assertEquals(
        Set.of(LIST, ARRAY_LIST, TypeRef.of("java.lang.IllegalStateException")),
        lambda.referencedTypes());
  }

  @Test
  void aLambdaHasOneBodyKind() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new Lambda(List.of("x"), RawExpr.of("x"), List.of(Element.ret("x"))));
  }

  // --- inside a generated file ---

  @Test
  void aLambdaArgumentImportsItsTypesAndCompiles() throws Exception {
    Lambda block =
        Lambda.block(
            "x",
            LocalVar.builder(LIST, "copy").assigned("@0.copyOf(x)", LIST),
            If.condition("copy.isEmpty()").body(Element.ret("null")).build(),
            Element.ret("copy.get(0)"));
    String src =
        render(
            RecordSpec.named("Holder")
                .public_()
                .component(Component.named("int", "value").build())
                .method(
                    Method.named("first")
                        .public_()
                        .returnType(TypeRef.of("java.lang.Object"))
                        .param(LIST, "input")
                        .body(
                            LocalVar.builder(
                                    TypeRef.of(
                                        "java.util.function.Function<java.util.List, java.lang.Object>"),
                                    "pick")
                                .assigned("@0", block),
                            Element.ret("pick.apply(input)"))
                        .build())
                .build());

    assertTrue(src.contains("import java.util.List;"), "the body's types are imported: " + src);
    assertTrue(src.contains("x -> {"), "the block lambda renders: " + src);
    assertCompiles(src, "Holder");
  }

  @Test
  void anExpressionLambdaInsideAnExpressionCompiles() throws Exception {
    String src =
        render(
            RecordSpec.named("Mapper")
                .public_()
                .component(Component.named("int", "value").build())
                .method(
                    Method.named("sizes")
                        .public_()
                        .returnType(TypeRef.of("java.util.List<java.lang.Integer>"))
                        .param(TypeRef.of("java.util.List<java.lang.String>"), "names")
                        .body(
                            Element.ret(
                                "names.stream().map(@0).toList()",
                                Lambda.expr("name", RawExpr.of("name.length()"))))
                        .build())
                .build());

    assertTrue(src.contains("names.stream().map(name -> name.length()).toList()"), src);
    assertCompiles(src, "Mapper");
  }

  private static void assertCompiles(String source, String typeName) throws Exception {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not JRE) is required to run this structural test");
    var diags = new DiagnosticCollector<JavaFileObject>();
    JavaFileObject unit =
        new SimpleJavaFileObject(
            URI.create("string:///b/bijnagte/recordbuf/codegen/source/" + typeName + ".java"),
            JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
          }
        };
    Path out = Files.createTempDirectory("recordbuf-lambda-java");
    boolean ok =
        compiler
            .getTask(null, null, diags, List.of("-d", out.toString()), null, List.of(unit))
            .call();
    assertTrue(
        ok,
        "rendered source must compile:\n"
            + source
            + "\n-- diagnostics --\n"
            + diags.getDiagnostics().stream()
                .map(Diagnostic::toString)
                .collect(Collectors.joining("\n")));
  }
}
