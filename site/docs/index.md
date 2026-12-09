# recordbuf

A `protoc` plugin that turns `.proto` files into idiomatic Java records. The records are your domain model, with generated bindings to the protobuf wire format, protobuf-java, Avro, JSON, GraphQL and JSON Schema, so there is no hand-written adapter left to drift.

**Latest release: `{{ release_version }}`** on [GitHub]({{ release_url }}). **Latest on Maven Central: `{{ maven_version }}`.**

[Install and downloads](install.md){ .md-button .md-button--primary }
[Tutorial](tutorial.md){ .md-button }

## What you get

For every message and enum, recordbuf emits a Java `record` or `enum` that carries:

- its own protobuf **codec**, byte-compatible with protobuf-java,
- an **unknown-field carrier**, so fields from a newer schema survive a decode, encode round trip,
- a **builder**, **sealed-interface oneofs**, and **native well-known types** (`Instant`, `Duration`, and so on),
- optional bindings: **Jackson JSON** annotations, an **Avro** specific record and converter, a **protobuf-java interop** converter, an opt-in **GraphQL** schema and wiring, and an opt-in **JSON Schema** file.

The `.proto` is the single source of truth.

```proto
message Sub {
  string text = 1;
}
```

```java
Sub s = Sub.builder().text("hi").build();

byte[] wire = s.toByteArray();   // protobuf wire format
Sub back = Sub.fromBytes(wire);  // unknown fields kept in back.unknownFields()
```

## Where to go next

| I want to | Go to |
|---|---|
| Add recordbuf to my build | [Install and downloads](install.md), then [Build setup](setup/index.md) |
| See it work end to end | [Tutorial](tutorial.md) |
| Know which artifact I need | [Modules](modules/index.md) |
| Look up an option or a plugin parameter | [Reference](reference/generated-output.md) |
| See a realistic app | [Pet store samples](guides/petstore.md) |
| Move from protobuf-java | [Coming from protobuf-java](guides/protobuf-java.md) |
| Read the Javadoc | [API (Javadoc)](api.md) |

The source, issues and the project's design notes are in the [repository]({{ repo_url }}).
