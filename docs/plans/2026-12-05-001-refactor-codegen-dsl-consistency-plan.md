---
title: Codegen DSL Consistency, Discoverability and Correctness - Plan
type: refactor
date: 2026-12-05
topic: codegen-dsl-consistency
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Codegen DSL Consistency, Discoverability and Correctness - Plan

## Goal Capsule

- **Objective:** Give the `:recordbuf-codegen` source DSL one convention per concept, one discoverable entry point for generator code, and typed templates (for code and Javadoc) that reject invalid Java when the node is constructed.
- **Product authority:** The repo owner (generator author). The DSL is internal: `:recordbuf-codegen` is not published, so every call site in `:recordbuf-generator` may be migrated.
- **Authority order:** This plan's Product Contract, then `AGENTS.md` (project rules: `-Werror`, Error Prone, NullAway, Checkstyle, Spotless, frozen goldens), then the Planning Contract below.
- **Stop conditions:** Stop and surface the problem if any of these happens:
  - A golden file's content would change.
  - The JaCoCo minimums would need lowering.
  - A generated-source diff appears that the stricter DSL does not explain.
  - A mapping cannot be expressed without a second escape hatch.
- **Execution profile:** Land the surface first, then migrate one mapping group per unit, then lock down. `./gradlew build` stays green after every unit. The generated-source diff must be empty in U0–U4 and show only recorded shapes in U5–U8.
- **Open blockers:** None. The sites a mechanical placeholder rewrite cannot handle are inventoried, each with a treatment, under Known special sites in the Planning Contract.

---

## Product Contract

Product Contract preservation: R1–R19, AE1–AE6 and the Key Decisions are unchanged except for five requirements. R9 adds the literal kind `L`. R11 also removes bare `String` elements of `CommaList`, because a bare string is another unchecked splice. R15 now lists the escapes: `*/`, a unicode escape, a line starting with `@`, `{@`, and the existing HTML escaping. R16 is scoped to the generated-file marker in Javadoc, because other generated files (the package-info comment, the Avro converter file comment, the GraphQL schema, the JSON schema) keep the marker outside Javadoc. R19 states when a diff is allowed: no existing generated file changes before U5. The target sample now shows the indexed placeholder form (`@N0`), the Summary and the sample intro list the literal kind, and the Outstanding Questions answered in planning were moved into the Planning Contract.

### Summary

Every codegen node gets one uniform factory convention, and a single facade becomes the only way generator code builds nodes.
Expression and Javadoc templates use typed placeholders (type, name, string, literal, sub-expression) that are checked at construction, and each node offers only the modifiers that are legal for it.
All escape hatches go except one explicit, greppable one, and generated Java stays byte-identical except for reviewed diffs.

### Problem Frame

The DSL grew node by node, so the same concept has different shapes.
Entry points are `Method.named`, `Component.type`, `LocalVar.builder`, `Param.of`, `If.condition`, `Switch.on`, `For.enhanced`, `Javadoc.builder` and `Constructor.builder`, plus a public `new If.Builder(...)` used at four sites.
Statement factories live on `Element` (`expr`, `ret`, `throwOf`, `local`, `comment`), and the other nodes keep their factories on their own classes.
Type arguments come both as `TypeRef` and as String FQNs (`extendsFqn` next to `extend`, `Element.local(String fqn, ...)` next to `LocalVar.builder(TypeRef, ...)`).
An author has to know the class name before autocomplete helps.

The DSL also accepts invalid Java.
Builders offer `Constructor.static_()`, `Constructor.final_()`, `Method.sealed_()` and `Component.sealed_()`.
Locals are declared as strings (`Element.expr("int size = getSerializedSize(v)")`).
`RawExpr` inserts `String` arguments verbatim, so identifiers and type names bypass import resolution.
`AvroConverterSourceMapping` still splices accessor names and lambdas into template text, which is the style `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md` marks for retirement.

Javadoc is the weakest part.
`Javadoc` holds one raw `String`, and call sites build it with `+`, ternary fragments and hand-placed `"\n"`; `RecordSourceMapping`'s compact-constructor doc has three conditional clauses.
Names go in as plain text, backtick markdown appears in classic Javadoc, and the generated-file marker is prepended by hand at some sites and by `GeneratedDocs.type` at others.
The renderer HTML-escapes `<`, `>` and `&`, but nothing guards a proto comment containing `*/` or a line starting with `@`.

### Key Decisions

- **Typed placeholders, not more expression nodes.** A placeholder states the kind of its argument: type, name, escaped string or sub-expression. The template then states what each slot is, and a wrong argument fails at construction. Adding call, field-access, `new` and ternary nodes was rejected because it would bring back the `Expression` tree that was removed in `ddd45ca`.
- **Correctness is tiered.** Structural legality is enforced by types: a node exposes only its legal modifiers, and a local is declared only through the local-variable node. Template content is checked at construction: argument kinds, statement syntax and quotes.
- **One template language for code and Javadoc.** In a doc, a type placeholder renders `{@link}` and takes part in import and collision resolution, and a name placeholder renders `{@code}`. Plain text is escaped. Conditional clauses become separately appended sentences.
- **Facade plus uniform per-node convention, with the facade enforced in generator code.** Node factories remain for codegen's own code and tests. Generator code must go through the facade, and a build check fails a direct node-factory call.
- **One escape hatch.** A single explicit unchecked-template entry point stays for syntax the DSL cannot express. It is greppable and visible in review. Every other escape is removed.
- **Output is identical by default.** Any change to generated Java is a reviewed diff caused by the stricter DSL. Javadoc is where most diffs are expected, because `{@code}` and `{@link}` replace plain names and backticks.

### Requirements

**Uniform construction**

- R1. Every node has one factory convention: a declaration node is created by name, and a value or statement node by its content. No public `Builder` constructors remain.
- R2. Every type-position parameter takes a `TypeRef`. String-FQN overloads are removed.
- R3. Builder methods that mean the same thing have the same name on every node (Javadoc, annotations, body, extends, implements, permits).

**Discoverability**

- R4. A single facade exposes a factory for every node, so typing the facade name and a dot lists the whole DSL.
- R5. Generator code builds nodes only through the facade, and a build check enforces it. Codegen's own code and tests are exempt.
- R6. Each facade entry and node has Javadoc that describes current behavior and one usage example. Narration of past designs is removed.

**Correctness**

- R7. Each node exposes only the modifiers Java allows on that declaration kind.
- R8. Local variables are declared only through the local-variable node, including `var` locals, so declarations no longer appear in expression text.
- R9. Templates use typed placeholders for a type, a name, an escaped string literal, a literal value and a sub-expression. A placeholder given the wrong argument kind fails at construction.
- R10. Template text that contains statement syntax (`return`, `;`, braces) or quote characters fails at construction.
- R11. `RawExpr` no longer accepts bare `String` arguments. `Fragment`, the String-taking `Element` statement factories and bare `String` elements of `CommaList` are removed.
- R12. Exactly one explicit unchecked-template entry point remains, and the current call sites that need it are listed in the plan.

**Javadoc**

- R13. Javadoc is built from the same typed templates as code, with no string concatenation at call sites.
- R14. In Javadoc, a type placeholder renders as `{@link}` and joins the file's import and collision resolution. A name placeholder renders as `{@code}`.
- R15. A proto comment is embedded as user text that is always escaped. That includes `*/`, a unicode escape (`\u`), a line starting with `@`, `{@`, and the existing HTML escaping.
- R16. The generated-file marker in Javadoc and the fallback description have one owner. No call site prepends them.
- R17. Conditional doc content is added as separate sentences or paragraphs, not as ternary string fragments.

**Migration**

