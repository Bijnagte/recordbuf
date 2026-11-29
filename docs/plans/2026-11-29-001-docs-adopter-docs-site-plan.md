---
title: Adopter Docs Site - Plan
type: docs
date: 2026-11-29
topic: adopter-docs-site
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Adopter Docs Site - Plan

## Goal Capsule

- **Objective:** Give people adopting recordbuf a GitHub Pages docs site with real, current coordinates and download links, and cut the README down to a landing page.
- **Product authority:** The Product Contract below.
- **Open blockers:** None. One manual step outside the repo: Pages must be switched to the GitHub Actions source once in repository settings.
- **Definition of done:** The Verification Contract passes and `./gradlew build` stays green.

## Product Contract

### Summary

A GitHub Pages site for adopters of the plugin: a tutorial, per-module pages, Gradle and Maven recipes, a petstore walkthrough, a protobuf-java migration and comparison guide, and linked Javadoc. The latest release's coordinates and direct download links are filled in automatically at release time. The README becomes a short landing page that points into the site.

### Problem Frame

User-facing reference lives in a 742-line README that also carries compatibility-suite internals, profiling, and publishing notes. Adopters have no guided path from a `.proto` to a working round-trip using released artifacts. Maven coordinates appear only as an unversioned table with no Gradle or Maven snippets. Release zips are listed by name with no direct links. `docs/` is mostly internal planning and solution notes, and the petstore sample has its own README with no wider context.

### Key Decisions

- **Adopters are the primary reader.** Contributor and internals material stays in the repo and is not part of the site.
- **The site is the single source for user reference.** README sections move out, and the README stops being self-sufficient on GitHub and Maven Central.
- **Version data is injected automatically.** The latest release resolves at release time, so no docs page hard-codes a version and no manual bump is part of the release checklist.

### Requirements

**Site and information architecture**

- R1. Publish a GitHub Pages site for adopters, built and deployed from this repository.
- R2. Provide per-module pages for runtime, json, avro, graphql, and options, each stating what the module is, when it is needed, and its coordinates. The generator and codegen get brief entries.
- R3. Link published Javadoc for the runtime, json, avro, and graphql modules from the site.
- R4. Move the user reference now in the README (plugin parameters, options, format fields, validation, bindings, GraphQL bridge, decode limits, consumer dependencies) onto the site.

**Getting started and recipes**

- R5. Provide a step-by-step tutorial from a `.proto` to a running round-trip, using released artifacts rather than a build of this repository.
- R6. Provide copy-paste Gradle (Kotlin and Groovy DSL) and Maven setup for protoc, the plugin, and the runtime dependencies, per binding combination.
- R7. Provide a guided walkthrough of the petstore sample covering REST, gRPC, Avro, and the schema-evolution test.
- R8. Provide a migration and comparison guide against protobuf-java: how generated records differ, the interop converter, and wire-format compatibility.

**Release data**

- R9. Show real Maven coordinates, with the latest released version, as Gradle and Maven snippets for every published artifact the site documents.
- R10. Show direct download links, by platform, for the released plugin zips, the checksum file, and the executable `-all.jar`.
- R11. Refresh version and link data automatically when a release is published, with no manual docs edit.

**README**

- R12. Reduce the README to a landing page: pitch, an install snippet, one short example, and links into the site.

### Scope Boundaries

- Contributor and internals content (compatibility suite, golden matrix, profiling, publishing, development workflow) is not on the adopter site and is not rewritten here.
- The CE plans and solutions in `docs/` stay internal and are not published.
- No Windows download or guidance, since no Windows build exists.

### Dependencies / Assumptions

- GitHub Pages is available for this repository, which is public.
- Release automation already runs on `v*` tags (Maven Central publish and GitHub release zips), so it can trigger the site refresh.
- The Maven recipe has no existing documentation in the repo, so it needs verifying against the released artifacts rather than adapted from the Gradle fixtures.
- Per-module pages treat codegen as an internal dependency of the generator, not an adopter-facing artifact.

### Outstanding Questions

#### Deferred to Planning

- Which static site generator and theme to use, and whether Javadoc is built into the site or linked from an external host.
- Whether the version refresh runs inside the release workflow or as a separate workflow triggered by the release.
- Where the moved README reference content is split into pages, and how existing README anchors and links are redirected.
- Whether the tutorial and recipes are verified by a CI job against the latest release.

---

## Planning Contract

### Context

