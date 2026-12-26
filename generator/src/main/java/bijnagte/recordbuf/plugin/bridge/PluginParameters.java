package bijnagte.recordbuf.plugin.bridge;

import bijnagte.recordbuf.plugin.model.Feature;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * The protoc plugin parameter string, parsed once per run: comma-separated {@code key=value} pairs,
 * where a bare {@code key} has the empty value. Keys and values are trimmed, pairs with an empty
 * key are dropped, and a repeated key keeps its last value.
 */
public final class PluginParameters {

  /** Suffix appended to every generated Java package. */
  public static final String PACKAGE_SUFFIX = "package_suffix";

  /** Java types the GraphQL bridge keeps as {@code String}, joined with {@code +}. */
  public static final String GRAPHQL_PLAIN_TYPES = "graphql_plain_types";

  /** The JSON Schema specification version. */
  public static final String JSON_SCHEMA_VERSION = "jsonschema_version";

  /** The global prefix of every view interface name, below a file's {@code view_naming} rule. */
  public static final String VIEW_PREFIX = "view_prefix";

  /** The global suffix of every view interface name, below a file's {@code view_naming} rule. */
  public static final String VIEW_SUFFIX = "view_suffix";

  /** The run-wide proto mode: {@code direct}, {@code native} or {@code both}. */
  public static final String PROTO_MODE = "proto_mode";

  /** The run-wide Avro mode: {@code direct} or {@code native}. */
  public static final String AVRO_MODE = "avro_mode";

  /** How a run generates proto output: recordbuf codec only, protobuf-java only, or both. */
  public enum ProtoMode {
    DIRECT,
    NATIVE,
    BOTH;

    /**
     * Parses a {@code proto_mode} value, case-insensitively.
     *
     * @throws IllegalStateException naming the allowed values when the value is none of them
     */
    public static ProtoMode parse(String key, String value) {
      return switch (value.toLowerCase(Locale.ROOT)) {
        case "direct" -> DIRECT;
        case "native" -> NATIVE;
        case "both" -> BOTH;
        default ->
            throw new IllegalStateException(
                "plugin parameter \""
                    + key
                    + "\" has value \""
                    + value
                    + "\"; use direct, native or both");
      };
    }
  }

  /** How a run generates Avro output: wrappers or SpecificCompiler classes with converters. */
  public enum AvroMode {
    DIRECT,
    NATIVE;

    /**
     * Parses an {@code avro_mode} value, case-insensitively.
     *
     * @throws IllegalStateException naming the allowed values when the value is none of them
     */
    public static AvroMode parse(String key, String value) {
      return switch (value.toLowerCase(Locale.ROOT)) {
        case "direct" -> DIRECT;
        case "native" -> NATIVE;
        default ->
            throw new IllegalStateException(
                "plugin parameter \""
                    + key
                    + "\" has value \""
                    + value
                    + "\"; use direct or native");
      };
    }
  }

  /**
   * Every key the plugin reads: the {@link Feature} switches and the keys above, sorted so a
   * message naming them is stable.
   */
  public static final SortedSet<String> KNOWN_KEYS = knownKeys();

  private static SortedSet<String> knownKeys() {
    SortedSet<String> keys =
        new TreeSet<>(
            List.of(
                PACKAGE_SUFFIX,
                GRAPHQL_PLAIN_TYPES,
                JSON_SCHEMA_VERSION,
                VIEW_PREFIX,
                VIEW_SUFFIX,
                PROTO_MODE,
                AVRO_MODE));
    for (Feature feature : Feature.values()) {
      keys.add(feature.parameterKey());
    }
    return Collections.unmodifiableSortedSet(keys);
  }

  private final Map<String, String> values;

  private PluginParameters(Map<String, String> values) {
    this.values = values;
  }

  /** No parameters: every key is absent and every bridge resolves to its default. */
  public static PluginParameters empty() {
    return new PluginParameters(Collections.emptyMap());
  }

  /**
   * Parses a protoc plugin-parameter string. {@code key=value} pairs are comma-separated; a bare
   * {@code key} (no {@code =}) maps to an empty string. Whitespace is trimmed from each key and
   * value. An absent or blank string yields no parameters.
   */
  // A trailing empty pair is harmless: the key.isEmpty() check below drops it.
  @SuppressWarnings("StringSplitter")
  public static PluginParameters parse(@Nullable String parameter) {
    Map<String, String> values = new LinkedHashMap<>();
    if (parameter != null && !parameter.isBlank()) {
      for (String pair : parameter.split(",")) {
        int eq = pair.indexOf('=');
        String key = (eq < 0 ? pair : pair.substring(0, eq)).trim();
        String value = (eq < 0 ? "" : pair.substring(eq + 1)).trim();
        if (key.isEmpty()) {
          continue;
        }
        values.put(key, value);
      }
    }
    return new PluginParameters(Collections.unmodifiableMap(values));
  }

  /** The raw value of a parameter, or {@code null} when the key is absent. */
  public @Nullable String raw(String key) {
    return values.get(key);
  }

