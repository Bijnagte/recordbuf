# Consolidation map: fixture families to the all-cases schema

Input to U2–U6 of [the fixture consolidation plan](2026-12-21-002-refactor-fixture-consolidation-plan.md).
Re-derived against `main` (`acde3c87`) from the branch-only
`docs/plans/2026-12-14-002-consolidation-map.md` on `refactor/direct-native-format-modes`,
which was written against a two-module layout with `ProtoConverter`. Current terms:
three fixture modules (`fixtures-direct` main `protoMode = both`, `fixtures-native`
`protoMode = native` + `avroMode = native`, `fixtures-both` `protoMode = both` +
`avroMode = direct`), nested `Interop`, and a shared non-module `fixtures/` tree.

The all-cases schema is `fixtures/src/main/proto/all_cases.proto` (proto package
`bijnagte.recordbuf.fixture.all`, records in `bijnagte.recordbuf.fixture.all.rec`).
It sets no file option, so Avro, Jackson, GraphQL, JSON Schema, native-image metadata
and the Avro logical types are all on. Its cases are the `*Cases` sources in
`fixtures/src/test/java/bijnagte/recordbuf/fixture/all/`, registered in
`GoldenCaseRegistry`; its goldens are under `golden/all-<theme>/`.

Rules used to decide a home (KTD1/KTD3 of the plan, plus "do not force it"):

- **Folds into all-cases**: a family whose proto sets no file option that differs from
  the default, lives in its own package only because of the one-proto-per-family
  layout, and whose cases are golden cases.
- **Avro-off exception**: an Avro-off probe family folds only when U2 proves the same
  shapes generate and round-trip with Avro on under all-cases (R3). A shape that fails
  that check stays in its own Avro-off proto.
- **Stays separate**: the proto needs a second package or an import across files
  (views, identity); the file turns a feature on or off (`format.proto` logical types
  off, `jackson_off.proto`, `java_annotations.proto`, `iface_marker.proto`, GraphQL
  usage); it is the vendored corpus; or it is a behavior fixture whose tests assert
  things no golden can (validation, wide shapes, doc-comment doclint, gRPC).

A fold is one-way: U3–U4 remove the old proto, its `*Cases`, its goldens and its
matrix test only after the new equivalents pass in all three modules.

## 1. Main protos (`fixtures/src/main/proto`, 53 files)

