# Gradle

Uses the [protobuf Gradle plugin](https://github.com/google/protobuf-gradle-plugin). It downloads `protoc`, resolves the recordbuf generator from Maven Central as an executable jar (`:all@jar`), and runs it on your `.proto` files in `src/main/proto`.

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

    repositories { mavenCentral() }

    val recordbuf = "{{ maven_version }}"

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
                artifact = "{{ group }}:recordbuf-generator:$recordbuf:all@jar"
            }
        }
        generateProtoTasks {
            all().configureEach {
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

    repositories { mavenCentral() }

    def recordbuf = '{{ maven_version }}'

    dependencies {
        implementation "{{ group }}:recordbuf-runtime:${recordbuf}"
        implementation "{{ group }}:recordbuf-json:${recordbuf}"
        implementation "{{ group }}:recordbuf-avro:${recordbuf}"
        implementation 'org.jspecify:jspecify:1.0.0'
        // Puts recordbuf_options.proto on protoc's include path.
        protobuf "{{ group }}:recordbuf-options:${recordbuf}"
    }

    protobuf {
        protoc { artifact = 'com.google.protobuf:protoc:4.36.2' }
        plugins {
            recordbuf { artifact = "{{ group }}:recordbuf-generator:${recordbuf}:all@jar" }
        }
        generateProtoTasks {
            all().configureEach { task ->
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
- **JSON Schema.** Pass the plugin parameter `jsonschema=on` (and optionally `jsonschema_version=2020-12`). It needs no extra dependency: the output is a `.schema.json` file. See [JSON Schema bridge](../reference/json-schema.md).
- **Align versions with the BOM.** Add `implementation(platform("{{ group }}:recordbuf-bom:$recordbuf"))` and drop the version from the `recordbuf-*` and `jspecify` dependencies. See [recordbuf-bom](../modules/bom.md).
- **The `-all` jar needs a `java` on the `PATH`.** The Gradle plugin runs it with the same JDK that launches `protoc`.
