package bijnagte.recordbuf.gradle;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/**
 * The generator settings that can be set project-wide on {@code recordbuf} and per source set on
 * {@code recordbuf.sourceSets}. A source set's values default to the project-wide ones.
 *
 * <p>An unset property passes nothing to the generator, so the generator's own default applies.
 * Each typed property becomes the matching {@code generate} flag of the recordbuf CLI.
 */
public interface GeneratorSettings {

  /** The Avro bridge: {@code .avsc} schemas and specific records ({@code --avro}). */
  Property<Boolean> getAvro();

  /** Avro logical types for format fields ({@code --avro-logical-types}). */
  Property<Boolean> getAvroLogicalTypes();

  /**
   * Native Avro output: Avro's {@code SpecificCompiler} classes and {@code XAvroConverter}s instead
   * of generated wrapper classes ({@code --avro-native}). The generator's own default applies when
   * unset, which is the wrapper classes.
   */
  Property<Boolean> getAvroNative();

  /** The GraphQL bridge: {@code .graphqls} schemas and wiring ({@code --graphql}). */
  Property<Boolean> getGraphql();

  /**
   * Java types the GraphQL bridge leaves as {@code String}, joined with {@code +} ({@code
   * --graphql-plain-types}).
   */
  Property<String> getGraphqlPlainTypes();

  /** gRPC stubs for files that declare a service ({@code --grpc}). */
  Property<Boolean> getGrpc();

  /** The JSON Schema bridge: {@code .schema.json} files ({@code --jsonschema}). */
  Property<Boolean> getJsonSchema();

  /** The JSON Schema specification version ({@code --jsonschema-version}). */
  Property<String> getJsonSchemaVersion();

  /** Shapes the Jackson surface for Micronaut Serialization ({@code --micronaut-serde}). */
  Property<Boolean> getMicronautSerde();

  /** GraalVM native-image metadata for the generated classes ({@code --native-image}). */
  Property<Boolean> getNativeImage();

  /** A suffix appended to every generated Java package ({@code --package-suffix}). */
  Property<String> getPackageSuffix();

  /** The prefix of generated view interface names (the {@code view_prefix} parameter). */
  Property<String> getViewPrefix();

  /** The suffix of generated view interface names (the {@code view_suffix} parameter). */
  Property<String> getViewSuffix();

  /**
   * Also generates protobuf-java's classes for the protos in the same run, for the {@code
   * protobuf_java} interop. Off when unset.
   */
  Property<Boolean> getProtobufJava();

  /**
   * Raw {@code key=value} plugin parameters for keys the typed properties do not cover. A raw
   * option wins over a typed property with the same key.
   */
  ListProperty<String> getOptions();

  /**
   * Adds one raw {@code key=value} plugin parameter.
   *
   * @param keyValue the parameter, such as {@code view_suffix=Shape}
   * @throws IllegalArgumentException when the value has no key or no {@code =}
   */
  default void option(String keyValue) {
    if (keyValue.indexOf('=') < 1) {
      throw new IllegalArgumentException(
          "recordbuf: an option is key=value, but was '" + keyValue + "'");
    }
    getOptions().add(keyValue);
  }
}
