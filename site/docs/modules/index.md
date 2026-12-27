---
icon: material/cube-outline
---
#:material-cube-outline: Modules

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
| [`recordbuf-gradle-plugin`](#recordbuf-gradle-plugin) | you build with Gradle and want recordbuf to generate the records | n/a |
| [`recordbuf-maven-plugin`](#recordbuf-maven-plugin) | you build with Maven and want recordbuf to generate the records | n/a |
| [`recordbuf-generator`](#recordbuf-generator) | at build time; the Gradle and Maven plugins resolve it for you (the protoc plugin and CLI are GitHub release zips) | n/a |
| [`recordbuf-codegen`](#recordbuf-codegen) | never directly: the generator depends on it | n/a |
| [`recordbuf-bom`](#recordbuf-bom) | you want every recordbuf jar and its shared libraries on one version (recommended) | n/a |

The [bill of materials](#recordbuf-bom) (`recordbuf-bom`) has no code. Import it as a platform and the modules above, plus the third-party libraries they share, resolve to matching versions.

To get output that depends only on `recordbuf-runtime`, turn off the default-on bindings: the Jackson surface with the file option `option (recordbuf.jackson) = false;`, Avro with the plugin parameter `avro=off`, and, if your protos declare services, gRPC with `grpc=off`.

## recordbuf-runtime

The library every generated record calls into: protobuf wire framing and decoding (`Decoder`, `Wire`), the `UnknownFields` carrier, `ProtobufMessage` and `ProtobufMarshaller`, the immutable `Bytes` type, `FieldMask`, `Empty`, the well-known-type helpers and the validation violation collector.

**Needed:** always. It brings `com.google.protobuf:protobuf-java` and `jakarta.validation:jakarta.validation-api` as dependencies. Generated records are annotated for nullness with `org.jspecify:jspecify`: up to 0.7.0 you add it yourself, and later versions bring it too.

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

[Javadoc]({{ javadoc("recordbuf-json") }}) · [JSON rules](../reference/bindings.md#json)

## recordbuf-avro

Avro runtime support for the generated Avro wrappers: the `RecordWrapper` base class and the shared encode and decode helpers for unknown fields, well-known types and format fields. In [native mode](../reference/avro.md#native-mode) it also holds the conversions between protobuf well-known types and their Avro representations that the generated `<Message>AvroConverter` classes call.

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

[Javadoc]({{ javadoc("recordbuf-avro") }}) · [Avro wrappers](../reference/avro.md)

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

**Needed:** only when your `.proto` files `import "recordbuf_options.proto"`. It is not a runtime dependency, and the [Gradle plugin](../setup/gradle.md), the [Maven plugin](../setup/maven.md) and the [command line](../setup/cli.md) already provide the file, so you do not need this jar with them. With `protoc` itself, unzip it and pass the directory with `-I` ([protoc directly](../setup/protoc.md#using-recordbuf-options)).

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

## recordbuf-gradle-plugin

The Gradle plugin, with the plugin id `{{ group }}`. It generates the records for each source set, resolving `protoc` and `recordbuf-generator` from Maven Central. It is a build-time tool, applied in the `plugins` block rather than declared as a dependency, and it is published to Maven Central, not the Gradle Plugin Portal. Setup and settings are on the [Gradle](../setup/gradle.md) page.

## recordbuf-maven-plugin

The Maven plugin, `{{ group }}:recordbuf-maven-plugin`. Its `generate` and `generate-test` goals generate the records for the main and test protos, resolving `protoc` and `recordbuf-generator` from Maven Central and running the generator in a separate JVM. It is a build-time tool, declared in `<build><plugins>` rather than as a dependency, and it is not in the BOM. Setup and settings are on the [Maven](../setup/maven.md) page.

## recordbuf-generator

The generator itself. It is a build-time tool and never goes on your application's classpath. It comes in two forms:

- **The thin jar, on Maven Central.** A plain library jar with its dependencies, which build plugins resolve and run. The [Gradle plugin](../setup/gradle.md) and the [Maven plugin](../setup/maven.md) resolve the one that matches their own version on their own; you only name it to override the default. It does not include `protoc`.
- **The protoc plugin and command line, as a GitHub release zip.** `protoc-gen-recordbuf` reads a `CodeGeneratorRequest` from standard input and writes a `CodeGeneratorResponse` to standard output, like any protoc plugin, and the same executable is the [command line](../setup/cli.md). The zip has a bundled Java runtime and `protoc` for its platform. Get it from the [GitHub release]({{ release_url }}); all downloads are listed on [Install and downloads](../install.md).

Plugin parameters are in [Plugin parameters](../reference/plugin-parameters.md).

## recordbuf-codegen

The Java source model and renderer the generator builds its output with. It is a dependency of `recordbuf-generator` and is published so the generator's POM resolves. Nothing else uses it: you never declare it.

## recordbuf-bom

The bill of materials for recordbuf. It is a platform with no code: importing it fixes the versions of the recordbuf modules and of the third-party libraries they share, so you declare each jar without a version and every copy on your classpath is the same version.

**Needed:** optional, but recommended whenever you use more than one recordbuf jar. Without it, you pin each module to the same `{{ maven_version }}` yourself, and the shared libraries resolve however your build resolves them.

### What it manages

- **Every recordbuf module** at the release version: `recordbuf-runtime`, `recordbuf-json`, `recordbuf-avro`, `recordbuf-graphql`, `recordbuf-grpc`, `recordbuf-options`, `recordbuf-generator` and `recordbuf-codegen`.
- **The third-party libraries** the modules depend on, at the versions the release is built and tested with: `protobuf-java`, `jakarta.validation-api`, `jspecify`, the Jackson 3 `jackson-databind` and `jackson-core`, `jackson-annotations`, `avro`, `graphql-java`, `federation-graphql-java-support`, and grpc-java's `grpc-api`, `grpc-stub` and `grpc-protobuf`.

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

The recordbuf Gradle plugin resolves the generator in its own configuration, so the BOM does not reach it: the generator version is the plugin's. If you generate code with the protobuf Gradle plugin, the generator zip is also resolved in its own configuration, so keep its version equal to `{{ maven_version }}`, as in the [Gradle setup](../setup/gradle.md#already-using-comgoogleprotobuf).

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

## Library versions

The modules bring the versions recordbuf is built with. Every change is also tested on the oldest ones
they support:

| Library | Oldest supported |
|---|---|
| protobuf-java | 3.25.8 |
| Avro | 1.11.4 |
| grpc-java | 1.63.0 |

Two things to know for an older Avro:

- **`avro_mode=native`.** Avro's own compiler writes the classes, inside the generator, so it needs the
  version your app runs on. With the Gradle plugin:

    ```kotlin
    configurations.named("recordbufGenerator") {
        resolutionStrategy.force("org.apache.avro:avro:1.11.4", "org.apache.avro:avro-compiler:1.11.4")
    }
    ```

- **Trusting a package.** Before 1.12.2 there is no `ClassSecurityValidator`; use the
  `org.apache.avro.SERIALIZABLE_PACKAGES` system property.

Avoid Avro 1.12.0 with native mode, or with any plain Avro reader: it reads an array of `double` through
`float` and changes the values (0.1 becomes 0.10000000149011612). Later versions do not, and recordbuf's
default wrappers read arrays themselves, so they are not affected.

**Check a version of your own.** Any other version can be tried from a clone of the repository, with no
change to it:

```bash
./gradlew compatTest -Pcompat=org.apache.avro:1.12.0,io.grpc:1.70.0
./gradlew compatTest -Pcompat=com.google.protobuf:protobuf-java:3.25.5
```

An entry is `group:version` or `group:name:version`. To check an artifact that replaces a public one, name
both, and the repository that has it:

```bash
./gradlew compatTest -PcompatRepository=https://repo.example.com/maven \
  -Pcompat=com.google.protobuf:protobuf-java=com.example:protobuf-java-repackaged:3.25.8
```

The replacement must keep the original package names. A protobuf-java version also selects the `protoc` and
`protobuf-java-util` of that version; `-PcompatProtoc=3.25.8` names another, for an artifact with a version
number of its own.

On Avro 1.12.0 and 1.12.1 some checks fail. Both print a `float` of -0.0 and the smallest `float` differently in
Avro's JSON encoding, and 1.12.0 has the array problem above.
