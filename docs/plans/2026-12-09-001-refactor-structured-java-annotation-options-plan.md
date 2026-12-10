---
title: Structured Java Annotation Options - Plan
type: refactor
date: 2026-12-09
topic: structured-java-annotation-options
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Structured Java Annotation Options - Plan

## Goal Capsule

- **Objective:** Replace the Java-text string value of the four `*_java_annotation` options with a structured proto message, so annotation arguments are written as typed values and the generator never parses Java text.
- **Product authority:** The Product Contract below, then the Planning Contract. Project rules in `AGENTS.md` override both.
- **Stop conditions:** Stop and surface, do not work around: a change to the content of an existing fixture golden; lowering any JaCoCo minimum; any change to generated output in U1 (it must be output-neutral); a difference in the Quarkus sample's generated records after the migration (the annotations it emits must stay byte-identical).
- **Execution profile:** U1 lands alone and keeps `./gradlew build` green. U2, U3 and U4 land as one change, because the options proto, the model, the emission and every `.proto` that uses the options must switch together. U5 follows.
- **Open blockers:** None.
- **Product Contract preservation:** Product Contract unchanged.

---

## Product Contract

### Summary

`java_annotation`, `oneof_java_annotation`, `field_java_annotation` and `carrier_java_annotation` take a structured annotation message instead of a string. The message names the annotation type and lists named elements with typed values. The generator renders and escapes every literal itself, and the string syntax and its parser are removed.

### Problem Frame

An option value today is Java source inside a proto string, for example `"io.smallrye.graphql.api.federation.Key(fields = @io.smallrye.graphql.api.federation.FieldSet(\"id\"))"`. Authors escape Java quotes inside proto quotes, and the whole argument list sits on one unreadable line.

The generator copies that text into generated code. To keep it safe, `JavaAnnotation.Parser` is a partial Java lexer: it balances brackets, copies string literals whole, rejects unicode escapes, text blocks, comments and `;`, and finds nested `@a.b.C` names to import. Each of those rules exists because the argument text could otherwise inject code or break the output. The lexer is still not a Java parser, so a malformed argument surfaces only as a javac error in the generated code.

None of the four options is in a release yet (v0.4.0 has none of them), so the syntax can change without a deprecation path.

### Key Decisions

- **Replace the string form entirely.** No string fallback, not even a bare type name for a no-argument annotation. One form keeps the docs and the generator simple. The cost: a no-argument annotation is written `{type: "..."}`, and an annotation the tree cannot express cannot be written.
- **Literal values only.** Every Java annotation element kind is covered as a literal. A reference to a static final constant, and any constant expression, is not supported.
- **Each literal names its kind.** The plugin cannot see an annotation's declaration, so it cannot know an element's declared type. Some literals compile only in the matching form: `0.5f` for a `float`, `'c'` for a `char`, `9000000000L` for a large `long`. `byte` and `short` elements take the int kind, which Java narrows when the constant fits.
- **No named reusable definitions.** Each placement spells out its annotation. Revisit if repetition across messages becomes a real cost; today it is two messages in one sample.

### Requirements

**Option shape**

- R1. All four options take the same annotation message, and all four stay repeatable, so a value is written in proto text format, like `(recordbuf.constraints)`.
- R2. An annotation names its type as a fully-qualified name and has zero or more elements, written in the order given.
- R3. An element has an optional name, which defaults to `value`, and exactly one value.
- R4. A value is one of: string, boolean, int, long, float, double, char, class literal, enum constant, nested annotation, or an array of values.
- R5. An enum constant gives its enum type and its constant name as separate members, so a nested enum type such as `JsonFormat.Shape` needs no guessing about where the class name ends.

**Generation**

- R6. The generator renders each value as a Java literal of its kind and escapes strings and chars itself. No user text is ever copied into the output as Java source.
- R7. Every type in the tree is imported through the usual import handling: the annotation type, nested annotation types, class literals and enum types.
- R8. An array with one value is written in the same Java form as other arrays. Whether a one-value array drops its braces is a rendering choice, not an author's choice.
- R9. Placement does not change: what each option annotates, its order after recordbuf's own annotations, and the oneof member and map-entry rules stay as they are today.