- R18. Every DSL call site in `:recordbuf-generator` is migrated, `AvroConverterSourceMapping` included.
- R19. Generated Java is byte-identical before and after, except for diffs recorded in the diff-shape ledger and reviewed in the change. No existing generated file changes before U5.

### Acceptance Examples

- AE1. **Covers R9.** Given `J.ret("@T0.of()", "java.util.List")`, construction fails with an error naming the `@T0` slot and the `String` argument.
- AE2. **Covers R10.** Given `J.expr("return x;")`, construction fails and points the author to the return statement factory.
- AE3. **Covers R7.** `J.constructor().static_()` does not compile.
- AE4. **Covers R14.** `J.doc("Decodes a @T0.", messageType)` renders `Decodes a {@link Pet}.` and adds the import, or renders the fully qualified name when short names collide.
- AE5. **Covers R15.** A proto comment `see a */ b` renders inside a well-formed Javadoc block that the generated file compiles with, and doclint passes.
- AE6. **Covers R19.** Running the fixture generation before and after migration and diffing the generated sources shows only the diffs listed in the change.

### Target DSL Sample

The sample shows how call sites are meant to read. Exact method names are settled during implementation under the naming rules in the Planning Contract.
A placeholder is `@` + kind letter + argument index: `T` type, `N` name, `S` string literal, `L` literal value, `E` sub-expression.

A gRPC descriptor accessor, with an identifier in Javadoc and a constant name passed as text:

```java
// Today
grpc.method(
    Method.named("get" + JavaNames.cap(methodName(rpc)) + "Method")
        .public_()
        .static_()
        .returnType(methodDescriptorType(rpc))
        .javadoc(Javadoc.builder().text("The descriptor of the ", rpc.name(), " rpc.").build())
        .body(Element.ret("@0", constantName(rpc)))
        .build());

// Target
grpc.method(
    J.method("get" + JavaNames.cap(methodName(rpc)) + "Method")
        .public_()
        .static_()
        .returns(methodDescriptorType(rpc))
        .javadoc(J.doc("The descriptor of the @N0 rpc.", rpc.name())) // renders {@code SayHello}
        .body(J.ret("@N0", constantName(rpc)))
        .build());
```

Locals declared as nodes instead of expression text, and template arguments with stated kinds:

```java
// Today
Element.expr("var out = @0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM),
Element.expr("int size = getSerializedSize(v)"),
Element.expr("out.@0(1, @1)", ScalarCodec.encodeCall(keyWire), keyArg),

// Target
J.var("out", "@T0.newInstance(buf)", TypeRefs.CODED_OUTPUT_STREAM), // still renders `var out = ...`
J.local(INT, "size", "getSerializedSize(v)"),
J.expr("out.@N0(1, @E1)", ScalarCodec.encodeCall(keyWire), keyArg),
```

A reused argument keeps its index: `J.ret("@T0.newStub(@T0::new, channel)", stub)`.

A conditional with a string literal, with no `StringLiteral` wrapper and no public `Builder` constructor:

```java
// Today
new If.Builder(RawExpr.of("object instanceof @0", javaType))
    .body(Element.ret("env.getSchema().getObjectType(@0)", literal(c.typeName())))
    .build();

// Target
J.ifThen("object instanceof @T0", javaType)
    .body(J.ret("env.getSchema().getObjectType(@S0)", c.typeName())) // @S escapes and quotes
    .build();
```

Javadoc with conditional sentences and one marker owner, replacing `+` and ternaries:

```java
// Today
Javadoc.builder()
    .text(
        GeneratedFiles.MARKER
            + " Checks and normalizes the components on every construction"
            + " path (a direct `new`, the builder, the JSON creator and decode):"
            + (hasStrict ? " a null non-nullable or not_null component is a constraint violation," : "")
            + (hasCollections ? " null repeated and map components become immutable empty collections," : "")
            + ...)
    .build();

// Target
Javadoc doc =
    GeneratedDocs.generated(
            "Checks and normalizes the components on every construction path"
                + " (a direct @N0, the builder, the JSON creator and decode):",
            "new")
        .sentenceIf(hasStrict, "A null non-nullable or not_null component is a constraint violation.")
        .sentenceIf(hasCollections, "Null repeated and map components become immutable empty collections.")
        .sentenceIf(
            jackson,
            "Null well-known-type components with a zero value become that zero, and the"
                + " retained-JSON-properties map becomes a fresh mutable map.")
        .sentence("A null carrier becomes empty().");
if (hasStrict) {
  doc =
      doc.blockTag(
          "throws",
          "jakarta.validation.ConstraintViolationException naming each null non-nullable or not_null component");
}
```

In the target, `+` only joins literal template text to fit the line width. It never splices in a value.
A proto comment goes through the same owner and is always escaped: `GeneratedDocs.type(f.comment(), J.doc("The @N0 record.", name))`.

Rejected at construction, or not compiling:

```java
J.expr("return x;");                    // statement syntax in a template
J.ret("@T0.of()", "java.util.List");    // @T given a String, not a TypeRef
J.ret("@S0", someTypeRef);              // @S given a TypeRef, not text
J.constructor().static_();              // does not compile: no such modifier
Method.named("x");                      // does not compile outside codegen: node factories are not public
```

The single escape is the only way to skip the checks: `J.unchecked("...")`, and every use is listed in the change.

### Success Criteria

- No bare-string type reference, String-FQN overload or `Fragment` remains in generator code.
- No Javadoc call site builds text with `+` on values, ternaries or a hand-written marker.
- Generator code calls node factories only through the facade, and the build check is green.
- Codegen tests cover each construction-time rejection (wrong kind, statement syntax, quotes) and the `*/` doc case.
- `./gradlew build` is green, and the generated-source diff contains only the reviewed entries.

### Scope Boundaries

- Typed nodes for method calls, field access, `new`, ternaries or assignment. Rejected in favor of typed placeholders.
- Changes to the renderer, formatter or import resolution, except what Javadoc `{@link}` resolution needs.
- Moving the generator's shared type constants (`TypeRefs`) into codegen or exposing them from the facade.
- Publishing `:recordbuf-codegen` as a library.
- Readability work not driven by consistency or correctness, such as removing nested `.build()` calls.
- Detecting a dotted type name in template text. A heuristic would misfire on member chains, and `@T` slots already route types through resolution.

### Dependencies / Assumptions

- The `*/` and leading-`@` proto-comment break is inferred from the renderer's escaping, which handles only `<`, `>` and `&`. A fixture must confirm it before the fix is counted as a bug fix.
- The JSON goldens pin serialized data, not source text, so R19 needs its own before-and-after generated-source diff. It is not covered by the existing gates.
- Checks that reject syntax by scanning template text must not reject legitimate content such as `::` method references or lambda arrows inside a sub-expression.

### Sources / Research

