---
title: "Generate Java through the codegen source AST: RawExpr templates, no strings built from syntax"
date: "2026-11-29"
last_refreshed: 2026-12-01
category: "docs/solutions/design-patterns"
module: "bijnagte.recordbuf.codegen + bijnagte.recordbuf.plugin.core"
problem_type: design_pattern
component: codegen
severity: medium
applies_when:
  - "Adding or changing a generator writer that emits Java (a *SourceMapping class)"
  - "Emitting a lambda, a string literal, a conditional or a throw from generator code"
  - "A generated type name renders fully qualified, or a generated import is missing or wrong"
  - "Verifying a source-level generator fix when a build looks up to date but the behavior did not change"
tags:
  - codegen
  - source-ast
  - raw-expr
  - type-ref
  - verification
---

# Generate Java through the codegen source AST: RawExpr templates, no strings built from syntax

## Context

Every generated Java file (records, codecs, the Avro converter, the GraphQL wiring) is a tree from `:recordbuf-codegen`, in `codegen/src/main/java/bijnagte/recordbuf/codegen/source`. `SourceRenderer` renders it and a formatter lays it out. The old JavaWriter string path and the intermediate `Expression` node tree are gone (commit `ddd45ca`, "drop Expression AST"), as is `AvroConverterGenerator`. This note replaces the migration note that taught those removed APIs. The migration is done, so its two lasting lessons are kept here: no string-concatenation path may remain, and a clean build is the only proof that the source tree is what ran.

## Guidance

**1. Build the type tree with specs.** A writer returns a spec, not text: `RecordSpec.named(...)` (`codegen/.../source/RecordSpec.java:38`, used by `RecordSourceMapping.toSource`, `generator/.../core/RecordSourceMapping.java`) or `ClassSpec.named(...)` (`ClassSpec.java:44`) with `Method.named(...)` (`Method.java:46`) members. Render the top spec through `GeneratedFiles.javaSource(pkg, protoFileName, top, formatter)` (`generator/.../core/GeneratedFiles.java`), which wraps it in a `JavaFile` under the generated-by header and calls `SourceRenderer.render`. `AvroConverterSourceMapping.generate` still builds a `JavaFile` and calls `SourceRenderer.render(javaFile, formatter)` directly.

**2. Statements are elements.** A method body is a `List<Element>`, a sealed set (`Element.java:21-22`): `LocalVar`, `If`, `While`, `For`, `Switch`, `Try`, `Return`, `Throw`, `ExprStatement`, `Comment`, plus `Fragment`, a verbatim line for syntax the set does not model yet. Use the factories `Element.expr(template, args...)` (`:58`), `Element.ret(template, args...)` (`:33`), `Element.throwOf(...)` (`:45`) and `LocalVar.builder(type, name).assigned(expr)` (`LocalVar.java:27`). The renderer owns braces, semicolons and layout, so a template never contains `return`, `;` or `{`.

**3. Expressions are `RawExpr` templates.** `RawExpr.of(template, args...)` (`RawExpr.java:47`) substitutes `@N` placeholders with positional args and `@@` for a literal `@` (`:15-16`). An out-of-range `@N` fails at construction (`:50-58`). Each arg is a `TypeRef`, a nested `RawExpr` or another `Formattable`, rendered at render time; a `String` arg is inserted verbatim (`:135-140`). Only `Formattable` args contribute types to the import set (`:126-133`). So types, identifiers (method and accessor names), literals and sub-expressions all go in as `@N` arguments, never concatenated into the template.

**4. Two nodes cover what a template cannot.**
- `Lambda.expr(param, expr)` and `Lambda.block(param, elements...)` (`Lambda.java:36,46`). A block lambda holds `Element`s, so its statements get the same layout as any method body.
- `StringLiteral` (`StringLiteral.java:13`) escapes backslashes, quotes and line breaks. Pass it as an argument instead of writing quotes into a template.

**5. Types resolve at render time through `TypeRef` and `TypeCollector`.** A `TypeRef` holds a fully qualified name (`TypeRef.of("pkg.Name")`, `TypeRef.named(pkg, name).sub("Inner")`). `java.lang` and same-package types render bare, other types are imported, and a short name shared by two distinct types renders fully qualified everywhere (`TypeRef.java:23-26`). `TypeCollector` (`TypeCollector.java:47`) gathers the whole file's references first, then finalizes (`:37-44`); `SourceRenderer.render` runs collect, `finalizeResolution`, render (`SourceRenderer.java:76-91`). A hand-written `"java.util.List"` or `"List"` in a template skips this: no import, no collision handling.

