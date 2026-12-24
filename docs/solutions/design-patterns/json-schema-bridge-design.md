---
title: "Opt-in JSON Schema FormatBridge: output and input definitions of the Jackson JSON, verified against the records"
module: "bijnagte.recordbuf.plugin.jsonschema.JsonSchemaBridge"
problem_type: design_pattern
component: tooling
severity: medium
date: "2026-11-29"
last_refreshed: 2026-12-24
category: docs/solutions/design-patterns
applies_when:
  - "Changing the .schema.json output of JsonSchemaBridge or its constraint mapping"
  - "Adding a JSON Schema spec version"
  - "Adding another generator output that must be proven against the Jackson goldens"
tags:
  - json-schema
  - format-bridge
  - jackson
  - constraints
  - opt-in
---

# Opt-in JSON Schema FormatBridge

## Context

`JsonSchemaBridge` (`generator/src/main/java/bijnagte/recordbuf/plugin/jsonschema/JsonSchemaBridge.java`) emits one `jsonschema/<java package path>/<stem>.schema.json` per enabled proto file. It follows `GraphQlBridge`: per-file option `recordbuf.json_schema` (tag 50017) beats the `jsonschema` plugin flag beats off, a file with `recordbuf.jackson = false` fails generation, and two files claiming one output path fail generation. The spec version comes from `jsonschema_version` (`JsonSchemaVersion`, `latest` by default). The product decisions are in `docs/plans/2026-11-29-002-feat-json-schema-bridge-plan.md`.

## Guidance

- **Two definitions, one per direction.** `Pet` is what a record writes and `PetInput` what it reads, named as in GraphQL. One definition cannot be both: `priceCents` may be left out of a request and is in every response. `InputTypes` decides which messages have an input, with a JSON Schema index of its own. The decisions are in `docs/plans/2026-12-24-001-feat-json-schema-input-output-plan.md`.
- **An output's `required` follows the record component**: `!Field.isNullable()` or `not_null`. Proto presence is the wrong test, because a singular `java_type` field has none and is null when unset. `not_blank` and `not_empty` are wrong too: the constructor does not enforce them.
- **An input describes what Jackson reads, not what the proto allows.** `required` comes only from `not_null`/`not_blank`/`not_empty`, and every form that reads is allowed (a Duration as text, whole number or object). A presence field and every oneof member also accept `null`. Objects stay open in both directions.
- **The records are the oracle.** `JsonSchemaGoldenValidationTest` validates each `.jackson.json` golden and the live output against both definitions. Goldens cannot show that a definition is too loose, so `JsonSchemaMinimalRecordTest` compares `required` with the keys a minimal record writes, and `JsonSchemaReadFormsTest` checks that the input definition and Jackson agree on every form. No schema goldens exist.
- **`@Pattern` matches the whole value, JSON Schema `pattern` searches it.** A compatible pattern is wrapped as `^(?:...)$`. A flagged pattern, or one using Java-only syntax (`JsonSchemaConstraints.isEcmaCompatible`), is dropped. `past`, `future` and `valid` produce nothing. The record's Jakarta validation stays authoritative for all of them.
- **Oneofs are flat, with a discriminator.** An output is a `oneOf` of one alternative per member (`const` discriminator plus the member) and one that forbids them all with `false`; `openapi-typescript` turns it into a union that `kind` narrows. In an input, at-most-one is `not(allOf(present(a), present(b)))` per pair and the discriminator rule is `if/then` per member; `present` means required and not `null`. The pair count grows with the square of the member count.
- **References are relative file paths plus `#/$defs/<proto path>`.** A reference into a file that gets no schema fails generation, because it would dangle. An input of a message from another run is written into the referring document (`InputTypes.localInputs`), unless the message declares its usage.
- **Test lookup needs no extra emission.** A record class maps to the schema file in its package directory whose `$defs` holds its nested name (`JsonSchemaRegistry.outputOf`, `inputOf`).
- **networknt json-schema-validator 3.x runs on Jackson 3**, the line the build pins, so it fits at test scope with no second Jackson. Format assertions must be switched on (`formatAssertionsEnabled`) for `email` and `date-time` to be checked.

## Adding a spec version

Add a `JsonSchemaVersion` constant with its `$schema` URI, then handle it in the `switch` in `JsonSchemaGenerator.defsKeyword` (draft-07 uses `definitions`) and wherever a keyword differs. Add its metaschema to `JsonSchemaMetaschemaTest`.
