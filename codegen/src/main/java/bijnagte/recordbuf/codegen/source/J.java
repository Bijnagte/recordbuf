package bijnagte.recordbuf.codegen.source;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The facade of the source DSL: one static factory for every node, so {@code J.} lists the whole
 * DSL. Each factory delegates to the node it names. Templates passed here are typed templates
 * ({@link RawExpr#typed}): an argument must match its
 * {@code @T}/{@code @N}/{@code @S}/{@code @L}/{@code @E} slot, and the text may not hold statement
 * syntax, which has its own node. {@link #unchecked} is the single escape from the text check.
 *
 * <pre>{@code
 * J.method("encode").public_().static_()
 *     .param(J.param(messageType, "value"))
 *     .returns(TypeRef.BYTES)
 *     .body(
 *         J.var("out", "@T0.newInstance(buf)", codedOutputStream),
 *         J.ret("out.toByteArray()"))
 *     .build();
 * }</pre>
 *
 * <p>{@link TypeRef} is a value rather than a node, so types are built with {@link TypeRef#of} and
 * {@link TypeRef#named}, not here.
 */
public final class J {

  private static final TypeRef SUPPRESS_WARNINGS = TypeRef.of("java.lang.SuppressWarnings");

  private J() {}

  // ---- declarations ----------------------------------------------------------------------------

  /**
   * A class declaration ({@code class} is a keyword, hence the name).
   *
   * <pre>{@code J.classType(codecType).public_().static_().final_().build()}</pre>
   *
   * @param name the declared type
   * @return a class builder
   */
  public static ClassSpec.Builder classType(TypeRef name) {
    return ClassSpec.named(name);
  }

  /**
   * A record declaration.
   *
   * <pre>{@code J.record(petType).public_().component(nameComponent).build()}</pre>
   *
   * @param name the declared type
   * @return a record builder
   */
  public static RecordSpec.Builder record(TypeRef name) {
    return RecordSpec.named(name);
  }

  /**
   * An enum declaration.
   *
   * <pre>{@code J.enumType(colorType).public_().enumConstant(J.enumConstant("RED").build())}</pre>
   *
   * @param name the declared type
   * @return an enum builder
   */
  public static EnumSpec.Builder enumType(TypeRef name) {
    return EnumSpec.named(name);
  }

  /**
   * An interface declaration.
   *
   * <pre>{@code J.interfaceType(oneofType).public_().sealed_().permit(memberType)}</pre>
   *
   * @param name the declared type
   * @return an interface builder
   */
  public static InterfaceSpec.Builder interfaceType(TypeRef name) {
    return InterfaceSpec.named(name);
  }

  // ---- members ---------------------------------------------------------------------------------

  /**
   * A method.
   *
   * <pre>{@code J.method("size").public_().returns(TypeRef.Primitive.INT).body(J.ret("n"))}</pre>
   *
   * @param name the method name
   * @return a method builder
   */
  public static Method.Builder method(String name) {
    return Method.named(name);
  }

  /**
   * A constructor; the renderer supplies the enclosing type's name.
   *
   * <pre>{@code J.constructor().private_().build()}</pre>
   *
   * @return a constructor builder
   */
  public static Constructor.Builder constructor() {
    return Constructor.builder();
  }

  /**
   * A record component, which takes annotations and Javadoc but no modifiers.
   *
   * <pre>{@code J.component(TypeRef.STRING, "name").annotation(Annotation.NULLABLE).build()}</pre>
   *
   * @param type the component type
   * @param name the component name
   * @return a record-component builder
   */
  public static Component.RecordComponentBuilder component(TypeRef type, String name) {
    return new Component.RecordComponentBuilder(type, name);
  }

  /**
   * A field of a class, record or enum body.
   *
   * <pre>{@code J.field(TypeRef.Primitive.INT, "number").private_().final_().build()}</pre>
   *
   * @param type the field type
   * @param name the field name
   * @return a field builder
   */
  public static Component.FieldBuilder field(TypeRef type, String name) {
    return new Component.FieldBuilder(type, name);
  }

  /**
   * An enum constant.
   *
   * <pre>{@code J.enumConstant("RED").ctorArgs(J.raw("@L0", 0)).build()}</pre>
   *
   * @param name the constant name
   * @return an enum-constant builder
   */
  public static EnumConstant.Builder enumConstant(String name) {
    return EnumConstant.named(name);
  }

  /**
   * A {@code static { ... }} initializer block.
   *
   * <pre>{@code J.staticBlock(J.expr("@N0.put(1, ONE)", "BY_NUMBER"))}</pre>
   *
   * @param body the block's statements
   * @return the block
   */
  public static StaticBlock staticBlock(Element... body) {
    return StaticBlock.of(body);
  }

  /**
   * A method or constructor parameter.
   *
   * <pre>{@code J.param(messageType, "value", Annotation.NULLABLE)}</pre>
   *
   * @param type the parameter type
   * @param name the parameter name
   * @param annotations the parameter's annotations, rendered before its type
   * @return the parameter
   */
  public static Param param(TypeRef type, String name, Annotation... annotations) {
    return Param.of(type, name, annotations);
  }

  // ---- statements ------------------------------------------------------------------------------

  /**
   * An expression statement, {@code expr;}.
   *
   * <pre>{@code J.expr("@N0.add(@E1)", "items", value)}</pre>
   *
   * @param template a typed template
   * @param args the template arguments
   * @return the statement
   */
  public static ExprStatement expr(String template, Object... args) {
    return new ExprStatement(RawExpr.typed(template, args));
  }

  /**
   * An expression statement over a built expression.
   *
   * <pre>{@code J.expr(J.raw("@N0.clear()", "items"))}</pre>
   *
   * @param expr the expression
   * @return the statement
   */
  public static ExprStatement expr(RawExpr expr) {
    return new ExprStatement(expr);
  }

  /**
   * A typed local variable with an initializer, {@code Type name = init;}.
   *
   * <pre>{@code J.local(TypeRef.Primitive.INT, "size", "@N0.size()", "values")}</pre>
   *
   * @param type the declared type
   * @param name the local's name
   * @param template the initializer, a typed template
   * @param args the template arguments
   * @return the declaration
   */
  public static LocalVar local(TypeRef type, String name, String template, Object... args) {
    return new LocalVar(List.of(), type, name, RawExpr.typed(template, args));
  }

  /**
   * A typed local variable with a built initializer, such as a {@link SwitchExpr}.
   *
   * <pre>{@code J.local(memberType, "member", J.switchExpr("@N0", "tag").build())}</pre>
   *
   * @param type the declared type
   * @param name the local's name
   * @param init the initializer
   * @return the declaration
   */
  public static LocalVar local(TypeRef type, String name, Formattable init) {
    return new LocalVar(List.of(), type, name, init);
  }

  /**
   * A {@code var} local variable, {@code var name = init;}.
   *
   * <pre>{@code J.var("out", "@T0.newInstance(buf)", codedOutputStream)}</pre>
   *
   * @param name the local's name
   * @param template the initializer, a typed template
   * @param args the template arguments
   * @return the declaration
   */
  public static LocalVar var(String name, String template, Object... args) {
    return new LocalVar(List.of(), null, name, RawExpr.typed(template, args));
  }

  /**
   * A {@code var} local variable with a built initializer.
   *
   * <pre>{@code J.var("read", J.lambda("in", J.raw("in.readInt32()")))}</pre>
   *
   * @param name the local's name
   * @param init the initializer
   * @return the declaration
   */
  public static LocalVar var(String name, Formattable init) {
    return new LocalVar(List.of(), null, name, init);
  }

  /**
   * A bare {@code return;}.
   *
   * <pre>{@code J.ret()}</pre>
   *
   * @return the statement
   */
  public static Return ret() {
    return new Return(null);
  }

  /**
   * A {@code return expr;} statement.
   *
   * <pre>{@code J.ret("@T0.of(@N1)", listType, "items")}</pre>
   *
   * @param template the returned value, a typed template
   * @param args the template arguments
   * @return the statement
   */
  public static Return ret(String template, Object... args) {
    return new Return(RawExpr.typed(template, args));
  }

  /**
   * A {@code return expr;} statement over a built expression.
   *
   * <pre>{@code J.ret(J.raw("@N0", "value"))}</pre>
   *
   * @param expr the returned value
   * @return the statement
   */
  public static Return ret(RawExpr expr) {
    return new Return(expr);
  }

  /**
   * A {@code throw expr;} statement.
   *
   * <pre>{@code J.throwing("new @T0(@S1)", exceptionType, "unknown tag")}</pre>
   *
   * @param template the thrown value, a typed template
   * @param args the template arguments
   * @return the statement
   */
  public static Throw throwing(String template, Object... args) {
    return new Throw(RawExpr.typed(template, args));
  }

  /**
   * A {@code throw expr;} statement over a built expression.
   *
   * <pre>{@code J.throwing(J.raw("@N0", "failure"))}</pre>
   *
   * @param expr the thrown value
   * @return the statement
   */
  public static Throw throwing(RawExpr expr) {
    return new Throw(expr);
  }

  /**
   * An {@code if} statement; {@code elseIf} and {@code else_} chain on the builder.
   *
   * <pre>{@code J.ifThen("@N0 == null", "value").body(J.ret()).build()}</pre>
   *
   * @param template the condition, a typed template
   * @param args the template arguments
   * @return an if builder
   */
  public static If.Builder ifThen(String template, Object... args) {
    return new If.Builder(RawExpr.typed(template, args));
  }

  /**
   * An {@code if} statement over a built condition.
   *
   * <pre>{@code J.ifThen(J.raw("@N0 != 0", "tag")).body(J.breakLoop()).build()}</pre>
   *
   * @param condition the condition
   * @return an if builder
   */
  public static If.Builder ifThen(RawExpr condition) {
    return new If.Builder(condition);
  }

  /**
   * A {@code while} loop.
   *
   * <pre>{@code J.whileLoop("!@N0.isAtEnd()", "in").body(J.expr("read(in)")).build()}</pre>
   *
   * @param template the loop condition, a typed template
   * @param args the template arguments
   * @return a while builder
   */
  public static While.Builder whileLoop(String template, Object... args) {
    return new While.Builder(RawExpr.typed(template, args));
  }

  /**
   * A for-each loop over a typed loop variable, {@code for (Type name : iterable)}.
   *
   * <pre>{@code J.forEach(TypeRef.Primitive.INT, "_x", "@N0", "values").body(...).build()}</pre>
   *
   * @param type the loop variable's type
   * @param name the loop variable's name
   * @param template the iterable, a typed template
   * @param args the template arguments
   * @return a for builder
   */
  public static For.Builder forEach(TypeRef type, String name, String template, Object... args) {
    return new For.Builder(type, name, RawExpr.typed(template, args));
  }

  /**
   * A for-each loop over a {@code var} loop variable, {@code for (var name : iterable)}.
   *
   * <pre>{@code J.forEachVar("_m", "@N0", "messages").body(...).build()}</pre>
   *
   * @param name the loop variable's name
   * @param template the iterable, a typed template
   * @param args the template arguments
   * @return a for builder
   */
  public static For.Builder forEachVar(String name, String template, Object... args) {
    return new For.Builder(null, name, RawExpr.typed(template, args));
  }

  /**
   * An arrow-form {@code switch} statement.
   *
   * <pre>{@code J.switchOn("@N0", "tag").caseArm(J.caseArm("0", J.ret())).build()}</pre>
   *
   * @param template the subject, a typed template
   * @param args the template arguments
   * @return a switch builder
   */
  public static Switch.Builder switchOn(String template, Object... args) {
    return new Switch.Builder(RawExpr.typed(template, args));
  }

  /**
   * One {@code case pattern -> body} arm of a {@code switch} statement. The pattern is source text
   * as written, such as a constant or a type pattern.
   *
   * <pre>{@code J.caseArm("10", J.expr("@N0 = in.readInt32()", "id"))}</pre>
   *
   * @param pattern the case label
   * @param body the arm's statements
   * @return the arm
   */
  public static Case caseArm(String pattern, Element... body) {
    return Case.of(pattern, body);
  }

  /**
   * One {@code case p1, p2 -> body} arm with several labels.
   *
   * <pre>{@code J.caseArm(List.of("8", "10"), J.breakLoop())}</pre>
   *
   * @param patterns the case labels
   * @param body the arm's statements
   * @return the arm
   */
  public static Case caseArm(List<String> patterns, Element... body) {
    return Case.of(patterns, body);
  }

  /**
   * A {@code try} statement with one {@code catch} clause.
   *
   * <pre>{@code J.tryCatch(List.of(J.expr("run()")), exceptionType, "e", List.of(J.ret()))}</pre>
   *
   * @param body the guarded statements
   * @param catchType the caught exception type
   * @param name the exception variable's name
   * @param handler the catch clause's statements
   * @return the statement
   */
  public static Try tryCatch(
      List<Element> body, TypeRef catchType, String name, List<Element> handler) {
    return new Try(body, catchType, name, handler);
  }

  /**
   * A line comment, {@code // text}.
   *
   * <pre>{@code J.comment("unknown fields are kept")}</pre>
   *
   * @param text the comment text, rendered as given
   * @return the comment
   */
  public static Comment comment(String text) {
    return new Comment(text);
  }

  /**
   * An empty body line.
   *
   * <pre>{@code J.blank()}</pre>
   *
   * @return the blank line
   */
  public static BlankLine blank() {
    return new BlankLine();
  }

  /**
   * A {@code break;} statement.
   *
   * <pre>{@code J.breakLoop()}</pre>
   *
   * @return the statement
   */
  public static Break breakLoop() {
    return new Break();
  }

  // ---- expressions -----------------------------------------------------------------------------

  /**
   * A value-position expression from a typed template.
   *
   * <pre>{@code J.raw("@T0.decode(@N1)", codecType, "bytes")}</pre>
   *
   * @param template a typed template
   * @param args the template arguments
   * @return the expression
   */
  public static RawExpr raw(String template, Object... args) {
    return RawExpr.typed(template, args);
  }

  /**
   * A one-parameter lambda with an expression body, {@code param -> expression}.
   *
   * <pre>{@code J.lambda("in", J.raw("in.readInt32()"))}</pre>
   *
   * @param param the parameter name
   * @param expression the body
   * @return the lambda
   */
  public static Lambda lambda(String param, Formattable expression) {
    return Lambda.expr(param, expression);
  }

  /**
   * A lambda with an expression body and any number of parameters.
   *
   * <pre>{@code J.lambda(List.of("a", "b"), J.raw("a + b"))}</pre>
   *
   * @param params the parameter names
   * @param expression the body
   * @return the lambda
   */
  public static Lambda lambda(List<String> params, Formattable expression) {
    return Lambda.expr(params, expression);
  }

  /**
   * A one-parameter lambda with a block body, {@code param -> { body }}.
   *
   * <pre>{@code J.blockLambda("env", J.ret("@N0.getSource()", "env"))}</pre>
   *
   * @param param the parameter name
   * @param body the block's statements
   * @return the lambda
   */
  public static Lambda blockLambda(String param, Element... body) {
    return Lambda.block(param, body);
  }

  /**
   * A lambda with a block body and any number of parameters.
   *
   * <pre>{@code J.blockLambda(List.of("a", "b"), List.of(J.ret("a + b")))}</pre>
   *
   * @param params the parameter names
   * @param body the block's statements
   * @return the lambda
   */
  public static Lambda blockLambda(List<String> params, List<Element> body) {
    return Lambda.block(params, body);
  }

  /**
   * A comma-separated list of expressions, for passing a variable-length argument list as one
   * {@code @E} argument.
   *
   * <pre>{@code J.commaList(J.stringLiteral("a"), J.raw("@N0", "b"))}</pre>
   *
   * @param elements the expressions, in order
   * @return the list
   */
  public static CommaList commaList(Formattable... elements) {
    return new CommaList(List.of(elements));
  }

  /**
   * A comma-separated list of expressions from a list.
   *
   * <pre>{@code J.commaList(names.stream().map(J::stringLiteral).toList())}</pre>
   *
   * @param elements the expressions, in order
   * @return the list
   */
  public static CommaList commaList(List<? extends Formattable> elements) {
    return new CommaList(List.copyOf(elements));
  }

  /**
   * A {@code switch} expression, usable as an initializer or an {@code @E} argument.
   *
   * <pre>{@code J.switchExpr("@N0", "tag").caseArm("1", J.raw("ONE")).build()}</pre>
   *
   * @param template the subject, a typed template
   * @param args the template arguments
   * @return a switch-expression builder
   */
  public static SwitchExpr.Builder switchExpr(String template, Object... args) {
    return new SwitchExpr.Builder(RawExpr.typed(template, args));
  }

  /**
   * An escaped Java string literal.
   *
   * <pre>{@code J.stringLiteral("pkg.Greeter")}</pre>
   *
   * @param value the unescaped text
   * @return the literal
   */
  public static StringLiteral stringLiteral(String value) {
    return new StringLiteral(value);
  }

  /**
   * A string constant holding binary data, one ISO-8859-1 character per byte.
   *
   * <pre>{@code J.binaryLiteral(descriptorBytes)}</pre>
   *
   * @param latin1 the data
   * @return the literal
   */
  public static BinaryLiteral binaryLiteral(String latin1) {
    return new BinaryLiteral(latin1);
  }

  // ---- annotations -----------------------------------------------------------------------------

  /**
   * An annotation; the constants on {@link Annotation} cover the common markers.
   *
   * <pre>{@code J.annotation(jsonPropertyType, J.arg(null, "name"))}</pre>
   *
   * @param type the annotation type
   * @param args the annotation's arguments
   * @return the annotation
   */
  public static Annotation annotation(TypeRef type, Arg... args) {
    return Annotation.of(type, args);
  }

  /**
   * A {@code @SuppressWarnings} annotation over the given names.
   *
   * <pre>{@code J.suppressWarnings("unchecked", "rawtypes")}</pre>
   *
   * @param names the warning names
   * @return the annotation
   * @throws IllegalArgumentException if no name is given
   */
  public static Annotation suppressWarnings(String... names) {
    if (names.length == 0) {
      throw new IllegalArgumentException("suppressWarnings needs at least one warning name");
    }
    return new Annotation(SUPPRESS_WARNINGS, List.of(Arg.of(null, names)));
  }

  /**
   * An annotation argument; a {@code null} or {@code "value"} name renders positionally.
   *
   * <pre>{@code J.arg("using", J.classLit(serializerType))}</pre>
   *
   * @param name the argument name, or {@code null}
   * @param values the argument's values; several render as an array initializer
   * @return the argument
   */
  public static Arg arg(@Nullable String name, ArgValue... values) {
    return Arg.of(name, values);
  }

  /**
   * An annotation argument whose values are string literals.
   *
   * <pre>{@code J.arg(null, "unchecked")}</pre>
   *
   * @param name the argument name, or {@code null}
   * @param values the literal texts
   * @return the argument
   */
  public static Arg arg(@Nullable String name, String... values) {
    return Arg.of(name, values);
  }

  /**
   * A string-literal annotation value.
   *
   * <pre>{@code J.str("all")}</pre>
   *
   * @param text the literal text, rendered quoted and escaped
   * @return the value
   */
  public static ArgValue.Str str(String text) {
    return new ArgValue.Str(text);
  }

  /**
   * A verbatim annotation value, such as a number.
   *
   * <pre>{@code J.lit("32")}</pre>
   *
   * @param text the literal source text, rendered as given
   * @return the value
   */
  public static ArgValue.Lit lit(String text) {
    return new ArgValue.Lit(text);
  }

  /**
   * A class-literal annotation value, {@code Type.class}.
   *
   * <pre>{@code J.classLit(serializerType)}</pre>
   *
   * @param type the type
   * @return the value
   */
  public static ArgValue.Ref classLit(TypeRef type) {
    return new ArgValue.Ref(type, ".class");
  }

  /**
   * A constant-reference annotation value, {@code Type.CONSTANT}, such as an enum constant.
   *
   * <pre>{@code J.constRef(nullsType, "AS_EMPTY")}</pre>
   *
   * @param type the type that declares the constant
   * @param constant the constant's name
   * @return the value
   */
  public static ArgValue.Ref constRef(TypeRef type, String constant) {
    return new ArgValue.Ref(type, "." + constant);
  }

  /**
   * An annotation value written by an expression, for text that mixes verbatim source with type
   * references, such as a nested annotation. The expression's types are imported like any other.
   *
   * <pre>{@code J.arg("fields", J.exprValue(J.unchecked("@@@T0(@S1)", fieldSet, "id")))}</pre>
   *
   * @param expr the value's expression
   * @return the value
   */
  public static ArgValue.Expr exprValue(Formattable expr) {
    return new ArgValue.Expr(expr);
  }

  /**
   * An array annotation value, always braced: {@code {"a", "b"}}, or {@code {}} when empty. An
   * element may not itself be an array.
   *
   * <pre>{@code J.arg("names", J.arrayValue(J.str("a"), J.str("b")))}</pre>
   *
   * @param values the elements, in order
   * @return the value
   * @throws IllegalArgumentException if an element is an array
   */
  public static ArgValue.Array arrayValue(ArgValue... values) {
    return new ArgValue.Array(List.of(values));
  }

  /**
   * A nested-annotation value, rendered like a top-level annotation; its types are imported.
   *
   * <pre>{@code J.arg("fields", J.annotationValue(J.annotation(fieldSetType, J.arg(null, "id"))))}
   * </pre>
   *
   * @param annotation the nested annotation
   * @return the value
   */
  public static ArgValue.Nested annotationValue(Annotation annotation) {
    return new ArgValue.Nested(annotation);
  }

  // ---- docs ------------------------------------------------------------------------------------

  /**
   * A Javadoc from a typed doc template; {@code sentence}, {@code paragraph} and {@code blockTag}
   * extend it.
   *
   * <pre>{@code J.doc("Decodes a @T0.", messageType).sentence("Unknown fields are kept.")}</pre>
   *
   * @param template a doc template
   * @param args the template arguments
   * @return the doc
   */
  public static Javadoc doc(String template, Object... args) {
    return Javadoc.of(template, args);
  }

  /**
   * A Javadoc holding a {@code .proto} comment, always escaped.
   *
   * <pre>{@code J.protoComment(field.comment())}</pre>
   *
   * @param text the comment as protoc reports it
   * @return the doc
   */
  public static Javadoc protoComment(String text) {
    return Javadoc.protoComment(text);
  }

  // ---- escape ----------------------------------------------------------------------------------

  /**
   * A typed-template expression whose text is not checked for statement syntax: the single escape
   * for text no node expresses. Argument kinds are still checked. Each call site states why it
   * needs the escape.
   *
   * <pre>{@code J.unchecked("new @T0[] {}", elementType)}</pre>
   *
   * @param template a typed template
   * @param args the template arguments
   * @return the expression
   */
  public static RawExpr unchecked(String template, Object... args) {
    return RawExpr.unchecked(template, args);
  }

  // ---- file ------------------------------------------------------------------------------------

  /**
   * A Java source file holding one top-level type.
   *
   * <pre>{@code J.javaFile("com.example", J.record(petType).build(), Set.of())}</pre>
   *
   * @param packageName the file's package
   * @param top the top-level type
   * @param externalRefs types that join import resolution without appearing in the tree
   * @return the file
   */
  public static JavaFile javaFile(String packageName, Type top, Set<TypeRef> externalRefs) {
    return new JavaFile(packageName, top, externalRefs);
  }
}
