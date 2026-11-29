# recordbuf-runtime

The library every generated record calls into: protobuf wire framing and decoding (`Decoder`, `Wire`), the `UnknownFields` carrier, `ProtobufMessage` and `ProtobufMarshaller`, the immutable `Bytes` type, `FieldMask`, `Empty`, the well-known-type helpers and the validation violation collector.

**Needed:** always. It brings `com.google.protobuf:protobuf-java` and `jakarta.validation:jakarta.validation-api` as dependencies. Add `org.jspecify:jspecify` yourself, because generated records are annotated for nullness.

=== "Gradle (Kotlin)"

    ```kotlin
    {{ gradle("recordbuf-runtime") }}
    ```

=== "Gradle (Groovy)"

    ```groovy
    {{ gradle_groovy("recordbuf-runtime") }}
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-runtime") | indent(4) }}
    ```

[Javadoc]({{ javadoc("recordbuf-runtime") }}) · [Decode limits](../reference/decode-limits.md)
