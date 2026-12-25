---
icon: material/download
---
#:material-download: Install and downloads

recordbuf has two parts: a **protoc plugin** that generates code at build time, and a few small **runtime libraries** that the generated code calls. You need both.

<div style="text-align: center" markdown>
[![Maven Central](https://img.shields.io/maven-central/v/io.github.bijnagte.recordbuf/recordbuf-runtime?label=Maven%20Central&color=009688)](https://central.sonatype.com/artifact/io.github.bijnagte.recordbuf/recordbuf-runtime)
[![GitHub release](https://img.shields.io/github/v/release/Bijnagte/recordbuf?color=009688)](https://github.com/Bijnagte/recordbuf/releases)
</div>

## Libraries (Maven Central)

All artifacts are published under the group `{{ group }}`. Add the ones your enabled bindings need. See [Modules](modules/index.md) for what each one does.

To keep every recordbuf jar and the libraries they share on one version, import the [bill of materials](modules/index.md#recordbuf-bom) and leave the versions off the modules:

=== "Gradle (Kotlin)"

    ```kotlin
    dependencies {
        implementation(platform("{{ group }}:recordbuf-bom:{{ maven_version }}"))
        implementation("{{ group }}:recordbuf-runtime")
        implementation("{{ group }}:recordbuf-json")   // JSON surface, on by default
        implementation("{{ group }}:recordbuf-avro")   // Avro bridge, on by default
        implementation("org.jspecify:jspecify")
    }
    ```

=== "Gradle (Groovy)"

    ```groovy
    dependencies {
        implementation platform('{{ group }}:recordbuf-bom:{{ maven_version }}')
        implementation '{{ group }}:recordbuf-runtime'
        implementation '{{ group }}:recordbuf-json'   // JSON surface, on by default
        implementation '{{ group }}:recordbuf-avro'   // Avro bridge, on by default
        implementation 'org.jspecify:jspecify'
    }
    ```

=== "Maven"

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

Without the BOM, use the versioned coordinates below.

=== "Gradle (Kotlin)"

    ```kotlin
    dependencies {
        {{ gradle("recordbuf-runtime") }}
        {{ gradle("recordbuf-json") }}   // JSON surface, on by default
        {{ gradle("recordbuf-avro") }}   // Avro bridge, on by default
        implementation("org.jspecify:jspecify:1.0.0")
    }
    ```

=== "Gradle (Groovy)"

    ```groovy
    dependencies {
        {{ gradle_groovy("recordbuf-runtime") }}
        {{ gradle_groovy("recordbuf-json") }}   // JSON surface, on by default
        {{ gradle_groovy("recordbuf-avro") }}   // Avro bridge, on by default
        implementation 'org.jspecify:jspecify:1.0.0'
    }
    ```

=== "Maven"

    ```xml
    {{ maven("recordbuf-runtime") | indent(4) }}
    {{ maven("recordbuf-json") | indent(4) }}
    {{ maven("recordbuf-avro") | indent(4) }}
    <dependency>
      <groupId>org.jspecify</groupId>
      <artifactId>jspecify</artifactId>
      <version>1.0.0</version>
    </dependency>
    ```

For the opt-in GraphQL bridge also add `recordbuf-graphql`, and for a `.proto` that declares a `service` (gRPC stubs are on by default) add `recordbuf-grpc`. To get output that depends only on `recordbuf-runtime`, turn off the default-on bindings: the Jackson surface with the file option `option (recordbuf.jackson) = false;`, Avro with the plugin parameter `avro=off`, and, if your protos declare services, gRPC with `grpc=off`.

## The plugin (protoc)

`protoc` runs the generator as an executable, so it needs more than a jar: each [GitHub release]({{ release_url }}) has one zip per platform, with a bundled Java runtime, so it runs without a JDK installed. The same zip is the [command line](setup/cli.md). The [Gradle plugin](setup/gradle.md) and the [Maven plugin](setup/maven.md) do not use it: they resolve the plain `recordbuf-generator` jar from Maven Central.

| Download | Platform |
|---|---|
{% for d in downloads -%}
| [`{{ d.name }}`]({{ d.url }}) | {{ d.label }} |
{% endfor %}
SHA-256 sums for every zip: [`checksums_sha256.txt`]({{ checksums_url }}). From 0.7.0 on, `gh attestation verify <zip> --repo Bijnagte/recordbuf` proves that this repository's release workflow built it.{% if has_windows %} On Windows the launcher is `bin\protoc-gen-recordbuf.bat`.{% else %} This release has no Windows build; on Windows use WSL.{% endif %}

The [Gradle](setup/gradle.md) recipe for projects on the protobuf plugin downloads and unpacks the right zip for you. To run `protoc` yourself:

```bash
unzip protoc-gen-recordbuf-{{ release_version }}-osx-aarch_64.zip
protoc --plugin=protoc-gen-recordbuf="$PWD/protoc-gen-recordbuf-{{ release_version }}-osx-aarch_64/bin/protoc-gen-recordbuf" \
       --recordbuf_out=src/main/java your.proto
```

!!! note "macOS quarantine"
    macOS may quarantine a downloaded zip. If it refuses to run the launcher, clear the flag with
    `xattr -dr com.apple.quarantine <dir>`.

## Versions

The libraries and the plugin zips publish from the same `v*` tag. Central publication needs a manual approval step after the upload, so the Central version here can trail the GitHub release for a short while. This page reads both live at build time and refreshes after every release.
