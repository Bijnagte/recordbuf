package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.SourceRenderer;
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
    return SourceRenderer.render(J.javaFile(PKG, r, Set.of()));
  }

  @Test
  void switchExprArmsAndDefaultContributeTheirReferencedTypes() {
    SwitchExpr expr =
        J.switchExpr("@N0", "tag")
            .caseArm("1", J.lambda("x", J.raw("@T0.of(x)", LIST)))
            .defaultArm(J.lambda("x", J.raw("@T0.of()", ARRAY_LIST)))
            .build();

    assertEquals(Set.of(LIST, ARRAY_LIST), expr.referencedTypes());
  }

  @Test
  void switchExprLambdaArmTypeIsImported() {
    RecordSpec rec =
        J.record(TypeRef.named("", "Doc"))
            .public_()
            .method(
                J.method("m")
                    .body(
                        J.local(
                            TypeRef.of("java.lang.Object"),
                            "f",
                            J.switchExpr("@N0", "tag")
                                .caseArm("1", J.lambda("x", J.raw("@T0.of(x)", LIST)))
                                .defaultArm(J.raw("null"))
                                .build()))
                    .build())
            .build();

    assertTrue(render(rec).contains("import java.util.List;"), render(rec));
  }

  // --- expression body ---

  @Test
  void oneParameterIsBare() {
    Lambda lambda = J.lambda("env", J.raw("env.getSource()"));

    assertEquals("env -> env.getSource()", lambda.render(CTX));
  }

  @Test
  void severalParametersAreParenthesized() {
    Lambda lambda = J.lambda(List.of("a", "b"), J.raw("a + b"));

    assertEquals("(a, b) -> a + b", lambda.render(CTX));
  }

  @Test
  void noParametersAreAnEmptyPair() {
    Lambda lambda = J.lambda(List.of(), J.raw("42"));

    assertEquals("() -> 42", lambda.render(CTX));
  }

  @Test
  void expressionBodyResolvesTypeArguments() {
    Lambda lambda = J.lambda("x", J.raw("@T0.of(x)", LIST));

    assertEquals("x -> List.of(x)", lambda.render(CTX));
    assertEquals(Set.of(LIST), lambda.referencedTypes());
  }

  // --- block body ---

  @Test
  void blockBodyRendersEachElementBetweenBraces() {
    Lambda lambda =
        J.blockLambda("env", J.local(LIST, "values", "@T0.of()", LIST), J.ret("values"));

    assertEquals("env -> {\nList values = List.of();\nreturn values;\n}", lambda.render(CTX));
  }

  @Test
  void blockBodyRendersControlFlow() {
    Lambda lambda =
        J.blockLambda("x", J.ifThen("x == null").body(J.ret("0")).build(), J.ret("x.size()"));

    assertEquals("x -> {\nif (x == null) {\nreturn 0;\n}\nreturn x.size();\n}", lambda.render(CTX));
  }

  @Test
  void blockBodyResolvesTypesLikeTheEnclosingFile() {
    ResolutionContext collided = new ResolutionContext(PKG, Set.of("List"));
    Lambda lambda = J.blockLambda("x", J.local(LIST, "values", "x"));

    assertEquals("x -> {\njava.util.List values = x;\n}", lambda.render(collided));
  }

  @Test
  void blockBodyReportsTheTypesItReferences() {
    Lambda lambda =
        J.blockLambda(
            "x",
            J.local(LIST, "values", "new @T0<>()", ARRAY_LIST),
            J.throwing("new @T0()", TypeRef.of("java.lang.IllegalStateException")));

    assertEquals(
        Set.of(LIST, ARRAY_LIST, TypeRef.of("java.lang.IllegalStateException")),
        lambda.referencedTypes());
  }

  @Test
  void aLambdaHasOneBodyKind() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new Lambda(List.of("x"), J.raw("x"), List.of(J.ret("x"))));
  }

  // --- inside a generated file ---

  @Test
  void aLambdaArgumentImportsItsTypesAndCompiles() throws Exception {
    Lambda block =
        J.blockLambda(
            "x",
            J.local(LIST, "copy", "@T0.copyOf(x)", LIST),
            J.ifThen("copy.isEmpty()").body(J.ret("null")).build(),
            J.ret("copy.get(0)"));
    String src =
        render(
            J.record(TypeRef.named("", "Holder"))
                .public_()
                .component(J.component(TypeRef.of("int"), "value").build())
                .method(
                    J.method("first")
                        .public_()
                        .returns(TypeRef.of("java.lang.Object"))
                        .param(LIST, "input")
                        .body(
                            J.local(
                                TypeRef.of(
                                    "java.util.function.Function<java.util.List, java.lang.Object>"),
                                "pick",
                                block),
                            J.ret("pick.apply(input)"))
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
            J.record(TypeRef.named("", "Mapper"))
                .public_()
                .component(J.component(TypeRef.of("int"), "value").build())
                .method(
                    J.method("sizes")
                        .public_()
                        .returns(TypeRef.of("java.util.List<java.lang.Integer>"))
                        .param(TypeRef.of("java.util.List<java.lang.String>"), "names")
                        .body(
                            J.ret(
                                "names.stream().map(@E0).toList()",
                                J.lambda("name", J.raw("name.length()"))))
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
