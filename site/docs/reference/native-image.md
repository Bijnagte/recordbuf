---
icon: material/chip
---
#:material-chip: Native image

The generated records, their Jackson annotations and the Avro wrappers are found by name at run time: Jackson reads a record's components and creators by reflection, Bean Validation reads its fields, and Avro's `SpecificData` instantiates a wrapper from its class name and reads its `MODEL$` and `SCHEMA$` fields. A GraalVM native image only keeps what it is told about, so every project that builds one has to register these classes. recordbuf writes that metadata for you.

It is opt-in. Set `nativeImage = true` in the `recordbuf` block of the [Gradle plugin](../setup/gradle.md) or `<nativeImage>true</nativeImage>` in the [Maven plugin](../setup/maven.md), or pass the plugin parameter `native_image=on` (or `--native-image` on the [command line](../setup/cli.md)); there is no file option, because building a native image is a decision of the build, not of a proto file.

## What is written

For each proto file the generator writes two files under the plugin's output directory:

```
META-INF/native-image/recordbuf-generated/<java package path>/<file stem>/reachability-metadata.json
META-INF/native-image/recordbuf-generated/<java package path>/<file stem>/native-image.properties
```

The path is the file's Java package (with any `package_suffix`) and its stem, so the files of different protos never collide on a class path. Two files of one request that would write the same directory fail generation.

`reachability-metadata.json` registers, with all declared constructors, methods and fields:

- every generated message record, nested ones included,
- the value record of each oneof case that is not a message or enum of its own, and
- the entry record of each map field.

When the Avro bridge is on for the file, it also registers each generated Avro wrapper (and the carrier classes for the shared unknown-field, oneof-value, map-entry and dynamic well-known-type records) with its constructors and its `MODEL$` and `SCHEMA$` fields. In [native mode](bindings.md#native-mode) the same is done for the `SpecificCompiler` classes, with constructors only.

`native-image.properties` is written only when the Avro bridge is on. Each wrapper and carrier builds its Avro model, and a native-mode class a `SpecificDatumReader`, in its static initializer, and GraalVM would run that initializer while it builds the image, which fails on the reader's build-time thread. The file therefore carries `--initialize-at-run-time` for each of those classes, by its class name (not its package, which would also reach every subpackage and every other class in it).

## Getting it onto the class path

native-image reads the files from the class path, so they must end up in your resources.

With the [Gradle plugin](../setup/gradle.md) there is nothing to do: every file that is not Java, `META-INF/native-image/**` included, is written to `build/generated/resources/recordbuf/<sourceSet>`, which is registered as a resource directory of its source set.

The [Maven plugin](../setup/maven.md#where-the-output-goes) does the same: it writes them to `target/generated-resources/recordbuf` and registers that as a resource directory, so there is nothing to do there either.

With any other build, the files are written next to the generated sources, not into a resource directory, so copy `META-INF/native-image/**` from the plugin output into the resources, the way you would a GraphQL schema or a JSON Schema. With the protobuf Gradle plugin:

```groovy
tasks.named('processResources') {
    from(layout.buildDirectory.dir('generated/sources/proto/main/recordbuf')) {
        include 'META-INF/native-image/**'
    }
    dependsOn 'generateProto'
}
```

## What the libraries bring

The runtime modules carry their own metadata, so an application needs nothing for them: `recordbuf-json` registers the Jackson serializers and deserializers that records name in their annotations, and `recordbuf-graphql` registers the message bundles graphql-java reads when it reports an error and the `scalars.graphqls` and `federation.graphqls` schema resources it loads.
