# Deepen docs: a features section and a docs sample that the site embeds

**Status:** implementation-ready
**Date:** 2026-12-15
**Branch:** `35f3tauz/moody-dolphin`
**Plan type:** touchstone (evolving, via the ce-compound workflow)
**Related:** `site/`, `samples/`, `samples/proto/petstore/v1/petstore.proto`, `.github/workflows/docs.yml`

## Goal capsule

Restructure the adopter docs around **capabilities**, not the project's internals, and back every
code sample with a **dedicated, building docs sample** whose **committed, annotated** output the
site embeds, so a reader sees real, working code (with in-code annotations) and a "how do I do X"
question has one obvious home. A build-time drift check keeps the committed copies in sync with
the generator.

## Product contract

### Requirements

- R1. The docs gain a top-level **Features** section, one page per capability: **validation,
  GraphQL, Avro, JSON, views and composition, evolution and compatibility** (six pages).
- R2. A **"What you can do with recordbuf"** landing or index page lists the capabilities and links
  into each feature page, so a reader can pick a capability on the merits of the capability, not
  on the file layout.
- R3. Existing **setup and reference pages stay distinct** — "how do I build with recordbuf" and
  "what exactly does this artifact produce" have their own home.
- R4. The six features share **one worked example** across the feature pages, so a reader follows
  the same domain through validation, GraphQL, wiring, and encoding.
- R5. The example is **moderately complex**: deep schema (`enum`, `oneof`, `map`, `Timestamp`,
  `Duration`), **validation on the input**, and a **GraphQL schema with a mutation**, so each
  feature page has real setup to teach with.
- R6. The feature pages show the example **end to end**: the starting `.proto`, the generated Java,
  the mapped types, and the generated config (`.graphqls`, `.schema.json`) and wiring.
- R7. The docs prove **roundtrip behaviour** (decode into the unknown-field carrier, re-encode),
  the **error shape** when a required field is missing, and **how the reader can see that for
  themselves**, using a maintained page rather than loose code samples in the issue tracker.
