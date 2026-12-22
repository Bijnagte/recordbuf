---
title: Improve Benchmarks - Plan
type: feat
date: 2026-12-21
topic: improve-benchmarks
artifact_contract: ce-unified-plan/v1
artifact_readiness: implementation-ready
product_contract_source: ce-brainstorm
execution: code
---

# Improve Benchmarks - Plan

## Goal Capsule

- **Objective:** Replace the single-size, single-shape benchmark picture with realistic workloads at small and large message sizes, measured on the protobuf and Avro surfaces, and publish the results on the docs site.
- **Authority hierarchy:** `STRATEGY.md` codec-performance metric (hard bars) and the existing `benchmarks/results/avro-wrappers.md` bar conventions override this plan where they conflict; `AGENTS.md` benchmark rules (wrapper classes in Error Prone scope, `jmh` not part of `check`) still apply.
- **Stop conditions:** compared paths that cannot be made to write identical bytes; a site page that publishes numbers without the machine, JDK, and JMH configuration that produced them; a run performed while the oMLX server is up.
- **Execution profile:** Additive. New protos, JMH classes, and result files land alongside the existing benchmarks; the site page is new.
- **Tail ownership:** `ce-plan` enriches this artifact with implementation units; `ce-work` executes them. The benchmark run is driven by script (see R14) and the results are read back from `benchmarks/results/`.

---

## Product Contract

### Summary

The benchmark suite gains three realistic workload families — an order, an event, and a config tree — each measured at a small and a large message size, on the protobuf and Avro surfaces against the reference runtimes. The results are published on a new Performance page on the docs site, led by the recordbuf-vs-protobuf-java comparison and backed by methodology and full tables.

### Problem Frame

Today the suite measures one 3-field message, one vendored conformance message populated with only five fields, and one hostile-input batch. Every number in `benchmarks/results/` describes a shape no adopter runs: no nested sub-records at realistic depth, no maps, no format fields, no wide message. An adopter evaluating recordbuf against protobuf-java has nothing to compare their own workload to, and the docs site has no performance page at all — performance is a stated key metric in `STRATEGY.md` but invisible to readers. The Avro results already follow a bar-and-verdict format in `benchmarks/results/avro-wrappers.md`; the protobuf results are scattered post-fix snapshots with no consistent bar. The suite needs shapes that look like real traffic before its numbers mean anything, and a single place on the site where those numbers live.

### Key Decisions

- **Realistic workloads over synthetic sizes.** The ladder is built from workload families (order, event, config tree) at small and large data volume, not from field-count ladders. Rationale: an adopter recognizes their own traffic in an order or an event; a "47-field message" tells them nothing about their own cost.
- **Three families, two sizes each.** Each family is exercised at a small and a large volume. Rationale: size variation is where codec cost actually changes, and two points per family show the trend without multiplying protos and JMH classes.
- **Protobuf and Avro only.** JSON stays out of this round. Rationale: the existing benchmark modules already split protobuf (`:recordbuf-benchmarks`) and Avro (`:recordbuf-benchmarks-avro-native`) cleanly; adding JSON would widen the surface before the two existing ones are covered well.
- **Keep the existing benchmarks.** `SmallMessageBenchmark`, `ConformanceBenchmark`, `ViolationBenchmark`, and the Avro small/conformance classes remain as the baseline. Rationale: the pre-fix/post-fix history in `benchmarks/results/` is only interpretable against them.
- **Script-driven benchmark runs, oMLX stopped first.** The run stops the oMLX server, runs the JMH tasks, and reads the results back. Rationale: a loaded model competes for the same memory and CPU the measurement needs; automating the stop removes the manual step that gets forgotten.
- **Site page is both headline and methods.** The page leads with the comparison and carries the methodology and full tables underneath. Rationale: adopters need the verdict first; skeptics need the numbers behind it.

### Requirements

**Workloads**

