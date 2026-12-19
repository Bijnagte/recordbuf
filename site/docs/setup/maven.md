# Maven

Uses [`protobuf-maven-plugin`](https://ascopes.github.io/protobuf-maven-plugin/) (`io.github.ascopes`), which downloads `protoc` from Maven Central and runs plugins on your `.proto` files in `src/main/protobuf` (or `src/main/proto`).

`protoc` can only run an executable file as a plugin, and the generator is a per-platform zip on the GitHub release, not on Maven Central. The build downloads and unpacks the zip for the build machine's platform, and runs its launcher through a two-line wrapper script.

## 1. Add the wrapper script

Create `tools/protoc-gen-recordbuf` and make it executable (`chmod +x tools/protoc-gen-recordbuf`, and commit it as executable):

```sh
#!/bin/sh
exec "$RECORDBUF_HOME/bin/protoc-gen-recordbuf" "$@"
```

The `pom.xml` below passes the unpacked zip's location in `RECORDBUF_HOME`. The path goes through the environment, because `protobuf-maven-plugin` copies the script before it runs, and the launcher needs the `lib/` directory next to it.

## 2. Configure the build

```xml
<properties>
  <maven.compiler.release>25</maven.compiler.release>
  <recordbuf.version>{{ maven_version }}</recordbuf.version>
  <!-- Where the release zip is unpacked; its top directory is named for the platform. -->
  <recordbuf.home>${project.build.directory}/recordbuf/protoc-gen-recordbuf-${recordbuf.version}-${os.detected.classifier}</recordbuf.home>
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
  <extensions>
    <!-- Sets ${os.detected.classifier} (osx-aarch_64, linux-x86_64, ...), the zip's platform name. -->
    <extension>
      <groupId>kr.motd.maven</groupId>
      <artifactId>os-maven-plugin</artifactId>
      <version>1.7.1</version>
    </extension>
  </extensions>
  <plugins>
    <!-- Downloads the generator's release zip from GitHub and unpacks it into target/. -->
    <plugin>
      <groupId>com.googlecode.maven-download-plugin</groupId>
      <artifactId>download-maven-plugin</artifactId>
      <version>1.13.0</version>
      <executions>
        <execution>
          <id>fetch-recordbuf-generator</id>
          <phase>initialize</phase>
          <goals><goal>wget</goal></goals>
          <configuration>
            <url>https://github.com/Bijnagte/recordbuf/releases/download/v${recordbuf.version}/protoc-gen-recordbuf-${recordbuf.version}-${os.detected.classifier}.zip</url>
            <unpack>true</unpack>
            <outputDirectory>${project.build.directory}/recordbuf</outputDirectory>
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
          <RECORDBUF_HOME>${recordbuf.home}</RECORDBUF_HOME>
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

!!! note "Platforms and the JDK"
    {% if has_windows %}The release has zips for Linux, macOS and Windows. This recipe was run on macOS and Linux: its wrapper is a shell script, and on Windows the zip's launcher is `protoc-gen-recordbuf.bat`, so use WSL or write a `.bat` wrapper (not tried here).{% else %}This release has zips for Linux and macOS, Intel and ARM, and none for Windows, so on Windows run the build under WSL.{% endif %} The zip bundles its own Java runtime, so the generator needs no JDK. The build still needs a JDK 25 to compile the generated records.

## Variations

- **Plugin parameters.** Add `<options>avro=off</options>` to the `<plugin kind="url">` element. See [Plugin parameters](../reference/plugin-parameters.md).
- **Keep protobuf-java classes too.** Remove `<javaEnabled>false</javaEnabled>` and add `com.google.protobuf:protobuf-java` as a dependency. Needed for the `protobuf_java` [interop](../guides/protobuf-java.md).
- **GraphQL.** Add `recordbuf-graphql` and the parameter `graphql=on`, and put the schema on the classpath as shown under [Generated files that are not Java](#generated-files-that-are-not-java).
- **gRPC.** If a `.proto` declares a `service`, add `recordbuf-grpc`: its [gRPC stubs](../reference/grpc.md) are generated by default. Add the parameter `grpc=off` to skip them.
- **Align versions with the BOM.** Import `recordbuf-bom` in `<dependencyManagement>` (`<type>pom</type>`, `<scope>import</scope>`) and drop the `<version>` from the `recordbuf-*` and `jspecify` dependencies. See [recordbuf-bom](../modules/index.md#recordbuf-bom).
- **JSON Schema.** Add the parameter `jsonschema=on` (and optionally `jsonschema_version=2020-12`). It needs no extra dependency: the output is a `.schema.json` file, which goes on the classpath as shown below. See [JSON Schema bridge](../reference/json-schema.md).

## Generated files that are not Java

protoc writes every generated file into `target/generated-sources/protobuf`, the GraphQL schema
(`.graphqls`), the JSON Schema (`.schema.json`) and the [native-image metadata](../reference/native-image.md)
included. Maven compiles the Java there but does not package the other files, so a jar built with
`graphql=on`, `jsonschema=on` or `native_image=on` would leave them out. Register the directory as a
resource directory too, without its Java sources, by adding this to `<plugins>`:

```xml
<plugin>
  <groupId>org.codehaus.mojo</groupId>
  <artifactId>build-helper-maven-plugin</artifactId>
  <version>3.6.1</version>
  <executions>
    <execution>
      <id>add-recordbuf-resources</id>
      <phase>generate-resources</phase>
      <goals><goal>add-resource</goal></goals>
      <configuration>
        <resources>
          <resource>
            <directory>${project.build.directory}/generated-sources/protobuf</directory>
            <excludes><exclude>**/*.java</exclude></excludes>
          </resource>
        </resources>
      </configuration>
    </execution>
  </executions>
</plugin>
```

The files then land in `target/classes` and the jar under the paths the generator gives them, such as
`graphql/com/example/demo/pet.graphqls`.
