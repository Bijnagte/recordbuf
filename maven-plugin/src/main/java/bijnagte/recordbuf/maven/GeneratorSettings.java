package bijnagte.recordbuf.maven;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The generator settings of one execution. An unset (null) setting passes nothing to the generator,
 * so the generator's own default applies. Each typed setting becomes the matching {@code generate}
 * flag of the recordbuf CLI.
 *
 * @param avro the Avro bridge ({@code --avro})
 * @param avroLogicalTypes Avro logical types for format fields ({@code --avro-logical-types})
 * @param avroMode Avro output mode: {@code direct} (the default) for wrapper classes, or {@code
 *     native} for SpecificCompiler classes and converters ({@code --avro-mode})
 * @param graphql the GraphQL bridge ({@code --graphql})
 * @param graphqlPlainTypes Java types the GraphQL bridge leaves as {@code String}, joined with
 *     {@code +} ({@code --graphql-plain-types})
 * @param grpc gRPC stubs for files that declare a service ({@code --grpc})
 * @param jackson the Jackson code of the records and enums ({@code --jackson})
 * @param jsonSchema the JSON Schema bridge ({@code --jsonschema})
 * @param jsonSchemaVersion the JSON Schema specification version ({@code --jsonschema-version})
 * @param micronautSerde Micronaut Serialization surface ({@code --micronaut-serde})
 * @param nativeImage GraalVM native-image metadata ({@code --native-image})
 * @param packageSuffix a suffix appended to every generated Java package ({@code --package-suffix})
 * @param protoMode Proto output mode: {@code direct} (the default) for records and the recordbuf
 *     codec, {@code native} for records, protobuf-java classes and an adapter, or {@code both} for
 *     all of them ({@code --proto-mode})
 * @param viewPrefix the prefix of generated view interface names ({@code view_prefix})
 * @param viewSuffix the suffix of generated view interface names ({@code view_suffix})
 * @param options raw {@code key=value} plugin parameters, which win over a typed setting with the
 *     same key
 */
record GeneratorSettings(
    @Nullable Boolean avro,
    @Nullable Boolean avroLogicalTypes,
    @Nullable String avroMode,
    @Nullable Boolean graphql,
    @Nullable String graphqlPlainTypes,
    @Nullable Boolean grpc,
    @Nullable Boolean jackson,
    @Nullable Boolean jsonSchema,
    @Nullable String jsonSchemaVersion,
    @Nullable Boolean micronautSerde,
    @Nullable Boolean nativeImage,
    @Nullable String packageSuffix,
    @Nullable String protoMode,
    @Nullable String viewPrefix,
    @Nullable String viewSuffix,
    List<String> options) {

  /**
   * The CLI flags: each set typed setting as its flag, then the view naming and the raw options as
   * {@code --opt}, so a later key wins. An unset setting adds nothing.
   *
   * @throws IllegalArgumentException when a mode value is not allowed, or a raw option is not
   *     {@code key=value}
   */
  List<String> flags() {
    List<String> flags = new ArrayList<>();
    flag(flags, "--avro", avro);
    flag(flags, "--avro-logical-types", avroLogicalTypes);
    if (avroMode != null) {
      flags.add("--avro-mode=" + validateAvroMode(avroMode));
    }
    flag(flags, "--graphql", graphql);
    flag(flags, "--graphql-plain-types", graphqlPlainTypes);
    flag(flags, "--grpc", grpc);
    flag(flags, "--jackson", jackson);
    flag(flags, "--jsonschema", jsonSchema);
    flag(flags, "--jsonschema-version", jsonSchemaVersion);
    flag(flags, "--micronaut-serde", micronautSerde);
    flag(flags, "--native-image", nativeImage);
    flag(flags, "--package-suffix", packageSuffix);
    if (protoMode != null) {
      flags.add("--proto-mode=" + validateProtoMode(protoMode));
    }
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

  /**
   * The normalized {@code avroMode}, or a failure naming the allowed values.
   *
   * @throws IllegalArgumentException when the value is neither {@code direct} nor {@code native}
   */
  static String validateAvroMode(String mode) {
    return switch (mode.toLowerCase(Locale.ROOT)) {
      case "direct", "native" -> mode.toLowerCase(Locale.ROOT);
      default ->
          throw new IllegalArgumentException(
              "recordbuf: avroMode has value \"" + mode + "\"; use direct or native");
    };
  }

  /**
   * The normalized {@code protoMode}, or a failure naming the allowed values.
   *
   * @throws IllegalArgumentException when the value is not {@code direct}, {@code native} or {@code
   *     both}
   */
  static String validateProtoMode(String mode) {
    return switch (mode.toLowerCase(Locale.ROOT)) {
      case "direct", "native", "both" -> mode.toLowerCase(Locale.ROOT);
      default ->
          throw new IllegalArgumentException(
              "recordbuf: protoMode has value \"" + mode + "\"; use direct, native or both");
    };
  }

  /**
   * Whether a {@code protoMode} emits protobuf-java classes, so their output directory is
   * registered. An unset mode is the generator's {@code direct} default.
   *
   * @throws IllegalArgumentException when the value is not a proto mode
   */
  static boolean needsProtobufJava(@Nullable String protoMode) {
    return protoMode != null && !validateProtoMode(protoMode).equals("direct");
  }

  private static void flag(List<String> flags, String name, @Nullable Object value) {
    if (value != null) {
      flags.add(name + "=" + value);
    }
  }
}
