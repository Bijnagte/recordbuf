<p align="center">
  <img src="site/docs/assets/logo-wordmark.svg" alt="recordbuf" height="72">
</p>

# recordbuf

[![Maven Central](https://img.shields.io/maven-central/v/io.github.bijnagte.recordbuf/recordbuf-runtime?label=Maven%20Central&color=009688)](https://central.sonatype.com/artifact/io.github.bijnagte.recordbuf/recordbuf-runtime)
[![build](https://github.com/Bijnagte/recordbuf/actions/workflows/build.yml/badge.svg)](https://github.com/Bijnagte/recordbuf/actions/workflows/build.yml)
[![GitHub release](https://img.shields.io/github/v/release/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/releases)
[![License: MIT](https://img.shields.io/github/license/Bijnagte/recordbuf?color=009688)](LICENSE)

> A `protoc` plugin that turns `.proto` files into idiomatic Java records that act as
> your domain model, with deterministic, generated bindings to the protobuf wire format,
> protobuf-java, Avro, JSON, GraphQL, and JSON Schema, so there is no hand-written adapter left to drift.

`recordbuf` builds **`protoc-gen-recordbuf`**, a [protoc plugin](https://protobuf.dev/develop/plugins/)
written in Java. Point `protoc` at it with `--recordbuf_out=…`. For every message and enum
it emits a Java `record` / `enum` that carries:

- its own protobuf **codec**, byte-compatible with protobuf-java,
- an **unknown-field carrier**, so fields from a newer schema survive a decode → encode round-trip,
- a **builder**, **sealed-interface oneofs**, and **native well-known types** (`Instant`, `Duration`, …),
- opt-in **[views](https://bijnagte.github.io/recordbuf/reference/options/#views)**: a message can
  flatten other messages, so its record exposes their fields and implements a generated interface
  for each view it requires, while the protobuf wire keeps them nested,
- optional bindings: **Jackson JSON** annotations, an **Avro** record wrapper (a specific record
  that reads and writes the record directly), a **protobuf-java interop** converter, an opt-in
  **GraphQL** schema and wiring, and an opt-in **JSON Schema** file.

The `.proto` is the single source of truth.

**Documentation: <https://bijnagte.github.io/recordbuf/>**

## Install

Latest release and coordinates are always current on the [install page](https://bijnagte.github.io/recordbuf/install/). In short:

```kotlin
dependencies {
    implementation(platform("io.github.bijnagte.recordbuf:recordbuf-bom:<version>"))  // one version for every recordbuf jar and its shared libraries
    implementation("io.github.bijnagte.recordbuf:recordbuf-runtime")
    implementation("io.github.bijnagte.recordbuf:recordbuf-json")   // JSON surface, on by default
    implementation("io.github.bijnagte.recordbuf:recordbuf-avro")   // Avro bridge, on by default
}
```

The `recordbuf-bom` platform aligns the versions of the recordbuf modules and of the third-party libraries they share (protobuf-java, Jackson, Avro, graphql-java, and others), so you declare each jar without a version. Without it, pin every recordbuf module to the same version yourself.

With Gradle, the recordbuf plugin generates the records and gets `protoc` and the generator from Maven Central. It is on Maven Central, not yet on the Gradle Plugin Portal, so add `mavenCentral()` to the `pluginManagement` repositories in `settings.gradle.kts`:

```kotlin
plugins {
    java
    id("io.github.bijnagte.recordbuf") version "<version>"
}
```

With Maven, the recordbuf Maven plugin does the same: add `io.github.bijnagte.recordbuf:recordbuf-maven-plugin` with its `generate` goal to `<build><plugins>`, and it resolves `protoc` and the generator from Maven Central, with no other plugin, extension or per-OS profile.

For `protoc` and the command line, the generator is a per-platform zip with a bundled Java runtime from the [GitHub releases](https://github.com/Bijnagte/recordbuf/releases) (Linux, macOS and Windows). Copy-paste setups for [Gradle](https://bijnagte.github.io/recordbuf/setup/gradle/), [Maven](https://bijnagte.github.io/recordbuf/setup/maven/) and [`protoc` directly](https://bijnagte.github.io/recordbuf/setup/protoc/) are in the docs.

### Try it from the command line

The platform zip is also a command line tool with its own `protoc`, so you can try recordbuf with no toolchain:

```bash
bin/protoc-gen-recordbuf generate path/to/protos --out src/main/java   # same files as protoc --recordbuf_out
bin/protoc-gen-recordbuf verify path/to/protos                         # validate through generation, write nothing
```

See [Command line](https://bijnagte.github.io/recordbuf/setup/cli/) for options, which `protoc` is used and exit codes.

## Example

```proto
message Sub {
  string text = 1;
}
```

```java
Sub s = Sub.builder().text("hi").build();

byte[] wire = s.toByteArray();            // protobuf wire format
Sub back = Sub.fromBytes(wire);           // unknown fields kept in back.unknownFields()

String json = new ObjectMapper().writeValueAsString(s);   // Jackson surface (default on)
SubAvro avro = SubAvro.of(s);                             // Avro bridge (default on): a wrapper
Sub fromAvro = avro.record();
```

## Learn more

| | |
|---|---|
| [Tutorial](https://bijnagte.github.io/recordbuf/tutorial/) | A `.proto` to a verified round trip in ten minutes |
| [Build setup](https://bijnagte.github.io/recordbuf/setup/) | Gradle, Maven and `protoc` recipes using the released artifacts |
| [Modules](https://bijnagte.github.io/recordbuf/modules/) | Which artifact you need, with coordinates and Javadoc |
| [Reference](https://bijnagte.github.io/recordbuf/reference/generated-output/) | Generated output, plugin parameters, options (views included), bindings, GraphQL, decode limits |
| [Pet store samples](https://bijnagte.github.io/recordbuf/guides/petstore/) | One set of records over REST, gRPC, GraphQL and Avro, in Spring Boot, Netflix DGS, Micronaut and Quarkus |
| [Coming from protobuf-java](https://bijnagte.github.io/recordbuf/guides/protobuf-java/) | What changes, what stays, and the interop converter |

Why recordbuf exists and for whom is in [STRATEGY.md](./STRATEGY.md). The project vocabulary (codec, unknown-field carrier, Avro record wrapper, ...) is in [CONCEPTS.md](./CONCEPTS.md).

## Contributing

Bug reports and pull requests are welcome. [CONTRIBUTING.md](./CONTRIBUTING.md) explains how to build and test recordbuf and how the code is laid out. Report a vulnerability [privately](./SECURITY.md), not in an issue.

## License

MIT. See [LICENSE](./LICENSE).
