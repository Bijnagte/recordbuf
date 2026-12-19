# What you can do with recordbuf

recordbuf is a `protoc` plugin that turns your `.proto` files into validated Java records, with the
codecs and schemas for each format you serve, so there is no hand-written adapter left to drift.

<div style="text-align: center" markdown>
:fontawesome-brands-java: __Java__ • :fontawesome-solid-square-binary: __protobuf / gRPC__ • :material-code-json: __JSON__ • :fontawesome-solid-paper-plane: __Avro__ • :simple-graphql: __GraphQL__
</div>

**Latest release: `{{ release_version }}`** on [GitHub]({{ release_url }}). **Latest on Maven Central: `{{ maven_version }}`.**

[Install and downloads](install.md){ .md-button .md-button--primary }
[Tutorial](tutorial.md){ .md-button }

## What one `.proto` produces

```mermaid
flowchart TB
  proto(["file.proto"])
  proto --> java & pb & grpc
  proto --> json & avro & gql
  java ~~~ json
  pb ~~~ avro
  grpc ~~~ gql
  java["<b>Java</b> · always<br/>record + Builder<br/>sealed interface per oneof<br/>enum<br/>MessageView · opt-in"]
  pb["<b>Protobuf</b> · always<br/>MessageCodec<br/>unknownFields carrier<br/>Interop · opt-in"]
  grpc["<b>gRPC</b> · per service<br/>ServiceGrpc<br/>base class + stubs"]
  json["<b>JSON</b> · on<br/>Jackson annotations<br/>jsonExtras carrier<br/>.schema.json · opt-in"]
  avro["<b>Avro</b> · on<br/>MessageAvro wrapper<br/>.avsc schema"]
  gql["<b>GraphQL</b> · opt-in<br/>.graphqls schema<br/>GraphQlWiring"]
```

*Always* is part of every record. *On* is generated unless you turn it off; *per service* is on for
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

<div class="grid cards" markdown>

-   :material-shield-check-outline:{ .lg .middle } __Validation__

    ---

    Constrain your records at the boundary (required, not blank, in range) without a validation library.

    [:octicons-arrow-right-24: Validation](features/validation.md)

-   :simple-graphql:{ .lg .middle } __GraphQL__

    ---

    Serve a GraphQL endpoint over your records, with a generated schema and wiring for Spring, DGS, Micronaut and Quarkus.

    [:octicons-arrow-right-24: GraphQL](features/graphql.md)

-   :fontawesome-solid-paper-plane:{ .lg .middle } __Avro__

    ---

    Emit an Avro record wrapper and let the same records flow into Kafka or a schema registry.

    [:octicons-arrow-right-24: Avro](features/avro.md)

-   :material-code-json:{ .lg .middle } __JSON__

    ---

    Jackson bindings for your records, including the well-known types, `FieldMask` and `Empty`.

    [:octicons-arrow-right-24: JSON](features/json.md)

-   :material-lan-connect:{ .lg .middle } __gRPC__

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

## Go further: the pet store

recordbuf's own options add views, federation entities, typed ids and validation. This is a slice
of the [pet store]({{ repo_url }}/blob/main/samples/proto/petstore/v1/petstore.proto) schema, the
example every feature page shares.

**You write** the `Pet` message:

``` proto title="petstore.proto"
--8<-- "snippets/index/petstore.proto:petid"

--8<-- "snippets/index/petstore.proto:pet"
```
{ .annotate }

1. A GraphQL federation entity keyed by its id view: the schema marks the type with `@key(fields: "id")`.
2. The record implements this interface; recordbuf only writes the `implements` clause.
3. Flattened: the generated record gets flat accessors, and its JSON is flat.
4. Declares a view, which generates the `PetIdView` interface.
5. The wire stays a plain string, but the record holds a `UUID`.
6. Adds a Jakarta validation constraint, enforced when the record is built.

**recordbuf generates**

=== "Java"

    ``` java title="PetIdView.java"
    --8<-- "snippets/index/PetIdView.java:petid"
    ```

    ``` java title="Pet.java"
    --8<-- "snippets/index/Pet.java:pet"

      --8<-- "snippets/index/Pet.java:constructor"

      --8<-- "snippets/index/Pet.java:body"
    ```
    { .annotate }

    1. The two unknown-data carriers: unknown JSON properties here, and unknown protobuf fields on
       the next line. Both are written back out, so a client on an older schema keeps data it does
       not understand.
    2. A flat accessor for a field of the flattened `PetId` view; it is also a flat JSON property.

    The record implements the view interfaces and exposes each view's fields as flat accessors:
    `pet.id()` and `pet.name()` read the fields directly, while `pet.petId()` still returns the
    whole `PetId` view. More in [Views and composition](features/views.md).

=== "JSON"

    ``` json title="a Pet as JSON"
    --8<-- "snippets/index/pet.json"
    ```

    The three views a `Pet` flattens are one object, and the `kind` oneof is a discriminator next to
    its member. More in [JSON](features/json.md).

=== "gRPC"

    ``` java title="PetGrpcService.java (written by the app)"
    --8<-- "snippets/index/PetGrpcService.java:service"

      --8<-- "snippets/index/PetGrpcService.java:create"
    }
    ```
    { .annotate }

    1. The server base class recordbuf generates from `service PetService`.
    2. The rpc takes and returns the records: no protobuf-java classes, no conversion per call.

    More in [gRPC stubs](reference/grpc.md).

=== "Avro"

    ``` json title="PetAvroSchema.avsc (two of its records)"
    {
      --8<-- "snippets/index/PetAvroSchema.avsc:petid"
    }

    {
      --8<-- "snippets/index/PetAvroSchema.avsc:pet"
    }
    ```

    Each view stays a nested record in Avro, as on the protobuf wire. The generated `PetAvro` wrapper
    writes the record straight to Avro's encoder. More in [Avro](features/avro.md).

=== "GraphQL"

    ``` graphql title="petstore.graphqls"
    --8<-- "snippets/index/petstore.graphqls:petid"

    --8<-- "snippets/index/petstore.graphqls:pet"
    ```
    { .annotate }

    1. The type implements the interfaces of its views, and `@key` makes it a federation entity.

    The generated wiring reads each field from the record. More in [GraphQL](features/graphql.md).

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
