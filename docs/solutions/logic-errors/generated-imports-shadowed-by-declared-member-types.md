---
title: "Generated imports silently shadowed by the file's own member types and by java.lang"
date: "2026-12-10"
category: "docs/solutions/logic-errors"
module: "bijnagte.recordbuf.codegen"
problem_type: logic_error
component: codegen
symptoms:
  - "A field annotation named like a nested message fails to compile: 'Pet.Tag is not an annotation type'"
  - "A class literal named like a nested type compiles as the nested type (Tag.class means Pet.Tag.class), a wrong value with no error"
  - "An option type named String or Override is imported and every short String or @Override in the file binds to it"
root_cause: scope_issue
resolution_type: code_fix
severity: high
related_components:
  - generator
tags:
  - codegen
  - type-collector
  - imports
  - shadowing
  - name-collision
  - java-lang
  - java-annotation
---

# Generated imports silently shadowed by the file's own member types and by java.lang

## Problem

The codegen `TypeCollector` imports any out-of-package type whose simple name no other referenced type shares. It did not count the types the file itself declares, nor the `java.lang` types a file uses implicitly. An imported type named like a nested type of the generated record, or like a `java.lang` type, was shadowed or did the shadowing. The result was a compile error at best and a silently wrong class at worst. Typed `*_java_annotation` values (PR #49), which import annotation types, class literals and enum types written by the `.proto` author, made this reachable.

## Symptoms

With `Pet`, which has a nested message `Tag`, a oneof `kind` (sealed interface `Pet.Kind`) and a `Builder`:

- `string name = 2 [(recordbuf.field_java_annotation) = {type: "com.example.Tag"}];` generated `import com.example.Tag;` and `@Tag String name`. javac failed: "Pet.Tag is not an annotation type".
- `element {class: "com.example.Tag"}` generated `@Using(Tag.class)`, which compiles as `Pet.Tag.class`. Nothing fails; the annotation holds the wrong class.
- `class: "com.example.String"` generated `import com.example.String;`, so the record's `String name` component and every other short `String` bound to the user's type. With `com.example.Override`, every generated `@Override` bound to it.

## What Didn't Work

- **Relying on the existing collision check.** A collision was two referenced types with the same simple name. The record's own nested types never collided with an option type. Their collision key is the outermost enclosing name (`Pet` for `Pet.Tag`), not `Tag`. So `com.example.Tag` looked unique.
- **The first version of the fix changed an unrelated generated file**, the fixtures' generated `Holder` record (`fixture/identity/rec/Holder.java` under the fixtures' build output, not a tracked file). Four places in `RecordSourceMapping` built references to oneof types (the interface, its value records, the Builder field and its parameter) with only the record's simple name as the enclosing chain. For a nested record `Holder.Inner`, that named `Inner.Pick` instead of `Holder.Inner.Pick`. The new rule saw a type the file does not declare and wrote it fully qualified. The real fix was to build those references with `recordRef.sub(...)`, as the codec already did. Holder was then byte-identical again.

## Solution

Two rules in `codegen/src/main/java/bijnagte/recordbuf/codegen/TypeCollector.java` and `TypeRef.Named` (merged in PR #49):

1. **Declared names hide everything else.** `SourceRenderer` declares the file's top-level type and every nested type, at any depth, to the collector (`declareAll` calls `TypeCollector.declare`). `TypeRef.Named.hiddenByDeclaredType` is true for a type the file does not declare when the first name of its short form equals a declared type's simple name. Such a type is written fully qualified and not imported, whether it is imported, in the same package, or in `java.lang`.
2. **`java.lang` names are always collided.** `TypeCollector.JAVA_LANG_TYPES` lists the public top-level `java.lang` types. A type outside `java.lang` with one of those simple names is always written fully qualified and never imported. The rule is unconditional because a file can use `String` or `Override` short in raw template text the collector cannot see.

After the fix, the first symptom renders `@com.example.Tag String name` and the class literal `com.example.Tag.class`.

## Why This Works

A single-type import is shadowed by a member type in scope (JLS 6.4.1), and the record's component list and body are inside that scope. An import also shadows `java.lang`, which is only imported on demand. A fully-qualified name is never shadowed by either. So whenever the short name could mean something else, writing the full name is always correct.

## Prevention

- When the generator references a type nested in a record, build the reference with the record's own `TypeRef` (`recordRef.sub(...)`), never from a simple name. A wrong enclosing chain now shows up as an unexpected fully-qualified name in a fixture diff.
- `codegen/src/test/java/bijnagte/recordbuf/codegen/DeclaredTypeShadowingTest.java` and the shadowing cases in `JavaAnnotationEmissionTest` pin the rules. The `java_annotations.proto` fixture compiles a field annotated `@api.Tag({api.Kind.class, api.Builder.class}, shape = api.Shape.ROUND)` on a `Pet` that declares `Tag`, `Kind`, `Builder` and `Shape` itself.
- After any collector change, byte-diff the fixtures' and the samples' generated sources before and after. That diff is what caught the oneof reference bug.
- Known gaps:
  - A nested enum is declared under a top-level-style name, so a same-package top-level type with that simple name is still not qualified. This predates the fix.
  - A message named like a `java.lang` type (e.g. `String`) still hides that type within its own package. This also predates the fix.
  - `JAVA_LANG_TYPES` is a fixed list and will miss types added in later JDKs.

## Related Issues

- `docs/solutions/design-patterns/generated-java-through-the-codegen-source-ast.md`: how generated types and imports are resolved
- `docs/solutions/tooling-decisions/enable-unnecessarily-fully-qualified-codegen-short-names.md`: the opposite pressure, toward short names
- `docs/solutions/design-patterns/escaping-literals-in-generated-java.md`: the other generated-code safety rule from the same change
- PR #49
