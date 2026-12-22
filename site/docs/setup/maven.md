---
icon: simple/apachemaven
---
#:simple-apachemaven: Maven

The recordbuf Maven plugin generates the records for you. It resolves `protoc` and the recordbuf generator from Maven Central, runs them on your `.proto` files, and adds the generated sources and resources to the build. You add one plugin declaration, the runtime libraries and any settings you want. No other Maven plugin, extension or per-OS profile is needed, and Maven 3.9 or newer is.

{% if not has_maven_plugin -%}
!!! note "The plugin ships with the next release"
    recordbuf {{ maven_version }} predates the Maven plugin. Until a release that includes it is on Maven Central, build it from the [repository]({{ repo_url }}) (`./gradlew mavenPluginBuild` installs it, and the recordbuf libraries it needs, in your local Maven repository) and use the version that prints.
{%- endif %}

## Set up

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
    <plugin>
      <groupId>{{ group }}</groupId>
      <artifactId>recordbuf-maven-plugin</artifactId>
      <version>${recordbuf.version}</version>
      <executions>
        <execution>
          <goals>
            <goal>generate</goal>
            <goal>generate-test</goal>
          </goals>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

Put your protos in `src/main/proto` (and `src/test/proto` for the tests, which the `generate-test` goal handles) and run `mvn compile`. Generation runs in the `generate-sources` phase, and the records are compiled with your code. Leave out `generate-test` if you have no test protos: a goal with no `.proto` files to read does nothing.

