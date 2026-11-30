# recordbuf-bom

The bill of materials for recordbuf. It is a platform with no code: importing it fixes the versions of the recordbuf modules and of the third-party libraries they share, so you declare each jar without a version and every copy on your classpath is the same version.

**Needed:** optional, but recommended whenever you use more than one recordbuf jar. Without it, you pin each module to the same `{{ maven_version }}` yourself, and the shared libraries resolve however your build resolves them.

## What it manages

- **Every recordbuf module** at the release version: `recordbuf-runtime`, `recordbuf-json`, `recordbuf-avro`, `recordbuf-graphql`, `recordbuf-options`, `recordbuf-generator` and `recordbuf-codegen`.
- **The third-party libraries** the modules depend on, at the versions the release is built and tested with: `protobuf-java`, `jakarta.validation-api`, `jspecify`, the Jackson 3 `jackson-databind` and `jackson-core`, `jackson-annotations`, `avro`, `graphql-java` and `federation-graphql-java-support`.

`jackson-annotations` is aligned to 2.22 rather than the 2.21 that Jackson 3 uses on its own. Avro brings Jackson 2 (`com.fasterxml.jackson`) with it, and that Jackson 2 databind needs annotations 2.22. Pinning 2.21 would downgrade the annotations under it, so the BOM takes the higher version.

The BOM only sets versions. It adds no dependencies, so the modules you declare decide what is on your classpath.

## Gradle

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

If you generate code with the protobuf Gradle plugin, the plugin's `recordbuf-generator:all@jar` is resolved in its own configuration, so the BOM does not reach it. Keep its version equal to `{{ maven_version }}`, as in the [Gradle setup](../setup/gradle.md).

## Maven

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

## Overriding a version

The BOM recommends versions; it does not lock them. In Gradle the highest version requested wins, so a higher version you declare directly beats the BOM's. To use a lower one, declare it with `strictly`. In Maven, a version written on the dependency itself overrides the imported BOM. Keep the recordbuf modules on the BOM's version, because they are built and tested together.
