# Tutorial

This takes about ten minutes. You write one `.proto`, generate Java records from it with the released plugin, and check a protobuf round trip, a JSON round trip, and schema evolution. It uses release `{{ maven_version }}` (libraries from Maven Central, the plugin zip from the GitHub release) and needs a JDK 25 and Gradle (the wrapper is fine).{% if not has_windows %} There is no Windows plugin zip in this release, so on Windows use WSL.{% endif %}

## 1. Create the project

```text
greeting/
  settings.gradle.kts
  build.gradle.kts
  src/main/proto/tutorial/v1/greeting.proto
  src/main/java/app/Main.java
```

`settings.gradle.kts`:

```kotlin
rootProject.name = "greeting"
```

`build.gradle.kts` is the [Gradle recipe](setup/gradle.md) (Kotlin DSL) plus a task to run the example:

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
            builtins { remove("java") }
            plugins { create("recordbuf") }
        }
    }
}

tasks.register<JavaExec>("run") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "app.Main"
}
```

## 2. Write the schema

`src/main/proto/tutorial/v1/greeting.proto`:

```proto
syntax = "proto3";

package tutorial.v1;

import "google/protobuf/timestamp.proto";

option java_package = "com.example.greeting";

message Greeting {
  string text = 1;
  google.protobuf.Timestamp sent_at = 2;
  repeated string tags = 3;
  oneof audience {
    string user = 4;
    string group = 5;
  }
}
```

Nothing here is recordbuf-specific. Any existing `.proto` works the same way.

## 3. Generate

```bash
./gradlew generateProto
```

The records are written to `build/generated/sources/proto/main/recordbuf`. `Greeting` is a Java `record` with a builder. `sent_at` is a `java.time.Instant`, `tags` is a `List<String>`, and the oneof is a sealed interface, `Greeting.Audience`, with a case per member.

## 4. Use the records

`src/main/java/app/Main.java`:

```java
package app;

import com.example.greeting.Greeting;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

public class Main {
  public static void main(String[] args) throws Exception {
    Greeting greeting =
        Greeting.builder()
            .text("hello")
            .sentAt(Instant.parse("2026-01-02T03:04:05Z"))
            .tags(List.of("a", "b"))
            .audience(new Greeting.Audience.UserValue("ada"))
            .build();

    // Protobuf wire format, byte-compatible with protobuf-java.
    byte[] wire = greeting.toByteArray();
    Greeting back = Greeting.fromBytes(wire);
    System.out.println("round trip equal: " + back.equals(greeting));

    // JSON through Jackson, with no extra mapping code.
    JsonMapper mapper = JsonMapper.builder().build();
    String json = mapper.writeValueAsString(greeting);
    System.out.println(json);
    System.out.println("json round trip equal: " + mapper.readValue(json, Greeting.class).equals(greeting));

    // A newer schema added field 15. This older schema does not know it, but keeps it.
    byte[] newer = Arrays.copyOf(wire, wire.length + 2);
    newer[wire.length] = (byte) (15 << 3); // tag for field 15, wire type varint
    newer[wire.length + 1] = 7;
    byte[] reEncoded = Greeting.fromBytes(newer).toByteArray();
    System.out.println("unknown field survived: " + Arrays.equals(newer, reEncoded));

    // The oneof is a sealed interface, so the switch is exhaustive.
    switch (back.audience()) {
      case Greeting.Audience.UserValue u -> System.out.println("user " + u.value());
      case Greeting.Audience.GroupValue g -> System.out.println("group " + g.value());
      case null -> System.out.println("nobody");
    }
  }
}
```

## 5. Run it

```bash
./gradlew run
```

```text
round trip equal: true
{"text":"hello","sentAt":"2026-01-02T03:04:05Z","tags":["a","b"],"audience":"user","user":"ada"}
json round trip equal: true
unknown field survived: true
user ada
```

## What just happened

- One `.proto` produced the record, its protobuf codec, its builder, and its Jackson annotations.
- The unknown field was kept in `unknownFields()` and written back on encode, so a service on the old schema does not drop data written by a service on the new one.
- No DTO or mapper sits between the wire, the JSON and your code.

## Next steps

- Turn bindings on or off, and rename things, with [Options](reference/options.md) and [Plugin parameters](reference/plugin-parameters.md).
- Add Avro, validation or GraphQL: [Bindings](reference/bindings.md).
- See the same idea in a full application: the [pet store sample](guides/petstore.md).
