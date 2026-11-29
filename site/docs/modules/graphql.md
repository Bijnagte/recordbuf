# recordbuf-graphql

The GraphQL runtime that generated `<FileStem>GraphQlWiring` classes call: the shared scalars, the Apollo Federation `@link` schema, DataLoader-backed edge and entity lookups, and `RecordbufGraphQl`.

**Needed:** when the opt-in GraphQL bridge is on (`graphql=on`). It brings graphql-java and `recordbuf-json`. Apps that serve federation entities also add `com.apollographql.federation:federation-graphql-java-support`.

=== "Gradle (Kotlin)"

    ```kotlin
    {{ gradle("recordbuf-graphql") }}
    ```

=== "Gradle (Groovy)"

    ```groovy
    {{ gradle_groovy("recordbuf-graphql") }}
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-graphql") | indent(4) }}
    ```

[Javadoc]({{ javadoc("recordbuf-graphql") }}) · [GraphQL bridge](../reference/graphql.md)
