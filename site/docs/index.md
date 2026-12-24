---
icon: material/home
---
#:material-home: Java records from your `.proto` files

recordbuf is a `protoc` plugin. It turns your `.proto` files into immutable Java records, with the
codecs and schemas for each format you serve, so there is no hand-written adapter left to drift.

[Try the tutorial](tutorial.md) in ten minutes, or [add it to your build](setup/index.md).

<div style="text-align: center" markdown>
:fontawesome-brands-java: __Java__ • :material-protocol: __protobuf__ • :custom-grpc: __gRPC__ • :simple-json: __JSON__ • :simple-apacheavro: __Avro__ • :simple-graphql: __GraphQL__
</div>

<div style="text-align: center" markdown>
[![Maven Central](https://img.shields.io/maven-central/v/io.github.bijnagte.recordbuf/recordbuf-runtime?label=Maven%20Central&color=009688)](https://central.sonatype.com/artifact/io.github.bijnagte.recordbuf/recordbuf-runtime)
[![GitHub release](https://img.shields.io/github/v/release/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/releases)
[![License: MIT](https://img.shields.io/github/license/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/blob/main/LICENSE)
</div>

## From a `.proto` to a record

Any `.proto` works as it is. This one, from the [tutorial](tutorial.md), uses no recordbuf options:

``` proto title="greeting.proto"
--8<-- "snippets/index/greeting.proto"
```

It becomes this record, shown without its annotations and method bodies:

``` java title="Greeting.java (generated)"
--8<-- "snippets/index/Greeting.java"
```
{ .annotate }

1. JSON properties this schema does not know. They are written back out as JSON.
2. Protobuf fields this schema does not know. They are written back out on encode, so an older service
   can pass on a newer message [without losing data](features/evolution.md).
3. The oneof. Each case holds its own value.

One record goes to every format:

``` java
--8<-- "snippets/index/LandingPageExamplesTest.java:usage"
```

Avro also needs the records' proto package trusted once at startup; see [Avro](features/avro.md).
The JSON is the record's own, flat, with the oneof named by a discriminator:

``` json title="greeting as JSON"
--8<-- "snippets/index/greeting.json"
```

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
  java["<b>Java</b><br/><i>always</i><br/>record + builder"]:::java
  pb["<b>Protobuf</b><br/><i>always</i><br/>codec"]:::pb
  grpc["<b>gRPC</b><br/><i>per service</i><br/>server and client stubs"]:::grpc
  json["<b>JSON</b><br/><i>on</i><br/>Jackson annotations"]:::json
  avro["<b>Avro</b><br/><i>on</i><br/>wrapper + .avsc"]:::avro
  gql["<b>GraphQL</b><br/><i>opt-in</i><br/>.graphqls + wiring"]:::gql
  classDef hub fill:#ffffff,stroke:#00695c,stroke-width:3px
  classDef java fill:#fffde7,stroke:#f9a825,stroke-width:2px
  classDef pb fill:#f5f5f5,stroke:#9e9e9e,stroke-width:2px
  classDef grpc fill:#e8f5f3,stroke:#26a69a,stroke-width:2px
  classDef json fill:#e8eaf6,stroke:#7986cb,stroke-width:2px
  classDef avro fill:#fbe9e7,stroke:#ff8a65,stroke-width:2px
  classDef gql fill:#e0f2f1,stroke:#00897b,stroke-width:2px
```

*Always* is part of every record. *On* is generated unless you turn it off. *Per service* is on for a
`.proto` that declares a `service`. *Opt-in* is off until you turn it on, and so are the
[JSON Schema](reference/json-schema.md) files. Each switch is a
[plugin parameter](reference/plugin-parameters.md) or a [file option](reference/options.md).

## Compared with protobuf-java

The same message, read with each. With recordbuf, matching the case gives you its value, and a
`Timestamp` is an `Instant`:

``` java title="recordbuf"
--8<-- "snippets/index/LandingPageExamplesTest.java:switch"
```

With protobuf-java, the case and the value are separate, and a getter for the wrong case returns a
default value:

``` java title="protobuf-java"
String to =
    switch (greeting.getAudienceCase()) {
      case USER -> greeting.getUser();
      case GROUP -> "#" + greeting.getGroup();
      case AUDIENCE_NOT_SET -> "nobody";
    };
Instant sentAt =
    greeting.hasSentAt()
        ? Instant.ofEpochSecond(
            greeting.getSentAt().getSeconds(), greeting.getSentAt().getNanos())
        : null;
```

**The wire is the same.** The codec writes the same bytes as protobuf-java, checked against golden files
on every build, so recordbuf and protobuf-java services talk to each other.
[Coming from protobuf-java](guides/protobuf-java.md) covers running both side by side, and
[Performance](reference/performance.md) compares their speed and memory use.

## Pick a capability

Each feature page follows the same worked example, the [pet store]({{ repo_url }}/blob/main/samples/proto/petstore/v1/petstore.proto)
schema, from its `.proto` to the generated code and the app that uses it.

<div class="grid cards" markdown>

-   :material-shield-check-outline:{ .lg .middle } __Validation__

    ---

    Write constraints in the `.proto`. The record enforces required values, and your `Validator` checks the rest.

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

## Is it a good fit?

recordbuf suits a Java service that wants its `.proto` messages as its own model, above all one that
serves them in more than one format. It is not for you if you need:

- **A Java version before 25.** The generated records and the libraries need Java 25.
- **Protobuf reflection.** The records have no descriptors or `DynamicMessage`, and extensions have no
  Java API. You can generate protobuf-java's classes [beside the records](guides/protobuf-java.md) for that.
- **Jackson 2.** The JSON support is for Jackson 3, and a Jackson 2 mapper
  [can write wrong JSON](features/json.md#how-it-works).
- **A stable API.** recordbuf is at `{{ maven_version }}`, before 1.0. Read the
  [release notes]({{ release_url }}) when you upgrade.

## Next steps

| I want to | Go to |
|---|---|
| Add recordbuf to my build | [Install and downloads](install.md), then [Build setup](setup/index.md) |
| Try it in ten minutes | [Tutorial](tutorial.md) |
| See a realistic app | [Pet store samples](guides/petstore.md): Spring, DGS, Micronaut and Quarkus |
| Know which artifact I need | [Modules](modules/index.md) |
| Look up an option or a plugin parameter | [Options](reference/options.md), [Plugin parameters](reference/plugin-parameters.md) |
| Read the Javadoc | [API (Javadoc)](api.md) |
