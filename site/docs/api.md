---
icon: material/api
---
#:material-api: API (Javadoc)

Javadoc for each library is hosted by [javadoc.io](https://javadoc.io), which serves the Javadoc jar published next to every artifact on Maven Central. These links point at the latest published version, **`{{ maven_version }}`**.

| Module | Javadoc |
|---|---|
| `recordbuf-runtime` | [{{ javadoc("recordbuf-runtime") }}]({{ javadoc("recordbuf-runtime") }}) |
| `recordbuf-json` | [{{ javadoc("recordbuf-json") }}]({{ javadoc("recordbuf-json") }}) |
| `recordbuf-avro` | [{{ javadoc("recordbuf-avro") }}]({{ javadoc("recordbuf-avro") }}) |
| `recordbuf-graphql` | [{{ javadoc("recordbuf-graphql") }}]({{ javadoc("recordbuf-graphql") }}) |
| `recordbuf-grpc` | [{{ javadoc("recordbuf-grpc") }}]({{ javadoc("recordbuf-grpc") }}) |

The generator and its source builder are build-time tools with no public API for applications. The shape of generated code is described in [Generated output](reference/generated-output.md).
