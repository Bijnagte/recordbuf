package io.github.bijnagte.petstore.scenarios;

/**
 * The reasons a scenario is disabled in the Quarkus bindings. Each names its entry in {@code
 * docs/known-findings.md} (the heading is the anchor), so a skipped scenario always leads to its
 * explanation.
 */
final class QuarkusGaps {

  private QuarkusGaps() {}

  static final String ONEOF_INPUT =
      "Gap: SmallRye GraphQL reads a oneof input flat (kind: String plus one field per member),"
          + " not as a @oneOf kind, and reports a binding failure with no input path. See"
          + " docs/known-findings.md, 'SmallRye GraphQL reads a oneof input flat'";

  static final String MAP_INPUT =
      "Gap: SmallRye GraphQL cannot bind a Map field of a record input type (fixed on SmallRye"
          + " main only). See docs/known-findings.md, 'SmallRye GraphQL cannot bind a Map field of"
          + " a record input type'";

  static final String GRPC_DECODE_STATUS =
      "Gap: Quarkus's gRPC server fails an undecodable request with INTERNAL. See"
          + " docs/known-findings.md, 'Quarkus's gRPC server fails an undecodable request with"
          + " INTERNAL'";
}
