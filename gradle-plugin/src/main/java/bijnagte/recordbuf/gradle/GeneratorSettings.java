package bijnagte.recordbuf.gradle;

import org.gradle.api.GradleException;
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
   * Avro output mode ({@code --avro-mode}): {@code direct} (the default) for generated wrapper
   * classes, or {@code native} for Avro's {@code SpecificCompiler} classes and {@code
   * XAvroConverter}s instead. The generator's own default applies when unset.
   */
  Property<String> getAvroMode();

  /** The GraphQL bridge: {@code .graphqls} schemas and wiring ({@code --graphql}). */
  Property<Boolean> getGraphql();

  /**
   * Java types the GraphQL bridge leaves as {@code String}, joined with {@code +} ({@code
   * --graphql-plain-types}).
   */
  Property<String> getGraphqlPlainTypes();

  /** gRPC stubs for files that declare a service ({@code --grpc}). */
  Property<Boolean> getGrpc();

  /**
   * The Jackson code of the records and enums ({@code --jackson}), on by default. A file's {@code
   * recordbuf.jackson} option overrides it.
   */
  Property<Boolean> getJackson();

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

  /**
   * Proto output mode ({@code --proto-mode}): {@code direct} (the default) for records and the
   * recordbuf codec, {@code native} for records, protobuf-java classes and an adapter, or {@code
   * both} for all of them. The generator's own default applies when unset. A mode other than {@code
   * direct} also wires the {@code protobuf-java} output directory.
   */
  Property<String> getProtoMode();

  /** The prefix of generated view interface names (the {@code view_prefix} parameter). */
  Property<String> getViewPrefix();

  /** The suffix of generated view interface names (the {@code view_suffix} parameter). */
  Property<String> getViewSuffix();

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

  /**
   * Retired in favour of {@link #getAvroMode()}. Accessing it fails at configuration naming {@code
   * avroMode}, rather than surfacing Gradle's generic unknown-property error. The getter exists
   * only so the Kotlin DSL sees a property whose setter can fail with that message.
   */
  default Property<Boolean> getAvroNative() {
    throw new GradleException(
        "recordbuf: avroNative is no longer supported; use avroMode (\"direct\" or \"native\")"
            + " instead");
  }

  /**
   * Retired in favour of {@link #getAvroMode()}. Setting it fails at configuration naming {@code
   * avroMode}, rather than surfacing Gradle's generic unknown-property error.
   */
  default void setAvroNative(Boolean value) {
    throw new GradleException(
        "recordbuf: avroNative is no longer supported; use avroMode (\"direct\" or \"native\")"
            + " instead");
  }

  /**
   * Retired in favour of {@link #getProtoMode()}. Accessing it fails at configuration naming {@code
   * protoMode}, rather than surfacing Gradle's generic unknown-property error. The getter exists
   * only so the Kotlin DSL sees a property whose setter can fail with that message.
   */
  default Property<Boolean> getProtobufJava() {
    throw new GradleException(
        "recordbuf: protobufJava is no longer supported; use protoMode (\"direct\", \"native\""
            + " or \"both\") instead");
  }

  /**
   * Retired in favour of {@link #getProtoMode()}. Setting it fails at configuration naming {@code
   * protoMode}, rather than surfacing Gradle's generic unknown-property error.
   */
  default void setProtobufJava(Boolean value) {
    throw new GradleException(
        "recordbuf: protobufJava is no longer supported; use protoMode (\"direct\", \"native\""
            + " or \"both\") instead");
  }
}
