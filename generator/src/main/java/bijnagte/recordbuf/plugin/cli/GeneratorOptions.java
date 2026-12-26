package bijnagte.recordbuf.plugin.cli;

import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.Option;
import picocli.CommandLine.TypeConversionException;

/**
 * The generator options shared by {@code generate} and {@code verify}, as named flags that map onto
 * the plugin parameter string protoc would pass through {@code --recordbuf_opt}.
 *
 * <p>Every boolean flag is three-valued: absent leaves the key out, so the plugin's own default for
 * that key applies; bare {@code --graphql} turns it on; {@code --graphql=false} turns it off. The
 * mode flags ({@code --proto-mode}, {@code --avro-mode}) take an enum value and are likewise
 * omitted when absent. {@code --opt key=value} passes any other key through and, being last, wins
 * on a clash.
 */
final class GeneratorOptions {

  @Option(
      names = "--avro",
      arity = "0..1",
      fallbackValue = "true",
      description = "Avro bridge: .avsc schemas and specific records (default: on).")
  Boolean avro;

  @Option(
      names = "--avro-logical-types",
      arity = "0..1",
      fallbackValue = "true",
      description = "Avro logical types for format fields (default: on).")
  Boolean avroLogicalTypes;

  @Option(
      names = "--avro-mode",
      paramLabel = "<mode>",
      converter = AvroModeConverter.class,
      description =
          "Avro output mode: direct (generated wrapper classes, default) or native"
              + " (SpecificCompiler classes and converters).")
  PluginParameters.AvroMode avroMode;

  @Option(
      names = "--graphql",
      arity = "0..1",
      fallbackValue = "true",
      description = "GraphQL bridge: .graphqls schemas and wiring.")
  Boolean graphql;

  @Option(
      names = "--graphql-plain-types",
      paramLabel = "<Type+Type>",
      description = "Java types the GraphQL bridge leaves as String, joined with '+'.")
  String graphqlPlainTypes;

  @Option(
      names = "--grpc",
      arity = "0..1",
      fallbackValue = "true",
      description = "gRPC stubs for files that declare a service (default: on).")
  Boolean grpc;

  @Option(
      names = "--jackson",
      arity = "0..1",
      fallbackValue = "true",
      description = "Jackson code of the records and enums (default: on).")
  Boolean jackson;

  @Option(
      names = "--jsonschema",
      arity = "0..1",
      fallbackValue = "true",
      description = "JSON Schema bridge: .schema.json files.")
  Boolean jsonschema;

  @Option(
      names = "--jsonschema-version",
      paramLabel = "<version>",
      description = "JSON Schema specification version.")
  String jsonschemaVersion;

  @Option(
      names = "--micronaut-serde",
      arity = "0..1",
      fallbackValue = "true",
      description =
          "Experimental: shape the Jackson surface for Micronaut Serialization (micronaut-serde)"
              + " instead of Jackson databind.")
  Boolean micronautSerde;

  @Option(
      names = "--native-image",
      arity = "0..1",
      fallbackValue = "true",
      description = "GraalVM native-image metadata for the generated classes.")
  Boolean nativeImage;

  @Option(
      names = "--package-suffix",
      paramLabel = "<suffix>",
      description = "Suffix appended to every generated Java package.")
  String packageSuffix;

  @Option(
      names = "--proto-mode",
      paramLabel = "<mode>",
      converter = ProtoModeConverter.class,
      description =
          "Proto output mode: direct (records and codec, default), native (records,"
              + " protobuf-java classes and adapter) or both (records, codec, protobuf-java"
              + " classes and adapter).")
  PluginParameters.ProtoMode protoMode;

  @Option(
      names = "--opt",
      paramLabel = "<key=value>",
      converter = KeyValue.class,
      description = "Any other plugin parameter, passed through as given. Wins over a named flag.")
  List<String> opts = new ArrayList<>();

  /** Parses a {@code --proto-mode} value, reporting an unknown one as a usage error. */
  static final class ProtoModeConverter implements ITypeConverter<PluginParameters.ProtoMode> {
    @Override
    public PluginParameters.ProtoMode convert(String value) {
      try {
        return PluginParameters.ProtoMode.parse(PluginParameters.PROTO_MODE, value);
      } catch (IllegalStateException e) {
        throw new TypeConversionException(e.getMessage());
      }
    }
  }

  /** Parses a {@code --avro-mode} value, reporting an unknown one as a usage error. */
  static final class AvroModeConverter implements ITypeConverter<PluginParameters.AvroMode> {
    @Override
    public PluginParameters.AvroMode convert(String value) {
      try {
        return PluginParameters.AvroMode.parse(PluginParameters.AVRO_MODE, value);
      } catch (IllegalStateException e) {
        throw new TypeConversionException(e.getMessage());
      }
    }
  }

  /** Accepts {@code key=value} only; a bare word is a usage error rather than a silent no-op. */
  static final class KeyValue implements ITypeConverter<String> {
    @Override
    public String convert(String value) {
      if (value.indexOf('=') < 1) {
        throw new TypeConversionException("expected key=value but was '" + value + "'");
      }
      return value;
    }
  }

  /** The comma-separated plugin parameter string; empty when nothing was given. */
  String toParameter() {
    List<String> parts = new ArrayList<>();
    flag(parts, "avro", avro);
    flag(parts, "avro_logical_types", avroLogicalTypes);
    mode(parts, "avro_mode", avroMode);
    flag(parts, "graphql", graphql);
    value(parts, "graphql_plain_types", graphqlPlainTypes);
    flag(parts, "grpc", grpc);
    flag(parts, "jackson", jackson);
    flag(parts, "jsonschema", jsonschema);
    value(parts, "jsonschema_version", jsonschemaVersion);
    flag(parts, "micronaut_serde", micronautSerde);
    flag(parts, "native_image", nativeImage);
    value(parts, "package_suffix", packageSuffix);
    mode(parts, "proto_mode", protoMode);
    // An --opt key replaces the named flag for that key rather than repeating it.
    List<String> optKeys = opts.stream().map(o -> o.substring(0, o.indexOf('='))).toList();
    parts.removeIf(part -> optKeys.contains(part.substring(0, part.indexOf('='))));
    parts.addAll(opts);
    return String.join(",", parts);
  }

  private static void flag(List<String> parts, String key, Boolean on) {
    if (on != null) {
      parts.add(key + "=" + (on ? "on" : "off"));
    }
  }

  private static void mode(List<String> parts, String key, Enum<?> mode) {
    if (mode != null) {
      parts.add(key + "=" + mode.name().toLowerCase(Locale.ROOT));
    }
  }

  private static void value(List<String> parts, String key, String value) {
    if (value != null) {
      parts.add(key + "=" + value);
    }
  }
}
