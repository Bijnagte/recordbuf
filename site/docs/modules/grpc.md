# recordbuf-grpc

The gRPC runtime that generated `<Service>Grpc` classes call: a grpc-java marshaller for every record and for the well-known types recordbuf maps to Java types, the method and service descriptors, and the embedded file descriptors that gRPC server reflection reads.

**Needed:** when a `.proto` you generate declares a `service`. gRPC stubs are on by default for those files. It brings grpc-java (`grpc-api`, `grpc-stub`). To leave a file's services without stubs, set `option (recordbuf.grpc) = false;`, or pass the plugin parameter `grpc=off` for every file.

=== "Gradle (Kotlin)"

    ```kotlin
    {{ gradle("recordbuf-grpc") }}
    ```

=== "Gradle (Groovy)"

    ```groovy
    {{ gradle_groovy("recordbuf-grpc") }}
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-grpc") | indent(4) }}
    ```

[Javadoc]({{ javadoc("recordbuf-grpc") }}) · [gRPC stubs](../reference/grpc.md)
