# What you can do with recordbuf

One `.proto` file is your domain model. recordbuf turns it into Java records that carry their own
codecs — protobuf, Avro, JSON, GraphQL — so there is no hand-written adapter left to drift.
Every capability below is shown with the same worked example: a pet store.

**Latest release: `{{ release_version }}`** on [GitHub]({{ release_url }}). **Latest on Maven Central: `{{ maven_version }}`.**

[Install and downloads](install.md){ .md-button .md-button--primary }
[Tutorial](tutorial.md){ .md-button }

## The whole pipeline in one example

Every capability page builds on the same pet store schema. Here's a quick look at what the
generator produces:

**You write** — the `Pet` message in `petstore.proto`:

``` proto title="petstore.proto"
--8<-- "snippets/proto/petstore/v1/petstore.proto:129:140"
```

**recordbuf generates** — the `Pet` record in `Pet.java`:

``` java title="Pet.java"
--8<-- "snippets/java/io/github/bijnagte/petstore/model/Pet.java:45:51,96:108"
```

The generated record implements the view interfaces and exposes each view's fields as flat
accessors: `pet.id()` and `pet.name()` read the fields directly, while `pet.petId()` still
returns the whole `PetId` view.

## Pick a capability

<div class="grid cards">
<ul>
<li>
<p><strong>Validation</strong></p>
<p>Constrain your records at the boundary — required, not-blank, in-range — without a validation library.</p>
<hr>
<p><a href="features/validation/">Read more</a></p>
</li>
<li>
<p><strong>GraphQL</strong></p>
<p>Serve a GraphQL endpoint over your records, with generated schemas and wiring for Spring, DGS, Micronaut and Quarkus.</p>
<hr>
<p><a href="features/graphql/">Read more</a></p>
</li>
<li>
<p><strong>Avro</strong></p>
<p>Emit an Avro record wrapper and let the same records flow into Kafka or a schema registry.</p>
<hr>
<p><a href="features/avro/">Read more</a></p>
</li>
<li>
<p><strong>JSON</strong></p>
<p>Jackson bindings for your records, including the well-known types, <code>FieldMask</code> and <code>Empty</code>.</p>
<hr>
<p><a href="features/json/">Read more</a></p>
</li>
<li>
<p><strong>Views and composition</strong></p>
<p>Compose view interfaces over your records, with flat accessors and id-view keys.</p>
<hr>
<p><a href="features/views/">Read more</a></p>
</li>
<li>
<p><strong>Evolution and compatibility</strong></p>
<p>Keep old clients working while your schema grows, with an unknown-field carrier and a golden-file matrix.</p>
<hr>
<p><a href="features/evolution/">Read more</a></p>
</li>
</ul>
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