The runtime libraries are yours to declare, as above: the plugin does not add them. Which ones you need depends on the bindings you turn on; see [Which libraries do I need?](index.md#which-libraries-do-i-need). `recordbuf_options.proto` and the well-known types are importable with no setup, so a proto can `import "recordbuf_options.proto";` without the `recordbuf-options` jar.

## Settings

Settings go in the plugin's `<configuration>`, for every execution, or inside one `<execution>` to apply to that one only.

```xml
<configuration>
  <graphql>true</graphql>
  <jsonSchema>true</jsonSchema>
  <packageSuffix>.rec</packageSuffix>
  <!-- Add a proto directory, or replace src/main/proto: each one is an import root. -->
  <protoSourceDirectories>
    <directory>${project.basedir}/src/main/proto</directory>
    <directory>${project.basedir}/../shared-proto</directory>
  </protoSourceDirectories>
  <!-- Also generate protoc's own Java classes and the Interop converter. -->
  <protoMode>both</protoMode>
  <!-- Any plugin parameter without a typed setting. -->
  <options>
    <option>view_suffix=Shape</option>
  </options>
</configuration>
```

- **Typed settings.** Each [plugin parameter](../reference/plugin-parameters.md) with a switch or a value has a setting of the same meaning: `avro`, `avroLogicalTypes`, `avroMode`, `protoMode`, `graphql`, `graphqlPlainTypes`, `grpc`, `jsonSchema`, `jsonSchemaVersion`, `micronautSerde`, `nativeImage`, `packageSuffix`, `viewPrefix` and `viewSuffix`. Switches take `true` and `false`, not `on` and `off`. A setting you do not set passes nothing, so the generator's own default applies. Each one is also a property you can pass on the command line: `-Drecordbuf.graphql=true`, `-Drecordbuf.packageSuffix=.rec`. The [parameter table](../reference/plugin-parameters.md) names the setting for each parameter.
- **`options`.** Passes a plugin parameter as it is written in the table, as `key=value`, for any parameter the typed settings do not cover. A raw option wins over a typed setting with the same key.
- **`protoMode`.** `direct` (the default), `native` or `both`. `both` also writes protoc's built-in Java classes for your protos and a nested `Interop` converter per message, for the [protobuf-java interop](../guides/protobuf-java.md); `native` writes those without the recordbuf codec. When unset, `native` and `both` default `packageSuffix` to `.rec` so the records and those classes do not share a package.
- **`avroMode`.** `direct` (the default) or `native`: Avro wrappers, or Avro's own `SpecificCompiler` classes plus converters.
- **`protoSourceDirectories`.** Defaults to `src/main/proto` (`src/test/proto` for `generate-test`). Each directory is an import root. A directory that does not exist, or holds no `.proto` file, is skipped.
- **`protocVersion`.** The `protoc` the plugin runs. It defaults to the protobuf version this plugin release was built with. With `protoMode` `native` or `both`, set it to match an older protobuf-java on your classpath; see [protobuf-java versions](../guides/protobuf-java.md#protobuf-java-versions).
- **Include-only protos.** To import protos you do not want to generate, list their directories in `includeDirectories`. To import them from a jar, unpack it first, for example with `maven-dependency-plugin:unpack` in the `generate-sources` phase, and list the directory.
- **A different generator or `protoc`.** The plugin resolves the `recordbuf-generator` that matches its own version and the `protoc` executable for the build machine's platform. To use another generator version, declare it on the plugin, which replaces the default. To use a `protoc` you installed, set `<protoc>`.

```xml
<plugin>
  <groupId>{{ group }}</groupId>
  <artifactId>recordbuf-maven-plugin</artifactId>
  <version>${recordbuf.version}</version>
  <dependencies>
    <dependency>
      <groupId>{{ group }}</groupId>
      <artifactId>recordbuf-generator</artifactId>
      <version>x.y.z</version>
    </dependency>
  </dependencies>
  <configuration>
    <protoc>/opt/protoc/bin/protoc</protoc>
  </configuration>
</plugin>
```

## Where the output goes

The `generate` goal (phase `generate-sources`) writes to `target/`, and registers what it wrote itself, so your `pom.xml` needs no `build-helper-maven-plugin` for it. The `generate-test` goal (phase `generate-test-sources`) does the same for the test source set.

| Output | Directory (`generate`) | Registered as |
|---|---|---|
| Generated records, codecs and the Java for the other bridges | `target/generated-sources/recordbuf` | compile source root |
| protoc's Java classes (only with `protoMode` of `native` or `both`) | `target/generated-sources/recordbuf-protobuf-java` | compile source root |
| Every file that is not Java: `.graphqls`, `.schema.json`, `META-INF/native-image/**` | `target/generated-resources/recordbuf` | resources |

`generate-test` writes to `target/generated-test-sources/recordbuf`, `target/generated-test-sources/recordbuf-protobuf-java` and `target/generated-test-resources/recordbuf`, and registers them as test source roots and test resources. The resources are on the classpath and in the jar with no copy step. When a run generates, it deletes its output directories first, so the output of a deleted proto goes away with it. A run whose inputs did not change since the last one (the protos and include protos, the settings, the generator and `protoc`) and whose files are all still there generates nothing and says `up to date`, so an unchanged build does not make the compiler recompile the generated sources. `-Drecordbuf.force=true` generates anyway. Because every run deletes its outputs, two executions of the plugin must not share an output directory: give a second execution its own `javaOutputDirectory`, `resourcesOutputDirectory` and `protobufJavaOutputDirectory`, or the build fails and names the directory.

The plugin also sets the project property `recordbuf.protoc.executable` to the `protoc` it ran, so a later step of your build, such as an `exec-maven-plugin` execution, can run the same one.

## Which Java runs the generator

The generator needs Java 25 or newer: any later JDK works too. The plugin runs it in a separate JVM, started with the flags the generator declares, so the plugin itself runs on whatever JDK runs Maven, from 17. By default the generator uses that same JDK, so run Maven on JDK 25 or newer. To run Maven on an older JDK, point the plugin at a JDK 25 or newer with `<javaExecutable>` (or `-Drecordbuf.java=...`). The plugin checks the version before it starts the generator and fails with that hint when it is too old. You need a JDK 25 or newer to compile the generated records too.

## Variations

- **GraphQL.** Add `recordbuf-graphql` and set `<graphql>true</graphql>`. The schema lands in the resources.
- **gRPC.** If a `.proto` declares a `service`, add `recordbuf-grpc`: its [gRPC stubs](../reference/grpc.md) are generated by default. Set `<grpc>false</grpc>` to skip them.
- **JSON Schema.** Set `<jsonSchema>true</jsonSchema>` (and optionally `<jsonSchemaVersion>2020-12</jsonSchemaVersion>`). It needs no extra dependency: the output is a `.schema.json` file. See [JSON Schema bridge](../reference/json-schema.md).
- **Align versions with the BOM.** Import `recordbuf-bom` in `<dependencyManagement>` (`<type>pom</type>`, `<scope>import</scope>`) and drop the `<version>` from the `recordbuf-*` and `jspecify` dependencies. The BOM does not reach the plugin, whose version you set yourself. See [recordbuf-bom](../modules/index.md#recordbuf-bom).
- **Windows, Linux and macOS.** The generator and `protoc` are ordinary Maven Central artifacts, and the plugin picks the `protoc` for the build machine itself, so the same `pom.xml` runs on all three.
- **Skip generation.** `-Drecordbuf.skip=true`.
- **Offline or behind a proxy.** The plugin, the generator and `protoc` all come from your repositories, so mirror them like any other dependency.

## Already using `protobuf-maven-plugin`

Projects that generate through [`protobuf-maven-plugin`](https://ascopes.github.io/protobuf-maven-plugin/) (`io.github.ascopes`) can move to the recordbuf plugin and drop a lot of build: the `download-maven-plugin` execution that fetched the generator's release zip, the `os-maven-plugin` extension, the committed `tools/protoc-gen-recordbuf` wrapper script (which was never tried on Windows), the `RECORDBUF_HOME` environment variable and the `recordbuf-options` import dependency. The recordbuf plugin does not need any of them, and replaces the `<plugin kind="url">` entry: its options become [settings](#settings), for example `<options>avro=off</options>` becomes `<avro>false</avro>`.

The two plugins can also be applied to the same project, because their output directories and goal names do not clash. A common split is to leave protoc's Java classes to `protobuf-maven-plugin` and let recordbuf generate the records, with `protoMode` left at `direct`.
