# recordbuf-generator

The protoc plugin itself, `protoc-gen-recordbuf`. It reads a `CodeGeneratorRequest` from standard input and writes a `CodeGeneratorResponse` to standard output, like any protoc plugin. It is a build-time tool and never goes on your application's classpath.

Get it as:

- a platform zip with a bundled Java runtime, from the [GitHub release]({{ release_url }}),
- the signed executable jar, [`recordbuf-generator-{{ maven_version }}-all.jar`]({{ fat_jar_url }}), or
- resolved by your build tool from Maven Central: see [Build setup](../setup/index.md).

All downloads are listed on [Install and downloads](../install.md). The generator's own dependency `recordbuf-codegen` (a Java source builder and renderer) is pulled in by the library jar and is not something you add yourself.

Plugin parameters are in [Plugin parameters](../reference/plugin-parameters.md).
