package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.SourceRenderer;
import bijnagte.recordbuf.codegen.TypeCollector;
import java.net.URI;
import java.util.List;
import java.util.Set;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

/**
 * The {@link J} facade: {@code J.var} renders a {@code var} local, and each new {@code J} factory
 * or builder verb produces the same output as the older factory or verb it stands beside.
 */
class JTest {

  private static final String PKG = "bijnagte.recordbuf.codegen.source.jtest";
  private static final TypeRef.Named HOLDER = TypeRef.named(PKG, "Holder");
  private static final TypeRef.Named STREAM =
      TypeRef.named("com.google.protobuf", "CodedOutputStream");

  /** Renders {@code body} as the body of {@code void demo(int x, java.util.List<String> items)}. */
  private static String renderBody(Element... body) {
    return renderMethod(TypeRef.Primitive.VOID, body);
  }

  private static String renderMethod(TypeRef returnType, Element... body) {
    RecordSpec r =
        RecordSpec.named(HOLDER)
            .public_()
            .method(
                Method.named("demo")
                    .public_()
                    .returnType(returnType)
                    .param(TypeRef.Primitive.INT, "x")
                    .param(TypeRef.named("java.util", "List", TypeRef.STRING), "items")
                    .body(body)
                    .build())
            .build();
    return render(r);
  }

  private static String render(Type top) {
    return SourceRenderer.render(new JavaFile(PKG, top, new TypeCollector(PKG)));
  }

  @Test
  void var_renders_a_var_local_with_its_initializer_type_imported() {
    String src = renderBody(J.var("out", "@T0.newInstance(buf)", STREAM));

    assertTrue(src.contains("var out = CodedOutputStream.newInstance(buf);"), src);
    assertTrue(src.contains("import com.google.protobuf.CodedOutputStream;"), src);
  }

  @Test
  void var_renders_like_a_var_expression_statement() {
    assertEquals(
        renderBody(Element.expr("var out = @0.newInstance(buf)", STREAM)),
        renderBody(J.var("out", "@T0.newInstance(buf)", STREAM)));
    assertEquals(
        renderBody(Element.expr("var n = @0", RawExpr.of("x + 1"))),
        renderBody(J.var("n", J.raw("x + 1"))));
  }

  @Test
  void var_as_the_only_statement_of_a_switch_arm_renders_a_braced_compilable_arm()
      throws Exception {
    String src =
        renderBody(
            J.switchOn("@N0", "x")
                .caseArm(J.caseArm("1", J.var("y", "@N0 + 1", "x")))
                .defaultBody(J.var("z", "@N0", "x"))
                .build());

    assertTrue(src.contains("case 1 -> {\nvar y = x + 1;\n}"), src);
    assertTrue(src.contains("default -> {\nvar z = x;\n}"), src);
    assertCompiles(src);
  }

  @Test
  void annotated_local_renders_like_the_local_var_builder() {
    TypeRef collector = TypeRef.named("p", "Collector");
    assertEquals(
        renderBody(
            LocalVar.builder(collector, "v").annotation(Annotation.NULLABLE).assigned("null")),
        renderBody(J.local(collector, "v", "null").annotation(Annotation.NULLABLE)));
  }

  @Test
  void statement_factories_render_like_the_element_factories() {
    assertEquals(
        renderBody(Element.expr("@0.add(@1)", "items", new StringLiteral("a"))),
        renderBody(J.expr("@N0.add(@S1)", "items", "a")));
    assertEquals(
        renderBody(Element.expr(RawExpr.of("items.clear()"))),
        renderBody(J.expr(J.raw("items.clear()"))));
    assertEquals(
        renderBody(Element.local(TypeRef.Primitive.INT, "size", "@0.size()", "items")),
        renderBody(J.local(TypeRef.Primitive.INT, "size", "@N0.size()", "items")));
    assertEquals(
        renderBody(LocalVar.builder(TypeRef.Primitive.INT, "n").assigned(RawExpr.of("x"))),
        renderBody(J.local(TypeRef.Primitive.INT, "n", J.raw("x"))));
    assertEquals(renderBody(Element.ret()), renderBody(J.ret()));
    assertEquals(renderBody(Element.comment("note")), renderBody(J.comment("note")));
    assertEquals(
        renderBody(Element.throwOf("new @0(@1)", TypeRef.IO_EXCEPTION, new StringLiteral("x"))),
        renderBody(J.throwing("new @T0(@S1)", TypeRef.IO_EXCEPTION, "x")));
    assertEquals(renderBody(Element.throwOf(RawExpr.of("e"))), renderBody(J.throwing(J.raw("e"))));
    assertEquals(new Break(), J.breakLoop());
    assertEquals(new BlankLine(), J.blank());
  }

