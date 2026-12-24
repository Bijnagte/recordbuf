---
icon: simple/gradle
---
#:simple-gradle: Gradle

The recordbuf Gradle plugin generates the records for you. It resolves `protoc` and the recordbuf generator from Maven Central, runs them for every source set that has protos, and puts the generated sources and resources where the build picks them up. You add a plugin, the runtime libraries and any settings you want. No other Gradle plugin is needed, and Gradle 9.0 or newer is.

{% if not has_gradle_plugin -%}
!!! note "The plugin ships with the next release"
    recordbuf {{ maven_version }} predates the Gradle plugin. Until a release that includes it is on Maven Central, use the [protobuf Gradle plugin recipe](#already-using-comgoogleprotobuf) below.
{%- endif %}

## Set up

The plugin is published to Maven Central, not yet to the Gradle Plugin Portal, so add `mavenCentral()` to the plugin repositories. Listing `gradlePluginPortal()` too keeps your other plugins resolving, because declaring `pluginManagement` repositories replaces the default.

=== "Kotlin DSL"

    `settings.gradle.kts`:

    ```kotlin
    pluginManagement {
        repositories {
            mavenCentral()
            gradlePluginPortal()
        }
    }
    ```

    `build.gradle.kts`:

    ```kotlin
    plugins {
        java
        id("{{ group }}") version "{{ maven_version }}"
    }

    java {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
    }

    repositories {
        mavenCentral()
    }

    dependencies {
        implementation("{{ group }}:recordbuf-runtime:{{ maven_version }}")
        implementation("{{ group }}:recordbuf-json:{{ maven_version }}")
        implementation("{{ group }}:recordbuf-avro:{{ maven_version }}")
        implementation("org.jspecify:jspecify:1.0.0")
    }
    ```

=== "Groovy DSL"

    `settings.gradle`:

    ```groovy
    pluginManagement {
        repositories {
            mavenCentral()
            gradlePluginPortal()
        }
    }
    ```

    `build.gradle`:

    ```groovy
    plugins {
        id 'java'
        id '{{ group }}' version '{{ maven_version }}'
    }

    java {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
    }

    repositories {
        mavenCentral()
    }

    dependencies {
        implementation '{{ group }}:recordbuf-runtime:{{ maven_version }}'
        implementation '{{ group }}:recordbuf-json:{{ maven_version }}'
        implementation '{{ group }}:recordbuf-avro:{{ maven_version }}'
        implementation 'org.jspecify:jspecify:1.0.0'
    }
    ```

Put your protos in `src/main/proto` (and `src/test/proto` for the test source set) and run `./gradlew build`. Generation runs before `compileJava`, and the records are compiled with your code.

The runtime libraries are yours to declare, as above: the plugin does not add them. Which ones you need depends on the bindings you turn on; see [Which libraries do I need?](index.md#which-libraries-do-i-need). `recordbuf_options.proto` and the well-known types are importable with no setup, so a proto can `import "recordbuf_options.proto";` without the `recordbuf-options` jar.

## Settings

Settings live in a `recordbuf` block. The ones in the block itself apply to every source set; a source set can override them in `sourceSets`.

=== "Kotlin DSL"

    ```kotlin
    recordbuf {
        // Project-wide: every source set.
        graphql = true
        jsonSchema = true
        packageSuffix = ".rec"
        // Any plugin parameter without a typed property.
        option("view_suffix=Shape")

        sourceSets {
            named("main") {
                // Add a proto directory (src/main/proto stays), or replace the list with setSrcDirs(...).
                srcDir("../proto")
                // Also generate protoc's own Java classes, for the Interop converter.
                protoMode = "both"
            }
            named("test") {
                // Override a project-wide setting for this source set only.
                graphql = false
            }
        }
    }
    ```

=== "Groovy DSL"

    ```groovy
    recordbuf {
        // Project-wide: every source set.
        graphql = true
        jsonSchema = true
        packageSuffix = '.rec'
        // Any plugin parameter without a typed property.
        option 'view_suffix=Shape'

        sourceSets {
            named('main') {
                // Add a proto directory (src/main/proto stays), or replace the list with setSrcDirs(...).
                srcDir '../proto'
                // Also generate protoc's own Java classes, for the Interop converter.
                protoMode = "both"
            }
            named('test') {
                // Override a project-wide setting for this source set only.
                graphql = false
            }
        }
    }
    ```

- **Typed properties.** Each [plugin parameter](../reference/plugin-parameters.md) with a switch or a value has a property of the same meaning: `avro`, `avroLogicalTypes`, `avroMode`, `protoMode`, `graphql`, `graphqlPlainTypes`, `grpc`, `jsonSchema`, `jsonSchemaVersion`, `micronautSerde`, `nativeImage`, `packageSuffix`, `viewPrefix` and `viewSuffix`. Switches take `true` and `false`, not `on` and `off`. A property you do not set passes nothing, so the generator's own default applies. The [parameter table](../reference/plugin-parameters.md) names the property for each parameter.
- **`option("key=value")`.** Passes a plugin parameter as it is written in the table, for any parameter the typed properties do not cover. A raw option wins over a typed property with the same key, and a source set's own options win over the project-wide ones.
- **`protoMode`.** `direct` (the default), `native` or `both`. `both` also writes protoc's built-in Java classes for your protos and a nested `Interop` converter per message, for the [protobuf-java interop](../guides/protobuf-java.md); `native` writes those without the recordbuf codec. When unset, `native` and `both` default `packageSuffix` to `.rec` so the records and those classes do not share a package.
- **`avroMode`.** `direct` (the default) or `native`: Avro wrappers, or Avro's own `SpecificCompiler` classes plus converters.
- **`srcDir(...)` and `setSrcDirs(...)`.** A source set's protos default to `src/<sourceSet>/proto`. Each directory is an import root. A directory that does not exist is skipped.
- **`protocVersion`.** The `protoc` the plugin runs, as `recordbuf { protocVersion = "..." }`. It defaults to the protobuf version this plugin release was built with. With `protoMode` `native` or `both`, set it to match an older protobuf-java on your classpath; see [protobuf-java versions](../guides/protobuf-java.md#protobuf-java-versions).
- **Include-only protos.** To import protos you do not want to generate, add a directory with `include(...)` inside a source set, or put a dependency on the source set's import configuration: `recordbufImport` for `main` and `<sourceSet>RecordbufImport` (`testRecordbufImport`) for the others. A jar on it has its `.proto` files extracted and put on the include path.
- **A different generator or `protoc`.** The plugin resolves the `recordbuf-generator` that matches its own version and the `protoc` executable for the build machine's platform. Declaring a dependency on `recordbufGenerator` or `recordbufProtoc` replaces the default: a generator version of your own, a project dependency, or a `protoc` you installed.

=== "Kotlin DSL"

    ```kotlin
    dependencies {
        recordbufImport("com.example:shared-protos:1.0")
        recordbufGenerator("{{ group }}:recordbuf-generator:<version>")
        recordbufProtoc(files("/opt/protoc/bin/protoc"))
    }
    ```

=== "Groovy DSL"

    ```groovy
    dependencies {
        recordbufImport 'com.example:shared-protos:1.0'
        recordbufGenerator '{{ group }}:recordbuf-generator:<version>'
        recordbufProtoc files('/opt/protoc/bin/protoc')
    }
    ```

## Where the output goes

For each source set the plugin registers a `generate<SourceSet>Recordbuf` task (`generateRecordbuf` for `main`), and it runs before the source set compiles.

| Output | Directory | Registered as |
|---|---|---|
| Generated records, codecs and the Java for the other bridges | `build/generated/sources/recordbuf/<sourceSet>/java` | Java sources |
| protoc's Java classes (only with `protoMode` of `native` or `both`) | `build/generated/sources/recordbuf/<sourceSet>/protobuf-java` | Java sources |
| Every file that is not Java: `.graphqls`, `.schema.json`, `META-INF/native-image/**` | `build/generated/resources/recordbuf/<sourceSet>` | resources |

Resources are on the classpath and in the jar with no copy step. The task is incremental and cacheable, and it deletes its output first, so the output of a deleted proto goes away with it.

## Which Java runs the generator

The generator needs Java 25. The plugin runs it in a separate worker process on a Java 25 toolchain, so Gradle itself can run on any JDK from 17. A Java 25 toolchain must be available: install one, or let Gradle download it with a [toolchain resolver](https://docs.gradle.org/current/userguide/toolchains.html#sec:provisioning) such as the Foojay plugin. You need the same JDK 25 to compile the generated records.

## Variations

- **GraphQL.** Add `recordbuf-graphql` and set `graphql = true`. The schema lands in the resources.
- **gRPC.** If a `.proto` declares a `service`, add `recordbuf-grpc`: its [gRPC stubs](../reference/grpc.md) are generated by default. Set `grpc = false` to skip them.
- **JSON Schema.** Set `jsonSchema = true` (and optionally `jsonSchemaVersion = "2020-12"`). It needs no extra dependency: the output is a `.schema.json` file. See [JSON Schema bridge](../reference/json-schema.md).
- **Align versions with the BOM.** Add `implementation(platform("{{ group }}:recordbuf-bom:{{ maven_version }}"))` and drop the version from the `recordbuf-*` and `jspecify` dependencies. The BOM does not reach `recordbufGenerator`, whose default version is the plugin's. See [recordbuf-bom](../modules/index.md#recordbuf-bom).
- **Windows, Linux and macOS.** The generator and `protoc` are ordinary Maven Central dependencies, so the same build runs on all three.
- **Offline or behind a proxy.** The plugin, the generator and `protoc` all come from your repositories, so mirror them like any other dependency.

## Already using `com.google.protobuf`

Projects that already generate through the [protobuf Gradle plugin](https://github.com/google/protobuf-gradle-plugin) can keep doing so with the recipe below. The recordbuf plugin does not need it, and the two can be applied to the same project: their task and extension names do not clash. A common split is to leave protoc's Java and gRPC classes to the protobuf plugin and let recordbuf generate the records, with `protoMode` left at `direct`.

This recipe uses the protobuf plugin to download `protoc`, and the build downloads the recordbuf generator, a per-platform zip on the GitHub release, unpacks it, and points the protobuf plugin at its launcher. The libraries come from Maven Central.

=== "Kotlin DSL"

    ```kotlin
    import com.google.protobuf.gradle.remove

    plugins {
        java
        id("com.google.protobuf") version "0.10.1"
    }

    java {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
    }

    val recordbuf = "{{ maven_version }}"

    repositories {
        mavenCentral()
        // The generator is a per-platform zip on the GitHub release, not on Maven Central.
        exclusiveContent {
            forRepository {
                ivy {
                    name = "recordbuf releases"
                    url = uri("https://github.com/Bijnagte/recordbuf/releases/download")
                    patternLayout { artifact("v[revision]/[module]-[revision]-[classifier].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule("{{ group }}", "protoc-gen-recordbuf") }
        }
    }

    // The zip for the build machine's platform (the protobuf plugin provides `osdetector`).
    val recordbufPlugin by configurations.creating
    dependencies {
        recordbufPlugin("{{ group }}:protoc-gen-recordbuf:$recordbuf:${osdetector.classifier}@zip")
    }

    val unpackRecordbuf by tasks.registering(Sync::class) {
        from(recordbufPlugin.elements.map { files -> files.map { zipTree(it) } })
        into(layout.buildDirectory.dir("recordbuf"))
    }

    dependencies {
        implementation("{{ group }}:recordbuf-runtime:$recordbuf")
        implementation("{{ group }}:recordbuf-json:$recordbuf")
        implementation("{{ group }}:recordbuf-avro:$recordbuf")
        implementation("org.jspecify:jspecify:1.0.0")
        // Puts recordbuf_options.proto on protoc's include path.
        protobuf("{{ group }}:recordbuf-options:$recordbuf")
    }

    protobuf {
        protoc { artifact = "com.google.protobuf:protoc:{{ protobuf_version }}" }
        plugins {
            create("recordbuf") {
                path = layout.buildDirectory
                    .file("recordbuf/protoc-gen-recordbuf-$recordbuf-${osdetector.classifier}/bin/protoc-gen-recordbuf")
                    .get().asFile.path
            }
        }
        generateProtoTasks {
            all().configureEach {
                dependsOn(unpackRecordbuf)
                // Only recordbuf records are wanted, not protobuf-java classes.
                builtins { remove("java") }
                plugins { create("recordbuf") }
            }
        }
    }
    ```

=== "Groovy DSL"

    ```groovy
    plugins {
        id 'java'
        id 'com.google.protobuf' version '0.10.1'
    }

    java {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
    }

    def recordbufVersion = '{{ maven_version }}'

    repositories {
        mavenCentral()
        // The generator is a per-platform zip on the GitHub release, not on Maven Central.
        exclusiveContent {
            forRepository {
                ivy {
                    name = 'recordbuf releases'
                    url = 'https://github.com/Bijnagte/recordbuf/releases/download'
                    patternLayout { artifact 'v[revision]/[module]-[revision]-[classifier].[ext]' }
                    metadataSources { artifact() }
                }
            }
            filter { includeModule '{{ group }}', 'protoc-gen-recordbuf' }
        }
    }

    // The zip for the build machine's platform (the protobuf plugin provides `osdetector`).
    configurations { recordbufPlugin }
    dependencies {
        recordbufPlugin "{{ group }}:protoc-gen-recordbuf:${recordbufVersion}:${osdetector.classifier}@zip"
    }

    def unpackRecordbuf = tasks.register('unpackRecordbuf', Sync) {
        from(configurations.recordbufPlugin.elements.map { files -> files.collect { zipTree(it) } })
        into layout.buildDirectory.dir('recordbuf')
    }

    dependencies {
        implementation "{{ group }}:recordbuf-runtime:${recordbufVersion}"
        implementation "{{ group }}:recordbuf-json:${recordbufVersion}"
        implementation "{{ group }}:recordbuf-avro:${recordbufVersion}"
        implementation 'org.jspecify:jspecify:1.0.0'
        // Puts recordbuf_options.proto on protoc's include path.
        protobuf "{{ group }}:recordbuf-options:${recordbufVersion}"
    }

    protobuf {
        protoc { artifact = 'com.google.protobuf:protoc:{{ protobuf_version }}' }
        plugins {
            recordbuf {
                path = layout.buildDirectory
                    .file("recordbuf/protoc-gen-recordbuf-${recordbufVersion}-${osdetector.classifier}/bin/protoc-gen-recordbuf")
                    .get().asFile.path
            }
        }
        generateProtoTasks {
            all().configureEach { task ->
                task.dependsOn unpackRecordbuf
                // Only recordbuf records are wanted, not protobuf-java classes.
                task.builtins { remove java }
                task.plugins { recordbuf { } }
            }
        }
    }
    ```

Run `./gradlew build`. The generated records are under `build/generated/sources/proto/main/recordbuf` and are compiled with your code.

### Variations

- **Plugin parameters.** Set `option("avro=off")` inside the plugin block, for example `plugins { create("recordbuf") { option("package_suffix=.rec") } }`. Parameters are listed under [Plugin parameters](../reference/plugin-parameters.md).
- **Keep protobuf-java classes too.** Drop the `builtins { remove … }` line, or set `protoMode = "both"` so the recordbuf run writes them itself. This is what the [interop](../guides/protobuf-java.md) needs. Add `com.google.protobuf:protobuf-java` as an `implementation` dependency if you do not already get it from `recordbuf-runtime`.
- **GraphQL.** Add `recordbuf-graphql` and pass the plugin parameter `graphql=on`.
- **gRPC.** If a `.proto` declares a `service`, add `recordbuf-grpc`: its [gRPC stubs](../reference/grpc.md) are generated by default. Pass `grpc=off` to skip them.
- **JSON Schema.** Pass the plugin parameter `jsonschema=on` (and optionally `jsonschema_version=2020-12`). It needs no extra dependency: the output is a `.schema.json` file. See [JSON Schema bridge](../reference/json-schema.md).
- **Align versions with the BOM.** Add `implementation(platform("{{ group }}:recordbuf-bom:$recordbuf"))` and drop the version from the `recordbuf-*` and `jspecify` dependencies. See [recordbuf-bom](../modules/index.md#recordbuf-bom).
- **No JDK is needed to run the generator.** The zip bundles its own Java runtime. Your build still needs a JDK 25 to compile the generated records.
{% if has_windows -%}
- **Platforms.** The release has zips for Linux, macOS and Windows. These recipes were run on macOS and Linux. On Windows the zip's launcher is `protoc-gen-recordbuf.bat`, so the plugin `path` must end in `.bat`; that variation has not been tried here.
{%- else -%}
- **Platforms.** This release has zips for Linux and macOS, Intel and ARM, and none for Windows, so on Windows run the build under WSL.
{%- endif %}
- **Offline or behind a proxy.** Upload the zips to your own artifact repository, keeping the file names, and point the `ivy` repository's `url` there. Each machine downloads only the zip for its own platform.
