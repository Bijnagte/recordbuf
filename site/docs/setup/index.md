---
icon: material/tools
---
#:material-tools: Build setup

Pick the way to run recordbuf that fits your build. Each recipe gets the libraries from Maven Central, with no clone of this repository.

- [Gradle](gradle.md), Kotlin or Groovy DSL, with the recordbuf Gradle plugin. The plugin gets `protoc` and the generator from Maven Central, so it is the shortest setup. A recipe for projects that already use the protobuf Gradle plugin is on the same page.
- [Maven](maven.md), with the recordbuf Maven plugin. Like the Gradle plugin it gets `protoc` and the generator from Maven Central, with no other plugin, extension or per-OS profile. A note for projects that already use `protobuf-maven-plugin` is on the same page.
- [protoc directly](protoc.md), for scripts and other build tools. The generator is a zip from the GitHub release.
- [Command line](cli.md), to try recordbuf with no `protoc` and no build at all. It is in the same zip.

Use the Gradle plugin when you build with Gradle, and the Maven plugin when you build with Maven. Use the command line to try recordbuf, to check protos in CI with `verify`, or from a build tool with no plugin yet. Use `protoc` directly when something else already drives it.

## What every setup needs

1. **protoc** itself, ideally the managed one the build plugin downloads (the recipes pin `{{ protobuf_version }}`).
2. **The recordbuf generator.** The Gradle and Maven plugins resolve it from Maven Central (`recordbuf-generator`, the thin jar). Every other setup runs it as an executable, which protoc needs: the per-platform zip from the GitHub release, with a bundled Java runtime.
3. **The runtime libraries** on the compile classpath. See the table below.
4. **`recordbuf_options.proto`**, if your `.proto` files use `recordbuf.*` options. The Gradle plugin, the Maven plugin and the command line provide it. With `protoc` directly, put the [`recordbuf-options`](../modules/index.md#recordbuf-options) jar's content on protoc's include path.
5. **A JDK 25 to compile the generated records.** The plugin zip bundles its own Java runtime, so the generator itself needs no JDK there. The Gradle plugin runs the generator on a Java 25 toolchain, and the Maven plugin on the JDK that runs Maven (or the one you point it at).

## Which libraries do I need?

Generated code never depends on the generator. What it needs depends on the bindings enabled for it:

| Needed for | Artifact |
|---|---|
| always | `recordbuf-runtime` (brings `com.google.protobuf:protobuf-java` and `jakarta.validation:jakarta.validation-api`), and `org.jspecify:jspecify` |
| JSON surface (default on) | `recordbuf-json` (brings Jackson 3 databind and the annotations) |
| Avro bridge (default on) | `recordbuf-avro` (brings `org.apache.avro:avro`) |
| GraphQL bridge (opt-in) | `recordbuf-graphql` (brings graphql-java and `recordbuf-json`). Federated apps also add `com.apollographql.federation:federation-graphql-java-support` |
| gRPC stubs (default on for a `.proto` that declares a `service`) | `recordbuf-grpc` (brings grpc-java's `grpc-api` and `grpc-stub`), plus a grpc-java transport such as `grpc-netty-shaded` to run a server or channel |
| protobuf-java interop | protobuf-java classes generated from the same `.proto` (`protoMode = "both"` in the Gradle plugin, or keep protoc's built-in `java` output on) |

## Plugin parameters

Pass parameters as comma-separated `key=value` pairs on the plugin, for example `package_suffix=.rec,avro=off`. The Gradle plugin has a typed property for most of them instead. The full list is in [Plugin parameters](../reference/plugin-parameters.md).