| proto (package) | golden family: cases | decision | all-cases message(s) / cases |
| --- | --- | --- | --- |
| `int.proto` (i32) | `int`: 4 | fold | `Scalars.i32`: `scalars-int32-min`, `-max`, `-minus-one` (default is `scalars-all-default`) |
| `fixed.proto` | `fixed`: 4 | fold | `Scalars`: `mixed-values`, `all-default`, `signed-extremes`, `negative-zero` |
| `string.proto` | `string`: 3 | fold | `Scalars.text`: `scalars-text-mixed`, `scalars-text-json-escapes` (the empty text is `scalars-all-default`) |
| `bytes.proto` | `bytes`: 3 | fold | `Scalars.blob`: `scalars-blob-mixed`, `-extreme-bytes`, `-single-zero`, `-invalid-utf8` (from `jackson-roundtrip/bytes-sample`) |
| `packed.proto` | `packed`: 2 | fold | `Lists` (`populated`, `all-empty`) |
| `repeated.proto` | `repeated`: 2 | fold | `Lists.texts` / `Lists.blobs` (same cases as packed) |
| `optional.proto` | `optional`: 3 | fold | `Presence` (`populated`, `all-absent`, `set-to-default`) |
| `order.proto` | `order`: 1 | fold | `ScrambledNumbers` |
| `message.proto` | `message`: 7 | fold | `Nesting` (6 cases; `single-and-one-item` is `populated` minus one element and is dropped) |
| `map.proto` | `map`: 5 | fold | `Maps` (`populated`, `default-entries`, `all-empty`) |
| `map_keys.proto` | (in `map`) | fold | `MapKeys` (`all-key-types`, `extreme-keys`) |
| `map_values.proto` (avro off) | `mapvalues`: 3 | fold (Avro-off exception) | `Maps` value-kind fields; U2 must prove Avro-on round-trip before U3 retires it |
| `interop_map_values.proto` (avro off) | `interopmapvalues`: 2 | fold (Avro-off exception) | same `Maps` fields; native `InteropMapValuesCases` retired in U3 |
| `avro_map_values.proto` | `avromapvalues`: 2 | fold | same `Maps` fields |
| `compat.proto` (combined) | `combined`: 8 | fold | `Combined` (8 cases, same names; `sub-alpha` is `part-alpha`) |
| `oneof.proto` | `oneof`: 7, `jackson-oneof`: 5 of 7 | fold | `Selection` (`oneof` cases) and its Jackson shapes |
| `oneof_names.proto` (avro off) | `oneofnames`: 10 | fold (Avro-off exception) | `SnakeOneof`; U2 must prove Avro-on round-trip before U4 retires it |
| `avro_oneof.proto` | `avrooneof`: 5 | fold | `SnakeOneof` (its members are a subset) |
| `oneof_order.proto` | `oneoforder`: 4 | fold | `OneofInterleaved` |
| `oneof_wkt.proto` | `oneofwkt`: 18 | fold | `OneofWkt` |
| `interop_oneof.proto` (avro off) | `interoponeof`: 8 | fold (Avro-off exception) | `DigitOneof`; U2 must prove Avro-on round-trip before U4 retires it |
| `wellknown.proto` | `wellknown`: 8, `jackson-roundtrip`: `wellknown-*` 2 | fold | `Wkts` |
| `interop_wkt.proto` | `interopwkt`: 4 | fold | `Wkts` (singular, + uint wrappers) and `RepeatedWkts` |
| `avro_wkt_singular.proto` | `avrosingular`: 2 | fold | `Wkts` (`span`, `blob`, `at`, `text`) |
| `avro_wkt_repeated_wrappers.proto` | `avrowrappers`: 2 | fold | `RepeatedWkts` |
| `avro_wkt_repeated_structured.proto` | `avrostructured`: 4 | fold | `RepeatedWkts` |
| `dynamic.proto`, `interop_dynamic.proto` | `interopdynamic`: 2 | fold | `Dynamics`, `Payload` |
| `interop_enum.proto`, `avro_enum.proto`, `enum_alias.proto` | `interopenum`: 4, `avroenum`: 2, `enumalias`: 2 | fold | `Enums` (+ `Flavor` alias enum); native `InteropEnumCases` retired in U3 |
| `interop_optional_enum.proto` | `interopoptionalenum`: 2 | fold | `Presence.opt_shade` / `plain_shade` |
| `interop_bytes.proto` | `interopbytes`: 3 | fold | `Scalars.blob` + `Lists.blobs` (`blob-empty-element-only` in `Lists`) |
| `interop_names.proto`, `edge_names.proto` | `interopnames`: 2, `edgenames`: 2 | fold | `NameEdges` (both name sets, one message) |
| `avro_recursive.proto` | `avrorecursive`: 2 | fold | `Node`, `Ping`, `Pong` |
| `jackson_format.proto` | `jacksonformat`: 1 | fold | `JsonKnobs` (`at`, canonical `span`, `whens`) |
| `canonical_format.proto` | `canonicalformat`: 2 | fold | `Canonical` |
| `annotations.proto` | `annotations`: 2 | fold | `Annotated` + enum `Stage` |
| `format_logical.proto` | `avrologicaltypes`: 3 | fold | `Formatted.owner_uid`, `JdkTemporals`, `RepeatedFormatted.days`: the file is the logical-types-on default |
| `format.proto` (`avro_logical_types = false`) | `javatype`: 11 | **stays** (file toggle: logical types off) | the java_type shapes are mirrored in `Formatted`, `RepeatedFormatted`, `MapFormatted`, `JdkValues`, `JdkTemporals` with logical types on |
| `view.proto`, `view_far.proto` | `view`: 11 | **stays** (cross-file view) | — |
| `view_cross.proto`, `view_remote.proto` | `viewcross`: 4 | **stays** (cross-package view) | — |
| `identity.proto`, `identity_far.proto` | `identity`: 1 | **stays** (cross-package oneof identity) | — |
| `test_messages_proto3.proto` | `corpus`: 15, conformance | **stays** (vendored) | — |
| `validation.proto` | none | **stays** (behavior fixture: constraint annotations, null rejection, wire violations) | — |
| `wide_shapes.proto` | none | **stays** (behavior fixture: `WideShapesTest`, chunked vs narrow codec) | — |
| `doc_comments.proto` | none | **stays** (service + comment text for doclint) | — |
| `grpc_messages.proto`, `grpc_service.proto` | none | **stays** (service, two files in one package, interop against protoc-gen-grpc-java) | — |

## 2. Test protos (`fixtures/src/test/proto`, 12 files)

| proto | decision | reason / home |
| --- | --- | --- |
| `jackson_full.proto` | **stays** | the Jackson-on twin of `jackson_off.proto` (`JacksonInvarianceTest`); its `jackson-roundtrip/full*` and `jackson-knobs` goldens stay with it |
| `jackson_off.proto` | **stays** | file toggle: Jackson off |
| `jackson_avro.proto` | fold | `Dynamics` (see above) |
| `jackson_oneof.proto` | fold | `Happening` |
| `iface_marker.proto` | **stays** | `java_interface` / `java_enum_interface` options |
| `java_annotations.proto` | **stays** | java annotation options, Avro off |
| `graphql_edges*.proto`, `graphql_inputs*.proto`, `graphql_views*.proto` | **stay** | GraphQL usage variants, cross-file parts |

