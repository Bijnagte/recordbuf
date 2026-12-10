---
title: "Generate Java through the J facade: typed templates, no strings built from syntax"
date: "2026-11-29"
last_refreshed: 2026-12-05
category: "docs/solutions/design-patterns"
module: "bijnagte.recordbuf.codegen + bijnagte.recordbuf.plugin.core"
problem_type: design_pattern
component: codegen
severity: medium
applies_when:
  - "Adding or changing a generator writer that emits Java (a *SourceMapping class)"
  - "Emitting a lambda, a string literal, a conditional, a throw or a Javadoc from generator code"
  - "A generated type name renders fully qualified, or a generated import is missing or wrong"
  - "Verifying a source-level generator fix when a build looks up to date but the behavior did not change"
tags:
  - codegen
  - source-ast
  - j-facade
  - typed-template
  - javadoc
  - verification
---

# Generate Java through the J facade: typed templates, no strings built from syntax

## Context

Every generated Java file (records, codecs, the Avro converter, the GraphQL wiring) is a tree from `:recordbuf-codegen`, in `codegen/src/main/java/bijnagte/recordbuf/codegen/source`. `SourceRenderer` renders it and a formatter lays it out. Generator code reaches that tree only through `J`, the facade in the same package. The node classes and their builders are not public factories, and a Checkstyle rule rejects `new` of a node in generator sources. The old string paths (the JavaWriter output and the intermediate `Expression` tree) are gone, as is `AvroConverterGenerator`. Two lessons carry over from the migrations: no string-concatenation path may remain, and a clean build is the only proof that the source tree is what ran.

## Guidance

**1. Build the tree through `J`.** `J` (`codegen/src/main/java/bijnagte/recordbuf/codegen/source/J.java`) is the one entry point, with one static factory per node, grouped as the class declares them. Declarations: `J.classType(type)`, `J.record(type)`, `J.enumType(type)`, `J.interfaceType(type)`. Members: `J.method(name)`, `J.constructor()`, `J.component(type, name)` for a record component, `J.field(type, name)` for a type-body field, `J.enumConstant(name)`, `J.staticBlock(elements...)`, `J.param(type, name, annotations...)`. Most of these return a builder that ends in `.build()`. Modifier toggles keep a trailing underscore (`public_()`, `static_()`, `final_()`); `override()` and `deprecated()` are annotation sugar.

A writer returns a spec, and `GeneratedFiles.javaSource(pkg, top, formatter)` (`generator/src/main/java/bijnagte/recordbuf/plugin/core/GeneratedFiles.java`) renders it through `J.javaFile` and `SourceRenderer.render`. `AvroConverterSourceMapping` calls `J.javaFile` and `SourceRenderer.render` itself, because it adds a `/* */` file comment. `TypeRef` is a value, not a node: build types with `TypeRef.of`, `TypeRef.named` and the constants in `TypeRefs`, not through `J`.

**2. Statements are modeled nodes.** A method, constructor, lambda or static-block body is a `List<Element>`, a closed sealed set: `LocalVar`, `If`, `While`, `For`, `Switch`, `Try`, `Return`, `Throw`, `ExprStatement`, `Comment`, `Break` and `BlankLine`. Each has a `J` factory:
- `J.expr(template, args...)`: an expression statement.
- `J.local(type, name, template, args...)` or `J.local(type, name, init)`: a typed local, the only way to declare one.
- `J.var(name, ...)`: a `var` local.
- `J.ret(...)` and `J.throwing(...)`: a `return` or `throw`, bare or with a value.
- `J.ifThen(...)`: an `if`; `elseIf` and `else_` chain on the builder.
- `J.whileLoop`, `J.forEach`, `J.forEachVar`, `J.switchOn`, `J.tryCatch`, `J.comment`, `J.breakLoop()` and `J.blank()` (an empty body line).

The renderer owns braces, semicolons and layout, so a statement template never holds `;`, a brace, or a leading `return` or `throw`. There is no verbatim statement line: every statement is a node, and `J.blank()` and `J.breakLoop()` are nodes too.

**3. Expressions are typed templates.** `J.raw(template, args...)` builds a value-position expression. A placeholder is `@` + a kind letter + an index, and the kind decides what the argument may be:

| Placeholder | Argument | Renders as |
|---|---|---|
| `@T0` | `TypeRef` | its short name or FQN, imported and collision-resolved |
| `@N1` | `String` Java identifier, or a dotted chain such as `dec.in`; no reserved word except `this`, `super` and `new` | the identifier as written |
| `@S2` | `String` | an escaped string literal |
| `@L3` | `Integer` or `Boolean` | `String.valueOf` |
| `@E4` | any `Formattable` except a `TypeRef` | the sub-expression |
| `@@` | none | a literal `@` |

The index is explicit because a template may reuse an argument or place them out of order. An `@` that is not followed by a kind letter and a digit is text, so `@Nullable` and `@Override` stay as written. Index digits are greedy: `@T10` is index 10. Text that starts with a digit cannot follow a placeholder directly, because it would extend the index; pass it as an `@L` argument instead.

**4. Construction checks.** Every check runs when the template is built, so a bad template fails in the generator and never reaches generated code:
- A kind mismatch fails, and so does one argument used under two kinds. The error names the template, the slot and the argument's class.
- A slot with no argument fails, and so does an argument that no placeholder references.
- A digit placeholder such as `@0` (the legacy form) fails, and a template may not mix it with kinded placeholders.
- A checked template's text may not hold `;`, a brace, a double quote, or a leading `return` or `throw`. The `return` and `throw` checks match a whole word, so `returnValue` passes. The message names the statement node to build instead.

The text checks apply to every checked `J` template, including one with no placeholder: `J.raw("\"\"")` fails for its quotes. Javadoc templates have their own checks, in item 6.

