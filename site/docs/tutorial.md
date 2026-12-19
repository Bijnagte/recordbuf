# Tutorial

This takes about ten minutes. You write one `.proto`, generate Java records from it with the released plugin, and check a protobuf round trip, a JSON round trip, and schema evolution. It uses release `{{ maven_version }}` (the plugin and the libraries come from Maven Central) and needs Gradle 9 or newer (the wrapper is fine) and a Java 25 toolchain for the generator and for compiling.

## 1. Create the project

```text
greeting/
  settings.gradle.kts
  build.gradle.kts
  src/main/proto/tutorial/v1/greeting.proto
  src/main/java/app/Main.java
```

`settings.gradle.kts` adds Maven Central to the plugin repositories, because the plugin is not on the Gradle Plugin Portal yet:

```kotlin
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "greeting"
```

`build.gradle.kts` is the [Gradle recipe](setup/gradle.md) (Kotlin DSL) plus a task to run the example:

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
./gradlew generateRecordbuf
```

The records are written to `build/generated/sources/recordbuf/main/java`. `Greeting` is a Java `record` with a builder. `sent_at` is a `java.time.Instant`, `tags` is a `List<String>`, and the oneof is a sealed interface, `Greeting.Audience`, with a case per member.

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

## The same steps on a bigger schema

The [feature pages](index.md#pick-a-capability) take what you just did further, on the
[pet store]({{ repo_url }}/blob/main/samples/proto/petstore/v1/petstore.proto) schema, the worked
example every page shares. Each step here has a page there:

| In this tutorial | On the pet store |
|---|---|
| `sent_at` became an `Instant`, `tags` a `List` | [JSON](features/json.md): the JSON every type produces, and how unknown properties are kept |
| The `audience` oneof became a sealed interface | [GraphQL](features/graphql.md): the same oneof as a union and a `@oneOf` input |
| The record round-tripped through protobuf and JSON | [Avro](features/avro.md): a third format for the same record |
| The unknown field survived a decode and encode | [Evolution and compatibility](features/evolution.md): an older schema relaying a newer message |
| `Greeting` was one flat message | [Views and composition](features/views.md): one record built from several messages |
| Any value was accepted | [Validation](features/validation.md): required and constrained fields |

The pet store uses recordbuf's own options (`recordbuf_options.proto`), which the
[options reference](reference/options.md) explains, and which this tutorial did not need.

## Next steps

- Turn bindings on or off, and rename things, with [Options](reference/options.md) and [Plugin parameters](reference/plugin-parameters.md).
- Add Avro, validation or GraphQL: [Bindings](reference/bindings.md).
- See the same idea in a full application: the [pet store sample](guides/petstore.md).
