package bijnagte.recordbuf.codegen;

import bijnagte.recordbuf.codegen.source.Annotation;
import bijnagte.recordbuf.codegen.source.Arg;
import bijnagte.recordbuf.codegen.source.ArgValue;
import bijnagte.recordbuf.codegen.source.BlankLine;
import bijnagte.recordbuf.codegen.source.Break;
import bijnagte.recordbuf.codegen.source.Case;
import bijnagte.recordbuf.codegen.source.ClassSpec;
import bijnagte.recordbuf.codegen.source.Comment;
import bijnagte.recordbuf.codegen.source.Component;
import bijnagte.recordbuf.codegen.source.Constructor;
import bijnagte.recordbuf.codegen.source.Element;
import bijnagte.recordbuf.codegen.source.ElseIf;
import bijnagte.recordbuf.codegen.source.EnumConstant;
import bijnagte.recordbuf.codegen.source.EnumSpec;
import bijnagte.recordbuf.codegen.source.ExprStatement;
import bijnagte.recordbuf.codegen.source.For;
import bijnagte.recordbuf.codegen.source.Formattable;
import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.codegen.source.If;
import bijnagte.recordbuf.codegen.source.InterfaceSpec;
import bijnagte.recordbuf.codegen.source.JavaFile;
import bijnagte.recordbuf.codegen.source.Javadoc;
import bijnagte.recordbuf.codegen.source.LocalVar;
import bijnagte.recordbuf.codegen.source.Method;
import bijnagte.recordbuf.codegen.source.Modifiers;
import bijnagte.recordbuf.codegen.source.Param;
import bijnagte.recordbuf.codegen.source.RecordSpec;
import bijnagte.recordbuf.codegen.source.Return;
import bijnagte.recordbuf.codegen.source.StaticBlock;
import bijnagte.recordbuf.codegen.source.StringLiteral;
import bijnagte.recordbuf.codegen.source.Switch;
import bijnagte.recordbuf.codegen.source.Throw;
import bijnagte.recordbuf.codegen.source.Try;
import bijnagte.recordbuf.codegen.source.Type;
import bijnagte.recordbuf.codegen.source.TypeRef;
import bijnagte.recordbuf.codegen.source.While;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Renders a {@link Type} tree to Java source, top-down. Import resolution is two-phase (collect the
 * whole tree into a {@link TypeCollector}, {@link TypeCollector#finalizeResolution() finalize},
 * then render). Structure is rendered from the AST; method/constructor/static-block bodies are the
 * {@code List} of {@link Element}s (the closed set of statement nodes) rendered in document order.
 *
 * <p>The renderer emits valid Java <em>without any indentation</em>: it writes tokens and newlines
 * but no leading whitespace, and leaves all whitespace layout (indentation, blank lines, brace
 * style, Javadoc alignment) to the {@link Formatter} the caller passes to {@link #render(JavaFile,
 * Formatter)}. This is why a generated surface is fed through a GJF formatter -- the renderer owns
 * structure, the formatter owns layout. When no formatter is applied (the no-arg / identity path,
 * used by unit tests) the output is a compact-but-valid source the compiler accepts as-is.
 *
 * <p>A {@code @Nullable} declaration (record component, field, method return, parameter) of a
 * nested type renders {@code @Nullable Inner} with the nested type imported itself when its simple
 * name is free in the file (see {@link TypeCollector}), and {@code Outer.@Nullable Inner}
 * otherwise.
 *
 * <p>The renderer dispatches on the concrete {@link Type} variant and renders that variant's own
 * typed component lists directly -- a record's {@code components}, an enum's {@code enumConstants},
 * a class's fields/constructors/static blocks -- in canonical order. It never assembles or
 * re-partitions a flat member stream; each variant stores exactly the members it can have, and the
 * per-list helpers render them.
 */
public final class SourceRenderer {

  private SourceRenderer() {}

  /** Renders a whole file with no formatter -- compact-but-valid source, no indentation. */
  public static String render(JavaFile file) {
    return render(file, Formatter.IDENTITY);
  }

  /**
   * Renders a whole file, then post-processes it through {@code formatter}. The render pass itself
   * emits no indentation, so the produced surface is valid for the compiler whether or not a
   * formatter is applied; when one is (GJF in production) it owns all whitespace layout.
   */
  public static String render(JavaFile file, Formatter formatter) {
    Pass p = Pass.forFile(file.ci());
    p.collect(file.top());
    p.collectRendered(file.externalRefs());
    declareAll(file.top(), file.ci());
    file.ci().accumulate(p.accumulated);
    file.ci().markRenderedThroughContext(p.renderedThroughContext);
    p.nullableDeclared.forEach(file.ci()::preferNestedImport);
    file.ci().finalizeResolution();

    StringBuilder out = new StringBuilder(8192);
    if (file.packageName() != null && !file.packageName().isBlank()) {
      out.append("package ").append(file.packageName()).append(";\n\n");
    }
    List<String> imps = file.ci().importLines();
    for (String l : imps) {
      out.append(l).append('\n');
    }
    if (!imps.isEmpty()) {
      out.append('\n');
    }
    p.render(file.top(), out);
    return formatter.format(out.toString());
  }

  /** Declares {@code type} and every type nested in it, at any depth, to {@code ci}. */
  private static void declareAll(Type type, TypeCollector ci) {
    ci.declare(type.name());
    type.nested().forEach(n -> declareAll(n, ci));
  }

