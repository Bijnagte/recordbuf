# What you can do with recordbuf

`.proto` files define your domain model. recordbuf turns them into validated Java records, codecs and schemas, so there is no hand-written adapter left to drift.
<div align="center" markdown>
  :fontawesome-brands-java: __Java__ • :fontawesome-solid-square-binary: __protobuf / gRPC__ • :material-code-json: __JSON__ • :fontawesome-solid-paper-plane: __Avro__ • :simple-graphql: __GraphQL__ 
</div>

## The whole pipeline in one example
!!! note "Only a small subset is shown"
    This is a slice of the [pet store]({{ repo_url }}/blob/main/samples/proto/petstore/v1/petstore.proto) schema and of what recordbuf generates for it. The [feature pages](#pick-a-capability) walk through the rest.

**You write** — the `Pet` message in `petstore.proto`:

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
    Idiomatic Java code

    ``` java title="PetIdView.java"
    --8<-- "snippets/index/PetIdView.java:petid"
    ```

    ``` java title="Pet.java"
    --8<-- "snippets/index/Pet.java:pet"

    --8<-- "snippets/index/Pet.java:constructor"

    --8<-- "snippets/index/Pet.java:body"
    ```
    { .annotate } 

    1. Carriers for **JSON** round tripping of unknown fields, allowing clients to see new data if they lag behind on updates
    2. Carriers for **Protobuf** round tripping of unknown fields, allowing clients to see new data if they lag behind on updates
    3. A flat accessor for a field of the flattened `PetId` view; it is also a flat **JSON** property
    
    The generated record implements the view interfaces and exposes each view's fields as flat
    accessors: `pet.id()` and `pet.name()` read the fields directly, while `pet.petId()` still
    returns the whole `PetId` view.

=== "GraphQL"
    GraphQL Schema and wiring
    ```graphql title="petstore.graphqls"
     --8<-- "snippets/index/petstore.graphqls:petid"
    
     --8<-- "snippets/index/petstore.graphqls:pet"
    ```

=== "Avro"
    Avro Schema and codecs
    ```json title="PetAvroSchema.avsc (two of its records)"
      {
    --8<-- "snippets/index/PetAvroSchema.avsc:petid"
      }

      {
    --8<-- "snippets/index/PetAvroSchema.avsc:pet"
      }
    ```

**Latest release: `{{ release_version }}`** on [GitHub]({{ release_url }}). **Latest on Maven Central: `{{ maven_version }}`.**

[Install and downloads](install.md){ .md-button .md-button--primary }
[Tutorial](tutorial.md){ .md-button }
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