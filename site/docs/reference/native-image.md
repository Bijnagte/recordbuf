# Native image

The generated records, their Jackson annotations and the Avro twins are found by name at run time: Jackson reads a record's components and creators by reflection, Bean Validation reads its fields, and Avro's `SpecificData` instantiates a twin from its class name. A GraalVM native image only keeps what it is told about, so every project that builds one has to register these classes. recordbuf writes that metadata for you.

It is opt-in. Pass the plugin parameter `native_image=on` (or `--native-image` on the [command line](../setup/cli.md)); there is no file option, because building a native image is a decision of the build, not of a proto file.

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

When the Avro bridge is on for the file, it also registers each generated Avro twin (and the shared unknown-field and dynamic well-known-type twins) with its constructors.

`native-image.properties` is written only when the Avro bridge is on. Each twin builds an Avro `SpecificDatumReader` in its static initializer, and GraalVM would run that initializer while it builds the image, which fails on the reader's build-time thread. The file therefore carries `--initialize-at-run-time` for each twin, by its class name (not its package, which would also reach every subpackage and every other class in it).

## Copy it into your resources

The files are written next to the generated sources, not into any resource directory. native-image reads them from the class path, so your build has to copy `META-INF/native-image/**` from the plugin output into the resources, the way it already copies a GraphQL schema or a JSON Schema. In Gradle:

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
