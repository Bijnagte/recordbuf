package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.plugin.PluginParameters;
import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.GraphQlInputs;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import bijnagte.recordbuf.plugin.writer.GraphQlNames;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * The per-invocation, run-wide context a {@link FormatBridge} resolves its enablement against: the
 * plugin parameters ({@link PluginParameters}, e.g. {@code package_suffix=.rec,avro=off}), the
 * {@link Feature} switches among them, and the request-wide GraphQL input index.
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

  /**
   * Whether {@code feature} is on for {@code file}: the file's explicit option, else the feature's
   * plugin parameter, else the feature's default. The parameter is read even when the file option
   * decides, so a malformed value always fails.
   *
   * @throws IllegalStateException when the parameter's value is not an on/off value
   */
  public boolean enabled(Feature feature, ProtoFile file) {
    boolean flag = params.flag(feature.parameterKey(), feature.defaultEnabled());
    Boolean explicit = file.featureOption(feature);
    return explicit != null ? explicit : flag;
  }

  /** The raw value of a plugin-parameter key, or {@code null} when the key is absent. */
  @Nullable
  public String raw(@Nullable String key) {
    return key == null ? null : params.raw(key);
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
   * The JSON Schema spec version the {@code jsonschema_version} parameter selects: absent, blank or
   * {@code latest} resolves to the newest supported version.
   *
   * @throws IllegalStateException when the value names no supported version
   */
  public JsonSchemaVersion jsonSchemaVersion() {
    return JsonSchemaVersion.parse(params.raw(PluginParameters.JSON_SCHEMA_VERSION));
  }
}
