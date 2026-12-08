package io.github.bijnagte.petstore.scenarios;

/**
 * The reasons a scenario is disabled in the Quarkus bindings. Each names its entry in {@code
 * docs/known-findings.md} (the heading is the anchor), so a skipped scenario always leads to its
 * explanation.
 */
final class QuarkusGaps {

  private QuarkusGaps() {}

  static final String INPUT_TYPES =
      "Gap: SmallRye GraphQL cannot take a generated record as an input type. See"
          + " docs/known-findings.md, 'SmallRye GraphQL cannot take a generated record as an input"
          + " type'";

  static final String ONEOF =
      "Gap: SmallRye GraphQL cannot expose a oneof as a union. See docs/known-findings.md,"
          + " 'SmallRye GraphQL cannot expose a oneof as a union'";

  static final String FEDERATION =
      "Gap: SmallRye GraphQL federation needs annotations on the Java type. See"
          + " docs/known-findings.md, 'SmallRye GraphQL cannot serve federation for generated"
          + " records'";

  static final String GRPC_DECODE_STATUS =
      "Gap: Quarkus's gRPC server fails an undecodable request with INTERNAL. See"
          + " docs/known-findings.md, 'Quarkus's gRPC server fails an undecodable request with"
          + " INTERNAL'";
}
