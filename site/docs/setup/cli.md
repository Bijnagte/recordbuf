---
icon: material/console
---
#:material-console: Command line

The plugin zip is also a command line tool, so you can try recordbuf without installing `protoc` or wiring a build. It carries its own `protoc` and Java runtime.

!!! note "Where the commands run"
    The CLI ships in the platform zips (and the fat jar) of releases that include it. Download the zip for your platform from [Install and downloads](../install.md#the-plugin-protoc) and unzip it. The launcher is `bin/protoc-gen-recordbuf` (`.bat` on Windows).

## Generate

```bash
protoc-gen-recordbuf generate path/to/protos --out src/main/java
```

Pass `.proto` files or directories. A directory is scanned recursively and is its own include root, so imports between its files resolve. The well-known types and `recordbuf_options.proto` are provided for you: `import "recordbuf_options.proto";` works with no `-I` flag. Add more roots with `-I <dir>`.

The output is the same set of files `protoc --recordbuf_out` writes, in the same layout. Existing files are overwritten.

## Verify

```bash
protoc-gen-recordbuf verify path/to/protos
```

`verify` checks the input all the way through generation (protoc parsing and linking, then the generator's own validation of options and bridges, then rendering) without formatting anything or writing a file. It exits non-zero with the first error. It is faster than `generate`, and a good fit for a pre-commit hook or a CI check.

It does not compile the generated Java, and it skips google-java-format, so a generator bug that emits unparsable Java would not show up. The generator stops at the first error it finds.

## Options

Both commands take the same options. The bridge flags are three-valued: leave one out and the generator's default applies, give it bare to turn it on, or give `=false` to turn it off.

| Option | Plugin parameter |
|---|---|
| `--avro[=false]` | `avro` |
| `--avro-logical-types[=false]` | `avro_logical_types` |
| `--proto-mode <direct\|native\|both>` | `proto_mode` |
| `--avro-mode <direct\|native>` | `avro_mode` |
| `--graphql[=false]` | `graphql` |
| `--graphql-plain-types <Type+Type>` | `graphql_plain_types` |
| `--grpc[=false]` | `grpc` |
| `--jackson[=false]` | `jackson` |
| `--jsonschema[=false]` | `jsonschema` |
| `--jsonschema-version <version>` | `jsonschema_version` |
| `--native-image[=false]` | `native_image` |
| `--package-suffix <suffix>` | `package_suffix` |
| `--micronaut-serde[=false]` | `micronaut_serde` (experimental) |
| `--opt <key=value>` | any plugin parameter, passed through. It wins over a named flag for the same key. |

See [Plugin parameters](../reference/plugin-parameters.md) for what each one does. Other flags: `-I`/`--include <dir>`, `--protoc <path>`, `-v`/`--verbose`, `--help` and `--version`.

## Which protoc

The CLI uses, in order:

1. the `--protoc <path>` you pass (it is an error if that one does not run),
2. the `protoc` bundled in the zip, extracted on first use to your per-user cache (`~/Library/Caches/recordbuf` on macOS, `$XDG_CACHE_HOME` or `~/.cache/recordbuf` on Linux, `%LOCALAPPDATA%\recordbuf\cache` on Windows), falling back to the temp directory if that cannot be used,
3. `protoc` on your `PATH`.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | Success |
| 1 | `protoc` rejected the input, the generator failed, or no `protoc` could be run |
| 2 | Usage error (a bad flag, a missing input path, a missing `--out`) |

## As a protoc plugin

Nothing changes for `protoc`: it runs the same executable with no arguments and the request on stdin, and the executable still answers as a plugin. See [protoc directly](protoc.md).