  @Test
  void return_factories_render_like_the_element_factories() {
    assertEquals(
        renderMethod(TypeRef.STRING, Element.ret("@0.valueOf(@1)", TypeRef.STRING, "x")),
        renderMethod(TypeRef.STRING, J.ret("@T0.valueOf(@N1)", TypeRef.STRING, "x")));
    assertEquals(
        renderMethod(TypeRef.Primitive.INT, Element.ret(RawExpr.of("x"))),
        renderMethod(TypeRef.Primitive.INT, J.ret(J.raw("x"))));
  }

  @Test
  void control_flow_factories_render_like_the_node_entry_points() {
    assertEquals(
        renderBody(If.condition("x == @0", 0).body(Element.ret()).else_(Element.ret()).build()),
        renderBody(J.ifThen("x == @L0", 0).body(J.ret()).else_(J.ret()).build()));
    assertEquals(
        renderBody(If.condition("x > 0").body(Element.ret()).build()),
        renderBody(J.ifThen(J.raw("x > 0")).body(J.ret()).build()));
    assertEquals(
        renderBody(While.condition("@0 > 0", "x").body(new Break()).build()),
        renderBody(J.whileLoop("@N0 > 0", "x").body(J.breakLoop()).build()));
    assertEquals(
        renderBody(For.enhanced("var _e", "@0", "items").body(Element.ret()).build()),
        renderBody(J.forEachVar("_e", "@N0", "items").body(J.ret()).build()));
    assertEquals(
        renderBody(For.enhanced("String _e", "items").body(Element.ret()).build()),
        renderBody(J.forEach(TypeRef.of("String"), "_e", "items").body(J.ret()).build()));
    assertEquals(
        renderBody(
            Switch.on("@0", "x")
                .caseArm(Case.of("1", Element.ret()))
                .defaultBody(Element.ret())
                .build()),
        renderBody(
            J.switchOn("@N0", "x").caseArm(J.caseArm("1", J.ret())).defaultBody(J.ret()).build()));
    assertEquals(Case.of(List.of("1", "2"), Element.ret()), J.caseArm(List.of("1", "2"), J.ret()));
    List<Element> body = List.of(Element.expr("x++"));
    List<Element> handler = List.of(Element.ret());
    assertEquals(
        Try.of(body, TypeRef.IO_EXCEPTION, "e", handler),
        J.tryCatch(body, TypeRef.IO_EXCEPTION, "e", handler));
  }

  @Test
  void for_each_with_a_type_imports_it() {
    String src =
        renderBody(
            J.forEach(TypeRef.named("java.util", "Map", TypeRef.STRING, TypeRef.STRING), "m", "x")
                .build());

    assertTrue(src.contains("for (Map<String, String> m : x) {"), src);
    assertTrue(src.contains("import java.util.Map;"), src);
  }

  @Test
  void expression_factories_render_like_the_node_factories() {
    assertEquals(
        Lambda.expr("in", RawExpr.of("in")).render(null), J.lambda("in", J.raw("in")).render(null));
    assertEquals(
        Lambda.expr(List.of("a", "b"), RawExpr.of("a")).render(null),
        J.lambda(List.of("a", "b"), J.raw("a")).render(null));
    assertEquals(Lambda.block("e", Element.ret()), J.blockLambda("e", J.ret()));
    assertEquals(
        Lambda.block(List.of("a", "b"), List.of(Element.ret())),
        J.blockLambda(List.of("a", "b"), List.of(J.ret())));
    assertEquals(
        CommaList.of(new StringLiteral("a"), RawExpr.of("b")).render(null),
        J.commaList(J.stringLiteral("a"), J.raw("b")).render(null));
    assertEquals(
        CommaList.of(List.of(new StringLiteral("a"))).render(null),
        J.commaList(List.of(J.stringLiteral("a"))).render(null));
    assertEquals(
        SwitchExpr.on("@0", "x").caseArm("1", RawExpr.of("ONE")).build().render(null),
        J.switchExpr("@N0", "x").caseArm("1", J.raw("ONE")).build().render(null));
    assertEquals(new StringLiteral("a\"b"), J.stringLiteral("a\"b"));
    assertEquals(new BinaryLiteral("\0\1"), J.binaryLiteral("\0\1"));
    assertEquals(RawExpr.unchecked("@N0;", "x"), J.unchecked("@N0;", "x"));
  }