- `codegen/src/main/java/bijnagte/recordbuf/codegen/source/` (41 node types), `codegen/src/main/java/bijnagte/recordbuf/codegen/SourceRenderer.java` (`javadoc`, `escapeHtml`, the collect pass).
- Call sites with the heaviest DSL use: `generator/.../avro/AvroConverterSourceMapping.java`, `generator/.../core/InteropSourceMapping.java`, `generator/.../core/CodecSourceMapping.java`, `generator/.../core/RecordSourceMapping.java`, `generator/.../core/ScalarCodec.java`, `generator/.../graphql/GraphQlWiringSourceMapping.java`, `generator/.../grpc/GrpcServiceSourceMapping.java`.
- `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`: the current template rule and the Avro mapping marked for retirement.
- `docs/plans/2026-11-10-001-refactor-codegen-ast-plan.md`: the original hand-written builder and closed-idiom AST design.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **The facade is enforced by visibility plus one Checkstyle rule.** The facade class `J` lives in `bijnagte.recordbuf.codegen.source`, next to the nodes. In U8, static node factories and `Builder` constructors become package-private, so generator code reaches them only through `J`. Visibility cannot hide two things: a record keeps its public canonical constructor, and a static method on an interface is implicitly public. So U8 also:
  - Deletes the static factories on the `Element` and `ArgValue` interfaces and exposes their replacements on `J`: the statement factories under their `J` names, and `J.lit`, `J.classLit` and `J.str` for annotation argument values.
  - Adds a Checkstyle `IllegalInstantiation` rule. Its `classes` are every node record in `bijnagte.recordbuf.codegen.source`, for example `LocalVar`, `Case`, `Arg`, `StringLiteral`, `BinaryLiteral`, `RawExpr`, `JavaFile` and `Javadoc`. A new node record must be added to the list. The rule applies to the generator module's sources only (main and test), through a suppression or a second config scoped to that module. The implementer picks the mechanism, but the rule must fail `./gradlew build` on `new LocalVar(` in generator code. Codegen's own code and tests stay exempt.

  Together these are the R5 build check. No new tool is needed: there is no ArchUnit in the build, and Checkstyle cannot ban a static call on one class while allowing the class as a type, but it can ban `new`, and the factories no longer exist outside `J`. Node types and their `Builder` types stay public because `J` returns them. Codegen tests outside the package switch to `J` or move into it.

  Direct constructions that exist today and migrate in U5–U7 (verified by grep, file only): `new LocalVar(` in `RecordSourceMapping` and `CodecSourceMapping`; `new Case(` in `CodecSourceMapping`; `new Arg(` in `RecordSourceMapping`; `new StringLiteral(` in `GrpcServiceSourceMapping` and `GraphQlWiringSourceMapping`; `new BinaryLiteral(` in `GrpcServiceSourceMapping`; `new If.Builder(` in `CodecSourceMapping` and `GraphQlWiringSourceMapping`; `new JavaFile(` in `GeneratedFiles` and `AvroConverterSourceMapping`.
- KTD2. **`TypeRef` is a value, not a node.** `TypeRef.of`, `TypeRef.named` and the generator's `TypeRefs` constants stay public and outside the facade. R2 applies to the parameters that take a type, not to how a `TypeRef` is built.
- KTD3. **Placeholder syntax is `@` + kind + index.** The forms are `@T0`, `@N1`, `@S2`, `@L3`, `@E4`, and `@@` still means a literal `@`. Of the 509 templates, 59 reuse an argument and 44 use arguments out of order, so a purely sequential syntax would force argument duplication and a non-mechanical rewrite. Keeping the index makes each migration a local rewrite of `@N` into `@<kind>N`.
- KTD4. **Kinds check runtime argument types at construction.**
  - `T`: a `TypeRef`.
  - `N`: a `String` that is a valid Java identifier. A dotted chain of identifiers is also accepted, for `this.x` and `dec.in`. A reserved word is rejected (`JavaKeywords.isReserved`, checked per segment), except `this`, `super` and `new`.
  - `S`: a `String`, rendered as an escaped literal. This takes over from `StringLiteral` at call sites.
  - `L`: a literal value. `Integer`, `Long`, `Boolean` and `Character` render through `String.valueOf` (a `Long` gets no `L` suffix). Anything else is rejected. Implemented deviation: `@L` accepts `Integer` and `Boolean` only, and `Long` and `Character` are rejected, because `String.valueOf` yields no `L` suffix and no quotes for them.
  - `E`: any `Formattable` (`RawExpr`, `Lambda`, `StringLiteral`, `BinaryLiteral`, and so on). A `TypeRef` is rejected: use `@T`.

  The same argument used under two different kinds is rejected. The error names the template, the slot and the argument's class.

  Grammar rules:
  - An `@` that is not followed by a kind letter and a digit is literal text, so `@Nullable` and `@Override` stay text.
  - A template that mixes legacy `@0` and kinded placeholders is rejected.
  - An argument that no placeholder references is rejected.
  - Index digits are greedy: `@T10` is index 10. Text that starts with a digit right after a placeholder cannot be written; pass it as an `@L` argument.
- KTD5. **Template text checks run on every template built through `J`.** Such a template is checked for these, outside of `@@`:
  - `;`
  - `{` or `}`
  - a double quote
  - a leading `return` or `throw` keyword, matched as a whole word (`returnValue` and `throwable` pass)

  The legacy entry points (`RawExpr.of`, the `Element` statics, digit placeholders such as `@0`) skip the check until U8 removes them. Mappings can then migrate one at a time without a flag day. Existing legacy templates such as `RawExpr.of("\"\"")` keep working until their mapping moves. Once a site moves to `J`, its text is checked even when it has no placeholder, as with `"tag == 0"`.
- KTD6. **The single escape is `J.unchecked(template, args...)`.** It takes kinded placeholders but skips the text checks in KTD5. Each use carries a one-line comment giving the reason, and the change description lists every use (R12). There is no unchecked statement form; every statement is a modeled node. Known special sites states the only expected candidates.
- KTD7. **Two new statement nodes replace `Fragment`.** `Break` renders `break;`. `BlankLine` renders an empty body line. Today `Element.of("")` is used at three sites (`MapEntryCodecSourceMapping`, and `AvroConverterSourceMapping` twice) and `Element.of("break;")` at three (`MapEntryCodecSourceMapping`, and `CodecSourceMapping` twice). The one assignment fragment (`this.unknownFields = x.unknownFields;` in `RecordSourceMapping`) becomes an expression statement. This keeps the output identical where the fragments were. The `SourceAstClosednessTest` list changes on purpose: `Fragment` comes out, and `Break` and `BlankLine` go in.
- KTD8. **Javadoc becomes an immutable sequence of typed segments, rendered with the resolution context.** `J.doc` returns a `Javadoc`, and `sentence`, `sentenceIf`, `lineBreak`, `paragraph` and `blockTag` return new `Javadoc` instances, so there is no `build()`. The segment kinds are:
  - template text, escaped
  - a `{@link}` for a type
  - a `{@code}` for a name or string
  - plain text for a literal value
  - an embedded proto comment, always escaped
  - a line break (`lineBreak()`)
  - a paragraph break (`paragraph()`): a blank ` *` line, and the next text starts with `<p>`
  - a block tag (`blockTag(name, template, args...)`): its own line, after a blank ` *` line, as the compact-constructor `@throws` is today

  Doc kinds: `T` renders `{@link erasure}` (a primitive or array type is rejected), `N` and `S` render `{@code}`, `L` renders plain text, and `E` is rejected because a doc has no expressions. A literal `{@link` or `{@code` in doc template text is rejected: use `@T` or `@N`. `{@code}` content from `@N` or `@S` is rejected when its braces are unbalanced, and also when it contains `*/` or `\u`, because entities are not interpreted inside `{@code}` and those two cannot be escaped there.

  Escaping applies per segment. Plain text keeps the existing `<`, `>` and `&` escaping. Text inside `{@code}` and `{@link}` is not HTML-escaped. In plain text and proto comments:
  - `*/` becomes `*&#47;`.
  - `\u` becomes `&#92;u`. javac processes unicode escapes inside comments, so a proto comment such as `C:\users` is a compile error today.
  - `{@` becomes `&#123;@`.
  - A proto-comment line whose first non-whitespace character is `@` gets `&#64;` for it, keeping the indent.

  `SourceRenderer`'s collect pass walks Javadoc segments, so a `{@link}` type joins import and collision resolution (R14). A `{@link}` renders the type's erasure, because a Javadoc link cannot carry generic arguments.