- R8. The docs are **checked for drift against the generator's real output** by a build-time
  comparison that normalizes away the annotation markers, not independently by a second
  assertion library (per `~/.pi/agent/AGENTS.md`: "Treat both as representation rules — if
  content and exec diverge, stop as a blocking problem").
- R9. The feature pages **live in the site's own information architecture**: nav grouping is
  closable-to-top-level, not buried under `reference/`.
- R10. The docs sample is a **dedicated module** that builds a fixed set of `.proto` files with the
  in-repo generator. Its **generated output is not committed**; instead, a **committed,
  annotated copy** of that output lives in a docs-specific location, and the site embeds that
  committed copy with mkdocs-material's **Snippets** extension. A build-time **drift check**
  regenerates the code and compares (after stripping the annotation markers) against the
  committed copy, so the embedded example cannot drift from the generator.
- R11. The sample code is **dedicated to docs** — it is not the fixtures' test data and is not
  reused by the test suite. It exists to be the docs' source of examples.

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
- **Docs sample** — a dedicated module under `samples/` that holds a fixed set of `.proto` files
  exercising the six features and builds with the in-repo generator.
- **Docs snippet (committed, annotated)** — a committed, docs-specific location that holds the
  **annotated** copies of the generated code. These are what the docs embed (via Snippets) and
  what carries the in-code annotation markers (`// (1)`) that mkdocs-material renders.
- **Generated reference (non-committed)** — the fresh generator output, produced into a scratch
  location by the build. It is the reference the drift check compares against; it is never
  committed.
- **Drift check** — a build task that regenerates the code, reads each committed, annotated
  snippet, **strips the annotation markers in memory**, and compares against the
  corresponding generated file. A mismatch fails the build.
- **Snippet include** — a mkdocs-material Snippets directive (`--8<-- "path:lines"`) that pulls
  the committed, annotated file (or a line range of it) into a docs page's code block.

### Product rules

- The example is shared across the feature pages (a shared vocabulary, per KTD10).
- The docs show the **raw type and the built query input** for a feature, not only the happy path.
- The docs tell a reader how to **read what they generate**, not only how it looks.
- The docs include **navigation for the next step** into a real app into the feature pages.
- The docs **state the boundaries** of each feature (what it does not do).
- The docs **do not claim a feature is safe or best-in-class** until its documented confidence level
  is founded (per KTD6: a page that overstates a feature's status is a correctness bug).

### Out-of-scope

- New feature pages for capabilities that already have one (gRPC is already a feature; it is not
  duplicated here).
- Restructuring the reference docs or changing the generator's output.
- Adding a second, independent test/parity layer (the drift check is the single source of truth).
- Publishing the docs sample as a library or building the whole sample app (the sample is a build
  input, not an application).
- Rewriting the existing tutorial's prose beyond sourcing its samples from the docs sample.

## Visualizations

```mermaid
flowchart TD
  Proto["docs sample .proto (samples/docs)"] --> Gen["in-repo generator (Gradle build)"]
  Gen --> Scratch["generated reference (scratch, non-committed)"]
  Gen --> Copy["manual copy to committed location"]
  Copy --> Annotate["add annotation markers (// (n))"]
  Annotate --> Committed["committed, annotated snippet (samples/docs/snippets)"]
  Committed --> Snippets["mkdocs Snippets extension (--8<--)"]
  Snippets --> Pages["feature pages (validation, graphql, avro, json, views, evolution)"]
  Pages --> Landing["What you can do with recordbuf (index)"]
  Landing --> Nav["site nav (Features section)"]
  Scratch --> Drift["drift check: strip markers, compare"]
  Committed --> Drift
```

**Key flows**

- A reader lands on "What you can do with recordbuf," follows a capability list into the
  feature page for "validation."
- That page sources the `.proto`, the generated record, the mapper and the wiring from the
  committed, annotated snippet via Snippets, and shows the failure (a missing required field)
  via a test or a recorded output.
- The reader sees how the pieces fit together, then can navigate on to the next capability.
- A maintainer who changes the generator re-runs the build, copies the new output to the
  committed location, re-adds the annotation markers, and commits; the drift check then
  confirms the committed copy matches.

**Code and data shapes**

- A feature page has eight sections: **A** mental model, **B** the starting `.proto`,
  **C** the generated Java, **D** the mapped types and wiring, **E** the generated config
  (`.graphqls`, `.schema.json`), **F** the failure shape, **G** how to see it for themselves,
  **H** the next step into a real app.
- A docs sample module has: a fixed set of `.proto` files, a build that runs the in-repo
  generator, and a committed `snippets/` tree holding the annotated copies.
- A snippets include names a file and an optional line range (`--8<-- "file.java:4:6"`).

| View | Direction | Start node | End node |
|---|---|---|---|
| Reader request (feature) | out | reader | feature page (capability) |
| Feature page sample source | in | committed, annotated snippet (via Snippets) | docs page code block |
| Nav decision point | in | "What you can do with recordbuf" | feature page |
| Drift check input | in | generated reference (scratch) + committed snippet (stripped) | comparison result |

## Resolution notes

- **R4 / shared vocabulary** — the six pages share one worked example, so a reader follows the
  same domain through validation, GraphQL, wiring, and encoding (matches the existing
  "read it once, deeply" orientation in `~/.pi/agent/AGENTS.md`).
- **R9 / nav grouping** — nav grouping is closable-to-top-level, not buried under `reference/`;
  the setup docs are where install/build language lives, and the function references are where
  API/command reference language lives (the existing KTD5).
- **R10 / committed, annotated copy + drift check (not build-time generation)** — the docs'
  build is `mkdocs build` (`.github/workflows/docs.yml`), which does not run Gradle, so
  build-time generation would require wiring the Gradle build into the docs build. Instead, the
  generated output is **not committed**: a build step generates it into a scratch location, a
  maintainer copies it to a committed, docs-specific location and adds the annotation markers,
  and a **drift check** regenerates and compares (after stripping the markers) to keep the
  committed copy in sync. This keeps the docs build independent and the embedded code provably
  the generator's real output, **and** lets the committed copy carry in-code annotations.
- **The annotations / snippets conflict — resolved by this scheme.** mkdocs-material's
  `content.code.annotate` feature reads `# (1)` markers *inside the code block's own
  comments*. A Snippets include reproduces the file's actual contents, so the markers must live
  in the file the Snippets embeds. The earlier scheme (embed the raw generated output) could not
  carry in-code annotations without polluting the generator's real output. The new scheme puts
  the annotations on the **committed, annotated copy** (the docs' source), which is what the
  Snippets embeds, and the drift check **normalizes by stripping the markers** before
  comparing against the generated reference. So the committed copy can carry the annotations
  (and they render), and the no-drift guarantee still holds.

## Outstanding questions

- ### Ask the owners: What scope applies to the "how to see it for themselves" flow?
  - **What we know:** the existing samples (`samples/petstore*`) are full applications with
    servers and tests. The docs sample is a build input, not an app, per the out-of-scope list.
  - **What we need deciding:** does "see that for themselves" mean only the generated output, or a
    runnable snippet that decodes a payload and re-encodes it (a small `main` the reader runs)?
  - **What would change the answer:** if the docs should show a runnable roundtrip, the docs
    sample needs a small runnable entry point, not just the generated classes.
  - **Code or test task?**: the docs sample is a build input, so a runnable roundtrip would be a
    task the docs sample exposes.
  - **If structural analysis confirms the owners: I need to stay static:** a small
    `main`/test target in the docs sample is not a docs page, so it does not contradict this
    decision.

## Decision-advisory

The scheme is **committed, annotated copies + a strip-and-diff drift check** (chosen this
session). The earlier scheme (commit the raw generated output, put the teaching in the prose) is
superseded: it could not carry in-code annotations. A third option — hand-written code blocks
with annotations and no drift check — is rejected: it trades away the compile-level guarantee.
Revisit only if the strip-and-diff approach is found to produce bad pages or the marker
formatting proves too fragile.

## Output targets

- **CLI commands — what a user run should produce**

| Command | Target output (file, script, console, message) |
|---|---|
| `./gradlew -p samples/docs build` | the docs sample builds; its generated output lands in a scratch, non-committed location |
| `mkdocs build --strict` (in `site/`) | the site builds with the new feature pages and embedded snippets |
| the drift-check task | regenerates, strips markers from each committed snippet, compares; fails on drift |

- **Files**

| Path | Type | Purpose |
|---|---|---|
| `samples/docs/` | new module (dedicated docs sample) | the fixed `.proto` inputs + the build that generates the code |
| `samples/docs/snippets/` | new committed location | the **annotated** copies of the generated code the docs embed |
| `site/docs/features/*.md` | new docs pages | the six feature pages (validation, graphql, avro, json, views, evolution) |
| `site/mkdocs.yml` | modified | the Snippets extension + the new nav section |
| `site/docs/index.md` | modified | the "What you can do with recordbuf" landing/list |

- **Installed code / tool source files** — the docs sample's `build.gradle.kts` (it applies the
  in-repo Gradle plugin, mirroring `samples/petstore`'s `pluginManagement { includeBuild }` and
  `includeBuild("../..")` pattern), and the drift-check task.
- **Documentation** — the feature pages, the landing page, the site README.
- **Scheduled task (files)** — none.
- **Scheduled task (unknown task)** — the drift check is a CI task, not a scheduled task.
- **Verification command(s)** — `./gradlew -p samples/docs build`, the drift-check task,
  `mkdocs build --strict`.
- **Other transition inputs** — the fixtures' golden matrix (the behavior the docs must not
  contradict), the existing samples' build pattern (the pattern the docs sample mirrors).

## Implementation units

- **U1. The docs sample module.**
  **What it does:** creates `samples/docs/` as a dedicated module: a fixed set of `.proto` files
  exercising the six features (a domain with enums, a oneof, a map, `Timestamp`, `Duration`,
  validation constraints, and a GraphQL schema with a mutation), and a build that runs the
  in-repo generator into a scratch, non-committed location.
  **Ways a single family of commands proves the work:** one command (`./gradlew -p
  samples/docs build`) produces the generated code the docs sample's snippets are copied from.
  **Passes its task?**: the module builds and produces the generated code.
  **Acceptance criteria**: the module mirrors `samples/petstore`'s build pattern; the `.proto`
  exercises the six features; the generated output is produced into a non-committed location.
  **Reverts command**: remove `samples/docs/`.

- **U2. The committed, annotated snippets + the Snippets wiring.**
  **What it does:** adds the committed, annotated snippet location
  (`samples/docs/snippets/`): the annotated copies of the generated code (the generated code
  plus the in-code annotation markers `// (n)`). Enables mkdocs-material's Snippets
  extension in `site/mkdocs.yml` and configures the line-range include syntax so the docs pages
  embed the committed, annotated files.
  **Ways a single family of commands proves the work:** `mkdocs build --strict` renders the
  embedded blocks with their annotations.
  **Passes its task?**: the site builds and the embedded code matches the committed snippets.
  **Acceptance criteria**: the committed snippet location exists and is annotated; the Snippets
  extension is enabled; the include syntax works; the rendered blocks carry the annotations.
  **Reverts command**: remove `samples/docs/snippets/` and revert `site/mkdocs.yml`.

- **U3. The six feature pages.**
  **What it does:** writes the six feature pages (validation, GraphQL, Avro, JSON, views and
  composition, evolution and compatibility), each following the eight-section shape and
  sourcing its samples from the committed, annotated snippets.
  **Ways a single family of commands proves the work:** the site builds and each page renders the
  feature's mental model, example, generated output, and failure shape.
  **Passes its task?**: the six pages exist and each covers its capability.
  **Acceptance criteria**: each page follows the eight-section shape; each page's samples are
  sourced from the committed snippets; each page states the feature's boundaries.
  **Reverts command**: remove the feature pages.

- **U4. The landing page and nav.**
  **What it does:** rewrites `site/docs/index.md` into the "What you can do with recordbuf"
  list/landing and adds the Features section to the site nav.
  **Ways a single family of commands proves the work:** the site builds and the landing page
  links into each feature page.
  **Passes its task?**: the landing page lists the capabilities and the nav groups them.
  **Acceptance criteria**: the landing page is a capability list; the nav has a Features section
  closable to top level.
  **Reverts command**: revert `site/docs/index.md` and `site/mkdocs.yml`.

- **U5. The drift check.**
  **What it does:** wires a build task that regenerates the docs sample's code into a scratch
  location, reads each committed, annotated snippet, **strips the annotation markers in
  memory**, and compares against the corresponding generated file. A mismatch fails the build.
  This is the single source of truth for "the docs' embedded code matches the generator."
  **Ways a single family of commands proves the work:** the task fails when a committed snippet
  drifts from the generated code (e.g. after a generator change that wasn't re-copied).
  **Passes its task?**: the drift check runs and catches drift.
  **Acceptance criteria**: the check is wired into the build/CI; it fails on drift; the
  stripping removes only the annotation markers, not the code's own comments.
  **Reverts command**: remove the drift-check task.

- **U6. The tutorial rewire.**
  **What it does:** re-points the tutorial's code samples at the docs sample's committed,
  annotated snippets, per the user's request that the tutorial's samples "must work" and be
  sourced from the docs sample project.
  **Ways a single family of commands proves the work:** the tutorial's samples are sourced from
  the committed snippets.
  **Passes its task?**: the tutorial's samples match the committed snippets.
  **Acceptance criteria**: the tutorial's samples are sourced from the docs sample; the
  tutorial's prose is unchanged.
  **Reverts command**: revert `site/docs/tutorial.md`.

## Restricted and permitted files

| Scope | Files or directories |
|---|---|
| **Allowed** | `samples/docs/` (new module), `samples/docs/snippets/` (the committed, annotated copies), `site/docs/features/*.md`, `site/docs/index.md`, `site/docs/tutorial.md`, `site/mkdocs.yml`, `site/README.md`, `.github/workflows/` (the drift check), the docs sample's build + drift-check task |
| **Permitted (read-only)** | `samples/petstore*/` (the build pattern to mirror), `fixtures/` (the behavior the docs must not contradict), the generator source (to understand the output) |
| **Conditional: read, write, or create nested files** — optional and decision-triggered | if the owners confirm a runnable roundtrip (see Outstanding questions), `samples/docs/` gains a small runnable entry point; otherwise it stays a build input |
| **Uncapped away** | the generator's output format (the docs must not change it), the fixtures' test data (the docs sample is separate) |

## Directed and morphological plan

| Feature | Unit decision | Owner request | Distribution | Acceptance |
|---|---|---|---|---|
| Validation | U1, U3 | existing feature, promoted to a feature page | U1 (module), U3 (page) | U3's acceptance (the page covers validation) |
| GraphQL | U1, U3 | existing feature, promoted | U1, U3 | U3's acceptance |
| Avro | U1, U3 | existing feature, promoted | U1, U3 | U3's acceptance |
| JSON | U1, U3 | existing feature, promoted | U1, U3 | U3's acceptance |
| Views and composition | U1, U3 | existing feature, promoted | U1, U3 | U3's acceptance |
| Evolution and compatibility | U1, U3 | existing feature, promoted | U1, U3 | U3's acceptance |
| Snippets wiring | U2 | the user's "richer code samples" request (mkdocs-material code blocks) | U2 | U2's acceptance |
| Landing page and nav | U4 | the "What you can do with recordbuf" list | U4 | U4's acceptance |
| Drift check | U5 | the user's "checked against the behavior" request (KTD2) | U5 | U5's acceptance |
| Tutorial rewire | U6 | the user's "source the tutorial's samples from the docs sample" request | U6 | U6's acceptance |

## Dependency graph (DP numbers)

```
DP1 (docs sample module) ──> DP3 (Snippets wiring)
DP1 (docs sample module) ──> DP4 (six feature pages)
DP1 (docs sample module) ──> DP7 (tutorial rewire)
DP3 (Snippets wiring)    ──> DP4 (six feature pages)
DP4 (six feature pages)  ──> DP5 (landing page and nav)
DP1 (docs sample module)  ──> DP6 (drift check)
```

- **DP1** — the docs sample module (U1): the fixed `.proto` inputs + the build that generates the code.
- **DP2** — (unused; the units are numbered by their own IDs above.)
- **DP3** — the Snippets wiring (U2): enables the embed mechanism over the committed snippets.
- **DP4** — the six feature pages (U3): each page sources its samples from DP1 via DP3.
- **DP5** — the landing page and nav (U4): lists the capabilities and links into DP4.
- **DP6** — the drift check (U5): keeps the committed snippets from drifting from the generator.
- **DP7** — the tutorial rewire (U6): re-points the tutorial's samples at DP1.

## Sequencing

```mermaid
flowchart TD
  U1["U1 docs sample module"] --> U2["U2 committed snippets + Snippets wiring"]
  U1 --> U3["U3 six feature pages"]
  U2 --> U3
  U1 --> U6["U6 tutorial rewire"]
  U3 --> U4["U4 landing page and nav"]
  U1 --> U5["U5 drift check"]
```

- **Unit 1 (docs sample module):** nothing runs yet.
- **Unit 2 (committed snippets + Snippets wiring):** the embed mechanism exists over the
  annotated copies.
- **Unit 3 (six feature pages):** the pages can source real output.
- **Unit 4 (landing page and nav):** the reader can find the feature pages.
- **Unit 5 (drift check):** the output cannot drift.
- **Unit 6 (tutorial rewire):** the tutorial's samples are sourced from the docs sample.

## Per-unit acceptance checklist

- **U1 (docs sample module)** — the module builds; the `.proto` exercises the six features; the
  generated output is produced into a non-committed location; the module mirrors
  `samples/petstore`'s build pattern.
- **U2 (committed snippets + Snippets wiring)** — the committed snippet location exists and is
  annotated; the Snippets extension is enabled; the include syntax works; the rendered blocks
  carry the annotations.
- **U3 (six feature pages)** — each page follows the eight-section shape; each page's samples are
  sourced from the committed snippets; each page states the feature's boundaries and does not
  overstate the feature's status.
- **U4 (landing page and nav)** — the landing page is a capability list; the nav has a Features
  section closable to top level.
- **U5 (drift check)** — the check runs and fails on drift; the stripping removes only the
  annotation markers, not the code's own comments.
- **U6 (tutorial rewire)** — the tutorial's samples are sourced from the docs sample; the
  tutorial's prose is unchanged.

## Definition of done

**The committed capability is proven by the committed repository (U1–U6 all land):**

- The docs sample module exists, builds, and produces the generated code into a non-committed
  location.
- The committed, annotated snippet location exists, and the docs pages embed it via Snippets.
- The Snippets extension is enabled and the docs pages embed the real, annotated code.
- The six feature pages exist, each sourcing its samples from the committed snippets and stating
  the feature's boundaries.
- The landing page lists the capabilities and the nav groups the feature pages.
- The drift check runs and catches drift (strip markers, compare).
- The tutorial's samples are sourced from the docs sample.

### Formula of done

"Docs feature-first" is done when:

- A reader can pick a capability on the merits of the capability, not the file layout.
- Every feature page sources its code samples from a building, committed, annotated docs
  sample, so the examples cannot drift from the generator.
- The feature pages verify roundtrip, missing-value failure, and a self-check via a documented,
  matched command.
- The docs reference proven compiled sources for a feature, without a second
  assertion or test-observed curve that only exists in the docs.

## Implementation notes

- The docs sample is **dedicated to docs** — it is not the fixtures' test data and is not reused by
  the test suite. It exists to be the docs' source of examples.
- The docs sample mirrors `samples/petstore`'s build pattern: `pluginManagement {
  includeBuild("../../gradle-plugin") }` and `includeBuild("../..")`, so it builds against the
  current in-repo generator.
- The generated output is **not committed**; it is produced into a scratch location by the build.
  The committed, annotated copies live under `samples/docs/snippets/`; the docs embed them via
  `--8<-- "samples/docs/snippets/..."` line-range includes.
- The drift check **strips the annotation markers in memory** before comparing, so the
  committed copy (which carries the markers) is compared against the generated code (which does
  not). The stripping must remove only the annotation markers (the `// (n)` comments), not the
  code's own comments (Javadoc, etc.).
- The feature pages state the feature's boundaries and do not overstate the feature's status
  (per KTD6: a page that overstates a feature's status is a correctness bug).

## Rollback and failure posture

- A bad committed snippet is a stop condition (the docs must not embed output that contradicts the
  generator's real behavior); fix the generator or the input, do not hand-patch the committed
  snippet.
- If the strip-and-diff approach turns out to be wrong (e.g. the marker formatting proves too
  fragile, or the committed location is hard to keep in sync), the fallback is the
  hand-written blocks + a CI parity check that strips and compares (see Decision-advisory).
- A rollback is one change: remove the unit's files and the nav/CI wiring, per the per-unit
  reverts command.

## Alternative structures

- **A single "features" page with all six capabilities** — rejected: the user asked for six
  pages with their own prose and worked examples.
- **Commit the raw generated output and put the teaching in the prose** — the earlier scheme;
  superseded because it could not carry in-code annotations (the markers would have to live in
  the generated `.java`, which the generator does not emit).
- **Hand-written code blocks with in-block annotations and no drift check** — rejected: it
  trades away the compile-level guarantee the committed snippets give.
- **Reusing the fixtures' golden output as the docs' source** — rejected: the user wants a
  dedicated docs sample, not test data the docs borrow from.
- **Build-time generation in the docs build** — rejected: the docs build is `mkdocs build`, which
  does not run Gradle, so this would require wiring the Gradle build into the docs build.

## Risk / failure / revert

- **Risk: the committed snippets drift from the generator** — mitigated by the drift check
  (U5), which regenerates, strips the markers, and compares.
- **Risk: the stripping removes a code comment that looks like an annotation marker** —
  mitigated by using a consistent, recognizable marker format (the `// (n)` comments the
  maintainer adds) and by the comparison being against the generated file (which has no
  markers), so a false strip would surface as a drift failure, not a silent pass.
- **Risk: the generated output is too verbose to embed cleanly** — mitigated by the line-range
  include syntax (embed only the relevant lines); the fallback is the hand-written blocks.
- **Risk: the docs sample's domain is too complex** — mitigated by keeping the domain
  moderate-complex (deep schema, validation, GraphQL mutation) per the user's request.
- **Revert flag** — each unit's revert is listed above; removing the unit's files and the
  nav/CI wiring reverts it.

## Documentation / operator checkpoint

- The feature pages, the landing page, and the site README are user-facing and land together with
  the change.
- The docs sample's build is documented in its own README (mirroring `samples/petstore`'s
  pattern).
- The drift check is a CI task, not a user-facing one.

## Requested help

- The owners: whether "see that for themselves" includes a runnable roundtrip (a small `main`
  the reader runs), or only the generated output (see Outstanding questions).