- R1. The suite covers three realistic workload families: an order (nested customer, repeated line items, metadata map, status enum, creation timestamp), an event (format-typed event id, timestamp, type enum, payload, tags map), and a config tree (nested maps and enums).
- R2. Each family is benchmarked at a small and a large message size, so the suite spans a size ladder from a handful of bytes to a multi-kilobyte payload.
- R3. The order family is a wide message (more than 16 field and oneof slots), so the chunked codec path described in `CONCEPTS.md` is measured at both of its sizes; the event and config families stay narrow.
- R4. The existing benchmarks (`benchmark_small.proto`, `benchmark_conformance.proto`, `benchmark_violations.proto` and their JMH classes) are retained as the baseline; only a stale expected-bytes constant is updated.

**Measurement**

- R5. On the protobuf surface, each workload measures recordbuf encode and decode against the protobuf-java reference encode and decode, plus the interop conversion paths, following the method set of `SmallMessageBenchmark`.
- R6. On the Avro surface, each workload measures the wrapper, converter, and native paths (encode and decode) through the same raw-datum codec as `AvroDatumCodec`, following the bar conventions of `benchmarks/results/avro-wrappers.md`.
- R7. Every benchmark setup asserts that all paths under comparison produce byte-identical output for the same input, as the existing Avro benchmarks do with `EXPECTED_HEX`.
- R8. All new benchmarks use the suite's existing JMH configuration (throughput mode, warmup and measurement iterations, single fork, `gc` allocation profiler) and remain outside `check`.

**Results**

- R9. Each measurement run is recorded in `benchmarks/results/` with the date, machine, JDK, JMH configuration, and the command used, following the header format of `benchmarks/results/avro-wrappers.md`.
- R10. Each workload reports a verdict against its bar: protobuf encode and decode at least as fast as protobuf-java direct and faster than protobuf-java plus interop, with under 20% extra allocation; Avro verdicts follow the wrapper/converter/native bar formulas already in use.

**Site**

- R11. The docs site gains a Performance page, reachable from the site navigation.
- R12. The page leads with the recordbuf-vs-protobuf-java comparison across the workload sizes, then presents methodology (machine, JDK, JMH configuration, how a run is produced) and the full per-workload tables, including allocation figures.
- R13. The page links to the recorded result files in `benchmarks/results/` as the source of the published numbers.

**Run procedure**

- R14. Benchmark runs are driven by a script that stops the oMLX server, runs the JMH tasks, writes the results, and restarts the server. The oMLX step is a local run procedure only and is not documented on the public site.

```mermaid
flowchart TB
  subgraph workloads["Workload families"]
    order["Order"]
    event["Event"]
    config["Config tree"]
  end
  subgraph sizes["Size ladder"]
    small["Small"]
    large["Large"]
  end
  subgraph surfaces["Measured surfaces"]
    proto["Protobuf: recordbuf vs protobuf-java"]
    avro["Avro: wrapper vs converter vs native"]
  end
  workloads --> sizes
  sizes --> surfaces
  surfaces --> results["benchmarks/results/*.md"]
  results --> site["Docs site Performance page"]
```

### Acceptance Examples

- AE1. Given a workload family, when its small and large variants are run, then both report encode and decode numbers for recordbuf and the reference on the protobuf surface, and wrapper, converter, and native numbers on the Avro surface.
  - **Covers R1, R2, R5, R6.**
- AE2. Given the order workload at either size, when it is decoded, then the decode path exercises the chunked builder accumulation rather than a single-method decode.
  - **Covers R3.**
- AE3. Given a benchmark setup, when any compared path produces different bytes for the same input, then the run fails instead of recording a number.
  - **Covers R7.**
- AE4. Given the Performance page, when a reader opens it, then the first content is the recordbuf-vs-protobuf-java comparison across sizes, and the methodology and full tables follow below it.
  - **Covers R11, R12.**
- AE5. Given a scripted benchmark run, when it starts, then the oMLX server is stopped before any JMH task runs, and the recorded results carry the machine, JDK, and configuration.
  - **Covers R9, R14.**

### Success Criteria

- Every workload family has a published verdict (pass or fail) against its bar in `benchmarks/results/`, with no workload missing a size or a surface.
- The Performance page renders on the site build and its numbers match the recorded result files they link to.
- A scripted run completes end to end with the oMLX server stopped, and the results it produces are readable without re-running.