  /**
   * The {@code package_suffix} with leading and trailing dots stripped, so {@code .rec} and {@code
   * rec} are equivalent. Empty when absent: an empty suffix leaves every java package unchanged.
   */
  public String packageSuffix() {
    String value = values.get(PACKAGE_SUFFIX);
    if (value == null) {
      return "";
    }
    int s = 0;
    int e = value.length();
    while (s < e && value.charAt(s) == '.') {
      s++;
    }
    while (e > s && value.charAt(e - 1) == '.') {
      e--;
    }
    return value.substring(s, e);
  }

  /**
   * The effective package suffix: an explicit {@code package_suffix} always wins, even when empty;
   * when unset and the proto mode is {@code native} or {@code both}, the default {@code rec} keeps
   * the records apart from the protobuf-java classes; when unset in {@code direct}, empty.
   */
  public String effectivePackageSuffix() {
    if (values.containsKey(PACKAGE_SUFFIX)) {
      return packageSuffix();
    }
    return protoMode() == ProtoMode.DIRECT ? "" : "rec";
  }

  /**
   * The run-wide {@code proto_mode}, defaulting to {@link ProtoMode#DIRECT} when absent.
   *
   * @throws IllegalStateException when the value is not {@code direct}, {@code native} or {@code
   *     both}
   */
  public ProtoMode protoMode() {
    String value = values.get(PROTO_MODE);
    return value == null ? ProtoMode.DIRECT : ProtoMode.parse(PROTO_MODE, value);
  }

  /**
   * The run-wide {@code avro_mode}, defaulting to {@link AvroMode#DIRECT} when absent.
   *
   * @throws IllegalStateException when the value is not {@code direct} or {@code native}
   */
  public AvroMode avroMode() {
    String value = values.get(AVRO_MODE);
    return value == null ? AvroMode.DIRECT : AvroMode.parse(AVRO_MODE, value);
  }

  /**
   * The {@code view_prefix} as given, or {@code null} when absent. An empty value (no prefix) is
   * kept, so it still overrides the default.
   */
  public @Nullable String viewPrefix() {
    return values.get(VIEW_PREFIX);
  }

  /**
   * The {@code view_suffix} as given, or {@code null} when absent. An empty value (no suffix) is
   * kept, so it still overrides the default {@code View}.
   */
  public @Nullable String viewSuffix() {
    return values.get(VIEW_SUFFIX);
  }

  /**
   * The resolution of a single on/off flag: absent → {@code defaultWhenAbsent}; {@code on}, {@code
   * true}, {@code 1} or a blank value (a bare flag) → {@code true}; {@code off}, {@code false} or
   * {@code 0} → {@code false}. Values are case-insensitive.
   *
   * @throws IllegalStateException when the value is none of those
   */
  public boolean flag(String key, boolean defaultWhenAbsent) {
    String v = values.get(key);
    if (v == null) {
      return defaultWhenAbsent;
    }
    return switch (v.toLowerCase(Locale.ROOT)) {
      case "", "on", "true", "1" -> true;
      case "off", "false", "0" -> false;
      default ->
          throw new IllegalStateException(
              "plugin parameter \""
                  + key
                  + "\" has value \""
                  + v
                  + "\"; use on, true, 1, off, false or 0");
    };
  }

  /**
   * Whether the run has {@code feature} on: its parameter, else its default.
   *
   * @throws IllegalStateException when the parameter's value is not an on/off value
   */
  public boolean flag(Feature feature) {
    return flag(feature.parameterKey(), feature.defaultEnabled());
  }

  /**
   * Whether {@code feature} is on for {@code file}: the file's explicit option, else the feature's
   * parameter, else the feature's default. The parameter is read even when the file option decides,
   * so a malformed value always fails.
   *
   * <p>A file that asks for a feature that {@linkplain Feature#needsJackson() needs Jackson} is not
   * heard when {@link #jacksonOffByRun the run turned Jackson off} for it: a run that wants no JSON
   * code can then use a {@code .proto} it does not own. Only the parameter counts.
   *
   * @throws IllegalStateException when the parameter's value is not an on/off value
   */
  public boolean enabled(Feature feature, ProtoFile file) {
    boolean flag = flag(feature);
    Boolean explicit = file.featureOption(feature);
    if (explicit == null || (explicit && feature.needsJackson() && jacksonOffByRun(file))) {
      return flag;
    }
    return explicit;
  }

  /** Whether {@code file} has Jackson off because of the run's setting and not its own option. */
  public boolean jacksonOffByRun(ProtoFile file) {
    return file.featureOption(Feature.JACKSON) == null && !flag(Feature.JACKSON);
  }

  /** The parameter keys the plugin does not read, in the order they appear. */
  public Set<String> unknownKeys() {
    Set<String> unknown = new LinkedHashSet<>();
    for (String key : values.keySet()) {
      if (!KNOWN_KEYS.contains(key)) {
        unknown.add(key);
      }
    }
    return Collections.unmodifiableSet(unknown);
  }
}
