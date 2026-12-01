package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.plugin.model.AvroToggle;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.writer.GraphQlNames;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * The per-invocation, run-wide context a {@link FormatBridge} resolves its enablement against: the
 * plugin-parameter string protoc passes (a comma-separated {@code key=value} list, e.g. {@code
 * package_suffix=.rec,avro=off}), parsed into per-key values that a bridge reads by its own key
 * name.
 *
 * <p>For the {@code recordbuf.avro} bridge the relevant key is {@code avro}, a tri-state read as:
 * absent → the built-in default of <em>on</em>; {@code avro=on} (or {@code avro=true}/{@code
 * avro=1}) → on; {@code avro=off} (or {@code avro=false}/{@code avro=0}) → off. A per-file {@code
 * recordbuf.avro} option (in {@link ProtoFile#avroToggle()}) overrides this flag, which in turn
 * sits above the built-in default — the R1 resolution order {@code file > flag > default(on)}.
 */
public final class BridgeContext {

  // The plugin-parameter key the Avro bridge reads its global flag from.
  static final String AVRO_KEY = "avro";

  // The plugin-parameter key that switches Avro logical types for format fields (default on).
  static final String AVRO_LOGICAL_TYPES_KEY = "avro_logical_types";

  // The plugin-parameter key the GraphQL bridge reads its global flag from.
  static final String GRAPHQL_KEY = "graphql";

  // The Java types the GraphQL bridge leaves as String instead of a scalar, joined with `+`.
  static final String GRAPHQL_PLAIN_TYPES_KEY = "graphql_plain_types";

  // The plugin-parameter keys the JSON Schema bridge reads: its global flag and its spec version.
  static final String JSON_SCHEMA_KEY = "jsonschema";
  static final String JSON_SCHEMA_VERSION_KEY = "jsonschema_version";

  // The plugin-parameter key the gRPC bridge reads its global flag from.
  static final String GRPC_KEY = "grpc";

  private final Map<String, String> params;
  private final GraphQlInputs graphqlInputs;

  private BridgeContext(Map<String, String> params, GraphQlInputs graphqlInputs) {
    this.params = params;
    this.graphqlInputs = graphqlInputs;
  }

  /** An empty context (no plugin parameters): every bridge resolves to its built-in default. */
  public static BridgeContext empty() {
    return new BridgeContext(Map.of(), GraphQlInputs.none());
  }

  /**
   * Parse a protoc plugin-parameter string into a per-key map. {@code key=value} pairs are
   * comma-separated; a bare {@code key} (no {@code =}) maps to an empty string. Whitespace is
   * trimmed from each key and value. An absent/blank string yields an empty map.
   */
  // The comma-split keeps its default (drop trailing empty) behavior; the per-pair `key.isEmpty()`
  // guard below makes that intent explicit, so the `StringSplitter` surprise is a non-issue here.
  @SuppressWarnings("StringSplitter")
  public static BridgeContext parse(@Nullable String parameter) {
    Map<String, String> params = new LinkedHashMap<>();
    if (parameter == null || parameter.isBlank())
      return new BridgeContext(params, GraphQlInputs.none());
    for (String pair : parameter.split(",")) {
      int eq = pair.indexOf('=');
      String key = (eq < 0 ? pair : pair.substring(0, eq)).trim();
      String value = (eq < 0 ? "" : pair.substring(eq + 1)).trim();
      if (key.isEmpty()) continue;
      params.put(key, value);
    }
    return new BridgeContext(params, GraphQlInputs.none());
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
    return key == null ? null : params.get(key);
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
    return bridgeFlagOn(AVRO_KEY, true);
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
    return bridgeFlagOn(GRAPHQL_KEY, false);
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
    String value = params.get(GRAPHQL_PLAIN_TYPES_KEY);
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
    return bridgeFlagOn(AVRO_LOGICAL_TYPES_KEY, true);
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
    return bridgeFlagOn(JSON_SCHEMA_KEY, false);
  }

  /**
   * The JSON Schema spec version the {@code jsonschema_version} parameter selects: absent, blank or
   * {@code latest} resolves to the newest supported version.
   *
   * @throws IllegalStateException when the value names no supported version
   */
  public JsonSchemaVersion jsonSchemaVersion() {
    return JsonSchemaVersion.parse(params.get(JSON_SCHEMA_VERSION_KEY));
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
    return bridgeFlagOn(GRPC_KEY, true);
  }

  /**
   * The tri-state resolution of a single plugin-parameter flag to a boolean: present-and-off →
   * {@code false}, present-and-on → {@code true}, absent → {@code defaultWhenAbsent}. An "off" is
   * any of {@code off}/{@code false}/{@code 0} (case-insensitive); anything else with a non-blank,
   * recognized value is "on". A blank value is treated as "on" (bare flag).
   */
  private boolean bridgeFlagOn(String key, boolean defaultWhenAbsent) {
    String v = params.get(key);
    if (v == null) return defaultWhenAbsent;
    switch (v.toLowerCase(Locale.ROOT)) {
      case "off":
      case "false":
      case "0":
        return false;
      case "on":
      case "true":
      case "1":
        return true;
      case "":
      default:
        // A bare flag key (blank value) or any unrecognized-but-present value: on.
        return true;
    }
  }
}