### Scope Boundaries

- JSON benchmarks are deferred; the protobuf and Avro surfaces are the scope of this round.
- Public documentation of the oMLX-stop step is out of scope; it is a local run procedure only.
- CI gating and automated benchmark runs are out of scope; benchmarks stay a local, manual measurement.
- Codec performance work itself is out of scope; this round measures and publishes, and records verdicts. A failing bar is reported, not fixed here.
- GraphQL and gRPC benchmarks are out of scope.

### Dependencies / Assumptions

- `omlx stop` and `omlx start` control the local server, and the JMH tasks run under the same Gradle wrapper invocation as today.
- The `site/` build (MkDocs/Zensical, `site/mkdocs.yml`) accepts a new page and nav entry without a theme change.
- `STRATEGY.md` bars remain the authority for protobuf verdicts; Avro bar formulas are taken from `benchmarks/results/avro-wrappers.md` as written.

### Sources / Research

- `STRATEGY.md` — codec-performance key metric and hard bars.
- `benchmarks/results/avro-wrappers.md` — existing Avro bar conventions, header format, and `EXPECTED_HEX` byte-equality pattern.
- `benchmarks/results/pre-fix-baseline.md` — the current single-size baseline the new ladder extends.
- `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/SmallMessageBenchmark.java` and `ConformanceBenchmark.java` — the protobuf method set new workloads follow.
- `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/AvroDatumCodec.java` — the shared raw-datum Avro codec.
- `CONCEPTS.md` — wide message and chunking definitions the large variants must exercise.
- `samples/proto/petstore/v1/petstore.proto` — the realistic shape the order family is modeled on.
- `site/mkdocs.yml` — nav structure the Performance page joins.

---

## Planning Contract

**Product Contract preservation:** changed: R3, AE2 (width is a property of the schema, not the data), R4 (stale constant fix), R14 (stop the server instead of unloading a model). Confirmed by the user.

### Key Technical Decisions

- KTD1. **One schema per family; size is data.** A JMH `@Param` selects small or large. Protos go in `benchmarks/src/main/proto/`, which both benchmark modules already generate from.
- KTD2. **Workload builders are shared source.** One builder class under `benchmarks/src/jmh/java`, compiled by both modules the way `AvroDatumCodec` is, so wrapper, converter and native measure the same values.
- KTD3. **Deterministic map order.** The generated converters collect maps with `Collectors.toMap` (a `HashMap`), while records keep insertion order. The builders insert entries in the order a `HashMap` iterates them, so all paths can write the same bytes and runs are reproducible.
- KTD4. **Large datums are asserted by length and SHA-256**, one constant per family and size, shared by both modules. A multi-kilobyte hex literal is unreadable.
- KTD5. **One script owns run and report.** A Python script at `benchmarks/run_benchmarks.py` stops oMLX, verifies the port is closed, runs both `jmh` tasks with `--no-parallel`, restarts oMLX (also on failure), and renders JMH JSON into the result file and into a marked region of the site page. It is run from a terminal or a cloud-model session, never by a local-model agent.
- KTD6. **Uniform bars.** Protobuf: recordbuf at least `protoEncode`/`protoDecode`, above the interop path, and at most 1.2 times the reference's B/op. Avro encode: at least converter + 0.8 x (native - converter) and above converter. Avro decode: at least 1.25 x converter. A miss is reported as measured.
- KTD7. **Tables are not snippets.** `SnippetDriftTest` requires every file under `site/docs/snippets/` to be in its inventory, so the script rewrites the marked region of the page itself.

---

## Implementation Units

### U1. Workload schemas and builders

