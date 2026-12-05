# Javadoc diff shapes recorded by U7

Plan: `2026-12-05-001-refactor-codegen-dsl-consistency-plan.md`. The shapes below are the only
generated-source differences from the U0 baseline in the files U7 migrates (GraphQL wiring and gRPC
stubs). Both come from a Javadoc argument moving from plain text to a typed doc placeholder, which
renders `{@code}` (KTD8). All of `config/diff-shapes/U7.sed` is applied by
`config/generated-source-diff.sh compare <baseline> <check> config/diff-shapes/U7.sed`, which is empty.

## U7-1: GraphQL `configure` names the proto file as `{@code}`

`GraphQlWiringSourceMapping.render` builds the `configure` Javadoc with `@S0` for the file name
instead of text arguments. Google Java Format reflows the longer comment, so a comment that fitted on
one line can wrap, and a wrapped one wraps at a different place.

Before:

```java
  /** Registers the data fetchers, type resolvers and enum values of annotations.proto. */
```

After:

```java
  /** Registers the data fetchers, type resolvers and enum values of {@code annotations.proto}. */
```

Wrapped after:

```java
  /**
   * Registers the data fetchers, type resolvers and enum values of {@code
   * avro_wkt_repeated_structured.proto}.
   */
```

Normalization (`config/diff-shapes/U7.sed`): the whole comment is joined, folded back to the
one-line form and stripped of `{@code }`:

```sed
/^ *\/\*\*$/{
N
/\n *\* Registers the data fetchers, type resolvers/{
:join
/\*\/$/!{
N
b join
}
s/\n *\*\/$/ *\//
s/^ *\/\*\*\n *\* /  \/** /
s/\n *\* / /g
s/\{@code ([^}]*)\}/\1/
}
}
s/^( *\/\*\* Registers the data fetchers.* of )\{@code ([^}]*)\}\./\1\2./
```

## U7-2: gRPC method Javadoc names the rpc as `{@code}`

`GrpcServiceSourceMapping` builds the fallback Javadoc of the descriptor accessor, the server base
class method and the stub methods with `@S0` for the rpc name instead of a text argument. The lines
stay short, so nothing reflows.

Before:

```java
  /** The descriptor of the PlaceOrder rpc. */
    /** The PlaceOrder rpc. */
```

After:

```java
  /** The descriptor of the {@code PlaceOrder} rpc. */
    /** The {@code PlaceOrder} rpc. */
```

Normalization:

```sed
s/\{@code ([A-Za-z0-9_]+)\} rpc\./\1 rpc./
```