  /**
   * The type references a statement list contributes, as the file's collect pass gathers them. A
   * block lambda reports its body through this.
   */
  public static Set<TypeRef> referencedTypes(List<Element> body) {
    Pass pass = Pass.collectingOnly();
    body.forEach(pass::collectBody);
    return pass.accumulated;
  }

  /**
   * Renders a statement list, one statement per line and without indentation, resolving type names
   * through {@code ctx}. A block lambda renders its body through this.
   */
  public static String renderBlock(List<Element> body, ResolutionContext ctx) {
    Pass pass = Pass.forContext(ctx);
    StringBuilder out = new StringBuilder();
    for (Element statement : body) {
      pass.renderStatement(statement, out);
    }
    return out.toString();
  }

  /* ---- the render pass --------------------------------------------------- */

  private static final class Pass {
    private final TypeCollector ci;

    private final @Nullable ResolutionContext fixedContext;

    /** The type refs aggregated by the collect phase; resolved once via {@code ci.accumulate}. */
    private final Set<TypeRef> accumulated = new LinkedHashSet<>();

    /**
     * The collected type refs rendered through a {@link ResolutionContext} rather than {@code
     * ci.use} (expressions, Javadoc, annotation values): a subset of {@link #accumulated}.
     */
    private final Set<TypeRef> renderedThroughContext = new LinkedHashSet<>();

    /**
     * The types of the {@code @Nullable} declarations (see {@link #declaredType}): each asks the
     * collector to import a nested type itself ({@link TypeCollector#preferNestedImport(TypeRef)}).
     */
    private final Set<TypeRef> nullableDeclared = new LinkedHashSet<>();

    /**
     * {@code fixedContext} is set for a standalone pass over a body inside an expression (a block
     * lambda): statement type names then resolve through that expression's context, and {@code ci}
     * is only a placeholder the pass never names types through. A file pass has no fixed context
     * and names every type through its collector.
     */
    private Pass(TypeCollector ci, @Nullable ResolutionContext fixedContext) {
      this.ci = ci;
      this.fixedContext = fixedContext;
    }

    static Pass forFile(TypeCollector ci) {
      return new Pass(ci, null);
    }

    static Pass forContext(ResolutionContext context) {
      return new Pass(new TypeCollector(context.declaringPackage()), context);
    }

    static Pass collectingOnly() {
      return new Pass(new TypeCollector(""), null);
    }

    /**
     * The lexical scope chain of enclosing type names, innermost first, for the position currently
     * being rendered. Pushed on entering a type body and popped on leaving; {@link
     * TypeRef.Named#renderedInScope(List)} uses it to drop a redundant enclosing qualifier from a
     * resolved name.
     */
    private final List<String> scope = new ArrayList<>();

    private void enterScope(String name) {
      scope.add(0, name);
    }

    private void exitScope() {
      scope.remove(0);
    }

    /** The current scope chain (outermost first), for {@link TypeCollector#use(TypeRef, List)}. */
    private List<String> scope() {
      return scope;
    }

    /** The current scope chain as a render-time {@link ResolutionContext}. */
    private ResolutionContext currentContext() {
      return fixedContext != null ? fixedContext : ci.resolutionContext(scope);
    }

    /** A type name at a statement position: through the collector, or the standalone context. */
    private String typeName(TypeRef ref) {
      return fixedContext != null ? ref.render(fixedContext) : ci.use(ref, scope());
    }

    /** A local declaration's type: the resolved name, or {@code var} for a {@code null} type. */
    private String localType(@Nullable TypeRef ref) {
      return ref == null ? "var" : typeName(ref);
    }

    /**
     * The collect phase: dispatch on the concrete {@link Type} variant and register import
     * references for the lists that variant owns, then recurse into its nested types. An enum's
     * constants and their constructor args are not import references; a class's {@code extends}
     * FQNs are not resolved here (only an interface's are), matching the emitted form.
     */
    void collect(Type t) {
      collectRendered(t.javadoc().referencedTypes());
      switch (t) {
        case RecordSpec r -> {
          r.implementsFqns().forEach(accumulated::add);
          r.annotations().forEach(this::collectAnnotation);
          r.components()
              .forEach(c -> {
                collectDeclared(c.annotations(), c.type());
                collectRendered(c.javadoc().referencedTypes());
                c.annotations().forEach(this::collectAnnotation);
                if (c.initializer() != null) {
                  collectRendered(c.initializer().referencedTypes());
                }
              });
          r.constructors().forEach(this::collectConstructor);
          r.methods().forEach(this::collectMethod);
        }
        case ClassSpec c -> {
          c.extendsFqns().forEach(accumulated::add);
          c.implementsFqns().forEach(accumulated::add);
          c.annotations().forEach(this::collectAnnotation);
          c.fields()
              .forEach(f -> {
                collectDeclared(f.annotations(), f.type());
                collectRendered(f.javadoc().referencedTypes());
                f.annotations().forEach(this::collectAnnotation);
                if (f.initializer() != null) {
                  collectRendered(f.initializer().referencedTypes());
                }
              });
          c.constructors().forEach(this::collectConstructor);
          c.methods().forEach(this::collectMethod);
        }
        case EnumSpec e -> {
          e.implementsFqns().forEach(accumulated::add);
          e.annotations().forEach(this::collectAnnotation);
          e.fields()
              .forEach(f -> {
                collectDeclared(f.annotations(), f.type());
                collectRendered(f.javadoc().referencedTypes());
                f.annotations().forEach(this::collectAnnotation);
                if (f.initializer() != null) {
                  collectRendered(f.initializer().referencedTypes());
                }
              });
          e.enumConstants()
              .forEach(x -> {
                collectRendered(x.javadoc().referencedTypes());
                x.annotations().forEach(this::collectAnnotation);
                x.ctorArgs().forEach(this::collectExpr);
              });
          e.constructors().forEach(this::collectConstructor);
          e.methods().forEach(this::collectMethod);
        }
        case InterfaceSpec iface -> {
          iface.extendsFqns().forEach(accumulated::add);
          iface.annotations().forEach(this::collectAnnotation);
          iface.methods().forEach(this::collectMethod);
        }
      }
      for (Type n : t.nested()) {
        collect(n);
      }
    }

