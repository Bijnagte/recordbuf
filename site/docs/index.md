# What you can do with recordbuf

One `.proto` file is your domain model. recordbuf turns it into Java records that carry their own
codecs — protobuf, Avro, JSON, GraphQL — so there is no hand-written adapter left to drift.
Every capability below is shown with the same worked example: a pet store.

**Latest release: `{{ release_version }}`** on [GitHub]({{ release_url }}). **Latest on Maven Central: `{{ maven_version }}`.**

[Install and downloads](install.md){ .md-button .md-button--primary }
[Tutorial](tutorial.md){ .md-button }

## Pick a capability

<div class="grid cards">
- **Validation**

  Constrain your records at the boundary — required, not-blank, in-range — without a validation
  library.

  ---

  [Read more](features/validation.md)

- **GraphQL**

  Serve a GraphQL endpoint over your records, with generated schemas and wiring for Spring,
  DGS, Micronaut and Quarkus.

  ---

  [Read more](features/graphql.md)

- **Avro**

  Emit an Avro record wrapper and let the same records flow into Kafka or a schema registry.

  ---

  [Read more](features/avro.md)

- **JSON**

  Jackson bindings for your records, including the well-known types, `FieldMask` and `Empty`.

  ---

  [Read more](features/json.md)

- **Views and composition**

  Compose view interfaces over your records, with flat accessors and id-view keys.

  ---

  [Read more](features/views.md)

- **Evolution and compatibility**

  Keep old clients working while your schema grows, with an unknown-field carrier and a
  golden-file matrix.

  ---

  [Read more](features/evolution.md)
</div>

## See it for yourself

The [pet store samples]({{ repo_url }}/tree/main/samples) are working applications that serve the
same generated records over several transports. The Spring sample is the reference: it starts in
seconds, and the [tutorial](tutorial.md) walks you through the generator step by step.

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