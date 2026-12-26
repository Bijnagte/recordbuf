package bijnagte.recordbuf.plugin.model;

import com.google.protobuf.DescriptorProtos.FileOptions;
import com.google.protobuf.GeneratedMessage.GeneratedExtension;
import org.jspecify.annotations.Nullable;
import recordbuf.RecordbufOptions;

/**
 * A per-file generator feature switched by a {@code recordbuf.*} file option and a plugin
 * parameter. A feature is enabled by the first of: the file option, the plugin parameter, the
 * built-in default.
 */
public enum Feature {

  /** The Avro bridge. */
  AVRO("avro", true),
  /**
   * Avro logical types for format fields: singular {@code recordbuf.java_type} format fields of
   * {@code LocalDate}, {@code LocalTime}, {@code LocalDateTime}, {@code Instant} and {@code UUID}
   * map to Avro logical types instead of plain strings. The micros types reject sub-microsecond
   * values.
   */
  AVRO_LOGICAL_TYPES("avro_logical_types", true),
  /** The Jackson code of the records and enums, which {@link #needsJackson() others} build on. */
  JACKSON("jackson", true),
  /** The GraphQL bridge. */
  GRAPHQL("graphql", false),
  /** The JSON Schema bridge. */
  JSON_SCHEMA("jsonschema", false),
  /** The gRPC bridge. */
  GRPC("grpc", true),
  /**
   * GraalVM native-image metadata for the generated classes. It has no file option: a native image
   * is a build decision, so only the plugin parameter turns it on.
   */
  NATIVE_IMAGE("native_image", false),
  /**
   * Experimental: shapes the generated Jackson surface for Micronaut Serialization
   * (micronaut-serde) instead of Jackson databind. The records drop every annotation Serde's
   * annotation processor rejects (the {@code using}/{@code contentUsing}/{@code keyUsing}
   * serializers and {@code @JsonSetter} null handling), carry a {@code @JsonClassDescription} so
   * Serde introspects them without a Serde-specific annotation, keep {@code jsonExtras} visible to
   * Serde, and mark the JSON creator's repeated and map parameters {@code @Nullable}. It has no
   * file option (the codec is a build decision) and does nothing for a file without the Jackson
   * surface.
   */
  MICRONAUT_SERDE("micronaut_serde", false);

  private final String parameterKey;
  private final boolean defaultEnabled;

  Feature(String parameterKey, boolean defaultEnabled) {
    this.parameterKey = parameterKey;
    this.defaultEnabled = defaultEnabled;
  }

  /** The plugin-parameter key that switches this feature for the whole run. */
  public String parameterKey() {
    return parameterKey;
  }

  /** Whether the feature is enabled when neither the file option nor the parameter is set. */
  public boolean defaultEnabled() {
    return defaultEnabled;
  }

  /** Whether the feature's output works only with the Jackson code of the file's records. */
  public boolean needsJackson() {
    return this == GRAPHQL || this == JSON_SCHEMA;
  }

  /**
   * The file's explicit setting of this feature, or {@code null} when the file does not set it. For
   * {@link #AVRO}, {@code RECORDBUF_AVRO_NONE} counts as not set; {@link #NATIVE_IMAGE} and {@link
   * #MICRONAUT_SERDE} have no file option, so they are always {@code null}.
   */
  public @Nullable Boolean fileOption(FileOptions options) {
    return switch (this) {
      case AVRO -> avroOption(options);
      case AVRO_LOGICAL_TYPES -> boolOption(options, RecordbufOptions.avroLogicalTypes);
      case JACKSON -> boolOption(options, RecordbufOptions.jackson);
      case GRAPHQL -> boolOption(options, RecordbufOptions.graphql);
      case JSON_SCHEMA -> boolOption(options, RecordbufOptions.jsonSchema);
      case GRPC -> boolOption(options, RecordbufOptions.grpc);
      case NATIVE_IMAGE, MICRONAUT_SERDE -> null;
    };
  }

  private static @Nullable Boolean avroOption(FileOptions options) {
    if (!options.hasExtension(RecordbufOptions.avro)) {
      return null;
    }
    return switch (options.getExtension(RecordbufOptions.avro)) {
      case RECORDBUF_AVRO_ON -> Boolean.TRUE;
      case RECORDBUF_AVRO_OFF -> Boolean.FALSE;
      case RECORDBUF_AVRO_NONE -> null;
    };
  }

  private static @Nullable Boolean boolOption(
      FileOptions options, GeneratedExtension<FileOptions, Boolean> extension) {
    return options.hasExtension(extension) ? options.getExtension(extension) : null;
  }
}
