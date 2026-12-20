---
icon: material/home
---
#:material-home: What you can do with recordbuf

recordbuf is a `protoc` plugin that turns your `.proto` files into validated Java records, with the
codecs and schemas for each format you serve, so there is no hand-written adapter left to drift.

<div style="text-align: center" markdown>
:fontawesome-brands-java: __Java__ • :material-protocol: __protobuf__ • :custom-grpc: __gRPC__ • :simple-json: __JSON__ • :simple-apacheavro: __Avro__ • :simple-graphql: __GraphQL__
</div>

<div style="text-align: center" markdown>
[![Maven Central](https://img.shields.io/maven-central/v/io.github.bijnagte.recordbuf/recordbuf-runtime?label=Maven%20Central&color=009688)](https://central.sonatype.com/artifact/io.github.bijnagte.recordbuf/recordbuf-runtime)
[![GitHub release](https://img.shields.io/github/v/release/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/releases)
[![License: MIT](https://img.shields.io/github/license/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/blob/main/LICENSE)
</div>

## What one `.proto` produces

```mermaid
%%{init: {'flowchart': {'curve': 'linear'}, 'themeVariables': {'fontSize': '15px'}}}%%
flowchart TB
  proto(["file.proto"]):::hub
  proto --> java & pb & grpc
  proto --> json & avro & gql
  java ~~~ json
  pb ~~~ avro
  grpc ~~~ gql
  java["<b>Java</b> · always<br/>record + Builder"]:::java
  pb["<b>Protobuf</b> · always<br/>MessageCodec · unknownFields"]:::pb
  grpc["<b>gRPC</b> · per service<br/>ServiceGrpc stubs"]:::grpc
  json["<b>JSON</b> · on<br/>Jackson annotations"]:::json
  avro["<b>Avro</b> · on<br/>MessageAvro wrapper"]:::avro
  gql["<b>GraphQL</b> · opt-in<br/>.graphqls + wiring"]:::gql
  classDef hub fill:#ffffff,stroke:#00695c,stroke-width:3px
  classDef java fill:#fffde7,stroke:#f9a825,stroke-width:2px
  classDef pb fill:#f5f5f5,stroke:#9e9e9e,stroke-width:2px
  classDef grpc fill:#e8f5f3,stroke:#26a69a,stroke-width:2px
  classDef json fill:#e8eaf6,stroke:#7986cb,stroke-width:2px
  classDef avro fill:#fbe9e7,stroke:#ff8a65,stroke-width:2px
  classDef gql fill:#e0f2f1,stroke:#00897b,stroke-width:2px
```

Each record also gets a sealed interface per oneof and a `MessageView` projection when one is declared.
The protobuf codec carries `unknownFields`; JSON and Avro gain their `.schema.json` / `.avsc` files when
opted in. *Always* is part of every record. *On* is generated unless you turn it off; *per service* is on for
a `.proto` that declares a `service`; *opt-in* is off until you turn it on. Each switch is a
[plugin parameter](reference/plugin-parameters.md) or a [file option](reference/options.md).

## From a plain `.proto`

Any `.proto` works as it is. This one, from the [tutorial](tutorial.md), uses no recordbuf options:

``` proto title="greeting.proto"
--8<-- "snippets/index/greeting.proto"
```

`Greeting` becomes a Java record with a builder. `sent_at` is a `java.time.Instant`, `tags` a
`List<String>`, and the `audience` oneof a sealed interface. One record goes to every format:

``` java
--8<-- "snippets/index/LandingPageExamplesTest.java:usage"
```

Avro also needs the records' proto package trusted once at startup; see [Avro](features/avro.md).
The JSON is the record's own, flat, with the oneof named by a discriminator:

``` json title="greeting as JSON"
--8<-- "snippets/index/greeting.json"
```

## Pick a capability

Each feature page follows the same worked example, the [pet store]({{ repo_url }}/blob/main/samples/proto/petstore/v1/petstore.proto)
schema, from its `.proto` to the generated code and the app that uses it.

<div class="grid cards" markdown>

-   :material-shield-check-outline:{ .lg .middle } __Validation__

    ---

    Constrain your records at the boundary (required, not blank, in range) without a validation library.

    [:octicons-arrow-right-24: Validation](features/validation.md)

-   :simple-graphql:{ .lg .middle } __GraphQL__

    ---

    Serve a GraphQL endpoint over your records, with a generated schema and wiring for Spring, DGS, Micronaut and Quarkus.

    [:octicons-arrow-right-24: GraphQL](features/graphql.md)

-   :simple-apacheavro:{ .lg .middle } __Avro__

    ---

    Emit an Avro record wrapper and let the same records flow into Kafka or a schema registry.

    [:octicons-arrow-right-24: Avro](features/avro.md)

-   :simple-json:{ .lg .middle } __JSON__

    ---

    Jackson bindings for your records, including the well-known types, `FieldMask` and `Empty`.

    [:octicons-arrow-right-24: JSON](features/json.md)

-   :custom-grpc:{ .lg .middle } __gRPC__

    ---

    Server base classes and client stubs for each `service`, with the records as the messages.

    [:octicons-arrow-right-24: gRPC stubs](reference/grpc.md)

-   :material-layers-triple-outline:{ .lg .middle } __Views and composition__

    ---

    Compose view interfaces over your records, with flat accessors and id-view keys.

    [:octicons-arrow-right-24: Views and composition](features/views.md)

-   :material-update:{ .lg .middle } __Evolution and compatibility__

    ---

    Keep old clients working while your schema grows, with an unknown-field carrier and a golden-file matrix.

    [:octicons-arrow-right-24: Evolution and compatibility](features/evolution.md)

</div>

## Compared with protobuf-java

- **Records, not message classes.** Immutable `record`s with a builder, `name()` accessors, and
  `@Nullable` where a field can be absent.
- **Java types.** `Timestamp` is an `Instant`, `Duration` a `java.time.Duration`, and a `java_type`
  string field a `UUID` or any type you register.
- **Sealed oneofs.** A oneof is a sealed interface, so a `switch` over it is exhaustive.
- **The same wire.** The codec writes the same bytes as protobuf-java, checked against golden files
  on every build, so recordbuf and protobuf-java services talk to each other.

[Coming from protobuf-java](guides/protobuf-java.md) covers running both side by side.

recordbuf is at `{{ maven_version }}`, before 1.0. Read the [release notes]({{ release_url }}) when
you upgrade.

## Next steps

| I want to | Go to |
|---|---|
| Add recordbuf to my build | [Install and downloads](install.md), then [Build setup](setup/index.md) |
| Try it in ten minutes | [Tutorial](tutorial.md) |
| See a realistic app | [Pet store samples](guides/petstore.md): Spring, DGS, Micronaut and Quarkus |
| Know which artifact I need | [Modules](modules/index.md) |
| Look up an option or a plugin parameter | [Options](reference/options.md), [Plugin parameters](reference/plugin-parameters.md) |
| Read the Javadoc | [API (Javadoc)](api.md) |
