# recordbuf-generator

The protoc plugin itself, `protoc-gen-recordbuf`. It reads a `CodeGeneratorRequest` from standard input and writes a `CodeGeneratorResponse` to standard output, like any protoc plugin. It is a build-time tool and never goes on your application's classpath.

It is not published to Maven Central. Get it as a platform zip with a bundled Java runtime, from the [GitHub release]({{ release_url }}). The [Gradle](../setup/gradle.md) and [Maven](../setup/maven.md) recipes download and unpack it for you, and all downloads are listed on [Install and downloads](../install.md).

Plugin parameters are in [Plugin parameters](../reference/plugin-parameters.md).