- Released artifacts already exist (v0.3.0 on Maven Central and as GitHub release assets), so every recipe can be verified against real downloads.
- Release assets per tag: `protoc-gen-recordbuf-<version>-{linux-x86_64,linux-aarch_64,osx-x86_64,osx-aarch_64}.zip` and `checksums_sha256.txt`. Central carries `recordbuf-{runtime,json,avro,graphql,options,codegen,generator}` and the signed `recordbuf-generator-<version>-all.jar`.
- `publish.yml` and `release.yml` both fire on `v*` tags. Central publication then waits for a manual click in the Portal, so Central can lag the GitHub release.
- Existing workflows: `.github/workflows/{build,publish,release}.yml`. Javadoc jars are already published to Central.

### Key Technical Decisions

- KTD1. **MkDocs with Material and the macros plugin**, in a top-level `site/` directory. `docs/` stays the internal CE store, so the published tree never mixes with plans. Pure Markdown keeps the README-to-site move cheap and diff-friendly.
- KTD2. **Two independent version sources, resolved at build time by a macros hook.** The Maven version is the latest in Central's `maven-metadata.xml` for `recordbuf-runtime`; download links come from the latest GitHub release's asset list. Coordinates then never point at an unpublished version, and a zip link never 404s. The build fails if either cannot be resolved, so no placeholder reaches the site. `RECORDBUF_VERSION` / `RECORDBUF_RELEASE_TAG` env vars override the lookup for local and test builds.
- KTD3. **Refresh triggers.** A release created with `GITHUB_TOKEN` does not fire `release:` events, so the docs workflow triggers on `workflow_run` of `release` and `publish`, plus a daily schedule that catches the manual Portal publish, plus pushes to `main` under `site/` and manual dispatch.
- KTD4. **Javadoc is linked, not built into the site.** javadoc.io serves the Javadoc jar already on Central, per version, with no build step or storage.
- KTD5. **Maven recipe uses `protobuf-maven-plugin` (ascopes) with a thin wrapper script.** The plugin's `jvm-maven` kind splits the fat jar across class path and module path and fails at boot. A `url` plugin is a wrapper that runs `java -jar` on the `-all.jar`, which `maven-dependency-plugin` copies into `target/`; the jar path is passed through the plugin's `environmentVariables` because the plugin copies the script out of the project tree. Verified against 0.3.0.
- KTD6. **Gradle recipe uses `artifact = "...:all@jar"`** on the protobuf-gradle-plugin. Verified against 0.3.0 for Kotlin DSL (needs `import com.google.protobuf.gradle.remove` to drop the built-in `java` output).
- KTD7. **README reference content is moved, not rewritten.** Sections are relocated to site pages with light editing, so facts stay identical.

### Assumptions

- The recipes target JDK 25 on the consumer side because the generator runs on the consumer's `java`. Verified only with Java 25.
- Windows is not documented; no Windows build exists.

### Deferred to Implementation

- Exact page split of the moved reference and nav ordering.
- Whether the Groovy DSL snippet needs a different `builtins` form (verified at implementation).

### Deferred to Follow-Up Work

- A scheduled CI job that runs the tutorial and recipes against the latest release.
- Versioned docs (per-release site snapshots).

---

## Implementation Units

### U1. Site scaffold and release-data macros

- **Goal:** A buildable MkDocs site that resolves real release data.
- **Requirements:** R1, R9, R10, R11.
- **Dependencies:** None.
- **Files:** `site/mkdocs.yml`, `site/requirements.txt`, `site/main.py`, `site/docs/index.md`, `site/docs/assets/` (none needed beyond defaults), `.gitignore`.
- **Approach:** `main.py` defines macros: `maven_version`, `release_tag`, `release_version`, `platform_downloads` (name, platform label, URL, only assets that exist), `checksums_url`, `fat_jar_url` (Central URL of the `-all.jar`). Central metadata is read with the standard library; the GitHub release via the public API, using `GITHUB_TOKEN` when present.
- **Patterns to follow:** None in repo; use the workflow style of `.github/workflows/publish.yml`.
- **Test scenarios:** Happy path: build resolves 0.3.0 and four zip URLs. Error: an unreachable source fails `mkdocs build --strict` with a clear message. Env override: setting `RECORDBUF_VERSION` skips the network lookup.
- **Verification:** `mkdocs build --strict` passes locally and the rendered install page contains real URLs that return HTTP 200.

### U2. Install, downloads and module pages

- **Goal:** One page with coordinates and downloads, plus a page per module.
- **Requirements:** R2, R9, R10.
- **Dependencies:** U1.
- **Files:** `site/docs/install.md`, `site/docs/modules/{index,runtime,json,avro,graphql,options,generator}.md`.
- **Approach:** Gradle (Kotlin and Groovy tabs) and Maven snippets per artifact using macros; download table with SHA-256 file and fat-jar link; verification and macOS quarantine note moved from the README.
- **Test scenarios:** Happy path: every snippet shows the resolved version. Edge: a platform missing from the release is omitted from the table.
- **Verification:** Strict build passes; the snippet versions equal the resolved Central version.

