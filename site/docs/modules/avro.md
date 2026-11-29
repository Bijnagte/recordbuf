# recordbuf-avro

Avro runtime support: the conversions between protobuf well-known types and their Avro representations that generated `<Message>AvroConverter` classes call.

**Needed:** when the Avro bridge is on, which is the default. Turn it off with the plugin parameter `avro=off`, or per file with the `avro` option. It brings `org.apache.avro:avro`.

=== "Gradle (Kotlin)"

    ```kotlin
    {{ gradle("recordbuf-avro") }}
    ```

=== "Gradle (Groovy)"

    ```groovy
    {{ gradle_groovy("recordbuf-avro") }}
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-avro") | indent(4) }}
    ```

[Javadoc]({{ javadoc("recordbuf-avro") }}) · [Bindings](../reference/bindings.md)
