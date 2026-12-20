---
title: Migrate the docs site build to Zensical - Plan
type: refactor
date: 2026-12-19
topic: docs-site
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-plan-bootstrap
execution: code
---

# Migrate the docs site build to Zensical - Plan

## Goal Capsule

- **Objective:** Move the adopter docs site (`site/`) from MkDocs + Material to Zensical — the successor by the Material for MkDocs creators — covering the local build/preview commands, the CI build step, the theme and extension configuration, and the version-resolution module, while preserving the "never hard-code a version" rule and the site's current appearance.
- **Product authority:** the repository owner. Scope confirmed in conversation: full cutover (not a parallel build), keep `mkdocs.yml` (no move to `zensical.toml` yet), theme variant `classic`, port `site/main.py` in place.
- **Stop conditions:** changing docs page content; touching the generator, runtime, or Gradle/Maven modules; a page that ends up hard-coding a version; a Zensical feature gap that would force a content workaround. Each one stops the run and is surfaced, not worked around.
- **Execution profile:** Standard, two units (the cutover; the docs updates). The cutover is one atomic commit — splitting it leaves the tree not building.
- **Product Contract preservation:** n/a (bootstrap plan; no upstream contract).

---

## Product Contract

### Summary

The docs site builds with Zensical instead of MkDocs: the same `mkdocs.yml` drives `zensical build`, the theme switches to Zensical's `classic` variant (same appearance), and `site/main.py` keeps resolving the latest Maven Central and GitHub release data at build time through Zensical's native macros extension. The GitHub Pages deploy job is unchanged — it is builder-agnostic.

### Problem Frame

MkDocs Material is approaching end of life, and the project's docs site must move to its successor, Zensical. Zensical reads the existing `mkdocs.yml`, but it changes three things this repo depends on: the theme configuration (a `variant` key replaces the theme name), the emoji extension namespace (this site uses icon shortcodes heavily on the landing page), and the macros extension lifecycle (the macro environment is recreated per page, while `site/main.py` currently assumes a once-per-build environment and therefore would re-run its Maven Central and GitHub release lookups on every page).

### Requirements

Build toolchain

- R1. The site builds with Zensical both locally (`zensical build`, `zensical serve`) and in CI (the `docs` workflow build job); the deploy job is unchanged.
- R2. The build stays strict: a broken link or missing page fails the build, and an unreadable version source fails the build rather than publishing a placeholder version.
- R3. `site/requirements.txt` pins the builder (replacing the MkDocs pins) and the CI pip cache keeps working.

Release data

- R4. Pages never hard-code a version: `site/main.py` keeps resolving the latest Maven Central version and the latest GitHub release at build time, and the same variables and macros (`maven_version`, `group`, `downloads`, `gradle()`, `javadoc()`, …) are available on every page.
- R5. The offline/local overrides keep working: `RECORDBUF_VERSION`, `RECORDBUF_RELEASE_TAG`, `RECORDBUF_GRADLE_PLUGIN`, `RECORDBUF_MAVEN_PLUGIN`.
- R6. Release lookups run once per build, not once per page (Zensical recreates the macro environment per page).

Look and features

- R7. The site keeps its current appearance and features: the `classic` theme variant, logo and favicon, palette toggle, and the feature set (sectioned navigation, back-to-top, code copy, code annotations, tabs link, search highlight).
- R8. Every authoring feature keeps working on every page: snippet embedding (including `dedent_subsections`), mermaid fences, content tabs, admonitions, emoji/icon shortcodes, TOC permalinks.

Documentation

- R9. Repo-facing docs that describe the site build (`site/README.md`, root `README.md`, `AGENTS.md`, the `.gitignore` comment, the snippets workflow note in `docs/solutions/`) are updated to describe Zensical.

### Success Criteria

- A fresh venv plus `pip install -r site/requirements.txt` plus `zensical build --strict` produces a site structurally equivalent to the current MkDocs output: same page URLs, navigation tree, and search index; representative pages render the same resolved version strings.
- The `docs` workflow builds on pull requests and deploys on main after a release, with unchanged triggers.

### Scope Boundaries

- No docs page content changes — pages keep their prose; only the build configuration, the macros module, and the CI change.
- No move to `zensical.toml` — `mkdocs.yml` stays the configuration of record for now.
- No `modern` theme variant evaluation — a visual change, separate decision.
- No changes to the Gradle/Maven builds, the samples, or the generator; `SnippetDriftTest` is untouched (it tests snippet sources, not the builder).
- No Zensical Studio adoption.

#### Deferred to Follow-Up Work

