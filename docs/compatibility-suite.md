# Compatibility suite

The fixture modules check that generated records stay compatible with frozen copies of their data
in five formats, and measure protobuf compatibility against the official conformance suite. Each
case is one built record. Each format the case applies to has a golden: a committed file, seeded once
from the library that produced it, and never rewritten by the suite.

The protos, cases and goldens are shared, in `fixtures/`, which is not a Gradle project itself. Three
projects run them against differently generated code:

| Project | Generated with | What it checks |
|---|---|---|
| `:recordbuf-fixtures-direct` | the codec and Avro wrappers | the shared cases through the codec, and the tests that need it, such as the decoder fuzz test |
| `:recordbuf-fixtures-native` | `proto_mode=native`, `avro_mode=native`: no codec, protobuf-java and Avro's own classes | the shared cases through `Interop`, the conformance mirror, and the CLI and build plugin parity tests |
| `:recordbuf-fixtures-both` | `proto_mode=both`: the codec, Avro wrappers and `Interop` | the shared cases in every format, proto3 JSON included |

Protos of editions files are in `fixtures/src/main/proto-editions` and their tests in
`fixtures/src/test/java-editions`. `compatTest` leaves both out when it selects a protoc that cannot read them.
`:recordbuf-fixtures-editions-oldest` runs the records of those files on the oldest supported protobuf-java.
`EditionsEquivalenceTest`, in the generator, converts every proto3 fixture to edition 2023 and checks that the
generated code is the same.

## Formats

| Golden | Format | Seeded from | Applies when |
|---|---|---|---|
| `.pb.hex` | protobuf binary | protobuf-java: the record's bytes, parsed and re-serialized | the record has a protobuf-java reference class |
| `.proto3.json` | proto3 JSON, through the generated `Interop` converter | protobuf-java `JsonFormat` | the run's `proto_mode` is `native` or `both` |
| `.jackson.json` | Jackson JSON | recordbuf's own mapper; **review by hand**, there is no independent source | the Jackson surface is on |
| `.avro.hex` | Avro binary, single-object encoding | Avro's encoder | the record has a generated Avro wrapper |
| `.avro.json` | canonical Avro JSON | Avro's JSON encoder | the record has a generated Avro wrapper |

An `.avro.hex` golden starts with the single-object marker `C3 01`, then the 8-byte CRC-64-AVRO
fingerprint of the writer schema, then the datum. A change to a schema's names or types rewrites that
header; its defaults are not part of the fingerprint. `.avro.json` has no fingerprint, so it changes only when the record's data or shape
changes.

Goldens live at `fixtures/src/test/resources/golden/<family>/<case>.<ext>`. Binary goldens are
lowercase hex, 32 bytes per line.

## How a case is checked

A case declares one outcome per format: lossless, expected-after-trip, or not applicable. Each
applicable pair gets two tests.

- **forward**: serialize the built record and compare with the golden. JSON is compared after both
  sides are parsed to a tree and pretty-printed, so member order and value types count and whitespace
  does not. Binary is compared byte for byte.
- **reverse**: deserialize the golden and compare with the built record. A format that drops
  information by design compares with the case's *expected-after-trip* record instead, for example the
  unknown-field carrier under proto3 JSON.

The protobuf binary reverse check also parses the golden with protobuf-java and requires it to
re-serialize to the same bytes. A pair the format does not apply to shows as **not applicable**, with
its reason. It is skipped, never passed.

```mermaid
flowchart TB
  R["Built record<br/>(GoldenCase)"]
  PB[".pb.hex golden"]
  PJ[".proto3.json golden"]
  JJ[".jackson.json golden"]
  AH[".avro.hex golden"]
  AJ[".avro.json golden"]
  RR["Record read back"]
  PO["protobuf-java parse + re-serialize"]
  OK["Pass: forward equal, reverse equal"]

  R -->|"codec encode"| PB
  PB -->|"codec decode"| RR
  PB -->|"protobuf-java oracle"| PO
  R -->|"Interop.to + JsonFormat print"| PJ
  PJ -->|"JsonFormat parse + Interop.from"| RR
  R -->|"Jackson mapper"| JJ
  JJ -->|"Jackson mapper"| RR
  R -->|"Avro wrapper + binary encoder"| AH
  AH -->|"Avro decoder + wrapper.record()"| RR
  R -->|"Avro wrapper + JSON encoder"| AJ
  AJ -->|"Avro JSON decoder + wrapper.record()"| RR
  RR --> OK
  PO --> OK

  classDef golden fill:#ffffff,stroke:#333333,color:#000000
  classDef step fill:#eeeeff,stroke:#6666aa,color:#000000
  class PB,PJ,JJ,AH,AJ golden
  class R,RR,PO,OK step
```

