---
title: Adding Code Snippets with Annotations to the Docs Site
date: 2026-12-19
category: docs/solutions/workflow-issues/
module: site-docs
problem_type: workflow_issue
component: documentation
severity: medium
tags:
  - site-docs
  - snippets
  - documentation
  - testing
  - zensical
applies_when:
  - "Adding a generated file as a code example to the documentation site"
  - "Showing recordbuf output (Java, proto, GraphQL, Avro) in a feature page"
  - "Keeping committed doc examples in step with the generator"
causes:
  - "A hand-written code block in a feature page drifts from the generator's real output"
  - "Committed example files show shapes that no longer match what the plugin emits"
resolved_by:
  - "Zensical Snippets extension reads the committed file at build time"
  - "SnippetDriftTest compares the stripped committed file against the fresh generator output"
related_components:
  - "site/docs/snippets/"
  - "samples/petstore"
  - ".github/workflows/docs.yml"
summary: |
  A docs page embeds a generated file by pointing the Snippets extension at a
  committed copy under `site/docs/snippets/`. That copy carries annotation
  markers (`(n)`, `(n)!`) the theme renders as numbered callouts, and a
  drift test in the petstore sample fails the build when the committed copy
  and the generator's fresh output diverge.
metadata:
  author: reviewer
  last_updated: "2026-12-19"
  status: completed
  trigger_issue: "U2"
  scope_tags:
    - site-docs
    - snippets
    - testing
---

# Adding Code Snippets with Annotations to the Docs Site

## Context

The docs site shows generated output so readers can see what the plugin produces for a
`.proto`. But the docs build (`zensical build`, run by `.github/workflows/docs.yml`) does not
run Gradle — it has no way to invoke the generator. So the example code cannot be generated
at docs-build time; it is **committed**, like any other source in the repo.

That creates a drift risk: a generator change can silently make the committed example
stale. The answer is a **drift check** that lives in the sample build (where the generator
actually runs), not in the docs build.

## Guidance

### Directory layout

Snippet files live under `site/docs/snippets/<group>/`, where `<group>` is the **docs page**
that embeds them (`index` for the landing page, `validation` for `features/validation.md`, …).
Feature pages use their file name; any other page prefixes its section, so that pages with the
same name stay apart (`reference-graphql` for `reference/graphql.md`, next to `graphql`).
Each page gets its own copies, even of a file another page already uses, because the
annotation markers and range names in a copy belong to one page: a shared copy would force
two pages to agree on marker numbering. The file extension matches the language of the
cited file (`.java`, `.proto`, `.graphqls`, `.avsc`).

File names are conventionally tied to the **sample type** they mirror (`Pet.java`,
`PetIdView.java`), not to the feature being discussed.

### Register the snippet in the inventory

`site/docs/snippets/inventory.json` is a flat map: key = the snippet file's path relative to
`site/docs/snippets/`, value = the generating file's path relative to the **sample root**.

```json
{
  "validation/petstore.proto": "../proto/petstore/v1/petstore.proto",
  "validation/PetData.java": "build/generated/sources/recordbuf/main/java/io/github/bijnagte/petstore/model/PetData.java",
  "graphql/PetGraphQlController.java": "src/main/java/io/github/bijnagte/petstore/graphql/PetGraphQlController.java",
  "avro/OrderEventAvroSchema.avsc": "build/generated/resources/recordbuf/main/petstore/v1/OrderEventAvroSchema.avsc",
  "index/greeting.json": "src/test/resources/docs/landing/greeting.json"
}
```

