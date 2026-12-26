# Concepts

Shared domain vocabulary for this project — entities, named processes, and status
concepts with project-specific meaning. Seeded with core domain vocabulary, then
accretes as ce-compound and ce-compound-refresh process learnings; direct edits
are fine. Glossary only, not a spec or catch-all.

## The generated codec

### Codec
The serialize/deserialize logic a generated message record pairs with itself: it
reads and writes the record's fields in the wire format, and it is what the
interop harness locks to the reference runtime by byte- and semantic-equality.
A codec has no opinion on *what data is not modelled* — that is the carrier's job.

### Wide message
A message whose field and oneof slots exceed the chunking threshold. Its generated encode, size and decode bodies are split into bounded parts so HotSpot can compile them; decode accumulates into the record's builder instead of locals. Narrow messages keep the single-method forms.

### Unknown-field carrier
The per-record holder for fields a decode saw on the wire that the record's
schema does not model: the field number, its on-wire shape, and the raw value
bytes, captured so they survive an encode without silent loss. The carrier is
always present on a record and free in the common case (no un-modeled fields),
and on encode it is re-emitted so a record read through an older schema survives
a round-trip byte-for-byte. A file's `carrier_java_annotation` option annotates
this component together with the record's other synthetic components (the oneof
holders and `jsonExtras`). *Avoid:* unknown field set (the carrier is the
recordbuf-side equivalent of a runtime's unknown-field set).

### Wire-honest capture
The rule that an un-modeled field is stored as its exact on-wire bytes read by
its wire shape — never by a guessed proto type — and inspected the same way, so
a wrong-shape read fails loudly rather than silently coercing. It is what keeps
the carrier a faithful copy of the wire instead of a typed guess about it.

### Structural twin
The Avro bridge's contract that its output is a structural twin of the generated
record: every message and enum reachable from the bridged root gets a schema /
specific-record / converter triple, each field shape maps to an exact Avro
representation (maps to Avro maps or key/value pair records, oneofs to unions,
nested messages to nested records, repeated to arrays, enums to strings,
`uint64` to a bit-exact `long`), and the record's unknown-field carrier is an
array of entry records the converter fills in both directions, so unknown fields
survive an Avro round trip. Every singular message field and every proto3
`optional` scalar or enum is a `null`-first union, so an unset one is the null
branch and reads back unset. *Avoid:* opaque envelope wrapper for *structural* shapes — the twin maps everything it represents structurally; the envelope is not how the twin expresses its own shapes (see Opaque envelope for the one field-level return).

### Avro record wrapper
The Avro bridge's default specific record: a generated class, named exactly as the schema names the record, that wraps a recordbuf record and writes and reads it directly on Avro's encoder and decoder, with no intermediate copy. Avro's `SpecificData` and Kafka serdes load it by schema name. Its opt-in alternative is *native mode*: Avro `SpecificCompiler` classes plus converters, which claim the same names, so a file is generated in one mode or the other. *Avoid:* "twin" for the wrapper (the twin is the schema contract both modes satisfy); "adapter".

### Decode scope
The bound on one binary decode of a generated codec: a scoped value holds the current nesting depth and a byte budget that every level of the top-level decode shares. A nested decode checks the depth and charges its input's bytes before it runs, so a hostile payload is rejected as an invalid protocol buffer instead of overflowing the stack or allocating without bound. Callers change the bounds by rebinding the runtime's decode limits for the call. *Avoid:* recursion limit (protobuf-java's per-stream limit, which a stream opened per nested level never reaches).
### Identity subtype
The oneof case whose member type is itself the sealed interface's subtype rather than a `<Member>Value` wrapper record: the case type declares `implements <Iface>`, the interface's `permits` clause names it, and no wrapper is generated for the case. Eligible only when the member is a generated message or enum, the oneof's file and the member's file are both in this protoc invocation's `file_to_generate`, the member's Java package equals the sealed interface's package, the member is not the message declaring the oneof (a class cannot implement its own member type), and no other case of the oneof has the same type (the value alone would not say which case is set). One type may be an identity subtype of several oneofs at once. Every emitter evaluates the same per-(oneof, case) predicate, so the case type's `implements` clause and the interface's `permits` clause always agree, even when generation is split across invocations. The sealed interface stays a bare marker: identity members are read as-is, wrapper members by unwrapping them — every wrapper implements one runtime unwrap interface typed by the member's concrete type. *Avoid:* "the oneof's value type" (the wrapper *holds* the member's value; an identity subtype *is* the value).

## Proto model

### Field shape
What one value of a proto field is, as the generator sees it: a scalar, an enum, a generated message, a
well-known type, or a map. Whether a field is optional, required or repeated is a separate label, so a
repeated field has the shape of one element, and a map is never repeated. A map's key and value are
shapes too: a key is always a scalar, and a value is any shape but a map. A well-known type is its own
shape rather than a message with an extra flag, so a writer that handles a nested message cannot treat a
well-known type as one by forgetting a check. *Avoid:* "field kind" (the retired name, under which a
well-known type was a message).

### View
A message that other messages compose by flattening, declared with `(recordbuf.view)` or inferred from a
flatten in the same run. It gets a generated *view interface* (`<Message>View` by default), which its own
record and every composite that requires it implement. A composite that flattens a view exposes the view's
fields as flat accessors while still holding the view as one component, and `to<View>()` returns that
component. The nesting stays real on the protobuf wire and in Avro. An id view identifies an entity, and it
may have several fields (a composite key). *Avoid:* facet, mixin, embedded message.

### Composite
A message that flattens one or more view fields. Its record implements the view interface of each view field
marked `not_null`, and its Jackson JSON and GraphQL type are flat. A flattened view is null when absent,
unless the field is `not_null`.

## Documentation

### Docs snippet
A committed, annotated copy of a generated file that the docs site embeds via the Snippets
extension. Unlike the generated reference — which the sample build regenerates and the repo does
not commit — the docs snippet is committed and carries in-code annotation markers that the theme
renders as numbered callouts. A drift check keeps it in step with the generator, so the docs
cannot silently embed stale code.

### Drift check
A build-time check in the sample build that regenerates the code, strips the annotation markers
from the committed docs snippet, and compares the result against the generator's fresh output.
A mismatch fails the build, which is what keeps the docs' examples from drifting away from what
the generator actually emits.

## Format fields

### Format field
A `string` field (singular, repeated, or a oneof member) opted into the `recordbuf.java_type` field option: the generated record holds the named Java type (e.g. `java.util.UUID`) as a component (nullable when singular, a non-null `List<T>` when repeated), while every serialization surface — wire, proto3 JSON, Jackson, Avro — carries the plain string form, converted through the type's format. The wire shape does not change: the option changes the record's component type and the conversion the codecs perform around it, never the bytes. Absent ⇔ `null`; a present-but-unparseable value fails the decode. *Avoid:* "typed field" (implies the wire holds the type; only the record does).

### Format
The bidirectional String⇄T converter for one Java type — `parse(String) → T` on the way in, `format(T) → String` on the way out — registered in the format registry. Built-ins cover `UUID`, `URI`, the common JDK number, text, locale, zone and `java.time` types, and any `enum` (by constant name); every one parses strictly and never falls back to a default. Any other type (a ULID, for example) is a user-registered format, a one-line registration. It is the runtime counterpart of a format field: the field names the type, the format does the converting. *Avoid:* confusing with golden *formats* (the five adapters a golden is stored in — protobuf binary, proto3 JSON, Jackson, Avro binary, Avro JSON); those are storage/verification surfaces, not converters.

### Format registry
The runtime registry mapping a Java type to its format. Generated codecs name the type (a `Class` literal) and delegate parse/format to it rather than carrying conversion logic; a lookup for a type with no registered format (and that is not an enum) is a loud failure. Built-in formats are pre-registered (a provider on the classpath overrides one), and user code registers a format for any other type before the first record that holds it is encoded or decoded. Lives in the runtime module.


## Well-known types

### Native WKT mapping
The generator's rule that a `google.protobuf.*` well-known type is generated as a
*native* Java type rather than an opaque nested record — `Timestamp` → `Instant`,
`Duration` → `Duration`, the scalar wrappers → boxed primitives, `BytesValue`,
`FieldMask` and `Empty` → runtime holder types. A runtime helper surface bridges
each native type to and from the WKT wire shape so the record stays
wire-compatible with a protoc reference. A WKT with no canonical native encoding
(see Dynamic WKT) is never emitted as an opaque nested record: it is a Jackson
node on a file with the Jackson surface, and generation fails loudly otherwise. The generator
lists every well-known type once, with its native type and wire framing. A singular field of one
is presence-tracked: null when absent, its zero value when present but empty. Each format
decides how it renders one, and a per-format table records which formats generate and which fail
loudly.

### Dynamic WKT
The `google.protobuf` WKT family that carries arbitrary, unstructured values — `Struct`, `Value`, `ListValue`, `Any`, `NullValue` — as opposed to the natively-mapped family. On a file with the Jackson surface (on by default) the record holds the value as a Jackson tree node (an object for `Struct`, any value for `Value`, an array for `ListValue`, and for `Any` a node carrying its type URL and value) and the wire Codec bridges to and from the standard embedded WKT wire shape; a file that opts out of the Jackson surface fails generation loudly. `NullValue` is not supported either way. *Avoid:* "JSON WKT" (the family is JSON-native in *shape* but the term is "dynamic" because its values are unstructured).

## Interop adapters

### Format bridge
A generator extension that adds one non-protobuf binding of the generated records, such as Avro, GraphQL, JSON Schema or gRPC stubs, alongside the record and codec output without changing them. Each bridge decides per file whether it runs: a file option wins, then the bridge's plugin flag, then the bridge's own built-in default. A disabled bridge emits nothing, exactly as an absent one would. *Avoid:* "plugin" (the protoc plugin is the whole generator; a bridge is one binding inside it).

### Avro converter
The per-message converter class that bridges a recordbuf record to and from its
generated Apache Avro specific record, mapping each record field field by field.
A converter is generated for each message record in a file the Avro bridge
covers. It pairs the WKT-Avro bridge surface (converting protobuf WKTs to/from Avro
types) with field-level record↔Avro mapping, enabling Avro-native consumers to use
message data produced by the recordbuf plugin without a protobuf dependency.

### Opaque envelope
The Avro-twin representation for a field the structural twin cannot map — an opaque wrapper instead of a structural type. It is one shared envelope record of a format, a content type and a payload: a dynamic WKT field on a file with both the Jackson surface and the Avro bridge on rides it (the format is JSON, the content type is the WKT name or an `Any`'s type URL, the payload is the node's JSON text), so the twin degrades those fields rather than dropping them or failing the file.

## Jackson JSON surface

### Oneof discriminator
The flat JSON property that records which member of a flattened oneof is set. A oneof's members render as top-level properties under their own JSON names; this single added property names which of them is present. It defaults to the oneof's own name and can be overridden per oneof, and an unset oneof contributes neither the discriminator nor a member.

### Inline member
A message member of a oneof whose fields are beside the discriminator in JSON, not under a property of their own. The oneof opts in; the other style is *nested*, although the discriminator is flat in both. The discriminator alone says that an inline member is set, so it is needed to read one, and a field that only another member has is an unknown property. Only Jackson JSON and JSON Schema know the difference. *Avoid:* flattened (that is for views, and changes Java and GraphQL too).

## GraphQL surface

### Sealed message
A message that is a sealed interface in Java, by the option that names one of its oneofs. It permits one *variant* per member of that oneof and one for no known member. Only Java knows it: the wire, Avro and GraphQL are those of the message without the option, and its JSON has inline members.

### Variant
A record of a sealed message. It has the message's own fields, and holds its member as one value whose fields it exposes as its own. The variant for no known member (`Other…`) stands both for a oneof that is not set and for a member of a newer schema, which protobuf cannot tell apart. *Avoid:* subtype (that is for the cases of a oneof).

### Relationship
A proto-declared reference from an id field (singular or repeated) to another message, declared with `(recordbuf.ref)`. It is identified by the target's key field: its `(recordbuf.entity)` key when it has one, otherwise `id`, unless the `key` member names another. The id field and the key must have the same Java type. It is model metadata validated at generation whether or not a bridge reads it; the GraphQL bridge is its first reader. *Avoid:* "foreign key" (nothing enforces referential integrity; a stale id is legal data).

### Edge
The GraphQL field a relationship adds next to its raw id field: to-one for a singular id, to-many for a repeated one. It resolves through a DataLoader the app registers per referenced type, under the referenced record's class name (or `<class name>#<key>` when the relationship names a non-default key), and an id the loader does not return resolves to null with a GraphQL error. An edge to a stub entity resolves to a key-only record built from the id, with no loader call.

### Entity key
The `(recordbuf.entity)` key of a message: the singular scalar field that makes the message an Apollo Federation v2 entity, emitted as `@key(fields: ...)`. `_entities` lookups answer through the same DataLoader that edges use. A relationship does not need an entity key, and an entity key does not need a relationship. *Avoid:* "primary key" (nothing is stored or indexed under it; it names the field a federated router looks an entity up by).

### Stub entity
An entity owned by another subgraph, declared as a non-resolvable `(recordbuf.entity)` on a proto message in this service's own package that holds only its key field. The generator never synthesizes one. The schema marks it `resolvable: false`, the wiring never loads it, and an edge to it resolves to a key-only record built from the id. *Avoid:* "external entity" (the stub is local code standing in for a remote entity, and this service never resolves it).

### Message usage
Whether clients send a message, receive it, or both: the `(recordbuf.usage)` option, undeclared by default. It decides which GraphQL types and JSON Schema definitions the message gets. It says nothing about the record, which is the same class in every use. *Avoid:* "direction" for the option (an output or input *definition* has a direction).

### Input root
A message that is an input of a schema format (GraphQL or JSON Schema), because its usage is declared as input or both, or because it is the request type of an rpc in a `service` of a generated file (a well-known request type is skipped). Its closure is the root and every message it reaches through message fields, map values and oneof members, not following well-known types; each message in the closure gets an input named `<Name>Input`. The closure is computed once per run and format, from the files that have the format on. For JSON Schema it also follows the required views a message flattens. GraphQL needs every message in it to be generated in the same run. The record stays the input: an argument or body is read into the record itself, so there is no separate input class. *Avoid:* "DTO" or "input message" (the message is still the record; a root only decides which schema types exist).

### Output and input definition
The two JSON Schema definitions a message can have. The output definition, `Pet`, is the JSON its record writes. The input definition, `PetInput`, is the JSON a client sends: the same properties and limits, but a property with a default and a oneof's discriminator may be left out, and an unset field may be `null`. *Avoid:* "strict and lenient schema" (they describe different JSON, not one JSON at two levels of care).

## Validation

### Field violation
A field-level failure reported as a Jakarta Bean Validation constraint violation: a null where the
record has no absent state, a missing `not_null` field, an unparseable value, or a JSON value of the
wrong type. Generated constructors, wire decode and the JSON surface all throw it as one
constraint-violation exception, the type a Bean Validation result uses, so one handler serves both.
*Avoid:* validation error (a validator finds those; recordbuf
only reports what it can see while building or decoding a record). A protocol error (truncated or
hostile bytes) is not a field violation.

### Strict component
A record component with no absent state: a plain proto3 `string` or `bytes` (not `optional`, not a
format field). A null reaching it from code is a field violation; a JSON null becomes the proto3
default first, as the proto3 JSON mapping requires.

### Required field
A singular field carrying the `not_null` constraint. Null is a field violation on every path, and its
builder and decode start it absent instead of at a default, so a missing value is reported rather than
filled in. A plain proto3 scalar's absence is invisible on the wire, so there it is never flagged.

### Presence
Whether a field tells "not set" apart from its default. A field that tracks presence has a nullable
component; one that does not is never null and starts at its default. In proto3 the `optional` keyword
turns it on for a scalar or enum, in proto2 every singular field has it, and in an edition a feature
setting decides, on by default. *Avoid:* optional (a proto keyword that means different things in
proto2 and proto3).

### Declared default
The value a proto2 or editions schema names for a field that is not set (`[default = 3]`). It is never on
the wire and does not replace the null of the component: a separate accessor returns it. *Avoid:* default
value, which also means the zero value every type has.

### Unrecognized number
An enum number on the wire that the schema's enum has no constant for. The field reads as its default (or
null when it tracks presence) and the number stays with the record, to be written back until the field gets
a value. Each enum field has an accessor that returns it. *Avoid:* unknown enum (the enum is known; the
number is not).

### Unknown
Anything a record received that its schema does not know: an unrecognized enum number or name, a oneof member that JSON names, a JSON property, or a protobuf field. A record keeps all of them and one check lists or rejects them. A service that passes messages on lets them through; the service that owns the schema rejects them. *Avoid:* "invalid field" (a newer schema may know it).

### Violation collector
The bounded accumulator generated code reports field violations into: created on the first violation
(valid input allocates nothing), capped at a fixed number of reported violations with the rest only counted, and
thrown once at the end of a construction or decode. *Avoid:* error list.

## Compatibility testing

### Golden
A committed copy of one case's record in one format, stored per family and case in the fixtures' golden resources. The five formats are protobuf binary, proto3 JSON through the generated interop converter, Jackson JSON, Avro binary and canonical Avro JSON. A golden is seeded once from the library that produced it, then frozen: the seeder writes only missing goldens and the suite never rewrites one, so it changes only by a reviewed hand edit. Jackson goldens have no independent source and need review when seeded. JSON goldens compare after both sides are normalized to pretty-printed tree text, so member order counts and whitespace does not. Binary goldens compare byte-for-byte. *Avoid:* "snapshot" (implies the test may regenerate it).

### Expected-after-trip record
The record that a golden must deserialize to when its format loses information by design. Examples as built: a retained unknown JSON property, under Jackson; the unknown-field carrier under proto3 JSON; a timestamp cut to Avro's microseconds. A case declares one per lossy format, which keeps the reverse equality assertion strict. Where a case declares none, the reverse check compares with the built record.

### Gap ledger
The tracked list of constructs and conformance scenarios that recordbuf does not satisfy yet, with the reason for each, kept next to the goldens. A construct row has a gap marker in a vendored proto: the construct is commented out there when it breaks generation, or left active with the marker above it when it generates but is wrong in one format (a marker-only gap). A conformance-only row has no marker and is named by a gap row of the conformance manifest. Gaps close one at a time: uncomment or fix, seed the goldens, and remove the row and its marker in the same change. A commented-out field still round-trips on the wire through the unknown-field carrier, so the ledger is what keeps such a gap visible.

### Conformance mirror
The official protobuf conformance suite's proto3 scenarios at the pinned protobuf release, reproduced as Java tests rather than run by Google's C++ runner. Each scenario group is listed in the conformance manifest as covered, a gap, or not applicable. A binary scenario decodes with recordbuf and compares with protobuf-java. A JSON scenario runs protobuf-java's JSON parser into the protobuf-java message, then through the generated interop converter and back. A group that tests only that parser's own rejection is not applicable, because that behaviour belongs to Google.
