# Deepen docs: a features section and docs samples sourced from the petstore Spring sample

**Status:** implementation-ready
**Date:** 2026-12-15 (refined: petstore-sourced samples, `site/docs/snippets/`, drift check in the sample build, one-page-at-a-time delivery)
**Branch:** `35f3tauz/moody-dolphin`
**Plan type:** touchstone (evolving, via the ce-compound workflow)
**Related:** `site/`, `samples/petstore/`, `samples/proto/petstore/v1/petstore.proto`, `.github/workflows/docs.yml`

## Goal capsule

Restructure the adopter docs around **capabilities**, not the project's internals, and back
every code sample with the **committed, annotated** output of the **petstore Spring sample** —
the docs' shared worked example — which the site embeds via mkdocs-material's Snippets from
`site/docs/snippets/`. A build-time drift check **in the sample build** keeps the committed
copies in sync with the generator, so the embedded example cannot drift. The work lands
incrementally: the landing page first, then the snippet and drift-check infrastructure, then
the remaining feature pages **one at a time**.

## Product contract

### Requirements

- R1. The docs gain a top-level **Features** section, one page per capability: **validation,
  GraphQL, Avro, JSON, views and composition, evolution and compatibility** (six pages).
- R2. A **"What you can do with recordbuf"** landing page lists the capabilities and links
  into each feature page, so a reader can pick a capability on the merits of the capability, not
  on the file layout.
- R3. Existing **setup and reference pages stay distinct** — "how do I build with recordbuf" and
  "what exactly does this artifact produce" have their own home.
- R4. The six features share **one worked example** — the **petstore Spring sample** domain —
  across the feature pages, so a reader follows the same domain through validation, GraphQL,
  wiring, and encoding.
- R5. The example is **moderately complex**: the petstore schema (`enum`, `oneof`, `map`,
  `Timestamp`, validation constraints, views, an entity/ref, and a GraphQL schema with a
  mutation), so each feature page has real setup to teach with.
- R6. The feature pages show the example **end to end**: the starting `.proto`, the generated
  Java, the mapped types, and the generated config (`.graphqls`, `.schema.json`) and wiring.
- R7. The docs prove **roundtrip behaviour** (decode into the unknown-field carrier, re-encode),
  the **error shape** when a required field is missing, and **how the reader can see that for
  themselves**, using a maintained page rather than loose code samples in the issue tracker.