The value is usually a **generated** location (never committed: it is produced by the
sample's build), which is what the drift test reads. A value may also name one of the sample's
own sources (`src/main/java/...`, `src/test/...`) when a page shows the app code that uses the
generated output; the drift test checks those the same way. The test also enforces the inventory
is bidirectional: every snippet on disk must be inventoried, and every inventory entry must
exist on disk.

The `.avsc` schemas are JSON, which has no comments, so they carry no annotation markers. Their
copies still use named ranges, written as `// --8<-- [start:NAME]` lines: the copy is never parsed as
JSON, Snippets drops the marker lines when it embeds the range, and the drift test drops them before
comparing. Prefer a named range to a line range (`file.avsc:121:148`): if the generated schema
shifts, a line range silently selects different lines while the drift test still passes.

### Embed the snippet in a docs page

A docs page pulls the file (or a named range of it) with the Zensical Snippets
directive, resolved against the `docs` base path configured in `site/zensical.toml`:

```text
--8<-- "snippets/validation/petstore.proto:petid"
```

The optional `:range` suffix selects a **named range** defined inside the snippet file
itself with `// --8<-- [start:NAME]` … `// --8<-- [end:NAME]` comment lines (the comment
token matches the file's language — `#` in `.graphqls`). The range markers live in the
snippet file; the docs page just names the range.

### Add annotation markers

Zensical's `content.code.annotate` feature turns comments of the form `(n)` into
numbered callouts that render beside the code line. Two forms are used, and the comment
token depends on the file type (`//` in `.java` and `.proto`, `#` in `.graphqls`/`.graphql`;
other file types such as `.avsc` carry no annotation markers):

- **Trailing `(n)`** — the marker is the **entire trailing comment**, with no annotation
  text of its own:

  ```java
  @JsonIgnore @JsonAnyGetter @JsonAnySetter @Nullable Map<String, JsonNode> jsonExtras, // (1)
  ```

- **Middle `(n)!`** — the marker sits **mid-line** (immediately after the code), and the
  **annotation text follows it on the same line**. This is the form that carries a written
  explanation alongside the marker:
  ```proto
    (recordbuf.java_type) = "java.util.UUID", //(5)! Identifier-shaped: the wire stays a plain string, but the record holds a UUID.
  ```

The `!` in `(n)!` is what distinguishes the annotated-text form from the bare `(n)` form.
Material binds marker `(n)` to the n-th item of the numbered list that follows **that code
block** (`{ .annotate }`), so number the markers from 1 within each embedded range, and
keep the list after the block in the same order. Because the copy belongs to one page, its
numbering only has to fit that page.

### Indentation of a named range

The site sets `dedent_subsections: true`, so a named range is embedded without the indentation it
has in its file: a method body or a class member starts at the left margin. When one code block joins
ranges of different depths (a record header, then its constructor), indent the deeper `--8<--` line
by the depth it should keep, for example two spaces before the constructor's include. Snippets
indents an include by its directive's indentation.

### Show usage code and output from a doc test

When a page shows code a user writes, or the output it prints, put that code in a test in the
sample (as `LandingPageExamplesTest` does for the landing page) and embed its marked range. When the pet store
has no message of the shape the page is about, add a small proto under `src/test/proto/docs/<topic>/v1/`, as the page
on sealed messages does. The test
runs the code, and asserts the output against a resource file that the page embeds too, so neither
the code nor the output on the page can be wrong without failing the build. Keep the embedded lines
under about 85 characters: the page's code column is narrower than Google Java Format's 100.

### Verify with the drift test

The `SnippetDriftTest` in `samples/petstore` compares each committed snippet against the
sample's generated output: it strips the annotation markers from both sides and fails the
build with a diff on any mismatch. The pet store sample is a standalone Gradle build (the Quarkus sample is the one Maven build), so
run it from the sample directory:

```bash
cd samples/petstore
./gradlew test --tests "io.github.bijnagte.petstore.SnippetDriftTest"
```

The stripping removes only the annotation markers (the `(n)` / `(n)!` comments and the
`--8<--` range lines), never the code's own comments, so the stripped snippet must equal
the raw generated file byte-for-byte.

## Why this matters

A feature page is a claim about behavior. If the snippet and the generator's output
diverge, the page is wrong — and readers building against the docs get behavior the docs do
not describe. The drift check is what makes the docs self-policing: the example cannot
silently go stale, because any generator change that should be mirrored in the docs fails
the build until the committed snippet is updated.

## When to apply

- You are adding or updating a code example on a feature page and the example is a
  **generated file** (or an excerpt of one).
- You changed the generator or the petstore proto and need to check whether the docs
  snippets are still accurate.
- You are adding a **new** generated file type to the docs and need to register it.

Do **not** hand-edit a snippet to make it "look right" — a wrong committed snippet is a
stop condition. Fix the generator or the input, regenerate, and re-copy.

## Examples

### A trailing marker on a record component

```java
@JsonIgnore @JsonAnyGetter @JsonAnySetter @Nullable Map<String, JsonNode> jsonExtras, // (1)
```

### A middle marker carrying annotation text

```proto
  (recordbuf.java_type) = "java.util.UUID", //(5)! Identifier-shaped: the wire stays a plain string, but the record holds a UUID.
```

### A named range pulled into a page

Inside the snippet file:

```proto
// --8<-- [start:petid]
message PetId {
  option (recordbuf.view) = {};

  string id = 1 [
    (recordbuf.java_type) = "java.util.UUID", // Identifier-shaped: the wire stays a plain string, but the record holds a UUID.
    (recordbuf.constraints) = {not_null: true} // (1)
  ];
}
// --8<-- [end:petid]
```

The `// Identifier-shaped: …` comment is the proto's own and stays in the copy; only the `// (1)`
marker is the page's.

On the docs page:

```text
--8<-- "snippets/validation/petstore.proto:petid"
```

## Related / meta

### Category

`docs/solutions/workflow-issues/` — the category directory for this entry.

### Related

- **`CONCEPTS.md`** — glossary in the repo root.
- **The snippet inventory** — `site/docs/snippets/inventory.json` (the map of snippet
  files to their generated sources).