    /**
     * Register one annotation for the collect phase: the annotation's own type plus every type
     * reference its argument values carry (a class-literal value is a type reference and must be
     * imported like any other referral site).
     */
    private void collectAnnotation(Annotation a) {
      accumulated.add(a.type());
      a.args().forEach(arg -> collectRendered(arg.referencedTypes()));
    }

    /** A constructor's parameter types and body references, like a method's. */
    private void collectConstructor(Constructor c) {
      collectRendered(c.javadoc().referencedTypes());
      c.params()
          .forEach(p -> {
            collectDeclared(p.annotations(), p.type());
            p.annotations().forEach(this::collectAnnotation);
          });
      c.body().forEach(this::collectBody);
    }

    private void collectMethod(Method m) {
      collectRendered(m.javadoc().referencedTypes());
      m.annotations().forEach(this::collectAnnotation);
      collectDeclared(m.annotations(), m.returnType());
      m.params()
          .forEach(p -> {
            collectDeclared(p.annotations(), p.type());
            p.annotations().forEach(this::collectAnnotation);
          });
      m.thrown().forEach(accumulated::add);
      m.body().forEach(this::collectBody);
    }

    /**
     * Walk a method/static-block body and aggregate {@link TypeRef}s found in {@link LocalVar} and
     * {@link ExprStatement} nodes into {@link #accumulated}, alongside declaration types.
     * Control-flow nodes ({@link If}, {@link For}, etc.) recurse into their nested bodies.
     */
    private void collectBody(Element e) {
      switch (e) {
        case LocalVar lv -> {
          if (lv.type() != null) {
            accumulated.add(lv.type());
          }
          lv.annotations().forEach(this::collectAnnotation);
          if (lv.init() != null) {
            collectRendered(lv.init().referencedTypes());
          }
        }
        case ExprStatement es -> collectExpr(es.expr());
        case Return r -> {
          if (r.expr() != null) {
            collectExpr(r.expr());
          }
        }
        case Throw t -> collectExpr(t.expr());
        case If i -> {
          collectRendered(i.condition().referencedTypes());
          i.body().forEach(this::collectBody);
          i.elseIf()
              .forEach(ei -> {
                collectRendered(ei.condition().referencedTypes());
                ei.body().forEach(this::collectBody);
              });
          i.elseBody().forEach(this::collectBody);
        }
        case While w -> {
          collectRendered(w.condition().referencedTypes());
          w.body().forEach(this::collectBody);
        }
        case Try t -> {
          t.body().forEach(this::collectBody);
          accumulated.add(t.catchType());
          t.handler().forEach(this::collectBody);
        }
        case For f -> {
          if (f.type() != null) {
            accumulated.add(f.type());
          }
          collectRendered(f.iterable().referencedTypes());
          f.body().forEach(this::collectBody);
        }
        case Switch sw -> {
          collectRendered(sw.subject().referencedTypes());
          sw.cases().forEach(c -> c.body().forEach(this::collectBody));
          sw.defaultBody().forEach(this::collectBody);
        }
        default -> {}
      }
    }

    /**
     * Aggregate any type references a {@link Formattable} contributes into {@link #accumulated}.
     */
    private void collectExpr(Formattable f) {
      collectRendered(f.referencedTypes());
    }

    /** A declaration's type, rendered by {@link #declaredType}. */
    private void collectDeclared(List<Annotation> annotations, TypeRef type) {
      accumulated.add(type);
      if (annotations.contains(Annotation.NULLABLE)) {
        nullableDeclared.add(type);
      }
    }

    /** Type refs a {@link ResolutionContext} renders (see {@link #renderedThroughContext}). */
    private void collectRendered(Collection<TypeRef> refs) {
      accumulated.addAll(refs);
      renderedThroughContext.addAll(refs);
    }

    /* ---- render dispatch & per-variant renderers ------------------------ */

    void render(Type t, StringBuilder out) {
      switch (t) {
        case RecordSpec r -> renderRecord(r, out);
        case ClassSpec c -> renderClass(c, out);
        case EnumSpec e -> renderEnum(e, out);
        case InterfaceSpec iface -> renderInterface(iface, out);
      }
    }