**Validation at load**

- R10. Generation fails, naming the option, the element and the reason, when: a type name is not a qualified Java name or holds a reserved word; an element name is not a Java identifier; an array holds an array; a char is not exactly one character; a float or double is NaN or infinite; or two elements of one annotation share a name.
- R11. The plugin still does not check that the annotation exists, that its element names and types match, or that its `@Target` allows the declaration. A mismatch is a javac error in the generated code, as today.

**Removal and migration**

- R12. The string syntax and its Java-text parser are removed.
- R13. Every existing use moves to the structured form: the `java_annotations.proto` fixture, the Quarkus pet store proto, the options proto comments, the site options reference, and any other doc that shows the string syntax.

### Acceptance Examples

- AE1. **Covers R3, R6.** Given `{type: "org.eclipse.microprofile.graphql.Name" element {string: "PetKind"}}`, the oneof's interface carries `@Name("PetKind")`.
- AE2. **Covers R4, R7.** Given the federation key with a nested `FieldSet` annotation in its `fields` element, the record carries `@Key(fields = @FieldSet("id"))`, and both types are imported.
- AE3. **Covers R4, R6.** Given a long `9000000000`, a float `0.5` and a char `";"`, the output holds `9000000000L`, `0.5f` and `';'`.
- AE4. **Covers R6.** Given the string `must look like "ABC-123" (see @docs)`, the output is a correctly escaped Java string literal, and its `(`, `)` and `@` have no effect on the surrounding code.
- AE5. **Covers R10.** Given an array value that holds an array, or a char `"ab"`, generation fails with a message naming the option and the element.

### Scope Boundaries

- Constant references and constant expressions as element values.
- Named, reusable annotation definitions shared across placements.
- Checking an annotation against its declaration (see R11).
- Composed meta-annotations as a substitute for arguments. This can still be a docs tip for frameworks that resolve them (Spring, Micronaut).

#### Deferred to Follow-Up Work

- Retiring `J.unchecked` from the codegen facade. After this change no generator site uses it, but removing the facade method is a separate codegen cleanup.

---

## Planning Contract

### Key Technical Decisions

- KTD1. **One recursive value message serves as both element and array item.** The options proto gets an annotation message (`type`, repeated `element`) and one value message: an optional `name` plus a oneof of `string`, `bool`, `int`, `long`, `float`, `double`, `char`, `class`, `enum`, `annotation` and `array`. An array holds repeated values of that same message. The loader rejects a name on an array item and an array inside an array (R10). One message keeps the text format flat (`element { name: "fields" annotation { ... } }`) and avoids two copies of the oneof. The exact message names are the implementer's choice; the member names are fixed here.
- KTD2. **Short member names.** `string`, `bool`, `int`, `long`, `float`, `double`, `char`, `class`, `enum`, `annotation` and `array` read like the Java kinds. They compile with protoc 36.2 and protobuf-java (checked during planning); `class` becomes `getClass_()` in the Java bindings. Other languages compiling the options proto get their own keyword mangling, which is acceptable for a plugin-configuration proto.
- KTD3. **The extensions keep tags 50021–50024.** Nothing in a release declares them and there are no users, so each extension changes type from `repeated string` to the repeated annotation message in place.
- KTD4. **The shared annotation AST gets an array value and a nested-annotation value.** `ArgValue` in `:recordbuf-codegen` gains an explicit array node (renders `{}` when empty, braces always, nesting rejected at construction) and a nested `Annotation` node, with `J` factories for both. `Arg.referencedTypes` recurses into them, so imports and the existing collision fallback (fully-qualified on a clash) work for nested types and enum or class types inside arrays. Building annotation text in the generator and splicing it through `J.exprValue(J.unchecked(...))` would keep the one unchecked site this work exists to remove.
- KTD5. **`value` renders positionally only when it is the annotation's only argument.** The renderer today writes a `value`-named argument positionally even next to others, which is invalid Java (`@A("x", other = 1)`). No current caller hits it; structured annotations will.
- KTD6. **The generator, not the author, writes each literal's text.** Int and long come from the proto integer through `Integer.toString`/`Long.toString` (long with an `L` suffix). Float and double come from `Float.toString`/`Double.toString` (float with an `f` suffix; both always hold a `.` or an exponent). Bool is `true`/`false`. A char is one UTF-16 code unit, quoted. These reach the AST as verbatim literals (`ArgValue.Lit`), which is safe because no user character enters them except an escaped char.
- KTD7. **Control characters are escaped with octal or named escapes, never `\uXXXX`.** javac expands unicode escapes before it lexes, so a generated `\u000a` would become a raw line break in the source. String escaping (`StringLiteral.escape`) gains three-digit octal escapes (`\000`, `\007`) for the remaining control characters: a shorter octal escape followed by a digit would read as a different character. Char escaping uses the same rules plus `'`. Existing generated output holds no control characters, so U1 changes no output.
- KTD8. **The model becomes a value tree, not a template.** `JavaAnnotation` holds the type and an ordered list of named values from a sealed value hierarchy that mirrors R4. Conversion from the proto message and all R10 checks live next to it in the model package. `ProtoOptions` returns the proto messages, and `ModelLoader` converts them with the option name and element description for error messages, as it does today.
- KTD9. **A class literal names a reference type.** It takes a qualified type name, validated like the annotation type. Primitive and array class literals (`int.class`, `String[].class`) are not supported; this is recorded as an assumption, not a product change, because no known framework annotation needs them.

