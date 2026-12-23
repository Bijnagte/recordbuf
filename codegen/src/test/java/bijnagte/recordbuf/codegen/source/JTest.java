package bijnagte.recordbuf.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.codegen.ResolutionContext;
import bijnagte.recordbuf.codegen.SourceRenderer;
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
 * The {@link J} facade: each factory builds the node it names, and the statement and expression
 * factories render the Java their templates describe.
 */
class JTest {

  private static final String PKG = "bijnagte.recordbuf.codegen.source.jtest";
  private static final ResolutionContext CTX = new ResolutionContext(PKG, Set.of());
  private static final TypeRef.Named HOLDER = TypeRef.named(PKG, "Holder");
  private static final TypeRef.Named STREAM =
      TypeRef.named("com.google.protobuf", "CodedOutputStream");

  /** Renders {@code body} as the body of {@code void demo(int x, java.util.List<String> items)}. */
  private static String renderBody(Element... body) {
    return renderMethod(TypeRef.Primitive.VOID, body);
  }

  private static String renderMethod(TypeRef returnType, Element... body) {
    RecordSpec r =
        J.record(HOLDER)
            .public_()
            .method(
                J.method("demo")
                    .public_()
                    .returns(returnType)
                    .param(TypeRef.Primitive.INT, "x")
                    .param(TypeRef.named("java.util", "List", TypeRef.STRING), "items")
                    .body(body)
                    .build())
            .build();
    return render(r);
  }

  private static String render(Type top) {
    return SourceRenderer.render(J.javaFile(PKG, top, Set.of()));
  }

  @Test
  void var_renders_a_var_local_with_its_initializer_type_imported() {
    String src = renderBody(J.var("out", "@T0.newInstance(buf)", STREAM));

    assertTrue(src.contains("var out = CodedOutputStream.newInstance(buf);"), src);
    assertTrue(src.contains("import com.google.protobuf.CodedOutputStream;"), src);
  }

