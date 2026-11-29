# recordbuf-options

A resource-only jar. Its single content is `recordbuf_options.proto` at the jar root, the definition of every `recordbuf.*` option.

**Needed:** only when your `.proto` files `import "recordbuf_options.proto"`. It is not a runtime dependency. Put it on protoc's include path instead, as the [Gradle](../setup/gradle.md) and [Maven](../setup/maven.md) recipes do, or unzip it and pass the directory with `-I` ([protoc directly](../setup/protoc.md#using-recordbuf-options)).


=== "Gradle (Kotlin)"

    ```kotlin
    {{ gradle("recordbuf-options") }}
    ```

=== "Gradle (Groovy)"

    ```groovy
    {{ gradle_groovy("recordbuf-options") }}
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-options") | indent(4) }}
    ```

[Options reference](../reference/options.md)