- KTD9. **One owner for the marker in Javadoc, on the generator side.** `GeneratedDocs` gains `generated(template, args...)`. It returns a `Javadoc` that starts with `GeneratedFiles.MARKER`, then a line break, then the description. `type(protoComment, fallback)` takes a `Javadoc` fallback and joins the marker and the fallback the same way, which preserves today's `MARKER + "\n" + description`. No other Javadoc site mentions `MARKER`. `GeneratedFiles.MARKER` stays public for the non-Javadoc files that use it: the package-info comment in `GenerationRun`, the file comment in `AvroConverterSourceMapping`, `GraphQlSchemaGenerator` and `JsonSchemaGenerator`. `JavaFile.header` is never read by `SourceRenderer` (it renders only the package, imports and the top type), so U5 deletes `JavaFile.header` and `GeneratedFiles.header`. Generated output does not change.
- KTD10. **Naming rules for R1 and R3.** Each rule names its target:
  - Facade factories are named by what they build, from the table below.
  - Builder methods use one verb per concept on every node: `javadoc`, `annotation`, `body`, `extend`, `implement`, `permit`, `returns`, `param`, `thrown`.
  - Modifier toggles keep the trailing-underscore style (`public_()`, `static_()`), since the keywords cannot be method names. `override()` and `deprecated()` are annotation sugar, not modifiers, and keep their names without the boolean parameter.
  - A builder with a single required part takes it in its factory.

  The facade table. The names are this plan's choice; the implementer may change one only to avoid a clash.

  | Group | Factory | Builds | Notes |
  |---|---|---|---|
  | Declarations | `J.classType(TypeRef)` | `ClassSpec` builder | `class` is a keyword |
  | | `J.record(TypeRef)` | `RecordSpec` builder | |
  | | `J.enumType(TypeRef)` | `EnumSpec` builder | |
  | | `J.interfaceType(TypeRef)` | `InterfaceSpec` builder | |
  | Members | `J.method(name)` | `Method` builder | |
  | | `J.constructor()` | `Constructor` builder | visibility only; `compact()` stays |
  | | `J.component(type, name)` | `RecordComponent` builder | builds `Component`; annotations and Javadoc only |
  | | `J.field(type, name)` | `Field` builder | builds `Component`; visibility, `static_`, `final_`, initializer |
  | | `J.enumConstant(name)` | `EnumConstant` builder | |
  | | `J.staticBlock(Element...)` | `StaticBlock` | |
  | | `J.param(type, name, Annotation...)` | `Param` | |
  | Statements | `J.expr(template, args...)` | `ExprStatement` | also takes a `RawExpr` |
  | | `J.local(type, name, template, args...)` | `LocalVar` | also takes a `Formattable` initializer; the only way to declare a local |
  | | `J.var(name, template, args...)` | `LocalVar` | renders `var`; also takes a `Formattable` initializer |
  | | `J.ret(template, args...)` | `Return` | `J.ret()` is a bare `return;`; also takes a `RawExpr` |
  | | `J.throwing(template, args...)` | `Throw` | also takes a `RawExpr` |
  | | `J.ifThen(template, args...)` | `If` builder | `elseIf` and `else_` stay on the builder |
  | | `J.whileLoop(template, args...)` | `While` builder | |
  | | `J.forEach(type, name, template, args...)` | `For` builder | no declaration is a string (R8) |
  | | `J.forEachVar(name, template, args...)` | `For` builder | `var` form |
  | | `J.switchOn(template, args...)` | `Switch` builder | |
  | | `J.tryCatch(body, catchType, name, handler)` | `Try` | |
  | | `J.comment(text)` | `Comment` | |
  | | `J.blank()` | `BlankLine` | |
  | | `J.breakLoop()` | `Break` | |
  | Expressions | `J.raw(template, args...)` | `RawExpr` | a value-position template; delegates to `RawExpr.typed` |
  | | `J.lambda(param, expression)` | `Lambda` | the `List<String>` params form too |
  | | `J.blockLambda(param, Element...)` | `Lambda` | the `List<String>` params form too |
  | | `J.commaList(Formattable...)` | `CommaList` | also takes a `List` |
  | | `J.switchExpr(template, args...)` | `SwitchExpr` builder | |
  | | `J.stringLiteral(value)` | `StringLiteral` | for a literal passed as `@E` or a `CommaList` element |
  | | `J.binaryLiteral(latin1)` | `BinaryLiteral` | |
  | Annotations | `J.annotation(TypeRef, Arg...)` | `Annotation` | `Annotation` constants such as `NULLABLE` stay |
  | | `J.suppressWarnings(names...)` | `Annotation` | replaces `Annotation.suppressWarnings` |
  | | `J.arg(name, ArgValue...)` | `Arg` | the `String...` form renders string literals |
  | | `J.str(text)`, `J.lit(text)`, `J.classLit(type)` | `ArgValue` | replaces the `ArgValue` interface statics |
  | Docs | `J.doc(template, args...)` | `Javadoc` | immutable; `GeneratedDocs.generated` and `type` build on it |
  | Escape | `J.unchecked(template, args...)` | `RawExpr` | KTD6 |
  | File | `J.javaFile(packageName, top, externalRefs)` | `JavaFile` | takes no header (KTD9) |

  Old names are removed in U8, not deprecated, because `-Werror` would turn every deprecation into a build failure during migration.
- KTD11. **Legal modifiers per node (R7):**

  | Node | Allowed toggles |
  |---|---|
  | Class | visibility, `abstract_`, `static_`, `final_`, `sealed_`, `nonSealed_` |
  | Record | visibility, `static_` |
  | Enum | visibility, `static_` |
  | Interface | visibility, `static_`, `sealed_`, `nonSealed_` |
  | Method | visibility, `static_`, `final_`, `abstract_`, `default_` |
  | Constructor | visibility only |
  | Field (`J.field`) | visibility, `static_`, `final_` |
  | Record component (`J.component`) | none |

  `Component` is one record used for both record components and type-body fields. The two builders both build it, each exposing only its own toggles. `Method.abstractDecl(boolean)` folds into `abstract_()`. A toggle, for `LegalModifiersTest`, is a zero-argument public `Builder`-returning method whose name ends in `_`, plus `visibility(Visibility)`. The shared `Modifiers` value stays the internal representation. Toggles a node gains, such as `nonSealed_`, are added only if a mapping uses them.
- KTD12. **Kind errors fire at generation time, so coverage comes from the corpus.** The safety net is every fixture proto, the petstore sample, and the generator's unit tests, all run through the generated-source diff. A branch no fixture reaches is a known residual risk (see Risks).
- KTD13. **Strings that stay strings.** Some `String` parameters are not templates and are accepted as they are: `ArgValue.lit` text (an annotation literal, verbatim), `Case` patterns and switch labels, `Lambda` parameter names, and `Comment` text. `CommaList` elements are not on this list: each element must be a `Formattable`, and a name is passed as a raw `@N` expression.

### Known special sites

These are the sites a mechanical `@N` → `@<kind>N` rewrite cannot handle, with the chosen treatment. Line numbers are approximate.

