# Plugin parameters

Pass these as comma-separated `key=value` pairs, e.g. `--recordbuf_out=package_suffix=.rec,avro=off:src/main/java`.

| Parameter | Effect |
|---|---|
| `package_suffix=.rec` | Appends a suffix to every file's Java package, so records can live next to protobuf-java classes generated from the same `.proto`. |
| `avro=on\|off` | Global default for the Avro bridge (built-in default: **on**). A per-file `recordbuf.avro` option overrides it. |
| `graphql=on\|off` | Global default for the GraphQL bridge (built-in default: **off**). A per-file `recordbuf.graphql` option overrides it. |