    private void renderRecord(RecordSpec r, StringBuilder out) {
      enterScope(r.name().shortName());
      try {
        if (r.javadoc().present()) {
          out.append(javadoc(r.javadoc(), currentContext())).append('\n');
        }
        renderAnnotations(r.annotations(), out);
        out.append(r.mods().withSpace()).append("record ").append(r.name().shortName()).append('(');
        var comps = r.components();
        if (comps.isEmpty()) {
          out.append(')');
        } else {
          for (int i = 0; i < comps.size(); i++) {
            out.append('\n');
            Component f = comps.get(i);
            if (f.javadoc().present()) {
              out.append(javadoc(f.javadoc(), currentContext())).append('\n');
            }
            DeclaredType declared = declaredType(f.annotations(), f.type());
            renderAnnotations(declared.annotations(), out);
            out.append(declared.type()).append(' ').append(f.name());
            out.append(i + 1 == comps.size() ? "\n)" : ",");
          }
        }
        if (!r.implementsFqns().isEmpty()) {
          out.append(" implements ").append(joinResolved(r.implementsFqns()));
        }
        boolean[] first = {true};
        boolean empty =
            r.staticBlocks().isEmpty()
                && r.constructors().isEmpty()
                && r.methods().isEmpty()
                && r.nested().isEmpty();
        if (empty) {
          out.append(" {}");
          return;
        }
        out.append(" {\n");
        renderBlockList(r.staticBlocks(), first, out);
        renderCtorList(r.constructors(), first, out, r.name().shortName());
        renderMethodList(r.methods(), first, out);
        renderNestedList(r.nested(), first, out);
        out.append('}').append('\n');
      } finally {
        exitScope();
      }
    }

    private void renderClass(ClassSpec c, StringBuilder out) {
      enterScope(c.name().shortName());
      try {
        // Oracle-standard order (per the Oracle JavaDoc spec): the Javadoc block first, then the
        // uniform annotation model -- each annotation on its own line. The javadoc tool only
        // recognizes a documentation comment placed immediately before the declaration, before any
        // annotation.
        if (c.javadoc().present()) {
          out.append(javadoc(c.javadoc(), currentContext())).append('\n');
        }
        renderAnnotations(c.annotations(), out);
        out.append(c.mods().withSpace()).append("class ").append(c.name().shortName());
        if (!c.extendsFqns().isEmpty()) {
          out.append(" extends ").append(joinResolved(c.extendsFqns()));
        }
        if (!c.implementsFqns().isEmpty()) {
          out.append(" implements ").append(joinResolved(c.implementsFqns()));
        }
        boolean[] first = {true};
        boolean empty =
            c.fields().isEmpty()
                && c.staticBlocks().isEmpty()
                && c.constructors().isEmpty()
                && c.methods().isEmpty()
                && c.nested().isEmpty();
        if (empty) {
          out.append(" {}\n");
          return;
        }
        out.append(" {\n");
        renderFieldList(c.fields(), first, out);
        renderBlockList(c.staticBlocks(), first, out);
        renderCtorList(c.constructors(), first, out, c.name().shortName());
        renderMethodList(c.methods(), first, out);
        renderNestedList(c.nested(), first, out);
        out.append('}').append('\n');
      } finally {
        exitScope();
      }
    }

    private void renderEnum(EnumSpec e, StringBuilder out) {
      enterScope(e.name().shortName());
      try {
        if (e.javadoc().present()) {
          out.append(javadoc(e.javadoc(), currentContext())).append('\n');
        }
        renderAnnotations(e.annotations(), out);
        out.append(e.mods().withSpace()).append("enum ").append(e.name().shortName());
        if (!e.implementsFqns().isEmpty()) {
          out.append(" implements ").append(joinResolved(e.implementsFqns()));
        }
        out.append(" {\n");
        var consts = e.enumConstants();
        for (int i = 0; i < consts.size(); i++) {
          EnumConstant c = consts.get(i);
          // Oracle-standard order (per the Oracle JavaDoc spec): the per-constant Javadoc block
          // first
          // (a formatter owns its alignment), then the @Deprecated/other annotations; the constant
          // name + ctor args follow on the same line at zero indent.
          if (c.javadoc().present()) {
            out.append(javadoc(c.javadoc(), currentContext())).append('\n');
          }
          renderAnnotations(c.annotations(), out);
          out.append(c.name());
          if (!c.ctorArgs().isEmpty()) {
            out.append('(');
            for (int a = 0; a < c.ctorArgs().size(); a++) {
              if (a > 0) {
                out.append(", ");
              }
              out.append(c.ctorArgs().get(a).render(currentContext()));
            }
            out.append(')');
          }
          out.append(i + 1 == consts.size() ? ";" : ",").append('\n');
        }
        // A member-bearing enum with NO constants still needs a `;` right after the opening brace
        // (Java requires a constant list or a `;` to open the member section); without it the first
        // body member is a syntax error. GJF, which parses every rendered surface, rejects
        // it; emit the `;` so a constants-less enum with fields/ctors/methods stays valid Java.
        if (consts.isEmpty()
            && (e.fields().isEmpty() == false
                || !e.staticBlocks().isEmpty()
                || !e.constructors().isEmpty()
                || !e.methods().isEmpty()
                || !e.nested().isEmpty())) {
          out.append(";\n");
        }
        // A body only follows the constants when they exist; when the enum has constants the first
        // body member is separated from them by a blank line (first starts false), otherwise the
        // first
        // body member renders with no leading blank.
        boolean[] first = {consts.isEmpty()};
        renderFieldList(e.fields(), first, out);
        renderBlockList(e.staticBlocks(), first, out);
        renderCtorList(e.constructors(), first, out, e.name().shortName());
        renderMethodList(e.methods(), first, out);
        renderNestedList(e.nested(), first, out);
        out.append('}').append('\n');
      } finally {
        exitScope();
      }
    }

