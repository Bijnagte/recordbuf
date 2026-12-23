// The recordbuf Gradle plugin is an included build (KTD5), so the repository's own builds apply it by id
// with no release. This block must be first in the file.
pluginManagement {
    includeBuild("gradle-plugin")
}

rootProject.name = "recordbuf"

// Co-versioned subprojects; flat role-named dirs under the repo root
// (recordbuf-runtime -> runtime/, recordbuf-json -> json/, etc.). KTD1.
include(":recordbuf-runtime")
project(":recordbuf-runtime").projectDir = File(rootDir, "runtime")

include(":recordbuf-options")
project(":recordbuf-options").projectDir = File(rootDir, "options")

include(":recordbuf-fixtures-direct")
project(":recordbuf-fixtures-direct").projectDir = File(rootDir, "fixtures-direct")

include(":recordbuf-fixtures-native")
project(":recordbuf-fixtures-native").projectDir = File(rootDir, "fixtures-native")
include(":recordbuf-fixtures-both")
project(":recordbuf-fixtures-both").projectDir = File(rootDir, "fixtures-both")

// The codec of editions files on the oldest supported protobuf-java. Never published.
include(":recordbuf-fixtures-editions-oldest")
project(":recordbuf-fixtures-editions-oldest").projectDir = File(rootDir, "fixtures-editions-oldest")

include(":recordbuf-avro")
project(":recordbuf-avro").projectDir = File(rootDir, "avro")

include(":recordbuf-generator")
project(":recordbuf-generator").projectDir = File(rootDir, "generator")

include(":recordbuf-codegen")
project(":recordbuf-codegen").projectDir = File(rootDir, "codegen")

include(":recordbuf-json")
project(":recordbuf-json").projectDir = File(rootDir, "json")

include(":recordbuf-graphql")
project(":recordbuf-graphql").projectDir = File(rootDir, "graphql")

include(":recordbuf-grpc")
project(":recordbuf-grpc").projectDir = File(rootDir, "grpc")

include(":recordbuf-bom")
project(":recordbuf-bom").projectDir = File(rootDir, "bom")

include(":recordbuf-benchmarks")
project(":recordbuf-benchmarks").projectDir = File(rootDir, "benchmarks")

// Never published: benchmarks the converters and native Avro classes (see its build file).
include(":recordbuf-benchmarks-avro-native")
project(":recordbuf-benchmarks-avro-native").projectDir = File(rootDir, "benchmarks-avro-native")