- A later move from `mkdocs.yml` to `zensical.toml` (mechanical; Zensical Studio will guide the ecosystem's final move).
- A `modern` variant trial (visual refresh; separate owner decision).

### Dependencies / Assumptions

- Zensical is published on PyPI and supports Python 3.11–3.15, so the CI's Python 3.12 environment keeps working unchanged; install stays pinned through `site/requirements.txt` (its docs recommend pip/uv).
- Zensical natively supports every plugin and Markdown extension this site uses (verified against its compatibility docs: `macros`, `search`, snippets, superfences/mermaid, tabbed, highlight/inlinehilite, emoji, admonition, attr_list, md_in_html, tables, toc).
- The GitHub Pages deploy steps (`upload-pages-artifact`, `deploy-pages`) are builder-agnostic and stay as they are.

### Sources / Research

- Zensical migration guide (the "Migrate from MkDocs" page the owner supplied): gradual adoption, unsupported settings (`hooks`), CLI differences (`--theme`, `--use-directory-urls`, `--site-dir`, `gh-deploy`, `get-deps`), theme variants, MiniJinja caveats.
- Plugin compatibility (zensical.org/docs/compatibility/mkdocs/plugins): native `macros` (same `define_env` module API; per-page environment; `include_yaml`/`include_dir`), native `search` (enabled by default; `lang` ignored — language comes from `theme.language`), unsupported plugins (`gen-files`, `open-in-new-tab` — neither is used here).
- Python Markdown extensions compatibility (zensical.org/docs/compatibility/markdown/python-markdown-extensions): native support for snippets, superfences (mermaid custom fences), tabbed, highlight/inlinehilite; the emoji extension requires the `zensical.extensions.emoji.*` namespace.
- Configuration basics (zensical.org/docs/setup/basics): project-scope settings, `watch` (covers the macros module and snippet paths automatically), `exclude_docs`/`draft_docs`/`not_in_nav`.
- Build CLI (zensical.org/docs/usage/build): `zensical build --strict`; `--clean` clears stale build state.
- Repo: `site/mkdocs.yml`, `site/main.py`, `site/requirements.txt`, `.github/workflows/docs.yml`, `site/README.md`, the `site/` bullet in `AGENTS.md`.

---

## Planning Contract

### Key Technical Decisions

- KTD1. Keep the configuration in `mkdocs.yml` rather than moving to `zensical.toml` in this change: Zensical reads it, the diff is minimal, and the TOML move is a mechanical follow-up. (Owner-confirmed.)
- KTD2. Theme variant `classic`: preserves the current Material appearance the landing page design relies on; `modern` is deferred as a visual decision. (Owner-confirmed.)
- KTD3. Port `site/main.py` in place instead of replacing it with generated data files: the macros extension supports the same module API, and a data-file mechanism would add a second build step for no gain. The port adds module-level memoization of the lookups, because under Zensical `define_env` runs per page (under MkDocs it ran once per build) — without memoization every page re-runs the Maven Central and GitHub release lookups.
- KTD4. The emoji extension namespace switches to `zensical.extensions.emoji.*` (required by Zensical). This one key makes a plain-MkDocs-venv `mkdocs build` fail — accepted: the migration is the goal and MkDocs Material is EOL anyway.
- KTD5. The cutover is atomic (config + macros module + dependency pins + workflow in one commit): any split leaves the tree not building (e.g. dropping the MkDocs pins while CI still runs `mkdocs build`).

### Sequencing

U1 (cutover) lands whole as one commit; U2 (docs updates) follows and may be a separate commit.

### Risks

- Zensical is young and its docs note stale-build-state issues: pin the version in `requirements.txt`, use `zensical build --clean` when diagnostics look stale, and treat Zensical upgrades as deliberate bumps, not drive-by edits.
- Config-key compatibility: Zensical rejects unknown settings with a configuration error, so any unsupported key (e.g. `repo_url` or `edit_uri` if unsupported) surfaces on the first build rather than silently — the first local build is the compatibility gate.
- The per-page macro environment is a behavioral difference a pure config swap would hide (N× HTTP lookups per build, rate-limit retries slowing builds) — KTD3's memoization addresses it, and U1's verification measures the lookup cadence.
- The emoji namespace switch breaks the fallback `mkdocs build` path (accepted per KTD4).

---

## Implementation Units

### U1. Cutover the site build to Zensical

**Goal:** The site builds with Zensical locally and in CI, preserving release-data resolution, strictness, and the current look and features.

**Requirements:** R1–R8 (KTD1–KTD5).

**Dependencies:** None — first unit.

**Files:**
- `site/mkdocs.yml` (theme block, emoji namespace; everything else stays)
- `site/main.py` (module-level memoization of the lookups)
- `site/requirements.txt` (pin `zensical`; drop the MkDocs pins)
- `.github/workflows/docs.yml` (build step and header comment)

**Approach:**
- Theme: drop `name: material`, add `variant: classic`; keep `logo`, `favicon`, `features`, and `palette` (Zensical's theme takes the same feature/palette configuration — verify each key against the theme docs at implementation time; an unsupported key fails the build with a configuration error, so nothing passes silently).
- Emoji: switch the two `!!python/name:` lines to the `zensical.extensions.emoji.*` namespace.
- `main.py`: wrap the lookups (`_central_version`, `_latest_release`, `_has_plugin`) in module-level caches so the network calls run once per build process even though `define_env` is called per page; keep the retry/override logic and the public variables and macros unchanged.
- Workflow: the build step becomes `zensical build --strict` (same `working-directory: site`, same `GITHUB_TOKEN`); update the header comment that names MkDocs; triggers and the deploy job are untouched.
- Dependency pin: follow the repo's pinning discipline and pin the current latest Zensical version (check PyPI at implementation time).

**Test scenarios:**
- Happy path: fresh venv, `pip install -r requirements.txt`, `zensical build --strict` → exits 0 and writes `../build/site`.
- Local preview: `zensical serve` starts the dev server on the configured address, the site loads, and an edit to a page triggers a live rebuild (the preview path the site README documents for contributors).
- Structural equivalence: before switching the pins, build with the current MkDocs toolchain and keep the output; after the cutover, diff representative pages (index, setup/gradle, features/avro, reference/options) — same page URLs, navigation tree, and search index; no literal `{{`/`{%` leakage in the generated HTML.
- Feature spot-checks: the landing page's icon shortcodes render as inline SVG; the mermaid block on the evolution page emits a diagram container; the tabbed blocks on the setup pages render as tabs; the snippet embeds carry the annotated sample code.
- Offline override: `RECORDBUF_VERSION=0.3.0 RECORDBUF_RELEASE_TAG=v0.3.0 zensical build --strict` → pages show 0.3.0 and the override's download list.
- Lookup cadence: one build performs the version lookups once, not once per page (verified via the memoization, e.g. a temporary counter or build timing).
- Failure path: with the version sources unreachable and no override, the build fails rather than publishing a placeholder (the existing retry/raise behavior is preserved).
- Integration: pushing the branch runs the `docs` workflow build job (pull-request event) → green; the deploy job configuration is unchanged.

**Verification:** Local `zensical build --strict` green plus the equivalence diff above; the CI build job green on the PR.

### U2. Update the repo-facing docs that describe the site build

**Goal:** Every repo doc that describes how the site is built says Zensical, with the correct commands.

**Requirements:** R9.

**Dependencies:** U1 (the docs must describe what actually ships).

**Files:**
- `site/README.md`
- `README.md` (the two places calling `site/` an MkDocs site)
- `AGENTS.md` (the `site/` bullet)
- `.gitignore` (the comment naming the mkdocs build)
- `docs/solutions/workflow-issues/adding-code-snippets-with-annotations.md` (the mkdocs build references and the "mkdocs-material Snippets/annotate" naming)

**Approach:** Replace builder names and commands (the preview/build examples become `zensical serve` / `zensical build --strict`); keep the rules (never hard-code a version; re-run the recipes when you change one; the snippets workflow). The Snippets and code-annotation features keep the same extension names under Zensical, so the wording becomes "the Snippets extension (provided by Zensical)" rather than a wholesale rewrite.

**Test expectation:** none — docs-only change, verified by review.

**Verification:** A repo-wide grep for `mkdocs`/`MkDocs` (excluding `build/` and historical plan documents) returns only the docs describing the new builder — every live reference is updated.

---

## Verification Contract

- Local: `cd site && python3 -m venv .venv && .venv/bin/pip install -r requirements.txt && .venv/bin/zensical build --strict` → exit 0.
- Equivalence: the generated HTML for representative pages carries the same URLs, navigation, search, and resolved version strings as the pre-cutover MkDocs output (diff, not eyeball).
- CI: the `docs` workflow build job is green on the PR; the deploy job is unchanged.
- No Gradle impact: `./gradlew build` stays green (the site is outside the Gradle build; the check confirms no stray reference to the docs build).
- Grep gate: no live `mkdocs`/`MkDocs` references remain outside historical plan documents.

## Definition of Done

- The site builds with Zensical locally and in CI; the Pages deploy is unchanged and still publishes.
- No page hard-codes a version (dynamic resolution and the offline overrides are intact).
- The appearance and features are preserved (classic variant; the spot-checked features render).
- Every live repo doc describes the Zensical build; historical plans are untouched.
- Cleanup: no leftover MkDocs pins; no abandoned approaches left in the diff.