- `RecordSourceMapping.jsonCreatorSurface` (~1118–1176): a `StringBuilder` builds one template that declares a local and a `switch` expression, with argument indexes computed in the loop. It becomes `J.local` with the existing `SwitchExpr` node as the initializer, as `InteropSourceMapping.emitOneofFrom` does. The `names` and `values` lists joined into that text become a `CommaList` of `@S` and `@N` expressions.
- `RecordSourceMapping.jsonCreatorSurface` (~1185): `ctorArgs.add("@0.empty()")` puts a template into a string list that is joined into the `new @1(...)` template. The list becomes a `CommaList` of `Formattable` elements, and this one is `J.raw("@T0.empty()", ...)`.
- `GrpcServiceSourceMapping.implBase` (~319) with `joinTemplate` (~551): `RawExpr.of(joinTemplate(adds.size()), adds)` chains the `.addMethod(...)` calls with no separator, so it is not a comma list and needs no new node. `joinTemplate` emits `@E0@E1...` and each element becomes a `J.raw(".addMethod(@E0, ...)")` sub-expression (the constant and method names pass as `@N`).
- `AvroConverterSourceMapping.envelopeArm` (~1026): one template is built with `convert.replace("%s", ...)`, a quoted `"json"` and a quoted WKT name spliced into text, and a cast `(@4)` that exists only when `needsCast`. It splits into one template per branch (toRecord with and without the cast, fromRecord). The quoted pieces become `@S`. The per-value conversion is its own sub-expression with the operand passed as an argument: the lambda parameter for a repeated field, the source expression for a singular one. The `source` string, which holds an expression, becomes a sub-expression argument.
- `RecordSourceMapping.emitBuilder` (~1287, ~1349): the copy-constructor line and the `jsonExtras` setter end their templates with `;`. The renderer strips a trailing `;` from an expression statement today, so the trailing `;` is dropped from both templates and the output is unchanged.

`J.unchecked` is used only if one of these still cannot be expressed. The change then lists each use, which satisfies R12.

### High-Level Technical Design

Where each check sits. This is directional and is settled during implementation.

```mermaid
flowchart TB
  G[Generator mapping] -->|only entry point after U8| J[J facade]
  J --> N[Node factories, package-private]
  J --> T[Typed template: kind + index]
  T -->|construction| C1{Argument kinds match?}
  C1 -->|no| X1[IllegalArgumentException: slot, kind, arg class]
  C1 -->|yes| C2{Text free of ; braces quotes return/throw?}
  C2 -->|no, and not J.unchecked| X2[IllegalArgumentException: use the statement node]
  C2 -->|yes| OK[RawExpr or Javadoc segment]
  N --> AST[Type and Element tree]
  OK --> AST
  AST --> R[SourceRenderer: collect incl. Javadoc segments, resolve, render]
```

The placeholder grammar:

```text
template    := (text | placeholder | "@@")*
placeholder := "@" kind index
kind        := "T" | "N" | "S" | "L" | "E"
index       := digit+              # greedy: @T10 is index 10
text        := any other character, including an "@" not followed by kind and digit (@Nullable)
legacy      := "@" digit+          # accepted until U8, never text-checked, never mixed with kinded placeholders
```

### Sequencing

```mermaid
flowchart TB
  U0[U0 baseline] --> U1[U1 typed templates]
  U0 --> U2[U2 Break and BlankLine]
  U1 --> U3[U3 Javadoc segments]
  U1 --> U4[U4 facade, naming, legal modifiers]
  U2 --> U4
  U3 --> U4
  U4 --> U5[U5 migrate core]
  U4 --> U6[U6 migrate avro]
  U4 --> U7[U7 migrate graphql, grpc, model, types]
  U5 --> U8[U8 lockdown]
  U6 --> U8
  U7 --> U8
  U8 --> U9[U9 docs]
```

U0 comes before everything: it captures the generated-source baseline that every later unit diffs against.

### Assumptions

- Removing old names and overloads outright in U8 (not deprecating them) is safe because codegen has no consumer outside this repo.
- An import added only for a Javadoc `{@link}` does not fail the build. `GoogleJavaFormatter` only calls `formatSource` and never removes imports, and Checkstyle `UnusedImports` defaults `processJavadoc` to `true`, so a Javadoc reference counts as a use. U3 verifies this with a test case.

### Risks

| Risk | Mitigation |
|---|---|
| A mapping branch no fixture reaches has a kind error that only shows up for a user's proto | Generator unit tests per mapping; the full fixture corpus and the petstore sample go through the diff gate; U5–U7 reviewers check every changed template, not only those the diff touched |
| The text check rejects legitimate content (a `;` inside a sub-expression, a char literal) | The check scans only the template's own text, never rendered arguments; `J.unchecked` is the documented fallback; U1 tests cover lambdas, method references and generics |
| Byte-identity drifts unnoticed during a long migration | The diff runs after every unit, against the U0 baseline taken from `main` |
| Javadoc diffs are large and get waved through | U5 creates the diff-shape ledger, and U5–U7 each record a new shape there with its sed normalization rule before the diff is accepted; `config/generated-source-diff.sh compare` applies the rules, so the remaining diff must be empty |
| Stale IDE `bin/` output masks a change | Follow the clean-build procedure in the AST solutions note before each diff |
| The new comment fixture also flows into the `.graphqls` and `.schema.json` outputs | U3 runs the existing fixtures tests that load those outputs, and checks that the escaped comment still parses there |

---

## Implementation Units

### U0. Generated-source baseline

- **Goal:** Make R19 checkable: a reproducible snapshot of every recordbuf-generated `.java` file, taken from `main` before any change.
- **Requirements:** R19, AE6.
- **Dependencies:** None.
- **Files:** `config/generated-source-diff.sh` (new), `docs/plans/2026-12-05-001-refactor-codegen-dsl-consistency-plan.md` (Verification Contract references it).
- **Approach:** The script copies two roots into a target directory (`snapshot <dir>`): the fixtures output trees `fixtures/build/generated/sources/proto/{main,test}/recordbuf`, and the petstore sample's `samples/petstore/build/generated/sources/proto/main/recordbuf`. It then reports `diff -r` against a baseline (`compare <baseline> <dir> [normalization.sed]`). Snapshot after `./gradlew clean :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto` and, for the sample, `cd samples/petstore && ./gradlew generateProto`. The sample is a separate composite build (it includes the repo root), so the root `./gradlew` does not generate it.
- **Patterns to follow:** The clean-build procedure in `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`.
- **Test scenarios:** Test expectation: none -- verification tooling. Its proof is that two snapshots of an unchanged `main` compare empty.
- **Verification:** A baseline exists from `main`, and a second snapshot from the branch head before U1 compares empty.

### U1. Typed templates in `RawExpr`

- **Goal:** Placeholders with a kind and an index, checked at construction, plus the text checks and `unchecked`.
- **Requirements:** R9, R10, R12, AE1, AE2.
- **Dependencies:** U0.
- **Files:** `codegen/src/main/java/bijnagte/recordbuf/codegen/source/RawExpr.java`, `codegen/src/test/java/bijnagte/recordbuf/codegen/source/RawExprTest.java`.
- **Approach:** Parse the grammar from the High-Level Technical Design into a list of segments once, at construction, and keep it on the record. Check kinds, indexes, unreferenced arguments and the KTD5 text check there. Render from the segments. `@S` renders through `StringLiteral` escaping, and `@L` through `String.valueOf`. Add two entry points that `J` later delegates to: `RawExpr.typed(template, args...)` (checked) and `RawExpr.unchecked(template, args...)` (text check off, kind check on). The legacy `RawExpr.of` stays unchecked and keeps today's behavior until U8, including a `String` given to a legacy slot. A `String` given to a non-`N`/`S` kinded slot is rejected.
- **Patterns to follow:** The current out-of-bounds fail-fast in `RawExpr.of`, the escaping in `StringLiteral`, and `JavaKeywords.isReserved`.
- **Test scenarios:**
  - `@T0` with a `TypeRef` renders the resolved short name and contributes the type to `referencedTypes`.
  - Covers AE1. `@T0` given a `String` fails, and the message names `@T0` and `String`.
  - `@N0` given `"in"` renders `in`, and `"dec.in"` is accepted. `"a b"` and `"1x"` fail.
  - `@N0` given `"class"` or `"int"` fails, and so does `"a.class"`. `"this"`, `"super"` and `"new"` are accepted.
  - `@S0` given `a"b\n` renders `"a\"b\n"`.
  - `@L0` given an `Integer`, `Long`, `Boolean` or `Character` renders its `String.valueOf`. A `String` or a `Double` fails.
  - `@E0` given a `Lambda` renders the lambda and unions its types. `@E0` given a `TypeRef` fails and the message points to `@T`.
  - `@T0` reused twice renders twice, and `@E1 … @T0` out of order renders correctly.
  - The same index used as `@T0` and `@N0` fails.
  - `@Nullable` and `@Override` in the text stay text and are not placeholders.
  - A template that mixes `@0` and `@T1` fails.
  - An argument that no placeholder references fails.
  - `@T10` reads as index 10, not as `@T1` followed by `0`.
  - Covers AE2. `"return x"`, `"x;"`, `"{ }"` and a quote in the text each fail, and the message names the statement node to use.
  - `"returnValue"` and `"throwable"` in text pass, since the keyword check is word-bounded.
  - `"x -> x.y()"`, `"Foo::new"` and `"List<String>"` in text pass.
  - `"@@foo"` renders `@foo` and is not a placeholder.
  - The legacy `"out.@0(@1)"` with `String` arguments still renders as today.
  - `unchecked("break; @T0", t)` renders, and its kind check still runs.
