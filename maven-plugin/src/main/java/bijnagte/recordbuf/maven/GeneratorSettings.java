package bijnagte.recordbuf.maven;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The generator settings of one execution. An unset (null) setting passes nothing to the
 * generator, so the generator's own default applies. Each typed setting becomes the matching
 * {@code generate} flag of the recordbuf CLI.
 *
 * @param avro the Avro bridge ({@code --avro})
 * @param avroLogicalTypes Avro logical types for format fields ({@code --avro-logical-types})
 * @param avroNative native Avro output instead of wrapper classes ({@code --avro-native})
 * @param graphql the GraphQL bridge ({@code --graphql})
 * @param graphqlPlainTypes Java types the GraphQL bridge leaves as {@code String}, joined with
 *     {@code +} ({@code --graphql-plain-types})
 * @param grpc gRPC stubs for files that declare a service ({@code --grpc})
 * @param jsonSchema the JSON Schema bridge ({@code --jsonschema})
 * @param jsonSchemaVersion the JSON Schema specification version ({@code --jsonschema-version})
 * @param micronautSerde Micronaut Serialization surface ({@code --micronaut-serde})
 * @param nativeImage GraalVM native-image metadata ({@code --native-image})
 * @param packageSuffix a suffix appended to every generated Java package ({@code
 *     --package-suffix})
 * @param viewPrefix the prefix of generated view interface names ({@code view_prefix})
 * @param viewSuffix the suffix of generated view interface names ({@code view_suffix})
 * @param options raw {@code key=value} plugin parameters, which win over a typed setting with the
 *     same key
 */
record GeneratorSettings(
    @Nullable Boolean avro,
    @Nullable Boolean avroLogicalTypes,
    @Nullable Boolean avroNative,
    @Nullable Boolean graphql,
    @Nullable String graphqlPlainTypes,
    @Nullable Boolean grpc,
    @Nullable Boolean jsonSchema,
    @Nullable String jsonSchemaVersion,
    @Nullable Boolean micronautSerde,
    @Nullable Boolean nativeImage,
    @Nullable String packageSuffix,
    @Nullable String viewPrefix,
    @Nullable String viewSuffix,
    List<String> options) {

  /**
   * The CLI flags: each set typed setting as its flag, then the view naming and the raw options as
   * {@code --opt}, so a later key wins. An unset setting adds nothing.
   *
   * @throws IllegalArgumentException when a raw option is not {@code key=value}
   */
  List<String> flags() {
    List<String> flags = new ArrayList<>();
    flag(flags, "--avro", avro);
    flag(flags, "--avro-logical-types", avroLogicalTypes);
    flag(flags, "--avro-native", avroNative);
    flag(flags, "--graphql", graphql);
    flag(flags, "--graphql-plain-types", graphqlPlainTypes);
    flag(flags, "--grpc", grpc);
    flag(flags, "--jsonschema", jsonSchema);
    flag(flags, "--jsonschema-version", jsonSchemaVersion);
    flag(flags, "--micronaut-serde", micronautSerde);
    flag(flags, "--native-image", nativeImage);
    flag(flags, "--package-suffix", packageSuffix);
    if (viewPrefix != null) {
      flags.add("--opt");
      flags.add("view_prefix=" + viewPrefix);
    }
    if (viewSuffix != null) {
      flags.add("--opt");
      flags.add("view_suffix=" + viewSuffix);
    }
    for (String option : options) {
      if (option.indexOf('=') < 1) {
        throw new IllegalArgumentException(
            "recordbuf: an option is key=value, but was '" + option + "'");
      }
      flags.add("--opt");
      flags.add(option);
    }
    return flags;
  }

  private static void flag(List<String> flags, String name, @Nullable Object value) {
    if (value != null) {
      flags.add(name + "=" + value);
    }
  }
}