  @Test
  void annotation_and_doc_factories_equal_the_node_factories() {
    TypeRef.Named type = TypeRef.named("p", "Ann");
    assertEquals(Annotation.of(type, Arg.of("a", "b")), J.annotation(type, J.arg("a", "b")));
    assertEquals(Annotation.suppressWarnings("x", "y"), J.suppressWarnings("x", "y"));
    assertEquals(
        Arg.of(null, ArgValue.str("s"), ArgValue.lit("1"), ArgValue.classLit(type)),
        J.arg(null, J.str("s"), J.lit("1"), J.classLit(type)));
    assertEquals(new ArgValue.Ref(type, ".NON_NULL"), J.constRef(type, "NON_NULL"));
    assertEquals(Javadoc.of("Decodes a @T0.", type), J.doc("Decodes a @T0.", type));
    assertEquals(Javadoc.protoComment("a */ b"), J.protoComment("a */ b"));
    assertEquals(
        new JavaFile(PKG, RecordSpec.named(HOLDER).build(), Set.of(type)).toSource(),
        J.javaFile(PKG, J.record(HOLDER).build(), Set.of(type)).toSource());
  }

  @Test
  void declaration_verbs_build_the_same_node_as_the_old_verbs() {
    TypeRef.Named iface = TypeRef.named("p", "Iface");
    assertEquals(
        ClassSpec.named(HOLDER).impl(iface).extend(iface).deprecated(true).build(),
        J.classType(HOLDER).implement(iface).extend(iface).deprecated().build());
    assertEquals(
        RecordSpec.named(HOLDER).impl(iface).deprecated(true).build(),
        J.record(HOLDER).implement(iface).deprecated().build());
    assertEquals(
        EnumSpec.named(HOLDER).impl(iface).deprecated(true).build(),
        J.enumType(HOLDER).implement(iface).deprecated().build());
    assertEquals(
        InterfaceSpec.named(HOLDER).permitsType(iface).deprecated(true).build(),
        J.interfaceType(HOLDER).permit(iface).deprecated().build());
  }

  @Test
  void member_verbs_build_the_same_node_as_the_old_verbs() {
    assertEquals(
        Method.named("m").returnType(TypeRef.STRING).override(true).build(),
        J.method("m").returns(TypeRef.STRING).override().build());
    assertEquals(Constructor.builder().private_().build(), J.constructor().private_().build());
    assertEquals(
        Component.type(TypeRef.STRING, "name").annotation(Annotation.NULLABLE).build(),
        J.component(TypeRef.STRING, "name").annotation(Annotation.NULLABLE).build());
    assertEquals(
        Component.type(TypeRef.STRING, "NAME")
            .public_()
            .static_()
            .final_()
            .initializer(new StringLiteral("n"))
            .deprecated(true)
            .build(),
        J.field(TypeRef.STRING, "NAME")
            .public_()
            .static_()
            .final_()
            .initializer(J.stringLiteral("n"))
            .deprecated()
            .build());
    assertEquals(
        EnumConstant.named("RED").ctorArgs("0").deprecated(true).build(),
        J.enumConstant("RED").ctorArgs("0").deprecated().build());
    assertEquals(StaticBlock.of(Element.comment("c")), J.staticBlock(J.comment("c")));
    assertEquals(
        Param.of(TypeRef.STRING, "s", Annotation.NULLABLE),
        J.param(TypeRef.STRING, "s", Annotation.NULLABLE));
  }

  @Test
  void abstract_method_renders_a_declaration_without_a_body() {
    String src =
        render(
            J.classType(HOLDER)
                .public_()
                .abstract_()
                .method(
                    J.method("size").public_().abstract_().returns(TypeRef.Primitive.INT).build())
                .build());

    assertTrue(src.contains("public abstract int size();"), src);
  }

  private static void assertCompiles(String src) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
    JavaFileObject file =
        new SimpleJavaFileObject(
            URI.create("string:///" + PKG.replace('.', '/') + "/Holder.java"),
            JavaFileObject.Kind.SOURCE) {
          @Override
          public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return src;
          }
        };
    boolean ok =
        compiler
            .getTask(
                null,
                null,
                diags,
                List.of("-d", System.getProperty("java.io.tmpdir") + "/jtest-classes"),
                null,
                List.of(file))
            .call();
    assertTrue(ok, () -> diags.getDiagnostics() + "\n" + src);
  }
}
