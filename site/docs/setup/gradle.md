# Gradle

Uses the [protobuf Gradle plugin](https://github.com/google/protobuf-gradle-plugin). It downloads `protoc`, and the build downloads the recordbuf generator, a per-platform zip on the GitHub release, unpacks it, and points the plugin at its launcher. The libraries come from Maven Central. The generator itself is not on Maven Central.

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
        protoc { artifact = "com.google.protobuf:protoc:4.36.2" }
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
        protoc { artifact = 'com.google.protobuf:protoc:4.36.2' }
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

## Variations

- **Plugin parameters.** Set `option("avro=off")` inside the plugin block, for example `plugins { create("recordbuf") { option("package_suffix=.rec") } }`. Parameters are listed under [Plugin parameters](../reference/plugin-parameters.md).
- **Keep protobuf-java classes too.** Drop the `builtins { remove … }` line. This is needed for the `protobuf_java` [interop](../guides/protobuf-java.md). Add `com.google.protobuf:protobuf-java` as an `implementation` dependency if you do not already get it from `recordbuf-runtime`.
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
