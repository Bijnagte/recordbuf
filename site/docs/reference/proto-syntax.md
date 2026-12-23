---
icon: material/file-cog-outline
---
#:material-file-cog-outline: Syntax and editions

recordbuf generates code for `syntax = "proto3"` and for editions 2023, 2024 and 2026. Files of different
syntaxes can import each other, and each record follows the settings of its own file. A `proto2` file can be
imported, but not generated yet.

## Editions track presence by default

In an edition, a singular field tells "not set" from its default unless the file says otherwise. Its
component is then nullable, as a proto3 `optional` field is:

| In the `.proto` | Component | Not sent | Sent as 0 |
|---|---|---|---|
| proto3 `int32 count = 1;` | `int count` | `0` | `0` |
| proto3 `optional int32 count = 1;` | `@Nullable Integer count` | `null` | `0` |
| edition `int32 count = 1;` | `@Nullable Integer count` | `null` | `0` |

**One line gives an editions file proto3-style records:**

```proto
edition = "2024";

option features.field_presence = IMPLICIT;
```

A single field can turn it back on with `[features.field_presence = EXPLICIT]`. A proto3 file converted this
way generates the same records as before.

## Settings

| Feature | Supported values |
|---|---|
| `field_presence` | `EXPLICIT`, `IMPLICIT` |
| `repeated_field_encoding` | `PACKED`, `EXPANDED`; both forms are read, whatever the schema says |
| `enum_type` | `OPEN` |
| `message_encoding` | `LENGTH_PREFIXED` |
| `utf8_validation` | `VERIFY`; with `NONE`, recordbuf still rejects invalid UTF-8, because a Java `String` cannot hold it |
| `json_format`, `enforce_naming_style`, `default_symbol_visibility` | any; `protoc` enforces them, and they do not change the records |
| `(pb.java).nest_in_file_class` | any; it decides where `Interop` finds the protobuf-java class |

A field that is required (`LEGACY_REQUIRED`), declares a `default`, has a `CLOSED` enum or uses the
`DELIMITED` encoding fails generation for now, with an error that names it.

A message can declare extensions. They have no Java API: their data stays in `unknownFields()` and is
written back.

## protobuf-java

Records of editions files run on every protobuf-java version recordbuf supports. `Interop`
(`proto_mode=both` or `native`) and the descriptors that gRPC reflection serves need the version that knows
the edition, because they use protobuf-java's own classes for the file.