    private void renderInterface(InterfaceSpec iface, StringBuilder out) {
      enterScope(iface.name().shortName());
      try {
        if (iface.javadoc().present()) {
          out.append(javadoc(iface.javadoc(), currentContext())).append('\n');
        }
        renderAnnotations(iface.annotations(), out);
        out.append(iface.mods().withSpace()).append("interface ").append(iface.name().shortName());
        if (!iface.extendsFqns().isEmpty()) {
          out.append(" extends ").append(joinResolved(iface.extendsFqns()));
        }
        if (!iface.permitsFqns().isEmpty()) {
          out.append(" permits ").append(joinFqnsRefs(iface.permitsFqns()));
        }
        boolean[] first = {true};
        boolean empty = iface.methods().isEmpty() && iface.nested().isEmpty();
        if (empty) {
          out.append(" {}\n");
          return;
        }
        out.append(" {\n");
        renderMethodList(iface.methods(), first, out, true);
        renderNestedList(iface.nested(), first, out);
        out.append('}').append('\n');
      } finally {
        exitScope();
      }
    }

    /* ---- per-list body rendering --------------------------------------
     * Each helper renders one typed list into the shared output, separating members by a blank line.
     * `first` threads the "has a prior member been rendered in this body?" flag across the per-list
     * calls so the very first member of a body takes no leading blank line and later members do. A
     * formatter owns indentation, so only the blank-line separation survives here.
     */

    private void renderFieldList(List<Component> fields, boolean[] first, StringBuilder out) {
      for (Component f : fields) {
        if (!first[0]) {
          out.append('\n');
        }
        renderField(f, out);
        first[0] = false;
      }
    }

    private void renderBlockList(List<StaticBlock> blocks, boolean[] first, StringBuilder out) {
      for (StaticBlock b : blocks) {
        if (!first[0]) {
          out.append('\n');
        }
        renderStaticBlock(b, out);
        first[0] = false;
      }
    }

    private void renderCtorList(
        List<Constructor> ctors, boolean[] first, StringBuilder out, String enclosing) {
      for (Constructor c : ctors) {
        if (!first[0]) {
          out.append('\n');
        }
        renderConstructor(c, out, enclosing);
        first[0] = false;
      }
    }

    private void renderMethodList(List<Method> methods, boolean[] first, StringBuilder out) {
      renderMethodList(methods, first, out, false);
    }

    /**
     * {@code interfaceMembers}: the methods are an interface's, whose abstract methods render
     * without the redundant {@code abstract} keyword.
     */
    private void renderMethodList(
        List<Method> methods, boolean[] first, StringBuilder out, boolean interfaceMembers) {
      for (Method m : methods) {
        if (!first[0]) {
          out.append('\n');
        }
        renderMethod(m, out, interfaceMembers);
        first[0] = false;
      }
    }

    private void renderNestedList(List<Type> nested, boolean[] first, StringBuilder out) {
      for (Type n : nested) {
        if (!first[0]) {
          out.append('\n');
        }
        render(n, out);
        first[0] = false;
      }
    }

    /* ---- single member renderers --------------------------------------- */

    /**
     * Render one class/enum body field. Its type is resolved through {@code ci.use}, and the
     * initializer (if present) is a {@link Formattable} rendered against the current {@code
     * ResolutionContext}.
     */
    private void renderField(Component f, StringBuilder out) {
      if (f.javadoc().present()) {
        out.append(javadoc(f.javadoc(), currentContext())).append('\n');
      }
      DeclaredType declared = declaredType(f.annotations(), f.type());
      renderAnnotations(declared.annotations(), out);
      out.append(f.mods().withSpace());
      out.append(declared.type()).append(' ').append(f.name());
      if (f.initializer() != null) {
        out.append(" = ").append(f.initializer().render(currentContext()));
      }
      out.append(";\n");
    }

    private void renderStaticBlock(StaticBlock s, StringBuilder out) {
      out.append("static {\n");
      for (Element st : s.body()) {
        renderStatement(st, out);
      }
      out.append('}').append('\n');
    }

    /** Render a node's uniform annotation list: each {@code @Name(args)} on its own line. */
    private void renderAnnotations(List<Annotation> anns, StringBuilder out) {
      for (Annotation a : anns) {
        renderAnnotation(a, out);
        out.append('\n');
      }
    }

    /** Render one {@code @Name(args)}, without a trailing separator. */
    private void renderAnnotation(Annotation a, StringBuilder out) {
      out.append('@').append(typeName(a.type()));
      if (!a.args().isEmpty()) {
        out.append('(');
        for (int i = 0; i < a.args().size(); i++) {
          if (i > 0) {
            out.append(", ");
          }
          out.append(renderArg(a.args().get(i), a.args().size() == 1));
        }
        out.append(')');
      }
    }

    /**
     * Render one annotation argument: the value(s), positionally (no {@code name =}) when the name
     * is null/blank, or "value" on the annotation's only argument ({@code @A("x", b = 1)} is not
     * Java), else {@code name = value}. A single value renders bare; several as a {@code {...}}
     * array literal; each value through {@link #renderArgValue}. GJF owns the final layout.
     */
    private String renderArg(Arg arg, boolean onlyArg) {
      StringBuilder sb = new StringBuilder();
      String name = arg.name();
      boolean positional = name == null || name.isBlank() || (onlyArg && "value".equals(name));
      if (!positional && !arg.values().isEmpty()) {
        sb.append(name).append('=');
      }
      List<ArgValue> vals = arg.values();
      boolean braced = vals.size() > 1;
      if (braced) {
        sb.append('{');
      }
      for (int i = 0; i < vals.size(); i++) {
        if (i > 0) {
          sb.append(", ");
        }
        renderArgValue(vals.get(i), sb);
      }
      if (braced) {
        sb.append('}');
      }
      return sb.toString();
    }