The forward check compares each golden with the output of the arrow leaving the built record.

## Adding a case

1. Add the case to its family's `*Cases` source, a `GoldenCaseSource` (usually extending
   `JacksonGoldenCases`, which has the five formats). Declare an outcome for each format, then build
   the case against `formats()`.
2. In a new source, override `formats()` when the family is about something that only some formats can see. The options
   about JSON change no other format, which `JsonOptionsEquivalenceTest` checks for every fixture, so their families have
   Jackson goldens only.
3. Register a new source in `GoldenCaseRegistry.sources()`. The seeder walks only registered sources, and
   `GoldenCaseRegistryTest` runs them in every fixture module.
4. Seed the missing goldens (below), review them, and commit them with the case.

## Seeding goldens

```bash
./gradlew :recordbuf-fixtures-native:seedGoldens
```

The task writes each missing golden and lists the existing ones as skipped. It never overwrites, and
`check` does not run it. Review the report before committing: each Jackson golden it creates is
flagged `REVIEW`.

A `.pb.hex` golden is protobuf-java's encoding of the record's own bytes. An encoder that drops a field
therefore seeds the same dropped bytes. Only the reverse check catches that, when the golden no longer
decodes to the built record.

## Gaps

Constructs and conformance scenarios that recordbuf does not satisfy yet are tracked in the
[gap ledger](../fixtures/src/test/resources/golden/gap-ledger.md). A construct gap has a `GAP(<id>)`
marker in a vendored proto under `fixtures/src/main/proto`. The construct is commented out there when
it does not generate, or left active with the marker above it when it generates but is wrong in one
format. `GapLedgerTest` fails when a marker has no row, a construct row has no marker, or an id
repeats.

Each gap closes in its own change: uncomment or fix the construct, fix the generator, seed its goldens
in every applicable format, and remove the row and its marker. A conformance entry that is listed as a
known gap fails once its case starts passing, so its entry goes in the same change.

Generator findings that are not proto constructs are in [known-findings.md](known-findings.md).

## Conformance mirror

[`conformance-manifest.md`](../fixtures/src/test/resources/golden/conformance-manifest.md) inventories the
proto3 scenario groups of the official protobuf conformance suite at tag `v36.2`. Each group is
covered, a gap, or not applicable, and `GapLedgerTest` cross-checks the manifest against the ledger.
The scenarios are mirrored as Java tests in `fixtures-native/src/test/java/bijnagte/recordbuf/fixture/conformance/`.
Google's C++ runner is not used.

- **Binary** scenarios decode with recordbuf and compare with protobuf-java. Inputs the suite rejects
  must throw in recordbuf. Where protobuf-java accepts an input the suite rejects (the `BadTag` cases),
  the mirror asserts the reference's acceptance and records recordbuf's acceptance as a gap.
- **JSON** scenarios run `JsonFormat` → protobuf-java message → `Interop.from` → record → `Interop.to` →
  `JsonFormat`, for both halves. A scenario that names a commented-out construct aborts its recordbuf
  half with that construct's gap id. A scenario the record path still gets wrong runs and aborts with
  its gap id, listed in `KNOWN_GAPS` in `JsonConformance`.
- Groups that only exercise `JsonFormat`'s own parse rejection are not applicable: they belong to Google.

## Fuzz test

`DecoderFuzzTest` (direct) decodes mutated golden messages with every generated record and compares with
protobuf-java: a decode may only return a record or throw one of the two documented exceptions, and both
sides must accept the same messages. The seed is fixed. To run more, or other, messages:

```bash
./gradlew :recordbuf-fixtures-direct:test --tests '*DecoderFuzzTest' \
    -Precordbuf.fuzz.iterations=100000 -Precordbuf.fuzz.seed=1
```

## Coverage gate

Each fixture project measures its own test run with JaCoCo over the library classes and its generated
records, and `check` fails below the minimums in its `build.gradle.kts`. The generator and codegen have a
gate of their own. The minimums do not go down: a change that lowers coverage needs a test. The report of
one project: `./gradlew :recordbuf-fixtures-native:jacocoTestReport`.