### Assumptions

- Loader errors also cover structural mistakes R10 does not list: a missing annotation type, an element with no value, an empty element name, and an enum constant missing its type or constant name. They follow R10's message shape.
- Numeric negatives (`-1`, `Long.MIN_VALUE`) render as written by `toString`, which is valid in an annotation.

### High-Level Technical Design

The flow from proto option to rendered annotation:

```mermaid
flowchart TB
  A[".proto option value<br/>(annotation message, text format)"] --> B["ProtoOptions<br/>returns the proto messages"]
  B --> C["ModelLoader + JavaAnnotation conversion<br/>validates (R10), builds the value tree"]
  C --> D["Message / Oneof / Field model<br/>List of JavaAnnotation"]
  D --> E["RecordSourceMapping<br/>maps each value to an ArgValue"]
  E --> F["codegen Annotation / Arg / ArgValue<br/>Str, Lit, Ref, Array, Nested"]
  F --> G["SourceRenderer<br/>escapes, imports, positional value rule"]
```

Mapping from model value to AST value:

| Model value | AST value | Rendered |
|---|---|---|
| string | `Str` | `"..."`, escaped |
| bool, int, long, float, double | `Lit` with generator-written text | `true`, `3`, `9000000000L`, `0.5f`, `1.0E-5` |
| char | `Lit` with generator-escaped text | `';'`, `'\''` |
| class | `Ref` with `.class` | `MoneySerializer.class` |
| enum | `Ref` with `.CONSTANT` | `Shape.STRING` |
| annotation | `Nested` | `@FieldSet("id")` |
| array | `Array` | `{"a", "b"}`, `{}` |

---

## Implementation Units

### U1. Array and nested-annotation values in the codegen AST

**Goal:** The shared annotation AST can express every annotation element value without verbatim text from a caller, and renders the positional `value` and control characters correctly.

**Requirements:** R4, R6, R7, R8

**Dependencies:** None

**Files:**
- Modify: `codegen/src/main/java/bijnagte/recordbuf/codegen/source/ArgValue.java`, `codegen/src/main/java/bijnagte/recordbuf/codegen/source/Arg.java`, `codegen/src/main/java/bijnagte/recordbuf/codegen/source/J.java`, `codegen/src/main/java/bijnagte/recordbuf/codegen/source/StringLiteral.java`, `codegen/src/main/java/bijnagte/recordbuf/codegen/SourceRenderer.java`
- Test: `codegen/src/test/java/bijnagte/recordbuf/codegen/AnnotationArgArrayTest.java` (new), `codegen/src/test/java/bijnagte/recordbuf/codegen/AnnotationArgNestedTest.java` (new), `codegen/src/test/java/bijnagte/recordbuf/codegen/AnnotationArgLiteralTest.java`, `codegen/src/test/java/bijnagte/recordbuf/codegen/source/JTest.java`