**5. `J.unchecked` is the single escape.** It keeps the kind checks and skips only the text checks. Each use carries a one-line comment giving the reason, and the change that adds one lists it. One generator site uses it: `RecordSourceMapping.javaAnnotation`, which emits the argument text of a `java_annotation` option (the proto author's own Java, already parsed by the model so its annotation types are placeholders). The codegen tests `JTest` and `RawExprTest` cover it. There is no unchecked statement form, because every statement is a modeled node.

**6. Javadoc is typed segments.** `J.doc(template, args...)` returns an immutable `Javadoc`. Its instance methods return new docs, so there is no `build()`:
- `sentence(template, args...)` joins the text before it with one space.
- `sentenceIf(condition, template, args...)` adds the sentence when the condition holds; the template is checked either way.
- `lineBreak()` starts a new line, and `paragraph()` adds a blank line and then `<p>`.
- `blockTag(name, template, args...)` puts a tag such as `@throws` on its own line after a blank line.

A doc template uses the same placeholders with doc meanings:
- `@T` renders a `{@link}` to the type's erasure, and joins import resolution. A primitive or array type fails.
- `@N` and `@S` render a `{@code}` span. Unbalanced braces, `*/` and `\u` fail, because a code span cannot escape them.
- `@L` renders plain text.
- `@E` fails, because a doc has no expressions.

Template text may not contain a literal `{@link` or `{@code`. Escaping happens per segment. Template text and `.proto` comments are HTML-escaped for `&`, `<` and `>`; `*/` becomes `*&#47;`, `\u` becomes `&#92;u` and `{@` becomes `&#123;@`. A proto-comment line whose first non-blank character is `@` gets `&#64;`, so it never starts a block tag. Code spans and links are not HTML-escaped. `J.protoComment(text)` applies the proto-comment escapes to the whole comment.

**7. Type-level Javadoc has one owner.** `GeneratedDocs` (`generator/src/main/java/bijnagte/recordbuf/plugin/core/GeneratedDocs.java`) builds the Javadoc of every generated type:
- `GeneratedDocs.generated(template, args...)` is the marker, a line break, then the description.
- `GeneratedDocs.type(protoComment, fallback)` is the escaped proto comment when there is one, and otherwise the marker, a line break and the fallback.

No other Javadoc site mentions `GeneratedFiles.MARKER`. The constant stays public for the non-Javadoc uses: the package-info comment in `GenerationRun`, the Avro converter's file comment, and the GraphQL and JSON Schema generators.

**8. The facade is enforced by visibility and one Checkstyle rule.** Static factories on the node classes and the constructors of their builders are package-private, so `J` is the only public way in. A record keeps its public canonical constructor, so `new` is the one route left. The Checkstyle `IllegalInstantiation` rule in `config/checkstyle/checkstyle.xml` bans `new` of every node record in `bijnagte.recordbuf.codegen.source`. `config/checkstyle/suppressions.xml` limits the rule to `generator/src` (main and test), because codegen builds its own nodes. A new node record must be added to the rule's list. Two codegen tests back this up: `OnlyFacadeBuildsNodesTest` (no public static method outside `J` returns a node or a builder) and `FacadeCoverageTest` (every public node type is built by some `J` factory).

**9. Prove byte-identity by diffing the generated trees.** A refactor that should not change output compares the generated sources before and after, from clean builds:

```bash
./gradlew clean :recordbuf-generator:installDist :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto
(cd samples/petstore && ./gradlew clean generateProto generateTestProto)
cp -R fixtures/build/generated/sources/proto /tmp/before-fixtures
cp -R samples/petstore/build/generated/sources/proto /tmp/before-petstore
# ...make the change, regenerate the same way, then:
diff -r /tmp/before-fixtures fixtures/build/generated/sources/proto
diff -r /tmp/before-petstore samples/petstore/build/generated/sources/proto
```

No output means byte-identical. When a change is meant to alter text (for example Javadoc wording), record each shape as `docs/plans/2026-12-05-001-javadoc-diff-shapes.md` does, and fold it with a `sed` normalization of both sides before diffing, so any line left over is unexplained. The comparison covers only what the fixtures and the petstore sample generate; a branch that neither reaches is not proven by an empty diff.

**10. Verify from a clean build.** A fix to a writer is proven only by a build that recompiles from source and regenerates the fixtures. Gradle's `build/` output is rebuilt by `clean`, but the per-module `bin` directories some IDEs compile into (for example `generator/bin`, `codegen/bin`; build output, ignored by `.gitignore:4`) are not touched by `./gradlew clean`. A class left there can run in place of the changed source, so a fixed bug can look unfixed or a broken one fixed. Before calling a writer change verified:

```bash
find . -name bin -type d -not -path "*/build/*" -not -path "*/src/*"   # IDE output dirs
rm -rf */bin                                                            # drop them
./gradlew clean build                                                   # recompile + regenerate fixtures
```

Do the same before deleting any fallback or alternate emit path, so the suite exercises the surviving path alone.

## Why This Matters

- Concatenated strings bypass the import and collision logic, so they compile in one package and break in another. They also hide syntax errors until the generated code is compiled, and a quoted name or a lambda inside a template is invisible to review.
- A kind check moves a mistake from the user's build to the generator run: a type passed where a name belongs, or a `;` left in a statement, fails when the writer runs.
- A missing call paren or a mismatched accessor name in a template compiles when both sides exist. Passing the pieces as typed placeholders and keeping parentheses in the template leaves one place to read.
- Stale compiled classes make a green run mean nothing about the source.

## When to Apply

- Writing or editing any `*SourceMapping`, or a new `FormatBridge` that emits Java: build the tree with `J`, and pass every type, name, string and sub-expression as a typed placeholder.
- Reviewing generator changes: reject a template that holds `;`, a brace, a quote, or a leading `return` or `throw`; a type or name written as text; a `new` of a node record; and a `J.unchecked` without its reason comment. Ask for the `J` factory or the typed argument instead.
- Whenever a generated type unexpectedly renders fully qualified (look for a short-name collision, or a type written as text), or a verification result disagrees with the source.

## Examples

Each example is built from the call shapes in `generator/src/main/java`. The names it uses that are not `J` (`RUNTIME_WIRING_BUILDER`, `GRAPHQL_FILE_WIRING`, `TypeRefs`) are constants of the generator.

Types and members (`GraphQlWiringSourceMapping.render`):

```java
Method.Builder configure =
    J.method("configure")
        .override()
        .public_()
        .param(RUNTIME_WIRING_BUILDER, "wiring")
        .javadoc(
            J.doc(
                "Registers the data fetchers, type resolvers and enum values of @S0.",
                file.fileName()));
ClassSpec.Builder wiring =
    J.classType(TypeRef.named(pkg, className))
        .public_()
        .final_()
        .javadoc(
            GeneratedDocs.type(
                null,
                J.doc(
                    "GraphQL wiring for @S0: its data fetchers, type resolvers and enum"
                        + " values.",
                    file.fileName())))
        .implement(GRAPHQL_FILE_WIRING)
        .method(configure.build());
return GeneratedFiles.javaSource(pkg, wiring.build(), formatter);
```

A record component with a constraint annotation (`RecordSourceMapping.toSource`):

```java
RecordSpec.Builder record =
    J.record(m.type())
        .public_()
        .javadoc(
            GeneratedDocs.type(
                m.comment(), J.doc("Auto-generated record for the @S0 proto message.", m.name())));
var comp = J.component(TypeRef.STRING, f.javaName());
comp.annotation(Annotation.NULLABLE);
record.component(comp.build());
```

Statements and a block lambda (`GraphQlWiringSourceMapping.unionWiring`):

```java
List<Element> body = new ArrayList<>();
body.add(J.local(TypeRef.OBJECT, "object", "env.getObject()"));
body.add(
    J.ifThen("object instanceof @T0", javaType)
        .body(J.ret("env.getSchema().getObjectType(@S0)", c.typeName()))
        .build());
body.add(J.throwing("new @T0(@S1 + object)", ILLEGAL_STATE, "Unexpected " + u.name() + " value: "));
return J.blockLambda(List.of("env"), body);
```

Expressions, with a sub-expression and a lambda (`GraphQlWiringSourceMapping.wireType` and `withFetcher`):

```java
return J.raw("wiring.type(@S0, @E1)", name, J.lambda("type", typeBody));
return J.raw("@E0.@N1()", source, f.javaName());
```

A loop with a switch (`MapEntryCodecSourceMapping`):

```java
J.whileLoop("true")
    .body(
        J.local(TypeRef.Primitive.INT, "tag", "@T0.readTag(in)", TypeRefs.WIRE),
        J.ifThen("tag == 0").body(J.breakLoop()).build(),
        J.switchOn("@T0.tagFieldNumber(tag)", TypeRefs.WIRE)
            .caseArm("1", J.expr("@N0 = in.readInt32()", "key"))
            .defaultBody(J.expr("unknown.add(in, tag)"))
            .build(),
        J.blank())
    .build();
```

Annotations (`RecordSourceMapping`):

```java
J.annotation(TypeRefs.SIZE, J.arg("min", J.lit("1")), J.arg("max", J.lit("64")));
J.annotation(TypeRefs.PATTERN, J.arg("regexp", J.str("[a-z]+")));
J.annotation(TypeRef.of("com.fasterxml.jackson.annotation.JsonIgnore"));
J.arg("using", J.classLit(serializerType));
J.suppressWarnings("NullAway");
```

Javadoc (`RecordSourceMapping.recordDescription` and `compactConstructorDoc`):

```java
Javadoc description = J.doc("Auto-generated record for the @S0 proto message.", m.name());
return description.blockTag(
    "param", "jsonExtras retained unknown JSON properties, keyed by property name.");

J.doc("Decodes a @T0.", messageType).paragraph().sentence("Unknown fields are kept.");
J.doc("Checks and normalizes the components.")
    .sentenceIf(hasStrict, "A null non-nullable component is a constraint violation.");
```

Rejected at construction (each line is a separate failing call, shown with its reason):

```java
J.expr("items.clear();");                         // a ';' in statement text
J.ret("return items");                            // a leading 'return': pass only the value, J.ret("items")
J.raw("\"\"");                                    // a double quote: pass a String through @S0
J.raw("@T0.of(@N1)", "java.util.List", "items");  // @T0 needs a TypeRef
J.raw("@N0.size()", TypeRef.STRING);              // @N0 takes an identifier String, not a TypeRef
J.raw("@N0", "class");                            // a reserved word
J.raw("@N0", "items", "extra");                   // argument 1 is not referenced
J.raw("@E0 + 1", TypeRef.STRING);                 // @E0 rejects a TypeRef: use @T0
J.doc("Uses {@link Foo}.");                       // a literal {@link in doc text
```

The rule at the call site (`GraphQlWiringSourceMapping.stubOf`):

```java
return J.raw("@T0.builder().@N1(@E2).build()", target, keyMethod, id);
// not: J.raw("Pet.builder()." + key + "(" + id + ").build()")
```

## Related

- `docs/plans/2026-12-05-001-refactor-codegen-dsl-consistency-plan.md`: the plan that locked the DSL to `J` (units U0 to U9).
- `docs/plans/2026-12-05-001-javadoc-diff-shapes.md`: the Javadoc shapes recorded in the diff for that refactor, with the normalization used for each.
- `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`: the bridge whose wiring is built this way; PR #27 (merged).
- `docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md`: the short-name rule generated code must satisfy.
- `docs/solutions/design-patterns/native-well-known-type-generation.md`: the WKT bridge calls that writers emit.
- `docs/plans/2026-11-10-001-refactor-codegen-ast-plan.md`: the plan that introduced the AST (historical; its `Expression` nodes no longer exist).
