# recordbuf-json

Jackson support for generated records: serializers and deserializers for temporal types, `bytes`, `FieldMask` and `Empty`, oneof reading, dynamic well-known-type bridging, and the JSON envelope used with Avro.

**Needed:** when the Jackson JSON surface is on, which is the default. Opt a file out with `option (recordbuf.jackson) = false;`. It brings Jackson 3 (`databind`) and the Jackson annotations.

=== "Gradle (Kotlin)"

    ```kotlin
    {{ gradle("recordbuf-json") }}
    ```

=== "Gradle (Groovy)"

    ```groovy
    {{ gradle_groovy("recordbuf-json") }}
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-json") | indent(4) }}
    ```

[Javadoc]({{ javadoc("recordbuf-json") }}) · [Bindings](../reference/bindings.md)