**6. A formatter finishes the file.** The renderer emits no indentation (`SourceRenderer.java:71-75`). The `Formatter` SPI (`Formatter.java:21`) keeps `:recordbuf-codegen` formatter-free; the generator passes the Google Java Format one (`GoogleJavaFormatter.getInstance()`, the `CodeGenerator` default; `verify` passes `Formatter.IDENTITY`) so the output is format-clean.

**7. Rule: no statement syntax and no concatenated type refs, identifiers or literals inside strings.** The GraphQL wiring's first draft built its Java by string concatenation and was rejected in review (`docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`, decision 3). `GraphQlWiringSourceMapping` states the rule in its class Javadoc and follows it. `AvroConverterSourceMapping` is the older mapping: much of it follows the rule (`toRecordField`), but it still splices accessor and setter names into templates (`mapToRecord`, `mapValueToRecord`) and writes lambdas inside template text (`toRecordField`). Treat those as the style to retire, not to copy.

**8. Verify from a clean build.** A fix to a writer is proven only by a build that recompiles from source and regenerates the fixtures. Gradle's `build/` output is rebuilt by `clean`, but the per-module `bin` directories some IDEs compile into (for example `generator/bin`, `codegen/bin`; build output, ignored by `.gitignore:4`) are not touched by `./gradlew clean`. A class left there can run in place of the changed source, so a fixed bug can look unfixed or a broken one fixed. Before calling a writer change verified:

```bash
find . -name bin -type d -not -path "*/build/*" -not -path "*/src/*"   # IDE output dirs
rm -rf */bin                                                            # drop them
./gradlew clean build                                                   # recompile + regenerate fixtures
```

Do the same before deleting any fallback or alternate emit path, so the suite exercises the surviving path alone.

## Why This Matters

- Concatenated strings bypass the import and collision logic, so they compile in one package and break in another. They also hide syntax errors until the generated code is compiled, and a quoted name or a lambda inside a template is invisible to review.
- A missing call paren or a mismatched accessor name in a template compiles when both sides exist. The earlier migration hit this with a bridge call whose parentheses went missing, and only a clean rebuild exposed it. Passing the pieces as `@N` args and keeping parentheses in the template leaves one place to read.
- Stale compiled classes make a green run mean nothing about the source.

## When to Apply

- Writing or editing any `*SourceMapping`, or a new `FormatBridge` that emits Java.
- Reviewing generator changes: reject a template that holds `return`, `;`, `{`, a quote character or a type name, and ask for a `Lambda`, `StringLiteral` or `TypeRef` argument.
- Whenever a generated type unexpectedly renders fully qualified (look for a short-name collision, or a type written as text), or a verification result disagrees with the source.

## Examples

A wiring statement built from nodes (`GraphQlWiringSourceMapping.wireType` and `withFetcher`):

```java
RawExpr.of("wiring.type(@0, @1)", literal(name), Lambda.expr("type", typeBody));
RawExpr.of("@0.dataFetcher(@1, @2)", receiver, literal(field), fetcher);
```

A block lambda with statements as elements (`GraphQlWiringSourceMapping.edgeFetcher`):

```java
fetcherOf(
    LocalVar.builder(id.type(), "id").assigned(read),
    Element.ret("id == null ? null : @0", resolved));
```

A conditional and a throw with a literal argument (`GraphQlWiringSourceMapping.unionWiring`):

```java
new If.Builder(RawExpr.of("object instanceof @0", javaType))
    .body(Element.ret("env.getSchema().getObjectType(@0)", literal(c.typeName())))
    .build();
Element.throwOf("new @0(@1 + object)", ILLEGAL_STATE, literal("Unexpected " + u.name() + " value: "));
```

The rule at the call site: pass the type as `@0`, not as text.

```java
RawExpr.of("@0.builder().@1(@2).build()", target, keyMethod, id);   // GraphQlWiringSourceMapping.stubOf
// not: RawExpr.of("Pet.builder()." + key + "(" + id + ").build()")
```

## Related

- `docs/solutions/design-patterns/graphql-format-bridge-opt-in-design.md`: the bridge whose wiring is built this way; PR #27 (merged).
- `docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md`: the short-name rule generated code must satisfy.
- `docs/solutions/design-patterns/native-well-known-type-generation.md`: the WKT bridge calls that writers emit.
- `docs/plans/2026-11-10-001-refactor-codegen-ast-plan.md`: the plan that introduced the AST (historical; its `Expression` nodes no longer exist).