  @Test
  void var_with_a_built_initializer_renders_the_expression() {
    assertTrue(renderBody(J.var("n", J.raw("x + 1"))).contains("var n = x + 1;"));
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
  void annotated_local_renders_its_annotation_before_the_type() {
    TypeRef collector = TypeRef.named("p", "Collector");
    String src = renderBody(J.local(collector, "v", "null").annotation(Annotation.NULLABLE));

    assertTrue(src.contains("@Nullable Collector v = null;"), src);
  }

  @Test
  void statement_factories_render_their_templates() {
    String src =
        renderBody(
            J.expr("@N0.add(@S1)", "items", "a"),
            J.expr(J.raw("items.clear()")),
            J.local(TypeRef.Primitive.INT, "size", "@N0.size()", "items"),
            J.local(TypeRef.Primitive.INT, "n", J.raw("x")),
            J.comment("note"),
            J.ret());

    assertTrue(src.contains("items.add(\"a\");"), src);
    assertTrue(src.contains("items.clear();"), src);
    assertTrue(src.contains("int size = items.size();"), src);
    assertTrue(src.contains("int n = x;"), src);
    assertTrue(src.contains("// note"), src);
    assertTrue(src.contains("return;"), src);
  }

  @Test
  void throw_factories_render_a_throw_statement() {
    assertTrue(
        renderBody(J.throwing("new @T0(@S1)", TypeRef.IO_EXCEPTION, "x"))
            .contains("throw new IOException(\"x\");"));
    assertTrue(renderBody(J.throwing(J.raw("e"))).contains("throw e;"));
  }

  @Test
  void leaf_factories_build_their_nodes() {
    assertEquals(new Break(), J.breakLoop());
    assertEquals(new BlankLine(), J.blank());
    assertEquals(new Return(null), J.ret());
    assertEquals(new Comment("note"), J.comment("note"));
    assertEquals(new Return(RawExpr.typed("x")), J.ret(J.raw("x")));
    assertEquals(new Throw(RawExpr.typed("e")), J.throwing(J.raw("e")));
  }

  @Test
  void return_factories_render_a_return_statement() {
    assertTrue(
        renderMethod(TypeRef.STRING, J.ret("@T0.valueOf(@N1)", TypeRef.STRING, "x"))
            .contains("return String.valueOf(x);"));
    assertTrue(renderMethod(TypeRef.Primitive.INT, J.ret(J.raw("x"))).contains("return x;"));
  }

  @Test
  void control_flow_factories_render_their_statements() {
    String src =
        renderBody(
            J.ifThen("x == @L0", 0).body(J.ret()).else_(J.breakLoop()).build(),
            J.ifThen(J.raw("x > 0")).body(J.ret()).build(),
            J.whileLoop("@N0 > 0", "x").body(J.breakLoop()).build(),
            J.forEachVar("_e", "@N0", "items").body(J.ret()).build(),
            J.forEach(TypeRef.STRING, "_s", "items").body(J.ret()).build(),
            J.switchOn("@N0", "x").caseArm(J.caseArm("1", J.ret())).defaultBody(J.ret()).build());

    assertTrue(src.contains("if (x == 0) {\nreturn;\n} else {\nbreak;\n}"), src);
    assertTrue(src.contains("if (x > 0) {\nreturn;\n}"), src);
    assertTrue(src.contains("while (x > 0) {\nbreak;\n}"), src);
    assertTrue(src.contains("for (var _e : items) {\nreturn;\n}"), src);
    assertTrue(src.contains("for (String _s : items) {\nreturn;\n}"), src);
    assertTrue(src.contains("switch (x) {\ncase 1 -> return;\ndefault -> return;\n}"), src);
  }

  @Test
  void case_and_try_factories_build_their_nodes() {
    assertEquals(
        new Case(List.of("1", "2"), List.of(new Return(null))),
        J.caseArm(List.of("1", "2"), J.ret()));
    List<Element> body = List.of(J.expr("x++"));
    List<Element> handler = List.of(J.ret());
    assertEquals(
        new Try(body, TypeRef.IO_EXCEPTION, "e", handler),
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
  void expression_factories_render_their_expressions() {
    assertEquals("in -> in", J.lambda("in", J.raw("in")).render(CTX));
    assertEquals("(a, b) -> a", J.lambda(List.of("a", "b"), J.raw("a")).render(CTX));
    assertEquals("\"a\", b", J.commaList(J.stringLiteral("a"), J.raw("b")).render(CTX));
    assertEquals("\"a\"", J.commaList(List.of(J.stringLiteral("a"))).render(CTX));
    assertEquals(
        "switch (x) {\ncase 1 -> ONE;\n}",
        J.switchExpr("@N0", "x").caseArm("1", J.raw("ONE")).build().render(CTX));
    assertEquals(
        new Lambda(List.of("e"), null, List.of(new Return(null))), J.blockLambda("e", J.ret()));
    assertEquals(
        new Lambda(List.of("a", "b"), null, List.of(new Return(null))),
        J.blockLambda(List.of("a", "b"), List.of(J.ret())));
    assertEquals(new StringLiteral("a\"b"), J.stringLiteral("a\"b"));
    assertEquals(new BinaryLiteral("\0\1"), J.binaryLiteral("\0\1"));
  }

  @Test
  void unchecked_renders_text_the_checked_factory_rejects() {
    assertEquals("x;", J.unchecked("@N0;", "x").render(CTX));
    assertThrows(IllegalArgumentException.class, () -> J.raw("@N0;", "x"));
  }

  @Test
  void annotation_and_doc_factories_build_their_nodes() {
    TypeRef.Named type = TypeRef.named("p", "Ann");
    assertEquals(
        new Annotation(type, List.of(new Arg("a", List.of(new ArgValue.Str("b"))))),
        J.annotation(type, J.arg("a", "b")));
    assertEquals(
        new Annotation(
            TypeRef.of("java.lang.SuppressWarnings"),
            List.of(new Arg(null, List.of(new ArgValue.Str("x"), new ArgValue.Str("y"))))),
        J.suppressWarnings("x", "y"));
    assertThrows(IllegalArgumentException.class, J::suppressWarnings);
    assertEquals(
        new Arg(
            null,
            List.of(
                new ArgValue.Str("s"), new ArgValue.Lit("1"), new ArgValue.Ref(type, ".class"))),
        J.arg(null, J.str("s"), J.lit("1"), J.classLit(type)));
    assertEquals(new ArgValue.Ref(type, ".NON_NULL"), J.constRef(type, "NON_NULL"));
    RawExpr nested = J.unchecked("@@@T0(1)", type);
    assertEquals(new ArgValue.Expr(nested), J.exprValue(nested));
    assertEquals(List.of(type), J.arg(null, J.exprValue(nested)).referencedTypes());
    assertEquals(
        new ArgValue.Array(List.of(new ArgValue.Str("a"), new ArgValue.Lit("1"))),
        J.arrayValue(J.str("a"), J.lit("1")));
    TypeRef.Named inner = TypeRef.named("q", "Inner");
    TypeRef.Named shape = TypeRef.named("q", "Shape");
    Annotation innerAnn = J.annotation(inner, J.arg("kind", J.constRef(shape, "STRING")));
    assertEquals(new ArgValue.Nested(innerAnn), J.annotationValue(innerAnn));
    assertEquals(
        List.of(type, inner, shape),
        J.arg(null, J.arrayValue(J.classLit(type), J.annotationValue(innerAnn))).referencedTypes());
    assertEquals(
        List.of(new Javadoc.Text("Decodes a "), new Javadoc.Link(type), new Javadoc.Text(".")),
        J.doc("Decodes a @T0.", type).segments());
    assertEquals(List.of(new Javadoc.ProtoComment("a */ b")), J.protoComment("a */ b").segments());
    assertEquals(
        Set.of(type), J.javaFile(PKG, J.record(HOLDER).build(), Set.of(type)).externalRefs());
  }

  @Test
  void declaration_verbs_add_their_header_types_and_annotations() {
    TypeRef.Named iface = TypeRef.named("p", "Iface");
    ClassSpec cls = J.classType(HOLDER).implement(iface).extend(iface).deprecated().build();
    assertEquals(List.of(iface), cls.implementsFqns());
    assertEquals(List.of(iface), cls.extendsFqns());
    assertEquals(List.of(Annotation.DEPRECATED), cls.annotations());
    RecordSpec rec = J.record(HOLDER).implement(iface).deprecated().build();
    assertEquals(List.of(iface), rec.implementsFqns());
    assertEquals(List.of(Annotation.DEPRECATED), rec.annotations());
    EnumSpec enm = J.enumType(HOLDER).implement(iface).deprecated().build();
    assertEquals(List.of(iface), enm.implementsFqns());
    assertEquals(List.of(Annotation.DEPRECATED), enm.annotations());
    InterfaceSpec itf = J.interfaceType(HOLDER).permit(iface).deprecated().build();
    assertEquals(List.of(iface), itf.permitsFqns());
    assertEquals(List.of(Annotation.DEPRECATED), itf.annotations());
  }

  @Test
  void member_verbs_build_the_member_nodes() {
    assertEquals(
        List.of(Annotation.OVERRIDE),
        J.method("m").returns(TypeRef.STRING).override().build().annotations());
    assertEquals(TypeRef.STRING, J.method("m").returns(TypeRef.STRING).build().returnType());
    assertEquals(Modifiers.builder().private_().build(), J.constructor().private_().build().mods());
    Component component =
        J.component(TypeRef.STRING, "name").annotation(Annotation.NULLABLE).build();
    assertEquals(List.of(Annotation.NULLABLE), component.annotations());
    assertEquals(Modifiers.none(), component.mods());
    Component field =
        J.field(TypeRef.STRING, "NAME")
            .public_()
            .static_()
            .final_()
            .initializer(J.stringLiteral("n"))
            .deprecated()
            .build();
    assertEquals("public static final", field.mods().render());
    assertEquals(new StringLiteral("n"), field.initializer());
    assertEquals(List.of(Annotation.DEPRECATED), field.annotations());
    EnumConstant constant = J.enumConstant("RED").ctorArgs(J.raw("@L0", 0)).deprecated().build();
    assertEquals(List.of(J.raw("@L0", 0)), constant.ctorArgs());
    assertEquals(List.of(Annotation.DEPRECATED), constant.annotations());
    assertEquals(new StaticBlock(List.of(new Comment("c"))), J.staticBlock(J.comment("c")));
    assertEquals(
        new Param(List.of(Annotation.NULLABLE), TypeRef.STRING, "s"),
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

  @Test
  void a_type_used_only_in_a_static_block_is_imported() {
    TypeRef used = TypeRef.of("java.util.concurrent.ThreadLocalRandom");
    StaticBlock block = J.staticBlock(J.expr("@T0.current()", used));

    for (Type type :
        List.of(
            J.classType(HOLDER).staticBlock(block).build(),
            J.record(HOLDER).staticBlock(block).build(),
            J.enumType(HOLDER).staticBlock(block).build())) {
      String src = render(type);
      assertTrue(src.contains("import java.util.concurrent.ThreadLocalRandom;"), src);
    }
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
