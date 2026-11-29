# protoc directly

For shell scripts, Bazel-style setups and anything else that calls `protoc` itself. You need a current `protoc` on the `PATH` ([releases](https://github.com/protocolbuffers/protobuf/releases)).

## With a platform zip

The zip bundles its own Java runtime. Download the one for your platform from [Install and downloads](../install.md#platform-zips), then:

```bash
unzip protoc-gen-recordbuf-{{ release_version }}-osx-aarch_64.zip

protoc --plugin=protoc-gen-recordbuf="$PWD/protoc-gen-recordbuf-{{ release_version }}-osx-aarch_64/bin/protoc-gen-recordbuf" \
       --recordbuf_out=src/main/java \
       -I path/to/protos \
       path/to/protos/your.proto
```

## With the executable jar

Needs a JDK 25 on the `PATH`. See [Executable jar](../install.md#executable-jar) for the wrapper script, then run the same `protoc` command with `--plugin=protoc-gen-recordbuf=./protoc-gen-recordbuf`.

## Using `recordbuf.*` options

If your `.proto` imports `recordbuf_options.proto`, put it on the include path. The file is the only content of the `recordbuf-options` jar, so download and unzip that jar and add the directory with `-I`:

```bash
curl -LO https://repo1.maven.org/maven2/io/github/bijnagte/recordbuf/recordbuf-options/{{ maven_version }}/recordbuf-options-{{ maven_version }}.jar
mkdir -p recordbuf-options && unzip -o -d recordbuf-options recordbuf-options-{{ maven_version }}.jar

protoc --plugin=protoc-gen-recordbuf=... \
       --recordbuf_out=src/main/java \
       -I recordbuf-options -I path/to/protos \
       path/to/protos/your.proto
```

The options proto imports `google/protobuf/descriptor.proto`, which `protoc` provides itself.

## Plugin parameters

Pass them before the output directory, comma-separated: `--recordbuf_out=package_suffix=.rec,avro=off:src/main/java`. See [Plugin parameters](../reference/plugin-parameters.md).