**Approach:**
- Add the array and nested-annotation variants to the sealed `ArgValue` (KTD4), their `J` factories with Javadoc examples like the neighbours, and the `SourceRenderer` switch arms. A nested annotation renders through the same code as a top-level one.
- `Arg.referencedTypes` recurses through arrays and nested annotations.
- Apply the positional rule of KTD5 in `renderAnnotation`, where the argument count is known.
- Add a char-literal escape next to `StringLiteral.escape`, and extend both with octal escapes for control characters (KTD7).
- Keep `Arg`'s existing multi-value-as-array behaviour for current callers.

**Execution note:** This unit must not change any generated output. Diff the fixtures' generated sources before and after, as the codegen solution doc describes.

**Patterns to follow:** `AnnotationArgRefTest` and `AnnotationArgLiteralTest` for render tests; `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md` for the facade rules.

**Test scenarios:**
- An array of two strings renders `{"a", "b"}`; an empty array renders `name = {}`; a one-value array renders with braces.
- An array holding an array is rejected when built.
- A nested annotation with a named argument renders `@Outer(fields = @Inner("id"))`, and both types are imported.
- An enum constant reference and a class literal inside an array are imported.
- A nested annotation whose simple name clashes with the outer annotation is written fully qualified.
- A `value` argument alone renders positionally; next to another argument it renders `value = ...`.
- A string holding a tab, a NUL and U+0007 renders with escapes and no `\u`; a backslash followed by `u` in the text renders as `\\u`, which is not a unicode escape.
- A char literal of `'`, `\` and a newline renders `'\''`, `'\\'` and `'\n'`.

**Verification:** Codegen tests pass, the codegen coverage gate holds, and the fixtures' generated sources are byte-identical to before.

---

### U2. Options proto and model value tree

**Goal:** The four options take the annotation message, and the loader turns each value into a validated `JavaAnnotation` value tree.

**Requirements:** R1, R2, R3, R4, R5, R10, R11, R12

**Dependencies:** U1

**Files:**
- Modify: `options/src/main/proto/recordbuf_options.proto`, `generator/src/main/java/bijnagte/recordbuf/plugin/model/JavaAnnotation.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/model/ProtoOptions.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/model/ModelLoader.java`
- Test: `generator/src/test/java/bijnagte/recordbuf/plugin/model/JavaAnnotationTest.java` (rewritten), `generator/src/test/java/bijnagte/recordbuf/plugin/model/JavaAnnotationOptionTest.java`

**Approach:**
- Add the annotation and value messages (KTD1, KTD2) and an enum-constant message, and change the four extensions to the annotation message on their existing tags (KTD3). Rewrite the option comments to the structured form with one short example; the other three options keep pointing at `java_annotation`'s description.
- Replace the parser with the value tree and its conversion (KTD8). Delete the `Parser` class and the template fields.
- Validation follows R10 and the Assumptions, naming the option, the element the option is on, and the path to the offending value (for example `element "fields" > annotation > element 1`).
- Type names reuse the existing qualified-name and reserved-word rules (`JavaKeywords`); element names must be Java identifiers and not reserved words.

**Execution note:** Lands together with U3 and U4; the build is red until all three are in.

**Patterns to follow:** The `FieldConstraints` option message and its loader for a message-valued option; `JavaAnnotationOptionTest` for building option descriptors in tests.

**Test scenarios:**
- A type-only annotation converts to an annotation with no elements.
- An element without a name gets the name `value`.
- Each value kind converts to its model value, including an enum constant with a nested enum type and an array of nested annotations.
- Elements keep their declared order, and option values keep declaration order on message, oneof, field and file (the existing placement tests, rewritten for the message form).
- Covers AE5. An array inside an array fails, naming the option and the element.
- Covers AE5. A char of `"ab"` and a char of `""` fail.
- A float of NaN and a double of infinity fail.
- Two elements named `fields` fail; an element named `value` and an unnamed element also clash.
- A type name that is unqualified, holds a reserved word, or is empty fails.
- An element name that is not an identifier (`"a-b"`) or is reserved (`"class"`) fails.
- An element with no value, an array item with a name, and an enum constant without its constant fail.
- A oneof member carrying `field_java_annotation` still fails as today.

**Verification:** Generator model tests pass and the generator coverage gate (LINE 0.91 / BRANCH 0.80) holds.

---

### U3. Emit annotations from the value tree

**Goal:** `RecordSourceMapping` builds each annotation from the model's typed values, with no unchecked template.

**Requirements:** R6, R7, R8, R9

**Dependencies:** U1, U2

**Files:**
- Modify: `generator/src/main/java/bijnagte/recordbuf/plugin/core/RecordSourceMapping.java`
- Test: `generator/src/test/java/bijnagte/recordbuf/plugin/core/JavaAnnotationEmissionTest.java`

**Approach:**
- Map each model value to its AST value per the table in the High-Level Technical Design, writing literal text per KTD6. Remove the `J.unchecked` call and its comment.
- Placement code (record, oneof interface, component, carriers) is unchanged.

**Execution note:** Lands together with U2 and U4.

**Patterns to follow:** The constraint annotations in `RecordSourceMapping` (`J.arg("min", J.lit(...))`) for literal values.

**Test scenarios:**
- Covers AE1. A one-string `value` element on a oneof renders `@Name("PetKind")` on the sealed interface.
- Covers AE2. The federation key renders `@Key(fields = @FieldSet("id"))` on the record, with both imports.
- Covers AE3. Long `9000000000`, float `0.5` and char `";"` render `9000000000L`, `0.5f` and `';'`.
- Covers AE4. The string `must look like "ABC-123" (see @docs)` renders as one escaped literal.
- An enum constant of a nested enum type renders `Shape.STRING`, importing the nested type.
- An array element of class literals renders with braces and imports each class.
- An empty array element renders `name = {}`.
- The existing placement, ordering, carrier and name-clash tests pass with values rewritten to the message form.

**Verification:** Generator tests pass; no `J.unchecked` call remains in `generator/src/main`.

---

### U4. Migrate the fixture and the Quarkus sample

**Goal:** Every `.proto` in the repo uses the structured form, and the fixture proves every value kind end to end.

**Requirements:** R4, R6, R7, R13

**Dependencies:** U2, U3

**Files:**
- Modify: `fixtures/src/test/proto/java_annotations.proto`, `fixtures/src/test/java/bijnagte/recordbuf/fixture/javaannotations/JavaAnnotationsTest.java`, `samples/petstore-quarkus/src/main/recordbuf-proto/petstore/v1/petstore.proto`
- Create: `fixtures/src/main/java/bijnagte/recordbuf/fixture/javaannotations/api/Kinds.java` (an annotation type with one element per kind: `String`, `boolean`, `byte`, `short`, `int`, `long`, `float`, `double`, `char`, `Class<?>`, an enum, a nested annotation, and arrays, including one left empty)
- Test: `fixtures/src/test/java/bijnagte/recordbuf/fixture/javaannotations/JavaAnnotationsTest.java`

**Approach:**
- Rewrite each fixture option value to the message form, keeping today's cases: the `@` inside strings, the keyed annotation with a nested annotation, the carrier, the oneof and the map field.
- Put `Kinds` on one message with a value for every element, using the int kind for `byte` and `short`. Use an enum nested in `Kinds` to exercise nested type imports.
- Rewrite the Quarkus sample's three annotation options. `PetStoreProtoShapeTest` compares message shapes, not options; confirm it still passes.

**Execution note:** Lands together with U2 and U3. Before changing the Quarkus proto, keep a copy of its generated `.rec` sources and diff them afterwards: they must be byte-identical.

**Test scenarios:**
- Reflection reads every `Kinds` element back with the expected value, including `byte`/`short` from the int kind, the empty array, the nested annotation's value and the enum constant.
- The existing placement assertions in `JavaAnnotationsTest` still pass.
- Integration: the Quarkus sample builds and its scenario suite passes with the migrated proto.

**Verification:** `./gradlew build` is green, including the fixtures' coverage gate and the samples; the Quarkus sample's generated records are byte-identical to before.

---

### U5. Documentation

**Goal:** Every doc that shows the annotation options shows the structured form.

**Requirements:** R13

**Dependencies:** U4

**Files:**
- Modify: `site/docs/reference/options.md` (options table and *Adding your own annotations*), `samples/petstore-quarkus/README.md` (the options table), `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md` (item 5 no longer has a generator site for `J.unchecked`)

**Approach:**
- In the site reference, change the table's value column from `"<annotation>"` to the message form, and replace the section's example with the structured one. Add a short table of value kinds that calls out the explicit literal kinds and their rendered Java, and state that constant references are not supported.
- In the Quarkus README, show the structured proto value next to the annotation it produces.
- Check `README.md`, `CONCEPTS.md` and `samples/scenarios/README.md` for the string syntax; they mention the options only by name today.

**Test expectation:** none -- documentation only. Build the site locally if MkDocs is available.

**Verification:** No doc in the repo shows a `*_java_annotation` option with a string value.

---

## Verification Contract

| Gate | Applies to | Signal |
|---|---|---|
| `./gradlew :recordbuf-codegen:check` | U1 | Codegen tests and coverage gate pass |
| Generated-source diff of the fixtures before and after | U1 | No difference |
| `./gradlew build` | U1, then U2–U4 together, then U5 | Green: compile with `-Werror`, Error Prone and NullAway, Spotless, Checkstyle, tests, coverage gates and the sample builds |
| `./gradlew spotlessApply` before each commit | All | No formatting diff left |
| Quarkus sample generated `.rec` diff before and after | U4 | No difference |
| `./gradlew :recordbuf-generator:installDist`, then protoc with the plugin on a scratch `.proto` using every value kind | U3, U4 | Generated output compiles |

---

## Definition of Done

- The four options take the annotation message on tags 50021–50024, and no string form remains in the options proto, the generator or any `.proto` in the repo.
- `JavaAnnotation.Parser` and its tests are deleted; no generator code calls `J.unchecked`.
- Every acceptance example has a passing test.
- `./gradlew build` is green with no lowered coverage minimum and no changed golden.
- U1 changed no generated output, and the Quarkus sample's generated records are unchanged.
- The docs listed in U5 show the structured form.
- No leftover experimental code, scratch protos or debug output in the diff.

---

## Risks

- **The renderer's positional fix (KTD5) could change existing output.** No current caller combines `value` with another argument, so U1's generated-source diff catches it if one does.
- **Escaping changes (KTD7) could change existing output.** The same diff covers it; any difference is a stop condition, not something to accept.
- **Short member names in other languages.** A team compiling the options proto for Python or Go gets mangled accessors. This only affects reading the options outside recordbuf, which nothing does today.

---

## Sources

- `generator/src/main/java/bijnagte/recordbuf/plugin/model/JavaAnnotation.java`: the parser this replaces.
- `generator/src/main/java/bijnagte/recordbuf/plugin/core/RecordSourceMapping.java` (`javaAnnotation`): the one `J.unchecked` site.
- `codegen/src/main/java/bijnagte/recordbuf/codegen/source/ArgValue.java`, `Arg.java` and `SourceRenderer.renderArg`: the annotation AST and the positional and empty-array behaviour this plan fixes.
- `codegen/src/main/java/bijnagte/recordbuf/codegen/source/StringLiteral.java`: the current escape set (backslash, quote, CR, LF, tab only).
- `options/src/main/proto/recordbuf_options.proto`: the four options and their documented syntax.
- `fixtures/src/test/proto/java_annotations.proto` and `JavaAnnotationsTest`: the placement fixture to migrate.
- `samples/petstore-quarkus/src/main/recordbuf-proto/petstore/v1/petstore.proto`: the real-world uses (`Key` with nested `FieldSet`, `Union`, `Name`).
- `site/docs/reference/options.md`, section *Adding your own annotations*.
- `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`: the `J` facade rules and the output-diff discipline.
- A planning probe with protoc 36.2 confirmed that proto fields named `string`, `bool`, `int`, `float`, `char`, `class` and `enum` compile, and that `annotation` and `array` nest recursively in text format.