- **Verification:** The codegen tests pass, and the generated-source diff against U0 is empty (no call site has changed yet).

### U2. `Break` and `BlankLine` statement nodes

- **Goal:** Model the last two syntax shapes that need `Fragment`.
- **Requirements:** R11.
- **Dependencies:** U0.
- **Files:** `codegen/src/main/java/bijnagte/recordbuf/codegen/source/Break.java` (new), `codegen/src/main/java/bijnagte/recordbuf/codegen/source/BlankLine.java` (new), `codegen/src/main/java/bijnagte/recordbuf/codegen/source/Element.java`, `codegen/src/main/java/bijnagte/recordbuf/codegen/SourceRenderer.java`, `codegen/src/test/java/bijnagte/recordbuf/codegen/source/SourceAstClosednessTest.java`, a new `codegen/src/test/java/bijnagte/recordbuf/codegen/source/BreakBlankLineRenderTest.java`.
- **Approach:** Add both to the sealed `Element` permits, and render them exactly as `Element.of("break;")` and `Element.of("")` do today. `Fragment` stays until U8.
- **Patterns to follow:** `Comment` and `Return` nodes and their renderer arms.
- **Test scenarios:**
  - A `while` body holding `Break` renders the same text as one holding `Fragment("break;")`.
  - `BlankLine` renders the same as `Fragment("")`.
  - The closedness test lists `Break` and `BlankLine`.
- **Verification:** The codegen tests pass, and the diff is empty.

### U3. Javadoc as typed segments

