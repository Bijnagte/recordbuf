---
icon: fontawesome/brands/java
---
#:fontawesome/brands/java: Coming from protobuf-java

recordbuf replaces the protobuf-java **message classes** with Java records, and keeps the **wire format**. Existing protobuf data and existing protobuf-java peers keep working.

## What stays the same

- **The wire.** The generated codec is byte-identical to protobuf-java {{ protobuf_version }}. A record's `toByteArray()` can be read by a protobuf-java message of the same schema, and the other way around. A golden-file compatibility suite checks this on every build, together with a protobuf conformance mirror.
- **The `.proto` files.** The schema is the single source of truth, as before. No change to field numbers or `package` is needed.
- **protoc.** The plugin runs next to the built-in generators, so you can adopt it one `.proto` at a time.

## What changes

| protobuf-java | recordbuf |
|---|---|
| Mutable `Builder` per message, immutable message | Immutable `record` with a nested `Builder` and `toBuilder()` |
| `getName()` accessors | Record components: `name()` |
| `hasName()` presence checks | A `@Nullable` component for `optional` and message-typed fields |
| `getKind()` is the zero constant when unset, `UNRECOGNIZED` for a number the enum lacks | `kind()` is the zero constant in both cases; `kindUnrecognized()` has the unknown number |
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
2. **Generate both surfaces.** Set `protoMode = "both"` on the source set (Gradle), `<protoMode>both</protoMode>` (Maven), or `--proto-mode both` (CLI). The same run then writes records, the codec, protobuf-java classes and the `Interop` converter for every message. `recordbuf-runtime` already brings `com.google.protobuf:protobuf-java`.

## The interop converter

`proto_mode=native` and `proto_mode=both` generate a nested `Interop` on every record that converts field by field, including oneofs:

```java
SubOuterClass.Sub pb = ...;                  // protobuf-java message
Sub record = Sub.Interop.from(pb);           // to a record
SubOuterClass.Sub again = Sub.Interop.to(record);  // and back
```

Use it at the seams of a gradual migration: keep calling protobuf-java APIs at the edges and move the domain model to records one service at a time.

## protobuf-java versions

recordbuf is built with protobuf-java 4 and brings it in. The libraries and the generated records also
run on protobuf-java 3.25, for a platform that pins it: every change is tested on 3.25.8. See
[Library versions](../modules/index.md#library-versions) for Avro and gRPC, and for checking a version
of your own.

With `proto_mode=native` or `both`, protoc writes the protobuf-java classes, and those need a runtime at
least as new as the protoc that wrote them. On 3.25, run that protoc too:

=== "Gradle (Kotlin)"

    ```kotlin
    recordbuf {
        protocVersion = "3.25.8"
    }
    ```

=== "Maven"

    ```xml
    <protocVersion>3.25.8</protocVersion>
    ```

The generator itself needs protobuf-java 4. If your Gradle build forces 3.25 on every configuration, leave
out the recordbuf ones, or generation fails with a missing `com/google/protobuf/GeneratedFile`:

```kotlin
configurations.matching { !it.name.startsWith("recordbuf") }.configureEach {
    resolutionStrategy.force("com.google.protobuf:protobuf-java:3.25.8")
}
```

## Moving a codebase

1. Add the build setup ([Gradle](../setup/gradle.md) or [Maven](../setup/maven.md)) with `protoMode = "both"` (which defaults the package suffix to `.rec`), as above.
2. Switch services over one at a time, converting at the boundary with `Interop`.
3. Once nothing references the protobuf-java classes, switch to `protoMode = "direct"` and drop the suffix.

See [Options](../reference/options.md) for every `recordbuf.*` option, and [Generated output](../reference/generated-output.md) for how each proto shape maps to Java.
