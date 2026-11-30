# Install and downloads

recordbuf has two parts: a **protoc plugin** that generates code at build time, and a few small **runtime libraries** that the generated code calls. You need both.

Latest on Maven Central: **`{{ maven_version }}`**. Latest GitHub release: **`{{ release_version }}`**.

## Libraries (Maven Central)

All artifacts are published under the group `{{ group }}`. Add the ones your enabled bindings need. See [Modules](modules/index.md) for what each one does.

To keep every recordbuf jar and the libraries they share on one version, import the [bill of materials](modules/bom.md) and leave the versions off the modules:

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

For the opt-in GraphQL bridge also add `recordbuf-graphql`. To get output that depends only on `recordbuf-runtime`, turn off both default-on bindings (`jackson = false` and `avro=off`).

## The plugin (protoc)

`protoc` runs the generator as an executable. Pick one way to get it:

| Way | Use it when |
|---|---|
| **Gradle or Maven resolves it from Central** | You build with Gradle or Maven. The recipes use the signed executable jar below. See [Build setup](setup/index.md). |
| **Platform zip from GitHub** | You run `protoc` yourself, or want a bundled Java runtime. Table below. |
| **Executable jar** | You have a JDK 25 and want one file. Table below. |

### Platform zips

Each [GitHub release]({{ release_url }}) has one zip per platform with a bundled Java runtime, so it runs without a JDK installed.

| Download | Platform |
|---|---|
{% for d in downloads -%}
| [`{{ d.name }}`]({{ d.url }}) | {{ d.label }} |
{% endfor %}
SHA-256 sums for every zip: [`checksums_sha256.txt`]({{ checksums_url }}). There is no Windows build.

```bash
unzip protoc-gen-recordbuf-{{ release_version }}-osx-aarch_64.zip
protoc --plugin=protoc-gen-recordbuf="$PWD/protoc-gen-recordbuf-{{ release_version }}-osx-aarch_64/bin/protoc-gen-recordbuf" \
       --recordbuf_out=src/main/java your.proto
```

!!! note "macOS quarantine"
    macOS may quarantine a downloaded zip. If it refuses to run the launcher, clear the flag with
    `xattr -dr com.apple.quarantine <dir>`.

### Executable jar

The generator is also published to Maven Central as a signed jar with every dependency inside: [`recordbuf-generator-{{ maven_version }}-all.jar`]({{ fat_jar_url }}). It runs with `java -jar` and needs a JDK 25 on the `PATH`. `protoc` plugins must be executable files, so point `protoc` at a small wrapper:

```bash
curl -LO {{ fat_jar_url }}
printf '#!/bin/sh\nexec java -jar %s "$@"\n' "$PWD/recordbuf-generator-{{ maven_version }}-all.jar" > protoc-gen-recordbuf
chmod +x protoc-gen-recordbuf
protoc --plugin=protoc-gen-recordbuf=./protoc-gen-recordbuf --recordbuf_out=src/main/java your.proto
```

The jar's manifest carries the `Add-Exports` entries google-java-format needs on a modern JDK, so no JVM flags are required.

## Versions

Both channels publish from the same `v*` tag. Central publication needs a manual approval step after the upload, so the Central version here can trail the GitHub release for a short while. This page reads both live at build time and refreshes after every release.
