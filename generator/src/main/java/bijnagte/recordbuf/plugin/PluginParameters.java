package bijnagte.recordbuf.plugin;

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

  /** Global switch for the Avro bridge. */
  public static final String AVRO = "avro";

  /** Global switch for Avro logical types on format fields. */
  public static final String AVRO_LOGICAL_TYPES = "avro_logical_types";

  /** Global switch for the GraphQL bridge. */
  public static final String GRAPHQL = "graphql";

  /** Java types the GraphQL bridge keeps as {@code String}, joined with {@code +}. */
  public static final String GRAPHQL_PLAIN_TYPES = "graphql_plain_types";

  /** Global switch for the gRPC bridge. */
  public static final String GRPC = "grpc";

  /** Global switch for the JSON Schema bridge. */
  public static final String JSON_SCHEMA = "jsonschema";

  /** The JSON Schema specification version. */
  public static final String JSON_SCHEMA_VERSION = "jsonschema_version";

  /** Every key the plugin reads, sorted so a message naming them is stable. */
  public static final SortedSet<String> KNOWN_KEYS =
      Collections.unmodifiableSortedSet(
          new TreeSet<>(
              List.of(
                  PACKAGE_SUFFIX,
                  AVRO,
                  AVRO_LOGICAL_TYPES,
                  GRAPHQL,
                  GRAPHQL_PLAIN_TYPES,
                  GRPC,
                  JSON_SCHEMA,
                  JSON_SCHEMA_VERSION)));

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
  // The comma-split keeps its default (drop trailing empty) behavior; the per-pair `key.isEmpty()`
  // guard below makes that intent explicit, so the `StringSplitter` surprise is a non-issue here.
  @SuppressWarnings("StringSplitter")
  public static PluginParameters parse(@Nullable String parameter) {
    Map<String, String> values = new LinkedHashMap<>();
    if (parameter != null && !parameter.isBlank()) {
      for (String pair : parameter.split(",")) {
        int eq = pair.indexOf('=');
        String key = (eq < 0 ? pair : pair.substring(0, eq)).trim();
        String value = (eq < 0 ? "" : pair.substring(eq + 1)).trim();
        if (key.isEmpty()) continue;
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
    if (value == null) return "";
    int s = 0, e = value.length();
    while (s < e && value.charAt(s) == '.') s++;
    while (e > s && value.charAt(e - 1) == '.') e--;
    return value.substring(s, e);
  }

  /**
   * The tri-state resolution of a single flag to a boolean: present-and-off → {@code false},
   * present-and-on → {@code true}, absent → {@code defaultWhenAbsent}. An "off" is any of {@code
   * off}/{@code false}/{@code 0} (case-insensitive); anything else is "on", including a blank value
   * (a bare flag).
   */
  public boolean flag(String key, boolean defaultWhenAbsent) {
    String v = values.get(key);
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

  /** The parameter keys the plugin does not read, in the order they appear. */
  public Set<String> unknownKeys() {
    Set<String> unknown = new LinkedHashSet<>();
    for (String key : values.keySet()) {
      if (!KNOWN_KEYS.contains(key)) unknown.add(key);
    }
    return Collections.unmodifiableSet(unknown);
  }
}
