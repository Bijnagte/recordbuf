package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.plugin.PluginParameters;
import bijnagte.recordbuf.plugin.model.AvroToggle;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.writer.GraphQlNames;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * The per-invocation, run-wide context a {@link FormatBridge} resolves its enablement against: the
 * plugin parameters ({@link PluginParameters}, e.g. {@code package_suffix=.rec,avro=off}) that a
 * bridge reads by its own key name.
 *
 * <p>For the {@code recordbuf.avro} bridge the relevant key is {@code avro}, a tri-state read as:
 * absent → the built-in default of <em>on</em>; {@code avro=on} (or {@code avro=true}/{@code
 * avro=1}) → on; {@code avro=off} (or {@code avro=false}/{@code avro=0}) → off. A per-file {@code
 * recordbuf.avro} option (in {@link ProtoFile#avroToggle()}) overrides this flag, which in turn
 * sits above the built-in default — the R1 resolution order {@code file > flag > default(on)}.
 */
public final class BridgeContext {

  private final PluginParameters params;
  private final GraphQlInputs graphqlInputs;

  private BridgeContext(PluginParameters params, GraphQlInputs graphqlInputs) {
    this.params = params;
    this.graphqlInputs = graphqlInputs;
  }

  /** An empty context (no plugin parameters): every bridge resolves to its built-in default. */
  public static BridgeContext empty() {
    return new BridgeContext(PluginParameters.empty(), GraphQlInputs.none());
  }

  /** A context over the given parameters, which the generator has already parsed. */
  public static BridgeContext of(PluginParameters params) {
    return new BridgeContext(params, GraphQlInputs.none());
  }

  /** A context parsed from a protoc plugin-parameter string; see {@link PluginParameters#parse}. */
  public static BridgeContext parse(@Nullable String parameter) {
    return of(PluginParameters.parse(parameter));
  }

  /**
   * A copy of this context carrying the request-wide GraphQL input index, which the generator
   * builds once the request's files are known. Contexts from {@link #empty()} and {@link #parse}
   * carry {@link GraphQlInputs#none()}.
   */
  public BridgeContext withGraphQlInputs(GraphQlInputs inputs) {
    return new BridgeContext(params, inputs);
  }

  /** The request-wide GraphQL input index: which messages emit an input type. */
  public GraphQlInputs graphqlInputs() {
    return graphqlInputs;
  }

  /** The raw value of a plugin-parameter key, or {@code null} when the key is absent. */
  @Nullable
  public String raw(@Nullable String key) {
    return key == null ? null : params.raw(key);
  }

  /**
   * The Avro bridge's per-file enablement, applying R1's resolution order {@code file > flag >
   * default(on)}: a per-file {@code recordbuf.avro} option (an explicit {@code ON}/ {@code OFF} in
   * {@link ProtoFile#avroToggle()}) wins; otherwise the plugin's global {@code avro} flag decides
   * if present, else the built-in default of on.
   */
  public boolean avroEnabled(ProtoFile file) {
    AvroToggle toggle = file.avroToggle();
    if (toggle.isExplicitControl()) {
      return toggle.enabled();
    }
    return params.flag(PluginParameters.AVRO, true);
  }

  /**
   * The GraphQL bridge's per-file enablement, resolving {@code file > flag > default(on)}: an
   * explicit {@code recordbuf.graphql} option on the file ({@link ProtoFile#graphqlToggle()}, true
   * or false) wins; otherwise the plugin's {@code graphql} flag decides if present, else the bridge
   * is off. Unlike Avro the default is off, because the generated wiring references graphql-java.
   */
  public boolean graphqlEnabled(ProtoFile file) {
    Boolean toggle = file.graphqlToggle();
    if (toggle != null) {
      return toggle;
    }
    return params.flag(PluginParameters.GRAPHQL, false);
  }

  /**
   * The Java types the {@code graphql_plain_types} parameter keeps as {@code String} in the GraphQL
   * schema instead of a scalar, joined with {@code +} (a comma separates parameters): {@code
   * graphql_plain_types=java.time.LocalDate+java.math.BigDecimal}. Empty when absent.
   *
   * @throws IllegalStateException when a name is not a type that has a GraphQL scalar
   */
  // Empty segments are skipped below, so split()'s drop-trailing-empty behavior is intended.
  @SuppressWarnings("StringSplitter")
  public Set<String> graphqlPlainTypes() {
    String value = params.raw(PluginParameters.GRAPHQL_PLAIN_TYPES);
    if (value == null || value.isBlank()) {
      return Set.of();
    }
    Set<String> types = new LinkedHashSet<>();
    for (String type : value.split("\\+")) {
      String name = type.trim();
      if (name.isEmpty()) continue;
      if (!GraphQlNames.SCALAR_JAVA_TYPES.contains(name)) {
        throw new IllegalStateException(
            "graphql_plain_types names \""
                + name
                + "\", which has no GraphQL scalar to opt out of; the types that do are "
                + new TreeSet<>(GraphQlNames.SCALAR_JAVA_TYPES));
      }
      types.add(name);
    }
    return Set.copyOf(types);
  }

  /**
   * Whether format fields map to Avro logical types, resolving {@code file > flag > default(on)}:
   * an explicit {@code recordbuf.avro_logical_types} option on the file wins, then the {@code
   * avro_logical_types} plugin flag. When on, it maps singular {@code recordbuf.java_type} format
   * fields of {@code LocalDate}, {@code LocalTime}, {@code LocalDateTime}, {@code Instant} and
   * {@code UUID} to Avro logical types instead of plain strings. On by default; opt out with {@code
   * avro_logical_types = false} on a file or {@code avro_logical_types=off} for the run. The micros
   * types reject sub-microsecond values.
   */
  public boolean avroLogicalTypes(ProtoFile file) {
    Boolean toggle = file.avroLogicalTypesToggle();
    if (toggle != null) {
      return toggle;
    }
    return params.flag(PluginParameters.AVRO_LOGICAL_TYPES, true);
  }

  /**
   * The JSON Schema bridge's per-file enablement, resolving {@code file > flag > default(on)}: an
   * explicit {@code recordbuf.json_schema} option on the file ({@link
   * ProtoFile#jsonSchemaToggle()}) wins; otherwise the plugin's {@code jsonschema} flag decides if
   * present, else the bridge is off.
   */
  public boolean jsonSchemaEnabled(ProtoFile file) {
    Boolean toggle = file.jsonSchemaToggle();
    if (toggle != null) {
      return toggle;
    }
    return params.flag(PluginParameters.JSON_SCHEMA, false);
  }

  /**
   * The JSON Schema spec version the {@code jsonschema_version} parameter selects: absent, blank or
   * {@code latest} resolves to the newest supported version.
   *
   * @throws IllegalStateException when the value names no supported version
   */
  public JsonSchemaVersion jsonSchemaVersion() {
    return JsonSchemaVersion.parse(params.raw(PluginParameters.JSON_SCHEMA_VERSION));
  }

  /**
   * The gRPC bridge's per-file enablement, resolving {@code file > flag > default(on)}: an explicit
   * {@code recordbuf.grpc} option on the file ({@link ProtoFile#grpcToggle()}) wins; otherwise the
   * plugin's {@code grpc} flag decides if present, else the bridge is on. The bridge still emits
   * nothing for a file without a {@code service}.
   */
  public boolean grpcEnabled(ProtoFile file) {
    Boolean toggle = file.grpcToggle();
    if (toggle != null) {
      return toggle;
    }
    return params.flag(PluginParameters.GRPC, true);
  }
}