### U3. Build-tool setup recipes

- **Goal:** Copy-paste setup per build tool using released artifacts.
- **Requirements:** R6.
- **Dependencies:** U2.
- **Files:** `site/docs/setup/{index,gradle,maven,protoc}.md`.
- **Approach:** Gradle KTS and Groovy, Maven (KTD5), and a plain `protoc` page using the release zip. A table maps binding combinations to dependencies. Each recipe has a one-line verification command.
- **Execution note:** Each recipe was exercised against 0.3.0 in scratch projects before it was written down; keep the text identical to what ran.
- **Test scenarios:** Gradle KTS, Gradle Groovy and Maven recipes each generate and compile a record against 0.3.0.
- **Verification:** Scratch-project runs recorded as passing in the PR description.

### U4. Tutorial

- **Goal:** From a `.proto` to a verified round-trip using released artifacts.
- **Requirements:** R5.
- **Dependencies:** U3.
- **Files:** `site/docs/tutorial.md`.
- **Approach:** One proto, Gradle build, a `Main` doing builder, wire round-trip, JSON and unknown-field survival; mirrors the verified scratch project.
- **Test scenarios:** The shown code compiles and prints the shown output.
- **Verification:** The scratch project from U3 matches the tutorial text.

### U5. Reference moved from the README

- **Goal:** User reference lives on the site with the README's facts intact.
- **Requirements:** R4.
- **Dependencies:** U1.
- **Files:** `site/docs/reference/{generated-output,plugin-parameters,options,bindings,graphql,decode-limits}.md`.
- **Approach:** Slice README sections (What gets generated, Plugin parameters, Options with its three subsections, Bindings, GraphQL bridge, Decode limits) into pages; drop the Consumer dependencies table in favour of the module pages; fix relative links to repo files into absolute GitHub URLs.
- **Test scenarios:** Every moved section appears once on the site; no link to a removed README anchor remains.
- **Verification:** Strict build passes; grep finds no `#download-a-release`-style README anchors in site docs.

### U6. Petstore walkthrough, protobuf-java guide, API links

- **Goal:** The remaining adopter guides.
- **Requirements:** R3, R7, R8.
- **Dependencies:** U2, U5.
- **Files:** `site/docs/guides/{petstore,protobuf-java}.md`, `site/docs/api.md`.
- **Approach:** Petstore page tours the sample by transport and links into the repo; protobuf-java guide covers record vs generated class differences, the `protobuf_java` interop converter and byte-compatibility, drawing on README facts; API page links javadoc.io for runtime, json, avro and graphql at the resolved version.
- **Test scenarios:** Javadoc links return HTTP 200 for the resolved version.
- **Verification:** Strict build passes; link check on the API page.

### U7. Docs workflow

- **Goal:** Build on PRs, deploy on main, refresh on release.
- **Requirements:** R1, R11.
- **Dependencies:** U1.
- **Files:** `.github/workflows/docs.yml`.
- **Approach:** Build job with Python, pip cache and `mkdocs build --strict`, uploading the Pages artifact; deploy job only on non-PR events with `pages: write` and `id-token: write`. Triggers per KTD3.
- **Test scenarios:** Workflow YAML parses; a PR run builds without deploying.
- **Verification:** YAML lint locally; first run observed on the PR.

### U8. README landing page and doc index

- **Goal:** Short README and an accurate `docs/README.md`.
- **Requirements:** R12.
- **Dependencies:** U1 through U6.
- **Files:** `README.md`, `docs/README.md`, `AGENTS.md`.
- **Approach:** README keeps the pitch, a short example, a four-line install pointer, and links to the site and to a *Contributing and internals* section that retains the compatibility suite, layout, profiling, development and publishing material in place. `AGENTS.md` gets one bullet about `site/`.
- **Test scenarios:** Test expectation: none -- documentation only; link check by grep.
- **Verification:** README length under about 150 lines of user-facing content before the retained internals; no broken in-page anchors.

---

## Verification Contract

| Gate | Applies to | Done signal |
|---|---|---|
| `mkdocs build --strict` in `site/` | U1 to U6 | Exits 0 |
| Scratch projects (Gradle KTS, Groovy, Maven) | U3, U4 | Generate, compile, run against released 0.3.0 |
| URL check of every generated download and Javadoc link | U1, U2, U6 | HTTP 200 |
| `./gradlew spotlessCheck` | Whole repo | Green (no Java changes expected) |
| YAML parse of `.github/workflows/docs.yml` | U7 | Parses |

## Definition of Done

- All Product Contract requirements R1 to R12 are met by units U1 to U8.
- The verification gates above pass.
- The PR states the one-time Pages setting and the first deploy to watch.