- **Goal:** Javadoc from templates, with per-segment escaping, `{@link}` resolution, conditional sentences, and safe embedding of proto comments, proven by a doclint gate on generated output.
- **Requirements:** R13, R14, R15, R17, AE4, AE5.
- **Dependencies:** U1.
- **Files:** `codegen/src/main/java/bijnagte/recordbuf/codegen/source/Javadoc.java`, `codegen/src/main/java/bijnagte/recordbuf/codegen/SourceRenderer.java` (the `javadoc` render and the collect pass), `codegen/src/test/java/bijnagte/recordbuf/codegen/source/JavadocTest.java`, `codegen/src/test/java/bijnagte/recordbuf/codegen/SourceRendererJavadocTest.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/core/GeneratedDocs.java` (only the proto-comment branch of `type`, so the fixture's comment takes the escaped path), a message with a comment added to an existing non-vendored fixture proto under `fixtures/src/main/proto/` (not the vendored corpus), and a new fixtures test that runs doclint over its generated source.
- **Approach:**
  - `Javadoc` holds a list of segments (KTD8) and is immutable. The factory and instance methods are `of(template, args...)`, `sentence(template, args...)`, `sentenceIf(cond, template, args...)`, `lineBreak()`, `paragraph()`, `blockTag(name, template, args...)` and `protoComment(text)`. Each returns a new `Javadoc`. A sentence joins its predecessor with one space.
  - `Javadoc` keeps the `Javadoc(String)` constructor and the `raw()` path until U8, and the renderer renders it as it does today. That keeps `ClassSourceTest` and the other codegen tests untouched.
  - The renderer takes the resolution context, and the collect pass adds link types.
  - A `protoComment` segment applies the KTD8 escapes. A comment without those characters renders byte-identical to today.
  - Doclint gate: a fixtures test runs the generated `.java` for the new comment fixture through `javax.tools.DocumentationTool` (or `javac -Xdoclint:all,-missing`) and asserts no errors. Doclint is not on fixtures today; it runs only in the published modules' `javadoc` task.
  - Fixture choice: add the message to a non-vendored fixture proto. Cases are listed explicitly in `GoldenCaseRegistry`, so a new message may need no goldens. The implementer checks that no `GoldenCaseSource` derives cases from it. If one does, seed the new goldens (missing only, never edit an existing golden).
- **Patterns to follow:** How `RawExpr` contributes `referencedTypes`, and how `Annotation` args are collected in `SourceRenderer`.
- **Execution note:** Add the fixture message first, on `main`, and confirm the generated file fails to compile there (`*/`, `\u`). That turns the assumption into a recorded bug. Retake the U0 baseline from that commit, so the diff stays empty except for the escaped comment lines.
- **Test scenarios:**
  - Covers AE4. `of("Decodes a @T0.", pet)` renders `Decodes a {@link Pet}.` with an import, or the FQN when another `Pet` is referenced.
  - A generic type in a `@T` slot renders the erasure in `{@link}`. A primitive or array type in `@T` is rejected.
  - A type that links to itself (the declaring type's own doc) renders its short name and adds no import.
  - Two types that share a short name render by the same collision rule as in code.
  - A type referenced only from a doc does not change the import or qualification outcome of any type with a different short name.
  - `@N0` with `"new"` renders `{@code new}`.
  - `@L0` given `3` renders `3` as plain text, and `@E0` is rejected.
  - Text `a < b` renders `a &lt; b`, and `@S0` with `List<String>` renders `{@code List<String>}` unescaped.
  - A literal `{@link` or `{@code` in template text is rejected.
  - `{@code}` from `@S0` with an unbalanced brace (`"a{"`) is rejected, and so is one containing `*/` or `\u`.
  - `sentenceIf(false, …)` adds nothing, and two true sentences join with one space.
  - `lineBreak()` starts a new line. `paragraph()` renders a blank ` *` line and starts the next text with `<p>`. `blockTag("throws", …)` renders its own line after a blank ` *` line.
  - Covers AE5. A proto comment `see a */ b` renders `see a *&#47; b`.
  - A unicode escape in a proto comment (`C:\users`) renders `C:&#92;users`, and the generated file compiles.
  - A proto-comment line `@deprecated use X` renders `&#64;deprecated use X`, and an indented `   @deprecated use X` keeps its indent.
  - A proto comment containing `{@link X}` renders `&#123;@link X}`.
  - A proto comment without those characters renders byte-identical to today.
  - Integration: a class whose only use of a type is a `{@link}` compiles under the fixtures' `-Werror`/Checkstyle and keeps its import after Google Java Format.
  - Integration: the doclint test passes on the new fixture's generated source, and the fixture's `.graphqls` and `.schema.json` still load in the existing tests.
- **Verification:** The codegen tests pass, and the new fixture compiles and passes the doclint test in `./gradlew build`. The diff against the retaken baseline shows only the fixture's escaped comment lines. Goldens are untouched.

### U4. The `J` facade, uniform naming and legal modifiers

- **Goal:** One discoverable entry point, one verb per concept, and only legal modifiers.
- **Requirements:** R1, R2, R3, R4, R6, R7, R8, AE3.
- **Dependencies:** U1, U2, U3.
- **Files:** `codegen/src/main/java/bijnagte/recordbuf/codegen/source/J.java` (new), every node builder in `codegen/src/main/java/bijnagte/recordbuf/codegen/source/` that has modifiers or renamed verbs (`ClassSpec`, `RecordSpec`, `EnumSpec`, `InterfaceSpec`, `Method`, `Constructor`, `Component`, `EnumConstant`, `LocalVar`, `If`, `Switch`, `SwitchExpr`, `For`, `While`, `Try`, `StaticBlock`), `codegen/src/main/java/bijnagte/recordbuf/codegen/SourceRenderer.java` (the `var` local), `codegen/src/main/java/bijnagte/recordbuf/codegen/source/package-info.java` (new), new `codegen/src/test/java/bijnagte/recordbuf/codegen/source/FacadeCoverageTest.java` and `codegen/src/test/java/bijnagte/recordbuf/codegen/source/LegalModifiersTest.java`, `codegen/src/test/java/bijnagte/recordbuf/codegen/source/SourceAstClosednessTest.java`, and any generator file that uses a removed toggle or a renamed verb.
- **Approach:**
  - `J` is a final class with a private constructor. Its static factories follow the KTD10 table and delegate to the node factories, grouped in source order as declarations, members, statements, expressions, annotations, docs, escape and file, with a section comment per group.
  - Add the new verbs (KTD10) alongside the old ones.
  - Remove the illegal modifier toggles now (KTD11), and fix any generator site that called one; current usage suggests none. Split `Component` into the `RecordComponent` and `Field` builders, both building `Component`. Fold `Method.abstractDecl(boolean)` into `abstract_()`. `override(boolean)` becomes `override()` and `deprecated(boolean)` becomes `deprecated()`, as annotation sugar.
  - `For` takes a `@Nullable TypeRef` (null means `var`) and a name instead of a pattern string, so `J.forEach` and `J.forEachVar` declare no string pattern (R8).
  - Add `J.var` for `var` locals. `LocalVar` gets a `@Nullable` type that means `var`. The collect and render arms in `SourceRenderer` handle the null type, and the output stays identical (`var name = …`).
  - Rewrite each node's class Javadoc to describe current behavior, with one `J` usage example (R6).
  - `package-info.java` gets a short index that points to `J`.
  - `SourceAstClosednessTest.typeHeaderListsAreTypeRef` hard-codes the component names `extendsFqns`, `implementsFqns` and `permitsFqns`, and it skips an absent field, so a rename would make it pass without checking anything. Keep the component names, or update the test in the same change.
- **Patterns to follow:** The existing hand-written builders, for example `Method.Builder`.
- **Test scenarios:**
  - `FacadeCoverageTest`: by reflection, every public node type in the package can be constructed through some `J` method. A new node without a facade entry fails the test.
  - `LegalModifiersTest`: by reflection, each builder's toggles equal its KTD11 set exactly. A toggle is a zero-argument public `Builder`-returning method whose name ends in `_`, plus `visibility(Visibility)`.
  - Covers AE3. `Constructor` builder has no `static_` or `final_`. The record-component builder has no toggles.
  - `J.var("out", "@T0.newInstance(buf)", t)` renders `var out = T.newInstance(buf)`.
  - A `var` local as the sole element of a switch arm renders a braced, compilable arm.
  - Each new verb produces the same output as the old verb it replaces.
- **Verification:** `./gradlew build` passes, and the diff is empty.

### U5. Migrate the core mappings

- **Goal:** Move every `core` call site onto `J`, kinded templates, segment Javadoc and modeled statements.
- **Requirements:** R8, R11, R13, R16, R17, R18, R19.
- **Dependencies:** U4.
- **Files:** In `generator/src/main/java/bijnagte/recordbuf/plugin/core/`: `RecordSourceMapping.java`, `CodecSourceMapping.java`, `InteropSourceMapping.java`, `ScalarCodec.java`, `WktCodec.java`, `MapEntryCodecSourceMapping.java`, `EnumCodec.java`, `EnumSourceMapping.java`, `MessageCodec.java`, `MapCodec.java`, `FormatConversions.java`, `GeneratedDocs.java`, `GeneratedFiles.java`. Also `codegen/src/main/java/bijnagte/recordbuf/codegen/source/JavaFile.java` and the codegen tests that build a `JavaFile`, `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroConverterSourceMapping.java` (its one `new JavaFile(` call only), `docs/plans/2026-12-05-001-javadoc-diff-shapes.md` (new), their tests under `generator/src/test/java/bijnagte/recordbuf/plugin/core/`, and the top-level emission tests in `generator/src/test/java/bijnagte/recordbuf/plugin/`.
- **Approach:**
  - Rewrite each `@N` into its kind. Wrap quoted literals in `@S` (for example the `WktCodec` FQN literals and `RecordSourceMapping`'s `"\"" + jsonName + "\""`).
  - Turn every declaration written as expression text into `J.local`/`J.var`. The acceptance check is that `rg 'Element\.expr\("(var|int|long|boolean|String|@\d) \w+ ='` finds no match in `generator/src/main` (and the same pattern with `J.expr`).
  - Turn the `break;`, blank-line and assignment fragments into `Break`, `BlankLine` and expression statements.
  - Handle the `RecordSourceMapping` and `CodecSourceMapping` entries under Known special sites.
  - Move every Javadoc onto `GeneratedDocs.generated`/`type` or `J.doc` (KTD9).
  - Delete `JavaFile.header` and `GeneratedFiles.header` (KTD9). The `JavaFile` constructors lose the header parameter, which touches the one `AvroConverterSourceMapping` call and the codegen tests that build a `JavaFile`. The output does not change.
  - Go file by file, with a snapshot diff after each file.
- **Patterns to follow:** `GraphQlWiringSourceMapping`, the current best example of the template rule.
- **Execution note:** Diff after each file, not just at the end of the unit. Create `docs/plans/2026-12-05-001-javadoc-diff-shapes.md` and record each distinct diff shape once, with its sed normalization rule for `config/generated-source-diff.sh compare`. Shapes known so far: backticks → `{@code}`, plain names → `{@code}`/`{@link}`, and the marker plus description on one line (`RecordSourceMapping` sites that join them with a space) → marker line, then description line. U6 and U7 append.
- **Test scenarios:**
  - The existing emission tests pass unchanged, or change only where a listed Javadoc diff shape applies.
  - `rg 'Element\.(expr|ret|throwOf|of|local|comment)\('` and `rg 'new (LocalVar|Case|Arg|StringLiteral|BinaryLiteral|If\.Builder)\('` over `core/` find nothing. A grep over `core/` also finds no `RawExpr.of`, `Javadoc.builder`, or `MARKER` outside `GeneratedDocs` and its definition in `GeneratedFiles`.
  - The compact-constructor doc renders the same clauses for each combination of `hasStrict` and `hasCollections`, checked on fixtures that have both, either, or neither, and keeps its `@throws` line.
- **Verification:** `./gradlew build` passes, and the diff against U0 shows only recorded shapes, once the ledger's rules are applied.

### U6. Migrate the Avro converter

- **Goal:** Bring `AvroConverterSourceMapping` under the rule, retiring its spliced names and template lambdas.
- **Requirements:** R8, R9, R10, R11, R13, R16, R17, R18, R19.
- **Dependencies:** U4.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/avro/AvroConverterSourceMapping.java`, `generator/src/test/java/bijnagte/recordbuf/plugin/avro/`, `docs/plans/2026-12-05-001-javadoc-diff-shapes.md`.
- **Approach:**
  - Accessor and setter names built by concatenation become `@N` arguments.
  - Lambdas written inside template text (`toRecordField`, `mapToRecord`, `mapValueToRecord`) become `Lambda` nodes passed as `@E`.
  - `envelopeArm` follows its entry under Known special sites.
  - The converter's type Javadoc calls `GeneratedDocs.type(className, "Avro converter for the %s type.")`. The arguments look swapped and the `%s` is never formatted: the proto-comment slot receives `className`, so the doc renders only the class name. The new `type(protoComment, Javadoc fallback)` signature forces a fix. The resulting doc diff is a listed shape in the ledger.
  - The file's direct `new JavaFile(...)` becomes `J.javaFile(...)` (U5 already dropped its header argument). It keeps its own render and the `/* */` file comment, because that comment is not Javadoc and still uses `GeneratedFiles.MARKER` (KTD9).
- **Patterns to follow:** The `Lambda.expr`/`Lambda.block` examples in the AST solutions note.
- **Test scenarios:**
  - The Avro interop tests (`fixtures/.../avro/AvroInteropTest`), including both Duration round-trips, pass unchanged.
  - Every Avro-converter file in the snapshot is byte-identical, except recorded Javadoc shapes.
  - A grep over `avro/` finds no `"." +` or `+ "("` splicing in template arguments.
- **Verification:** `./gradlew build` passes, and the diff shows only recorded shapes, once the ledger's rules are applied.

### U7. Migrate GraphQL, gRPC and the remaining sites

- **Goal:** Finish the generator migration.
- **Requirements:** R8, R9, R10, R13, R16, R17, R18, R19.
- **Dependencies:** U4.
- **Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/graphql/GraphQlWiringSourceMapping.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/graphql/GraphQlModel.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/grpc/GrpcServiceSourceMapping.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/model/IdentityCases.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/types/TypeRefs.java` (only where it builds nodes), `docs/plans/2026-12-05-001-javadoc-diff-shapes.md`, their tests, and the remaining generator test files that construct nodes. `GenerationRun.java` is not a file of this unit: it only names the spec types and calls `GeneratedFiles`, and its package-info comment keeps `MARKER` (KTD9).
- **Approach:** The same rewrite as U5. The three `new If.Builder(...)` sites in `GraphQlWiringSourceMapping` become `J.ifThen`; the fourth is in `CodecSourceMapping` (U5). The `StringLiteral` arguments become `@S`, or `J.stringLiteral` where a `Formattable` is needed. The `GrpcServiceSourceMapping` entry under Known special sites applies, and the `rpcDoc` proto comment goes through `protoComment`.
- **Patterns to follow:** U5's migrated files.
- **Test scenarios:**
  - The GraphQL and gRPC emission tests and `CliParityTest` pass.
  - The petstore sample builds and its generated sources diff only on recorded shapes.
- **Verification:** `./gradlew build` passes, and the diff shows only recorded shapes, once the ledger's rules are applied.

### U8. Lock down the old surface

- **Goal:** Remove every escape and alternative, and make the facade the only way in.
- **Requirements:** R1, R2, R5, R11, R12.
- **Dependencies:** U5, U6, U7.
- **Files:** All of `codegen/src/main/java/bijnagte/recordbuf/codegen/source/`, `codegen/src/test/java/bijnagte/recordbuf/codegen/` (tests outside the `source` package switch to `J`), `codegen/src/test/java/bijnagte/recordbuf/codegen/source/SourceAstClosednessTest.java`, and the codegen tests that use `Element.of`: `JavaSourceTest`, `SwitchRenderingTest`, `ClassSourceTest` and `TryRenderTest`. Also `config/checkstyle/` (the `IllegalInstantiation` rule or its scoped second config) and the root `build.gradle.kts` if the mechanism needs wiring.
- **Approach:**
  - Delete `Fragment`, the legacy digit placeholders, the `RawExpr.of(String, TypeRef...)` overload, String-FQN overloads, the `Element` and `ArgValue` static factories, the `Javadoc.builder().text` path, the `Javadoc(String)` constructor and `raw()`, and the old verbs.
  - Make node factories and builder constructors package-private (KTD1).
  - Add the Checkstyle `IllegalInstantiation` rule for generator sources (KTD1).
  - Migrate the codegen tests that use `Element.of` to modeled nodes or `J`.
  - Every remaining template is then text-checked.
  - List every `J.unchecked` use in the change description.
- **Test scenarios:**
  - The closedness test permits exactly the modeled set, without `Fragment`. `SourceAstClosednessTest.fragmentEscapeIsLeafVerbatim` is deleted, and so are the `Fragment` mentions in that test's class Javadoc.
  - The existing `typeHeaderListsAreTypeRef` stays green.
  - A codegen test asserts, by reflection, that no public static method on a node class or interface returns a node or a builder, so only `J` does. Value types (`TypeRef`, the `Annotation` constants) are exempt.
  - Generator compiles only through `J`.
  - A one-off mutation check, removed afterwards: adding `new LocalVar(` to a generator file fails `./gradlew build`.
- **Verification:** `./gradlew build` passes, and the diff shows only recorded shapes from U5–U7.

### U9. Documentation

- **Goal:** Make the written rule match the new DSL.
- **Requirements:** R6.
- **Dependencies:** U8.
- **Files:** `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`, `AGENTS.md` (the codegen and `Fragment` mentions), `CONCEPTS.md` only if it names `Fragment` or `RawExpr`.
- **Approach:**
  - Rewrite the guidance around `J`, the five kinds, the text checks, `J.unchecked`, segment Javadoc and the marker owner.
  - Remove the Avro "style to retire" caveat.
  - Refresh `last_refreshed`.
- **Test scenarios:** Test expectation: none -- documentation only.
- **Verification:** Every code example in the note compiles against the final API. Check by pasting each into a scratch test, then delete the scratch test.

---

## Verification Contract

| Gate | Command or check | Applies to |
|---|---|---|
| Full build (compile, Error Prone, NullAway, Checkstyle, Spotless, tests, JaCoCo) | `./gradlew build` | Every unit |
| Format | `./gradlew spotlessApply` before commit, then `spotlessCheck` inside `build` | Every unit |
| Generated-source identity | `./gradlew clean :recordbuf-fixtures:generateProto :recordbuf-fixtures:generateTestProto`, then `cd samples/petstore && ./gradlew generateProto` (a separate composite build; output in `samples/petstore/build/generated/sources/proto/main/recordbuf`), then `config/generated-source-diff.sh compare <U0 baseline> <dir> [normalization.sed]`. The diff must be empty in U0–U4 and contain only recorded shapes in U5–U8 (the ledger's sed rules are applied, so the remaining diff is empty) | U1–U8 |
| Stale-output check | `find . -name bin -type d -not -path "*/build/*" -not -path "*/src/*"` is empty before each diff | U1–U8 |
| Plugin smoke | `./gradlew :recordbuf-generator:installDist`, then generate a sample `.proto` and compile it | U8 |
| Goldens untouched | `git diff --stat -- fixtures/src/test/resources/golden` is empty | Every unit |

## Definition of Done

- U0–U9 are complete, and every unit's verification holds.
- Every requirement R1–R19 traces to a unit, and every acceptance example AE1–AE6 has a passing test or diff check.
- The change description lists every generated-source diff shape (the ledger) and every `J.unchecked` use.
- No `Fragment`, legacy `@N` placeholder, String-FQN overload, public node factory, or `+`-built Javadoc remains.
- Goldens and JaCoCo minimums are unchanged.
- No abandoned helpers, temporary dual-path code, or scratch tests remain.