    /**
     * Render one annotation value. A {@link ArgValue.Str} renders quoted; a {@link ArgValue.Ref}
     * renders as its collector-resolved type name plus the value's suffix (unquoted: a class
     * literal is not a string literal, and the resolved name is import- and collision-aware); an
     * {@link ArgValue.Expr} renders through its own template; an {@link ArgValue.Array} renders
     * braced whatever its length; a {@link ArgValue.Nested} annotation renders like a top-level
     * one.
     */
    private void renderArgValue(ArgValue value, StringBuilder sb) {
      switch (value) {
        case ArgValue.Str s -> sb.append('"').append(StringLiteral.escape(s.text())).append('"');
        case ArgValue.Lit l -> sb.append(l.text());
        case ArgValue.Ref r -> sb.append(ci.use(r.ref(), scope())).append(r.suffix());
        case ArgValue.Expr e -> sb.append(e.expr().render(currentContext()));
        case ArgValue.Array a -> {
          sb.append('{');
          for (int i = 0; i < a.values().size(); i++) {
            if (i > 0) {
              sb.append(", ");
            }
            renderArgValue(a.values().get(i), sb);
          }
          sb.append('}');
        }
        case ArgValue.Nested n -> renderAnnotation(n.annotation(), sb);
      }
    }

    private void renderConstructor(Constructor c, StringBuilder out, String enclosing) {
      if (c.javadoc().present()) {
        out.append(javadoc(c.javadoc(), currentContext())).append('\n');
      }
      if (c.body().isEmpty()) {
        out.append(c.mods().withSpace())
            .append(enclosing)
            .append(c.compact() ? "" : renderParams(c.params()))
            .append("{}\n");
        return;
      }
      out.append(c.mods().withSpace())
          .append(enclosing)
          .append(c.compact() ? "" : renderParams(c.params()))
          .append(" {\n");
      for (Element s : c.body()) {
        renderStatement(s, out);
      }
      out.append('}').append('\n');
    }

    private void renderMethod(Method m, StringBuilder out, boolean interfaceMember) {
      // Oracle-standard order (per the Oracle JavaDoc spec): the Javadoc first, then annotations
      // (e.g. @Override), then the modifier line -- the javadoc tool ignores a comment placed after
      // an annotation.
      if (m.javadoc().present()) {
        out.append(javadoc(m.javadoc(), currentContext())).append('\n');
      }
      DeclaredType declared = declaredType(m.annotations(), m.returnType());
      renderAnnotations(declared.annotations(), out);
      Modifiers mods = m.mods();
      if (interfaceMember && mods.isAbstract()) {
        mods =
            new Modifiers(
                mods.visibility(),
                mods.isStatic(),
                mods.isFinal(),
                mods.isSealed(),
                mods.isDefault(),
                false);
      }
      String sig = mods.withSpace() + declared.type() + " " + m.name() + renderParams(m.params());
      if (!m.thrown().isEmpty()) {
        sig =
            sig
                + " throws "
                + String.join(", ", m.thrown().stream().map(t -> ci.use(t, scope())).toList());
      }
      if (m.mods().isAbstract()) {
        out.append(sig).append(";\n");
        return;
      }
      out.append(sig).append(" {\n");
      for (Element s : m.body()) {
        renderStatement(s, out);
      }
      out.append('}').append('\n');
    }

    /* ---- helpers --------------------------------------------------------- */

    /**
     * Render one body element -- the idiom layout pass lives here; a formatter owns indentation.
     */
    private void renderStatement(Element s, StringBuilder out) {
      var ctx = currentContext();
      switch (s) {
        case Break b -> out.append("break;\n");
        case BlankLine b -> out.append('\n');
        case Return r -> {
          if (r.expr() == null) {
            out.append("return;\n");
          } else {
            out.append("return ").append(withoutTrailingSemicolon(r.expr(), ctx)).append(";\n");
          }
        }
        case Throw t -> {
          out.append("throw ").append(withoutTrailingSemicolon(t.expr(), ctx)).append(";\n");
        }
        case ExprStatement e -> {
          out.append(withoutTrailingSemicolon(e.expr(), ctx)).append(";\n");
        }
        case LocalVar lv -> renderLocalVar(lv, out, ctx);
        case Comment c -> out.append("// ").append(c.text()).append('\n');
        case If i -> renderIf(i, out, ctx);
        case While w -> renderWhile(w, out, ctx);
        case Try t -> renderTry(t, out);
        case For f -> renderFor(f, out, ctx);
        case Switch sw -> renderSwitch(sw, out, ctx);
      }
    }

    /**
     * Renders {@code expr} without a trailing {@code ;}, because the statement adds its own. A
     * checked template cannot contain one, but {@link J#unchecked} text can, and a doubled {@code
     * ;;} would be an empty statement (and break an arrow switch arm).
     */
    private static String withoutTrailingSemicolon(Formattable expr, ResolutionContext ctx) {
      String rendered = expr.render(ctx);
      return rendered.endsWith(";") ? rendered.substring(0, rendered.length() - 1) : rendered;
    }