- **Goal:** Order, event and config schemas with small and large data.
- **Requirements:** R1, R2, R3
- **Dependencies:** none
- **Files:** `benchmarks/src/main/proto/benchmark_order.proto`, `benchmark_event.proto`, `benchmark_config.proto` (same directory), `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/Workloads.java`, `benchmarks-avro-native/build.gradle.kts`
- **Approach:** Order has more than 16 slots, nested customer, repeated lines, a metadata map, a status enum and a timestamp. Event has a UUID `java_type` id, a timestamp, a type enum, a oneof payload and a tags map. Config is a recursive node with map children and enums. Turn the Avro option on per file. Small is tens to hundreds of bytes; large is several kilobytes.
- **Patterns to follow:** `benchmarks/src/main/proto/benchmark_small.proto`; `samples/proto/petstore/v1/petstore.proto`.
- **Test scenarios:** Test expectation: none -- schemas and fixture data; U2 and U3 setups assert them.
- **Verification:** Both modules compile under Error Prone; the order codec contains chunked `Part` methods and the other two do not.

### U2. Protobuf workload benchmarks

- **Goal:** recordbuf, protobuf-java and interop encode/decode for each family and size.
- **Requirements:** R5, R7, R8; AE1, AE2, AE3
- **Dependencies:** U1
- **Files:** `benchmarks/src/jmh/java/bijnagte/recordbuf/benchmarks/{Order,Event,Config}Benchmark.java`
- **Patterns to follow:** `SmallMessageBenchmark.java`.
- **Test scenarios:** Setup fails when recordbuf and protobuf-java bytes differ, when decode does not round-trip, or when the datum's length or digest differs from the constant. Covers AE3.
- **Verification:** A filtered run reports eight methods for each family and size.

### U3. Avro workload benchmarks

- **Goal:** Wrapper, converter and native paths for each family and size.
- **Requirements:** R6, R7, R8; AE1, AE3
- **Dependencies:** U1
- **Files:** `Avro{Order,Event,Config}Benchmark.java` in both `benchmarks/` and `benchmarks-avro-native/` JMH source sets
- **Patterns to follow:** the two `AvroSmallMessageBenchmark.java` classes.
- **Execution note:** Prove map byte equality on one large family first. If KTD3 cannot produce identical bytes, stop and surface it.
- **Test scenarios:** All three paths match the shared length and digest; decode round-trips to the record; a mismatch fails the run.
- **Verification:** A filtered run passes in both modules.

### U4. Run and report script

- **Goal:** One command produces the result file and the site tables.
- **Requirements:** R9, R10, R14; AE5
- **Dependencies:** U2, U3
- **Files:** `benchmarks/run_benchmarks.py`, `benchmarks/test_run_benchmarks.py`, `benchmarks/build.gradle`, `benchmarks-avro-native/build.gradle.kts` (JSON result format)
- **Approach:** Keep oMLX control, running and rendering separate so rendering can run from saved JSON.
- **Test scenarios:** From canned JSON, a passing and a failing case for each bar in KTD6; a missing method is an error, not an empty cell; the page region is replaced and text outside it is untouched; missing markers fail.
- **Verification:** The unit tests pass, and a real run leaves the server restarted.

### U5. Performance page

- **Goal:** Publish the comparison, the method and the full tables.
- **Requirements:** R11, R12, R13; AE4
- **Dependencies:** U4
- **Files:** `site/docs/reference/performance.md`, `site/mkdocs.yml`, `README.md`
- **Approach:** Comparison first, then method, then tables. Link result files by GitHub URL. No mention of oMLX.
- **Test scenarios:** Test expectation: none -- docs; the strict site build is the check.
- **Verification:** `zensical build --strict` passes and the numbers match the result file.

### U6. Full run and record

- **Goal:** Published numbers for every family, size and surface.
- **Requirements:** R9, R10
- **Dependencies:** U4, U5
- **Files:** `benchmarks/results/2026-workloads.md`, `site/docs/reference/performance.md`, `AGENTS.md`
- **Test scenarios:** Test expectation: none -- measurement.
- **Verification:** Every family has a verdict at both sizes on both surfaces.

---

## Verification Contract

- `./gradlew build` is green (compiles both benchmark modules under Error Prone; does not run `jmh`).
- `python3 -m unittest` passes for `benchmarks/test_run_benchmarks.py`.
- `zensical build --strict` passes in `site/`.
- One complete `benchmarks/run_benchmarks.py` run succeeds.

## Definition of Done

- R1 to R14 are met and every unit's verification holds.
- Result file and site page come from the same run.
- No abandoned experiment code remains.