- R8. The docs are **checked for drift against the generator's real output** by a build-time
  comparison that normalizes away the annotation markers, not independently by a second
  assertion library (per `~/.pi/agent/AGENTS.md`: "Treat both as representation rules — if
  content and exec diverge, stop as a blocking problem").
- R9. The feature pages **live in the site's own information architecture**: nav grouping is
  closable-to-top-level, not buried under `reference/`.
- R10. The docs' code samples are **sourced from the petstore Spring sample**
  (`samples/petstore/` and its shared proto
  `samples/proto/petstore/v1/petstore.proto`). The sample's generated output is **not
  committed** by the sample; instead, a **committed, annotated copy** of the relevant output
  lives in **`site/docs/snippets/`**, and the site embeds that committed copy with
  mkdocs-material's **Snippets** extension. A build-time **drift check** regenerates the code
  and compares (after stripping the annotation markers) against the committed copy, so the
  embedded example cannot drift from the generator.
- R11. The snippet copies are **docs-specific** — they are not the fixtures' test data and are
  not reused by the test suite. They exist to be the docs' source of examples, sourced from the
  petstore Spring sample.

### Personas

- **Adopter** evaluating whether to try recordbuf (their job: "do I understand what this does, and
  how would I read it?").
- **Adopter building a concrete feature** (their job: "I need to serve GraphQL / do validation /
  emit JSON, where's the real code?").
- **Reader inside the docs** who wants to know which artifact produces what (they don't have
  `codegen`/`runtime`/`avro` model in their head, per ADR-KTD5).

### Domain model

- **Feature page** — one capability's page: its mental model, the worked example, the
  generated output, the configuration, and the failure shape.
- **Docs sample source** — the **petstore Spring sample** (`samples/petstore/`) and its shared
  proto (`samples/proto/petstore/v1/petstore.proto`); the docs' worked example and the source
  of the generated code the docs embed. There is **no dedicated docs module** — the docs borrow
  the petstore sample's generated output.
- **Docs snippet (committed, annotated)** — a committed, docs-specific copy of the generated
  code (with the in-code annotation markers `// (n)`) in **`site/docs/snippets/`**. These are
  what the docs embed (via Snippets) and what carries the markers mkdocs-material renders.
- **Generated reference (non-committed)** — the fresh generator output, produced by the
  petstore sample's build into `samples/petstore/build/generated/…`. It is the reference the
  drift check compares against; it is never committed.
- **Drift check** — a task **in the petstore sample build** that regenerates the code, reads
  each committed, annotated snippet, **strips the annotation markers in memory**, and
  compares against the corresponding generated file. A mismatch fails the build. It lives in
  the sample build because the drift that matters is a change to that project (its proto, or
  the generator behind it) making the committed docs snippets stale.
- **Snippet include** — a mkdocs-material Snippets directive (`--8<-- "snippets/path:lines"`)
  that pulls the committed, annotated file (or a line range of it) into a docs page's code
  block, with the path resolved against the docs directory.

### Product rules

- The example is shared across the feature pages (a shared vocabulary, per KTD10).
- The docs show the **raw type and the built query input** for a feature, not only the happy path.
- The docs tell a reader how to **read what they generate**, not only how it looks.
- The docs include **navigation for the next step** into a real app into the feature pages.
- The docs **state the boundaries** of each feature (what it does not do).
- The docs **do not claim a feature is safe or best-in-class** until its documented confidence
  level is founded (per KTD6: a page that overstates a feature's status is a correctness bug).

### Out-of-scope

- New feature pages for capabilities that already have one (gRPC is already a feature; it is not
  duplicated here).
- Restructuring the reference docs or changing the generator's output.
- Adding a second, independent test/parity layer (the drift check is the single source of truth).
- Adding to or publishing the petstore sample app — the docs only **borrow its generated
  output** as examples; they do not change the sample or publish it as a library.
- Rewriting the existing tutorial's prose beyond sourcing its samples from the petstore
  snippets.

## Visualizations

```mermaid
flowchart TD
  Proto["petstore proto (samples/proto/.../petstore.proto)"] --> SampleBuild["petstore sample build (in-repo generator, Gradle plugin)"]
  SampleBuild --> Generated["generated reference (samples/petstore/build/generated, non-committed)"]
  Generated --> Copy["copy to site/docs/snippets/"]
  Copy --> Annotate["add annotation markers (// (n))"]
  Annotate --> Committed["committed, annotated snippet (site/docs/snippets)"]
  Committed --> Snippets["mkdocs Snippets extension (--8<--)"]
  Snippets --> Pages["feature pages (validation, graphql, avro, json, views, evolution)"]
  Pages --> Landing["What you can do with recordbuf (index)"]
  Landing --> Nav["site nav (Features section)"]
  Generated --> Drift["drift check (sample build): strip markers, compare"]
  Committed --> Drift
```

**Key flows**

- A reader lands on "What you can do with recordbuf," follows a capability list into the
  feature page for "validation."
- That page sources the `.proto`, the generated record, the mapper and the wiring from the
  committed, annotated snippet via Snippets, and shows the failure (a missing required field)
  via a test or a recorded output.
- The reader sees how the pieces fit together, then can navigate on to the next capability.
- A maintainer who changes the petstore sample's proto (or the generator) re-runs the sample
  build, copies the new output to `site/docs/snippets/`, re-adds the annotation markers, and
  commits; the drift check in the sample build then confirms the committed copy matches.

**Code and data shapes**

- A feature page has eight sections: **A** mental model, **B** the starting `.proto`,
  **C** the generated Java, **D** the mapped types and wiring, **E** the generated config
  (`.graphqls`, `.schema.json`), **F** the failure shape, **G** how to see it for themselves,
  **H** the next step into a real app.
- The docs' snippet source is the petstore sample's generated output; the committed, annotated
  copies live under `site/docs/snippets/`.
- A snippets include names a file and an optional line range (`--8<-- "snippets/file.java:4:6"`).

| View | Direction | Start node | End node |
|---|---|---|---|
| Reader request (feature) | out | reader | feature page (capability) |
| Feature page sample source | in | committed, annotated snippet (via Snippets) | docs page code block |
| Nav decision point | in | "What you can do with recordbuf" | feature page |
| Drift check input | in | generated reference (sample build) + committed snippet (stripped) | comparison result |

## Resolution notes

- **R4 / shared vocabulary** — the six pages share the petstore Spring example, so a reader
  follows the same domain through validation, GraphQL, wiring, and encoding (matches the
  existing "read it once, deeply" orientation in `~/.pi/agent/AGENTS.md`).
- **R9 / nav grouping** — nav grouping is closable-to-top-level, not buried under
  `reference/`; the setup docs are where install/build language lives, and the function
  references are where API/command reference language lives (the existing KTD5).
- **R10 / committed, annotated copy + drift check (not build-time generation)** — the docs'
  build is `mkdocs build` (`.github/workflows/docs.yml`), which does not run Gradle, so
  build-time generation would require wiring the Gradle build into the docs build. Instead, the
  sample's generated output is **not committed**: the sample build produces it, a maintainer
  copies it to `site/docs/snippets/` and adds the annotation markers, and a **drift check**
  regenerates and compares (after stripping the markers) to keep the committed copy in sync.
  This keeps the docs build independent and the embedded code provably the generator's real
  output, **and** lets the committed copy carry in-code annotations.
- **The annotations / snippets conflict — resolved by this scheme.** mkdocs-material's
  `content.code.annotate` feature reads `// (n)` markers *inside the code block's own
  comments*. A Snippets include reproduces the file's actual contents, so the markers must live
  in the file the Snippets embeds. The earlier scheme (embed the raw generated output) could not
  carry in-code annotations without polluting the generator's real output. The new scheme puts
  the annotations on the **committed, annotated copy** (the docs' source), which is what the
  Snippets embeds, and the drift check **normalizes by stripping the markers** before
  comparing against the generated reference. So the committed copy can carry the annotations
  (and they render), and the no-drift guarantee still holds.
- **The drift check lives in the sample build** — the drift that matters is a change to the
  petstore sample project (its proto, or the generator behind it) making the committed docs
  snippets stale. A check wired into that build runs whenever the sample builds (the root
  `check` runs each sample via an Exec task, and CI runs the root `check`), so it catches that
  change without a second pipeline.

## Outstanding questions

- ### Ask the owners: What scope applies to the "how to see it for themselves" flow?
  - **What we know:** the petstore Spring sample is a full application with servers and tests,
    and the docs only borrow its generated output.
  - **What we need deciding:** does "see that for themselves" mean only the generated output, or a
    runnable snippet that decodes a payload and re-encodes it (a small `main` the reader runs)?
  - **What would change the answer:** if the docs should show a runnable roundtrip, the reader
    would run it against the petstore sample, not a docs-only module.
  - **Code or test task?**: the petstore sample already exposes the generated classes, so a
    runnable roundtrip would be a task the reader runs there.
  - **If structural analysis confirms the owners: I need to stay static:** a runnable
    roundtrip is not a docs page, so it does not contradict this decision.
- ### Ask the owners: the petstore proto has no `Duration` field — how should the Avro/JSON
  pages cover the `Duration` WKT conversion?
  - **What we know:** the petstore proto exercises `Timestamp` but not `Duration`; the
    authoritative `Duration` round-trip behaviour is tested in the fixtures
    (`wellKnownSubSecondDurationRoundTripsThroughAvro`).
  - **What we need deciding:** cover `Duration` via the existing WKT machinery with a
    reference to the fixtures' tests, or extend the petstore proto (which would ripple into
    every sample that shares it)?

## Decision-advisory

The scheme is **petstore-sourced, committed, annotated copies in `site/docs/snippets/` + a
strip-and-diff drift check in the sample build** (chosen this session). The earlier scheme
(dedicated `samples/docs/` module) is superseded: the petstore Spring sample already
generates the six features' output, so a dedicated module would duplicate it. A third option —
hand-written code blocks with annotations and no drift check — is rejected: it trades away the
compile-level guarantee. Revisit only if the strip-and-diff approach is found to produce bad
pages or the marker formatting proves too fragile.

## Output targets

- **CLI commands — what a user run should produce**

| Command | Target output (file, script, console, message) |
|---|---|
| `./gradlew -p samples/petstore build` | the petstore sample builds; its generated output lands in a scratch, non-committed location |
| `mkdocs build --strict` (in `site/`) | the site builds with the new feature pages and embedded snippets |
| the drift-check task (in the sample build) | regenerates, strips markers from each committed snippet, compares; fails on drift |

- **Files**

| Path | Type | Purpose |
|---|---|---|
| `site/docs/snippets/` | new committed location | the **annotated** copies of the petstore-generated code the docs embed |
| `site/docs/features/*.md` | new docs pages | the six feature pages (validation, graphql, avro, json, views, evolution) |
| `site/mkdocs.yml` | modified | the Snippets extension, `content.code.annotate`, and the new nav section |
| `site/docs/index.md` | modified | the "What you can do with recordbuf" landing/list |
| `samples/petstore/build.gradle.kts` | modified | the drift-check task (it owns the generation) |

- **Installed code / tool source files** — the drift-check task in the petstore sample build
  (it reads the sample's generated output and the committed snippets, strips the markers, and
  compares).
- **Documentation** — the feature pages, the landing page, the site README.
- **Scheduled task (files)** — none.
- **Scheduled task (unknown task)** — the drift check is a build/CI task, not a scheduled task.
- **Verification command(s)** — `./gradlew -p samples/petstore build`, the drift-check task,
  `mkdocs build --strict`.
- **Other transition inputs** — the fixtures' golden matrix (the behavior the docs must not
  contradict), the petstore sample's build (the source of the generated output).

## Implementation units

The work lands in the order the user asked for: **the landing page first, then the snippet and
drift-check infrastructure, then the remaining feature pages one at a time.**

- **U1. The landing page and nav.**
  **What it does:** rewrites `site/docs/index.md` into the "What you can do with recordbuf"
  capability list/landing and adds the Features section to the site nav. The per-feature links
  are wired in incrementally as each feature page lands, so every increment keeps
  `mkdocs build --strict` green.
  **Ways a single family of commands proves the work:** the site builds and the landing page is
  a capability list.
  **Passes its task?**: the landing page lists the capabilities and the nav groups them.
  **Acceptance criteria**: the landing page is a capability list; the nav has a Features
  section closable to top level; the build is green.
  **Reverts command**: revert `site/docs/index.md` and `site/mkdocs.yml`.

- **U2. The snippet and drift-check infrastructure.**
  **What it does:** creates `site/docs/snippets/` and populates it with the annotated copies of
  the petstore-generated code (the generated output plus the in-code annotation markers
  `// (n)`). Enables mkdocs-material's Snippets extension and `content.code.annotate` in
  `site/mkdocs.yml` so the docs pages embed the committed, annotated files. Wires the
  **drift-check task in the petstore sample build**: it regenerates the sample's code, reads
  each committed, annotated snippet, **strips the annotation markers in memory**, and
  compares against the corresponding generated file; a mismatch fails the build. It is wired
  into the sample's `check`, so it runs from the root `check` and CI.
  **Ways a single family of commands proves the work:** `mkdocs build --strict` renders the
  embedded blocks with their annotations, and the drift-check task fails when a committed
  snippet drifts.
  **Passes its task?**: the site builds and the embedded code matches the committed snippets,
  and the drift check catches drift.
  **Acceptance criteria**: the committed snippet location exists and is annotated; the
  Snippets extension and `content.code.annotate` are enabled; the include syntax works; the
  rendered blocks carry the annotations; the drift check is wired into the sample build and
  fails on drift; the stripping removes only the annotation markers, not the code's own
  comments.
  **Reverts command**: remove `site/docs/snippets/`, the drift-check task, and the
  `site/mkdocs.yml` changes.

- **U3. The validation feature page.**
  **What it does:** writes the validation feature page, following the eight-section shape and
  sourcing its samples (the generated record's validation constraints, the mapped types and
  wiring) from the committed, annotated snippets.
  **Ways a single family of commands proves the work:** the site builds and the page renders the
  feature's mental model, example, generated output, and failure shape.
  **Passes its task?**: the page exists and covers validation.
  **Acceptance criteria**: the page follows the eight-section shape; its samples are sourced
  from the committed snippets; it states the feature's boundaries; the landing page links to it.
  **Reverts command**: remove the validation feature page and its landing link.

- **U4. The GraphQL feature page.**
  **What it does:** writes the GraphQL feature page (the `.graphqls`, the wiring, the
  mutation input), sourcing its samples from the committed, annotated snippets.
  **Ways a single family of commands proves the work:** the site builds and the page renders.
  **Passes its task?**: the page exists and covers GraphQL.
  **Acceptance criteria**: the page follows the eight-section shape; its samples are sourced
  from the committed snippets; it states the feature's boundaries; the landing page links to it.
  **Reverts command**: remove the GraphQL feature page and its landing link.

- **U5. The Avro feature page.**
  **What it does:** writes the Avro feature page (the Avro wrapper, the WKT conversions),
  sourcing its samples from the committed, annotated snippets.
  **Ways a single family of commands proves the work:** the site builds and the page renders.
  **Passes its task?**: the page exists and covers Avro.
  **Acceptance criteria**: the page follows the eight-section shape; its samples are sourced
  from the committed snippets; it states the feature's boundaries; the landing page links to it.
  **Reverts command**: remove the Avro feature page and its landing link.

- **U6. The JSON feature page.**
  **What it does:** writes the JSON feature page (the Jackson annotations and serializers),
  sourcing its samples from the committed, annotated snippets.
  **Ways a single family of commands proves the work:** the site builds and the page renders.
  **Passes its task?**: the page exists and covers JSON.
  **Acceptance criteria**: the page follows the eight-section shape; its samples are sourced
  from the committed snippets; it states the feature's boundaries; the landing page links to it.
  **Reverts command**: remove the JSON feature page and its landing link.

- **U7. The views and composition feature page.**
  **What it does:** writes the views and composition feature page (the view interfaces, the
  flattened accessors, `to<View>()`), sourcing its samples from the committed, annotated
  snippets.
  **Ways a single family of commands proves the work:** the site builds and the page renders.
  **Passes its task?**: the page exists and covers views and composition.
  **Acceptance criteria**: the page follows the eight-section shape; its samples are sourced
  from the committed snippets; it states the feature's boundaries; the landing page links to it.
  **Reverts command**: remove the views feature page and its landing link.

- **U8. The evolution and compatibility feature page.**
  **What it does:** writes the evolution and compatibility feature page (the unknown-field
  carrier, the round-trip behaviour), sourcing its samples from the committed, annotated
  snippets.
  **Ways a single family of commands proves the work:** the site builds and the page renders.
  **Passes its task?**: the page exists and covers evolution and compatibility.
  **Acceptance criteria**: the page follows the eight-section shape; its samples are sourced
  from the committed snippets; it states the feature's boundaries; the landing page links to it.
  **Reverts command**: remove the evolution feature page and its landing link.

- **U9. The tutorial rewire.**
  **What it does:** re-points the tutorial's code samples at the petstore-sourced committed,
  annotated snippets, per the user's request that the tutorial's samples "must work" and be
  sourced from the petstore sample.
  **Ways a single family of commands proves the work:** the tutorial's samples are sourced from
  the committed snippets.
  **Passes its task?**: the tutorial's samples match the committed snippets.
  **Acceptance criteria**: the tutorial's samples are sourced from the petstore snippets; the
  tutorial's prose is unchanged.
  **Reverts command**: revert `site/docs/tutorial.md`.

## Restricted and permitted files

| Scope | Files or directories |
|---|---|
| **Allowed** | `site/docs/snippets/` (the committed, annotated copies), `site/docs/features/*.md`, `site/docs/index.md`, `site/docs/tutorial.md`, `site/mkdocs.yml`, `site/README.md`, `samples/petstore/build.gradle.kts` (the drift-check task) |
| **Permitted (read-only)** | `samples/proto/` (the petstore proto, the source of the generated output), `fixtures/` (the behavior the docs must not contradict), the generator source (to understand the output) |
| **Conditional: read, write, or create nested files** — optional and decision-triggered | if the owners confirm a runnable roundtrip (see Outstanding questions), the reader-facing instructions would point at the petstore sample rather than adding a docs-only entry point |
| **Uncapped away** | the generator's output format (the docs must not change it), the fixtures' test data (the snippets are separate), the petstore sample's own sources and tests (the docs only borrow its generated output) |

## Directed and morphological plan

| Feature | Unit decision | Owner request | Distribution | Acceptance |
|---|---|---|---|---|
| Validation | U2, U3 | existing feature, promoted to a feature page | U2 (snippets), U3 (page) | U3's acceptance (the page covers validation) |
| GraphQL | U2, U4 | existing feature, promoted | U2, U4 | U4's acceptance |
| Avro | U2, U5 | existing feature, promoted | U2, U5 | U5's acceptance |
| JSON | U2, U6 | existing feature, promoted | U2, U6 | U6's acceptance |
| Views and composition | U2, U7 | existing feature, promoted | U2, U7 | U7's acceptance |
| Evolution and compatibility | U2, U8 | existing feature, promoted | U2, U8 | U8's acceptance |
| Snippets wiring | U2 | the user's "richer code samples" request (mkdocs-material code blocks) | U2 | U2's acceptance |
| Drift check | U2 | the user's "checked against the behavior" request (KTD2), living in the sample build | U2 | U2's acceptance |
| Landing page and nav | U1 | the "What you can do with recordbuf" list | U1 | U1's acceptance |
| Tutorial rewire | U9 | the user's "source the tutorial's samples from the petstore sample" request | U9 | U9's acceptance |

## Dependency graph (DP numbers)

```
DP1 (landing page and nav)        ──> (independent; links wired as pages land)
DP2 (snippet + drift infra)      ──> DP3 (feature pages, one at a time)
DP2 (snippet + drift infra)      ──> DP4 (tutorial rewire)
```

- **DP1** — the landing page and nav (U1): the capability list and the Features nav section.
- **DP2** — the snippet and drift-check infrastructure (U2): the committed, annotated
  snippets in `site/docs/snippets/`, the Snippets wiring, and the drift-check task in the
  sample build.
- **DP3** — the feature pages (U3–U8): each page sources its samples from DP2.
- **DP4** — the tutorial rewire (U9): re-points the tutorial's samples at DP2.

## Sequencing

```mermaid
flowchart TD
  U1["U1 landing page and nav"] --> U2["U2 snippet + drift-check infrastructure"]
  U2 --> U3["U3 validation page"]
  U3 --> U4["U4 GraphQL page"]
  U4 --> U5["U5 Avro page"]
  U5 --> U6["U6 JSON page"]
  U6 --> U7["U7 views page"]
  U7 --> U8["U8 evolution page"]
  U2 --> U9["U9 tutorial rewire"]
```

- **Unit 1 (landing page and nav):** the reader can find the capabilities; the per-feature
  links are wired as each page lands.
- **Unit 2 (snippet + drift-check infrastructure):** the embed mechanism exists over the
  annotated copies, and the drift check runs in the sample build.
- **Units 3–8 (the feature pages, one at a time):** each page can source real output; each
  increment adds one page (and any snippets it needs) plus its landing link.
- **Unit 9 (tutorial rewire):** the tutorial's samples are sourced from the petstore snippets.

## Per-unit acceptance checklist

- **U1 (landing page and nav)** — the landing page is a capability list; the nav has a Features
  section closable to top level; the build is green.
- **U2 (snippet + drift-check infrastructure)** — the committed snippet location exists and is
  annotated; the Snippets extension and `content.code.annotate` are enabled; the include
  syntax works; the rendered blocks carry the annotations; the drift check is wired into the
  sample build and fails on drift; the stripping removes only the annotation markers, not the
  code's own comments.
- **U3 (validation page)** — the page follows the eight-section shape; its samples are
  sourced from the committed snippets; it states the feature's boundaries and does not
  overstate the feature's status; the landing page links to it.
- **U4 (GraphQL page)** — same acceptance as U3, for GraphQL.
- **U5 (Avro page)** — same acceptance as U3, for Avro.
- **U6 (JSON page)** — same acceptance as U3, for JSON.
- **U7 (views page)** — same acceptance as U3, for views and composition.
- **U8 (evolution page)** — same acceptance as U3, for evolution and compatibility.
- **U9 (tutorial rewire)** — the tutorial's samples are sourced from the petstore snippets; the
  tutorial's prose is unchanged.

## Definition of done

**The committed capability is proven by the committed repository (U1–U9 all land):**

- The petstore sample's generated output is copied, annotated, and committed under
  `site/docs/snippets/`, and the docs pages embed it via Snippets.
- The Snippets extension and `content.code.annotate` are enabled and the docs pages embed the
  real, annotated code.
- The six feature pages exist, each sourcing its samples from the committed snippets and
  stating the feature's boundaries.
- The landing page lists the capabilities and the nav groups the feature pages.
- The drift check runs in the sample build and catches drift (strip markers, compare).
- The tutorial's samples are sourced from the petstore snippets.

### Formula of done

"Docs feature-first" is done when:

- A reader can pick a capability on the merits of the capability, not the file layout.
- Every feature page sources its code samples from the petstore-sampled, committed,
  annotated snippets, so the examples cannot drift from the generator.
- The feature pages verify roundtrip, missing-value failure, and a self-check via a
  documented, matched command.
- The docs reference proven compiled sources for a feature, without a second assertion or
  test-observed curve that only exists in the docs.

## Implementation notes

- The docs' samples are **sourced from the petstore Spring sample** — there is no dedicated
  docs module. The docs borrow the petstore sample's generated output as committed,
  annotated snippets; they do not change the sample or publish it as a library.
- The committed, annotated copies live under `site/docs/snippets/`; the docs embed them via
  `--8<-- "snippets/..."` line-range includes, with the path resolved against the docs
  directory (configure the Snippets extension's `base_path` so the include resolves from
  pages in subdirectories such as `features/`).
- The drift check **lives in the petstore sample build** (it owns the generation), so it runs
  whenever the sample builds — including from the root `check` and CI — and catches a change to
  that project (its proto, or the generator behind it) that would make the committed docs
  snippets stale.
- The drift check **strips the annotation markers in memory** before comparing, so the
  committed copy (which carries the markers) is compared against the generated code (which
  does not). The stripping must remove only the annotation markers (the `// (n)` comments),
  not the code's own comments (Javadoc, etc.).
- The feature pages state the feature's boundaries and do not overstate the feature's status
  (per KTD6: a page that overstates a feature's status is a correctness bug).
- The petstore proto has no `Duration` field; the Avro/JSON pages should cover the `Duration`
  WKT conversion via the existing machinery and reference the fixtures' authoritative
  round-trip tests, rather than extending the shared proto (see Outstanding questions).

## Rollback and failure posture

- A bad committed snippet is a stop condition (the docs must not embed output that contradicts the
  generator's real behavior); fix the generator or the input, do not hand-patch the committed
  snippet.
- If the strip-and-diff approach turns out to be wrong (e.g. the marker formatting proves too
  fragile, or the committed location is hard to keep in sync), the fallback is the
  hand-written blocks + a CI parity check that strips and compares (see Decision-advisory).
- A rollback is one change: remove the unit's files and the nav/build wiring, per the
  per-unit reverts command.

## Alternative structures

- **A single "features" page with all six capabilities** — rejected: the user asked for six
  pages with their own prose and worked examples.
- **A dedicated `samples/docs/` module** — the earlier scheme; superseded because the
  petstore Spring sample already generates the six features' output, so a dedicated module
  would duplicate it.
- **Commit the raw generated output and put the teaching in the prose** — rejected because it
  could not carry in-code annotations (the markers would have to live in the generated
  `.java`, which the generator does not emit).
- **Hand-written code blocks with in-block annotations and no drift check** — rejected: it
  trades away the compile-level guarantee the committed snippets give.
- **A drift check in the docs build or a standalone CI script** — rejected in favour of the
  sample build, because the drift that matters is a change to the petstore sample project, and
  the sample build is where that change is observed.

## Risk / failure / revert

- **Risk: the committed snippets drift from the generator** — mitigated by the drift check
  (U2), which regenerates, strips the markers, and compares.
- **Risk: the stripping removes a code comment that looks like an annotation marker** —
  mitigated by using a consistent, recognizable marker format (the `// (n)` comments the
  maintainer adds) and by the comparison being against the generated file (which has no
  markers), so a false strip would surface as a drift failure, not a silent pass.
- **Risk: the generated output is too verbose to embed cleanly** — mitigated by the line-range
  include syntax (embed only the relevant lines); the fallback is the hand-written blocks.
- **Risk: the petstore sample's domain is too complex** — mitigated by keeping the domain
  moderate-complex (deep schema, validation, GraphQL mutation) per the user's request.
- **Revert flag** — each unit's revert is listed above; removing the unit's files and the
  nav/build wiring reverts it.

## Documentation / operator checkpoint

- The feature pages, the landing page, and the site README are user-facing and land together
  with the change.
- The drift check is a build/CI task, not a user-facing one.

## Requested help

- The owners: whether "see that for themselves" includes a runnable roundtrip (a small `main`
  the reader runs against the petstore sample), or only the generated output (see Outstanding
  questions).