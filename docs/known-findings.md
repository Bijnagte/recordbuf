# Known findings not in the gap ledger

Generator findings from building the compatibility suite that are not protobuf constructs. The
[gap ledger](../fixtures/src/test/resources/golden/gap-ledger.md) cannot carry them: its rows
name constructs of the vendored `test_messages_proto3.proto` and conformance scenarios, and each
row needs a `GAP(<id>)` marker in a proto. Each finding below is a recordbuf option or converter
behaviour, so it is listed here until it is fixed.

## `json_ignored` is not enforced on read

`(recordbuf.json_ignored) = true` keeps a field out of the JSON output. The Jackson golden of
`jackson-knobs/knobs-ignored-field` shows that, and it reads back with the field cleared because
the golden does not contain it. On read the field is still bound: Jackson 3 sets the `@JsonIgnore`'d
component from the input, so a JSON object with `"secret": "x"` reads back with `secret = "x"`. The
generated `Knobs` record's `@JsonCreator` factory takes that component as a `@JsonProperty`
parameter like any other, so Jackson binds it; that is the likely cause, but it is not confirmed by a
run.
No test reads an input that carries an ignored property, so no test catches this.

The field stays on the wire either way (`JacksonKnobsTest.jsonIgnored_staysOnTheWire`).

## Avro class trust is the consumer's job

Reading an Avro record back through a generated `<Name>Avro.fromByteBuffer` fails with a
`SecurityException` ("This class is not trusted to be included in Avro schemas") until the generated
package is trusted, either with `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=<package>` or through
`ClassSecurityValidator.setGlobal`. The README's *Bindings* section does not mention it. The fixtures
set the system property in their test tasks, and the pet store sample sets the validator in code
(`AvroEventLog`).


## Validation paths differ by surface

A field violation's property path uses Java component names when wire decode, a constructor or a
`Validator` reports it (`byKind`), and JSON property names when `JsonViolations` translates a Jackson
failure (`byKind`, or the `json_name` override). The two only differ for a field with `json_name`.
A violation inside a map value decoded from the wire is reported under the map property without the
entry key (`byId.at`): the key is not known when the entry fails. JSON reports it with the key
(`byId[k].at`).

## Element-level constraints are not supported

`(recordbuf.constraints)` on a repeated or map field takes only `not_empty`, `size` and `valid`;
constraints on the elements themselves (`List<@Email String>`) fail generation. Groups and the less
common built-ins (`Digits`, `DecimalMin`/`DecimalMax`, `Negative`, `AssertTrue`/`AssertFalse`) are
not mirrored yet.

## A wide message can miss the `CodecDefaults` import

Found while building the GraphQL bridge tests. A message with more than 16 write slots (fields plus
oneof members, `CodecSourceMapping.isWide`) that has an integer scalar and nothing else that
references `CodecDefaults` generates a record that does not compile: `cannot find symbol: variable
CodecDefaults` in the encoder's `if (v.priceCents() != CodecDefaults.int64())` test. The encoder
writes `CodecDefaults` as literal text (the `@0 != CodecDefaults.@1()` template in
`CodecSourceMapping`), so the import only exists when another site registers the `TypeRefs.CODEC_DEFAULTS`
reference. A narrow message's decoder does (`String name = CodecDefaults.string()`); a wide message's
builder-based decoder does not. The existing fixtures compile, so their wide messages register it some other way; that was not
investigated. A `Pet` with an `int64`, a `uint32`, a string, and a 6-case oneof among 19 write slots
reproduced it.

## A oneof with two identity cases of one message type is ambiguous

Found while building the GraphQL bridge. When a oneof has two cases of the same generated message
type and both qualify as identity subtypes (same Java package, both files in the request; see
*Identity subtype* in `CONCEPTS.md`), the record holds the bare message for either case, so the
sealed component cannot tell which case was set. `IdentityCases` does not check for this, so the Java
output is ambiguous. The GraphQL bridge cannot resolve a union member for such a value and fails
generation with "oneof … has several cases of type …, and the case … is an identity subtype"
(`GraphQlModel`). Two cases of a message from another package are wrapped and work. The likely
fix is to treat a repeated case type as ineligible for identity in `IdentityCases`, which changes
the Java records for those oneofs on every surface.

## A message named like its own oneof does not compile

Found while building the GraphQL fixtures. A message `Choice` with a oneof `choice` generates the
record `Choice` with a nested sealed interface `Choice`, and Java rejects a nested type that has the
same name as its enclosing class. Generation succeeds and the output fails to compile. The generator
should either rename the interface or fail generation with a clear message.

## `UInt32Value` takes the `Int32Value` range in JSON Schema

`JsonSchemaGenerator` gives `google.protobuf.UInt32Value` the schema `integer` with the signed
32-bit range (`-2147483648` to `2147483647`), because the wrapper maps on the Java type
`java.lang.Integer` that both wrappers share. The protobuf JSON mapping allows a `UInt32Value` up to
`4294967295`, so the schema rejects a valid value above `2147483647`. The generator keeps this output
unchanged until the fix lands as its own change with a regression test; the fix changes the
`UInt32Value` schema in every `.schema.json` that carries one.

## Avro specific records are not reproducible byte for byte

The plugin runs Avro's `SpecificCompiler` in process and ships the `<Name>Specific`/`<Name>Avro`
source it produces. For a record with logical-type fields, the compiler emits the
`addLogicalTypeConversion` lines in hash-set order, so two runs over the same input can order those
lines differently (seen on `avrologicaltypes/LogicalFieldsAvro.java`). The code is equivalent, but
the output is not reproducible, which defeats build caching and makes diffs noisy. Scheduled with
the other findings after the WKT registry / field shape / codec refactor
(`docs/plans/2026-12-01-001-refactor-wkt-registry-field-shape-codec-plan.md`, D13).
