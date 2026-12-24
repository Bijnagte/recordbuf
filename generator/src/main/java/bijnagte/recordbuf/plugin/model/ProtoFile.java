package bijnagte.recordbuf.plugin.model;

import io.soabase.recordbuilder.core.RecordBuilder;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Top-level view over a {@code .proto} file.
 *
 * <p>{@code javaPackage} may be empty — callers decide how to fall back (typically to the proto
 * package, then to the file stem).
 *
 * <p>{@code jackson} is the resolved per-file Jackson surface, ON by default. A file without the
 * {@code recordbuf.jackson} option generates the Jackson annotation surface; only an explicit
 * {@code recordbuf.jackson = false} generates the byte-identical, dependency-free output.
 *
 * <p>{@code featureOptions} holds the per-file {@code recordbuf.*} settings of the {@link Feature}s
 * the file sets explicitly; a feature the file leaves out is decided by its plugin parameter, then
 * its default (see {@code BridgeContext#enabled}).
 *
 * <p>{@code serviceRequestTypes} holds the proto FQN (no leading dot) of the request type of every
 * rpc in the file's service declarations, in declaration order and de-duplicated; a well-known
 * request type such as {@code google.protobuf.Empty} is left out. Each is an input root of GraphQL
 * and JSON Schema.
 *
 * <p>{@code services} holds the file's service declarations, in declaration order, for the gRPC
 * bridge.
 *
 * <p>{@code viewNaming} is the file's {@code recordbuf.view_naming} rule for naming view
 * interfaces, or {@code null} when the file does not set one.
 *
 * <p>{@code usesDeprecated} is whether the file, or one it imports, marks anything {@code
 * deprecated}: the Java generated from it may then use a deprecated member of another class.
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
    boolean jackson,
    Map<Feature, Boolean> featureOptions,
    List<String> serviceRequestTypes,
    List<Service> services,
    @Nullable ViewNaming viewNaming,
    boolean usesDeprecated) {

  /**
   * Take defensive copies of {@link #messages}, {@link #enums}, {@link #serviceRequestTypes},
   * {@link #services} and {@link #featureOptions}; a {@code null} list or map becomes empty.
   */
  public ProtoFile {
    messages = (messages == null) ? List.of() : List.copyOf(messages);
    enums = (enums == null) ? List.of() : List.copyOf(enums);
    serviceRequestTypes =
        (serviceRequestTypes == null) ? List.of() : List.copyOf(serviceRequestTypes);
    services = (services == null) ? List.of() : List.copyOf(services);
    featureOptions = (featureOptions == null) ? Map.of() : Map.copyOf(featureOptions);
  }

  /**
   * The file's explicit setting of {@code feature}, or {@code null} when the file leaves it out.
   */
  public @Nullable Boolean featureOption(Feature feature) {
    return featureOptions.get(feature);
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