    /**
     * Render an {@link If} control-flow chain -- the {@code if}, its {@code else-if} clauses, and
     * an optional terminal {@code else}. Each clause renders its own braces ({@code } else if
     * (...)} / {@code } else {}} on the preceding close-brace line) and lays its element body out
     * via {@link #renderStatement}; an empty branch list renders no clause.
     */
    private void renderIf(If ifStmt, StringBuilder out, ResolutionContext ctx) {
      out.append("if (").append(ifStmt.condition().render(ctx)).append(") {\n");
      for (Element s : ifStmt.body()) {
        renderStatement(s, out);
      }
      for (ElseIf ei : ifStmt.elseIf()) {
        out.append("} else if (").append(ei.condition().render(ctx)).append(") {\n");
        for (Element s : ei.body()) {
          renderStatement(s, out);
        }
      }
      if (!ifStmt.elseBody().isEmpty()) {
        out.append("} else {\n");
        for (Element s : ifStmt.elseBody()) {
          renderStatement(s, out);
        }
      }
      out.append('}').append('\n');
    }

    /**
     * Render a {@link While} loop -- the {@code while (condition) {}} header and its element body,
     * closed by its own brace. A {@code while} has no branch and no optional {@code else} clause,
     * so it always closes on its own; an empty body renders the empty-loop case {@code while (c)
     * {}}.
     */
    private void renderWhile(While w, StringBuilder out, ResolutionContext ctx) {
      out.append("while (").append(w.condition().render(ctx)).append(") {\n");
      for (Element s : w.body()) {
        renderStatement(s, out);
      }
      out.append('}').append('\n');
    }

    /** Render a {@link Try} statement: the guarded body, then its single catch clause. */
    private void renderTry(Try t, StringBuilder out) {
      out.append("try {\n");
      for (Element s : t.body()) {
        renderStatement(s, out);
      }
      out.append("} catch (")
          .append(typeName(t.catchType()))
          .append(' ')
          .append(t.name())
          .append(") {\n");
      for (Element s : t.handler()) {
        renderStatement(s, out);
      }
      out.append('}').append('\n');
    }

    /**
     * Render a for-each loop -- the {@code for (Type name : iterable) {}} header and its element
     * body, closed by its own brace. A for-each always closes on its own; an empty body renders the
     * empty-loop case {@code for (p : x) {}}.
     */
    private void renderFor(For f, StringBuilder out, ResolutionContext ctx) {
      out.append("for (")
          .append(localType(f.type()))
          .append(' ')
          .append(f.name())
          .append(" : ")
          .append(f.iterable().render(ctx))
          .append(") {\n");
      for (Element s : f.body()) {
        renderStatement(s, out);
      }
      out.append('}').append('\n');
    }

    /**
     * Render a {@code switch} element -- the {@code switch (subject) {}} header, its {@link Case}
     * arms and terminal {@code default ->} arm, closed by its own brace. Arm braces are decided by
     * arm size (auto-brace): an empty arm renders {@code -> {}}, a single-element arm renders
     * un-braced {@code -> stmt;} (required for switch-expression yields), and a multi-element arm
     * braces {@code -> { … }}.
     */
    private void renderSwitch(Switch sw, StringBuilder out, ResolutionContext ctx) {
      out.append("switch (").append(sw.subject().render(ctx)).append(") {\n");
      for (Case c : sw.cases()) {
        renderCase(c, out);
      }
      // Render the terminal default arm only when it has a body, mirroring If's optional elseBody:
      // an empty defaultBody omits the default clause entirely.
      if (!sw.defaultBody().isEmpty()) {
        renderDefaultArm(sw.defaultBody(), out);
      }
      out.append('}').append('\n');
    }

    private void renderCase(Case c, StringBuilder out) {
      out.append("case ").append(String.join(", ", c.patterns())).append(" -> ");
      renderArmBody(c.body(), out);
    }

    private void renderDefaultArm(List<Element> body, StringBuilder out) {
      out.append("default -> ");
      renderArmBody(body, out);
    }

    /**
     * Whether an element can stand alone as an arrow arm ({@code case x -> stmt;}): an expression,
     * or a throw. A control-flow statement ({@code if}, {@code try}, a loop) needs a block.
     */
    private static boolean isInlineArm(Element e) {
      return !(e instanceof If
          || e instanceof Try
          || e instanceof While
          || e instanceof For
          || e instanceof Switch
          || e instanceof LocalVar);
    }

    /**
     * Render one arm's body -- the auto-brace rule: empty renders {@code -> {}}, one
     * expression-like element renders un-braced {@code -> stmt;} (so it can yield as a
     * switch-expression arm), anything else braces {@code -> { … }}.
     */
    private void renderArmBody(List<Element> body, StringBuilder out) {
      if (body.isEmpty()) {
        out.append("{}\n");
      } else if (body.size() == 1 && isInlineArm(body.get(0))) {
        out.append(renderBodyInline(body.get(0))).append('\n');
      } else {
        out.append("{\n");
        for (Element s : body) {
          renderStatement(s, out);
        }
        out.append('}').append('\n');
      }
    }

    /**
     * Render a {@link LocalVar}: annotations (if any), then {@code <type> <name>[ = <init>];} on
     * one line, with {@code var} for a {@code null} type.
     */
    private void renderLocalVar(LocalVar lv, StringBuilder out, ResolutionContext ctx) {
      // For local variables, annotations are inline (same line as the type), unlike class members.
      for (Annotation a : lv.annotations()) {
        renderAnnotation(a, out);
        out.append(' ');
      }
      out.append(localType(lv.type()))
          .append(' ')
          .append(lv.name())
          .append(lv.init() == null ? ";" : " = " + lv.init().render(ctx) + ";")
          .append('\n');
    }

