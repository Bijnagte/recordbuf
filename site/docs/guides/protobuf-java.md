---
icon: fontawesome/brands/java
---
#:fontawesome/brands/java: Coming from protobuf-java

recordbuf replaces the protobuf-java **message classes** with Java records, and keeps the **wire format**. Existing protobuf data and existing protobuf-java peers keep working.

## What stays the same

- **The wire.** The generated codec is byte-identical to protobuf-java 4.36.2. A record's `toByteArray()` can be read by a protobuf-java message of the same schema, and the other way around. A golden-file compatibility suite checks this on every build, together with a protobuf conformance mirror.
- **The `.proto` files.** The schema is the single source of truth, as before. No change to field numbers or `package` is needed.
- **protoc.** The plugin runs next to the built-in generators, so you can adopt it one `.proto` at a time.

## What changes

| protobuf-java | recordbuf |
|---|---|
| Mutable `Builder` per message, immutable message | Immutable `record` with a nested `Builder` and `toBuilder()` |
| `getName()` accessors | Record components: `name()` |
| `hasName()` presence checks | A `@Nullable` component for `optional` and message-typed fields |
| `Timestamp`, `Duration` message classes | `java.time.Instant`, `java.time.Duration` |
| `ByteString` | `bijnagte.recordbuf.runtime.Bytes` |
| `oneof` as a case enum and getters | A sealed interface, so a `switch` is exhaustive |
| `parseFrom(bytes)` / `toByteArray()` | `fromBytes(bytes)` / `toByteArray()` |
| Unknown fields in an `UnknownFieldSet` | `unknownFields()`, kept and re-emitted on encode |
| Reflection, descriptors, `DynamicMessage` | Not generated. Records are plain Java |
| JSON via `JsonFormat` | Jackson annotations generated on the record (plus proto3 JSON through the interop converter) |

## Running both side by side

Two ways to avoid a big-bang migration:

1. **A package suffix.** Pass the plugin parameter `package_suffix=.rec` (`packageSuffix = ".rec"` in the Gradle plugin's `recordbuf` block). Records are then generated into `<java_package>.rec`, next to protobuf-java classes generated from the same `.proto` in the natural package.
2. **Keep the protobuf-java output on.** With the [Gradle plugin](../setup/gradle.md#settings), set `protobufJava = true` on the source set. With the [protobuf Gradle plugin](../setup/gradle.md#already-using-comgoogleprotobuf) or [Maven](../setup/maven.md) recipe, leave the built-in `java` output enabled instead of removing it. `recordbuf-runtime` already brings `com.google.protobuf:protobuf-java`.

## The interop converter

Opt a message in with the `protobuf_java` option, naming the Java package of the protobuf-java class:

```proto
import "recordbuf_options.proto";

message Sub {
  option (recordbuf.protobuf_java) = "com.example.pb";
  string text = 1;
}
```

recordbuf then generates a nested `Interop` on the record that converts field by field, including oneofs:

```java
SubOuterClass.Sub pb = ...;                  // protobuf-java message
Sub record = Sub.Interop.from(pb);           // to a record
SubOuterClass.Sub again = Sub.Interop.to(record);  // and back
```

Use it at the seams of a gradual migration: keep calling protobuf-java APIs at the edges and move the domain model to records one service at a time.

## Moving a codebase

1. Add the build setup ([Gradle](../setup/gradle.md) or [Maven](../setup/maven.md)) with `package_suffix=.rec` and the protobuf-java output on, as above.
2. Opt messages into the interop converter with `protobuf_java`.
3. Switch services over one at a time, converting at the boundary with `Interop`.
4. Once nothing references the protobuf-java classes, drop the suffix and the protobuf-java output (`protobufJava`, or the built-in `java` output).

See [Options](../reference/options.md) for every `recordbuf.*` option, and [Generated output](../reference/generated-output.md) for how each proto shape maps to Java.
