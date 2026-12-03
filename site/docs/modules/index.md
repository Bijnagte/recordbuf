# Modules

The libraries are published to Maven Central under `{{ group }}`, co-versioned: they always share one version number. The latest is **`{{ maven_version }}`**.

Generated code never depends on the generator. Your application needs only the libraries its enabled bindings use.

| Artifact | Needed when | Javadoc |
|---|---|---|
| [`recordbuf-runtime`](#recordbuf-runtime) | always | [API]({{ javadoc("recordbuf-runtime") }}) |
| [`recordbuf-json`](#recordbuf-json) | the Jackson JSON surface is on (default) | [API]({{ javadoc("recordbuf-json") }}) |
| [`recordbuf-avro`](#recordbuf-avro) | the Avro bridge is on (default) | [API]({{ javadoc("recordbuf-avro") }}) |
| [`recordbuf-graphql`](#recordbuf-graphql) | the GraphQL bridge is on (opt-in) | [API]({{ javadoc("recordbuf-graphql") }}) |
| [`recordbuf-grpc`](#recordbuf-grpc) | a generated `.proto` declares a `service` (gRPC stubs are on by default) | [API]({{ javadoc("recordbuf-grpc") }}) |
| [`recordbuf-options`](#recordbuf-options) | your `.proto` imports `recordbuf_options.proto` | none |
| [`recordbuf-generator`](#recordbuf-generator) | at build time, to run the plugin (a GitHub release zip, not on Central) | n/a |
| [`recordbuf-bom`](#recordbuf-bom) | you want every recordbuf jar and its shared libraries on one version (recommended) | n/a |

The [bill of materials](#recordbuf-bom) (`recordbuf-bom`) has no code. Import it as a platform and the modules above, plus the third-party libraries they share, resolve to matching versions.

To get output that depends only on `recordbuf-runtime`, turn off both default-on bindings (`jackson = false` and `avro=off`).

## recordbuf-runtime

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

## recordbuf-json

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

## recordbuf-avro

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

## recordbuf-graphql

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

## recordbuf-grpc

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

## recordbuf-options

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

## recordbuf-generator

The protoc plugin itself, `protoc-gen-recordbuf`. It reads a `CodeGeneratorRequest` from standard input and writes a `CodeGeneratorResponse` to standard output, like any protoc plugin. It is a build-time tool and never goes on your application's classpath.

It is not published to Maven Central. Get it as a platform zip with a bundled Java runtime, from the [GitHub release]({{ release_url }}). The [Gradle](../setup/gradle.md) and [Maven](../setup/maven.md) recipes download and unpack it for you, and all downloads are listed on [Install and downloads](../install.md).

Plugin parameters are in [Plugin parameters](../reference/plugin-parameters.md).

## recordbuf-bom

The bill of materials for recordbuf. It is a platform with no code: importing it fixes the versions of the recordbuf modules and of the third-party libraries they share, so you declare each jar without a version and every copy on your classpath is the same version.

**Needed:** optional, but recommended whenever you use more than one recordbuf jar. Without it, you pin each module to the same `{{ maven_version }}` yourself, and the shared libraries resolve however your build resolves them.

### What it manages

- **Every recordbuf module** at the release version: `recordbuf-runtime`, `recordbuf-json`, `recordbuf-avro`, `recordbuf-graphql`, and `recordbuf-options`. The generator is not on Central, so it is not in the BOM.
- **The third-party libraries** the modules depend on, at the versions the release is built and tested with: `protobuf-java`, `jakarta.validation-api`, `jspecify`, the Jackson 3 `jackson-databind` and `jackson-core`, `jackson-annotations`, `avro`, `graphql-java` and `federation-graphql-java-support`.

`jackson-annotations` is aligned to 2.22 rather than the 2.21 that Jackson 3 uses on its own. Avro brings Jackson 2 (`com.fasterxml.jackson`) with it, and that Jackson 2 databind needs annotations 2.22. Pinning 2.21 would downgrade the annotations under it, so the BOM takes the higher version.

The BOM only sets versions. It adds no dependencies, so the modules you declare decide what is on your classpath.

### Gradle

=== "Kotlin DSL"

    ```kotlin
    dependencies {
        implementation(platform("{{ group }}:recordbuf-bom:{{ maven_version }}"))
        implementation("{{ group }}:recordbuf-runtime")
        implementation("{{ group }}:recordbuf-json")
        implementation("{{ group }}:recordbuf-avro")
        implementation("org.jspecify:jspecify")
    }
    ```

=== "Groovy DSL"

    ```groovy
    dependencies {
        implementation platform('{{ group }}:recordbuf-bom:{{ maven_version }}')
        implementation '{{ group }}:recordbuf-runtime'
        implementation '{{ group }}:recordbuf-json'
        implementation '{{ group }}:recordbuf-avro'
        implementation 'org.jspecify:jspecify'
    }
    ```

If you generate code with the protobuf Gradle plugin, the generator zip is resolved in its own configuration, so the BOM does not reach it. Keep its version equal to `{{ maven_version }}`, as in the [Gradle setup](../setup/gradle.md).

### Maven

Import the BOM in `<dependencyManagement>`, then leave the versions off the dependencies:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>{{ group }}</groupId>
      <artifactId>recordbuf-bom</artifactId>
      <version>{{ maven_version }}</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>{{ group }}</groupId>
    <artifactId>recordbuf-runtime</artifactId>
  </dependency>
  <dependency>
    <groupId>{{ group }}</groupId>
    <artifactId>recordbuf-json</artifactId>
  </dependency>
  <dependency>
    <groupId>{{ group }}</groupId>
    <artifactId>recordbuf-avro</artifactId>
  </dependency>
  <dependency>
    <groupId>org.jspecify</groupId>
    <artifactId>jspecify</artifactId>
  </dependency>
</dependencies>
```

### Overriding a version

The BOM recommends versions; it does not lock them. In Gradle the highest version requested wins, so a higher version you declare directly beats the BOM's. To use a lower one, declare it with `strictly`. In Maven, a version written on the dependency itself overrides the imported BOM. Keep the recordbuf modules on the BOM's version, because they are built and tested together.