Totals: 53 main + 12 test protos. Folded: 40 main + 2 test (42 files, replaced by one
`all_cases.proto`). Staying: 13 main (`format`, `view`, `view_far`, `view_cross`,
`view_remote`, `identity`, `identity_far`, `test_messages_proto3`, `validation`,
`wide_shapes`, `doc_comments`, `grpc_messages`, `grpc_service`) + 10 test.

## 3. Tests beyond the goldens that U3–U5 must re-point (or delete) per family

"matrix" means the per-family `*Test`/`*MatrixTest` that only runs the family's
`GoldenMatrix`; the registry matrix tests run every registered source in all three
modules, so these are redundant the moment the family's `*Cases` is deleted. U2 adds
the all-cases behavior tests (`AllCases{Collections,Enums,Json,Oneof,UnknownFields,
AvroSchema}Test` in `fixtures/`, plus module-local `AllCases{Direct,AvroWrapper,
Merge}Test` in `fixtures-direct` and `AllCasesNativeTest` in `fixtures-native`).

| family | tests beyond the matrix | module | re-pointed in |
| --- | --- | --- | --- |
| int, fixed, string, bytes, repeated, order, optional, map, avromapvalues, oneofnames, oneofwkt, oneoforder, edgenames, annotations, avroenum, avrooneof, avrorecursive, avrosingular, avrostructured, avrowrappers, avrologicaltypes, canonicalformat, interopnames, interopbytes, interopwkt, interopdynamic, interoponeof, interopoptionalenum | the matrix runner only | shared / native | U3/U4: registry test runs the new cases in all three modules |
| packed | `PackedTest` unpacked-decode check | shared | U3: `AllCasesCollectionsTest.unpackedInput_decodesIntoThePackedField` |
| message | `MessageBuilderTest` (builder semantics, codec round trip) | direct | U3: `AllCasesCollectionsTest`, `AllCasesDirectTest` |
| mapvalues, interopmapvalues | `MapValuesEntryTest` (missing key or value in an entry) | shared | U3: `AllCasesCollectionsTest` (both entry tests) |
| oneof | `OneofRoundTripTest` (Unwrapable), `JacksonOneofRoundTripTest` (flat Jackson, discriminator, masks) | shared | U4: `AllCasesOneofTest` |
| combined | `UnknownFieldRoundTripTest` (incl. wire-order method), `MergeTest` | shared / direct | U3: `AllCasesUnknownFieldsTest`, `AllCasesMergeTest` |
| enumalias | `EnumAliasJacksonTest` | shared | U3: `AllCasesEnumsTest` |
| interopenum, avroenum | `InteropEnumInteropTest` (undeclared numbers), `AvroEnumConverterTest` | direct / native | U3: `AllCasesDirectTest`, `AllCasesAvroWrapperTest`, `AllCasesNativeTest` |
| wellknown | `WktInteropTest`, `WktDirectWriteTest` | shared / native | U4: none needed for the wire checks (type-independent); `WktDirectWriteTest` is generic |
| avrosingular | `SampleAvroConverterTest` | direct | U4: `AllCasesAvroWrapperTest` |
| avrologicaltypes | `AvroLogicalTypesTest` structural checks | direct | U4: `AllCasesAvroWrapperTest` |
| dynamic (`jackson_avro` Dyn) | `JacksonDynamicWktTest`, `JacksonDynamicWktAvroWrapperTest`, `AvroCanonicalFormTest`, `_adapters/dyn-*` goldens | shared / direct | U4: `AllCasesJsonTest`, `AllCasesAvroWrapperTest`, `AllCasesAvroSchemaTest`; `_adapters` re-pointed, not copied |
| jacksonformat | `JacksonFormatTest` (`fixture/jacksonformat`) | shared | U4: `AllCasesJsonTest` |
| canonicalformat | `ProtoCanonicalJsonTest` | native | U4: `AllCasesNativeTest` |
| javatype (`format.proto`) | `FormatFieldTest`, `JdkFormatFieldTest`, wire-violation tests | direct | n/a: `format.proto` stays |

Generic tests that only borrowed a folded family's type (re-pointed in U3/U4 as
listed in the plan, U5 for the rest): `fixtures-direct/.../avro/AvroInteropTest`,
`AvroApiIntegrationTest` (U3); `fixtures-direct/.../avro/AvroSchemaEvolutionTest`
(U4); `fixtures-native/.../golden/GoldenSeederTest` (U3);
`fixtures/.../golden/format/AvroTypesTest` (U3); `GoldenAssertions*`,
`JacksonResolutionTest`, `JacksonRoundTripTest`, `GraphQlJacksonParityTest`,
`fixtures-native/.../conformance/BinaryBehaviorConformanceTest` (U5).

