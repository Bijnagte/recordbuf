---
title: Standalone recordbuf CLI - Plan
type: feat
date: 2026-11-30
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Standalone recordbuf CLI - Plan

## Goal Capsule

- **Objective:** Let someone try recordbuf without installing protoc or wiring a build, via a real CLI that processes `.proto` files or directories into an output directory, plus a lighter verify-only pass.
- **Product authority:** This document (requirements only; HOW is for ce-plan).
- **Open blockers:** None. Product Contract preservation: unchanged (the former Outstanding Questions are resolved below as KTDs or deferred).
- **Stop conditions:** Do not edit existing goldens or lower the JaCoCo minimums. If the plugin-mode wire behavior changes at all, stop and surface it.

## Product Contract

### Problem

The generator runs only as a protoc plugin (`Main` reads a `CodeGeneratorRequest` on stdin). Trying it needs protoc, a plugin path, and usually a Gradle setup.

### Requirements

- R1. A picocli-based CLI with two commands: `generate` and `verify`. It ships in the fat jar and the jlink release zips.
- R2. Mode is chosen by arguments. No arguments with piped stdin is protoc plugin mode, with unchanged wire behavior. Any arguments mean CLI mode. No arguments on a terminal prints help instead of blocking on stdin.
- R3. Inputs are positional `.proto` files or directories. A directory is scanned recursively and is its own include root. The WKT protos and `recordbuf_options.proto` are provided automatically. `-I` adds extra roots.
- R4. Descriptors come from a bundled protoc, extracted at runtime for the current OS and architecture, in the fat jar and the zips alike. `--protoc <path>` and a PATH fallback cover environments where extraction is not possible. Descriptors feed the existing `CodeGenerator` unchanged.
- R5. `generate --out <dir>` writes the same files, with the same layout, as protoc's `--recordbuf_out`.
- R6. `verify` runs protoc parse and link, then the generator's model, option and bridge validation, then rendering. It skips formatting and file writes. It reports failures and exits non-zero.
- R7. Plugin options are named flags (`--graphql`, `--jsonschema`, `--package-suffix`, and so on) plus a generic `--opt key=value` passthrough, mapped onto the existing plugin parameter string.

### Success criteria

- A newcomer generates records from a `.proto` directory with one command and no other tooling.
- CLI output is byte-identical to the protoc-plugin path for the same inputs and options.
- `verify` fails on the same errors `generate` would fail on, and runs faster.

### Scope boundaries

Not in scope: compiling the generated Java, a pure-Java `.proto` parser, descriptor-set input, and changes to Maven Central publishing.

### Key decisions

- Bundle protoc, not an embedded parser: exact fidelity, custom options handled by protoc. The cost is jar and zip size.
- Mode detection by arguments, not a separate executable.
- The `verify` depth (through rendering, no formatting or writes) is an assumption the user did not explicitly confirm.

---

## Planning Contract

### Context and research

- `generator/src/main/java/bijnagte/recordbuf/plugin/Main.java` reads a `CodeGeneratorRequest` from stdin and calls `new CodeGenerator().generate(request)`. That call is the seam; the CLI builds the same request in-process.
- `CodeGenerator` holds `private final Formatter formatter = GoogleJavaFormatter.getInstance()`. Model building and bridge validation happen in `generate` before and during per-file emission, so `verify` needs only a formatter seam, not a new pipeline.
- The plugin parameter keys live in `generator/src/main/java/bijnagte/recordbuf/plugin/bridge/BridgeContext.java` (`avro`, `avro_logical_types`, `graphql`, `graphql_plain_types`, `jsonschema`, `jsonschema_version`) plus `package_suffix` in `CodeGenerator`. An absent key has a per-key default, so the flags must be tri-state.
- `Field#comment` and `Message#comment` come from source info, so protoc must run with `--include_source_info`.
- The managed protoc artifact is `com.google.protobuf:protoc:4.36.2`; `protoc-4.36.2-osx-aarch_64.exe` is about 9.8 MB. The fat jar is about 19.6 MB today.
- The bare protoc exe has no `include/` directory, but the `protobuf-java` jar bundles `google/protobuf/*.proto` (descriptor, any, timestamp, and the rest). `options/src/main/proto/recordbuf_options.proto` is published as a resource-only jar.
- The release workflow already builds each platform's zip natively and smoke-tests it with a real `CodeGeneratorRequest` (`.github/workflows/release.yml`).
- Project rules that shape the work: SLF4J only for diagnostics, no `System.out`; Spotless, Checkstyle and `-Werror` apply to every module; the generator's `OnlyNullMarked` NullAway scope covers only `@NullMarked` packages.

