package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Top-level view over a {@code .proto} file.
 *
 * <p>{@code javaPackage} may be empty — callers decide how to fall back (typically to the proto
 * package, then to the file stem).
 *
 * <p>{@code jackson} is the resolved per-file Jackson surface (2026-11-20 Jackson plan, default
 * ON): a file without the {@code recordbuf.jackson} option generates the Jackson annotation
 * surface; only an explicit {@code recordbuf.jackson = false} generates the byte-identical,
 * dependency-free output.
 *
 * <p>{@code graphqlToggle} is the raw per-file {@code recordbuf.graphql} option: {@code null} when
 * the file does not set it, so the {@code graphql} plugin flag and then the built-in default (off)
 * decide; see {@code BridgeContext#graphqlEnabled}.
 *
 * <p>{@code jsonSchemaToggle} is the raw per-file {@code recordbuf.json_schema} option, resolved
 * the same way: {@code null} defers to the {@code jsonschema} plugin flag, then off; see {@code
 * BridgeContext#jsonSchemaEnabled}.
 *
 * <p>{@code avroLogicalTypesToggle} is the raw per-file {@code recordbuf.avro_logical_types}
 * option: {@code null} defers to the {@code avro_logical_types} plugin flag, then on; see {@code
 * BridgeContext#avroLogicalTypes}.
 *
 * <p>{@code serviceRequestTypes} holds the proto FQN (no leading dot) of the request type of every
 * rpc in the file's service declarations, in declaration order and de-duplicated; a well-known
 * request type such as {@code google.protobuf.Empty} is left out. Each is a GraphQL input root.
 *
 * <p>{@code grpcToggle} is the raw per-file {@code recordbuf.grpc} option: {@code null} defers to
 * the {@code grpc} plugin flag, then on; see {@code BridgeContext#grpcEnabled}. {@code services}
 * holds the file's service declarations, in declaration order, for the gRPC bridge.
 */
@RecordBuilder
public record ProtoFile(
    String fileName,
    String protoPackage,
    String javaPackage,
    List<Message> messages,
    List<Enum> enums,
    boolean javaMultipleFiles,
    @Nullable String comment,
    AvroToggle avroToggle,
    boolean jackson,
    @Nullable Boolean graphqlToggle,
    @Nullable Boolean jsonSchemaToggle,
    @Nullable Boolean avroLogicalTypesToggle,
    List<String> serviceRequestTypes,
    @Nullable Boolean grpcToggle,
    List<Service> services) {

  /**
   * Take defensive copies of {@link #messages}, {@link #enums}, {@link #serviceRequestTypes} and
   * {@link #services}; a {@code null} list becomes empty.
   */
  public ProtoFile {
    messages = (messages == null) ? List.of() : List.copyOf(messages);
    enums = (enums == null) ? List.of() : List.copyOf(enums);
    serviceRequestTypes =
        (serviceRequestTypes == null) ? List.of() : List.copyOf(serviceRequestTypes);
    services = (services == null) ? List.of() : List.copyOf(services);
  }

  /**
   * Returns a new {@code ProtoFileBuilder} for {@code ProtoFile}; set each component on it, then
   * call {@code build()}.
   */
  public static ProtoFileBuilder builder() {
    return ProtoFileBuilder.builder();
  }

  public boolean hasJavaPackage() {
    return javaPackage != null && !javaPackage.isBlank();
  }

  /**
   * Whether any field of this file, in any message at any nesting depth (oneof members included),
   * carries a {@code recordbuf.constraints} option.
   */
  public boolean usesConstraints() {
    return messages.stream().anyMatch(ProtoFile::usesConstraints);
  }

  private static boolean usesConstraints(Message message) {
    return message.fields().stream().anyMatch(f -> f.constraints() != null)
        || message.oneofs().stream()
            .flatMap(o -> o.members().stream())
            .anyMatch(f -> f.constraints() != null)
        || message.nestedMessages().stream().anyMatch(ProtoFile::usesConstraints);
  }
}