    /**
     * Render a single-element arm body inline (no leading whitespace, no trailing newline) so it
     * can sit on the arm's {@code case … -> } line; the rendered statement is trimmed so it ends
     * the arm line cleanly.
     */
    private String renderBodyInline(Element s) {
      StringBuilder sb = new StringBuilder();
      renderStatement(s, sb);
      return sb.toString().stripTrailing();
    }

    /**
     * Join a list of {@link TypeRef}s, resolving each through the {@link TypeCollector} to its
     * short or FQN form. Used for {@code extends} / {@code implements} clauses and similar header
     * positions where the type is import-eligible.
     */
    private String joinResolved(List<TypeRef> refs) {
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < refs.size(); i++) {
        if (i > 0) {
          sb.append(", ");
        }
        sb.append(ci.use(refs.get(i)));
      }
      return sb.toString();
    }

    /**
     * Join a list of {@link TypeRef}s resolved against the header lexical scope, for a {@code
     * permits} clause: a member of an enclosing type drops its in-scope qualifier (e.g. {@code
     * Choice.NameValue}) and only a collided reference falls back to its FQN — the nested member
     * itself is never imported (its outer type is the enclosing one, in scope). The declared
     * interface's own name is excluded from the scope: its members are not in scope in its own
     * {@code permits} clause, so a {@code permits} entry nested in the interface itself keeps its
     * {@code Iface.Member} qualifier.
     */
    private String joinFqnsRefs(List<TypeRef> refs) {
      StringBuilder sb = new StringBuilder();
      List<String> headerScope = scope.isEmpty() ? scope : scope.subList(1, scope.size());
      for (int i = 0; i < refs.size(); i++) {
        if (i > 0) {
          sb.append(", ");
        }
        sb.append(ci.use(refs.get(i), headerScope));
      }
      return sb.toString();
    }

    /**
     * The resolved type of a declaration annotated with {@code annotations}, and the annotations to
     * render before the declaration. JSpecify's {@code @Nullable} is a type-use annotation, and
     * javac rejects one in front of a qualified type ({@code Outer.Inner}, or a fully-qualified
     * name). The collect pass asks the collector to import the nested type of a {@code @Nullable}
     * declaration itself ({@link TypeCollector#preferNestedImport(TypeRef)}), so it usually
     * resolves to its simple name and the annotation stays in front: {@code @Nullable Inner}. When
     * the type still resolves qualified (its simple name is taken in the file, or it is a
     * fully-qualified top-level type) the annotation moves onto the simple name, {@code
     * Outer.@Nullable Inner}.
     */
    private DeclaredType declaredType(List<Annotation> annotations, TypeRef type) {
      String resolved = ci.use(type, scope());
      int generics = resolved.indexOf('<');
      int lastDot = resolved.lastIndexOf('.', generics < 0 ? resolved.length() - 1 : generics);
      if (lastDot < 0 || !annotations.contains(Annotation.NULLABLE)) {
        return new DeclaredType(annotations, resolved);
      }
      StringBuilder nullable = new StringBuilder();
      renderAnnotation(Annotation.NULLABLE, nullable);
      return new DeclaredType(
          annotations.stream().filter(a -> !a.equals(Annotation.NULLABLE)).toList(),
          resolved.substring(0, lastDot + 1) + nullable + " " + resolved.substring(lastDot + 1));
    }

    /** See {@link #declaredType}. */
    private record DeclaredType(List<Annotation> annotations, String type) {}

    /**
     * Render a parameter list, owned by the renderer: an empty list renders as {@code ()};
     * otherwise the {@code (annotations type name)} elements are joined with {@code , } inside the
     * parens. Each {@link Param} type is resolved through {@code ci.use}.
     */
    private String renderParams(List<Param> params) {
      if (params.isEmpty()) {
        return "()";
      }
      StringBuilder sb = new StringBuilder("(");
      for (int i = 0; i < params.size(); i++) {
        Param p = params.get(i);
        if (i > 0) {
          sb.append(", ");
        }
        DeclaredType declared = declaredType(p.annotations(), p.type());
        for (Annotation a : declared.annotations()) {
          renderAnnotation(a, sb);
          sb.append(' ');
        }
        sb.append(declared.type()).append(' ').append(p.name());
      }
      return sb.append(')').toString();
    }
  }

  /**
   * Render a Javadoc block comment: the doc's escaped {@link Javadoc#body} with type links resolved
   * through {@code ctx}. A doc that is not {@link Javadoc#present() present} renders nothing.
   * Emitted at zero indentation -- a formatter aligns it.
   */
  static String javadoc(Javadoc doc, ResolutionContext ctx) {
    if (!doc.present()) {
      return "";
    }
    return block(doc.body(ctx));
  }

  /** Frames {@code body} as a block comment, one {@code " * "} line per body line. */
  private static String block(String body) {
    StringBuilder sb = new StringBuilder();
    sb.append("/**\n");
    for (String l : body.strip().lines().toList()) {
      if (l.isEmpty()) {
        sb.append(" *\n");
      } else {
        sb.append(" * ").append(l).append('\n');
      }
    }
    sb.append("*/");
    return sb.toString();
  }
}
