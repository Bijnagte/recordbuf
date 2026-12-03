# Build setup

Pick the recipe for your build tool. Each one gets the libraries from Maven Central and the plugin from the GitHub release, with no clone of this repository, and was run against release `{{ maven_version }}`.

- [Gradle](gradle.md), Kotlin or Groovy DSL, with the protobuf Gradle plugin.
- [Maven](maven.md), with `protobuf-maven-plugin`.
- [protoc directly](protoc.md), for scripts and other build tools.
- [Command line](cli.md), to try recordbuf with no `protoc` and no build at all.

## What every setup needs

1. **protoc** itself, ideally the managed one the build plugin downloads (the recipes pin `4.36.2`).
2. **The recordbuf plugin**, run by protoc as an executable: the per-platform zip from the GitHub release (not on Maven Central).
3. **The runtime libraries** on the compile classpath. See the table below.
4. **Optionally `recordbuf_options.proto`** on protoc's include path, if your `.proto` files use `recordbuf.*` options. The [`recordbuf-options`](../modules/index.md#recordbuf-options) jar contains it.
5. **A JDK 25 to compile the generated records.** The plugin zip bundles its own Java runtime, so the plugin itself needs no JDK.

## Which libraries do I need?

Generated code never depends on the generator. What it needs depends on the bindings enabled for it:

| Needed for | Artifact |
|---|---|
| always | `recordbuf-runtime` (brings `com.google.protobuf:protobuf-java` and `jakarta.validation:jakarta.validation-api`), and `org.jspecify:jspecify` |
| JSON surface (default on) | `recordbuf-json` (brings Jackson 3 databind and the annotations) |
| Avro bridge (default on) | `recordbuf-avro` (brings `org.apache.avro:avro`) |
| GraphQL bridge (opt-in) | `recordbuf-graphql` (brings graphql-java and `recordbuf-json`). Federated apps also add `com.apollographql.federation:federation-graphql-java-support` |
| `protobuf_java` interop | protobuf-java classes generated from the same `.proto` (keep the protobuf-java built-in output on) |

## Plugin parameters

Pass parameters as comma-separated `key=value` pairs on the plugin, for example `package_suffix=.rec,avro=off`. The full list is in [Plugin parameters](../reference/plugin-parameters.md).