Goldens that are not a family: `_adapters` (over `i32`, `jackson.avro.Dyn`,
`jackson.full`, `combined`, `message`), `_selftest`, `avro-schema/dyn-*`: they stay
until the types they name are re-pointed (U4 for `dyn-*`, U5 for the rest).

## 4. Name-collision inventory (KTD6 input)

One package for all folded families is safe only if message, nested-type, enum,
Avro-twin, GraphQL, and Jackson names coexist. Rules applied when drafting
`all_cases.proto` in U2 (from the prior attempt, re-verified at U2):

- Nested types take their Avro twin name by simple name per package, so nested
  names are unique across the file (`Maps.Nested`, `SnakeOneof.SnakeMessage`,
  `Annotated.Content`, `Enums.Kind`).
- `OneofCases` and `WktCases` simple names clash with the old `oneof.OneofCases`
  and `wellknown.WktCases`; `GoldenCaseRegistry` names the new two by qualified
  name until U3–U4 retire the old ones.
- Enum constants use per-message prefixes where the old families collided
  (`Flavor` alias enum keeps its own name).

If a collision cannot be resolved without renaming a behavior-bearing type, U2
splits into themed proto files (one per theme) under the same `fixture.all`
package family instead of forcing the single file.

## 5. Generator unit tests that look redundant with fixture coverage (U6 candidates)

Judged from names and the constructs the folded families now cover end to end in
all three modules. U6 deletes a candidate only when every assertion maps to a
named fixture case or golden below (R7) and the generator JaCoCo gate holds.
Anything asserting an error message, a generation failure, or a parameter/option
behavior the fixtures do not set stays (split the file instead of deleting it).

| candidate test (actual path) | fixture coverage that proves it |
| --- | --- |
| `plugin/BuilderEmissionTest.java` | builder semantics via every `*Cases` build; `AllCasesCollectionsTest` |
| `plugin/OneofEmissionTest.java`, `plugin/OneofJsonSurfaceTest.java` | `Selection`, `SnakeOneof`, `OneofWkt`, `DigitOneof`, `Happening` goldens |
| `plugin/core/EnumSourceMappingTest.java` | `all-enums` goldens; `Enums`, `Flavor` alias |
| `plugin/core/WktCodecWrapKindTest.java`, `plugin/types/WellKnownTypeFormatMatrixTest.java` | `all-wkt` goldens: `Wkts`, `RepeatedWkts`, `Dynamics` |
| `plugin/core/JsonBytesSurfaceTest.java`, `plugin/core/JsonAnySurfaceTest.java`, `plugin/core/JacksonSurfaceMappingTest.java` | `all-scalars` (bytes), `all-wkt` (Any), `all-surface` Jackson goldens |
| `plugin/core/JavaTypeRecordSurfaceTest.java`, `plugin/core/MapJavaTypeSurfaceTest.java`, `plugin/model/JavaTypeOptionTest.java`, `plugin/model/MapJavaTypeOptionTest.java` | `all-format-fields` goldens: `Formatted`, `MapFormatted`, `JdkValues`; keep option-validation cases |
| `plugin/core/RecordSourceMappingTest.java` | split by construct; only groups with `all-*` coverage go |
| `plugin/avro/AvroSchemaGeneratorTest.java`, `plugin/avro/AvroConverterSourceMappingTest.java`, `plugin/avro/AvroWrapperEquivalenceTest.java`, `plugin/avro/AvroWrapperStructureTest.java` | `all-*` Avro goldens (enum, map, oneof, WKT, recursive, logical) |

Never candidates: `core/ConstraintAnnotationEmissionTest`,
`core/NullRejectionEmissionTest` (validation stays); `graphql/*`, `model/Views*`,
`model/IdentityCasesTest`, `core/Composite*` (staying fixtures).

## 6. Floors and ledgers

- Golden pair floors are re-measured after each retirement batch (U3, U4); a floor
  is lowered only by the number of cases retired in that batch, never below the
  recorded count minus retired cases.
- Gap ledger: every `GAP(<id>)` marker is in the vendored `test_messages_proto3.proto`,
  which stays, so no marker moves.
- Not ported (stay with the family that stays, or generic): `JacksonRoundTripTest`,
  `JacksonResolutionTest`, `JacksonInvarianceTest` (they hold `Full`, the
  `jackson_full` twin of `jackson_off`); `FormatFieldTest`, `JdkFormatFieldTest`,
  validation and wire-violation tests (`format.proto`, `validation.proto`);
  `WideShapesTest`; GraphQL, gRPC, view and identity tests.
