---
icon: material/file-cog-outline
---
#:material-file-cog-outline: Syntax and editions

recordbuf generates code for `syntax = "proto2"`, `syntax = "proto3"` and editions 2023, 2024 and 2026.
Files of different syntaxes can import each other, and each record follows the settings of its own file.

## Editions track presence by default

In an edition, a singular field tells "not set" from its default unless the file says otherwise. Its
component is then nullable, as a proto3 `optional` field is:

| In the `.proto` | Component | Not sent | Sent as 0 |
|---|---|---|---|
| proto3 `int32 count = 1;` | `int count` | `0` | `0` |
| proto3 or proto2 `optional int32 count = 1;` | `@Nullable Integer count` | `null` | `0` |
| edition `int32 count = 1;` | `@Nullable Integer count` | `null` | `0` |

**One line gives an editions file proto3-style records:**

```proto
edition = "2024";

option features.field_presence = IMPLICIT;
```

A single field can turn it back on with `[features.field_presence = EXPLICIT]`. A proto3 file converted this
way generates the same records as before.

## proto2

A proto2 file is an editions file with other defaults, and everything on this page applies to it:

- Every singular field tracks presence. `required` fields and `[default = …]` work as described below.
- Enums are [closed](#closed-enums), also those from a proto3 file.
- Repeated numbers are written unpacked unless the field says `[packed = true]`.
- `optional group Result = 1 { … }` declares a message `Result` and a field `result`.

## Settings

| Feature | Supported values |
|---|---|
| `field_presence` | `EXPLICIT`, `IMPLICIT`, [`LEGACY_REQUIRED`](#required-fields) |
| `repeated_field_encoding` | `PACKED`, `EXPANDED`; both forms are read, whatever the schema says |
| `enum_type` | `OPEN`, [`CLOSED`](#closed-enums) |
| `message_encoding` | `LENGTH_PREFIXED`, `DELIMITED`; the record looks the same for both |
| `utf8_validation` | `VERIFY`; with `NONE`, recordbuf still rejects invalid UTF-8, because a Java `String` cannot hold it. proto2 strings are the same, and `Interop.from` rejects them too |
| `json_format`, `enforce_naming_style`, `default_symbol_visibility` | any; `protoc` enforces them, and they do not change the records |
| `(pb.java).nest_in_file_class` | any; it decides where `Interop` finds the protobuf-java class |

A message can declare extensions, `MessageSet` included. They have no Java API: their data stays in
`unknownFields()` and is written back.

## Declared defaults

`int32 retries = 1 [default = 3];` says what a missing field means. The record still tells you that it was
missing, and offers the default through an accessor of its own:

```java
config.retries();           // null when it was not sent
config.retriesOrDefault();  // 3 when it was not sent
```

Writing the record does not send the default. A oneof member and the fields of a flattened view have the
accessor too. It ends in an underscore when a field has its name. The default is also in
`@JsonProperty(defaultValue = "3")`, which Jackson itself does not apply, and in the
[JSON Schema](json-schema.md).

The Avro schema does not have it: there the field's `default` is `null`. An Avro reader fills a default in
when old data lacks the field, and the record could then no longer tell that the value was never sent.

## Required fields

A required field is a [`not_null`](options.md#validation) one: its component is never null, and building or
decoding a message without it throws a `RecordViolationException` that names every missing field.

## Closed enums

A number that a closed enum does not have is no value of the field. When a message has a known value and
such a number, the field keeps the known value, where an open enum follows the last of the two. The number
is kept and written back in both cases, and the field's
[`Unrecognized` accessor](../features/evolution.md#enum-values-the-reader-does-not-know) reports it.

Whether an enum is closed can depend on the field that uses it, as in protobuf-java. An enum without a
constant for 0 is null until it is set.

A map of a closed enum differs from protobuf-java, which leaves out a key whose number is unknown: the record
has the key with the zero constant, and reports the number.

## protobuf-java

Records of all syntaxes run on every protobuf-java version recordbuf supports, and `Interop`
(`proto_mode=both` or `native`) of proto2 and proto3 files does too. For editions files, `Interop` and the
descriptors that gRPC reflection serves need a protobuf-java that knows the edition.
