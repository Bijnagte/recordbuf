# Maven

Uses [`protobuf-maven-plugin`](https://ascopes.github.io/protobuf-maven-plugin/) (`io.github.ascopes`), which downloads `protoc` from Maven Central and runs plugins on your `.proto` files in `src/main/protobuf` (or `src/main/proto`).

`protoc` can only run an executable file as a plugin, so the build copies the executable jar from Central and runs it through a two-line wrapper script.

## 1. Add the wrapper script

Create `tools/protoc-gen-recordbuf` and make it executable (`chmod +x tools/protoc-gen-recordbuf`, and commit it as executable):

```sh
#!/bin/sh
exec java -jar "$RECORDBUF_GENERATOR_JAR" "$@"
```

The `pom.xml` below passes the jar's location in `RECORDBUF_GENERATOR_JAR`. The path goes through the environment, because `protobuf-maven-plugin` copies the script before it runs and a path relative to the script would break.

## 2. Configure the build

```xml
<properties>
  <maven.compiler.release>25</maven.compiler.release>
  <recordbuf.version>{{ maven_version }}</recordbuf.version>
</properties>

<dependencies>
  <dependency>
    <groupId>{{ group }}</groupId>
    <artifactId>recordbuf-runtime</artifactId>
    <version>${recordbuf.version}</version>
  </dependency>
  <dependency>
    <groupId>{{ group }}</groupId>
    <artifactId>recordbuf-json</artifactId>
    <version>${recordbuf.version}</version>
  </dependency>
  <dependency>
    <groupId>{{ group }}</groupId>
    <artifactId>recordbuf-avro</artifactId>
    <version>${recordbuf.version}</version>
  </dependency>
  <dependency>
    <groupId>org.jspecify</groupId>
    <artifactId>jspecify</artifactId>
    <version>1.0.0</version>
  </dependency>
</dependencies>

<build>
  <plugins>
    <!-- Copies the executable generator jar from Maven Central into target/. -->
    <plugin>
      <groupId>org.apache.maven.plugins</groupId>
      <artifactId>maven-dependency-plugin</artifactId>
      <version>3.8.1</version>
      <executions>
        <execution>
          <id>fetch-recordbuf-generator</id>
          <phase>initialize</phase>
          <goals><goal>copy</goal></goals>
          <configuration>
            <artifactItems>
              <artifactItem>
                <groupId>{{ group }}</groupId>
                <artifactId>recordbuf-generator</artifactId>
                <version>${recordbuf.version}</version>
                <classifier>all</classifier>
                <type>jar</type>
                <destFileName>recordbuf-generator-all.jar</destFileName>
                <outputDirectory>${project.build.directory}/recordbuf</outputDirectory>
              </artifactItem>
            </artifactItems>
          </configuration>
        </execution>
      </executions>
    </plugin>

    <plugin>
      <groupId>io.github.ascopes</groupId>
      <artifactId>protobuf-maven-plugin</artifactId>
      <version>5.1.13</version>
      <configuration>
        <protoc kind="binary-maven">
          <version>4.36.2</version>
        </protoc>
        <!-- Only recordbuf records are wanted, not protobuf-java classes. -->
        <javaEnabled>false</javaEnabled>
        <plugins>
          <plugin kind="url">
            <url>file://${project.basedir}/tools/protoc-gen-recordbuf</url>
          </plugin>
        </plugins>
        <environmentVariables>
          <RECORDBUF_GENERATOR_JAR>${project.build.directory}/recordbuf/recordbuf-generator-all.jar</RECORDBUF_GENERATOR_JAR>
        </environmentVariables>
        <!-- Puts recordbuf_options.proto on protoc's include path. -->
        <importDependencies>
          <dependency>
            <groupId>{{ group }}</groupId>
            <artifactId>recordbuf-options</artifactId>
            <version>${recordbuf.version}</version>
          </dependency>
        </importDependencies>
      </configuration>
      <executions>
        <execution>
          <goals><goal>generate</goal></goals>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

Run `mvn compile`. The generated records are in `target/generated-sources/protobuf` and are compiled with your code.

!!! warning "Do not use the `jvm-maven` plugin kind"
    `protobuf-maven-plugin` can run a Maven artifact as a pure-Java plugin (`kind="jvm-maven"`). With the recordbuf generator that fails at startup, because the plugin puts the modular jars on the module path next to the executable jar, and the JVM rejects the split packages. The wrapper script above avoids it.

## Variations

- **Plugin parameters.** Add `<options>avro=off</options>` to the `<plugin kind="url">` element. See [Plugin parameters](../reference/plugin-parameters.md).
- **Keep protobuf-java classes too.** Remove `<javaEnabled>false</javaEnabled>` and add `com.google.protobuf:protobuf-java` as a dependency. Needed for the `protobuf_java` [interop](../guides/protobuf-java.md).
- **GraphQL.** Add `recordbuf-graphql` and the parameter `graphql=on`.
- **Align versions with the BOM.** Import `recordbuf-bom` in `<dependencyManagement>` (`<type>pom</type>`, `<scope>import</scope>`) and drop the `<version>` from the `recordbuf-*` and `jspecify` dependencies. See [recordbuf-bom](../modules/bom.md).
- **JSON Schema.** Add the parameter `jsonschema=on` (and optionally `jsonschema_version=2020-12`). It needs no extra dependency: the output is a `.schema.json` file. See [JSON Schema bridge](../reference/json-schema.md).