External research was skipped: the local patterns and the official protoc artifact are sufficient.

### Key technical decisions

- KTD1. **`Main` becomes a logger-free dispatcher.** The current plugin body moves to `PluginMain`. `Main` holds no static SLF4J logger, because slf4j-simple reads its level at first use and the CLI's `--verbose` must be able to set it first. `Main-Class` and the `installDist` launcher stay on `Main`.
- KTD2. **Mode rule.** Zero arguments and stdin not a terminal means plugin mode. Zero arguments with `System.console() != null && isTerminal()` prints help and exits 0. Any arguments mean CLI mode. The rule is a pure function so it is unit-testable.
- KTD3. **CLI output goes through picocli's writers** (`CommandLine.getOut/getErr`), diagnostics through SLF4J. This keeps the "no `System.out`" rule and the plugin stdout protocol untouched.
- KTD4. **Descriptors via `protoc --descriptor_set_out --include_imports --include_source_info`**, parsed into a `CodeGeneratorRequest` in-process. No plugin round trip through a subprocess. `file_to_generate` is the user's inputs by name relative to their include root; `proto_file` is the descriptor set in its emitted topological order; `parameter` is the assembled option string.
- KTD5. **Protoc resolution order:** `--protoc <path>`, then the bundled binary for the current OS and architecture, then `protoc` on `PATH`. An unsupported platform falls through to `PATH`. A clear error names every place that was tried.
- KTD6. **Extraction to a version-keyed cache:** `<user cache dir>/recordbuf/<protoc version>/` (macOS `~/Library/Caches`, Linux `$XDG_CACHE_HOME` or `~/.cache`, Windows `%LOCALAPPDATA%`). The binary is written to a temp file in that directory, marked executable, and moved into place atomically, so concurrent runs are safe. If the directory is not writable or not executable, fall back to `java.io.tmpdir`; if that fails, fall through to `PATH`.
- KTD7. **WKT and options protos are extracted to the same cache** (`include/`), taken from the `protobuf-java` jar and the options resource, and passed to protoc as the last `-I`. User `-I` roots and the input directories come first.
- KTD8. **Include roots.** Each input directory is its own include root. An input file that lies under a root is named relative to it; otherwise its parent directory becomes a root. Duplicate or nested roots are collapsed.
- KTD9. **Tri-state option flags.** Each boolean flag is a nullable `Boolean` with an optional value (`--graphql`, `--graphql=false`). An absent flag omits the key so the plugin's own default applies. `--opt key=value` is appended last and wins on conflict.
- KTD10. **`verify` uses a pass-through `Formatter`** injected through a new `CodeGenerator(Formatter)` constructor; the no-argument constructor keeps GJF. `verify` writes nothing. Trade-off accepted: it cannot detect a generator bug that emits unparsable Java, and `CodeGenerator` fails fast, so only the first generator error is reported.
- KTD11. **Exit codes:** 0 success, 1 generation, validation or protoc failure, 2 usage error (picocli's default). The response `error` field is printed and maps to 1.
- KTD12. **Output safety.** `generate` rejects any response file name that is absolute or escapes `--out` after normalization. Existing files are overwritten silently, matching protoc.
- KTD13. **Bundling.** All five protoc binaries go into the fat jar only (`shadowJar`), under `protoc/<os>-<arch>/`. The plain jar, `installDist` and the Central modules are unaffected. The jlink zips reuse the fat jar. Protoc's license text is added to the jar and zips.
- KTD14. **The new `cli` package starts un-`@NullMarked`**, like the other un-touched generator packages, because picocli injects option fields reflectively and `OnlyNullMarked` scoping would otherwise force `@Nullable` noise on every option.

### Resolved from the requirements doc

- Extraction location and concurrency: KTD6.
- Jar size: about 49 MB of protoc binaries uncompressed, so a fat jar of roughly 65–70 MB. Accepted for the GitHub release channel (the jar is never on Central). The measurement is a U7 verification step; slimming the zips to their own platform is deferred.
- Whether formatting dominates `verify`'s time: measured in U6, not assumed.
- Docs: README plus a "try it" page on the adopter site.

### Deferred to implementation

- Exact picocli version (latest 4.7.x at implementation time) and how `--verbose` maps onto slf4j-simple properties.
- Whether the zips need a second `recordbuf` launcher alias (out of scope; the single name `protoc-gen-recordbuf` is used).
- Behavior for `.proto` files outside every given root when two roots both contain the same relative name.

### Deferred to follow-up work

- A slimmer zip that carries only its own platform's protoc.
- Reporting all generator errors in `verify` instead of the first.

### Technical design

```mermaid
flowchart TD
  A[Main args] -->|none, stdin piped| P[PluginMain: stdin request to CodeGenerator to stdout]
  A -->|none, terminal| H[print help]
  A -->|args| C[picocli: generate / verify]
  C --> L[ProtocLocator: --protoc, bundled cache, PATH]
  L --> D[run protoc: descriptor set with imports and source info]
  D --> R[build CodeGeneratorRequest]
  R -->|generate| G[CodeGenerator GJF] --> W[write files to --out]
  R -->|verify| V[CodeGenerator pass-through formatter] --> X[discard, report errors]
```

This is directional guidance; the unit descriptions are authoritative.

---

## Implementation Units

### U1. Dispatcher, `PluginMain` split and picocli skeleton

**Goal:** Introduce mode dispatch and an empty `generate`/`verify` command tree without changing plugin behavior.
**Requirements:** R1, R2
**Dependencies:** none
**Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/Main.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/PluginMain.java` (new), `generator/src/main/java/bijnagte/recordbuf/plugin/cli/RecordbufCommand.java` (new), `gradle/libs.versions.toml`, `generator/build.gradle.kts`, `generator/src/test/java/bijnagte/recordbuf/plugin/cli/ModeDispatchTest.java` (new)
**Approach:** Move today's body verbatim into `PluginMain`; `Main` decides per KTD1/KTD2 and delegates. Add picocli to the catalog and as `implementation`. `--version` reports `Implementation-Version`.
**Patterns to follow:** existing `Main` exception handling for the plugin path; catalog alias style in `gradle/libs.versions.toml`.
**Test scenarios:**
- Happy: no args, piped stdin carrying a valid request, produces the same response bytes as before.
- Happy: any argument selects CLI mode.
- Edge: no args and a terminal prints help and exits 0 without reading stdin.
- Error: unknown subcommand exits 2 with usage.
- Integration: `FormatterWiringTest` and the fixtures' protoc-driven generation still pass through the `installDist` launcher.
**Verification:** plugin path unchanged end to end; `--help` and `--version` work from the fat jar.

### U2. Protoc bundling, locator and cache

**Goal:** Resolve a runnable protoc and an include directory per KTD5–KTD7 and KTD13.
**Requirements:** R4
**Dependencies:** U1
**Files:** `generator/build.gradle.kts`, `generator/src/main/java/bijnagte/recordbuf/plugin/cli/ProtocLocator.java` (new), `generator/src/main/java/bijnagte/recordbuf/plugin/cli/ProtocCache.java` (new), `generator/src/test/java/bijnagte/recordbuf/plugin/cli/ProtocLocatorTest.java` (new)
**Approach:** A Gradle configuration resolves `com.google.protobuf:protoc:<catalog version>` for the five classifiers into a resource directory added to `shadowJar` only; a second configuration gives tests the host binary through a system property. `ProtocCache` extracts the binary and the include files; `ProtocLocator` applies the resolution order and produces an actionable error.
**Patterns to follow:** the catalog-pinned protoc version in `fixtures/build.gradle`.
**Test scenarios:**
- Happy: first run extracts, second run reuses the same file.
- Happy: `--protoc` wins over bundled.
- Edge: unsupported OS and architecture falls through to `PATH`.
- Edge: cache directory not writable falls back to the temp directory.
- Error: nothing resolvable produces an error listing each place tried.
- Integration: two concurrent extractions leave one valid executable.
**Verification:** the fat jar contains five `protoc/<os>-<arch>/` entries; the extracted binary runs `--version`.

### U3. Input discovery and `CodeGeneratorRequest` assembly

**Goal:** Turn files and directories into a protoc invocation and then into a request per KTD4 and KTD8.
**Requirements:** R3, R4
**Dependencies:** U2
**Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/cli/ProtoInputs.java` (new), `generator/src/main/java/bijnagte/recordbuf/plugin/cli/RequestBuilder.java` (new), `generator/src/test/java/bijnagte/recordbuf/plugin/cli/RequestBuilderTest.java` (new)
**Approach:** Recursive discovery of `*.proto`, root derivation and deduplication, protoc subprocess with stderr captured, `FileDescriptorSet` parsed into the request.
**Test scenarios:**
- Happy: a directory with a nested import resolves and lists only the discovered files in `file_to_generate`.
- Happy: a file under a given `-I` is named relative to it.
- Edge: empty directory is an error naming the path.
- Edge: nested and duplicate roots collapse.
- Error: protoc syntax error surfaces protoc's message and file position, exit 1.
- Error: missing import names the importing file.
- Integration: comments from source info reach the model (a commented field's comment appears in generated Javadoc).
**Verification:** a request built here equals the one real protoc would send, on the vendored fixture protos.

### U4. Option flags

**Goal:** Map named flags and `--opt` to the plugin parameter string per KTD9.
**Requirements:** R7
**Dependencies:** U1
**Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GeneratorOptions.java` (new), `generator/src/test/java/bijnagte/recordbuf/plugin/cli/GeneratorOptionsTest.java` (new)
**Approach:** One options mixin shared by both commands; a pure function assembles the comma-separated string.
**Test scenarios:**
- Happy: `--graphql --jsonschema` yields `graphql=on,jsonschema=on` in a stable order.
- Edge: `--graphql=false` yields an explicit off; an absent flag omits the key.
- Edge: `--opt` overrides a named flag for the same key.
- Error: `--opt` without `=` is a usage error.
- Integration: the assembled string round-trips through `BridgeContext.parse`.
**Verification:** each documented key has a named flag, or is reachable through `--opt`.

### U5. `generate` command

**Goal:** Produce the same files as protoc's `--recordbuf_out` into `--out` per R5, KTD11 and KTD12.
**Requirements:** R5
**Dependencies:** U3, U4
**Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/cli/GenerateCommand.java` (new), `generator/src/test/java/bijnagte/recordbuf/plugin/cli/GenerateCommandTest.java` (new), `fixtures/src/test/java/bijnagte/recordbuf/fixture/cli/CliParityTest.java` (new)
**Approach:** Build the request, call `CodeGenerator.generate`, write files, print a count to the picocli out writer, map a response `error` to exit 1.
**Test scenarios:**
- Happy: a small proto generates the expected file tree under `--out`.
- Edge: `--out` is created when missing; existing files are overwritten.
- Error: a response file name containing `..` or an absolute path is rejected and nothing is written.
- Error: a generator error is printed and exits 1.
- Integration: `CliParityTest` runs the CLI and the real protoc plus launcher path on the fixtures' protos with the fixtures' options and asserts the two output trees are byte-identical.
**Verification:** parity test green; generated output compiles in the fixtures module.

### U6. `verify` command

**Goal:** A lighter pass that fails exactly where `generate` fails and writes nothing, per R6 and KTD10.
**Requirements:** R6
**Dependencies:** U5
**Files:** `generator/src/main/java/bijnagte/recordbuf/plugin/CodeGenerator.java`, `generator/src/main/java/bijnagte/recordbuf/plugin/cli/VerifyCommand.java` (new), `generator/src/test/java/bijnagte/recordbuf/plugin/cli/VerifyCommandTest.java` (new)
**Approach:** Add a `CodeGenerator(Formatter)` constructor with the GJF default kept; `verify` injects a pass-through formatter and discards the response. Record a timing comparison against `generate` on the vendored conformance proto.
**Test scenarios:**
- Happy: a valid directory exits 0 and creates no files.
- Error: for each of a bad option value, a GraphQL input conflict and a protoc parse error, `verify` and `generate` both exit 1 with the same message.
- Edge: `verify` accepts the same flags as `generate`.
- Integration: the default `CodeGenerator()` still formats with GJF (existing formatter tests unchanged).
**Verification:** timing recorded in the unit's commit message; if `verify` is not measurably faster, say so in the docs instead of claiming it.

### U7. Packaging and release smoke tests

**Goal:** The fat jar and every platform zip run the CLI end to end.
**Requirements:** R1, R4
**Dependencies:** U5, U6
**Files:** `generator/build.gradle.kts`, `.github/workflows/release.yml`, `generator/src/jreleaser/` (only if the launcher needs a change)
**Approach:** Add protoc resources and protoc's license to `shadowJar`. Extend the release smoke test to run `generate` and `verify` on a minimal proto with the platform's own launcher, in addition to the existing plugin-mode request.
**Test scenarios:**
- Test expectation: none for unit tests; the proof is the workflow run on all five platforms (including the Windows `.bat` argument passing) and a local `shadowJar` plus `java -jar ... generate`.
**Verification:** record the fat jar size; a `workflow_dispatch` dry run is green on all platforms.

### U8. Documentation

**Goal:** A newcomer can try the tool with one command.
**Requirements:** success criteria
**Dependencies:** U7
**Files:** `README.md`, `site/docs/` (a new "try it" page and nav entry), `AGENTS.md`
**Approach:** README gets a short quickstart; the site page covers `generate`, `verify`, flags, protoc resolution and exit codes, using the site's version macros (no hard-coded versions). `AGENTS.md` records the `Main`/`PluginMain` split and the CLI's output rules. Re-run the site recipe against a released version.
**Test scenarios:** Test expectation: none -- documentation only.
**Verification:** the documented commands run as written.

---

## Verification Contract

- `./gradlew spotlessApply` then `./gradlew build` is green (compile, `-Werror`, Error Prone and NullAway, Checkstyle, tests, JaCoCo gate unchanged).
- `./gradlew :recordbuf-generator:installDist` followed by the fixtures' protoc-driven generation still passes: plugin mode is unchanged.
- `./gradlew :recordbuf-generator:shadowJar`, then `java -jar generator/build/libs/*-all.jar generate <protos> --out <dir>` produces output, and `verify` exits 0 on the same input.
- `CliParityTest` passes with no golden edits.

## Definition of Done

- U1–U8 complete with their verification met.
- Plugin-mode behavior is byte-identical to before, shown by the existing suite.
- The coverage minimums and all goldens are untouched.
- The release workflow smoke test covers `generate` and `verify` on all five platforms.
- Documentation updated and the documented commands verified.
