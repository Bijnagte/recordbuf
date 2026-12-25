---
title: "Opt-in JSON Schema FormatBridge: a lenient schema of the Jackson JSON, verified against the goldens"
module: "bijnagte.recordbuf.plugin.jsonschema.JsonSchemaBridge"
problem_type: design_pattern
component: tooling
severity: medium
date: "2026-11-29"
last_refreshed: 2026-12-01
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

- **The schema describes what Jackson accepts, not what the proto allows.** Objects stay open, `required` comes only from `not_null`/`not_blank`/`not_empty`, and every form Jackson reads is allowed (a FieldMask as array or string). A Duration is text with a `pattern`, because the `duration` format has no fractions or signs. A presence field and every oneof member also accept `null`.
- **The golden suite is the oracle.** `JsonSchemaGoldenValidationTest` validates each applicable `.jackson.json` golden and the live output of the built record against its schema. Goldens are frozen, so a failure there is a schema bug. No schema goldens exist: validation catches a wrong schema without a reviewed file per fixture.
- **`@Pattern` matches the whole value, JSON Schema `pattern` searches it.** A compatible pattern is wrapped as `^(?:...)$`. A flagged pattern, or one using Java-only syntax (`JsonSchemaConstraints.isEcmaCompatible`), is dropped. `past`, `future` and `valid` produce nothing. The record's Jakarta validation stays authoritative for all of them.
- **Oneofs are flat, with a discriminator.** At-most-one is `not(allOf(present(a), present(b)))` per pair and the discriminator rule is `if/then` per member; `present` means required and not `null`. The pair count grows with the square of the member count.
- **References are relative file paths plus `#/$defs/<proto path>`.** A reference into a file that gets no schema fails generation, because it would dangle.
- **Test lookup needs no extra emission.** A record class maps to the schema file in its package directory whose `$defs` holds its nested name (`JsonSchemaRegistry.forRecord`).
- **networknt json-schema-validator 3.x runs on Jackson 3**, the line the build pins, so it fits at test scope with no second Jackson. Format assertions must be switched on (`formatAssertionsEnabled`) for `email` and `date-time` to be checked.

## Adding a spec version

Add a `JsonSchemaVersion` constant with its `$schema` URI, then handle it in the `switch` in `JsonSchemaGenerator.defsKeyword` (draft-07 uses `definitions`) and wherever a keyword differs. Add its metaschema to `JsonSchemaMetaschemaTest`.
