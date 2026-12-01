# Modules

The libraries are published to Maven Central under `{{ group }}`, co-versioned: they always share one version number. The latest is **`{{ maven_version }}`**.

Generated code never depends on the generator. Your application needs only the libraries its enabled bindings use.

| Artifact | Needed when | Javadoc |
|---|---|---|
| [`recordbuf-runtime`](runtime.md) | always | [API]({{ javadoc("recordbuf-runtime") }}) |
| [`recordbuf-json`](json.md) | the Jackson JSON surface is on (default) | [API]({{ javadoc("recordbuf-json") }}) |
| [`recordbuf-avro`](avro.md) | the Avro bridge is on (default) | [API]({{ javadoc("recordbuf-avro") }}) |
| [`recordbuf-graphql`](graphql.md) | the GraphQL bridge is on (opt-in) | [API]({{ javadoc("recordbuf-graphql") }}) |
| [`recordbuf-grpc`](grpc.md) | a generated `.proto` declares a `service` (gRPC stubs are on by default) | [API]({{ javadoc("recordbuf-grpc") }}) |
| [`recordbuf-options`](options.md) | your `.proto` imports `recordbuf_options.proto` | none |
| [`recordbuf-generator`](generator.md) | at build time, to run the plugin (a GitHub release zip, not on Central) | n/a |
| [`recordbuf-bom`](bom.md) | you want every recordbuf jar and its shared libraries on one version (recommended) | n/a |

The [bill of materials](bom.md) (`recordbuf-bom`) has no code. Import it as a platform and the modules above, plus the third-party libraries they share, resolve to matching versions.

To get output that depends only on `recordbuf-runtime`, turn off both default-on bindings (`jackson = false` and `avro=off`).
